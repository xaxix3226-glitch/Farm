package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import kotlin.math.roundToInt

data class PictureArea(
    val width: Int,
    val height: Int,
    val blackBarsDetected: Boolean = false
)

/**
 * Detects the active picture dimensions in source pixels, excluding letterbox/pillarbox black bars.
 */
object PictureAreaDetector {

    private const val BLACK_CHANNEL_THRESHOLD = 22
    private const val BLACK_LUMA_THRESHOLD = 18f
    private const val BAR_DARK_FRACTION_THRESHOLD = 0.96f
    private const val MIN_EDGE_SNAP_FRACTION = 0.025f

    fun detectPictureArea(
        context: Context,
        sourceUriString: String,
        sampleTimeMs: Long,
        sourceWidth: Int,
        sourceHeight: Int
    ): PictureArea {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        if (sourceUriString.isBlank()) {
            return PictureArea(safeW, safeH, blackBarsDetected = false)
        }

        var retriever: MediaMetadataRetriever? = null
        var bitmap: Bitmap? = null
        return try {
            retriever = MediaMetadataRetriever()
            val uri = Uri.parse(sourceUriString)
            if (uri.scheme == "file" && uri.path != null) {
                retriever.setDataSource(uri.path)
            } else {
                retriever.setDataSource(context, uri)
            }

            val timeUs = (sampleTimeMs.coerceAtLeast(0L)) * 1000L
            bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    320,
                    320
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }

            val raw = bitmap ?: return PictureArea(safeW, safeH, blackBarsDetected = false)
            val targetBmp = if (raw.width > 360 || raw.height > 360) {
                val scale = 320f / maxOf(raw.width, raw.height).toFloat()
                val scaledW = (raw.width * scale).roundToInt().coerceAtLeast(16)
                val scaledH = (raw.height * scale).roundToInt().coerceAtLeast(16)
                Bitmap.createScaledBitmap(raw, scaledW, scaledH, false).also {
                    if (it !== raw) raw.recycle()
                }
            } else {
                raw
            }
            bitmap = targetBmp

            val bw = targetBmp.width
            val bh = targetBmp.height
            val pixels = IntArray(bw * bh)
            targetBmp.getPixels(pixels, 0, bw, 0, 0, bw, bh)

            detectFromPixels(
                pixels = pixels,
                bmpW = bw,
                bmpH = bh,
                sourceWidth = safeW,
                sourceHeight = safeH
            )
        } catch (t: Throwable) {
            AppErrorReporter.report("PictureAreaDetector.detectPictureArea", t, AppErrorSeverity.WARNING, showBanner = false)
            PictureArea(safeW, safeH, blackBarsDetected = false)
        } finally {
            try {
                bitmap?.recycle()
            } catch (t: Throwable) {
                AppErrorReporter.report("PictureAreaDetector.recycleBitmap", t, AppErrorSeverity.WARNING, showBanner = false)
            }
            try {
                retriever?.release()
            } catch (t: Throwable) {
                AppErrorReporter.report("PictureAreaDetector.releaseRetriever", t, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    fun detectFromPixels(
        pixels: IntArray,
        bmpW: Int,
        bmpH: Int,
        sourceWidth: Int,
        sourceHeight: Int
    ): PictureArea {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        if (bmpW <= 4 || bmpH <= 4 || pixels.size < bmpW * bmpH) {
            return PictureArea(safeW, safeH, blackBarsDetected = false)
        }

        fun isBlackPixel(px: Int): Boolean {
            val r = (px shr 16) and 0xFF
            val g = (px shr 8) and 0xFF
            val b = px and 0xFF
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            return maxOf(r, maxOf(g, b)) <= BLACK_CHANNEL_THRESHOLD && luma <= BLACK_LUMA_THRESHOLD
        }

        fun isRowBlack(y: Int): Boolean {
            val rowStart = y * bmpW
            var darkCount = 0
            for (x in 0 until bmpW) {
                if (isBlackPixel(pixels[rowStart + x])) darkCount++
            }
            return darkCount.toFloat() / bmpW.toFloat() >= BAR_DARK_FRACTION_THRESHOLD
        }

        fun isColBlack(x: Int, top: Int, bottom: Int): Boolean {
            val rowCount = (bottom - top + 1).coerceAtLeast(1)
            var darkCount = 0
            for (y in top..bottom) {
                if (isBlackPixel(pixels[y * bmpW + x])) darkCount++
            }
            return darkCount.toFloat() / rowCount.toFloat() >= BAR_DARK_FRACTION_THRESHOLD
        }

        var top = 0
        while (top < bmpH && isRowBlack(top)) top++

        var bottom = bmpH - 1
        while (bottom > top && isRowBlack(bottom)) bottom--

        if (bottom - top + 1 < (bmpH * 0.2f).roundToInt()) {
            return PictureArea(safeW, safeH, blackBarsDetected = false)
        }

        var left = 0
        while (left < bmpW && isColBlack(left, top, bottom)) left++

        var right = bmpW - 1
        while (right > left && isColBlack(right, top, bottom)) right--

        if (right - left + 1 < (bmpW * 0.2f).roundToInt()) {
            return PictureArea(safeW, safeH, blackBarsDetected = false)
        }

        val snapX = (bmpW * MIN_EDGE_SNAP_FRACTION).roundToInt()
        val snapY = (bmpH * MIN_EDGE_SNAP_FRACTION).roundToInt()
        if (left <= snapX) left = 0
        if (bmpW - 1 - right <= snapX) right = bmpW - 1
        if (top <= snapY) top = 0
        if (bmpH - 1 - bottom <= snapY) bottom = bmpH - 1

        val activeFracW = (right - left + 1).toFloat() / bmpW.toFloat()
        val activeFracH = (bottom - top + 1).toFloat() / bmpH.toFloat()

        // Make dimension mapping orientation-consistent if retriever returned unrotated bitmap
        val alignedFracW: Float
        val alignedFracH: Float
        if ((bmpW > bmpH) != (safeW > safeH)) {
            alignedFracW = activeFracH
            alignedFracH = activeFracW
        } else {
            alignedFracW = activeFracW
            alignedFracH = activeFracH
        }

        val picW = (alignedFracW * safeW).roundToInt().coerceIn(1, safeW)
        val picH = (alignedFracH * safeH).roundToInt().coerceIn(1, safeH)
        val detected = picW < safeW || picH < safeH
        return PictureArea(
            width = picW,
            height = picH,
            blackBarsDetected = detected
        )
    }
}
