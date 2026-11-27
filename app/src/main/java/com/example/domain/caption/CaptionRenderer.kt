package com.example.domain.caption

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.LruCache
import androidx.core.graphics.ColorUtils
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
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

object CaptionRenderer {

    private const val REFERENCE_ASPECT_9_16 = 16f / 9f
    private const val MAX_FRAME_WIDTH_FRACTION = 0.90f
    private const val MIN_AUTO_SHRINK_FACTOR = 0.60f
    private const val CONTRAST_THRESHOLD_WCAG = 4.5

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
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
    private val measurePaintLocal = ThreadLocal.withInitial {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            textAlign = Paint.Align.LEFT
        }
    }
    private val boxRect = RectF()
    private val selectionRect = RectF()

    private var lastWordsHash: Int = 0
    private var lastTemplateId: String? = null
    private var lastManualBreaksHash: Int = 0
    private var lastSyncMs: Long = 0L
    private var lastMaxWords: Int = 0
    private var lastIs916: Boolean = false
    private var cachedGroups: List<CaptionGroup> = emptyList()

    private val layoutCache = LruCache<Int, ComputedCaptionLayout>(24)
    private val emojiRunsCache = LruCache<String, List<TextRun>>(256)

    data class TextRun(
        val text: String,
        val isEmoji: Boolean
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
        val hasActiveBox: Boolean,
        val hasUnderline: Boolean,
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
     * Strips trailing commas and periods when [showPunctuation] is false while keeping
     * exclamation/question marks, decimals (e.g. "3.5"), quotes, and trailing emojis intact.
     */
    fun formatPunctuation(wordText: String, showPunctuation: Boolean): String {
        if (showPunctuation || wordText.isEmpty()) return wordText
        var endIdx = wordText.length
        while (endIdx > 0) {
            val ch = wordText[endIdx - 1]
            if (ch == '.' || ch == ',' || ch == '،' || ch == '。') {
                endIdx--
            } else {
                break
            }
        }
        if (endIdx == wordText.length || endIdx == 0) return wordText
        val trimmed = wordText.substring(0, endIdx)
        return trimmed.ifBlank { wordText }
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
        wordSpacingEm: Float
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
        val minGap = maxOf(measuredSpace, 0.24f * maxLineFontSize) + maxLineOutlineStroke
        val clampedWordSpacing = wordSpacingEm.coerceIn(-0.10f, 0.60f)
        val gap = if (clampedWordSpacing >= 0f) {
            minGap + clampedWordSpacing * maxLineFontSize
        } else {
            maxOf(
                measuredSpace * 0.5f + maxLineOutlineStroke,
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
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption).coerceIn(1, 6)
        }
        val effTemplate = if (effectiveMaxWords != template.maxWords) {
            template.copy(maxWords = effectiveMaxWords)
        } else template
        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = effTemplate,
            manualBreaks = manualBreaks,
            syncMs = effectiveSyncMs,
            is916 = is916,
            wordsPerCaption = effectiveMaxWords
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
        val halfH = (layout.totalBlockHeight * 0.5f / frameH.toFloat()).coerceIn(0.025f, 0.25f)
        return RectF(
            (posX - halfW).coerceIn(0f, 1f),
            (posY - halfH).coerceIn(0f, 1f),
            (posX + halfW).coerceIn(0f, 1f),
            (posY + halfH).coerceIn(0f, 1f)
        )
    }

    /**
     * Pure shared function that renders captions with grouped layout, group entry animation,
     * template styling, active word highlighting, safe placement, color emojis, auto contrast,
     * and selection indicators. Shared across preview, Studio, template cards, and video export.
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
        backgroundLuminance: Float? = null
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

        // 1b. Hook Title in top safe zone (10%..25%), rendered even if captions are off or empty
        if (hookTitle != null && hookTitle.enabled) {
            HookTitleRenderer.drawHookTitle(
                context = context,
                canvas = canvas,
                hookTitle = hookTitle,
                timeMs = timeMs,
                frameW = frameW,
                frameH = frameH,
                captionPosY = resolvedCaptionPosY,
                captionsEnabled = settings.enabled && visibleWords.isNotEmpty()
            )
        }

        if (!settings.enabled || visibleWords.isEmpty()) return

        val is916 = frameH > frameW
        val effectiveSyncMs = overrides?.syncMs ?: settings.syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides?.maxWordsPerGroup ?: settings.wordsPerCaption).coerceIn(1, 6)
        }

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
            is916 == lastIs916
        ) {
            cachedGroups
        } else {
            val computed = CaptionGrouper.group(
                words = visibleWords,
                template = effTemplate,
                manualBreaks = manualBreaks,
                syncMs = effectiveSyncMs,
                is916 = is916,
                wordsPerCaption = effectiveMaxWords
            )
            lastWordsHash = wordsHash
            lastTemplateId = cacheTemplateKey
            lastManualBreaksHash = breaksHash
            lastSyncMs = effectiveSyncMs
            lastMaxWords = effectiveMaxWords
            lastIs916 = is916
            cachedGroups = computed
            computed
        }

        val activeGroup = CaptionGrouper.findActiveGroup(groups, timeMs) ?: return

        // Typographic template setup
        val isTypographic = template.id == "typographic"
        val typographicKeywords = if (isTypographic) {
            RuleBasedKeywordPicker.pick(groups, visibleWords)
        } else emptySet()
        val groupIndex = groups.indexOf(activeGroup).coerceAtLeast(0)
        val keyWordColorForGroup = if (groupIndex % 2 == 0) 0xFFE21B1B else 0xFFFFD400

        val keyWordLocalIndices: Set<Int>? = if (isTypographic) {
            activeGroup.words.mapIndexedNotNull { i, w ->
                val visibleIdx = visibleWords.indexOf(w)
                val isKey = w.style?.isKey == true || (w.style?.isKey != false && visibleIdx in typographicKeywords)
                if (isKey) i else null
            }.toSet()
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
        if (!timeline.isGroupVisible) return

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
            typographicKeywords = typographicKeywords,
            keyWordColorForGroup = keyWordColorForGroup,
            reportMissingFonts = true,
            backgroundLuminance = backgroundLuminance
        ) ?: return

        val refH = frameW * REFERENCE_ASPECT_9_16
        val lines = layout.lines
        val totalBlockHeight = layout.totalBlockHeight
        val lineSpacingMult = layout.lineSpacingMult
        val resolvedSizeScale = overrides?.sizeScale ?: settings.sizeScale
        val resolvedHighlightColor = overrides?.highlightColor ?: template.highlightColor
        val textAlphaMultiplier = (overrides?.textOpacity ?: 1.0f).coerceIn(0f, 1f)

        // Position: overrides -> template default -> settings (push down slightly if Hook Title is also at the top)
        val posX = overrides?.positionX ?: settings.positionX
        var posY = resolvedCaptionPosY
        if (hookTitle != null && hookTitle.enabled && posY < 0.30f) {
            posY = (HookTitleRenderer.resolveSafePositionY(hookTitle, posY, true) + 0.11f).coerceIn(0.28f, 0.90f)
        }
        val centerX = frameW * posX
        val centerY = frameH * posY

        canvas.save()
        canvas.translate(centerX, centerY + timeline.groupTranslateY * refH)
        canvas.scale(timeline.groupScale, timeline.groupScale)

        // Group-level WIPE clip: LTR reveals left-to-right; RTL reveals right-to-left
        if (timeline.groupWipeFraction < 0.999f) {
            val maxLineW = lines.maxOfOrNull { it.totalWidth } ?: frameW.toFloat()
            val minX = -maxLineW / 2f - 40f
            val maxX = maxLineW / 2f + 40f
            val frac = timeline.groupWipeFraction.coerceIn(0f, 1f)
            if (layout.isRtl) {
                val clipLeft = maxX - (maxX - minX) * frac
                canvas.clipRect(clipLeft, -totalBlockHeight, maxX, totalBlockHeight)
            } else {
                val clipRight = minX + (maxX - minX) * frac
                canvas.clipRect(minX, -totalBlockHeight, clipRight, totalBlockHeight)
            }
        }

        // Box background for the group if enabled
        val boxConfig = overrides?.box
        val isBoxEnabled = boxConfig?.enabled ?: (template.id == "headline_pro" && template.box != null)
        if (isBoxEnabled) {
            val boxCol = boxConfig?.color ?: (template.box?.color ?: 0xFF16181D)
            val boxOp = (boxConfig?.opacity ?: 0.85f).coerceIn(0f, 1f)
            val cornerR = refH * (boxConfig?.cornerRadius ?: (template.box?.cornerRadius ?: 0.012f)) * resolvedSizeScale * layout.shrinkFactor
            val pad = frameW * (boxConfig?.padding ?: (template.box?.paddingHorizontal ?: 0.02f)) * resolvedSizeScale * layout.shrinkFactor

            val maxLineW = lines.maxOfOrNull { it.totalWidth } ?: 0f
            boxPaint.color = boxCol.toInt()
            boxPaint.alpha = (timeline.groupAlpha * boxOp * 255).toInt().coerceIn(0, 255)
            boxRect.set(
                -maxLineW / 2f - pad,
                -totalBlockHeight / 2f - pad * 0.6f,
                maxLineW / 2f + pad,
                totalBlockHeight / 2f + pad * 0.6f
            )
            canvas.drawRoundRect(boxRect, cornerR, cornerR, boxPaint)
        }

        // Render lines
        var lineY = -totalBlockHeight / 2f

        for (line in lines) {
            val hasKey = line.words.any { it.isKeyWord }
            val lineMult = if (isTypographic && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
            val baselineY = lineY + line.maxHeight * 0.82f

            for (rw in line.words) {
                val ws = rw.timelineState

                // Unspoken / invisible words already reserved their exact slot (rw.x + rw.width + line.gap)
                if (!ws.visible || ws.alpha <= 0.001f) {
                    continue
                }

                val effectiveAlpha = (ws.alpha * textAlphaMultiplier * 255).toInt().coerceIn(0, 255)
                val glyphDrawX = rw.leftPad

                canvas.save()
                canvas.translate(rw.x + ws.translateX * frameW, baselineY + ws.translateY * refH)

                if (ws.scale != 1.0f) {
                    canvas.scale(ws.scale, ws.scale, rw.width / 2f, -rw.height * 0.35f)
                }

                // Per-word WIPE clip (LTR or RTL over word entry duration)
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

                // Word box background for Highlight Box / BOX active word mode
                if (rw.hasActiveBox) {
                    val boxCol = overrides?.highlightColor ?: template.box?.color ?: 0xFFB6F26B
                    boxPaint.color = boxCol.toInt()
                    boxPaint.alpha = (ws.alpha * 255).toInt().coerceIn(0, 255)
                    val boxPadH = frameW * 0.015f * resolvedSizeScale * layout.shrinkFactor
                    val boxPadV = refH * 0.006f * resolvedSizeScale * layout.shrinkFactor
                    val cornerR = refH * 0.008f * resolvedSizeScale * layout.shrinkFactor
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
                    // Draw each run: regular text runs get outline + shadow + fill;
                    // emoji runs use bundled color emoji typeface without solid outline masking them.
                    if (!rw.hasEmoji && drawnRuns.size == 1 && !drawnRuns[0].isEmoji) {
                        val plain = drawnRuns[0].text
                        if (layout.hasOutline && rw.outlineStrokePx > 0f && plain.isNotEmpty()) {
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
                            canvas.drawText(plain, glyphDrawX, 0f, outlinePaint)
                        }
                        if (plain.isNotEmpty()) {
                            configureTextPaint(
                                rw = rw,
                                layout = layout,
                                refH = refH,
                                isTypographic = isTypographic,
                                effectiveAlpha = effectiveAlpha,
                                wsAlpha = ws.alpha
                            )
                            canvas.drawText(plain, glyphDrawX, 0f, textPaint)
                        }
                    } else {
                        var runX = glyphDrawX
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
                                    canvas.drawText(run.text, runX, 0f, outlinePaint)
                                }
                                configureTextPaint(
                                    rw = rw,
                                    layout = layout,
                                    refH = refH,
                                    isTypographic = isTypographic,
                                    effectiveAlpha = effectiveAlpha,
                                    wsAlpha = ws.alpha
                                )
                                canvas.drawText(run.text, runX, 0f, textPaint)
                                runX += textPaint.measureText(run.text)
                            }
                        }
                    }
                }

                // Blinking cursor for Typewriter template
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

                // Active Word Underline
                if (rw.hasUnderline) {
                    underlinePaint.apply {
                        color = resolvedHighlightColor.toInt()
                        strokeWidth = refH * 0.004f * resolvedSizeScale * layout.shrinkFactor
                        alpha = effectiveAlpha
                    }
                    val underY = rw.height * 0.12f
                    canvas.drawLine(glyphDrawX, underY, glyphDrawX + drawnGlyphWidth, underY, underlinePaint)
                }

                // Selection Box for editor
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
    }

    private fun configureTextPaint(
        rw: RenderWord,
        layout: ComputedCaptionLayout,
        refH: Float,
        isTypographic: Boolean,
        effectiveAlpha: Int,
        wsAlpha: Float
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
            color = rw.color
            alpha = effectiveAlpha
            if (isTypographic) {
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
        h = 31 * h + (settings.fontIdOverride?.hashCode() ?: 0)
        h = 31 * h + settings.sizeScale.hashCode()
        h = 31 * h + settings.censorProfanity.hashCode()
        h = 31 * h + settings.wordsPerCaption
        h = 31 * h + settings.languageCode.hashCode()
        h = 31 * h + (settings.showPunctuation?.hashCode() ?: 0)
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
                rw.copy(timelineState = freshState)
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
        keyWordColorForGroup: Long = 0xFFE21B1B,
        reportMissingFonts: Boolean = true,
        backgroundLuminance: Float? = null
    ): ComputedCaptionLayout? {
        if (frameW <= 0 || frameH <= 0 || activeGroup.words.isEmpty()) return null

        val refH = frameW * REFERENCE_ASPECT_9_16
        val isTypographic = template.id == "typographic"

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
        val showPunctuation = overrides?.showPunctuation ?: settings.showPunctuation ?: template.defaultShowPunctuation
        val autoContrast = overrides?.autoContrast ?: settings.autoContrast

        val needsContrastBoost = autoContrast && backgroundLuminance != null &&
            shouldBoostAutoContrast(resolvedTextColor.toInt(), backgroundLuminance)

        // Outline & Shadow setup (strengthened automatically when Auto Contrast detects < 4.5 WCAG contrast)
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
        val baseShadowOpacity = (shadowConfig?.opacity ?: (if (template.shadow) 0.8f else 0.0f)).coerceIn(0f, 1f)
        val shadowOpacity = if (needsContrastBoost) maxOf(baseShadowOpacity, 0.92f) else baseShadowOpacity
        val shadowBlurRatio = if (needsContrastBoost) maxOf(shadowConfig?.blur ?: 0.005f, 0.007f) else (shadowConfig?.blur ?: 0.005f)
        val shadowDxRatio = shadowConfig?.dx ?: 0f
        val shadowDyRatio = if (needsContrastBoost) maxOf(shadowConfig?.dy ?: 0.003f, 0.004f) else (shadowConfig?.dy ?: 0.003f)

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

        // Pre-resolve word text, typeface, color, style once before trying progressive shrink steps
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
            val hasActiveBox: Boolean,
            val hasUnderline: Boolean,
            val wordState: WordTimelineState
        )

        val preparedWords = mutableListOf<PreparedWord>()
        for (i in activeGroup.words.indices) {
            val word = activeGroup.words[i]
            val globalIdx = allWords.indexOf(word)
            val visibleIdx = visibleWords.indexOf(word)
            val wordState = timeline.wordStates.getOrNull(i) ?: continue
            val isWordActive = wordState.isActive
            val isWordSelected = selectedWordIndices.contains(globalIdx)

            val isKeyWord = if (isTypographic) {
                word.style?.isKey == true || (word.style?.isKey != false && visibleIdx in typographicKeywords)
            } else {
                word.style?.isKey == true
            }

            val censored = ProfanityFilter.resolveDisplayText(word, settings.censorProfanity)
            val punctFormatted = formatPunctuation(censored, showPunctuation)
            val text = if (isTypographic && !isKeyWord) {
                punctFormatted.lowercase(textLocale)
            } else {
                formatTextCase(
                    rawText = punctFormatted,
                    textCase = overrides?.textCase,
                    wordAllCaps = word.style?.allCaps,
                    templateAllCaps = template.allCaps,
                    locale = textLocale
                )
            }
            val runs = segmentTextRuns(text)
            val hasEmoji = runs.any { it.isEmoji }

            val restWordScale = if (isTypographic) {
                if (isKeyWord) 2.2f else 0.60f
            } else {
                (word.style?.scale ?: 1.0f).coerceIn(0.6f, 2.5f)
            }

            val targetBaseTypeface = if (word.style?.fontId != null) {
                FontRepository.resolve(context, word.style.fontId)
            } else {
                baseTypeface
            }
            val requestedWeight = overrides?.fontWeight
            val isBold = word.style?.bold ?: ((requestedWeight ?: 0) >= 700)
            val isItalic = word.style?.italic ?: false
            val styleFlag = when {
                isBold && isItalic -> Typeface.BOLD_ITALIC
                isBold -> Typeface.BOLD
                isItalic -> Typeface.ITALIC
                else -> Typeface.NORMAL
            }
            val wordTypeface = if (isTypographic) {
                if (isKeyWord) {
                    FontRepository.resolve(context, "playfair_display_bold_italic")
                } else {
                    FontRepository.resolve(context, "inter_medium")
                }
            } else if (styleFlag != Typeface.NORMAL) {
                Typeface.create(targetBaseTypeface, styleFlag)
            } else {
                targetBaseTypeface
            }
            val wordFakeBold = isBold && !wordTypeface.isBold

            val wordColor = if (word.style?.textColor != null) {
                word.style.textColor.toInt()
            } else if (isTypographic) {
                val isDigit = word.text.any { it.isDigit() } || word.text.contains("%") || word.text.contains("$")
                if (isKeyWord) {
                    if (isDigit) 0xFFFFD400.toInt() else keyWordColorForGroup.toInt()
                } else {
                    0xFFFFFFFF.toInt()
                }
            } else if (template.id == "mystery_reveal" && CaptionGrouper.isEmphasisWord(word.text)) {
                resolvedEmphasisColor.toInt()
            } else if (isWordActive) {
                when (resolvedActiveWordMode) {
                    ActiveWordMode.COLOR, ActiveWordMode.BOX, ActiveWordMode.UNDERLINE, ActiveWordMode.SCALE -> resolvedHighlightColor.toInt()
                    ActiveWordMode.NONE -> resolvedTextColor.toInt()
                }
            } else {
                resolvedTextColor.toInt()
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
                    wordColor = wordColor,
                    hasActiveBox = isWordActive && resolvedActiveWordMode == ActiveWordMode.BOX,
                    hasUnderline = isWordActive && resolvedActiveWordMode == ActiveWordMode.UNDERLINE,
                    wordState = wordState
                )
            )
        }

        if (preparedWords.isEmpty()) return null

        fun buildRenderWords(shrinkFactor: Float, clampExtremeSingleTokenWidth: Boolean): List<RenderWord> {
            val basePx = unshrunkBaseFontSizePx * shrinkFactor
            val outlinePx = refH * outlineW * resolvedSizeScale * shrinkFactor
            val hasOutlineNow = outlinePx > 0f && (outlineCol ushr 24) > 0 && outlineOp > 0f
            val hasShadowNow = shadowOpacity > 0f
            val shadowDxPx = frameW * shadowDxRatio * shrinkFactor

            return preparedWords.map { pw ->
                val wordFontSize = basePx * pw.restWordScale
                val wordOutlineStrokePx = if (hasOutlineNow && basePx > 0f) {
                    outlinePx * (wordFontSize / basePx)
                } else {
                    0f
                }
                val wordShadowDxPx = if (!isTypographic && hasShadowNow) shadowDxPx else 0f
                val leftPad = wordOutlineStrokePx + if (wordShadowDxPx < 0f) -wordShadowDxPx else 0f
                val rightPad = wordOutlineStrokePx + if (wordShadowDxPx > 0f) wordShadowDxPx else 0f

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
                    val availableForGlyph = (maxLineWidth - leftPad - rightPad).coerceAtLeast(maxLineWidth * 0.5f)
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
                    hasActiveBox = pw.hasActiveBox,
                    hasUnderline = pw.hasUnderline,
                    timelineState = pw.wordState
                )
            }
        }

        /**
         * Finds a balanced partitioning of [words] into at most [maxLines] lines where every line
         * is <= [maxLineWidth] if possible. Returns Pair(lines, allFitWithin90Pct).
         */
        fun partitionBalancedLines(words: List<RenderWord>): Pair<List<List<RenderWord>>, Boolean> {
            if (words.size == 1) {
                val (_, _, w1) = computeLineMetrics(words, wordSpacingEm)
                return listOf(words) to (w1 <= maxLineWidth)
            }

            val (_, _, singleLineW) = computeLineMetrics(words, wordSpacingEm)
            if (singleLineW <= maxLineWidth || maxLines == 1) {
                return listOf(words) to (singleLineW <= maxLineWidth)
            }

            // Try balanced 2-line splits first avoiding single-word orphans when size >= 3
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
                    val (_, _, w1) = computeLineMetrics(l1, wordSpacingEm)
                    val (_, _, w2) = computeLineMetrics(l2, wordSpacingEm)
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

        // Progressive shrink loop from 1.0f down to MIN_AUTO_SHRINK_FACTOR (0.60f)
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
                    // Last-resort horizontal safety fit so ultra-giant tokens still never overflow 90%
                    val clampedWords = buildRenderWords(MIN_AUTO_SHRINK_FACTOR, clampExtremeSingleTokenWidth = true)
                    chosenLines = partitionBalancedLines(clampedWords).first
                }
                break
            }
            step++
        }

        val finalShrink = chosenShrink
        val baseFontSizePx = unshrunkBaseFontSizePx * finalShrink
        val outlineStrokePx = refH * outlineW * resolvedSizeScale * finalShrink
        val hasOutline = outlineStrokePx > 0f && (outlineCol ushr 24) > 0 && outlineOp > 0f
        val shadowBlurPx = refH * shadowBlurRatio * finalShrink
        val shadowDxPx = frameW * shadowDxRatio * finalShrink
        val shadowDyPx = refH * shadowDyRatio * finalShrink
        val hasShadow = shadowOpacity > 0f

        fun finalizeLine(wordsInLine: List<RenderWord>): RenderLine {
            val (gap, minGap, totalWidth) = computeLineMetrics(wordsInLine, wordSpacingEm)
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

        val lineSpacingMult = overrides?.lineSpacing ?: (if (isTypographic) 1.10f else 1.18f)
        val totalBlockHeight = lines.sumOf { line ->
            val hasKey = line.words.any { it.isKeyWord }
            val mult = if (isTypographic && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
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
