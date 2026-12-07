package com.example.domain.caption

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.example.domain.model.HookEntranceAnimation
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.FontRepository
import kotlin.math.abs

/**
 * Shared Canvas renderer for Hook Titles used identically by live preview, Hook step, and Transformer export.
 * Supports full custom styling (fonts, solid/gradient text & box colors, corner roundness, size, opacity,
 * top/middle/bottom/custom draggable coordinates, 2-6s duration capped to clip length, entrance animations,
 * bundled Noto Color Emoji runs), auto-wrap + shrink-to-fit for long hooks, and strict caption collision
 * resolution with warning reporting when both cannot fit without overlap.
 */
object HookTitleRenderer {

    private const val ENTRANCE_ANIM_MS = 240L
    private const val POP_ANIM_MS = 280L
    private const val EXIT_FADE_MS = 150L

    data class HookPlacementResult(
        val boundsPx: RectF?,
        val autoMoved: Boolean,
        val hasCollisionWarning: Boolean,
        val warningMessage: String? = null
    )

    private val bgPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    private val strokePaint by lazy {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            strokeCap = Paint.Cap.ROUND
        }
    }
    private val textPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    private val emojiPaint by lazy { Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL } }
    private val pillRect by lazy { RectF() }

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    fun resolvedDurationMs(hookTitle: HookTitle, clipDurationMs: Long? = null): Long? {
        val customSec = hookTitle.durationSec
        val requestedMs: Long? = if (customSec != null) {
            (customSec.coerceIn(2f, 6f) * 1000f).toLong()
        } else {
            when (val dur = hookTitle.durationMode) {
                is HookTitleDuration.WholeClip -> null
                is HookTitleDuration.FirstSeconds -> dur.seconds.coerceAtLeast(1) * 1000L
            }
        }
        if (clipDurationMs != null && clipDurationMs > 0L) {
            return if (requestedMs != null) minOf(requestedMs, clipDurationMs) else clipDurationMs
        }
        return requestedMs
    }

    fun resolveSafePositionY(hookTitle: HookTitle, captionPosY: Float, captionsEnabled: Boolean): Float {
        if (hasCustomPlacementOrStyle(hookTitle) && hookTitle.positionPreset != HookPositionPreset.TOP) {
            return resolveRawTargetYFrac(hookTitle)
        }
        var targetY = hookTitle.positionY.coerceIn(0.10f, 0.25f)
        if (captionsEnabled && abs(targetY - captionPosY) < 0.09f) {
            targetY = if (captionPosY >= 0.19f) {
                (captionPosY - 0.09f).coerceIn(0.10f, 0.25f)
            } else {
                0.10f
            }
        }
        return targetY
    }

    fun isVisibleAt(hookTitle: HookTitle, timeMs: Long, clipDurationMs: Long? = null): Boolean {
        if (!hookTitle.enabled || hookTitle.text.isBlank()) return false
        if (timeMs < 0L) return false
        if (clipDurationMs != null && clipDurationMs > 0L && timeMs > clipDurationMs) return false
        val endMs = resolvedDurationMs(hookTitle, clipDurationMs) ?: return true
        return timeMs in 0L..endMs
    }

    private fun hasCustomPlacementOrStyle(hookTitle: HookTitle): Boolean {
        return hookTitle.useCustomStyling ||
            hookTitle.positionPreset != HookPositionPreset.TOP ||
            hookTitle.fontId != null ||
            hookTitle.textGradientEndColor != null ||
            hookTitle.boxGradientEndColor != null ||
            !hookTitle.boxEnabled ||
            abs(hookTitle.sizeScale - 1.0f) > 0.001f ||
            abs(hookTitle.opacity - 1.0f) > 0.001f ||
            hookTitle.durationSec != null ||
            hookTitle.entranceAnimation != HookEntranceAnimation.FADE ||
            abs(hookTitle.positionX - 0.5f) > 0.001f ||
            abs(hookTitle.rotationDeg) > 0.05f
    }

    private fun resolveRawTargetYFrac(hookTitle: HookTitle): Float {
        return when (hookTitle.positionPreset) {
            HookPositionPreset.TOP -> if (hookTitle.useCustomStyling) {
                hookTitle.positionY.coerceIn(0.08f, 0.90f)
            } else {
                hookTitle.positionY.coerceIn(0.10f, 0.25f)
            }
            HookPositionPreset.MIDDLE -> if (hookTitle.positionY in 0.34f..0.66f) {
                hookTitle.positionY
            } else {
                HookPositionPreset.MIDDLE.defaultY
            }
            HookPositionPreset.BOTTOM -> if (hookTitle.positionY >= 0.65f) {
                hookTitle.positionY.coerceIn(0.65f, 0.90f)
            } else {
                HookPositionPreset.BOTTOM.defaultY
            }
            HookPositionPreset.CUSTOM -> hookTitle.positionY.coerceIn(0.08f, 0.90f)
        }
    }

    private data class HookTextRun(val text: String, val isEmoji: Boolean)

    private fun isEmojiCodePoint(cp: Int): Boolean {
        return cp in 0x1F000..0x1FAFF ||
            cp in 0x2600..0x27BF ||
            cp in 0x231A..0x23FF ||
            cp == 0x200D ||
            cp == 0xFE0F ||
            cp in 0x1F3FB..0x1F3FF
    }

    private fun segmentRuns(text: String): List<HookTextRun> {
        if (text.isEmpty()) return emptyList()
        val runs = mutableListOf<HookTextRun>()
        val sb = StringBuilder()
        var currentEmoji: Boolean? = null
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val charCount = Character.charCount(cp)
            val isEmoji = isEmojiCodePoint(cp)
            if (currentEmoji != null && currentEmoji != isEmoji && sb.isNotEmpty()) {
                runs.add(HookTextRun(sb.toString(), currentEmoji))
                sb.clear()
            }
            currentEmoji = isEmoji
            sb.appendCodePoint(cp)
            i += charCount
        }
        if (sb.isNotEmpty() && currentEmoji != null) {
            runs.add(HookTextRun(sb.toString(), currentEmoji))
        }
        return runs
    }

    private fun measureHookTextWidth(
        text: String,
        textPaint: Paint,
        emojiTypeface: Typeface?,
        fontSizePx: Float
    ): Float {
        val runs = segmentRuns(text)
        if (runs.isEmpty()) return 0f
        if (runs.size == 1 && !runs[0].isEmoji) {
            textPaint.textSize = fontSizePx
            return textPaint.measureText(text)
        }
        var total = 0f
        for (run in runs) {
            if (run.isEmoji) {
                val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = emojiTypeface ?: textPaint.typeface
                    textSize = fontSizePx * 0.96f
                }
                total += p.measureText(run.text)
            } else {
                textPaint.textSize = fontSizePx
                total += textPaint.measureText(run.text)
            }
        }
        return total
    }

    private data class MeasuredHookLayout(
        val typeface: Typeface,
        val emojiTypeface: Typeface?,
        val fontSizePx: Float,
        val displayLines: List<String>,
        val lineWidths: List<Float>,
        val lineHeight: Float,
        val totalTextH: Float,
        val boxHalfW: Float,
        val boxHalfH: Float,
        val padH: Float,
        val padV: Float,
        val cornerRadius: Float,
        val usesCustomStyle: Boolean
    )

    private fun wrapWordsForWidth(
        words: List<String>,
        paint: Paint,
        emojiTypeface: Typeface?,
        fontSizePx: Float,
        maxLineW: Float
    ): List<String> {
        val lines = mutableListOf<String>()
        var currentLine = ""

        fun splitOverlongToken(token: String): List<String> {
            if (measureHookTextWidth(token, paint, emojiTypeface, fontSizePx) <= maxLineW) {
                return listOf(token)
            }
            val chunks = mutableListOf<String>()
            val cur = StringBuilder()
            var i = 0
            while (i < token.length) {
                val cp = token.codePointAt(i)
                val len = Character.charCount(cp)
                val piece = token.substring(i, i + len)
                val candidate = cur.toString() + piece
                if (cur.isNotEmpty() && measureHookTextWidth(candidate, paint, emojiTypeface, fontSizePx) > maxLineW) {
                    chunks.add(cur.toString())
                    cur.clear()
                }
                cur.append(piece)
                i += len
            }
            if (cur.isNotEmpty()) chunks.add(cur.toString())
            return chunks
        }

        for (rawWord in words) {
            for (token in splitOverlongToken(rawWord)) {
                val candidate = if (currentLine.isEmpty()) token else "$currentLine $token"
                if (currentLine.isNotEmpty() &&
                    measureHookTextWidth(candidate, paint, emojiTypeface, fontSizePx) > maxLineW
                ) {
                    lines.add(currentLine)
                    currentLine = token
                } else {
                    currentLine = candidate
                }
            }
        }
        if (currentLine.isNotEmpty()) lines.add(currentLine)
        return lines
    }

    private fun measureHookLayout(
        context: Context,
        hookTitle: HookTitle,
        frameW: Int,
        frameH: Int
    ): MeasuredHookLayout? {
        val rawLines = hookTitle.text.trim().lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (rawLines.isEmpty() || frameW <= 0 || frameH <= 0) return null

        val usesCustom = hasCustomPlacementOrStyle(hookTitle)
        val requestedFontId = hookTitle.fontId?.takeIf { it.isNotBlank() } ?: "inter_bold"
        val typeface = try {
            FontRepository.resolve(context, requestedFontId)
        } catch (t: Throwable) {
            AppErrorReporter.report("HookTitleRenderer.resolveFont", t, AppErrorSeverity.WARNING, showBanner = true)
            Typeface.DEFAULT_BOLD
        }
        val emojiTypeface = FontRepository.resolveEmojiTypeface(context)

        val scale = hookTitle.sizeScale.coerceIn(0.5f, 2.0f)
        val refH = frameW * 1.7777778f
        var fontSizePx = minOf(refH * 0.030f, frameH * 0.060f) * scale
        val minFontSizePx = maxOf(8f, frameW * 0.020f)

        val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            textAlign = Paint.Align.CENTER
        }

        val maxLineW = frameW * 0.84f
        val maxBoxH = frameH * 0.36f
        val maxPreferredLines = if (usesCustom) 3 else 2

        var displayLines = emptyList<String>()
        var padH = 0f
        var padV = 0f
        var lineHeight = 0f
        var totalTextH = 0f
        var lineWidths = emptyList<Float>()

        // Iteratively wrap and shrink text until ALL words fit cleanly inside frame bounds (zero word drops)
        for (step in 0..10) {
            measurePaint.textSize = fontSizePx
            padH = frameW * 0.028f * (fontSizePx / (minOf(refH * 0.030f, frameH * 0.060f).coerceAtLeast(1f))).coerceIn(0.55f, 1.5f)
            padV = fontSizePx * 0.34f
            displayLines = rawLines.flatMap { rawLine ->
                val lineWords = rawLine.split(Regex("\\s+")).filter { it.isNotBlank() }
                wrapWordsForWidth(lineWords, measurePaint, emojiTypeface, fontSizePx, maxLineW)
            }
            lineHeight = fontSizePx * 1.24f
            totalTextH = displayLines.size * lineHeight
            lineWidths = displayLines.map { measureHookTextWidth(it, measurePaint, emojiTypeface, fontSizePx) }
            val maxMeasuredW = lineWidths.maxOrNull() ?: 0f
            val totalBoxH = totalTextH + padV * 2f
            val totalBoxW = maxMeasuredW + padH * 2f

            val fitsWidth = totalBoxW <= frameW * 0.92f
            val fitsHeight = totalBoxH <= maxBoxH
            val fitsPreferredLines = displayLines.size <= maxPreferredLines || totalBoxH <= frameH * 0.24f

            if (fitsWidth && fitsHeight && fitsPreferredLines) break
            if (fontSizePx <= minFontSizePx) break
            fontSizePx = (fontSizePx * 0.86f).coerceAtLeast(minFontSizePx)
        }

        val maxMeasuredW = lineWidths.maxOrNull()?.coerceAtMost(frameW * 0.88f) ?: 0f
        val minDim = minOf(frameW, frameH).toFloat()
        val cornerRadius = if (usesCustom) {
            (hookTitle.boxCornerRadiusDp.coerceIn(0f, 40f) / 360f) * minDim
        } else {
            fontSizePx * 0.42f
        }
        val boxHalfW = (maxMeasuredW * 0.5f + padH).coerceAtMost(frameW * 0.47f)
        val boxHalfH = (totalTextH * 0.5f + padV).coerceAtMost(frameH * 0.44f)

        return MeasuredHookLayout(
            typeface = typeface,
            emojiTypeface = emojiTypeface,
            fontSizePx = fontSizePx,
            displayLines = displayLines,
            lineWidths = lineWidths,
            lineHeight = lineHeight,
            totalTextH = totalTextH,
            boxHalfW = boxHalfW,
            boxHalfH = boxHalfH,
            padH = padH,
            padV = padV,
            cornerRadius = cornerRadius,
            usesCustomStyle = usesCustom
        )
    }

    private data class CenterResolution(
        val centerX: Float,
        val centerY: Float,
        val autoMoved: Boolean,
        val hasCollisionWarning: Boolean
    )

    private fun intersectionArea(a: RectF, b: RectF): Float {
        val left = maxOf(a.left, b.left)
        val top = maxOf(a.top, b.top)
        val right = minOf(a.right, b.right)
        val bottom = minOf(a.bottom, b.bottom)
        return if (right > left && bottom > top) (right - left) * (bottom - top) else 0f
    }

    private fun resolveNonCollidingCenter(
        measured: MeasuredHookLayout,
        hookTitle: HookTitle,
        frameW: Int,
        frameH: Int,
        captionPosY: Float,
        captionsEnabled: Boolean,
        captionAvoidRectPx: RectF?
    ): CenterResolution {
        val marginX = frameW * 0.04f
        val marginY = frameH * 0.04f
        val minCX = minOf(frameW * 0.5f, marginX + measured.boxHalfW)
        val maxCX = maxOf(frameW * 0.5f, frameW - marginX - measured.boxHalfW)
        val minCY = minOf(frameH * 0.5f, marginY + measured.boxHalfH)
        val maxCY = maxOf(frameH * 0.5f, frameH - marginY - measured.boxHalfH)

        val targetXFrac = if (measured.usesCustomStyle) hookTitle.positionX.coerceIn(0.10f, 0.90f) else 0.5f
        val centerX = (frameW * targetXFrac).coerceIn(minCX, maxCX)

        val targetYFrac = if (hookTitle.positionPreset == HookPositionPreset.TOP && !hookTitle.useCustomStyling && captionAvoidRectPx == null) {
            resolveSafePositionY(hookTitle, captionPosY, captionsEnabled)
        } else {
            resolveRawTargetYFrac(hookTitle)
        }
        val initialCenterY = (frameH * targetYFrac).coerceIn(minCY, maxCY)

        if (captionAvoidRectPx == null) {
            return CenterResolution(centerX, initialCenterY, autoMoved = false, hasCollisionWarning = false)
        }

        val sep = maxOf(14f, frameH * 0.022f)
        val paddedAvoid = RectF(
            captionAvoidRectPx.left - sep * 0.5f,
            captionAvoidRectPx.top - sep,
            captionAvoidRectPx.right + sep * 0.5f,
            captionAvoidRectPx.bottom + sep
        )
        fun rectAt(cy: Float): RectF = RectF(
            centerX - measured.boxHalfW,
            cy - measured.boxHalfH,
            centerX + measured.boxHalfW,
            cy + measured.boxHalfH
        )

        val currentRect = rectAt(initialCenterY)
        if (!RectF.intersects(currentRect, paddedAvoid)) {
            return CenterResolution(centerX, initialCenterY, autoMoved = false, hasCollisionWarning = false)
        }

        val aboveY = paddedAvoid.top - measured.boxHalfH
        val belowY = paddedAvoid.bottom + measured.boxHalfH
        val topZoneY = (frameH * 0.14f).coerceIn(minCY, maxCY)
        val midZoneY = (frameH * 0.48f).coerceIn(minCY, maxCY)
        val botZoneY = (frameH * 0.84f).coerceIn(minCY, maxCY)

        val orderedZoneCandidates = buildList {
            when (hookTitle.positionPreset) {
                HookPositionPreset.TOP -> {
                    add(aboveY); add(belowY); add(topZoneY); add(botZoneY); add(midZoneY)
                }
                HookPositionPreset.BOTTOM -> {
                    add(belowY); add(aboveY); add(botZoneY); add(topZoneY); add(midZoneY)
                }
                else -> {
                    if (abs(aboveY - initialCenterY) <= abs(belowY - initialCenterY)) {
                        add(aboveY); add(belowY)
                    } else {
                        add(belowY); add(aboveY)
                    }
                    add(topZoneY); add(botZoneY); add(midZoneY)
                }
            }
        }

        // 1. Find any strictly in-bounds candidate with zero collision with paddedAvoid
        for (candY in orderedZoneCandidates) {
            if (candY < minCY - 0.5f || candY > maxCY + 0.5f) continue
            val clampedY = candY.coerceIn(minCY, maxCY)
            if (!RectF.intersects(rectAt(clampedY), paddedAvoid)) {
                return CenterResolution(centerX, clampedY, autoMoved = true, hasCollisionWarning = false)
            }
        }

        // 2. Fallback: pick clamped edge minimizing actual overlap with raw captionAvoidRectPx;
        // if still overlapping captions, flag collision warning.
        val clampedCandidates = listOf(
            aboveY.coerceIn(minCY, maxCY),
            belowY.coerceIn(minCY, maxCY),
            minCY,
            maxCY
        )
        val bestY = clampedCandidates.minByOrNull { cy ->
            intersectionArea(rectAt(cy), captionAvoidRectPx) +
                intersectionArea(rectAt(cy), paddedAvoid) * 0.05f
        } ?: initialCenterY
        val stillOverlapsCaptions = RectF.intersects(rectAt(bestY), captionAvoidRectPx)
        return CenterResolution(
            centerX = centerX,
            centerY = bestY,
            autoMoved = abs(bestY - initialCenterY) > 2f,
            hasCollisionWarning = stillOverlapsCaptions
        )
    }

    /**
     * Resolves hook placement alongside caption bounds and reports whether the hook was auto-moved
     * to a free zone or whether both cannot fit without overlap ([HookPlacementResult.hasCollisionWarning]).
     */
    fun resolveHookPlacement(
        context: Context,
        hookTitle: HookTitle,
        frameW: Int,
        frameH: Int,
        captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
        captionsEnabled: Boolean = true,
        captionAvoidRectPx: RectF? = null
    ): HookPlacementResult {
        if (!hookTitle.enabled || hookTitle.text.isBlank() || frameW <= 0 || frameH <= 0) {
            return HookPlacementResult(null, autoMoved = false, hasCollisionWarning = false)
        }
        val measured = measureHookLayout(context, hookTitle, frameW, frameH)
            ?: return HookPlacementResult(null, autoMoved = false, hasCollisionWarning = false)
        val res = resolveNonCollidingCenter(
            measured = measured,
            hookTitle = hookTitle,
            frameW = frameW,
            frameH = frameH,
            captionPosY = captionPosY,
            captionsEnabled = captionsEnabled,
            captionAvoidRectPx = captionAvoidRectPx
        )
        val unrotated = RectF(
            res.centerX - measured.boxHalfW,
            res.centerY - measured.boxHalfH,
            res.centerX + measured.boxHalfW,
            res.centerY + measured.boxHalfH
        )
        val bounds = rotateRectAabb(unrotated, hookTitle.rotationDeg, res.centerX, res.centerY)
        val warnMsg = if (res.hasCollisionWarning) {
            "Hook and captions overlap — drag the hook or captions, or tap None."
        } else null
        return HookPlacementResult(
            boundsPx = bounds,
            autoMoved = res.autoMoved,
            hasCollisionWarning = res.hasCollisionWarning,
            warningMessage = warnMsg
        )
    }

    private fun rotateRectAabb(rect: RectF, deg: Float, cx: Float, cy: Float): RectF {
        if (abs(deg) <= 0.05f) return rect
        val rad = Math.toRadians(deg.toDouble())
        val cosA = kotlin.math.cos(rad).toFloat()
        val sinA = kotlin.math.sin(rad).toFloat()
        val corners = listOf(
            rect.left to rect.top,
            rect.right to rect.top,
            rect.right to rect.bottom,
            rect.left to rect.bottom
        )
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for ((px, py) in corners) {
            val dx = px - cx
            val dy = py - cy
            val rx = cx + dx * cosA - dy * sinA
            val ry = cy + dx * sinA + dy * cosA
            if (rx < minX) minX = rx
            if (rx > maxX) maxX = rx
            if (ry < minY) minY = ry
            if (ry > maxY) maxY = ry
        }
        return RectF(minX, minY, maxX, maxY)
    }

    /**
     * Computes exact on-frame bounding box of the rendered Hook Title in pixels after collision resolution.
     */
    fun computeHookBoundingBoxPx(
        context: Context,
        hookTitle: HookTitle,
        frameW: Int,
        frameH: Int,
        captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
        captionsEnabled: Boolean = true,
        captionAvoidRectPx: RectF? = null
    ): RectF? {
        return resolveHookPlacement(
            context = context,
            hookTitle = hookTitle,
            frameW = frameW,
            frameH = frameH,
            captionPosY = captionPosY,
            captionsEnabled = captionsEnabled,
            captionAvoidRectPx = captionAvoidRectPx
        ).boundsPx
    }

    /**
     * Computes normalized [0..1] hook bounding box for drag guides & overlap checks.
     */
    fun computeHookBoundingBoxNorm(
        context: Context,
        hookTitle: HookTitle,
        frameW: Int,
        frameH: Int,
        captionAvoidRectNorm: RectF? = null
    ): RectF? {
        if (frameW <= 0 || frameH <= 0) return null
        val avoidPx = captionAvoidRectNorm?.let {
            RectF(it.left * frameW, it.top * frameH, it.right * frameW, it.bottom * frameH)
        }
        val px = computeHookBoundingBoxPx(
            context = context,
            hookTitle = hookTitle,
            frameW = frameW,
            frameH = frameH,
            captionAvoidRectPx = avoidPx
        ) ?: return null
        return RectF(
            (px.left / frameW).coerceIn(0f, 1f),
            (px.top / frameH).coerceIn(0f, 1f),
            (px.right / frameW).coerceIn(0f, 1f),
            (px.bottom / frameH).coerceIn(0f, 1f)
        )
    }

    fun drawHookTitle(
        context: Context,
        canvas: Canvas,
        hookTitle: HookTitle,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
        captionsEnabled: Boolean = true,
        clipDurationMs: Long? = null
    ) {
        drawHookTitleAndGetBounds(
            context = context,
            canvas = canvas,
            hookTitle = hookTitle,
            timeMs = timeMs,
            frameW = frameW,
            frameH = frameH,
            captionPosY = captionPosY,
            captionsEnabled = captionsEnabled,
            captionAvoidRectPx = null,
            clipDurationMs = clipDurationMs
        )
    }

    /**
     * Draws the hook title with full style/animation support and returns its resolved bounding rect (or null if hidden).
     */
    fun drawHookTitleAndGetBounds(
        context: Context,
        canvas: Canvas,
        hookTitle: HookTitle,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        captionPosY: Float = CaptionSafeZones.DEFAULT_SAFE_CAPTION_Y,
        captionsEnabled: Boolean = true,
        captionAvoidRectPx: RectF? = null,
        clipDurationMs: Long? = null
    ): RectF? {
        if (!isVisibleAt(hookTitle, timeMs, clipDurationMs) || frameW <= 0 || frameH <= 0) return null

        val endMs = resolvedDurationMs(hookTitle, clipDurationMs)
        val exitAlpha = if (endMs != null) {
            val remaining = (endMs - timeMs).coerceAtLeast(0L)
            if (remaining < EXIT_FADE_MS) (remaining.toFloat() / EXIT_FADE_MS).coerceIn(0f, 1f) else 1.0f
        } else {
            1.0f
        }

        val measured = measureHookLayout(context, hookTitle, frameW, frameH) ?: return null
        val res = resolveNonCollidingCenter(
            measured = measured,
            hookTitle = hookTitle,
            frameW = frameW,
            frameH = frameH,
            captionPosY = captionPosY,
            captionsEnabled = captionsEnabled,
            captionAvoidRectPx = captionAvoidRectPx
        )
        val centerX = res.centerX
        val centerY = res.centerY

        var entranceAlpha = 1.0f
        var animScale = 1.0f
        var animTranslateY = 0f

        when (hookTitle.entranceAnimation) {
            HookEntranceAnimation.NONE -> Unit
            HookEntranceAnimation.FADE -> {
                if (timeMs < ENTRANCE_ANIM_MS) {
                    entranceAlpha = easeOutCubic(timeMs.coerceAtLeast(0L).toFloat() / ENTRANCE_ANIM_MS)
                }
            }
            HookEntranceAnimation.POP -> {
                if (timeMs < POP_ANIM_MS) {
                    val p = (timeMs.coerceAtLeast(0L).toFloat() / POP_ANIM_MS).coerceIn(0f, 1f)
                    entranceAlpha = easeOutCubic((p * 1.45f).coerceIn(0f, 1f))
                    animScale = if (p < 0.65f) {
                        val t = easeOutCubic(p / 0.65f)
                        0.68f + (1.09f - 0.68f) * t
                    } else {
                        val t = easeOutCubic((p - 0.65f) / 0.35f)
                        1.09f - (1.09f - 1.0f) * t
                    }
                }
            }
            HookEntranceAnimation.SLIDE -> {
                if (timeMs < ENTRANCE_ANIM_MS) {
                    val t = easeOutCubic(timeMs.coerceAtLeast(0L).toFloat() / ENTRANCE_ANIM_MS)
                    entranceAlpha = t
                    val slideDist = frameH * 0.045f
                    val dir = if (centerY > frameH * 0.55f) 1f else -1f
                    animTranslateY = (1f - t) * slideDist * dir
                }
            }
        }

        val userOpacity = hookTitle.opacity.coerceIn(0f, 1f)
        val combinedAlpha = (entranceAlpha * exitAlpha * userOpacity).coerceIn(0f, 1f)
        val alphaInt = (combinedAlpha * 255).toInt().coerceIn(0, 255)
        if (alphaInt == 0) return null

        val finalRect = RectF(
            centerX - measured.boxHalfW,
            centerY - measured.boxHalfH,
            centerX + measured.boxHalfW,
            centerY + measured.boxHalfH
        )

        canvas.save()
        if (abs(animTranslateY) > 0.01f) {
            canvas.translate(0f, animTranslateY)
        }
        if (abs(animScale - 1.0f) > 0.001f) {
            canvas.scale(animScale, animScale, centerX, centerY)
        }
        if (abs(hookTitle.rotationDeg) > 0.05f) {
            canvas.rotate(hookTitle.rotationDeg, centerX, centerY)
        }

        textPaint.typeface = measured.typeface
        textPaint.textSize = measured.fontSizePx
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.clearShadowLayer()
        textPaint.shader = null
        bgPaint.shader = null

        if (!measured.usesCustomStyle) {
            drawLegacyStyle(canvas, hookTitle, measured, centerX, centerY, combinedAlpha, alphaInt)
        } else {
            drawCustomStyle(canvas, hookTitle, measured, finalRect, centerX, centerY, combinedAlpha, alphaInt)
        }

        textPaint.shader = null
        textPaint.clearShadowLayer()
        bgPaint.shader = null
        canvas.restore()

        return rotateRectAabb(finalRect, hookTitle.rotationDeg, centerX, centerY)
    }

    private fun drawLineWithEmojiRuns(
        canvas: Canvas,
        line: String,
        lineWidth: Float,
        centerX: Float,
        baselineY: Float,
        measured: MeasuredHookLayout,
        alphaInt: Int,
        drawStroke: Boolean = false
    ) {
        val runs = segmentRuns(line)
        if (runs.isEmpty()) return
        if (runs.size == 1 && !runs[0].isEmoji) {
            if (drawStroke) canvas.drawText(line, centerX, baselineY, strokePaint)
            else canvas.drawText(line, centerX, baselineY, textPaint)
            return
        }

        val prevTextAlign = textPaint.textAlign
        val prevStrokeAlign = strokePaint.textAlign
        textPaint.textAlign = Paint.Align.LEFT
        strokePaint.textAlign = Paint.Align.LEFT

        var x = centerX - lineWidth * 0.5f
        for (run in runs) {
            if (run.isEmoji) {
                emojiPaint.apply {
                    typeface = measured.emojiTypeface ?: measured.typeface
                    textSize = measured.fontSizePx * 0.96f
                    color = 0xFFFFFFFF.toInt()
                    alpha = alphaInt
                }
                if (!drawStroke) {
                    canvas.drawText(run.text, x, baselineY, emojiPaint)
                }
                x += emojiPaint.measureText(run.text)
            } else {
                if (drawStroke) {
                    canvas.drawText(run.text, x, baselineY, strokePaint)
                    x += strokePaint.measureText(run.text)
                } else {
                    canvas.drawText(run.text, x, baselineY, textPaint)
                    x += textPaint.measureText(run.text)
                }
            }
        }
        textPaint.textAlign = prevTextAlign
        strokePaint.textAlign = prevStrokeAlign
    }

    private fun drawLegacyStyle(
        canvas: Canvas,
        hookTitle: HookTitle,
        measured: MeasuredHookLayout,
        centerX: Float,
        centerY: Float,
        combinedAlpha: Float,
        alphaInt: Int
    ) {
        val fontSizePx = measured.fontSizePx
        val totalTextH = measured.totalTextH
        val lineHeight = measured.lineHeight
        when (hookTitle.style) {
            HookTitleStyle.WHITE_ON_BLACK_PILL -> {
                bgPaint.color = 0xE60D0E11.toInt()
                bgPaint.alpha = (combinedAlpha * 230).toInt().coerceIn(0, 255)
                pillRect.set(
                    centerX - measured.boxHalfW,
                    centerY - measured.boxHalfH,
                    centerX + measured.boxHalfW,
                    centerY + measured.boxHalfH
                )
                canvas.drawRoundRect(pillRect, measured.cornerRadius, measured.cornerRadius, bgPaint)

                textPaint.color = 0xFFF2F3F5.toInt()
                textPaint.alpha = alphaInt
                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                measured.displayLines.forEachIndexed { idx, line ->
                    drawLineWithEmojiRuns(canvas, line, measured.lineWidths[idx], centerX, y, measured, alphaInt)
                    y += lineHeight
                }
            }
            HookTitleStyle.BOLD_OUTLINE -> {
                strokePaint.typeface = measured.typeface
                strokePaint.textSize = fontSizePx
                strokePaint.textAlign = Paint.Align.CENTER
                strokePaint.strokeWidth = fontSizePx * 0.22f
                strokePaint.color = 0xFF000000.toInt()
                strokePaint.alpha = alphaInt

                textPaint.color = 0xFFFFFFFF.toInt()
                textPaint.alpha = alphaInt
                textPaint.setShadowLayer(fontSizePx * 0.12f, 0f, fontSizePx * 0.09f, (alphaInt shl 24))

                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                measured.displayLines.forEachIndexed { idx, line ->
                    val w = measured.lineWidths[idx]
                    drawLineWithEmojiRuns(canvas, line, w, centerX, y, measured, alphaInt, drawStroke = true)
                    drawLineWithEmojiRuns(canvas, line, w, centerX, y, measured, alphaInt, drawStroke = false)
                    y += lineHeight
                }
            }
            HookTitleStyle.YELLOW_BOX -> {
                bgPaint.color = 0xFFFFD400.toInt()
                bgPaint.alpha = alphaInt
                pillRect.set(
                    centerX - measured.boxHalfW,
                    centerY - measured.boxHalfH,
                    centerX + measured.boxHalfW,
                    centerY + measured.boxHalfH
                )
                canvas.drawRoundRect(pillRect, measured.cornerRadius, measured.cornerRadius, bgPaint)

                textPaint.color = 0xFF08130E.toInt()
                textPaint.alpha = alphaInt
                var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
                measured.displayLines.forEachIndexed { idx, line ->
                    drawLineWithEmojiRuns(canvas, line, measured.lineWidths[idx], centerX, y, measured, alphaInt)
                    y += lineHeight
                }
            }
        }
    }

    private fun drawCustomStyle(
        canvas: Canvas,
        hookTitle: HookTitle,
        measured: MeasuredHookLayout,
        boxBounds: RectF,
        centerX: Float,
        centerY: Float,
        combinedAlpha: Float,
        alphaInt: Int
    ) {
        val fontSizePx = measured.fontSizePx
        val totalTextH = measured.totalTextH
        val lineHeight = measured.lineHeight

        if (hookTitle.boxEnabled) {
            val boxStartCol = hookTitle.boxColor.toInt()
            val boxBaseAlpha = ((boxStartCol ushr 24) and 0xFF).let { if (it == 0) 230 else it }
            val boxFinalAlpha = ((boxBaseAlpha / 255f) * combinedAlpha * 255f).toInt().coerceIn(0, 255)
            val boxGradEnd = hookTitle.boxGradientEndColor
            if (boxGradEnd != null) {
                bgPaint.shader = LinearGradient(
                    boxBounds.left,
                    boxBounds.top,
                    boxBounds.right,
                    boxBounds.bottom,
                    boxStartCol or 0xFF000000.toInt(),
                    boxGradEnd.toInt() or 0xFF000000.toInt(),
                    Shader.TileMode.CLAMP
                )
            } else {
                bgPaint.shader = null
                bgPaint.color = boxStartCol
            }
            bgPaint.alpha = boxFinalAlpha
            canvas.drawRoundRect(boxBounds, measured.cornerRadius, measured.cornerRadius, bgPaint)
            bgPaint.shader = null
        } else {
            strokePaint.typeface = measured.typeface
            strokePaint.textSize = fontSizePx
            strokePaint.textAlign = Paint.Align.CENTER
            strokePaint.strokeWidth = fontSizePx * 0.19f
            strokePaint.color = 0xFF000000.toInt()
            strokePaint.alpha = alphaInt
            var strokeY = centerY - totalTextH / 2f + fontSizePx * 0.86f
            measured.displayLines.forEachIndexed { idx, line ->
                drawLineWithEmojiRuns(canvas, line, measured.lineWidths[idx], centerX, strokeY, measured, alphaInt, drawStroke = true)
                strokeY += lineHeight
            }
            textPaint.setShadowLayer(fontSizePx * 0.10f, 0f, fontSizePx * 0.07f, (alphaInt shl 24))
        }

        val textStartCol = hookTitle.textColor.toInt()
        val textGradEnd = hookTitle.textGradientEndColor
        if (textGradEnd != null) {
            textPaint.shader = LinearGradient(
                boxBounds.left,
                centerY - totalTextH / 2f,
                boxBounds.right,
                centerY + totalTextH / 2f,
                textStartCol or 0xFF000000.toInt(),
                textGradEnd.toInt() or 0xFF000000.toInt(),
                Shader.TileMode.CLAMP
            )
        } else {
            textPaint.shader = null
            textPaint.color = textStartCol
        }
        textPaint.alpha = alphaInt

        var y = centerY - totalTextH / 2f + fontSizePx * 0.86f
        measured.displayLines.forEachIndexed { idx, line ->
            drawLineWithEmojiRuns(canvas, line, measured.lineWidths[idx], centerX, y, measured, alphaInt, drawStroke = false)
            y += lineHeight
        }
    }
}
