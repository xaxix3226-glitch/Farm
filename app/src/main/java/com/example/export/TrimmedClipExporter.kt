package com.example.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult as TransformerExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.example.ui.components.ClipRangeMath
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.TimeUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface TrimExportState {
    data object Idle : TrimExportState
    data class Exporting(
        val progressPercent: Int,
        val startMs: Long,
        val endMs: Long
    ) : TrimExportState

    data class Success(
        val outputUriString: String,
        val fileName: String,
        val startMs: Long,
        val endMs: Long
    ) : TrimExportState

    data class Error(val message: String) : TrimExportState
}

/**
 * Exports the trimmed segment `[startMs, endMs]` defined by the Clip editor's RangeSlider
 * directly via AndroidX Media3 [Transformer] and stores the result in `Movies/Clip Farm`.
 */
@OptIn(UnstableApi::class)
class TrimmedClipExporter(private val context: Context) {

    suspend fun exportTrimmedSegment(
        sourceUriString: String,
        sourceName: String,
        clipTitle: String,
        startMs: Long,
        endMs: Long,
        durationMs: Long,
        onProgress: (Int) -> Unit = {}
    ): TrimExportState {
        if (sourceUriString.isBlank()) {
            return TrimExportState.Error("No source video selected.")
        }

        val (clampedStart, clampedEnd) = clampTrimRange(startMs, endMs, durationMs)
        val displayBase = sanitizeTrimFileName(sourceName, clipTitle, clampedStart, clampedEnd)
        val exportDir = File(context.cacheDir, "trim_exports").apply { mkdirs() }
        val tempFile = File(exportDir, "$displayBase.mp4")
        if (tempFile.exists()) tempFile.delete()

        val editedMediaItem = buildTrimmedEditedMediaItem(
            sourceUriString = sourceUriString,
            startMs = clampedStart,
            endMs = clampedEnd,
            durationMs = durationMs
        )

        return try {
            runTransformerTrimOnMain(
                editedMediaItem = editedMediaItem,
                outputFile = tempFile,
                onProgress = onProgress
            )

            if (!tempFile.exists() || tempFile.length() == 0L) {
                if (tempFile.exists()) tempFile.delete()
                return TrimExportState.Error("Transformer finished without producing a video file.")
            }

            val galleryUri = withContext(Dispatchers.IO) {
                saveToMoviesClipFarm(tempFile, displayBase)
            }

            val finalUri = if (galleryUri != null) {
                tempFile.delete()
                galleryUri
            } else {
                AppErrorReporter.reportNotice(
                    "TrimmedClipExporter.galleryFallback",
                    "Could not save trimmed clip to Movies/Clip Farm; saved to app cache"
                )
                Uri.fromFile(tempFile)
            }

            onProgress(100)
            TrimExportState.Success(
                outputUriString = finalUri.toString(),
                fileName = "$displayBase.mp4",
                startMs = clampedStart,
                endMs = clampedEnd
            )
        } catch (ce: CancellationException) {
            if (tempFile.exists()) tempFile.delete()
            throw ce
        } catch (t: Throwable) {
            AppErrorReporter.report("TrimmedClipExporter.exportTrimmedSegment", t, AppErrorSeverity.ERROR, showBanner = true)
            if (tempFile.exists()) tempFile.delete()
            TrimExportState.Error(t.message?.takeIf { it.isNotBlank() } ?: "Trim export failed.")
        }
    }

