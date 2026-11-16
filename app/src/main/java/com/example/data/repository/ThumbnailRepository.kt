package com.example.data.repository

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

class ThumbnailRepository(private val context: Context) {

    private val isLowRam: Boolean = run {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    }
    private val maxCacheBytes = if (isLowRam) 4 * 1024 * 1024 else 8 * 1024 * 1024

    private val memoryCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, bitmap: Bitmap): Int {
            return bitmap.allocationByteCount
        }
    }

    fun clear() {
        memoryCache.evictAll()
    }

    suspend fun getFrameAt(
        uriString: String,
        timeMs: Long,
        targetWidth: Int = 320,
        targetHeight: Int = 180
    ): Bitmap? = withContext(Dispatchers.IO) {
        val effW = if (isLowRam) targetWidth.coerceAtMost(240) else targetWidth
        val effH = if (isLowRam) targetHeight.coerceAtMost(135) else targetHeight

        val cacheKey = "$uriString-$timeMs-$effW-$effH"
        memoryCache.get(cacheKey)?.let { return@withContext it }

        coroutineContext.ensureActive()

        var retriever: MediaMetadataRetriever? = null
        try {
            retriever = MediaMetadataRetriever()
            val uri = Uri.parse(uriString)

            if (uriString.startsWith("content://") || uriString.startsWith("file://")) {
                retriever.setDataSource(context, uri)
            } else {
                retriever.setDataSource(uriString)
            }

            coroutineContext.ensureActive()

            val timeUs = timeMs * 1000L
            val frame: Bitmap? = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    effW,
                    effH
                )
            } else {
                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { raw ->
                    val scaled = Bitmap.createScaledBitmap(raw, effW, effH, true)
                    if (scaled != raw) raw.recycle()
                    scaled
                }
            }

            if (frame != null) {
                memoryCache.put(cacheKey, frame)
                return@withContext frame
            }
        } catch (oom: OutOfMemoryError) {
            clear()
        } catch (e: Exception) {
            // Fallback for mock/sample clips or unreadable frames
        } finally {
            try {
                retriever?.release()
            } catch (ignored: Exception) { }
        }

        // Return a stylized placeholder frame with time badge
        val placeholder = createPlaceholderFrame(timeMs, effW, effH)
        memoryCache.put(cacheKey, placeholder)
        placeholder
    }

    private fun createPlaceholderFrame(timeMs: Long, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(
            width.coerceAtLeast(10),
            height.coerceAtLeast(10),
            Bitmap.Config.RGB_565
        )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#16181D"))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5BE49B")
            textSize = (height * 0.22f).coerceAtLeast(14f)
            textAlign = Paint.Align.CENTER
        }

        val totalSecs = timeMs / 1000
        val mins = totalSecs / 60
        val secs = totalSecs % 60
        val text = String.format("%d:%02d", mins, secs)

        // Draw waveform accent lines
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2A2E37")
            strokeWidth = 3f
        }
        for (i in 0 until 12) {
            val x = (width * (i + 1) / 13f)
            val h = (height * 0.35f * Math.sin(i.toDouble() + timeMs / 1000.0).toFloat().coerceAtLeast(0.1f))
            canvas.drawLine(x, height / 2f - h, x, height / 2f + h, linePaint)
        }

        val yPos = (height / 2f - (paint.descent() + paint.ascent()) / 2)
        canvas.drawText(text, width / 2f, yPos, paint)

        return bitmap
    }
}
