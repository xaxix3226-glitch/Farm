package com.example.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HookTitle
import com.example.domain.model.ManualBreaks
import com.example.domain.model.TextCard
import com.example.domain.model.Word
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity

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
    private val hookTitle: HookTitle = HookTitle()
) : BitmapOverlay() {

    private var reusableBitmap: Bitmap? = null
    private var reusableCanvas: Canvas? = null
    private var hasReportedDrawError: Boolean = false

    companion object {
        private val EMPTY_TRANSPARENT_BITMAP: Bitmap by lazy {
            Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.TRANSPARENT)
            }
        }
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val hasVisibleWords = settings.enabled && words.any { !it.outsideClip }
        val hasCards = textCards.any { it.enabled }
        val hasHook = hookTitle.enabled && hookTitle.text.isNotBlank()
        if (!hasVisibleWords && !hasCards && !hasHook) {
            return EMPTY_TRANSPARENT_BITMAP
        }

        val timeMs = presentationTimeUs / 1000L

        return try {
            if (reusableBitmap == null || reusableBitmap?.isRecycled == true) {
                reusableBitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
                reusableCanvas = Canvas(reusableBitmap!!)
            }

            val canvas = reusableCanvas ?: return EMPTY_TRANSPARENT_BITMAP
            // Reset to fully transparent for every presentation frame without reallocating
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)

            CaptionRenderer.drawCaptions(
                context = context,
                canvas = canvas,
                words = words,
                template = template,
                settings = settings,
                timeMs = timeMs,
                frameW = frameWidth,
                frameH = frameHeight,
                manualBreaks = manualBreaks,
                overrides = overrides,
                textCards = textCards,
                hookTitle = hookTitle
            )

            reusableBitmap!!
        } catch (e: OutOfMemoryError) {
            if (!hasReportedDrawError) {
                hasReportedDrawError = true
                AppErrorReporter.report("CaptionBitmapOverlay.getBitmap", e, AppErrorSeverity.ERROR, showBanner = true)
            }
            EMPTY_TRANSPARENT_BITMAP
        } catch (e: Exception) {
            if (!hasReportedDrawError) {
                hasReportedDrawError = true
                AppErrorReporter.report("CaptionBitmapOverlay.getBitmap", e, AppErrorSeverity.WARNING, showBanner = false)
            }
            EMPTY_TRANSPARENT_BITMAP
        }
    }

    override fun release() {
        try {
            reusableBitmap?.recycle()
            reusableBitmap = null
            reusableCanvas = null
        } catch (e: Exception) {
            AppErrorReporter.report("CaptionBitmapOverlay.release", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
