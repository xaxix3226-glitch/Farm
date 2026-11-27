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
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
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

    // Dedicated bounded cache and pooled decoder for the Clip timeline strip
    private val maxTimelineCacheBytes = if (isLowRam) 2 * 1024 * 1024 else 4 * 1024 * 1024
    private val timelineStripCache = object : LruCache<Long, Bitmap>(maxTimelineCacheBytes) {
        override fun sizeOf(key: Long, bitmap: Bitmap): Int {
            return bitmap.allocationByteCount
        }
    }
    private val timelineLock = Any()
    private var timelineSourceUri: String? = null
    private var timelineRetriever: MediaMetadataRetriever? = null
    private val timelineDispatcher = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "clip-timeline-thumbs").apply { isDaemon = true }
    }.asCoroutineDispatcher()

    fun getCachedTimelineFrame(bucketMs: Long): Bitmap? = timelineStripCache.get(bucketMs)

    fun snapshotTimelineCache(): Map<Long, Bitmap> = timelineStripCache.snapshot()

    suspend fun getTimelineFrameAt(
        uriString: String,
        bucketMs: Long,
        targetWidth: Int = 112,
        targetHeight: Int = 64
    ): Bitmap? = withContext(timelineDispatcher) {
        coroutineContext.ensureActive()
        synchronized(timelineLock) {
            if (timelineSourceUri != uriString) {
                timelineStripCache.evictAll()
                releaseRetrieverLocked()
                timelineSourceUri = uriString
            }
        }
        timelineStripCache.get(bucketMs)?.let { return@withContext it }

        val effW = if (isLowRam) targetWidth.coerceAtMost(96) else targetWidth
        val effH = if (isLowRam) targetHeight.coerceAtMost(54) else targetHeight

        try {
            val retriever = ensureTimelineRetrieverLocked(uriString) ?: return@withContext null
            coroutineContext.ensureActive()
            val timeUs = bucketMs.coerceAtLeast(0L) * 1000L
            val frame: Bitmap? = synchronized(timelineLock) {
                if (timelineSourceUri != uriString) return@synchronized null
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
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
            }
            if (frame != null) {
                timelineStripCache.put(bucketMs, frame)
                return@withContext frame
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            timelineStripCache.evictAll()
            AppErrorReporter.report("ThumbnailRepository", oom, "Out of memory decoding timeline strip", severity = AppErrorSeverity.WARNING, showBanner = false)
        } catch (e: Exception) {
            // Invalid/missing source file in test or corrupt container; avoid spamming user banner per tile
            AppErrorReporter.report("ThumbnailRepository", e, "Timeline strip decode error: ${e.localizedMessage}", severity = AppErrorSeverity.WARNING, showBanner = false)
            synchronized(timelineLock) {
                releaseRetrieverLocked()
            }
        }
        null
    }

    /**
     * Frees cached thumbnails far outside the currently visible window to keep RAM usage low on 1h+ videos.
     */
    fun evictTimelineOutside(visibleStartMs: Long, visibleEndMs: Long) {
        val span = (visibleEndMs - visibleStartMs).coerceAtLeast(1_000L)
        val keepStart = (visibleStartMs - span).coerceAtLeast(0L)
        val keepEnd = visibleEndMs + span
        val snap = timelineStripCache.snapshot()
        for (key in snap.keys) {
            if (key < keepStart || key > keepEnd) {
                timelineStripCache.remove(key)
            }
        }
    }

    /**
     * Immediately releases full-length timeline thumbnails and the pooled MediaMetadataRetriever decoder.
     */
    fun clearTimelineCache() {
        timelineStripCache.evictAll()
        synchronized(timelineLock) {
            timelineSourceUri = null
            releaseRetrieverLocked()
        }
    }

    private fun ensureTimelineRetrieverLocked(uriString: String): MediaMetadataRetriever? {
        synchronized(timelineLock) {
            timelineRetriever?.let { return it }
            return try {
                val r = MediaMetadataRetriever()
                val uri = Uri.parse(uriString)
                if (uriString.startsWith("content://") || uriString.startsWith("file://")) {
                    r.setDataSource(context, uri)
                } else {
                    r.setDataSource(uriString)
                }
                timelineRetriever = r
                r
            } catch (e: Exception) {
                AppErrorReporter.report("ThumbnailRepository", e, "Unable to open video for timeline thumbnails: ${e.localizedMessage}", severity = AppErrorSeverity.WARNING, showBanner = false)
                null
            }
        }
    }

    private fun releaseRetrieverLocked() {
        try {
            timelineRetriever?.release()
        } catch (e: Exception) {
            AppErrorReporter.report("ThumbnailRepository", e, "Failed releasing timeline MediaMetadataRetriever", severity = AppErrorSeverity.WARNING, showBanner = false)
        } finally {
            timelineRetriever = null
        }
    }

    fun clear() {
        memoryCache.evictAll()
        clearTimelineCache()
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
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            clear()
            AppErrorReporter.report("ThumbnailRepository", oom, "Out of memory decoding thumbnail", severity = AppErrorSeverity.WARNING, showBanner = false)
        } catch (e: Exception) {
            AppErrorReporter.report("ThumbnailRepository", e, "Failed extracting frame thumbnail: ${e.localizedMessage}", severity = AppErrorSeverity.WARNING, showBanner = false)
        } finally {
            try {
                retriever?.release()
            } catch (e: Exception) {
                AppErrorReporter.report("ThumbnailRepository", e, "Failed releasing MediaMetadataRetriever", severity = AppErrorSeverity.WARNING, showBanner = false)
            }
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
        canvas.drawColor(Color.parseColor("#171915"))

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B6F26B")
            textSize = (height * 0.22f).coerceAtLeast(14f)
            textAlign = Paint.Align.CENTER
        }

        val totalSecs = timeMs / 1000
        val mins = totalSecs / 60
        val secs = totalSecs % 60
        val text = String.format("%d:%02d", mins, secs)

        // Draw waveform accent lines
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#262922")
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
