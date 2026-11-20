package com.example.data.repository

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.database.Cursor
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.data.model.DeviceVideo
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ExportedVideoItem(
    val id: Long,
    val uriString: String,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val mimeType: String = "video/mp4"
)

data class ClipFarmStorageSummary(
    val fileCount: Int = 0,
    val totalBytes: Long = 0L
)

sealed interface MediaDeleteOutcome {
    data class Deleted(val deletedUris: List<String>, val freedBytes: Long) : MediaDeleteOutcome
    data class NeedsPermission(
        val intentSender: IntentSender,
        val pendingUris: List<String>,
        val pendingBytes: Long,
        val alreadyDeletedUris: List<String>,
        val alreadyFreedBytes: Long
    ) : MediaDeleteOutcome
    data class Failed(val message: String) : MediaDeleteOutcome
}

class VideoRepository(private val context: Context) {

    @Suppress("DEPRECATION")
    private fun isClipFarmExportRow(relativePath: String, dataPath: String): Boolean {
        val normRel = relativePath.replace('\\', '/')
        val normData = dataPath.replace('\\', '/')
        return normRel.contains("Movies/Clip Farm", ignoreCase = true) ||
            normRel.contains("Clip Farm/", ignoreCase = true) ||
            normRel.equals("Movies/Clip Farm", ignoreCase = true) ||
            normData.contains("/Movies/Clip Farm/", ignoreCase = true)
    }

