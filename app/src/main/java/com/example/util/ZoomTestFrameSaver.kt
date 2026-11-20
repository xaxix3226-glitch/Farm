package com.example.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.domain.model.ZoomMoment
import com.example.domain.zoom.ZoomMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ZoomTestFrameSaver {

    suspend fun saveZoomTestFrame(
        context: Context,
        moments: List<ZoomMoment>,
        timeMs: Long,
        width: Int = 1080,
        height: Int = 1920
    ): Uri? = withContext(Dispatchers.IO) {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Draw test backdrop pattern
        val bgPaint = Paint().apply { color = Color.rgb(24, 24, 27) }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Grid lines to visualize zoom
        val gridPaint = Paint().apply {
            color = Color.rgb(40, 40, 46)
            strokeWidth = 3f
        }
        val step = 100f
        var x = 0f
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = 0f
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }

        // 2. Evaluate Zoom State
        val zoom = ZoomMath.zoomStateAt(moments, timeMs)

        // 3. Draw simulated zoomed content rectangle
        canvas.save()
        val pivotX = zoom.focusX * width
        val pivotY = zoom.focusY * height
        canvas.scale(zoom.scale, zoom.scale, pivotX, pivotY)

        val targetCardPaint = Paint().apply {
            color = Color.rgb(250, 204, 21) // Yellow
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        val cardRect = RectF(width * 0.2f, height * 0.35f, width * 0.8f, height * 0.65f)
        canvas.drawRoundRect(cardRect, 24f, 24f, targetCardPaint)

        val textPaint = Paint().apply {
            color = Color.WHITE
            textSize = 42f
            textAlign = Paint.Align.CENTER
            isAntiAlias = true
        }
        canvas.drawText("CLIP FARM ZOOM TEST", width * 0.5f, height * 0.48f, textPaint)
        canvas.restore()

        // 4. Draw HUD diagnostics overlay (never zoomed)
        val hudPaint = Paint().apply {
            color = Color.argb(210, 0, 0, 0)
        }
        canvas.drawRect(40f, 60f, width - 40f, 320f, hudPaint)

        val hudBorder = Paint().apply {
            color = Color.rgb(250, 204, 21)
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRect(40f, 60f, width - 40f, 320f, hudBorder)

        val infoPaint = Paint().apply {
            color = Color.WHITE
            textSize = 34f
            isAntiAlias = true
        }
        canvas.drawText("Zoom Diagnostics HUD", 70f, 115f, Paint(infoPaint).apply {
            color = Color.rgb(250, 204, 21)
            isFakeBoldText = true
        })
        canvas.drawText("Timestamp: ${timeMs}ms (${TimeUtil.formatMs(timeMs)})", 70f, 165f, infoPaint)
        canvas.drawText(String.format("Scale: %.3fx", zoom.scale), 70f, 215f, infoPaint)
        canvas.drawText(String.format("Focus: (%.3f, %.3f)", zoom.focusX, zoom.focusY), 70f, 265f, infoPaint)

        // Save to Pictures/Clip Farm
        val fileName = "zoom_test_${timeMs}_${System.currentTimeMillis()}.png"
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
            AppErrorReporter.report("ZoomTestFrameSaver.saveZoomTestFrame", e, AppErrorSeverity.ERROR, showBanner = true)
            null
        } finally {
            bitmap.recycle()
        }
    }
}
