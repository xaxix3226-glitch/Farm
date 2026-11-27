package com.example.domain.caption

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.FontRepository

/**
 * Shared Canvas renderer for Hook Titles used identically by Studio live preview and Transformer export.
 * Draws in the top safe zone (10%..25% of frame height) and avoids overlapping captions.
 */
object HookTitleRenderer {

    private val bgPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    private val strokePaint by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    }
    private val textPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    private val pillRect by lazy { RectF() }

    fun resolveSafePositionY(hookTitle: HookTitle, captionPosY: Float, captionsEnabled: Boolean): Float {
        var targetY = hookTitle.positionY.coerceIn(0.10f, 0.25f)
        // Ensure at least 9% vertical separation if captions are also placed near the top
        if (captionsEnabled && kotlin.math.abs(targetY - captionPosY) < 0.09f) {
            targetY = if (captionPosY >= 0.19f) {
                (captionPosY - 0.09f).coerceIn(0.10f, 0.25f)
            } else {
                0.10f
            }
        }
        return targetY
    }

    fun isVisibleAt(hookTitle: HookTitle, timeMs: Long): Boolean {
        if (!hookTitle.enabled || hookTitle.text.isBlank()) return false
        return when (val dur = hookTitle.durationMode) {
            is HookTitleDuration.WholeClip -> true
            is HookTitleDuration.FirstSeconds -> timeMs in 0L..(dur.seconds.coerceAtLeast(1) * 1000L)
        }
    }

    fun drawHookTitle(
        context: Context,
        canvas: Canvas,
        hookTitle: HookTitle,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
        captionsEnabled: Boolean = true
    ) {
        if (!isVisibleAt(hookTitle, timeMs) || frameW <= 0 || frameH <= 0) return

        // Smooth 150ms fade-in/out for hook title
        var alpha = when (val dur = hookTitle.durationMode) {
            is HookTitleDuration.WholeClip -> 1.0f
            is HookTitleDuration.FirstSeconds -> {
                val endMs = dur.seconds.coerceAtLeast(1) * 1000L
                val remaining = (endMs - timeMs).coerceAtLeast(0L)
                if (remaining < 150L) (remaining / 150f).coerceIn(0f, 1f) else 1.0f
            }
        }
        if (timeMs < 120L) {
            alpha *= (timeMs.coerceAtLeast(0L) / 120f).coerceIn(0f, 1f)
        }
        val alphaInt = (alpha * 255).toInt().coerceIn(0, 255)
        if (alphaInt == 0) return

        val typeface = try {
            FontRepository.resolve(context, "inter_bold")
        } catch (t: Throwable) {
            AppErrorReporter.report("HookTitleRenderer.resolveFont", t, AppErrorSeverity.WARNING, showBanner = false)
            Typeface.DEFAULT_BOLD
        }
        val refH = frameW * 1.7777778f
        val fontSizePx = minOf(refH * 0.030f, frameH * 0.060f)
        textPaint.typeface = typeface
        textPaint.textSize = fontSizePx
        textPaint.textAlign = Paint.Align.CENTER

        // Wrap into at most 2 lines inside safe width
        val maxLineW = frameW * 0.82f
        val words = hookTitle.text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return

        val lines = mutableListOf<String>()
        var currentLine = ""
        for (w in words) {
            val candidate = if (currentLine.isEmpty()) w else "$currentLine $w"
            if (currentLine.isNotEmpty() && textPaint.measureText(candidate) > maxLineW && lines.size < 2) {
                lines.add(currentLine)
                currentLine = w
            } else {
                currentLine = candidate
            }
        }
        if (currentLine.isNotEmpty()) lines.add(currentLine)
        val displayLines = lines.take(2)

        val lineHeight = fontSizePx * 1.24f
        val totalTextH = displayLines.size * lineHeight
        val maxMeasuredW = displayLines.maxOfOrNull { textPaint.measureText(it) } ?: 0f

        val safeYFrac = resolveSafePositionY(hookTitle, captionPosY, captionsEnabled)
        val centerX = frameW * 0.5f
        val centerY = frameH * safeYFrac

        val padH = frameW * 0.032f
        val padV = fontSizePx * 0.36f
        val cornerRadius = fontSizePx * 0.42f

        when (hookTitle.style) {
            HookTitleStyle.WHITE_ON_BLACK_PILL -> {
                bgPaint.color = 0xE60D0E11.toInt()
                bgPaint.alpha = (alpha * 230).toInt().coerceIn(0, 255)
                pillRect.set(
                    centerX - maxMeasuredW / 2f - padH,
                    centerY - totalTextH / 2f - padV,
                    centerX + maxMeasuredW / 2f + padH,
                    centerY + totalTextH / 2f + padV
                )
                canvas.drawRoundRect(pillRect, cornerRadius, cornerRadius, bgPaint)

                textPaint.color = 0xFFF2F3F5.toInt()
                textPaint.alpha = alphaInt
                textPaint.clearShadowLayer()
                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                for (line in displayLines) {
                    canvas.drawText(line, centerX, y, textPaint)
                    y += lineHeight
                }
            }
            HookTitleStyle.BOLD_OUTLINE -> {
                strokePaint.typeface = typeface
                strokePaint.textSize = fontSizePx
                strokePaint.textAlign = Paint.Align.CENTER
                strokePaint.strokeWidth = fontSizePx * 0.22f
                strokePaint.color = 0xFF000000.toInt()
                strokePaint.alpha = alphaInt

                textPaint.color = 0xFFFFFFFF.toInt()
                textPaint.alpha = alphaInt
                textPaint.setShadowLayer(fontSizePx * 0.12f, 0f, fontSizePx * 0.09f, (alphaInt shl 24))

                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                for (line in displayLines) {
                    canvas.drawText(line, centerX, y, strokePaint)
                    canvas.drawText(line, centerX, y, textPaint)
                    y += lineHeight
                }
                textPaint.clearShadowLayer()
            }
            HookTitleStyle.YELLOW_BOX -> {
                bgPaint.color = 0xFFFFD400.toInt()
                bgPaint.alpha = alphaInt
                pillRect.set(
                    centerX - maxMeasuredW / 2f - padH,
                    centerY - totalTextH / 2f - padV,
                    centerX + maxMeasuredW / 2f + padH,
                    centerY + totalTextH / 2f + padV
                )
                canvas.drawRoundRect(pillRect, cornerRadius, cornerRadius, bgPaint)

                textPaint.color = 0xFF08130E.toInt()
                textPaint.alpha = alphaInt
                textPaint.clearShadowLayer()
                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                for (line in displayLines) {
                    canvas.drawText(line, centerX, y, textPaint)
                    y += lineHeight
                }
            }
        }
    }
}