    @Suppress("DEPRECATION")
    suspend fun queryDeviceVideos(includeAppExports: Boolean = false): List<DeviceVideo> = withContext(Dispatchers.IO) {
        val videos = mutableListOf<DeviceVideo>()

        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
            }
            add(MediaStore.Video.Media.DATA)
        }.toTypedArray()

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC"

        try {
            val cursor: Cursor? = context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                sortOrder
            )

            cursor?.use {
                val idCol = it.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val wCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.WIDTH)
                val hCol = it.getColumnIndexOrThrow(MediaStore.Video.Media.HEIGHT)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    it.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1
                val dataCol = it.getColumnIndex(MediaStore.Video.Media.DATA)

                while (it.moveToNext()) {
                    val relPath = if (relCol >= 0) it.getString(relCol).orEmpty() else ""
                    val dataPath = if (dataCol >= 0) it.getString(dataCol).orEmpty() else ""
                    if (!includeAppExports && isClipFarmExportRow(relPath, dataPath)) {
                        continue
                    }

                    val id = it.getLong(idCol)
                    val name = it.getString(nameCol) ?: "Video_$id"
                    val duration = it.getLong(durCol)
                    val size = it.getLong(sizeCol)
                    val dateAdded = it.getLong(dateCol)
                    val width = it.getInt(wCol).let { w -> if (w > 0) w else 1920 }
                    val height = it.getInt(hCol).let { h -> if (h > 0) h else 1080 }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    ).toString()

                    if (duration > 1000) {
                        videos.add(
                            DeviceVideo(
                                id = id,
                                uri = contentUri,
                                title = name,
                                durationMs = duration,
                                sizeBytes = size,
                                dateAdded = dateAdded,
                                width = width,
                                height = height
                            )
                        )
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "VideoRepository",
                throwable = e,
                userMessage = "Failed to query device videos: ${e.localizedMessage ?: "MediaStore error"}"
            )
        }

        videos
    }

    @Suppress("DEPRECATION")
    suspend fun queryAppExportedVideos(): List<ExportedVideoItem> = withContext(Dispatchers.IO) {
        val items = mutableListOf<ExportedVideoItem>()
        val projection = buildList {
            add(MediaStore.Video.Media._ID)
            add(MediaStore.Video.Media.DISPLAY_NAME)
            add(MediaStore.Video.Media.DURATION)
            add(MediaStore.Video.Media.SIZE)
            add(MediaStore.Video.Media.DATE_ADDED)
            add(MediaStore.Video.Media.WIDTH)
            add(MediaStore.Video.Media.HEIGHT)
            add(MediaStore.Video.Media.MIME_TYPE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.Video.Media.RELATIVE_PATH)
                add(MediaStore.Video.Media.IS_PENDING)
            }
            add(MediaStore.Video.Media.DATA)
        }.toTypedArray()

        val sortOrder = "${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC"

        try {
            val collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            context.contentResolver.query(collection, projection, null, null, sortOrder)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                val durCol = cursor.getColumnIndex(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndex(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndex(MediaStore.Video.Media.DATE_ADDED)
                val wCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)
                val mimeCol = cursor.getColumnIndex(MediaStore.Video.Media.MIME_TYPE)
                val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1
                val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.IS_PENDING)
                } else -1
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)

                while (cursor.moveToNext()) {
                    val isPending = if (pendingCol >= 0) cursor.getInt(pendingCol) == 1 else false
                    if (isPending) continue
                    val relPath = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    val dataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    if (!isClipFarmExportRow(relPath, dataPath)) continue

                    val id = cursor.getLong(idCol)
                    val contentUri = ContentUris.withAppendedId(collection, id).toString()
                    items.add(
                        ExportedVideoItem(
                            id = id,
                            uriString = contentUri,
                            displayName = if (nameCol >= 0) cursor.getString(nameCol) ?: "Clip_$id.mp4" else "Clip_$id.mp4",
                            durationMs = if (durCol >= 0) cursor.getLong(durCol).coerceAtLeast(0L) else 0L,
                            width = if (wCol >= 0) cursor.getInt(wCol).coerceAtLeast(0) else 0,
                            height = if (hCol >= 0) cursor.getInt(hCol).coerceAtLeast(0) else 0,
                            sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L,
                            dateAddedSec = if (dateCol >= 0) cursor.getLong(dateCol).coerceAtLeast(0L) else 0L,
                            mimeType = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "video/mp4" else "video/mp4"
                        )
                    )
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "VideoRepository",
                throwable = e,
                userMessage = "Failed to load My Exports: ${e.localizedMessage ?: "MediaStore query error"}"
            )
        }
        items
    }

    suspend fun computeClipFarmStorageSummary(): ClipFarmStorageSummary {
        val list = queryAppExportedVideos()
        return ClipFarmStorageSummary(
            fileCount = list.size,
            totalBytes = list.sumOf { it.sizeBytes.coerceAtLeast(0L) }
        )
    }

    suspend fun deleteExportedVideos(items: List<ExportedVideoItem>): MediaDeleteOutcome = withContext(Dispatchers.IO) {
        if (items.isEmpty()) return@withContext MediaDeleteOutcome.Deleted(emptyList(), 0L)
        val deletedUris = mutableListOf<String>()
        var freedBytes = 0L
        val consentNeeded = mutableListOf<Pair<Uri, Long>>()
        var recoverableSender: IntentSender? = null

        for (item in items) {
            val uri = try {
                Uri.parse(item.uriString)
            } catch (e: Exception) {
                AppErrorReporter.report("VideoRepository", e, "Invalid export URI: ${item.uriString}")
                continue
            }

            if (uri.scheme == "file") {
                try {
                    val f = File(uri.path ?: "")
                    val size = if (f.exists()) f.length() else item.sizeBytes
                    if (!f.exists() || f.delete()) {
                        deletedUris.add(item.uriString)
                        freedBytes += size.coerceAtLeast(0L)
                    } else {
                        AppErrorReporter.report("VideoRepository", null, "Could not delete file ${f.name}")
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    AppErrorReporter.report("VideoRepository", e, "Failed to delete ${item.displayName}")
                }
                continue
            }

            try {
                val rows = context.contentResolver.delete(uri, null, null)
                if (rows > 0) {
                    deletedUris.add(item.uriString)
                    freedBytes += item.sizeBytes.coerceAtLeast(0L)
                } else {
                    consentNeeded.add(uri to item.sizeBytes)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (rse: RecoverableSecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    consentNeeded.add(uri to item.sizeBytes)
                    if (recoverableSender == null) {
                        recoverableSender = rse.userAction.actionIntent.intentSender
                    }
                } else {
                    AppErrorReporter.report("VideoRepository", rse, "Permission denied deleting ${item.displayName}")
                }
            } catch (se: SecurityException) {
                consentNeeded.add(uri to item.sizeBytes)
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "VideoRepository",
                    throwable = e,
                    userMessage = "Could not delete ${item.displayName}: ${e.localizedMessage ?: "unknown error"}"
                )
            }
        }

        if (consentNeeded.isNotEmpty()) {
            val sender: IntentSender? = when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                    try {
                        MediaStore.createDeleteRequest(
                            context.contentResolver,
                            consentNeeded.map { it.first }
                        ).intentSender
                    } catch (e: Exception) {
                        AppErrorReporter.report(
                            source = "VideoRepository",
                            throwable = e,
                            userMessage = "Could not request system delete permission: ${e.localizedMessage}"
                        )
                        null
                    }
                }
                else -> recoverableSender
            }

            if (sender != null) {
                return@withContext MediaDeleteOutcome.NeedsPermission(
                    intentSender = sender,
                    pendingUris = consentNeeded.map { it.first.toString() },
                    pendingBytes = consentNeeded.sumOf { it.second.coerceAtLeast(0L) },
                    alreadyDeletedUris = deletedUris,
                    alreadyFreedBytes = freedBytes
                )
            } else {
                val msg = "System blocked deleting ${consentNeeded.size} file(s) without MediaStore permission."
                AppErrorReporter.report("VideoRepository", null, msg)
                return@withContext MediaDeleteOutcome.Failed(msg)
            }
        }

        MediaDeleteOutcome.Deleted(deletedUris, freedBytes)
    }

    suspend fun deleteExportedUrisByString(uriStrings: List<String>): MediaDeleteOutcome {
        val currentExports = queryAppExportedVideos().associateBy { it.uriString }
        val items = uriStrings.distinct().mapNotNull { uriStr ->
            currentExports[uriStr] ?: run {
                val size = queryUriSizeBytes(uriStr)
                ExportedVideoItem(
                    id = uriStr.hashCode().toLong(),
                    uriString = uriStr,
                    displayName = uriStr.substringAfterLast('/'),
                    durationMs = 0L,
                    width = 0,
                    height = 0,
                    sizeBytes = size,
                    dateAddedSec = 0L
                )
            }
        }
        return deleteExportedVideos(items)
    }

    private fun queryUriSizeBytes(uriString: String): Long {
        return try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file") {
                File(uri.path ?: "").takeIf { it.exists() }?.length() ?: 0L
            } else {
                var size = 0L
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (idx >= 0 && c.moveToFirst()) size = c.getLong(idx)
                }
                size
            }
        } catch (e: Exception) {
            AppErrorReporter.report("VideoRepository", e, "Failed to query size for $uriString", showBanner = false)
            0L
        }
    }

    suspend fun enrichVideoMetadata(video: DeviceVideo): DeviceVideo = withContext(Dispatchers.IO) {
        val probed = probeVideoDetails(Uri.parse(video.uri))
        video.copy(
            width = if (probed.width > 0) probed.width else video.width,
            height = if (probed.height > 0) probed.height else video.height,
            durationMs = if (probed.durationMs > 0L) probed.durationMs else video.durationMs,
            frameRate = if (probed.frameRate > 1f) probed.frameRate else video.frameRate,
            bitrateBps = if (probed.bitrateBps > 0L) probed.bitrateBps else video.bitrateBps,
            rotationDeg = probed.rotationDeg,
            videoCodec = probed.videoCodec.ifBlank { video.videoCodec }
        )
    }

    private data class ProbedDetails(
        val width: Int,
        val height: Int,
        val durationMs: Long,
        val frameRate: Float,
        val bitrateBps: Long,
        val rotationDeg: Int,
        val videoCodec: String
    )

    private fun probeVideoDetails(uri: Uri): ProbedDetails {
        var durationMs = 0L
        var width = 0
        var height = 0
        var frameRate = 0f
        var bitrateBps = 0L
        var rotationDeg = 0
        var videoCodec = ""

        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            if (uri.scheme == "file") {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.let { if (it > 0) durationMs = it }
            rotationDeg = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                ?.toIntOrNull() ?: 0
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            if (rawW > 0 && rawH > 0) {
                if (rotationDeg == 90 || rotationDeg == 270) {
                    width = rawH
                    height = rawW
                } else {
                    width = rawW
                    height = rawH
                }
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()?.let { if (it > 0) bitrateBps = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toFloatOrNull()?.let { if (it > 1f) frameRate = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.takeIf { it.isNotBlank() }?.let { videoCodec = it }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "VideoRepository",
                throwable = e,
                userMessage = "Could not probe video metadata: ${e.localizedMessage ?: "retriever error"}",
                severity = AppErrorSeverity.WARNING,
                showBanner = false
            )
        } finally {
            try {
                retriever?.release()
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "VideoRepository",
                    throwable = e,
                    userMessage = "Failed releasing MediaMetadataRetriever",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
        }

        if (frameRate <= 1f || bitrateBps <= 0L || width <= 0 || !videoCodec.startsWith("video/")) {
            var extractor: MediaExtractor? = null
            try {
                extractor = MediaExtractor()
                if (uri.scheme == "file") {
                    uri.path?.let { extractor.setDataSource(it) }
                } else {
                    extractor.setDataSource(context, uri, null)
                }
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/")) {
                        videoCodec = mime
                        if (frameRate <= 1f && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                            val fps = try {
                                fmt.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                            } catch (intEx: Exception) {
                                try {
                                    fmt.getFloat(MediaFormat.KEY_FRAME_RATE)
                                } catch (fltEx: Exception) {
                                    AppErrorReporter.report(
                                        source = "VideoRepository",
                                        throwable = fltEx,
                                        userMessage = "Failed reading container frame rate",
                                        severity = AppErrorSeverity.WARNING,
                                        showBanner = false
                                    )
                                    0f
                                }
                            }
                            if (fps > 1f) frameRate = fps
                        }
                        if (bitrateBps <= 0L && fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            val br = fmt.getInteger(MediaFormat.KEY_BIT_RATE).toLong()
                            if (br > 0L) bitrateBps = br
                        }
                        if (width <= 0 && fmt.containsKey(MediaFormat.KEY_WIDTH) && fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                            val ew = fmt.getInteger(MediaFormat.KEY_WIDTH)
                            val eh = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                            if (rotationDeg == 90 || rotationDeg == 270) {
                                width = eh
                                height = ew
                            } else {
                                width = ew
                                height = eh
                            }
                        }
                        break
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "VideoRepository",
                    throwable = e,
                    userMessage = "Failed probing container format: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            } finally {
                try {
                    extractor?.release()
                } catch (e: Exception) {
                    AppErrorReporter.report(
                        source = "VideoRepository",
                        throwable = e,
                        userMessage = "Failed releasing MediaExtractor",
                        severity = AppErrorSeverity.WARNING,
                        showBanner = false
                    )
                }
            }
        }

        return ProbedDetails(
            width = if (width > 0) width else 1920,
            height = if (height > 0) height else 1080,
            durationMs = if (durationMs > 0L) durationMs else 60_000L,
            frameRate = if (frameRate > 1f) frameRate else 30f,
            bitrateBps = bitrateBps,
            rotationDeg = rotationDeg,
            videoCodec = videoCodec
        )
    }

    suspend fun resolveVideoMetadata(uri: Uri): DeviceVideo = withContext(Dispatchers.IO) {
        var name = ""
        var sizeBytes = 0L

        if (uri.scheme == "file") {
            uri.path?.let { path ->
                val f = File(path)
                if (f.name.isNotBlank()) name = f.name
                if (f.exists()) sizeBytes = f.length()
            }
        } else {
            try {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx != -1) cursor.getString(nameIdx)?.let { name = it }
                        if (sizeIdx != -1) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "VideoRepository",
                    throwable = e,
                    userMessage = "Failed reading selected video columns: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING
                )
            }
        }

        if (name.isBlank()) {
            name = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: "Video_${System.currentTimeMillis()}"
        }

        val probed = probeVideoDetails(uri)

        DeviceVideo(
            id = System.currentTimeMillis(),
            uri = uri.toString(),
            title = name,
            durationMs = probed.durationMs,
            sizeBytes = sizeBytes,
            dateAdded = System.currentTimeMillis() / 1000,
            width = probed.width,
            height = probed.height,
            frameRate = probed.frameRate,
            bitrateBps = probed.bitrateBps,
            rotationDeg = probed.rotationDeg,
            videoCodec = probed.videoCodec
        )
    }

    fun isUriReadable(uriString: String): Boolean {
        return try {
            val uri = Uri.parse(uriString)
            if (uriString.startsWith("file://")) {
                val f = File(uri.path ?: "")
                f.exists() && f.canRead()
            } else {
                context.contentResolver.openInputStream(uri)?.use { true } ?: false
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "VideoRepository",
                throwable = e,
                userMessage = "Video URI is not readable: ${e.localizedMessage ?: uriString}",
                showBanner = false
            )
            false
        }
    }
}
