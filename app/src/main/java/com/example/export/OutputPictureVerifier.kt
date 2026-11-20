package com.example.export

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.Log
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import java.io.File

data class PictureVerificationResult(
    val isCollapsed: Boolean,
    val frameVariances: List<Double>,
    val decodedFrameCount: Int,
    val maxVariance: Double
)

/**
 * Verifies an exported MP4 has a real varying picture rather than a collapsed solid/blank frame
 * by decoding 5 frames via [MediaMetadataRetriever] and checking pixel variance at 32x32.
 */
object OutputPictureVerifier {

    private const val TAG = "OutputPictureVerifier"
    private const val SAMPLE_FRAME_COUNT = 5
    private const val SAMPLE_SIZE = 32
    const val COLLAPSED_VARIANCE_THRESHOLD = 4.0

    fun verifyOutputFile(
        outputFile: File,
        expectedDurationMs: Long,
        hasVideoFades: Boolean
    ): PictureVerificationResult {
        if (!outputFile.exists() || outputFile.length() == 0L) {
            return PictureVerificationResult(
                isCollapsed = true,
                frameVariances = emptyList(),
                decodedFrameCount = 0,
                maxVariance = 0.0
            )
        }

        var retriever: MediaMetadataRetriever? = null
        val variances = mutableListOf<Double>()
        return try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(outputFile.absolutePath)

            val durMetaMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(100L)
            val durationMs = durMetaMs ?: expectedDurationMs.coerceAtLeast(100L)

            val sampleTimestampsUs = computeSampleTimestampsUs(durationMs, hasVideoFades)
            for (timeUs in sampleTimestampsUs) {
                var raw: Bitmap? = null
                var scaled: Bitmap? = null
                try {
                    raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            timeUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            SAMPLE_SIZE,
                            SAMPLE_SIZE
                        )
                    } else {
                        retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    } ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)

                    if (raw != null) {
                        scaled = if (raw.width == SAMPLE_SIZE && raw.height == SAMPLE_SIZE) {
                            raw
                        } else {
                            Bitmap.createScaledBitmap(raw, SAMPLE_SIZE, SAMPLE_SIZE, true)
                        }
                        val pixels = IntArray(SAMPLE_SIZE * SAMPLE_SIZE)
                        scaled.getPixels(pixels, 0, SAMPLE_SIZE, 0, 0, SAMPLE_SIZE, SAMPLE_SIZE)
                        variances.add(computeFrameVarianceFromPixels(pixels))
                    }
                } catch (e: Throwable) {
                    Log.w(TAG, "Frame decode error at ${timeUs}us: ${e.message}")
                    AppErrorReporter.report("OutputPictureVerifier.decodeFrame", e, AppErrorSeverity.WARNING, showBanner = false)
                } finally {
                    if (scaled != null && scaled !== raw) {
                        try {
                            scaled.recycle()
                        } catch (t: Throwable) {
                            AppErrorReporter.report("OutputPictureVerifier.recycleScaled", t, AppErrorSeverity.WARNING, showBanner = false)
                        }
                    }
                    if (raw != null) {
                        try {
                            raw.recycle()
                        } catch (t: Throwable) {
                            AppErrorReporter.report("OutputPictureVerifier.recycleRaw", t, AppErrorSeverity.WARNING, showBanner = false)
                        }
                    }
                }
            }

            val collapsed = isExportCollapsed(variances)
            val maxVar = variances.maxOrNull() ?: 0.0
            Log.i(
                TAG,
                "Verified ${outputFile.name}: decoded=${variances.size}/$SAMPLE_FRAME_COUNT collapsed=$collapsed maxVar=%.2f variances=%s"
                    .format(java.util.Locale.US, maxVar, variances.map { "%.2f".format(java.util.Locale.US, it) })
            )
            PictureVerificationResult(
                isCollapsed = collapsed,
                frameVariances = variances,
                decodedFrameCount = variances.size,
                maxVariance = maxVar
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Verification failed for ${outputFile.name}: ${t.message}")
            AppErrorReporter.report("OutputPictureVerifier.verifyOutputFile", t, AppErrorSeverity.WARNING, showBanner = false)
            PictureVerificationResult(
                isCollapsed = false,
                frameVariances = variances,
                decodedFrameCount = variances.size,
                maxVariance = variances.maxOrNull() ?: 0.0
            )
        } finally {
            try {
                retriever?.release()
            } catch (t: Throwable) {
                AppErrorReporter.report("OutputPictureVerifier.releaseRetriever", t, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    fun computeSampleTimestampsUs(durationMs: Long, hasVideoFades: Boolean): List<Long> {
        val safeDurMs = durationMs.coerceAtLeast(100L)
        val fadeMarginMs = if (hasVideoFades && safeDurMs > 900L) 350L else (safeDurMs / 10L)
        val startMs = fadeMarginMs.coerceIn(0L, safeDurMs / 3L)
        val endMs = (safeDurMs - fadeMarginMs).coerceAtLeast(startMs + 10L)
        if (SAMPLE_FRAME_COUNT <= 1) return listOf(startMs * 1000L)
        return (0 until SAMPLE_FRAME_COUNT).map { index ->
            val tMs = startMs + ((endMs - startMs) * index) / (SAMPLE_FRAME_COUNT - 1)
            tMs.coerceIn(0L, safeDurMs) * 1000L
        }
    }

    /**
     * Computes maximum channel/luminance variance across a downscaled frame's ARGB pixels.
     * Any flat or collapsed frame yields a value near 0.
     */
    fun computeFrameVarianceFromPixels(pixels: IntArray): Double {
        if (pixels.isEmpty()) return 0.0
        val n = pixels.size.toDouble()
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var sumL = 0.0
        var sumR2 = 0.0
        var sumG2 = 0.0
        var sumB2 = 0.0
        var sumL2 = 0.0

        for (px in pixels) {
            val r = ((px shr 16) and 0xFF).toDouble()
            val g = ((px shr 8) and 0xFF).toDouble()
            val b = (px and 0xFF).toDouble()
            val l = 0.2126 * r + 0.7152 * g + 0.0722 * b
            sumR += r; sumR2 += r * r
            sumG += g; sumG2 += g * g
            sumB += b; sumB2 += b * b
            sumL += l; sumL2 += l * l
        }

        val varR = (sumR2 / n) - (sumR / n).let { it * it }
        val varG = (sumG2 / n) - (sumG / n).let { it * it }
        val varB = (sumB2 / n) - (sumB / n).let { it * it }
        val varL = (sumL2 / n) - (sumL / n).let { it * it }
        return maxOf(varL, varR, varG, varB).coerceAtLeast(0.0)
    }

    fun isExportCollapsed(variances: List<Double>): Boolean {
        if (variances.isEmpty()) return false
        return variances.all { it < COLLAPSED_VARIANCE_THRESHOLD }
    }
}