    private suspend fun runTransformerTrimOnMain(
        editedMediaItem: EditedMediaItem,
        outputFile: File,
        onProgress: (Int) -> Unit
    ) = withContext(Dispatchers.Main) {
        var transformerRef: Transformer? = null
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                val mainHandler = Handler(Looper.getMainLooper())
                var poller: Runnable? = null

                val transformer = Transformer.Builder(context)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .addListener(
                        object : Transformer.Listener {
                            override fun onCompleted(
                                composition: Composition,
                                exportResult: TransformerExportResult
                            ) {
                                poller?.let { mainHandler.removeCallbacks(it) }
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: TransformerExportResult,
                                exportException: ExportException
                            ) {
                                poller?.let { mainHandler.removeCallbacks(it) }
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        }
                    )
                    .build()

                transformerRef = transformer
                transformer.start(editedMediaItem, outputFile.absolutePath)

                cont.invokeOnCancellation {
                    poller?.let { mainHandler.removeCallbacks(it) }
                    try {
                        transformer.cancel()
                    } catch (t: Throwable) {
                        if (t is CancellationException) throw t
                        AppErrorReporter.report("TrimmedClipExporter.cancelOnCoroutines", t, AppErrorSeverity.WARNING, showBanner = false)
                    }
                }

                val progressHolder = ProgressHolder()
                val runnable = object : Runnable {
                    override fun run() {
                        if (!cont.isActive) return
                        try {
                            val progressState = transformer.getProgress(progressHolder)
                            if (progressState == Transformer.PROGRESS_STATE_AVAILABLE) {
                                onProgress(progressHolder.progress.coerceIn(0, 99))
                            }
                        } catch (t: Throwable) {
                            AppErrorReporter.report("TrimmedClipExporter.getProgress", t, AppErrorSeverity.WARNING, showBanner = false)
                        }
                        if (cont.isActive) {
                            mainHandler.postDelayed(this, 160L)
                        }
                    }
                }
                poller = runnable
                mainHandler.postDelayed(runnable, 160L)
            }
        } catch (ce: CancellationException) {
            try {
                transformerRef?.cancel()
            } catch (t: Throwable) {
                AppErrorReporter.report("TrimmedClipExporter.cancelOnException", t, AppErrorSeverity.WARNING, showBanner = false)
            }
            throw ce
        }
    }

    private fun saveToMoviesClipFarm(sourceFile: File, displayBase: String): Uri? {
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$displayBase.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Clip Farm")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val collectionUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = try {
            context.contentResolver.insert(collectionUri, contentValues)
        } catch (t: Throwable) {
            AppErrorReporter.report("TrimmedClipExporter.insertMediaStore", t, AppErrorSeverity.WARNING, showBanner = false)
            null
        } ?: return null

        return try {
            context.contentResolver.openOutputStream(itemUri)?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output)
                }
            } ?: return null

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                context.contentResolver.update(itemUri, contentValues, null, null)
            }
            itemUri
        } catch (t: Throwable) {
            AppErrorReporter.report("TrimmedClipExporter.writeMediaStore", t, AppErrorSeverity.WARNING, showBanner = false)
            try {
                context.contentResolver.delete(itemUri, null, null)
            } catch (delErr: Throwable) {
                AppErrorReporter.report("TrimmedClipExporter.cleanupMediaStore", delErr, AppErrorSeverity.WARNING, showBanner = false)
            }
            null
        }
    }

    companion object {
        private const val MIN_TRIM_DURATION_MS = 100L

        fun clampTrimRange(
            startMs: Long,
            endMs: Long,
            durationMs: Long
        ): Pair<Long, Long> {
            return if (durationMs > 0L) {
                ClipRangeMath.clampRangeMs(
                    rawStartMs = startMs,
                    rawEndMs = endMs,
                    durationMs = durationMs,
                    minGapMs = MIN_TRIM_DURATION_MS
                )
            } else {
                val safeStart = startMs.coerceAtLeast(0L)
                val safeEnd = maxOf(safeStart + MIN_TRIM_DURATION_MS, endMs)
                safeStart to safeEnd
            }
        }

        fun buildTrimmedMediaItem(
            sourceUriString: String,
            startMs: Long,
            endMs: Long,
            durationMs: Long
        ): MediaItem {
            val (clampedStart, clampedEnd) = clampTrimRange(startMs, endMs, durationMs)
            return MediaItem.Builder()
                .setUri(Uri.parse(sourceUriString))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clampedStart)
                        .setEndPositionMs(clampedEnd)
                        .build()
                )
                .build()
        }

        fun buildTrimmedEditedMediaItem(
            sourceUriString: String,
            startMs: Long,
            endMs: Long,
            durationMs: Long
        ): EditedMediaItem {
            val mediaItem = buildTrimmedMediaItem(
                sourceUriString = sourceUriString,
                startMs = startMs,
                endMs = endMs,
                durationMs = durationMs
            )
            return EditedMediaItem.Builder(mediaItem).build()
        }

        fun sanitizeTrimFileName(
            sourceName: String,
            clipTitle: String,
            startMs: Long,
            endMs: Long
        ): String {
            val rawBase = sourceName.substringBeforeLast('.').ifBlank { clipTitle.ifBlank { "clip" } }
            val cleanBase = rawBase.replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
                .ifBlank { "clip" }
                .take(36)
            val startTag = TimeUtil.formatMs(startMs).replace(':', '-')
            val endTag = TimeUtil.formatMs(endMs).replace(':', '-')
            return "${cleanBase}_trim_${startTag}_to_${endTag}"
        }
    }
}
