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
import com.example.data.repository.ThumbnailRepository
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.AspectRatio
import com.example.domain.model.Clip
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.zoom.ZoomMath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object ReviewTestFrameSaver {

    suspend fun saveReviewTestFrame(
        context: Context,
        thumbnailRepository: ThumbnailRepository,
        sourceUriString: String,
        clip: Clip,
        settings: JobSettings,
        presentationTimeMs: Long
    ): Uri? = withContext(Dispatchers.IO) {
        val (outputW, outputH) = com.example.domain.layout.SharpnessMeter.outputDimensions(
            settings.resolution,
            settings.aspect
        )

        val bitmap = Bitmap.createBitmap(outputW, outputH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // 1. Clear background
        canvas.drawColor(Color.BLACK)

        // 2. Fetch source frame
        val absoluteSourceMs = (clip.startMs + presentationTimeMs).coerceIn(clip.startMs, clip.endMs)
        val sourceFrame = thumbnailRepository.getFrameAt(sourceUriString, absoluteSourceMs, 1280, 720)

        // 3. Draw layout & zoom
        val activeLayout = clip.layoutOverride ?: settings.layout
        val zoom = ZoomMath.zoomStateAt(clip.zoomMoments, presentationTimeMs)

        canvas.save()
        val pivotX = zoom.focusX * outputW
        val pivotY = zoom.focusY * outputH
        canvas.scale(zoom.scale, zoom.scale, pivotX, pivotY)

        if (sourceFrame != null) {
            when (activeLayout) {
                is Layout.Fill -> {
                    // Center-crop or pan into frame
                    val srcRect = Rect(0, 0, sourceFrame.width, sourceFrame.height)
                    val dstRect = Rect(0, 0, outputW, outputH)
                    canvas.drawBitmap(sourceFrame, srcRect, dstRect, null)
                }
                is Layout.Fit -> {
                    // Fit with black/blur background
                    val scale = (outputW.toFloat() / sourceFrame.width).coerceAtMost(outputH.toFloat() / sourceFrame.height) * activeLayout.foregroundScale
                    val drawW = sourceFrame.width * scale
                    val drawH = sourceFrame.height * scale
                    val left = (outputW - drawW) / 2f
                    val top = (outputH - drawH) / 2f + (activeLayout.offsetY * outputH)
                    canvas.drawBitmap(sourceFrame, null, RectF(left, top, left + drawW, top + drawH), null)
                }
                is Layout.Split -> {
                    val dstRect = Rect(0, 0, outputW, outputH)
                    canvas.drawBitmap(sourceFrame, null, dstRect, null)
                }
            }
        }
        canvas.restore()

        // 4. Render Captions overlay using shared drawCaptions
        val clipTimeMs = presentationTimeMs.coerceIn(0L, clip.endMs - clip.startMs)
        val template = com.example.domain.caption.BuiltInTemplates.getById(settings.captionSettings.templateId)
        CaptionRenderer.drawCaptions(
            context = context,
            canvas = canvas,
            words = clip.words,
            template = template,
            settings = settings.captionSettings,
            timeMs = clipTimeMs,
            frameW = outputW,
            frameH = outputH,
            selectedWordIndices = emptySet(),
            manualBreaks = clip.manualBreaks
        )

        // 5. Save to MediaStore
        val filename = "ClipFarm_Review_${System.currentTimeMillis()}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Clip Farm")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            resolver.openOutputStream(uri)?.use { stream ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }
        uri
    }
}
