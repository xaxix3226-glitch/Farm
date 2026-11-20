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
}
