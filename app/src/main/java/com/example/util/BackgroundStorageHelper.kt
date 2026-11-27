package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.domain.model.Background
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ImageSaveResult(
    val fileUriString: String,
    val imageId: String,
    val wasDownscaled: Boolean
)

object BackgroundStorageHelper {

    private const val MAX_WIDTH = 1080
    private const val MAX_HEIGHT = 1920

    /**
     * Copies a picked image to internal storage, capping dimensions at 1080x1920.
     * Never crashes on large files.
     */
    fun saveBackgroundImage(context: Context, sourceUri: Uri): ImageSaveResult? {
        return try {
            val bgDir = File(context.filesDir, "backgrounds").apply { mkdirs() }
            val imageId = "bg_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}"
            val destFile = File(bgDir, "$imageId.png")

            // 1. Read bounds
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            } ?: return null

            val srcW = options.outWidth
            val srcH = options.outHeight
            var sampleSize = 1
            while (srcW / sampleSize > MAX_WIDTH || srcH / sampleSize > MAX_HEIGHT) {
                sampleSize *= 2
            }

            val wasDownscaled = sampleSize > 1 || srcW > MAX_WIDTH || srcH > MAX_HEIGHT

            // 2. Decode sampled bitmap
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val sampledBitmap = context.contentResolver.openInputStream(sourceUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            // 3. Final scale if still strictly above max
            val finalBitmap = if (sampledBitmap.width > MAX_WIDTH || sampledBitmap.height > MAX_HEIGHT) {
                val ratio = minOf(MAX_WIDTH.toFloat() / sampledBitmap.width, MAX_HEIGHT.toFloat() / sampledBitmap.height)
                val targetW = (sampledBitmap.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (sampledBitmap.height * ratio).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(sampledBitmap, targetW, targetH, true)
                if (scaled != sampledBitmap) sampledBitmap.recycle()
                scaled
            } else {
                sampledBitmap
            }

            // 4. Save as PNG to internal app storage
            FileOutputStream(destFile).use { out ->
                finalBitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
            }
            finalBitmap.recycle()

            ImageSaveResult(
                fileUriString = Uri.fromFile(destFile).toString(),
                imageId = imageId,
                wasDownscaled = wasDownscaled
            )
        } catch (e: Exception) {
            AppErrorReporter.report("BackgroundStorageHelper.saveBackgroundImage", e, AppErrorSeverity.ERROR, showBanner = true)
            null
        }
    }

    /**
     * Validates that an image background's file exists. If missing, falls back to Blur.
     */
    fun resolveBackground(context: Context, bg: Background): Pair<Background, String?> {
        return if (bg is Background.Image) {
            val uri = Uri.parse(bg.uriString)
            val exists = if (uri.scheme == "file") {
                uri.path?.let { File(it).exists() } == true
            } else {
                try {
                    context.contentResolver.openInputStream(uri)?.use { true } ?: false
                } catch (e: Exception) {
                    AppErrorReporter.report("BackgroundStorageHelper.resolveBackground", e, AppErrorSeverity.WARNING, showBanner = false)
                    false
                }
            }
            if (exists) {
                bg to null
            } else {
                val msg = "Background image not found; falling back to Blur"
                AppErrorReporter.reportNotice("BackgroundStorageHelper.resolveBackground", msg)
                Background.Blur(0.6f) to msg
            }
        } else {
            bg to null
        }
    }

    /**
     * Fast, API-26+ multi-pass separable box blur matching preview & export blur strengths (0f..1f).
     * When [strength] <= 0.01f returns the original crisp bitmap unmodified.
     */
    fun blurBitmap(source: Bitmap, strength: Float): Bitmap {
        val clamped = strength.coerceIn(0f, 1f)
        if (clamped <= 0.01f) return source

        // Scale down dynamically for smooth blur proportional to strength (0.01..1.0 -> radius feel 0..max)
        val srcW = source.width.coerceAtLeast(1)
        val srcH = source.height.coerceAtLeast(1)
        val targetMaxDim = (220f - clamped * 168f).toInt().coerceIn(44, 220)
        val scale = (targetMaxDim.toFloat() / maxOf(srcW, srcH)).coerceAtMost(1f)
        val w = (srcW * scale).toInt().coerceIn(16, srcW)
        val h = (srcH * scale).toInt().coerceIn(16, srcH)

        val work = Bitmap.createScaledBitmap(source, w, h, true).let { bmp ->
            if (bmp.config != Bitmap.Config.ARGB_8888) {
                val argb = bmp.copy(Bitmap.Config.ARGB_8888, true)
                if (bmp !== source) bmp.recycle()
                argb
            } else if (!bmp.isMutable) {
                val mut = bmp.copy(Bitmap.Config.ARGB_8888, true)
                if (bmp !== source) bmp.recycle()
                mut
            } else {
                bmp
            }
        }

        val radius = (1f + clamped * 10f).toInt().coerceIn(1, 12)
        val pixels = IntArray(w * h)
        val temp = IntArray(w * h)
        work.getPixels(pixels, 0, w, 0, 0, w, h)

        repeat(2) {
            // Horizontal pass
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var a = 0
                    var count = 0
                    val x0 = (x - radius).coerceAtLeast(0)
                    val x1 = (x + radius).coerceAtMost(w - 1)
                    for (ix in x0..x1) {
                        val c = pixels[row + ix]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    temp[row + x] = ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
            // Vertical pass
            for (y in 0 until h) {
                val y0 = (y - radius).coerceAtLeast(0)
                val y1 = (y + radius).coerceAtMost(h - 1)
                for (x in 0 until w) {
                    var r = 0
                    var g = 0
                    var b = 0
                    var a = 0
                    var count = 0
                    for (iy in y0..y1) {
                        val c = temp[iy * w + x]
                        a += (c ushr 24) and 0xFF
                        r += (c ushr 16) and 0xFF
                        g += (c ushr 8) and 0xFF
                        b += c and 0xFF
                        count++
                    }
                    pixels[y * w + x] = ((a / count) shl 24) or ((r / count) shl 16) or ((g / count) shl 8) or (b / count)
                }
            }
        }

        work.setPixels(pixels, 0, w, 0, 0, w, h)
        return work
    }
}

