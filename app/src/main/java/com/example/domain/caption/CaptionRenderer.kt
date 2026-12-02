package com.example.domain.caption

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.BackgroundMode
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.ManualBreaks
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.model.Word
import com.example.domain.transcription.ProfanityFilter
import com.example.domain.transcription.TranscriptionLanguages
import com.example.util.FontRepository
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

object CaptionRenderer {

    private const val REFERENCE_ASPECT_9_16 = 16f / 9f
    private const val MAX_FRAME_WIDTH_FRACTION = 0.90f
    private const val MIN_AUTO_SHRINK_FACTOR = 0.55f
    private const val CONTRAST_THRESHOLD_WCAG = 4.5

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        textAlign = Paint.Align.LEFT
    }
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cardTextPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val underlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xFFB6F26B.toInt()
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
    }
    private val bitmapBlitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val measurePaintLocal = ThreadLocal.withInitial {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = Paint.Align.LEFT
        }
    }
    private val offscreenLayerLocal = ThreadLocal<OffscreenBlurLayer?>()
    private val boxRect = RectF()
    private val selectionRect = RectF()

    private class OffscreenBlurLayer(val width: Int, val height: Int) {
        val bitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas: Canvas = Canvas(bitmap)
        var pixelBuffer: IntArray = IntArray(0)
        var scratchBuffer: IntArray = IntArray(0)
    }

    private var lastWordsHash: Int = 0
    private var lastTemplateId: String? = null
    private var lastManualBreaksHash: Int = 0
    private var lastSyncMs: Long = 0L
    private var lastMaxWords: Int = 0
    private var lastIs916: Boolean = false
    private var lastRemovePunct: Boolean = true
    private var cachedGroups: List<CaptionGroup> = emptyList()

    private val layoutCache = LruCache<Int, ComputedCaptionLayout>(24)
    private val emojiRunsCache = LruCache<String, List<TextRun>>(256)

    data class TextRun(
        val text: String,
        val isEmoji: Boolean
    )

    data class EmojiPlacement(
        val wordIndex: Int,
        val emoji: String,
        val centerX: Float,
        val centerY: Float,
        val fontSizePx: Float,
        val alpha: Float,
        val scale: Float,
        val bounds: RectF
    )

    internal data class EmojiRenderInspection(
        val wordRects: List<RectF>,
        val emojiPlacements: List<EmojiPlacement>,
        val hookBounds: RectF? = null
    )

    internal data class RenderWord(
        val localIndex: Int,
        val globalIndex: Int,
        val rawWord: Word,
        val displayText: String,
        val runs: List<TextRun>,
        val hasEmoji: Boolean,
        val isActive: Boolean,
        val isSelected: Boolean,
        val isKeyWord: Boolean,
        val fontSizePx: Float,
        val typeface: Typeface,
        val emojiTypeface: Typeface?,
        val letterSpacingEm: Float,
        val fakeBold: Boolean,
        val textScaleX: Float,
        val glyphWidth: Float,
        val outlineStrokePx: Float,
        val shadowDxPx: Float,
        val leftPad: Float,
        val width: Float,
        val height: Float,
        val x: Float = 0f,
        val color: Int,
        val inactiveColor: Int,
        val highlightColor: Int,
        val hasActiveBox: Boolean,
        val hasUnderline: Boolean,
        val tiltDeg: Float,
        val timelineState: WordTimelineState
    ) {
        val boxLeft: Float get() = x
        val boxRight: Float get() = x + width
        val inkLeft: Float get() = x + leftPad - outlineStrokePx * 0.5f + minOf(0f, shadowDxPx)
        val inkRight: Float get() = x + leftPad + glyphWidth + outlineStrokePx * 0.5f + maxOf(0f, shadowDxPx)
    }

    internal data class RenderLine(
        val words: List<RenderWord>,
        val gap: Float,
        val minGap: Float,
        val totalWidth: Float,
        val maxHeight: Float,
        val isRtl: Boolean = false
    )

    internal data class ComputedCaptionLayout(
        val lines: List<RenderLine>,
        val totalBlockHeight: Float,
        val lineSpacingMult: Float,
        val baseFontSizePx: Float,
        val shrinkFactor: Float,
        val outlineCol: Long,
        val outlineStrokePx: Float,
        val outlineOp: Float,
        val hasOutline: Boolean,
        val shadowColorLong: Long,
        val shadowOpacity: Float,
        val shadowBlurPx: Float,
        val shadowDxPx: Float,
        val shadowDyPx: Float,
        val hasShadow: Boolean,
        val bgMode: BackgroundMode,
        val bgColor: Long,
        val bgOpacity: Float,
        val bgCornerRadiusPx: Float,
        val bgPadHPx: Float,
        val bgPadVPx: Float,
        val glowEnabled: Boolean,
        val glowColor: Long,
        val glowStrength: Float,
        val autoContrastApplied: Boolean = false,
        val isRtl: Boolean = false
    )

    fun clearCache() {
        cachedGroups = emptyList()
        lastWordsHash = 0
        lastTemplateId = null
        layoutCache.evictAll()
        emojiRunsCache.evictAll()
    }

    /**
     * Strips commas, periods, semicolons, colons, outer quotes, brackets, and dashes when [showPunctuation] is false.
     */
    fun formatPunctuation(wordText: String, showPunctuation: Boolean): String {
        return CaptionGrouper.stripPunctuationToken(wordText, removePunctuation = !showPunctuation)
    }

    /**
     * Locale-aware caption casing supporting ORIGINAL, UPPER, LOWER, and TITLE ("Capitalize Each Word").
     * Preserves abbreviations (AI, USA), numbers/units (10x, $5, 3.5), accents, and emojis.
     */
    fun formatTextCase(
        rawText: String,
        textCase: String?,
        wordAllCaps: Boolean?,
        templateAllCaps: Boolean,
        locale: Locale = Locale.getDefault()
    ): String {
        if (rawText.isEmpty()) return rawText
        val mode = when (textCase?.uppercase(Locale.US)) {
            "UPPER" -> "UPPER"
            "LOWER" -> "LOWER"
            "TITLE" -> "TITLE"
            "ORIGINAL" -> "ORIGINAL"
            else -> if (wordAllCaps ?: templateAllCaps) "UPPER" else "ORIGINAL"
        }
        return when (mode) {
            "UPPER" -> applyCasePreservingNumbersAndAbbreviations(rawText, uppercase = true, locale = locale)
            "LOWER" -> rawText.lowercase(locale)
            "TITLE" -> applyTitleCaseToken(rawText, locale)
            else -> rawText
        }
    }

    private fun applyCasePreservingNumbersAndAbbreviations(
        token: String,
        uppercase: Boolean,
        locale: Locale
    ): String {
        if (!uppercase) return token.lowercase(locale)
        return token.uppercase(locale)
    }

    private fun applyTitleCaseToken(token: String, locale: Locale): String {
        if (token.isEmpty()) return token
        // Preserve hyphenated sub-tokens individually: e.g. "well-known" -> "Well-Known"
        if (token.contains('-')) {
            return token.split('-').joinToString("-") { applyTitleCaseSinglePart(it, locale) }
        }
        return applyTitleCaseSinglePart(token, locale)
    }

    private fun applyTitleCaseSinglePart(part: String, locale: Locale): String {
        if (part.isEmpty()) return part
        // Preserve leading numbers/currency/handles (e.g. "10x", "2nd", "$5", "@user", "#tag")
        val firstNonPunctIdx = part.indexOfFirst { ch ->
            Character.isLetterOrDigit(ch.codePointBeforeOrAt(part, part.indexOf(ch)))
        }
        if (firstNonPunctIdx >= 0) {
            val cp = Character.codePointAt(part, firstNonPunctIdx)
            if (Character.isDigit(cp)) return part
        }
        if (part.startsWith("$") || part.startsWith("€") || part.startsWith("£") || part.startsWith("#") || part.startsWith("@")) {
            return part
        }

        // Preserve intentional all-caps abbreviations of length >= 2 (e.g. "AI", "USA", "API", "AI,")
        val lettersOnly = buildString {
            var idx = 0
            while (idx < part.length) {
                val cp = Character.codePointAt(part, idx)
                if (Character.isLetter(cp)) appendCodePoint(cp)
                idx += Character.charCount(cp)
            }
        }
        if (lettersOnly.length >= 2 && lettersOnly.all { it.isUpperCase() }) {
            return part
        }

        val sb = StringBuilder(part.length)
        var capitalizedFirstLetter = false
        var idx = 0
        while (idx < part.length) {
            val cp = Character.codePointAt(part, idx)
            val charCount = Character.charCount(cp)
            val substr = part.substring(idx, idx + charCount)
            if (Character.isLetter(cp)) {
                if (!capitalizedFirstLetter) {
                    sb.append(substr.uppercase(locale))
                    capitalizedFirstLetter = true
                } else {
                    sb.append(substr.lowercase(locale))
                }
            } else {
                sb.append(substr)
            }
            idx += charCount
        }
        return sb.toString()
    }

    private fun Char.codePointBeforeOrAt(str: String, idx: Int): Int {
        if (idx < 0 || idx >= str.length) return this.code
        return Character.codePointAt(str, idx)
    }

    /**
     * Splits text into merged plain-text and emoji runs using BreakIterator grapheme clusters
     * so multi-codepoint ZWJ emojis and variation selectors stay intact.
     */
    fun segmentTextRuns(text: String): List<TextRun> {
        if (text.isEmpty()) return emptyList()
        emojiRunsCache.get(text)?.let { return it }

        // Fast path for plain BMP text with zero emoji candidates
        var hasPotentialEmoji = false
        for (i in text.indices) {
            val c = text[i].code
            if (c >= 0x203C) {
                if (Character.isHighSurrogate(text[i]) || isBmpEmojiCodePoint(c) || c == 0xFE0F || c == 0x20E3) {
                    hasPotentialEmoji = true
                    break
                }
            }
        }
        if (!hasPotentialEmoji) {
            val single = listOf(TextRun(text, isEmoji = false))
            emojiRunsCache.put(text, single)
            return single
        }

        val runs = mutableListOf<TextRun>()
        val boundary = BreakIterator.getCharacterInstance()
        boundary.setText(text)
        var start = boundary.first()
        var end = boundary.next()
        val buf = StringBuilder()
        var currentIsEmoji: Boolean? = null

        while (end != BreakIterator.DONE) {
            val cluster = text.substring(start, end)
            val clusterIsEmoji = isEmojiCluster(cluster)
            if (currentIsEmoji == null) {
                currentIsEmoji = clusterIsEmoji
                buf.append(cluster)
            } else if (currentIsEmoji == clusterIsEmoji) {
                buf.append(cluster)
            } else {
                runs.add(TextRun(buf.toString(), isEmoji = currentIsEmoji))
                buf.setLength(0)
                buf.append(cluster)
                currentIsEmoji = clusterIsEmoji
            }
            start = end
            end = boundary.next()
        }
        if (buf.isNotEmpty() && currentIsEmoji != null) {
            runs.add(TextRun(buf.toString(), isEmoji = currentIsEmoji))
        }
        val result = runs.ifEmpty { listOf(TextRun(text, isEmoji = false)) }
        emojiRunsCache.put(text, result)
        return result
    }

    fun sliceGraphemes(text: String, maxGraphemes: Int): String {
        if (maxGraphemes <= 0 || text.isEmpty()) return ""
        val boundary = BreakIterator.getCharacterInstance()
        boundary.setText(text)
        var count = 0
        var end = boundary.first()
        while (count < maxGraphemes) {
            val next = boundary.next()
            if (next == BreakIterator.DONE) return text
            end = next
            count++
        }
        return text.substring(0, end)
    }

    private fun isEmojiCluster(cluster: String): Boolean {
        var idx = 0
        while (idx < cluster.length) {
            val cp = Character.codePointAt(cluster, idx)
            if (cp >= 0x1F000 || cp == 0xFE0F || cp == 0x20E3 || isBmpEmojiCodePoint(cp)) {
                return true
            }
            idx += Character.charCount(cp)
        }
        return false
    }

    private fun isBmpEmojiCodePoint(cp: Int): Boolean {
        return cp in 0x2600..0x27BF ||
            cp in 0x231A..0x23FF ||
            cp == 0x2B50 ||
            cp == 0x2B55 ||
            cp == 0x203C ||
            cp == 0x2049 ||
            cp == 0x2122 ||
            cp == 0x2139 ||
            cp in 0x2194..0x21AA ||
            cp in 0x2934..0x2935 ||
            cp == 0x3030 ||
            cp == 0x303D ||
            cp == 0x3297 ||
            cp == 0x3299
    }

    fun shouldBoostAutoContrast(textColorArgb: Int, backgroundLuminance: Float): Boolean {
        val textLum = ColorUtils.calculateLuminance(textColorArgb)
        val bgLum = backgroundLuminance.coerceIn(0f, 1f).toDouble()
        val ratio = (maxOf(textLum, bgLum) + 0.05) / (minOf(textLum, bgLum) + 0.05)
        return ratio < CONTRAST_THRESHOLD_WCAG
    }

    /**
     * Applies the exact same glyph-shaping Paint attributes in both measurement and drawing
     * so layout and canvas rendering can never disagree.
     */
    internal fun applyWordPaint(
        paint: Paint,
        typeface: Typeface,
        sizePx: Float,
        letterSpacingEm: Float = 0f,
        fakeBold: Boolean = false,
        textScaleX: Float = 1.0f
    ) {
        paint.typeface = typeface
        paint.textSize = sizePx
        paint.letterSpacing = letterSpacingEm
        paint.textScaleX = textScaleX
        paint.isFakeBoldText = fakeBold
        paint.textAlign = Paint.Align.LEFT
    }

    /**
     * Measures a word or space using the exact Paint properties used during drawing.
     */
    fun measureWord(
        text: String,
        typeface: Typeface,
        sizePx: Float,
        letterSpacingEm: Float = 0f,
        fakeBold: Boolean = false,
        textScaleX: Float = 1.0f
    ): Float {
        if (text.isEmpty()) return 0f
        val p = measurePaintLocal.get() ?: Paint(Paint.ANTI_ALIAS_FLAG)
        p.style = Paint.Style.FILL
        applyWordPaint(p, typeface, sizePx, letterSpacingEm, fakeBold, textScaleX)
        return p.measureText(text)
    }

    internal fun measureWordRuns(
        runs: List<TextRun>,
        wordTypeface: Typeface,
        emojiTypeface: Typeface?,
        sizePx: Float,
        letterSpacingEm: Float,
        fakeBold: Boolean,
        textScaleX: Float
    ): Float {
        if (runs.isEmpty()) return 0f
        var sum = 0f
        for (run in runs) {
            sum += if (run.isEmoji) {
                measureWord(
                    text = run.text,
                    typeface = emojiTypeface ?: wordTypeface,
                    sizePx = sizePx * 0.98f,
                    letterSpacingEm = 0f,
                    fakeBold = false,
                    textScaleX = textScaleX
                )
            } else {
                measureWord(
                    text = run.text,
                    typeface = wordTypeface,
                    sizePx = sizePx,
                    letterSpacingEm = letterSpacingEm,
                    fakeBold = fakeBold,
                    textScaleX = textScaleX
                )
            }
        }
        return sum
    }

    internal fun computeLineMetrics(
        lineWords: List<RenderWord>,
        wordSpacingEm: Float,
        template: CaptionTemplate? = null,
        resolvedActiveWordMode: ActiveWordMode = ActiveWordMode.COLOR
    ): Triple<Float, Float, Float> {
        if (lineWords.isEmpty()) return Triple(0f, 0f, 0f)
        val maxWord = lineWords.maxBy { it.fontSizePx }
        val maxLineFontSize = maxWord.fontSizePx
        val maxLineOutlineStroke = lineWords.maxOf { it.outlineStrokePx }
        val measuredSpace = measureWord(
            text = " ",
            typeface = maxWord.typeface,
            sizePx = maxWord.fontSizePx,
            letterSpacingEm = maxWord.letterSpacingEm,
            fakeBold = maxWord.fakeBold,
            textScaleX = maxWord.textScaleX
        )

        // Reserve extra breathing gap when active words pop/overshoot in scale so neighbors never collide
        val peakActiveScale = maxOf(
            lineWords.maxOf { it.timelineState.scale },
            if (resolvedActiveWordMode == ActiveWordMode.SCALE && template != null) {
                maxOf(template.activePopScale, template.activeOvershootScale)
            } else {
                1.0f
            }
        )
        val maxWordW = lineWords.maxOf { it.glyphWidth }
        val avgWordW = (lineWords.sumOf { it.glyphWidth.toDouble() }.toFloat() / lineWords.size).coerceAtLeast(maxLineFontSize)
        val animExtraGap = if (peakActiveScale > 1.01f) {
            maxOf(avgWordW, maxWordW) * 0.55f * (peakActiveScale - 1.0f) + maxLineFontSize * 0.08f
        } else {
            maxLineFontSize * 0.04f
        }

        val minGap = maxOf(measuredSpace, 0.28f * maxLineFontSize) + maxLineOutlineStroke + animExtraGap
        val clampedWordSpacing = wordSpacingEm.coerceIn(-0.10f, 0.60f)
        val gap = if (clampedWordSpacing >= 0f) {
            minGap + clampedWordSpacing * maxLineFontSize
        } else {
            maxOf(
                measuredSpace * 0.5f + maxLineOutlineStroke + animExtraGap,
                minGap + clampedWordSpacing * maxLineFontSize
            )
        }
        val wordsWidthSum = lineWords.sumOf { it.width.toDouble() }.toFloat()
        val totalWidth = if (lineWords.size <= 1) {
            wordsWidthSum
        } else {
            wordsWidthSum + gap * (lineWords.size - 1)
        }
        return Triple(gap, minGap, totalWidth)
    }

    /**
     * Returns normalized [left, top, right, bottom] bounds in [0..1] for the active caption block,
     * used for safe-zone collision feedback while dragging captions.
     */
    fun computeCaptionBoundingBoxNorm(
        context: Context,
        words: List<Word>,
        template: CaptionTemplate,
        settings: CaptionSettings,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        manualBreaks: ManualBreaks = ManualBreaks(),
        overrides: CaptionStyleOverrides? = null
    ): RectF? {
        if (frameW <= 0 || frameH <= 0 || !settings.enabled) return null
        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) return null
        val is916 = frameH > frameW
        val effectiveSyncMs = overrides?.syncMs ?: settings.syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption).coerceIn(2, 4)
        }
        val effTemplate = if (effectiveMaxWords != template.maxWords) {
            template.copy(maxWords = effectiveMaxWords)
        } else template
        val removePunct = settings.isRemovePunctuationEnabled(overrides, template.defaultShowPunctuation)
        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = effTemplate,
            manualBreaks = manualBreaks,
            syncMs = effectiveSyncMs,
            is916 = is916,
            wordsPerCaption = effectiveMaxWords,
            removePunctuation = removePunct
        )
        val activeGroup = CaptionGrouper.findActiveGroup(groups, timeMs) ?: groups.firstOrNull() ?: return null
        val timeline = CaptionTimeline.wordStatesAt(
            group = activeGroup,
            template = template,
            overrides = overrides,
            timeMs = activeGroup.startMs + ((activeGroup.endMs - activeGroup.startMs) / 2L)
        )
        val layout = computeCaptionLayout(
            context = context,
            allWords = words,
            visibleWords = visibleWords,
            activeGroup = activeGroup,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = overrides,
            frameW = frameW,
            frameH = frameH
        ) ?: return null

        val maxLineW = layout.lines.maxOfOrNull { it.totalWidth } ?: 0f
        val posX = overrides?.positionX ?: settings.positionX
        val posY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
        val halfW = (maxLineW * 0.5f / frameW.toFloat()).coerceIn(0.05f, 0.48f)
        val bgExtraV = if (layout.bgMode != BackgroundMode.NONE) layout.bgPadVPx else 0f
        val halfH = ((layout.totalBlockHeight * 0.5f + bgExtraV) / frameH.toFloat()).coerceIn(0.025f, 0.48f)
        return RectF(
            (posX - halfW).coerceIn(0f, 1f),
            (posY - halfH).coerceIn(0f, 1f),
            (posX + halfW).coerceIn(0f, 1f),
            (posY + halfH).coerceIn(0f, 1f)
        )
    }

    /**
     * Pure shared function that renders captions with grouped layout, group entry animation,
     * template styling, active word highlighting, 4 background modes, edge softness blur,
     * glow, safe placement, color emojis, auto contrast, and selection indicators.
     * Shared identically across preview, Studio, template cards, and video export.
     */
    fun drawCaptions(
        context: Context,
        canvas: Canvas,
        words: List<Word>,
        template: CaptionTemplate,
        settings: CaptionSettings,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        selectedWordIndices: Set<Int> = emptySet(),
        manualBreaks: ManualBreaks = ManualBreaks(),
        overrides: CaptionStyleOverrides? = null,
        textCards: List<TextCard> = emptyList(),
        hookTitle: HookTitle? = null,
        backgroundLuminance: Float? = null,
        reportMissingFonts: Boolean = true,
        clipDurationMs: Long? = null
    ) {
        if (frameW <= 0 || frameH <= 0) return

        val resolvedEdgeSoftness = (overrides?.edgeSoftness ?: template.defaultEdgeSoftness).coerceIn(0f, 100f)
        if (resolvedEdgeSoftness > 0.5f && settings.enabled) {
            val activeCard = textCards.find { it.enabled && timeMs in it.startMs..(it.startMs + it.durationMs) }
            if (activeCard == null) {
                val visibleWords = words.filter { !it.outsideClip }
                val resolvedCaptionPosY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
                val captionNorm = if (visibleWords.isNotEmpty()) {
                    computeCaptionBoundingBoxNorm(
                        context = context,
                        words = words,
                        template = template,
                        settings = settings,
                        timeMs = timeMs,
                        frameW = frameW,
                        frameH = frameH,
                        manualBreaks = manualBreaks,
                        overrides = overrides
                    )
                } else null
                val captionAvoidPx = captionNorm?.let {
                    var topNorm = it.top
                    var botNorm = it.bottom
                    if (hookTitle != null && hookTitle.enabled &&
                        hookTitle.positionPreset == HookPositionPreset.TOP &&
                        resolvedCaptionPosY < 0.30f
                    ) {
                        val shiftedCenter = (HookTitleRenderer.resolveSafePositionY(hookTitle, resolvedCaptionPosY, true) + 0.11f).coerceIn(0.28f, 0.90f)
                        val halfH = (it.bottom - it.top) * 0.5f
                        topNorm = (shiftedCenter - halfH).coerceIn(0f, 1f)
                        botNorm = (shiftedCenter + halfH).coerceIn(0f, 1f)
                    }
                    RectF(it.left * frameW, topNorm * frameH, it.right * frameW, botNorm * frameH)
                }
                val drawnHookBounds = if (hookTitle != null && hookTitle.enabled) {
                    HookTitleRenderer.drawHookTitleAndGetBounds(
                        context = context,
                        canvas = canvas,
                        hookTitle = hookTitle,
                        timeMs = timeMs,
                        frameW = frameW,
                        frameH = frameH,
                        captionPosY = resolvedCaptionPosY,
                        captionsEnabled = visibleWords.isNotEmpty(),
                        captionAvoidRectPx = captionAvoidPx,
                        clipDurationMs = clipDurationMs
                    )
                } else null
                if (visibleWords.isNotEmpty()) {
                    var layer = offscreenLayerLocal.get()
                    if (layer == null || layer.width != frameW || layer.height != frameH) {
                        layer?.bitmap?.recycle()
                        layer = OffscreenBlurLayer(frameW, frameH)
                        offscreenLayerLocal.set(layer)
                    }
                    layer.canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    drawCaptionsDirect(
                        context = context,
                        canvas = layer.canvas,
                        words = words,
                        template = template,
                        settings = settings,
                        timeMs = timeMs,
                        frameW = frameW,
                        frameH = frameH,
                        selectedWordIndices = selectedWordIndices,
                        manualBreaks = manualBreaks,
                        overrides = overrides,
                        textCards = emptyList(),
                        hookTitle = hookTitle?.takeIf { false },
                        backgroundLuminance = backgroundLuminance,
                        reportMissingFonts = reportMissingFonts,
                        externalHookAvoidRectPx = drawnHookBounds,
                        clipDurationMs = clipDurationMs
                    )
                    val refH = frameW * REFERENCE_ASPECT_9_16
                    val blurRadiusPx = (refH * (resolvedEdgeSoftness / 100f) * 0.0085f).roundToInt().coerceIn(1, 16)
                    applyBoxGaussianApproxInPlace(layer, blurRadiusPx)
                    canvas.drawBitmap(layer.bitmap, 0f, 0f, bitmapBlitPaint)
                }
                return
            }
        }

        drawCaptionsDirect(
            context = context,
            canvas = canvas,
            words = words,
            template = template,
            settings = settings,
            timeMs = timeMs,
            frameW = frameW,
            frameH = frameH,
            selectedWordIndices = selectedWordIndices,
            manualBreaks = manualBreaks,
            overrides = overrides,
            textCards = textCards,
            hookTitle = hookTitle,
            backgroundLuminance = backgroundLuminance,
            reportMissingFonts = reportMissingFonts,
            externalHookAvoidRectPx = null,
            clipDurationMs = clipDurationMs
        )
    }

    /**
     * 3-pass separable box blur (tight Gaussian approximation) applied only across the dirty
     * caption region so both preview Canvas and Media3 export Bitmap look pixel-identical.
     */
    private fun applyBoxGaussianApproxInPlace(layer: OffscreenBlurLayer, radius: Int) {
        if (radius <= 0) return
        val w = layer.width
        val h = layer.height
        val total = w * h
        if (layer.pixelBuffer.size != total) {
            layer.pixelBuffer = IntArray(total)
            layer.scratchBuffer = IntArray(total)
        }
        val pixels = layer.pixelBuffer
        val scratch = layer.scratchBuffer
        layer.bitmap.getPixels(pixels, 0, w, 0, 0, w, h)

        var minX = w
        var maxX = -1
        var minY = h
        var maxY = -1
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                if ((pixels[rowOff + x] ushr 24) != 0) {
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }
        if (maxX < minX || maxY < minY) return

        val pad = radius * 3
        val x0 = (minX - pad).coerceAtLeast(0)
        val x1 = (maxX + pad).coerceAtMost(w - 1)
        val y0 = (minY - pad).coerceAtLeast(0)
        val y1 = (maxY + pad).coerceAtMost(h - 1)

        val div = radius * 2 + 1
        repeat(2) {
            // Horizontal pass
            for (y in y0..y1) {
                val rowOff = y * w
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -radius..radius) {
                    val sx = (x0 + dx).coerceIn(x0, x1)
                    val p = pixels[rowOff + sx]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in x0..x1) {
                    scratch[rowOff + x] =
                        ((aSum / div) shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val addX = (x + radius + 1).coerceAtMost(x1)
                    val subX = (x - radius).coerceAtLeast(x0)
                    val pAdd = pixels[rowOff + addX]
                    val pSub = pixels[rowOff + subX]
                    aSum += ((pAdd ushr 24) and 0xFF) - ((pSub ushr 24) and 0xFF)
                    rSum += ((pAdd ushr 16) and 0xFF) - ((pSub ushr 16) and 0xFF)
                    gSum += ((pAdd ushr 8) and 0xFF) - ((pSub ushr 8) and 0xFF)
                    bSum += (pAdd and 0xFF) - (pSub and 0xFF)
                }
            }
            // Vertical pass
            for (x in x0..x1) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -radius..radius) {
                    val sy = (y0 + dy).coerceIn(y0, y1)
                    val p = scratch[sy * w + x]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in y0..y1) {
                    pixels[y * w + x] =
                        ((aSum / div) shl 24) or ((rSum / div) shl 16) or ((gSum / div) shl 8) or (bSum / div)
                    val addY = (y + radius + 1).coerceAtMost(y1)
                    val subY = (y - radius).coerceAtLeast(y0)
                    val pAdd = scratch[addY * w + x]
                    val pSub = scratch[subY * w + x]
                    aSum += ((pAdd ushr 24) and 0xFF) - ((pSub ushr 24) and 0xFF)
                    rSum += ((pAdd ushr 16) and 0xFF) - ((pSub ushr 16) and 0xFF)
                    gSum += ((pAdd ushr 8) and 0xFF) - ((pSub ushr 8) and 0xFF)
                    bSum += (pAdd and 0xFF) - (pSub and 0xFF)
                }
            }
        }
        layer.bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun drawCaptionsDirect(
        context: Context,
        canvas: Canvas,
        words: List<Word>,
        template: CaptionTemplate,
        settings: CaptionSettings,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        selectedWordIndices: Set<Int> = emptySet(),
        manualBreaks: ManualBreaks = ManualBreaks(),
        overrides: CaptionStyleOverrides? = null,
        textCards: List<TextCard> = emptyList(),
        hookTitle: HookTitle? = null,
        backgroundLuminance: Float? = null,
        reportMissingFonts: Boolean = true,
        externalHookAvoidRectPx: RectF? = null,
        clipDurationMs: Long? = null
    ) {
        if (frameW <= 0 || frameH <= 0) return

        // 1. Text Cards check: during a card, draw full-frame card & suppress captions/hook title
        val activeCard = textCards.find { it.enabled && timeMs in it.startMs..(it.startMs + it.durationMs) }
        if (activeCard != null) {
            drawTextCard(context, canvas, activeCard, template, timeMs, frameW, frameH)
            return
        }

        val resolvedCaptionPosY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
        val visibleWords = words.filter { !it.outsideClip }

        if (!settings.enabled || visibleWords.isEmpty()) {
            if (hookTitle != null && hookTitle.enabled) {
                HookTitleRenderer.drawHookTitleAndGetBounds(
                    context = context,
                    canvas = canvas,
                    hookTitle = hookTitle,
                    timeMs = timeMs,
                    frameW = frameW,
                    frameH = frameH,
                    captionPosY = resolvedCaptionPosY,
                    captionsEnabled = false,
                    captionAvoidRectPx = null,
                    clipDurationMs = clipDurationMs
                )
            }
            return
        }

        val is916 = frameH > frameW
        val effectiveSyncMs = overrides?.syncMs ?: settings.syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption).coerceIn(2, 4)
        }
        val removePunct = settings.isRemovePunctuationEnabled(overrides, template.defaultShowPunctuation)

        val wordsHash = visibleWords.hashCode()
        val breaksHash = manualBreaks.hashCode()

        val effTemplate = if (effectiveMaxWords != template.maxWords) {
            template.copy(maxWords = effectiveMaxWords)
        } else {
            template
        }
        val cacheTemplateKey = "${effTemplate.id}:${effTemplate.groupMode}:${effTemplate.maxWords}:${effTemplate.maxLines}:${settings.wordsPerCaption}"

        val groups = if (wordsHash == lastWordsHash &&
            cacheTemplateKey == lastTemplateId &&
            breaksHash == lastManualBreaksHash &&
            effectiveSyncMs == lastSyncMs &&
            effectiveMaxWords == lastMaxWords &&
            is916 == lastIs916 &&
            removePunct == lastRemovePunct
        ) {
            cachedGroups
        } else {
            val computed = CaptionGrouper.group(
                words = visibleWords,
                template = effTemplate,
                manualBreaks = manualBreaks,
                syncMs = effectiveSyncMs,
                is916 = is916,
                wordsPerCaption = effectiveMaxWords,
                removePunctuation = removePunct
            )
            lastWordsHash = wordsHash
            lastTemplateId = cacheTemplateKey
            lastManualBreaksHash = breaksHash
            lastSyncMs = effectiveSyncMs
            lastMaxWords = effectiveMaxWords
            lastIs916 = is916
            lastRemovePunct = removePunct
            cachedGroups = computed
            computed
        }

        val activeGroup = CaptionGrouper.findActiveGroup(groups, timeMs) ?: run {
            if (hookTitle != null && hookTitle.enabled) {
                HookTitleRenderer.drawHookTitleAndGetBounds(
                    context = context,
                    canvas = canvas,
                    hookTitle = hookTitle,
                    timeMs = timeMs,
                    frameW = frameW,
                    frameH = frameH,
                    captionPosY = resolvedCaptionPosY,
                    captionsEnabled = false,
                    captionAvoidRectPx = null,
                    clipDurationMs = clipDurationMs
                )
            }
            return
        }

        val isStackedKeyWord = template.stackedKeyWord || template.id == "stacked_key_word" || template.id == "typographic"
        val pickedKeywords = if (isStackedKeyWord) {
            RuleBasedKeywordPicker.pick(groups, visibleWords)
        } else emptySet()
        val keyWordColorForGroup = overrides?.emphasisColor ?: overrides?.highlightColor ?: template.highlightColor

        val keyWordLocalIndices: Set<Int>? = if (isStackedKeyWord) {
            val explicitOrPicked = activeGroup.words.mapIndexedNotNull { i, w ->
                val visibleIdx = visibleWords.indexOf(w)
                val isKey = w.style?.isKey == true || (w.style?.isKey != false && visibleIdx in pickedKeywords)
                if (isKey) i else null
            }
            if (explicitOrPicked.isNotEmpty()) {
                setOf(explicitOrPicked.first())
            } else {
                // Pick longest non-empty word so Stacked Key Word always showcases 1 heavy key word
                activeGroup.words.indices.maxByOrNull { activeGroup.words[it].text.length }?.let { setOf(it) } ?: emptySet()
            }
        } else {
            null
        }

        // Pure deterministic timeline evaluation (preview & export share exact same output)
        val timeline = CaptionTimeline.wordStatesAt(
            group = activeGroup,
            template = template,
            overrides = overrides,
            timeMs = timeMs,
            keyWordIndicesInGroup = keyWordLocalIndices
        )
        if (!timeline.isGroupVisible) {
            if (hookTitle != null && hookTitle.enabled) {
                HookTitleRenderer.drawHookTitleAndGetBounds(
                    context = context,
                    canvas = canvas,
                    hookTitle = hookTitle,
                    timeMs = timeMs,
                    frameW = frameW,
                    frameH = frameH,
                    captionPosY = resolvedCaptionPosY,
                    captionsEnabled = false,
                    captionAvoidRectPx = null,
                    clipDurationMs = clipDurationMs
                )
            }
            return
        }

        val layout = computeCaptionLayoutCached(
            context = context,
            allWords = words,
            visibleWords = visibleWords,
            activeGroup = activeGroup,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = overrides,
            frameW = frameW,
            frameH = frameH,
            selectedWordIndices = selectedWordIndices,
            typographicKeywords = pickedKeywords,
            keyWordLocalIndices = keyWordLocalIndices ?: emptySet(),
            keyWordColorForGroup = keyWordColorForGroup,
            reportMissingFonts = reportMissingFonts,
            backgroundLuminance = backgroundLuminance
        ) ?: return

        val refH = frameW * REFERENCE_ASPECT_9_16
        val lines = layout.lines
        val totalBlockHeight = layout.totalBlockHeight
        val lineSpacingMult = layout.lineSpacingMult
        val resolvedSizeScale = overrides?.sizeScale ?: settings.sizeScale
        val resolvedHighlightColor = overrides?.highlightColor ?: template.highlightColor
        val textAlphaMultiplier = (overrides?.textOpacity ?: 1.0f).coerceIn(0f, 1f)

        // Position: overrides -> template default -> settings, clamped strictly on screen
        val posX = overrides?.positionX ?: settings.positionX
        var posY = resolvedCaptionPosY
        if (hookTitle != null && HookTitleRenderer.isVisibleAt(hookTitle, timeMs, clipDurationMs) &&
            hookTitle.positionPreset == HookPositionPreset.TOP && posY < 0.30f
        ) {
            posY = (HookTitleRenderer.resolveSafePositionY(hookTitle, posY, true) + 0.11f).coerceIn(0.28f, 0.90f)
        }
        val maxLineW = lines.maxOfOrNull { it.totalWidth } ?: 0f
        val marginX = frameW * 0.04f
        val marginY = frameH * 0.04f
        val minCenterX = minOf(frameW * 0.5f, maxLineW * 0.5f + marginX)
        val maxCenterX = maxOf(frameW * 0.5f, frameW - maxLineW * 0.5f - marginX)
        val minCenterY = minOf(frameH * 0.5f, totalBlockHeight * 0.5f + marginY)
        val maxCenterY = maxOf(frameH * 0.5f, frameH - totalBlockHeight * 0.5f - marginY)
        val centerX = (frameW * posX).coerceIn(minCenterX, maxCenterX)
        val centerY = (frameH * posY).coerceIn(minCenterY, maxCenterY)

        val captionAvoidRectPx = RectF(
            centerX - maxLineW * 0.5f - layout.bgPadHPx,
            centerY + timeline.groupTranslateY * refH - totalBlockHeight * 0.5f - layout.bgPadVPx,
            centerX + maxLineW * 0.5f + layout.bgPadHPx,
            centerY + timeline.groupTranslateY * refH + totalBlockHeight * 0.5f + layout.bgPadVPx
        )
        val drawnHookBoundsPx = if (hookTitle != null && hookTitle.enabled) {
            HookTitleRenderer.drawHookTitleAndGetBounds(
                context = context,
                canvas = canvas,
                hookTitle = hookTitle,
                timeMs = timeMs,
                frameW = frameW,
                frameH = frameH,
                captionPosY = posY,
                captionsEnabled = true,
                captionAvoidRectPx = captionAvoidRectPx,
                clipDurationMs = clipDurationMs
            )
        } else {
            externalHookAvoidRectPx
        }

        canvas.save()
        canvas.translate(centerX, centerY + timeline.groupTranslateY * refH)
        canvas.scale(timeline.groupScale, timeline.groupScale)

        if (timeline.groupWipeFraction < 0.999f) {
            val wBound = maxLineW.coerceAtLeast(frameW * 0.5f)
            val minX = -wBound / 2f - 40f
            val maxX = wBound / 2f + 40f
            val frac = timeline.groupWipeFraction.coerceIn(0f, 1f)
            if (layout.isRtl) {
                val clipLeft = maxX - (maxX - minX) * frac
                canvas.clipRect(clipLeft, -totalBlockHeight, maxX, totalBlockHeight)
            } else {
                val clipRight = minX + (maxX - minX) * frac
                canvas.clipRect(minX, -totalBlockHeight, clipRight, totalBlockHeight)
            }
        }

        // Line-level backgrounds for BOX_FULL_LINE and ROUNDED_BOX
        if (layout.bgMode == BackgroundMode.BOX_FULL_LINE || layout.bgMode == BackgroundMode.ROUNDED_BOX) {
            val radius = if (layout.bgMode == BackgroundMode.BOX_FULL_LINE) 0f else layout.bgCornerRadiusPx
            var bgLineY = -totalBlockHeight / 2f
            for (line in lines) {
                val hasVisWord = line.words.any { it.timelineState.visible && it.timelineState.alpha > 0.001f }
                if (hasVisWord) {
                    val visWords = line.words.filter { it.timelineState.visible && it.timelineState.alpha > 0.001f }
                    val minLeft = visWords.minOf { it.x }
                    val maxRight = visWords.maxOf { it.x + it.width }
                    val baselineY = bgLineY + line.maxHeight * 0.82f
                    boxPaint.color = layout.bgColor.toInt()
                    boxPaint.alpha = (timeline.groupAlpha * layout.bgOpacity * 255).toInt().coerceIn(0, 255)
                    boxRect.set(
                        minLeft - layout.bgPadHPx,
                        baselineY - line.maxHeight * 0.88f - layout.bgPadVPx,
                        maxRight + layout.bgPadHPx,
                        baselineY + line.maxHeight * 0.20f + layout.bgPadVPx
                    )
                    canvas.drawRoundRect(boxRect, radius, radius, boxPaint)
                }
                val hasKey = line.words.any { it.isKeyWord }
                val lineMult = if (isStackedKeyWord && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
                bgLineY += line.maxHeight * lineMult
            }
        }

        // Sliding active-word pill (#3 Boxed Highlight with slidingActiveBoxMs)
        val hasActiveBoxTemplateOrOverride = (overrides?.activeWordStyle ?: template.activeWord) == ActiveWordMode.BOX
        if (hasActiveBoxTemplateOrOverride && template.slidingActiveBoxMs > 0L && timeline.activeWordIndex >= 0) {
            var slideLineY = -totalBlockHeight / 2f
            for (line in lines) {
                val curRw = line.words.find { it.localIndex == timeline.activeWordIndex && it.hasActiveBox }
                if (curRw != null && curRw.timelineState.visible && curRw.timelineState.alpha > 0.001f) {
                    val prevRw = line.words.find { it.localIndex == timeline.prevActiveWordIndex }
                    val t = timeline.slidingBoxProgress.coerceIn(0f, 1f)
                    val baselineY = slideLineY + line.maxHeight * 0.82f
                    val boxPadH = frameW * 0.015f * resolvedSizeScale * layout.shrinkFactor
                    val boxPadV = refH * 0.006f * resolvedSizeScale * layout.shrinkFactor
                    val cornerR = refH * (template.box?.cornerRadius ?: 0.010f) * resolvedSizeScale * layout.shrinkFactor
                    val targetLeft = curRw.x + curRw.leftPad - boxPadH
                    val targetRight = curRw.x + curRw.leftPad + curRw.glyphWidth + boxPadH
                    val curLeft = if (prevRw != null && t < 1f) {
                        val pLeft = prevRw.x + prevRw.leftPad - boxPadH
                        pLeft + (targetLeft - pLeft) * t
                    } else {
                        targetLeft
                    }
                    val curRight = if (prevRw != null && t < 1f) {
                        val pRight = prevRw.x + prevRw.leftPad + prevRw.glyphWidth + boxPadH
                        pRight + (targetRight - pRight) * t
                    } else {
                        targetRight
                    }
                    val pillCol = overrides?.box?.color ?: template.box?.color ?: 0xFFFFD400
                    boxPaint.color = pillCol.toInt()
                    boxPaint.alpha = (curRw.timelineState.alpha * 255).toInt().coerceIn(0, 255)
                    boxRect.set(
                        curLeft,
                        baselineY - curRw.height * 0.85f - boxPadV,
                        curRight,
                        baselineY + curRw.height * 0.15f + boxPadV
                    )
                    canvas.drawRoundRect(boxRect, cornerR, cornerR, boxPaint)
                }
                val hasKey = line.words.any { it.isKeyWord }
                val lineMult = if (isStackedKeyWord && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
                slideLineY += line.maxHeight * lineMult
            }
        }

        // Render lines & words
        var lineY = -totalBlockHeight / 2f

        for (line in lines) {
            val hasKey = line.words.any { it.isKeyWord }
            val lineMult = if (isStackedKeyWord && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
            val baselineY = lineY + line.maxHeight * 0.82f

            for (rw in line.words) {
                val ws = rw.timelineState

                if (!ws.visible || ws.alpha <= 0.001f) {
                    continue
                }

                val effectiveAlpha = (ws.alpha * textAlphaMultiplier * 255).toInt().coerceIn(0, 255)
                val glyphDrawX = rw.leftPad

                canvas.save()
                canvas.translate(rw.x + ws.translateX * frameW, baselineY + ws.translateY * refH)

                val totalRotation = rw.tiltDeg + ws.wobbleDeg
                if (abs(totalRotation) > 0.05f) {
                    canvas.rotate(totalRotation, rw.width / 2f, -rw.height * 0.35f)
                }
                if (ws.scale != 1.0f) {
                    canvas.scale(ws.scale, ws.scale, rw.width / 2f, -rw.height * 0.35f)
                }

                if (ws.wipeFraction < 0.999f) {
                    val padX = maxOf(rw.outlineStrokePx * 2f, frameW * 0.025f)
                    val minWipeX = -padX
                    val maxWipeX = rw.width + padX
                    val frac = ws.wipeFraction.coerceIn(0f, 1f)
                    if (line.isRtl) {
                        val clipLeft = maxWipeX - (maxWipeX - minWipeX) * frac
                        canvas.clipRect(clipLeft, -rw.height * 1.3f, maxWipeX, rw.height * 0.5f)
                    } else {
                        val clipRight = minWipeX + (maxWipeX - minWipeX) * frac
                        canvas.clipRect(minWipeX, -rw.height * 1.3f, clipRight, rw.height * 0.5f)
                    }
                }

                // Per-word box background (#13 Sticker or user Per-word mode)
                if (layout.bgMode == BackgroundMode.PER_WORD_BOX) {
                    boxPaint.color = layout.bgColor.toInt()
                    boxPaint.alpha = (ws.alpha * layout.bgOpacity * 255).toInt().coerceIn(0, 255)
                    boxRect.set(
                        glyphDrawX - layout.bgPadHPx,
                        -rw.height * 0.85f - layout.bgPadVPx,
                        glyphDrawX + rw.glyphWidth + layout.bgPadHPx,
                        rw.height * 0.15f + layout.bgPadVPx
                    )
                    canvas.drawRoundRect(boxRect, layout.bgCornerRadiusPx, layout.bgCornerRadiusPx, boxPaint)
                }

                // Non-sliding active word box (when slidingActiveBoxMs == 0)
                if (rw.hasActiveBox && template.slidingActiveBoxMs <= 0L) {
                    val boxCol = overrides?.box?.color ?: template.box?.color ?: resolvedHighlightColor
                    boxPaint.color = boxCol.toInt()
                    boxPaint.alpha = (ws.alpha * 255).toInt().coerceIn(0, 255)
                    val boxPadH = frameW * 0.015f * resolvedSizeScale * layout.shrinkFactor
                    val boxPadV = refH * 0.006f * resolvedSizeScale * layout.shrinkFactor
                    val cornerR = refH * (template.box?.cornerRadius ?: 0.010f) * resolvedSizeScale * layout.shrinkFactor
                    boxRect.set(
                        glyphDrawX - boxPadH,
                        -rw.height * 0.85f - boxPadV,
                        glyphDrawX + rw.glyphWidth + boxPadH,
                        rw.height * 0.15f + boxPadV
                    )
                    canvas.drawRoundRect(boxRect, cornerR, cornerR, boxPaint)
                }

                val isSliced = ws.visibleCharCount != null
                val drawnText = if (isSliced) {
                    sliceGraphemes(rw.displayText, ws.visibleCharCount!!)
                } else {
                    rw.displayText
                }
                val drawnRuns = if (isSliced && drawnText != rw.displayText) {
                    segmentTextRuns(drawnText)
                } else {
                    rw.runs
                }
                val drawnGlyphWidth = if (isSliced && drawnText != rw.displayText) {
                    measureWordRuns(
                        runs = drawnRuns,
                        wordTypeface = rw.typeface,
                        emojiTypeface = rw.emojiTypeface,
                        sizePx = rw.fontSizePx,
                        letterSpacingEm = rw.letterSpacingEm,
                        fakeBold = rw.fakeBold,
                        textScaleX = rw.textScaleX
                    )
                } else {
                    rw.glyphWidth
                }

                if (drawnRuns.isNotEmpty()) {
                    drawWordRuns(
                        canvas = canvas,
                        rw = rw,
                        drawnRuns = drawnRuns,
                        drawnGlyphWidth = drawnGlyphWidth,
                        glyphDrawX = glyphDrawX,
                        layout = layout,
                        template = template,
                        refH = refH,
                        isStackedKeyWord = isStackedKeyWord,
                        effectiveAlpha = effectiveAlpha,
                        ws = ws
                    )
                }

                if (ws.showTypewriterCursor) {
                    val cursorW = maxOf(2f, rw.fontSizePx * 0.065f)
                    val cursorPad = maxOf(2f, rw.fontSizePx * 0.07f)
                    val cursorX = if (line.isRtl) {
                        glyphDrawX + rw.glyphWidth - drawnGlyphWidth - cursorPad - cursorW
                    } else {
                        glyphDrawX + drawnGlyphWidth + cursorPad
                    }
                    boxPaint.color = resolvedHighlightColor.toInt()
                    boxPaint.alpha = effectiveAlpha
                    boxRect.set(
                        cursorX,
                        -rw.height * 0.78f,
                        cursorX + cursorW,
                        rw.height * 0.10f
                    )
                    canvas.drawRoundRect(boxRect, cursorW * 0.5f, cursorW * 0.5f, boxPaint)
                }

                if (rw.hasUnderline) {
                    underlinePaint.apply {
                        color = resolvedHighlightColor.toInt()
                        strokeWidth = refH * 0.004f * resolvedSizeScale * layout.shrinkFactor
                        alpha = effectiveAlpha
                    }
                    val underY = rw.height * 0.12f
                    canvas.drawLine(glyphDrawX, underY, glyphDrawX + drawnGlyphWidth, underY, underlinePaint)
                }

                if (rw.isSelected) {
                    val pad = 6f
                    selectionRect.set(
                        glyphDrawX - pad,
                        -rw.height * 0.88f - pad,
                        glyphDrawX + rw.glyphWidth + pad,
                        rw.height * 0.15f + pad
                    )
                    canvas.drawRoundRect(selectionRect, 8f, 8f, selectionPaint)
                }

                canvas.restore()
            }

            lineY += line.maxHeight * lineMult
        }

        canvas.restore()

        // Render animated pop/fade word emojis strictly outside caption word boxes and hook title
        if (settings.emojisEnabled) {
            val activeEmojiPlacements = computeActiveEmojiPlacements(
                lines = lines,
                totalBlockHeight = totalBlockHeight,
                lineSpacingMult = lineSpacingMult,
                isStackedKeyWord = isStackedKeyWord,
                centerX = centerX,
                centerY = centerY,
                groupTranslateY = timeline.groupTranslateY,
                groupScale = timeline.groupScale,
                groupAlpha = timeline.groupAlpha,
                refH = refH,
                frameW = frameW,
                frameH = frameH,
                timeMs = timeMs,
                textAlphaMultiplier = textAlphaMultiplier,
                emojiTypeface = lines.firstNotNullOfOrNull { l -> l.words.firstNotNullOfOrNull { it.emojiTypeface } },
                fallbackTypeface = lines.firstOrNull()?.words?.firstOrNull()?.typeface ?: Typeface.DEFAULT,
                bgPadHPx = layout.bgPadHPx,
                bgPadVPx = layout.bgPadVPx,
                hasBgBox = layout.bgMode != BackgroundMode.NONE,
                avoidRectPx = drawnHookBoundsPx
            ).emojiPlacements
            for (ep in activeEmojiPlacements) {
                if (ep.alpha <= 0.01f || ep.scale <= 0.01f) continue
                emojiPaint.apply {
                    typeface = lines.firstNotNullOfOrNull { l -> l.words.firstNotNullOfOrNull { it.emojiTypeface } }
                        ?: Typeface.DEFAULT
                    textSize = ep.fontSizePx
                    letterSpacing = 0f
                    textScaleX = 1f
                    isFakeBoldText = false
                    style = Paint.Style.FILL
                    color = 0xFFFFFFFF.toInt()
                    alpha = (ep.alpha * 255).toInt().coerceIn(0, 255)
                }
                val fm = emojiPaint.fontMetrics
                val emojiW = emojiPaint.measureText(ep.emoji).coerceAtLeast(ep.fontSizePx * 0.8f)
                val baselineOffset = -(fm.ascent + fm.descent) * 0.5f
                canvas.save()
                canvas.translate(ep.centerX, ep.centerY)
                canvas.scale(ep.scale, ep.scale)
                canvas.drawText(ep.emoji, -emojiW * 0.5f, baselineOffset, emojiPaint)
                canvas.restore()
            }
        }
    }

    internal fun inspectFrameLayoutAndEmojis(
        context: Context,
        words: List<Word>,
        template: CaptionTemplate,
        settings: CaptionSettings,
        timeMs: Long,
        frameW: Int,
        frameH: Int,
        manualBreaks: ManualBreaks = ManualBreaks(),
        overrides: CaptionStyleOverrides? = null,
        hookTitle: HookTitle? = null
    ): EmojiRenderInspection {
        if (frameW <= 0 || frameH <= 0 || !settings.enabled) {
            return EmojiRenderInspection(emptyList(), emptyList())
        }
        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) return EmojiRenderInspection(emptyList(), emptyList())
        val is916 = frameH > frameW
        val effectiveSyncMs = overrides?.syncMs ?: settings.syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption).coerceIn(2, 4)
        }
        val effTemplate = if (effectiveMaxWords != template.maxWords) template.copy(maxWords = effectiveMaxWords) else template
        val removePunct = settings.isRemovePunctuationEnabled(overrides, template.defaultShowPunctuation)
        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = effTemplate,
            manualBreaks = manualBreaks,
            syncMs = effectiveSyncMs,
            is916 = is916,
            wordsPerCaption = effectiveMaxWords,
            removePunctuation = removePunct
        )
        val activeGroup = CaptionGrouper.findActiveGroup(groups, timeMs)
            ?: return EmojiRenderInspection(emptyList(), emptyList())
        val isStackedKeyWord = template.stackedKeyWord || template.id == "stacked_key_word" || template.id == "typographic"
        val pickedKeywords = if (isStackedKeyWord) RuleBasedKeywordPicker.pick(groups, visibleWords) else emptySet()
        val keyWordColorForGroup = overrides?.emphasisColor ?: overrides?.highlightColor ?: template.highlightColor
        val keyWordLocalIndices: Set<Int>? = if (isStackedKeyWord) {
            val explicitOrPicked = activeGroup.words.mapIndexedNotNull { i, w ->
                val visibleIdx = visibleWords.indexOf(w)
                val isKey = w.style?.isKey == true || (w.style?.isKey != false && visibleIdx in pickedKeywords)
                if (isKey) i else null
            }
            if (explicitOrPicked.isNotEmpty()) setOf(explicitOrPicked.first())
            else activeGroup.words.indices.maxByOrNull { activeGroup.words[it].text.length }?.let { setOf(it) } ?: emptySet()
        } else null
        val timeline = CaptionTimeline.wordStatesAt(
            group = activeGroup,
            template = template,
            overrides = overrides,
            timeMs = timeMs,
            keyWordIndicesInGroup = keyWordLocalIndices
        )
        if (!timeline.isGroupVisible) return EmojiRenderInspection(emptyList(), emptyList())
        val layout = computeCaptionLayout(
            context = context,
            allWords = words,
            visibleWords = visibleWords,
            activeGroup = activeGroup,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = overrides,
            frameW = frameW,
            frameH = frameH,
            typographicKeywords = pickedKeywords,
            keyWordLocalIndices = keyWordLocalIndices ?: emptySet(),
            keyWordColorForGroup = keyWordColorForGroup,
            reportMissingFonts = false
        ) ?: return EmojiRenderInspection(emptyList(), emptyList())

        val refH = frameW * REFERENCE_ASPECT_9_16
        val posX = overrides?.positionX ?: settings.positionX
        var posY = overrides?.positionY ?: template.defaultPositionY ?: settings.positionY
        if (hookTitle != null && HookTitleRenderer.isVisibleAt(hookTitle, timeMs, null) &&
            hookTitle.positionPreset == HookPositionPreset.TOP && posY < 0.30f
        ) {
            posY = (HookTitleRenderer.resolveSafePositionY(hookTitle, posY, true) + 0.11f).coerceIn(0.28f, 0.90f)
        }
        val maxLineW = layout.lines.maxOfOrNull { it.totalWidth } ?: 0f
        val marginX = frameW * 0.04f
        val marginY = frameH * 0.04f
        val minCenterX = minOf(frameW * 0.5f, maxLineW * 0.5f + marginX)
        val maxCenterX = maxOf(frameW * 0.5f, frameW - maxLineW * 0.5f - marginX)
        val minCenterY = minOf(frameH * 0.5f, layout.totalBlockHeight * 0.5f + marginY)
        val maxCenterY = maxOf(frameH * 0.5f, frameH - layout.totalBlockHeight * 0.5f - marginY)
        val centerX = (frameW * posX).coerceIn(minCenterX, maxCenterX)
        val centerY = (frameH * posY).coerceIn(minCenterY, maxCenterY)
        val textAlphaMult = (overrides?.textOpacity ?: 1.0f).coerceIn(0f, 1f)

        val captionAvoidRectPx = RectF(
            centerX - maxLineW * 0.5f - layout.bgPadHPx,
            centerY + timeline.groupTranslateY * refH - layout.totalBlockHeight * 0.5f - layout.bgPadVPx,
            centerX + maxLineW * 0.5f + layout.bgPadHPx,
            centerY + timeline.groupTranslateY * refH + layout.totalBlockHeight * 0.5f + layout.bgPadVPx
        )
        val hookBounds = if (hookTitle != null && HookTitleRenderer.isVisibleAt(hookTitle, timeMs, null)) {
            HookTitleRenderer.computeHookBoundingBoxPx(
                context = context,
                hookTitle = hookTitle,
                frameW = frameW,
                frameH = frameH,
                captionPosY = posY,
                captionsEnabled = true,
                captionAvoidRectPx = captionAvoidRectPx
            )
        } else null

        val result = computeActiveEmojiPlacements(
            lines = layout.lines,
            totalBlockHeight = layout.totalBlockHeight,
            lineSpacingMult = layout.lineSpacingMult,
            isStackedKeyWord = isStackedKeyWord,
            centerX = centerX,
            centerY = centerY,
            groupTranslateY = timeline.groupTranslateY,
            groupScale = timeline.groupScale,
            groupAlpha = timeline.groupAlpha,
            refH = refH,
            frameW = frameW,
            frameH = frameH,
            timeMs = timeMs,
            textAlphaMultiplier = textAlphaMult,
            emojiTypeface = layout.lines.firstNotNullOfOrNull { l -> l.words.firstNotNullOfOrNull { it.emojiTypeface } },
            fallbackTypeface = layout.lines.firstOrNull()?.words?.firstOrNull()?.typeface ?: Typeface.DEFAULT,
            bgPadHPx = layout.bgPadHPx,
            bgPadVPx = layout.bgPadVPx,
            hasBgBox = layout.bgMode != BackgroundMode.NONE,
            avoidRectPx = hookBounds
        )
        return if (settings.emojisEnabled) {
            result.copy(hookBounds = hookBounds)
        } else {
            result.copy(emojiPlacements = emptyList(), hookBounds = hookBounds)
        }
    }

    private fun easeOutCubicEmoji(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    private fun computeActiveEmojiPlacements(
        lines: List<RenderLine>,
        totalBlockHeight: Float,
        lineSpacingMult: Float,
        isStackedKeyWord: Boolean,
        centerX: Float,
        centerY: Float,
        groupTranslateY: Float,
        groupScale: Float,
        groupAlpha: Float,
        refH: Float,
        frameW: Int,
        frameH: Int,
        timeMs: Long,
        textAlphaMultiplier: Float,
        emojiTypeface: Typeface?,
        fallbackTypeface: Typeface,
        bgPadHPx: Float,
        bgPadVPx: Float,
        hasBgBox: Boolean,
        avoidRectPx: RectF? = null
    ): EmojiRenderInspection {
        val wordRects = mutableListOf<RectF>()
        data class WordAnchor(
            val rw: RenderWord,
            val lineIndex: Int,
            val wordRect: RectF
        )
        val anchors = mutableListOf<WordAnchor>()
        val groupOriginY = centerY + groupTranslateY * refH
        val extraBoxX = if (hasBgBox) bgPadHPx else 0f
        val extraBoxY = if (hasBgBox) bgPadVPx else 0f

        var lineY = -totalBlockHeight / 2f
        for (lineIdx in lines.indices) {
            val line = lines[lineIdx]
            val hasKey = line.words.any { it.isKeyWord }
            val lineMult = if (isStackedKeyWord && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
            val baselineY = lineY + line.maxHeight * 0.82f

            for (rw in line.words) {
                val ws = rw.timelineState
                if (ws.visible && ws.alpha > 0.001f) {
                    val wordAnchorX = rw.x + ws.translateX * frameW
                    val wordAnchorY = baselineY + ws.translateY * refH
                    val pivotX = wordAnchorX + rw.width * 0.5f
                    val pivotY = wordAnchorY - rw.height * 0.35f
                    val halfW = (rw.width * 0.5f * ws.scale + extraBoxX) * groupScale
                    val topLocal = (-rw.height * 0.92f - (-rw.height * 0.35f)) * ws.scale - extraBoxY
                    val botLocal = (rw.height * 0.22f - (-rw.height * 0.35f)) * ws.scale + extraBoxY
                    val cxFrame = centerX + pivotX * groupScale
                    val cyFrame = groupOriginY + pivotY * groupScale
                    val rect = RectF(
                        cxFrame - halfW,
                        cyFrame + topLocal * groupScale,
                        cxFrame + halfW,
                        cyFrame + botLocal * groupScale
                    )
                    wordRects.add(rect)
                    anchors.add(WordAnchor(rw, lineIdx, rect))
                }
            }
            lineY += line.maxHeight * lineMult
        }

        if (wordRects.isEmpty()) return EmojiRenderInspection(emptyList(), emptyList())

        val blockMinTop = wordRects.minOf { it.top }
        val blockMaxBottom = wordRects.maxOf { it.bottom }
        val blockMinLeft = wordRects.minOf { it.left }
        val blockMaxRight = wordRects.maxOf { it.right }
        val marginX = (frameW * 0.03f).coerceAtLeast(8f)
        val marginY = (frameH * 0.02f).coerceAtLeast(8f)
        val placements = mutableListOf<EmojiPlacement>()

        val animDurMs = 180f
        for (anchor in anchors) {
            val emoji = anchor.rw.rawWord.emoji?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val ws = anchor.rw.timelineState
            if (timeMs < ws.effectiveStartMs) continue

            val elapsedMs = (timeMs - ws.effectiveStartMs).coerceAtLeast(0L).toFloat()
            val prog = (elapsedMs / animDurMs).coerceIn(0f, 1f)
            val fadeIn = easeOutCubicEmoji((prog * 1.45f).coerceIn(0f, 1f))
            val popScale = if (prog < 0.6f) {
                val t = easeOutCubicEmoji(prog / 0.6f)
                0.55f + (1.16f - 0.55f) * t
            } else {
                val t = easeOutCubicEmoji((prog - 0.6f) / 0.4f)
                1.16f - (1.16f - 1.0f) * t
            }
            val finalAlpha = (fadeIn * groupAlpha * textAlphaMultiplier).coerceIn(0f, 1f)
            val emojiSizePx = (anchor.rw.fontSizePx * 0.80f).coerceIn(frameW * 0.045f, frameW * 0.13f)
            val measuredW = measureWord(
                text = emoji,
                typeface = emojiTypeface ?: fallbackTypeface,
                sizePx = emojiSizePx
            ).coerceAtLeast(emojiSizePx)
            val reserveScale = maxOf(1.16f, popScale)
            val boxW = measuredW * reserveScale + 6f
            val boxH = emojiSizePx * 1.15f * reserveScale + 6f
            val halfW = boxW * 0.5f
            val halfH = boxH * 0.5f
            val gapPx = maxOf(10f, emojiSizePx * 0.24f)

            val aboveCenterY = blockMinTop - gapPx - halfH
            val belowCenterY = blockMaxBottom + gapPx + halfH
            val rowAboveFarY = blockMinTop - gapPx * 2f - boxH - halfH
            val rowBelowFarY = blockMaxBottom + gapPx * 2f + boxH + halfH
            val preferAbove = anchor.lineIndex == 0
            val yCandidates = buildList {
                if (preferAbove) {
                    if (aboveCenterY - halfH >= marginY) add(aboveCenterY)
                    if (belowCenterY + halfH <= frameH - marginY) add(belowCenterY)
                    if (rowAboveFarY - halfH >= marginY) add(rowAboveFarY)
                    if (rowBelowFarY + halfH <= frameH - marginY) add(rowBelowFarY)
                } else {
                    if (belowCenterY + halfH <= frameH - marginY) add(belowCenterY)
                    if (aboveCenterY - halfH >= marginY) add(aboveCenterY)
                    if (rowBelowFarY + halfH <= frameH - marginY) add(rowBelowFarY)
                    if (rowAboveFarY - halfH >= marginY) add(rowAboveFarY)
                }
                add(aboveCenterY.coerceIn(marginY + halfH, frameH - marginY - halfH))
                add(belowCenterY.coerceIn(marginY + halfH, frameH - marginY - halfH))
            }.distinct()

            val baseX = anchor.wordRect.centerX().coerceIn(marginX + halfW, frameW - marginX - halfW)
            val stepX = boxW + 8f
            val xOffsets = floatArrayOf(0f, stepX, -stepX, stepX * 2f, -stepX * 2f, stepX * 3f, -stepX * 3f)

            var chosenRect: RectF? = null
            var chosenX = baseX
            var chosenY = yCandidates.first()

            fun isSpotFree(candRect: RectF): Boolean {
                val overlapsWord = wordRects.any { RectF.intersects(candRect, it) }
                val overlapsEmoji = placements.any { RectF.intersects(candRect, it.bounds) }
                val overlapsHook = avoidRectPx != null && RectF.intersects(candRect, avoidRectPx)
                return !overlapsWord && !overlapsEmoji && !overlapsHook
            }

            outer@ for (candY in yCandidates) {
                for (dx in xOffsets) {
                    val candX = (baseX + dx).coerceIn(marginX + halfW, frameW - marginX - halfW)
                    val candRect = RectF(candX - halfW, candY - halfH, candX + halfW, candY + halfH)
                    if (isSpotFree(candRect)) {
                        chosenRect = candRect
                        chosenX = candX
                        chosenY = candY
                        break@outer
                    }
                }
            }

            // Fallback 1: place left or right outside entire block (checking word center, top, bottom)
            if (chosenRect == null) {
                val sideXs = listOf(
                    blockMaxRight + gapPx + halfW,
                    blockMinLeft - gapPx - halfW
                )
                val sideYs = listOf(
                    anchor.wordRect.centerY().coerceIn(marginY + halfH, frameH - marginY - halfH),
                    (blockMinTop + halfH).coerceIn(marginY + halfH, frameH - marginY - halfH),
                    (blockMaxBottom - halfH).coerceIn(marginY + halfH, frameH - marginY - halfH)
                ).distinct()
                sideOuter@ for (sx in sideXs) {
                    if (sx - halfW < 0f || sx + halfW > frameW) continue
                    for (sy in sideYs) {
                        val candRect = RectF(sx - halfW, sy - halfH, sx + halfW, sy + halfH)
                        if (isSpotFree(candRect)) {
                            chosenRect = candRect
                            chosenX = sx
                            chosenY = sy
                            break@sideOuter
                        }
                    }
                }
            }

            // Fallback 2: fine 2D free-spot sweep outside block with compact box if frame is tight
            var finalEmojiSizePx = emojiSizePx
            if (chosenRect == null) {
                val compactScale = 0.78f
                val cHalfW = halfW * compactScale
                val cHalfH = halfH * compactScale
                val yBands = listOf(
                    (blockMinTop - gapPx * 0.6f - cHalfH).coerceIn(marginY + cHalfH, frameH - marginY - cHalfH),
                    (blockMaxBottom + gapPx * 0.6f + cHalfH).coerceIn(marginY + cHalfH, frameH - marginY - cHalfH),
                    marginY + cHalfH,
                    frameH - marginY - cHalfH
                ).distinct()
                val xGridSteps = 7
                sweep@ for (sy in yBands) {
                    for (gx in 0..xGridSteps) {
                        val frac = gx.toFloat() / xGridSteps
                        val sx = (marginX + cHalfW) + frac * ((frameW - marginX - cHalfW) - (marginX + cHalfW)).coerceAtLeast(0f)
                        val candRect = RectF(sx - cHalfW, sy - cHalfH, sx + cHalfW, sy + cHalfH)
                        if (isSpotFree(candRect)) {
                            chosenRect = candRect
                            chosenX = sx
                            chosenY = sy
                            finalEmojiSizePx = emojiSizePx * compactScale
                            break@sweep
                        }
                    }
                }
            }

            if (chosenRect != null) {
                placements.add(
                    EmojiPlacement(
                        wordIndex = anchor.rw.globalIndex,
                        emoji = emoji,
                        centerX = chosenX,
                        centerY = chosenY,
                        fontSizePx = finalEmojiSizePx,
                        alpha = finalAlpha,
                        scale = popScale,
                        bounds = chosenRect
                    )
                )
            }
        }
        return EmojiRenderInspection(wordRects = wordRects, emojiPlacements = placements)
    }

    private fun drawWordRuns(
        canvas: Canvas,
        rw: RenderWord,
        drawnRuns: List<TextRun>,
        drawnGlyphWidth: Float,
        glyphDrawX: Float,
        layout: ComputedCaptionLayout,
        template: CaptionTemplate,
        refH: Float,
        isStackedKeyWord: Boolean,
        effectiveAlpha: Int,
        ws: WordTimelineState
    ) {
        val isKaraoke = template.karaokeSweep && !rw.hasEmoji
        val resolvedGlowActive = layout.glowEnabled && layout.glowStrength > 0f &&
            (!template.activeGlowOnly || ws.glowAlpha > 0.01f)

        // Pass 1: Neon Glow halo behind outline/fill
        if (resolvedGlowActive) {
            val glowBlurPx = (rw.fontSizePx * 0.34f * (layout.glowStrength / 100f)).coerceAtLeast(1.5f)
            val glowAlphaByte = (ws.alpha * ws.glowAlpha * (0.40f + 0.55f * (layout.glowStrength / 100f)) * 255).toInt().coerceIn(0, 255)
            glowPaint.apply {
                applyWordPaint(
                    paint = this,
                    typeface = rw.typeface,
                    sizePx = rw.fontSizePx,
                    letterSpacingEm = rw.letterSpacingEm,
                    fakeBold = rw.fakeBold,
                    textScaleX = rw.textScaleX
                )
                style = Paint.Style.FILL
                color = layout.glowColor.toInt()
                alpha = glowAlphaByte
                maskFilter = BlurMaskFilter(glowBlurPx, BlurMaskFilter.Blur.NORMAL)
            }
            var gx = glyphDrawX
            for (run in drawnRuns) {
                if (run.text.isEmpty() || run.isEmoji) {
                    if (run.isEmoji) {
                        gx += measureWord(run.text, rw.emojiTypeface ?: rw.typeface, rw.fontSizePx * 0.98f, 0f, false, rw.textScaleX)
                    }
                    continue
                }
                canvas.drawText(run.text, gx, 0f, glowPaint)
                gx += glowPaint.measureText(run.text)
            }
            glowPaint.maskFilter = null
        }

        // Pass 2: Outline stroke (drawn once for plain text runs)
        if (layout.hasOutline && rw.outlineStrokePx > 0f) {
            outlinePaint.apply {
                applyWordPaint(
                    paint = this,
                    typeface = rw.typeface,
                    sizePx = rw.fontSizePx,
                    letterSpacingEm = rw.letterSpacingEm,
                    fakeBold = rw.fakeBold,
                    textScaleX = rw.textScaleX
                )
                style = Paint.Style.STROKE
                strokeWidth = rw.outlineStrokePx
                strokeJoin = Paint.Join.ROUND
                strokeCap = Paint.Cap.ROUND
                color = layout.outlineCol.toInt()
                alpha = (ws.alpha * layout.outlineOp * 255).toInt().coerceIn(0, 255)
            }
            var ox = glyphDrawX
            for (run in drawnRuns) {
                if (run.text.isEmpty()) continue
                if (run.isEmoji) {
                    ox += measureWord(run.text, rw.emojiTypeface ?: rw.typeface, rw.fontSizePx * 0.98f, 0f, false, rw.textScaleX)
                } else {
                    canvas.drawText(run.text, ox, 0f, outlinePaint)
                    ox += outlinePaint.measureText(run.text)
                }
            }
        }

        // Pass 3: Main text fill (handles Karaoke L->R sweep, vertical gradient, active color blend, and emoji runs)
        if (isKaraoke && drawnRuns.size == 1 && !drawnRuns[0].isEmoji) {
            val plain = drawnRuns[0].text
            // Unspoken base layer at inactiveTextOpacity
            val inactiveAlpha = (effectiveAlpha * Color.alpha(rw.inactiveColor) / 255f).toInt().coerceIn(0, 255)
            configureTextPaint(
                rw = rw,
                layout = layout,
                refH = refH,
                isStackedKeyWord = isStackedKeyWord,
                effectiveAlpha = inactiveAlpha,
                wsAlpha = ws.alpha,
                overrideColor = rw.inactiveColor
            )
            canvas.drawText(plain, glyphDrawX, 0f, textPaint)

            val sweepFrac = ws.karaokeFillFraction.coerceIn(0f, 1f)
            if (sweepFrac > 0.005f) {
                canvas.save()
                canvas.clipRect(
                    glyphDrawX - rw.outlineStrokePx,
                    -rw.height * 1.25f,
                    glyphDrawX + drawnGlyphWidth * sweepFrac,
                    rw.height * 0.45f
                )
                configureTextPaint(
                    rw = rw,
                    layout = layout,
                    refH = refH,
                    isStackedKeyWord = isStackedKeyWord,
                    effectiveAlpha = effectiveAlpha,
                    wsAlpha = ws.alpha,
                    overrideColor = rw.highlightColor
                )
                canvas.drawText(plain, glyphDrawX, 0f, textPaint)
                canvas.restore()
            }
            textPaint.shader = null
            return
        }

        var runX = glyphDrawX
        val activeGradientShader = if (template.gradientTopColor != null && template.gradientBottomColor != null && rw.isActive) {
            val topCol = ColorUtils.blendARGB(rw.color, template.gradientTopColor.toInt(), ws.gradientAlpha)
            val botCol = ColorUtils.blendARGB(rw.color, template.gradientBottomColor.toInt(), ws.gradientAlpha)
            LinearGradient(
                0f, -rw.height * 0.85f, 0f, rw.height * 0.12f,
                topCol, botCol, Shader.TileMode.CLAMP
            )
        } else {
            null
        }

        for (run in drawnRuns) {
            if (run.text.isEmpty()) continue
            if (run.isEmoji) {
                emojiPaint.apply {
                    typeface = rw.emojiTypeface ?: rw.typeface
                    textSize = rw.fontSizePx * 0.98f
                    letterSpacing = 0f
                    textScaleX = rw.textScaleX
                    isFakeBoldText = false
                    style = Paint.Style.FILL
                    color = 0xFFFFFFFF.toInt()
                    alpha = effectiveAlpha
                }
                canvas.drawText(run.text, runX, 0f, emojiPaint)
                runX += emojiPaint.measureText(run.text)
            } else {
                configureTextPaint(
                    rw = rw,
                    layout = layout,
                    refH = refH,
                    isStackedKeyWord = isStackedKeyWord,
                    effectiveAlpha = effectiveAlpha,
                    wsAlpha = ws.alpha,
                    shaderOverride = activeGradientShader
                )
                canvas.drawText(run.text, runX, 0f, textPaint)
                runX += textPaint.measureText(run.text)
            }
        }
        textPaint.shader = null
    }

    private fun configureTextPaint(
        rw: RenderWord,
        layout: ComputedCaptionLayout,
        refH: Float,
        isStackedKeyWord: Boolean,
        effectiveAlpha: Int,
        wsAlpha: Float,
        overrideColor: Int? = null,
        shaderOverride: Shader? = null
    ) {
        textPaint.apply {
            applyWordPaint(
                paint = this,
                typeface = rw.typeface,
                sizePx = rw.fontSizePx,
                letterSpacingEm = rw.letterSpacingEm,
                fakeBold = rw.fakeBold,
                textScaleX = rw.textScaleX
            )
            style = Paint.Style.FILL
            shader = shaderOverride
            color = overrideColor ?: rw.color
            alpha = effectiveAlpha
            if (isStackedKeyWord) {
                if (rw.isKeyWord) {
                    val sA = (0xCC * wsAlpha).toInt().coerceIn(0, 255)
                    setShadowLayer(refH * 0.002f, 0f, refH * 0.004f, sA shl 24)
                } else {
                    val sA = (0x99 * wsAlpha).toInt().coerceIn(0, 255)
                    setShadowLayer(refH * 0.006f, 0f, refH * 0.002f, sA shl 24)
                }
            } else if (layout.hasShadow) {
                val sA = (layout.shadowOpacity * wsAlpha * 255).toInt().coerceIn(0, 255)
                val sCol = (layout.shadowColorLong.toInt() and 0x00FFFFFF) or (sA shl 24)
                setShadowLayer(layout.shadowBlurPx, layout.shadowDxPx, layout.shadowDyPx, sCol)
            } else {
                clearShadowLayer()
            }
        }
    }

    private fun computeCaptionLayoutCached(
        context: Context,
        allWords: List<Word>,
        visibleWords: List<Word>,
        activeGroup: CaptionGroup,
        timeline: GroupTimelineState,
        template: CaptionTemplate,
        settings: CaptionSettings,
        overrides: CaptionStyleOverrides?,
        frameW: Int,
        frameH: Int,
        selectedWordIndices: Set<Int>,
        typographicKeywords: Set<Int>,
        keyWordLocalIndices: Set<Int>,
        keyWordColorForGroup: Long,
        reportMissingFonts: Boolean,
        backgroundLuminance: Float?
    ): ComputedCaptionLayout? {
        val resolvedAutoContrast = overrides?.autoContrast ?: settings.autoContrast
        val resolvedTextColor = (overrides?.textColor ?: template.textColor).toInt()
        val needsContrastBoost = resolvedAutoContrast && backgroundLuminance != null &&
            shouldBoostAutoContrast(resolvedTextColor, backgroundLuminance)

        val cacheKey = buildLayoutCacheKey(
            activeGroup = activeGroup,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = overrides,
            frameW = frameW,
            frameH = frameH,
            selectedWordIndices = selectedWordIndices,
            needsContrastBoost = needsContrastBoost,
            keyWordColorForGroup = keyWordColorForGroup
        )

        val cached = layoutCache.get(cacheKey)
        if (cached != null) {
            return attachTimelineStates(cached, timeline)
        }

        val computed = computeCaptionLayout(
            context = context,
            allWords = allWords,
            visibleWords = visibleWords,
            activeGroup = activeGroup,
            timeline = timeline,
            template = template,
            settings = settings,
            overrides = overrides,
            frameW = frameW,
            frameH = frameH,
            selectedWordIndices = selectedWordIndices,
            typographicKeywords = typographicKeywords,
            keyWordLocalIndices = keyWordLocalIndices,
            keyWordColorForGroup = keyWordColorForGroup,
            reportMissingFonts = reportMissingFonts,
            backgroundLuminance = backgroundLuminance
        ) ?: return null

        layoutCache.put(cacheKey, computed)
        return computed
    }

    private fun buildLayoutCacheKey(
        activeGroup: CaptionGroup,
        timeline: GroupTimelineState,
        template: CaptionTemplate,
        settings: CaptionSettings,
        overrides: CaptionStyleOverrides?,
        frameW: Int,
        frameH: Int,
        selectedWordIndices: Set<Int>,
        needsContrastBoost: Boolean,
        keyWordColorForGroup: Long
    ): Int {
        var h = activeGroup.words.hashCode()
        h = 31 * h + activeGroup.startMs.hashCode()
        h = 31 * h + template.id.hashCode()
        h = 31 * h + (overrides?.hashCode() ?: 0)
        h = 31 * h + settings.templateId.hashCode()
        h = 31 * h + settings.activeVariantId.hashCode()
        h = 31 * h + (settings.fontIdOverride?.hashCode() ?: 0)
        h = 31 * h + settings.sizeScale.hashCode()
        h = 31 * h + settings.censorProfanity.hashCode()
        h = 31 * h + settings.emojisEnabled.hashCode()
        h = 31 * h + settings.wordsPerCaption
        h = 31 * h + settings.languageCode.hashCode()
        h = 31 * h + (settings.showPunctuation?.hashCode() ?: 0)
        h = 31 * h + (settings.removePunctuation?.hashCode() ?: 0)
        h = 31 * h + timeline.activeWordIndex
        h = 31 * h + selectedWordIndices.hashCode()
        h = 31 * h + if (needsContrastBoost) 1 else 0
        h = 31 * h + keyWordColorForGroup.hashCode()
        h = 31 * h + frameW
        h = 31 * h + frameH
        return h
    }

    private fun attachTimelineStates(
        cached: ComputedCaptionLayout,
        timeline: GroupTimelineState
    ): ComputedCaptionLayout {
        val updatedLines = cached.lines.map { line ->
            val updatedWords = line.words.map { rw ->
                val freshState = timeline.wordStates.getOrNull(rw.localIndex) ?: rw.timelineState
                val activeBaseColor = if (rw.isActive) {
                    ColorUtils.blendARGB(rw.inactiveColor, rw.highlightColor, freshState.colorBlendFraction)
                } else {
                    rw.color
                }
                rw.copy(color = activeBaseColor, timelineState = freshState)
            }
            line.copy(words = updatedWords)
        }
        return cached.copy(lines = updatedLines)
    }

    internal fun computeCaptionLayout(
        context: Context,
        allWords: List<Word>,
        visibleWords: List<Word>,
        activeGroup: CaptionGroup,
        timeline: GroupTimelineState,
        template: CaptionTemplate,
        settings: CaptionSettings,
        overrides: CaptionStyleOverrides?,
        frameW: Int,
        frameH: Int,
        selectedWordIndices: Set<Int> = emptySet(),
        typographicKeywords: Set<Int> = emptySet(),
        keyWordLocalIndices: Set<Int> = emptySet(),
        keyWordColorForGroup: Long = 0xFFB66CFF,
        reportMissingFonts: Boolean = true,
        backgroundLuminance: Float? = null
    ): ComputedCaptionLayout? {
        if (frameW <= 0 || frameH <= 0 || activeGroup.words.isEmpty()) return null

        val refH = frameW * REFERENCE_ASPECT_9_16
        val isStackedKeyWord = template.stackedKeyWord || template.id == "stacked_key_word" || template.id == "typographic"

        val resolvedSizeScale = overrides?.sizeScale ?: settings.sizeScale
        val unshrunkBaseFontSizePx = refH * template.fontSize * resolvedSizeScale
        val baseFontId = overrides?.fontId ?: settings.fontIdOverride
            ?: FontRepository.resolveTemplateFontId(context, template, reportMissing = reportMissingFonts)
        val baseTypeface = FontRepository.resolve(context, baseFontId)
        val emojiTypeface = FontRepository.resolveEmojiTypeface(context)

        val resolvedActiveWordMode = overrides?.activeWordStyle ?: template.activeWord
        val resolvedHighlightColor = overrides?.highlightColor ?: template.highlightColor
        val resolvedEmphasisColor = overrides?.emphasisColor ?: resolvedHighlightColor
        val resolvedTextColor = overrides?.textColor ?: template.textColor
        val letterSpacingEm = overrides?.letterSpacing ?: 0f
        val wordSpacingEm = (overrides?.wordSpacing ?: 0f).coerceIn(-0.10f, 0.60f)
        val removePunctuation = settings.isRemovePunctuationEnabled(overrides, template.defaultShowPunctuation)
        val showPunctuation = !removePunctuation
        val autoContrast = overrides?.autoContrast ?: settings.autoContrast

        val resolvedBgMode = when {
            overrides?.box?.enabled == false -> BackgroundMode.NONE
            overrides?.box?.mode != null -> overrides.box.mode
            overrides?.box?.enabled == true -> template.box?.mode?.takeIf { it != BackgroundMode.NONE } ?: BackgroundMode.ROUNDED_BOX
            template.box != null && (resolvedActiveWordMode != ActiveWordMode.BOX || template.box.mode == BackgroundMode.PER_WORD_BOX) -> template.box.mode
            else -> BackgroundMode.NONE
        }
        val bgColor = overrides?.box?.color ?: template.box?.color ?: 0xFF16181D
        val bgOpacity = (overrides?.box?.opacity ?: template.box?.opacity ?: 0.85f).coerceIn(0f, 1f)
        val bgCornerRatio = overrides?.box?.cornerRadius ?: template.box?.cornerRadius ?: 0.012f
        val bgPadRatio = overrides?.box?.padding ?: template.box?.paddingHorizontal ?: 0.018f

        val resolvedGlowEnabled = overrides?.glowEnabled ?: template.defaultGlowEnabled
        val resolvedGlowColor = overrides?.glowColor ?: template.defaultGlowColor ?: resolvedHighlightColor
        val resolvedGlowStrength = (overrides?.glowStrength ?: template.defaultGlowStrength).coerceIn(0f, 100f)

        val needsContrastBoost = autoContrast && backgroundLuminance != null &&
            shouldBoostAutoContrast(resolvedTextColor.toInt(), backgroundLuminance)

        val baseOutlineCol = overrides?.outlineColor ?: template.outlineColor
        val outlineCol = if (needsContrastBoost) {
            val textLum = ColorUtils.calculateLuminance(resolvedTextColor.toInt())
            if (textLum > 0.35) 0xFF0D0E11 else 0xFFF8FAFC
        } else {
            baseOutlineCol
        }
        val baseOutlineW = overrides?.outlineWidth ?: template.outlineWidth
        val outlineW = if (needsContrastBoost) {
            maxOf(baseOutlineW * 1.35f, baseOutlineW + 0.002f, 0.0055f)
        } else {
            baseOutlineW
        }
        val baseOutlineOp = (overrides?.outlineOpacity ?: 1.0f).coerceIn(0f, 1f)
        val outlineOp = if (needsContrastBoost) maxOf(baseOutlineOp, 0.95f) else baseOutlineOp

        val shadowConfig = overrides?.shadow
        val shadowColorLong = if (needsContrastBoost) {
            val textLum = ColorUtils.calculateLuminance(resolvedTextColor.toInt())
            if (textLum > 0.35) 0xFF000000 else 0xFFF8FAFC
        } else {
            shadowConfig?.color ?: 0xFF000000
        }
        val baseShadowOpacity = (shadowConfig?.opacity ?: (if (template.shadow) template.shadowOpacity else 0.0f)).coerceIn(0f, 1f)
        val shadowOpacity = if (needsContrastBoost) maxOf(baseShadowOpacity, 0.92f) else baseShadowOpacity
        val defaultBlur = if (template.shadowSoft) template.shadowBlurRatio else 0f
        val shadowBlurRatio = if (needsContrastBoost) maxOf(shadowConfig?.blur ?: defaultBlur, 0.007f) else (shadowConfig?.blur ?: defaultBlur)
        val shadowDxRatio = shadowConfig?.dx ?: template.shadowDxRatio
        val shadowDyRatio = if (needsContrastBoost) maxOf(shadowConfig?.dy ?: template.shadowDyRatio, 0.004f) else (shadowConfig?.dy ?: template.shadowDyRatio)

        val maxLineWidth = frameW * MAX_FRAME_WIDTH_FRACTION
        val allowSingleWordLine = template.groupMode == CaptionGroupMode.SINGLE_WORD ||
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption) == 1
        val maxLines = if (allowSingleWordLine) {
            if (activeGroup.words.size > 1) 2 else 1
        } else {
            template.maxLines.coerceIn(1, 2)
        }
        val isRtl = TranscriptionLanguages.isRtlLanguage(settings.languageCode) ||
            activeGroup.words.any { TranscriptionLanguages.containsRtlText(it.text) }
        val textLocale = Locale.forLanguageTag(
            if (settings.languageCode == "auto" || settings.languageCode.isBlank()) Locale.getDefault().toLanguageTag()
            else settings.languageCode
        )

        data class PreparedWord(
            val localIndex: Int,
            val globalIndex: Int,
            val rawWord: Word,
            val displayText: String,
            val runs: List<TextRun>,
            val hasEmoji: Boolean,
            val isActive: Boolean,
            val isSelected: Boolean,
            val isKeyWord: Boolean,
            val restWordScale: Float,
            val wordTypeface: Typeface,
            val fakeBold: Boolean,
            val wordColor: Int,
            val inactiveWordColor: Int,
            val highlightWordColor: Int,
            val hasActiveBox: Boolean,
            val hasUnderline: Boolean,
            val wordState: WordTimelineState
        )

        val effectiveKeySet = if (isStackedKeyWord) {
            if (keyWordLocalIndices.isNotEmpty()) {
                keyWordLocalIndices
            } else {
                activeGroup.words.indices.maxByOrNull { activeGroup.words[it].text.length }?.let { setOf(it) } ?: emptySet()
            }
        } else {
            emptySet()
        }

        val preparedWords = mutableListOf<PreparedWord>()
        for (i in activeGroup.words.indices) {
            val word = activeGroup.words[i]
            val globalIdx = allWords.indexOf(word)
            val wordState = timeline.wordStates.getOrNull(i) ?: continue
            val isWordActive = wordState.isActive
            val isWordSelected = selectedWordIndices.contains(globalIdx)
            val isHighlightedWord = word.style?.isKey == true || word.isSuggestedHighlight
            val isKeyWord = if (isStackedKeyWord) i in effectiveKeySet else isHighlightedWord

            val rawCensored = ProfanityFilter.resolveDisplayText(word, settings.censorProfanity)
            val cleanWordEmoji = word.emoji?.trim()?.takeIf { it.isNotEmpty() }
            val censored = if (cleanWordEmoji != null && rawCensored.trimEnd().endsWith(cleanWordEmoji)) {
                val stripped = rawCensored.trimEnd().removeSuffix(cleanWordEmoji).trim()
                if (stripped.isNotEmpty()) stripped else rawCensored
            } else {
                rawCensored
            }
            val punctFormatted = formatPunctuation(censored, showPunctuation)
            val effectiveCase = overrides?.textCase ?: if (template.lowercaseOnly) "LOWER" else null
            val text = if (isStackedKeyWord && !isKeyWord && overrides?.textCase == null) {
                punctFormatted.lowercase(textLocale)
            } else {
                formatTextCase(
                    rawText = punctFormatted,
                    textCase = effectiveCase,
                    wordAllCaps = word.style?.allCaps,
                    templateAllCaps = template.allCaps,
                    locale = textLocale
                )
            }
            val runs = segmentTextRuns(text)
            val hasEmoji = runs.any { it.isEmoji }

            val restWordScale = if (isStackedKeyWord) {
                if (isKeyWord) template.keyWordScaleFactor.coerceIn(1.5f, 2.3f) else 0.58f
            } else {
                (word.style?.scale ?: 1.0f).coerceIn(0.6f, 2.5f)
            }

            val resolvedWordFontId = word.style?.fontId ?: baseFontId
            val requestedWeight = overrides?.fontWeight
            val isItalic = word.style?.italic ?: (resolvedWordFontId.contains("italic"))
            val wordTypeface = if (isStackedKeyWord && overrides?.fontId == null && overrides?.fontWeight == null) {
                if (isKeyWord) {
                    FontRepository.resolveWithWeight(context, baseFontId, 800, isItalic)
                } else {
                    FontRepository.resolveWithWeight(context, "inter_medium", 500, false)
                }
            } else {
                FontRepository.resolveWithWeight(context, resolvedWordFontId, requestedWeight, isItalic)
            }
            val effectiveBold = word.style?.bold ?: ((requestedWeight ?: 0) >= 700)
            val wordFakeBold = effectiveBold && !wordTypeface.isBold

            val baseInactiveInt = if (template.inactiveTextOpacity < 0.99f) {
                ColorUtils.setAlphaComponent(resolvedTextColor.toInt(), (template.inactiveTextOpacity * 255).toInt().coerceIn(0, 255))
            } else {
                resolvedTextColor.toInt()
            }
            val highlightInt = resolvedHighlightColor.toInt()
            val manualOrAiHighlightInt = if (highlightInt != resolvedTextColor.toInt()) {
                highlightInt
            } else {
                resolvedEmphasisColor.toInt().takeIf { it != resolvedTextColor.toInt() } ?: 0xFFFFD400.toInt()
            }

            val targetWordColor = if (word.style?.textColor != null) {
                word.style.textColor.toInt()
            } else if (isStackedKeyWord && isKeyWord) {
                keyWordColorForGroup.toInt()
            } else if (!isStackedKeyWord && isHighlightedWord && !isWordActive) {
                manualOrAiHighlightInt
            } else if (template.keepSpokenColored && !isWordActive && timeline.activeWordIndex > i) {
                highlightInt
            } else if (isWordActive) {
                when (resolvedActiveWordMode) {
                    ActiveWordMode.COLOR, ActiveWordMode.BOX, ActiveWordMode.UNDERLINE, ActiveWordMode.SCALE ->
                        ColorUtils.blendARGB(
                            if (isHighlightedWord && !isStackedKeyWord) manualOrAiHighlightInt else baseInactiveInt,
                            highlightInt,
                            wordState.colorBlendFraction
                        )
                    ActiveWordMode.NONE -> if (isHighlightedWord && !isStackedKeyWord) manualOrAiHighlightInt else baseInactiveInt
                }
            } else {
                baseInactiveInt
            }

            preparedWords.add(
                PreparedWord(
                    localIndex = i,
                    globalIndex = globalIdx,
                    rawWord = word,
                    displayText = text,
                    runs = runs,
                    hasEmoji = hasEmoji,
                    isActive = isWordActive,
                    isSelected = isWordSelected,
                    isKeyWord = isKeyWord,
                    restWordScale = restWordScale,
                    wordTypeface = wordTypeface,
                    fakeBold = wordFakeBold,
                    wordColor = targetWordColor,
                    inactiveWordColor = baseInactiveInt,
                    highlightWordColor = highlightInt,
                    hasActiveBox = isWordActive && resolvedActiveWordMode == ActiveWordMode.BOX,
                    hasUnderline = isWordActive && resolvedActiveWordMode == ActiveWordMode.UNDERLINE,
                    wordState = wordState
                )
            )
        }

        if (preparedWords.isEmpty()) return null

        val hasSlidingOrActiveBox = resolvedActiveWordMode == ActiveWordMode.BOX
        val hasPerWordBox = resolvedBgMode == BackgroundMode.PER_WORD_BOX

        fun buildRenderWords(shrinkFactor: Float, clampExtremeSingleTokenWidth: Boolean): List<RenderWord> {
            val basePx = unshrunkBaseFontSizePx * shrinkFactor
            val hasShadowNow = shadowOpacity > 0f
            val shadowDxPx = frameW * shadowDxRatio * shrinkFactor
            val tiltSlantExtra = if (abs(template.tiltDeg) > 0.1f || template.wobbleDeg > 0.1f) {
                abs(sin(Math.toRadians((abs(template.tiltDeg) + template.wobbleDeg).toDouble()))).toFloat()
            } else 0f

            val perWordBoxPad = if (hasPerWordBox) {
                frameW * bgPadRatio * resolvedSizeScale * shrinkFactor
            } else if (hasSlidingOrActiveBox) {
                frameW * 0.015f * resolvedSizeScale * shrinkFactor
            } else 0f

            return preparedWords.map { pw ->
                val wordFontSize = basePx * pw.restWordScale
                val effectiveRatio = if (overrides?.outlineWidth == null && template.outlineRatioOfFontSize != null) {
                    template.outlineRatioOfFontSize
                } else null
                val rawOutlinePx = if (effectiveRatio != null) {
                    wordFontSize * effectiveRatio * 2f
                } else {
                    refH * outlineW * resolvedSizeScale * shrinkFactor * (wordFontSize / basePx.coerceAtLeast(1f))
                }
                val hasOutlineNow = rawOutlinePx > 0f && (outlineCol ushr 24) > 0 && outlineOp > 0f
                val wordOutlineStrokePx = if (hasOutlineNow) rawOutlinePx else 0f
                val wordShadowDxPx = if (!isStackedKeyWord && hasShadowNow) shadowDxPx else 0f
                val tiltPad = tiltSlantExtra * wordFontSize * 0.25f

                val leftPad = wordOutlineStrokePx + perWordBoxPad + tiltPad + if (wordShadowDxPx < 0f) -wordShadowDxPx else 0f
                val rightPad = wordOutlineStrokePx + perWordBoxPad + tiltPad + if (wordShadowDxPx > 0f) wordShadowDxPx else 0f

                var wordTextScaleX = 1.0f
                var glyphWidth = measureWordRuns(
                    runs = pw.runs,
                    wordTypeface = pw.wordTypeface,
                    emojiTypeface = emojiTypeface,
                    sizePx = wordFontSize,
                    letterSpacingEm = letterSpacingEm,
                    fakeBold = pw.fakeBold,
                    textScaleX = wordTextScaleX
                )
                if (clampExtremeSingleTokenWidth && glyphWidth + leftPad + rightPad > maxLineWidth && glyphWidth > 0f) {
                    val availableForGlyph = (maxLineWidth - leftPad - rightPad).coerceAtLeast(maxLineWidth * 0.45f)
                    wordTextScaleX = (availableForGlyph / glyphWidth).coerceIn(0.45f, 1.0f)
                    glyphWidth = measureWordRuns(
                        runs = pw.runs,
                        wordTypeface = pw.wordTypeface,
                        emojiTypeface = emojiTypeface,
                        sizePx = wordFontSize,
                        letterSpacingEm = letterSpacingEm,
                        fakeBold = pw.fakeBold,
                        textScaleX = wordTextScaleX
                    )
                }

                RenderWord(
                    localIndex = pw.localIndex,
                    globalIndex = pw.globalIndex,
                    rawWord = pw.rawWord,
                    displayText = pw.displayText,
                    runs = pw.runs,
                    hasEmoji = pw.hasEmoji,
                    isActive = pw.isActive,
                    isSelected = pw.isSelected,
                    isKeyWord = pw.isKeyWord,
                    fontSizePx = wordFontSize,
                    typeface = pw.wordTypeface,
                    emojiTypeface = emojiTypeface,
                    letterSpacingEm = letterSpacingEm,
                    fakeBold = pw.fakeBold,
                    textScaleX = wordTextScaleX,
                    glyphWidth = glyphWidth,
                    outlineStrokePx = wordOutlineStrokePx,
                    shadowDxPx = wordShadowDxPx,
                    leftPad = leftPad,
                    width = glyphWidth + leftPad + rightPad,
                    height = wordFontSize,
                    color = pw.wordColor,
                    inactiveColor = pw.inactiveWordColor,
                    highlightColor = pw.highlightWordColor,
                    hasActiveBox = pw.hasActiveBox,
                    hasUnderline = pw.hasUnderline,
                    tiltDeg = if (resolvedBgMode == BackgroundMode.PER_WORD_BOX) {
                        if (pw.localIndex % 2 == 0) template.tiltDeg else -template.tiltDeg
                    } else {
                        template.tiltDeg
                    },
                    timelineState = pw.wordState
                )
            }
        }

        fun partitionBalancedLines(words: List<RenderWord>): Pair<List<List<RenderWord>>, Boolean> {
            if (words.size == 1) {
                val (_, _, w1) = computeLineMetrics(words, wordSpacingEm, template, resolvedActiveWordMode)
                return listOf(words) to (w1 <= maxLineWidth)
            }

            // Stacked Key Word splits small connecting words on one line and the ONE giant key word on its own line
            if (isStackedKeyWord && words.size >= 2) {
                val keyIdx = words.indexOfFirst { it.isKeyWord }
                if (keyIdx >= 0) {
                    val splitLines = when (keyIdx) {
                        0 -> listOf(listOf(words[0]), words.subList(1, words.size))
                        words.lastIndex -> listOf(words.subList(0, words.lastIndex), listOf(words.last()))
                        else -> listOf(words.subList(0, keyIdx), words.subList(keyIdx, words.size))
                    }
                    val allFit = splitLines.all { line ->
                        val (_, _, lw) = computeLineMetrics(line, wordSpacingEm, template, resolvedActiveWordMode)
                        lw <= maxLineWidth
                    }
                    return splitLines to allFit
                }
            }

            val (_, _, singleLineW) = computeLineMetrics(words, wordSpacingEm, template, resolvedActiveWordMode)
            if (singleLineW <= maxLineWidth || maxLines == 1) {
                return listOf(words) to (singleLineW <= maxLineWidth)
            }

            var bestFittingSplit: Pair<List<List<RenderWord>>, Float>? = null
            var bestFallbackSplit: Pair<List<List<RenderWord>>, Float>? = null

            for (passAllowOrphan in listOf(false, true)) {
                if (passAllowOrphan && bestFittingSplit != null) break
                for (splitIdx in 1 until words.size) {
                    val l1 = words.subList(0, splitIdx)
                    val l2 = words.subList(splitIdx, words.size)
                    if (!allowSingleWordLine && !passAllowOrphan && words.size >= 3 && (l1.size == 1 || l2.size == 1)) {
                        continue
                    }
                    val (_, _, w1) = computeLineMetrics(l1, wordSpacingEm, template, resolvedActiveWordMode)
                    val (_, _, w2) = computeLineMetrics(l2, wordSpacingEm, template, resolvedActiveWordMode)
                    val maxW = maxOf(w1, w2)
                    val diff = abs(w1 - w2)

                    if (maxW <= maxLineWidth) {
                        if (bestFittingSplit == null || diff < bestFittingSplit.second) {
                            bestFittingSplit = listOf(l1, l2) to diff
                        }
                    } else {
                        val penalty = maxW
                        if (bestFallbackSplit == null || penalty < bestFallbackSplit.second) {
                            bestFallbackSplit = listOf(l1, l2) to penalty
                        }
                    }
                }
            }

            return when {
                bestFittingSplit != null -> bestFittingSplit.first to true
                bestFallbackSplit != null -> bestFallbackSplit.first to false
                else -> listOf(words) to false
            }
        }

        var chosenShrink = 1.0f
        var chosenLines: List<List<RenderWord>>? = null
        var step = 0
        while (true) {
            val candidateShrink = (1.0f - step * 0.05f).coerceAtLeast(MIN_AUTO_SHRINK_FACTOR)
            val candidateWords = buildRenderWords(candidateShrink, clampExtremeSingleTokenWidth = false)
            val (candidateLines, allFit) = partitionBalancedLines(candidateWords)
            chosenShrink = candidateShrink
            chosenLines = candidateLines
            if (allFit || candidateShrink <= MIN_AUTO_SHRINK_FACTOR + 0.001f) {
                if (!allFit) {
                    val clampedWords = buildRenderWords(MIN_AUTO_SHRINK_FACTOR, clampExtremeSingleTokenWidth = true)
                    chosenLines = partitionBalancedLines(clampedWords).first
                }
                break
            }
            step++
        }

        val finalShrink = chosenShrink
        val baseFontSizePx = unshrunkBaseFontSizePx * finalShrink
        val outlineStrokePx = if (overrides?.outlineWidth == null && template.outlineRatioOfFontSize != null) {
            baseFontSizePx * template.outlineRatioOfFontSize * 2f
        } else {
            refH * outlineW * resolvedSizeScale * finalShrink
        }
        val hasOutline = outlineStrokePx > 0f && (outlineCol ushr 24) > 0 && outlineOp > 0f
        val shadowBlurPx = refH * shadowBlurRatio * finalShrink
        val shadowDxPx = frameW * shadowDxRatio * finalShrink
        val shadowDyPx = refH * shadowDyRatio * finalShrink
        val hasShadow = shadowOpacity > 0f

        fun finalizeLine(wordsInLine: List<RenderWord>): RenderLine {
            val (gap, minGap, totalWidth) = computeLineMetrics(wordsInLine, wordSpacingEm, template, resolvedActiveWordMode)
            val maxH = wordsInLine.maxOf { it.height }
            val lineIsRtl = isRtl || wordsInLine.any { TranscriptionLanguages.containsRtlText(it.displayText) }
            val placedWords = if (lineIsRtl) {
                var curRightX = totalWidth / 2f
                wordsInLine.map { rw ->
                    val wordLeftX = curRightX - rw.width
                    curRightX -= (rw.width + gap)
                    rw.copy(x = wordLeftX)
                }
            } else {
                var curX = -totalWidth / 2f
                wordsInLine.map { rw ->
                    val placed = rw.copy(x = curX)
                    curX += rw.width + gap
                    placed
                }
            }
            return RenderLine(
                words = placedWords,
                gap = gap,
                minGap = minGap,
                totalWidth = totalWidth,
                maxHeight = maxH,
                isRtl = lineIsRtl
            )
        }

        val lines = (chosenLines ?: emptyList()).map { finalizeLine(it) }

        val lineSpacingMult = overrides?.lineSpacing ?: (if (isStackedKeyWord) 1.14f else 1.18f)
        val totalBlockHeight = lines.sumOf { line ->
            val hasKey = line.words.any { it.isKeyWord }
            val mult = if (isStackedKeyWord && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
            (line.maxHeight * mult).toDouble()
        }.toFloat()

        return ComputedCaptionLayout(
            lines = lines,
            totalBlockHeight = totalBlockHeight,
            lineSpacingMult = lineSpacingMult,
            baseFontSizePx = baseFontSizePx,
            shrinkFactor = finalShrink,
            outlineCol = outlineCol,
            outlineStrokePx = outlineStrokePx,
            outlineOp = outlineOp,
            hasOutline = hasOutline,
            shadowColorLong = shadowColorLong,
            shadowOpacity = shadowOpacity,
            shadowBlurPx = shadowBlurPx,
            shadowDxPx = shadowDxPx,
            shadowDyPx = shadowDyPx,
            hasShadow = hasShadow,
            bgMode = resolvedBgMode,
            bgColor = bgColor,
            bgOpacity = bgOpacity,
            bgCornerRadiusPx = refH * bgCornerRatio * resolvedSizeScale * finalShrink,
            bgPadHPx = frameW * bgPadRatio * resolvedSizeScale * finalShrink,
            bgPadVPx = refH * (template.box?.paddingVertical ?: (bgPadRatio * 0.42f)) * resolvedSizeScale * finalShrink,
            glowEnabled = resolvedGlowEnabled,
            glowColor = resolvedGlowColor,
            glowStrength = resolvedGlowStrength,
            autoContrastApplied = needsContrastBoost,
            isRtl = isRtl
        )
    }

    private fun drawTextCard(
        context: Context,
        canvas: Canvas,
        card: TextCard,
        template: CaptionTemplate,
        timeMs: Long,
        frameW: Int,
        frameH: Int
    ) {
        val elapsed = (timeMs - card.startMs).coerceAtLeast(0L)
        val remaining = (card.startMs + card.durationMs - timeMs).coerceAtLeast(0L)

        val entryAlpha = if (elapsed < 100L) (elapsed.toFloat() / 100f).coerceIn(0f, 1f) else 1.0f
        val exitAlpha = if (remaining < 100L) (remaining.toFloat() / 100f).coerceIn(0f, 1f) else 1.0f
        val cardAlpha = minOf(entryAlpha, exitAlpha)

        // Key word pop: scale 85% to 100% over 140ms
        val keyWordPopScale = if (elapsed < 140L) 0.85f + 0.15f * (elapsed.toFloat() / 140f) else 1.0f

        when (card.style) {
            TextCardStyle.RED -> {
                cardBgPaint.color = 0xFFE21B1B.toInt()
                cardBgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), cardBgPaint)

                drawCardWords(
                    context = context,
                    canvas = canvas,
                    text = card.text,
                    baseTypeface = FontRepository.resolve(context, "playfair_display_bold_italic"),
                    baseColor = 0xFFFFFFFF.toInt(),
                    keyWordColor = 0xFFFFD400.toInt(),
                    keyWordTypeface = FontRepository.resolve(context, "playfair_display_bold_italic"),
                    cardAlpha = cardAlpha,
                    keyWordPopScale = keyWordPopScale,
                    frameW = frameW,
                    frameH = frameH
                )
            }
            TextCardStyle.BLACK -> {
                cardBgPaint.color = 0xFF000000.toInt()
                cardBgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), cardBgPaint)

                drawCardWords(
                    context = context,
                    canvas = canvas,
                    text = card.text,
                    baseTypeface = FontRepository.resolve(context, "montserrat_extrabold"),
                    baseColor = 0xFFFFFFFF.toInt(),
                    keyWordColor = 0xFFFFFFFF.toInt(),
                    keyWordTypeface = FontRepository.resolve(context, "playfair_display_bold_italic"),
                    cardAlpha = cardAlpha,
                    keyWordPopScale = keyWordPopScale,
                    frameW = frameW,
                    frameH = frameH
                )
            }
            TextCardStyle.BRAND -> {
                val brandColor = template.highlightColor.toInt()
                cardBgPaint.color = brandColor
                cardBgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), cardBgPaint)

                val textColor = if (ColorUtils.calculateLuminance(brandColor) > 0.45) 0xFF08130E.toInt() else 0xFFF2F3F5.toInt()
                val brandTypeface = FontRepository.resolve(context, BuiltInTemplates.resolveFontRef(context, template))

                drawCardWords(
                    context = context,
                    canvas = canvas,
                    text = card.text,
                    baseTypeface = brandTypeface,
                    baseColor = textColor,
                    keyWordColor = textColor,
                    keyWordTypeface = brandTypeface,
                    cardAlpha = cardAlpha,
                    keyWordPopScale = keyWordPopScale,
                    frameW = frameW,
                    frameH = frameH
                )
            }
        }
    }

    private fun drawCardWords(
        context: Context,
        canvas: Canvas,
        text: String,
        baseTypeface: Typeface,
        baseColor: Int,
        keyWordColor: Int,
        keyWordTypeface: Typeface,
        cardAlpha: Float,
        keyWordPopScale: Float,
        frameW: Int,
        frameH: Int
    ) {
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return

        val refH = frameW * REFERENCE_ASPECT_9_16
        val baseFontSize = minOf(refH * 0.052f, frameH * 0.095f)
        cardTextPaint.textSize = baseFontSize
        cardTextPaint.typeface = baseTypeface
        cardTextPaint.color = baseColor
        cardTextPaint.alpha = (cardAlpha * 255).toInt()

        val keyWordIdx = words.indexOfFirst {
            it.any { c -> c.isDigit() } || it.contains("%") || it.contains("$")
        }.let { idx ->
            if (idx >= 0) idx
            else words.indices.maxByOrNull { words[it].length } ?: 0
        }

        val maxLineWidth = frameW * 0.85f
        val lines = mutableListOf<MutableList<String>>()
        var curLine = mutableListOf<String>()
        var curWidth = 0f

        val spaceW = cardTextPaint.measureText(" ")

        for (w in words) {
            val wW = cardTextPaint.measureText(w)
            if (curLine.isNotEmpty() && curWidth + spaceW + wW > maxLineWidth) {
                lines.add(curLine)
                curLine = mutableListOf(w)
                curWidth = wW
            } else {
                curLine.add(w)
                curWidth += (if (curLine.size > 1) spaceW else 0f) + wW
            }
        }
        if (curLine.isNotEmpty()) lines.add(curLine)

        val lineHeight = baseFontSize * 1.35f
        val totalBlockHeight = lines.size * lineHeight
        var curY = (frameH - totalBlockHeight) / 2f + baseFontSize

        var globalWordIdx = 0
        for (line in lines) {
            val lineTotalW = line.sumOf { cardTextPaint.measureText(it).toDouble() }.toFloat() + (line.size - 1) * spaceW
            var curX = (frameW - lineTotalW) / 2f

            for (w in line) {
                val isKey = globalWordIdx == keyWordIdx
                cardTextPaint.typeface = if (isKey) keyWordTypeface else baseTypeface
                cardTextPaint.color = if (isKey) keyWordColor else baseColor
                cardTextPaint.alpha = (cardAlpha * 255).toInt()

                canvas.save()
                canvas.translate(curX, curY)
                if (isKey) {
                    canvas.scale(keyWordPopScale, keyWordPopScale)
                }
                canvas.drawText(w, 0f, 0f, cardTextPaint)
                canvas.restore()

                curX += cardTextPaint.measureText(w) + spaceW
                globalWordIdx++
            }
            curY += lineHeight
        }
    }
}
