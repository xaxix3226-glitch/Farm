package com.example.export

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.core.graphics.ColorUtils
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.Background
import com.example.domain.model.CaptionBehaviorSettings
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HookTitle
import com.example.domain.model.Layout
import com.example.domain.model.ManualBreaks
import com.example.domain.model.TextCard
import com.example.domain.model.Word
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import java.io.File
import kotlin.math.roundToInt

@OptIn(UnstableApi::class)
class CaptionBitmapOverlay(
    private val context: Context,
    private val words: List<Word>,
    private val template: CaptionTemplate,
    private val settings: CaptionSettings,
    private val frameWidth: Int = 1080,
    private val frameHeight: Int = 1920,
    private val manualBreaks: ManualBreaks = ManualBreaks(),
    private val overrides: CaptionStyleOverrides? = null,
    private val textCards: List<TextCard> = emptyList(),
    private val hookTitle: HookTitle = HookTitle(),
    private val sourceUriString: String? = null,
    private val clipStartMs: Long = 0L,
    private val clipDurationMs: Long? = null,
    private val layout: Layout? = null,
    private val clipBehavior: CaptionBehaviorSettings? = null
) : BitmapOverlay() {

    private var reusableBitmap: Bitmap? = null
    private var reusableCanvas: Canvas? = null
    private var hasReportedDrawError: Boolean = false
    private var activeScale: Float = computeOverlayResolutionScale(context, frameWidth, frameHeight)
    private var retriever: MediaMetadataRetriever? = null
    private var retrieverFailed: Boolean = false
    private val luminanceBucketCache = LruCache<Long, Float>(16)

    companion object {
        private const val LOW_RAM_BYTES_THRESHOLD = 6_500_000_000L

        private val EMPTY_TRANSPARENT_BITMAP: Bitmap by lazy {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
            }
        }

        fun isLowRamDevice(context: Context): Boolean {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            if (am.isLowRamDevice) return true
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            return memInfo.totalMem in 1L..LOW_RAM_BYTES_THRESHOLD
        }

        fun computeOverlayResolutionScale(context: Context, frameWidth: Int, frameHeight: Int): Float {
            if (!isLowRamDevice(context)) return 1.0f
            return if (maxOf(frameWidth, frameHeight) > 1280) 0.75f else 1.0f
        }

        fun sampleBitmapRegionLuminance(bitmap: Bitmap, normCenterX: Float, normCenterY: Float): Float {
            val w = bitmap.width
            val h = bitmap.height
            if (w <= 0 || h <= 0) return 0.25f
            val left = ((normCenterX - 0.28f) * w).roundToInt().coerceIn(0, w - 1)
            val right = ((normCenterX + 0.28f) * w).roundToInt().coerceIn(left + 1, w)
            val top = ((normCenterY - 0.08f) * h).roundToInt().coerceIn(0, h - 1)
            val bottom = ((normCenterY + 0.08f) * h).roundToInt().coerceIn(top + 1, h)
            val stepX = maxOf(1, (right - left) / 16)
            val stepY = maxOf(1, (bottom - top) / 8)

            var lumSum = 0.0
            var count = 0
            var y = top
            while (y < bottom) {
                var x = left
                while (x < right) {
                    val px = bitmap.getPixel(x, y)
                    lumSum += ColorUtils.calculateLuminance(px)
                    count++
                    x += stepX
                }
                y += stepY
            }
            return if (count > 0) (lumSum / count).toFloat().coerceIn(0f, 1f) else 0.25f
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = presentationTimeUs / 1000L
        val hasVisibleWords = settings.enabled && words.any { !it.outsideClip }
        val hasCards = textCards.any { it.enabled }
        val hasHook = com.example.domain.caption.HookTitleRenderer.isVisibleAt(hookTitle, timeMs, clipDurationMs)
        if (!hasVisibleWords && !hasCards && !hasHook) {
            return EMPTY_TRANSPARENT_BITMAP
        }

        val bgLuminance = resolveBackgroundLuminance(timeMs)

        return renderAtCurrentScale(timeMs, bgLuminance, allowOomRetry = true)
    }

    private fun renderAtCurrentScale(
        timeMs: Long,
        bgLuminance: Float?,
        allowOomRetry: Boolean
    ): Bitmap {
        val renderW = (frameWidth * activeScale).roundToInt().coerceAtLeast(16)
        val renderH = (frameHeight * activeScale).roundToInt().coerceAtLeast(16)
        return try {
            if (reusableBitmap == null ||
                reusableBitmap?.isRecycled == true ||
                reusableBitmap?.width != renderW ||
                reusableBitmap?.height != renderH
            ) {
                reusableBitmap?.recycle()
                reusableBitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                reusableCanvas = Canvas(reusableBitmap!!)
            }

            val canvas = reusableCanvas ?: return EMPTY_TRANSPARENT_BITMAP
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            CaptionRenderer.drawCaptions(
                context = context,
                canvas = canvas,
                words = words,
                template = template,
                settings = settings,
                timeMs = timeMs,
                frameW = renderW,
                frameH = renderH,
                manualBreaks = manualBreaks,
                overrides = overrides,
                textCards = textCards,
                hookTitle = hookTitle,
                backgroundLuminance = bgLuminance,
                clipDurationMs = clipDurationMs,
                clipBehavior = clipBehavior
            )

            reusableBitmap!!
        } catch (e: OutOfMemoryError) {
            reusableBitmap?.recycle()
            reusableBitmap = null
            reusableCanvas = null
            if (allowOomRetry && activeScale > 0.51f) {
                activeScale = 0.5f
                return renderAtCurrentScale(timeMs, bgLuminance, allowOomRetry = false)
            }
            if (!hasReportedDrawError) {
                hasReportedDrawError = true
                AppErrorReporter.report("CaptionBitmapOverlay.getBitmap", e, AppErrorSeverity.ERROR, showBanner = true)
            }
            EMPTY_TRANSPARENT_BITMAP
        } catch (e: Exception) {
            if (!hasReportedDrawError) {
                hasReportedDrawError = true
                AppErrorReporter.report("CaptionBitmapOverlay.getBitmap", e, AppErrorSeverity.WARNING, showBanner = true)
            }
            EMPTY_TRANSPARENT_BITMAP
        }
    }

    private fun resolveBackgroundLuminance(timeMs: Long): Float? {
        val autoContrastOn = overrides?.autoContrast ?: settings.autoContrast
        if (!autoContrastOn) return null

        val bucket = timeMs / 500L
        luminanceBucketCache.get(bucket)?.let { return it }

        // If background is solid behind caption area on canvas layout, check solid luminance first
        val bg = when (layout) {
            is Layout.Canvas -> layout.background
            is Layout.Fit -> layout.background
            else -> Background.None
        }
        if (bg is Background.Color) {
            val c = bg.argb.toInt()
            val posY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
            if (posY > 0.78f || posY < 0.22f) {
                val lum = ColorUtils.calculateLuminance(c).toFloat()
                luminanceBucketCache.put(bucket, lum)
                return lum
            }
        }

        val sourceMs = (clipStartMs + timeMs).coerceAtLeast(0L)
        if (sourceUriString.isNullOrBlank() || retrieverFailed) return null
        return try {
            val mmr = retriever ?: MediaMetadataRetriever().also { r ->
                val uri = Uri.parse(sourceUriString)
                when {
                    uri.scheme == "file" && uri.path != null -> r.setDataSource(uri.path)
                    File(sourceUriString).exists() -> r.setDataSource(sourceUriString)
                    else -> r.setDataSource(context, uri)
                }
                retriever = r
            }
            val frameBmp = mmr.getFrameAtTime(sourceMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            if (frameBmp != null) {
                val posX = overrides?.positionX ?: settings.positionX
                val posY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
                val lum = sampleBitmapRegionLuminance(frameBmp, posX, posY)
                frameBmp.recycle()
                luminanceBucketCache.put(bucket, lum)
                lum
            } else {
                null
            }
        } catch (t: Throwable) {
            retrieverFailed = true
            AppErrorReporter.report("CaptionBitmapOverlay.resolveBackgroundLuminance", t, AppErrorSeverity.WARNING, showBanner = true)
            null
        }
    }

    override fun release() {
        try {
            reusableBitmap?.recycle()
            reusableBitmap = null
            reusableCanvas = null
            runCatching { retriever?.release() }
            retriever = null
            luminanceBucketCache.evictAll()
            CaptionRenderer.releaseExportBuffers()
        } catch (e: Exception) {
            AppErrorReporter.report("CaptionBitmapOverlay.release", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
