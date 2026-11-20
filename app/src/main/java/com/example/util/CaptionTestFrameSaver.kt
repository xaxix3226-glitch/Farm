package com.example.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.Word
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object CaptionTestFrameSaver {

    suspend fun saveTestFrame(
        context: Context,
        words: List<Word>,
        template: CaptionTemplate,
        settings: CaptionSettings,
        timeMs: Long
    ): Uri? = withContext(Dispatchers.IO) {
        val width = 1080
        val height = 1920
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Draw solid black background
        canvas.drawColor(Color.BLACK)

        // Render caption through the exact same pure drawCaptions function
        CaptionRenderer.drawCaptions(
            context = context,
            canvas = canvas,
            words = words,
            template = template,
            settings = settings,
            timeMs = timeMs,
            frameW = width,
            frameH = height
        )

        val fileName = "caption_parity_${System.currentTimeMillis()}.png"
        val contentValues = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Clip Farm")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        val itemUri = context.contentResolver.insert(collection, contentValues) ?: return@withContext null

        try {
            context.contentResolver.openOutputStream(itemUri)?.use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Images.Media.IS_PENDING, 0)
                context.contentResolver.update(itemUri, contentValues, null, null)
            }
            itemUri
        } catch (e: Exception) {
            AppErrorReporter.report("CaptionTestFrameSaver.saveTestFrame", e, AppErrorSeverity.ERROR, showBanner = true)
            null
        } finally {
            bitmap.recycle()
        }
    }
}
