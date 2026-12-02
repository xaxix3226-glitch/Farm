package com.example.export

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.Clip
import com.example.domain.model.Job
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import java.io.File
import kotlin.math.ceil
import kotlin.math.roundToLong

data class StorageCheckResult(
    val hasEnoughSpace: Boolean,
    val availableBytes: Long,
    val requiredBytes: Long,
    val errorMessage: String? = null
)

data class SourceCheckResult(
    val isReadable: Boolean,
    val errorMessage: String? = null
)

/**
 * Preflight storage & source-reachability guard run before starting a background export.
 * Checks free space >= (estimated output size * 1.5) and verifies source URI readability.
 */
object StorageGuard {

    const val MIN_REQUIRED_BYTES: Long = 50L * 1024L * 1024L // 50 MB minimum headroom
    const val REQUIRED_SPACE_MULTIPLIER: Double = 1.5

    /** Overridable for deterministic unit tests; defaults to real [StatFs] query. */
    @Volatile
    var availableBytesOverride: Long? = null

    /** Overridable for deterministic unit tests; defaults to real file/ContentResolver probe. */
    @Volatile
    var sourceReadableOverride: ((String) -> Boolean?)? = null

    fun estimateOutputSizeBytes(job: Job, clips: List<Clip> = job.clips): Long {
        if (clips.isEmpty()) return 0L
        val settings = job.settings
        val (outW, outH) = SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)
        val bitrateBps = EncodingConfigHelper.computeTargetBitrateBps(
            preset = settings.encodingQuality,
            outW = outW,
            outH = outH,
            frameRate = job.sourceFrameRate.coerceAtLeast(24f),
            useHevc = settings.useHevc
        ).toLong() + 192_000L // AAC audio overhead

        val totalSec = clips.sumOf { ((it.endMs - it.startMs).coerceAtLeast(1_000L)) } / 1000.0
        return ((bitrateBps / 8.0) * totalSec).roundToLong().coerceAtLeast(1L)
    }

    fun estimateRequiredBytes(job: Job, clips: List<Clip> = job.clips): Long {
        if (clips.isEmpty()) return MIN_REQUIRED_BYTES
        val estimatedOutput = estimateOutputSizeBytes(job, clips)
        val required = ceil(estimatedOutput * REQUIRED_SPACE_MULTIPLIER).toLong()
        return required.coerceAtLeast(MIN_REQUIRED_BYTES)
    }

    fun queryAvailableBytes(context: Context): Long {
        availableBytesOverride?.let { return it }
        val dirs = buildList {
            add(context.cacheDir)
            context.filesDir?.let { add(it) }
            runCatching { context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) }.getOrNull()?.let { add(it) }
        }
        val sizes = dirs.mapNotNull { dir ->
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                StatFs(dir.absolutePath).availableBytes
            }.getOrNull()
        }
        return sizes.minOrNull() ?: 0L
    }

    fun checkStorageForExport(
        context: Context,
        job: Job,
        clips: List<Clip> = job.clips,
        availableBytesProvider: (() -> Long)? = null
    ): StorageCheckResult {
        val required = estimateRequiredBytes(job, clips)
        val available = availableBytesProvider?.invoke() ?: queryAvailableBytes(context)
        return if (available >= required) {
            StorageCheckResult(
                hasEnoughSpace = true,
                availableBytes = available,
                requiredBytes = required,
                errorMessage = null
            )
        } else {
            val availMb = (available / (1024.0 * 1024.0)).toLong().coerceAtLeast(0L)
            val reqMb = (required / (1024.0 * 1024.0)).toLong().coerceAtLeast(1L)
            StorageCheckResult(
                hasEnoughSpace = false,
                availableBytes = available,
                requiredBytes = required,
                errorMessage = "Not enough storage space to export ($availMb MB free, need at least $reqMb MB for 1.5x estimated output). Free up space and retry."
            )
        }
    }

    fun checkSourceReadable(context: Context, sourceUriString: String): SourceCheckResult {
        if (sourceUriString.isBlank()) {
            return SourceCheckResult(
                isReadable = false,
                errorMessage = "Source video link is missing. Re-import the video and retry."
            )
        }
        sourceReadableOverride?.invoke(sourceUriString)?.let { forced ->
            return if (forced) {
                SourceCheckResult(isReadable = true)
            } else {
                SourceCheckResult(
                    isReadable = false,
                    errorMessage = "Source video could not be opened (moved, deleted, or permission lost). Re-import the video and retry."
                )
            }
        }
        return try {
            val uri = Uri.parse(sourceUriString)
            val ok = when (uri.scheme?.lowercase()) {
                "file", null -> {
                    val path = uri.path ?: sourceUriString
                    val f = File(path)
                    f.exists() && f.canRead() && f.length() > 0L
                }
                else -> {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length != 0L
                    } ?: context.contentResolver.openInputStream(uri)?.use { true } ?: false
                }
            }
            if (ok) {
                SourceCheckResult(isReadable = true)
            } else {
                SourceCheckResult(
                    isReadable = false,
                    errorMessage = "Source video could not be opened (moved, deleted, or permission lost). Re-import the video and retry."
                )
            }
        } catch (t: Throwable) {
            val detail = t.localizedMessage ?: t.javaClass.simpleName
            AppErrorReporter.report(
                source = "StorageGuard.checkSourceReadable",
                throwable = t,
                userMessage = "Source video is unreachable ($detail).",
                severity = AppErrorSeverity.WARNING,
                showBanner = true
            )
            SourceCheckResult(
                isReadable = false,
                errorMessage = "Source video is unreachable ($detail). It may have been moved, deleted, or lost permission."
            )
        }
    }
}
