package com.example.domain.caption

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.HookTitle
import com.example.domain.model.ManualBreaks
import com.example.domain.model.TextCard
import com.example.domain.model.TextCardStyle
import com.example.domain.model.Word
import com.example.util.FontRepository
import kotlin.math.PI
import kotlin.math.sin

object CaptionRenderer {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val underlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = 0xFF5BE49B.toInt()
        pathEffect = DashPathEffect(floatArrayOf(10f, 6f), 0f)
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

    fun clearCache() {
        cachedGroups = emptyList()
        lastWordsHash = 0
        lastTemplateId = null
    }

    /**
     * Pure shared function that renders captions with grouped layout, group entry animation,
     * template styling, active word highlighting, safe placement, and selection indicators.
     * Shared across live preview, Studio, template cards, fix editor, and video export overlay.
     * Resolves style as: per-word override -> style overrides -> template.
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
        hookTitle: HookTitle? = null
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
        val effectiveMaxWords = overrides?.maxWordsPerGroup ?: template.maxWords

        val wordsHash = visibleWords.hashCode()
        val breaksHash = manualBreaks.hashCode()

        val groups = if (wordsHash == lastWordsHash &&
            template.id == lastTemplateId &&
            breaksHash == lastManualBreaksHash &&
            effectiveSyncMs == lastSyncMs &&
            effectiveMaxWords == lastMaxWords &&
            is916 == lastIs916
        ) {
            cachedGroups
        } else {
            val effTemplate = if (effectiveMaxWords != template.maxWords) {
                template.copy(maxWords = effectiveMaxWords)
            } else {
                template
            }
            val computed = CaptionGrouper.group(
                words = visibleWords,
                template = effTemplate,
                manualBreaks = manualBreaks,
                syncMs = effectiveSyncMs,
                is916 = is916
            )
            lastWordsHash = wordsHash
            lastTemplateId = template.id
            lastManualBreaksHash = breaksHash
            lastSyncMs = effectiveSyncMs
            lastMaxWords = effectiveMaxWords
            lastIs916 = is916
            cachedGroups = computed
            computed
        }

        val activeGroup = CaptionGrouper.findActiveGroup(groups, timeMs) ?: return

        // Resolved Animations
        val entryAnim = overrides?.entryAnimation ?: template.groupEntry
        val speedMultiplier = overrides?.animationSpeed?.multiplier ?: 1.0f
        val animDurationMs = (template.entryMs * speedMultiplier).toLong().coerceAtLeast(1L)

        val elapsedGroupMs = (timeMs - activeGroup.startMs).coerceAtLeast(0L)
        val animFraction = (elapsedGroupMs.toFloat() / animDurationMs.toFloat()).coerceIn(0f, 1f)

        var groupScale = 1.0f
        var groupTranslateY = 0.0f
        var groupAlpha = 1.0f

        when (entryAnim) {
            GroupEntryAnimation.FADE -> {
                groupAlpha = animFraction
            }
            GroupEntryAnimation.SOFT_POP -> {
                val eased = 1f - (1f - animFraction) * (1f - animFraction)
                groupScale = 0.90f + 0.10f * eased
                groupAlpha = animFraction
            }
            GroupEntryAnimation.SLIDE_UP -> {
                groupTranslateY = (1f - animFraction) * (frameH * 0.024f)
                groupAlpha = animFraction
            }
            GroupEntryAnimation.BOUNCE -> {
                groupTranslateY = -sin(animFraction * PI.toFloat()) * (frameH * 0.016f)
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.WIPE -> {
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.NONE -> {}
        }

        // Exit animation
        val exitAnim = overrides?.exitAnimation ?: template.exitAnimation
        val exitDurationMs = (template.exitMs * speedMultiplier).toLong()
        if (exitDurationMs > 0L && exitAnim == com.example.domain.model.ExitAnimation.FADE) {
            val remainingMs = activeGroup.endMs - timeMs
            if (remainingMs in 0..exitDurationMs) {
                groupAlpha *= (remainingMs.toFloat() / exitDurationMs.toFloat()).coerceIn(0f, 1f)
            }
        }

        // Active word determination inside active group
        val activeWordIndex = activeGroup.words.indexOfFirst { timeMs in it.startMs..it.endMs }.let { idx ->
            if (idx >= 0) idx
            else if (timeMs < (activeGroup.words.firstOrNull()?.startMs ?: 0L)) 0
            else activeGroup.words.lastIndex.coerceAtLeast(0)
        }

        // Base font & size setup (Resolved: override -> template)
        val resolvedSizeScale = overrides?.sizeScale ?: settings.sizeScale
        val baseFontSizePx = frameH * template.fontSize * resolvedSizeScale
        val baseFontId = overrides?.fontId ?: settings.fontIdOverride ?: template.fontRef
        val baseTypeface = FontRepository.resolve(context, baseFontId)

        val resolvedActiveWordMode = overrides?.activeWordStyle ?: template.activeWord
        val resolvedHighlightColor = overrides?.highlightColor ?: template.highlightColor
        val resolvedEmphasisColor = overrides?.emphasisColor ?: resolvedHighlightColor
        val resolvedTextColor = overrides?.textColor ?: template.textColor
        val textAlphaMultiplier = (overrides?.textOpacity ?: 1.0f).coerceIn(0f, 1f)

        // Typographic template setup
        val isTypographic = template.id == "typographic"
        val typographicKeywords = if (isTypographic) {
            RuleBasedKeywordPicker.pick(groups, visibleWords)
        } else emptySet()
        val groupIndex = groups.indexOf(activeGroup).coerceAtLeast(0)
        val keyWordColorForGroup = if (groupIndex % 2 == 0) 0xFFE21B1B else 0xFFFFD400

        data class RenderWord(
            val globalIndex: Int,
            val rawWord: Word,
            val displayText: String,
            val isActive: Boolean,
            val isSelected: Boolean,
            val isKeyWord: Boolean,
            val fontSizePx: Float,
            val typeface: Typeface,
            val width: Float,
            val height: Float,
            val color: Int,
            val hasActiveBox: Boolean,
            val hasUnderline: Boolean,
            val wordScale: Float
        )

        val renderWords = mutableListOf<RenderWord>()

        for (i in activeGroup.words.indices) {
            val word = activeGroup.words[i]
            val globalIdx = words.indexOf(word)
            val visibleIdx = visibleWords.indexOf(word)
            val isWordActive = i == activeWordIndex
            val isWordSelected = selectedWordIndices.contains(globalIdx)

            val isKeyWord = if (isTypographic) {
                word.style?.isKey == true || (word.style?.isKey != false && visibleIdx in typographicKeywords)
            } else {
                word.style?.isKey == true
            }

            // Case resolution: word style -> overrides -> template
            val textCase = overrides?.textCase
            val isAllCaps = when (textCase) {
                "UPPER" -> true
                "LOWER" -> false
                "ORIGINAL" -> false
                else -> word.style?.allCaps ?: template.allCaps
            }
            val text = when {
                isTypographic && !isKeyWord -> word.text.lowercase()
                isAllCaps -> word.text.uppercase()
                textCase == "LOWER" -> word.text.lowercase()
                else -> word.text
            }

            var wordScale = (word.style?.scale ?: 1.0f).coerceIn(0.6f, 2.5f)
            if (isTypographic) {
                if (isKeyWord) {
                    val popElapsed = (timeMs - activeGroup.startMs).coerceAtLeast(0L)
                    val popScale = if (popElapsed in 0..140L) 0.85f + 0.15f * (popElapsed.toFloat() / 140f) else 1.0f
                    wordScale = 2.2f * popScale
                } else {
                    wordScale = 0.60f
                }
            } else if (isWordActive && resolvedActiveWordMode == ActiveWordMode.SCALE) {
                wordScale *= 1.15f
            }
            val wordFontSize = baseFontSizePx * wordScale

            val targetBaseTypeface = if (word.style?.fontId != null) {
                FontRepository.resolve(context, word.style.fontId)
            } else {
                baseTypeface
            }
            val isBold = word.style?.bold ?: false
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

            // Word coloring:
            // - Word override -> Typographic -> Active word mode -> Template color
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

            val hasActiveBox = isWordActive && resolvedActiveWordMode == ActiveWordMode.BOX
            val hasUnderline = isWordActive && resolvedActiveWordMode == ActiveWordMode.UNDERLINE

            textPaint.typeface = wordTypeface
            textPaint.textSize = wordFontSize
            overrides?.letterSpacing?.let { textPaint.letterSpacing = it } ?: run { textPaint.letterSpacing = 0f }
            val wordWidth = textPaint.measureText(text)
            val wordHeight = wordFontSize

            renderWords.add(
                RenderWord(
                    globalIndex = globalIdx,
                    rawWord = word,
                    displayText = text,
                    isActive = isWordActive,
                    isSelected = isWordSelected,
                    isKeyWord = isKeyWord,
                    fontSizePx = wordFontSize,
                    typeface = wordTypeface,
                    width = wordWidth,
                    height = wordHeight,
                    color = wordColor,
                    hasActiveBox = hasActiveBox,
                    hasUnderline = hasUnderline,
                    wordScale = wordScale
                )
            )
        }

        if (renderWords.isEmpty()) return

        textPaint.typeface = baseTypeface
        textPaint.textSize = baseFontSizePx
        overrides?.letterSpacing?.let { textPaint.letterSpacing = it } ?: run { textPaint.letterSpacing = 0f }
        val baseSpaceWidth = textPaint.measureText(" ")
        val maxLineWidth = frameW * (if (is916) 0.88f else 0.80f)

        data class RenderLine(
            val words: List<RenderWord>,
            val totalWidth: Float,
            val maxHeight: Float
        )

        val lines = mutableListOf<RenderLine>()
        var currentLineWords = mutableListOf<RenderWord>()
        var currentLineWidth = 0f
        var currentLineMaxH = 0f

        for (w in renderWords) {
            val space = if (currentLineWords.isNotEmpty()) baseSpaceWidth else 0f
            if (currentLineWords.isNotEmpty() && (currentLineWidth + space + w.width) > maxLineWidth) {
                lines.add(RenderLine(currentLineWords, currentLineWidth, currentLineMaxH))
                currentLineWords = mutableListOf(w)
                currentLineWidth = w.width
                currentLineMaxH = w.height
            } else {
                currentLineWords.add(w)
                currentLineWidth += space + w.width
                currentLineMaxH = maxOf(currentLineMaxH, w.height)
            }
        }
        if (currentLineWords.isNotEmpty()) {
            lines.add(RenderLine(currentLineWords, currentLineWidth, currentLineMaxH))
        }

        val lineSpacingMult = overrides?.lineSpacing ?: (if (isTypographic) 1.10f else 1.18f)
        val totalBlockHeight = lines.sumOf { line ->
            val hasKey = line.words.any { it.isKeyWord }
            val mult = if (isTypographic && hasKey) lineSpacingMult * 0.96f else lineSpacingMult
            (line.maxHeight * mult).toDouble()
        }.toFloat()

        // Position: overrides -> template default -> settings (push down slightly if Hook Title is also at the top)
        val posX = overrides?.positionX ?: settings.positionX
        var posY = resolvedCaptionPosY
        if (hookTitle != null && hookTitle.enabled && posY < 0.30f) {
            posY = (HookTitleRenderer.resolveSafePositionY(hookTitle, posY, true) + 0.11f).coerceIn(0.28f, 0.90f)
        }
        val centerX = frameW * posX
        val centerY = frameH * posY

        canvas.save()
        canvas.translate(centerX, centerY + groupTranslateY)
        canvas.scale(groupScale, groupScale)

        // WIPE animation clip: left-to-right reveal over animDurationMs (120ms)
        val isWipe = entryAnim == GroupEntryAnimation.WIPE
        if (isWipe) {
            val maxLineW = lines.maxOfOrNull { it.totalWidth } ?: frameW.toFloat()
            val minX = -maxLineW / 2f - 40f
            val maxX = maxLineW / 2f + 40f
            val clipRight = minX + (maxX - minX) * animFraction
            canvas.clipRect(minX, -totalBlockHeight, clipRight, totalBlockHeight)
        }

        // Outline setup
        val outlineCol = overrides?.outlineColor ?: template.outlineColor
        val outlineW = overrides?.outlineWidth ?: template.outlineWidth
        val outlineOp = (overrides?.outlineOpacity ?: 1.0f).coerceIn(0f, 1f)
        val outlineStrokePx = frameH * outlineW * resolvedSizeScale
        val hasOutline = outlineStrokePx > 0f && (outlineCol ushr 24) > 0 && outlineOp > 0f

        // Shadow setup
        val shadowConfig = overrides?.shadow
        val shadowColorLong = shadowConfig?.color ?: 0xFF000000
        val shadowOpacity = (shadowConfig?.opacity ?: (if (template.shadow) 0.8f else 0.0f)).coerceIn(0f, 1f)
        val shadowBlurPx = frameH * (shadowConfig?.blur ?: 0.005f)
        val shadowDxPx = frameW * (shadowConfig?.dx ?: 0f)
        val shadowDyPx = frameH * (shadowConfig?.dy ?: 0.003f)
        val hasShadow = shadowOpacity > 0f

        // Box background for the group if enabled
        val boxConfig = overrides?.box
        val isBoxEnabled = boxConfig?.enabled ?: (template.id == "headline_pro" && template.box != null)
        if (isBoxEnabled) {
            val boxCol = boxConfig?.color ?: (template.box?.color ?: 0xFF16181D)
            val boxOp = (boxConfig?.opacity ?: 0.85f).coerceIn(0f, 1f)
            val cornerR = frameH * (boxConfig?.cornerRadius ?: (template.box?.cornerRadius ?: 0.012f)) * resolvedSizeScale
            val pad = frameW * (boxConfig?.padding ?: (template.box?.paddingHorizontal ?: 0.02f)) * resolvedSizeScale

            val maxLineW = lines.maxOfOrNull { it.totalWidth } ?: 0f
            boxPaint.color = boxCol.toInt()
            boxPaint.alpha = (groupAlpha * boxOp * 255).toInt().coerceIn(0, 255)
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
            var wordX = -line.totalWidth / 2f

            for (rw in line.words) {
                val effectiveAlpha = (groupAlpha * textAlphaMultiplier * 255).toInt().coerceIn(0, 255)

                canvas.save()
                canvas.translate(wordX, baselineY)

                // Word box background for Highlight Box / BOX active word mode
                if (rw.hasActiveBox) {
                    val boxCol = overrides?.highlightColor ?: template.box?.color ?: 0xFF5BE49B
                    boxPaint.color = boxCol.toInt()
                    boxPaint.alpha = (groupAlpha * 255).toInt().coerceIn(0, 255)
                    val boxPadH = frameW * 0.015f * resolvedSizeScale
                    val boxPadV = frameH * 0.006f * resolvedSizeScale
                    val cornerR = frameH * 0.008f * resolvedSizeScale
                    boxRect.set(
                        -boxPadH,
                        -rw.height * 0.85f - boxPadV,
                        rw.width + boxPadH,
                        rw.height * 0.15f + boxPadV
                    )
                    canvas.drawRoundRect(boxRect, cornerR, cornerR, boxPaint)
                }

                // Outline
                if (hasOutline) {
                    outlinePaint.apply {
                        this.typeface = rw.typeface
                        textSize = rw.fontSizePx
                        textAlign = Paint.Align.LEFT
                        style = Paint.Style.STROKE
                        strokeWidth = outlineStrokePx * (rw.fontSizePx / baseFontSizePx)
                        strokeJoin = Paint.Join.ROUND
                        strokeCap = Paint.Cap.ROUND
                        color = outlineCol.toInt()
                        alpha = (groupAlpha * outlineOp * 255).toInt().coerceIn(0, 255)
                    }
                    canvas.drawText(rw.displayText, 0f, 0f, outlinePaint)
                }

                // Text
                textPaint.apply {
                    this.typeface = rw.typeface
                    textSize = rw.fontSizePx
                    textAlign = Paint.Align.LEFT
                    style = Paint.Style.FILL
                    color = rw.color
                    alpha = effectiveAlpha
                    if (isTypographic) {
                        if (rw.isKeyWord) {
                            // Hard shadow for key word
                            setShadowLayer(frameH * 0.002f, 0f, frameH * 0.004f, 0xCC000000.toInt())
                        } else {
                            // Soft shadow for connecting words
                            setShadowLayer(frameH * 0.006f, 0f, frameH * 0.002f, 0x99000000.toInt())
                        }
                    } else if (hasShadow) {
                        val sA = (shadowOpacity * groupAlpha * 255).toInt().coerceIn(0, 255)
                        val sCol = (shadowColorLong.toInt() and 0x00FFFFFF) or (sA shl 24)
                        setShadowLayer(shadowBlurPx, shadowDxPx, shadowDyPx, sCol)
                    } else {
                        clearShadowLayer()
                    }
                }
                canvas.drawText(rw.displayText, 0f, 0f, textPaint)

                // Active Word Underline
                if (rw.hasUnderline) {
                    underlinePaint.apply {
                        color = resolvedHighlightColor.toInt()
                        strokeWidth = frameH * 0.004f * resolvedSizeScale
                        alpha = effectiveAlpha
                    }
                    val underY = rw.height * 0.12f
                    canvas.drawLine(0f, underY, rw.width, underY, underlinePaint)
                }

                // Selection Box for editor
                if (rw.isSelected) {
                    val pad = 6f
                    selectionRect.set(
                        -pad,
                        -rw.height * 0.88f - pad,
                        rw.width + pad,
                        rw.height * 0.15f + pad
                    )
                    canvas.drawRoundRect(selectionRect, 8f, 8f, selectionPaint)
                }

                canvas.restore()
                wordX += rw.width + baseSpaceWidth
            }

            lineY += line.maxHeight * lineMult
        }

        canvas.restore()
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

        val bgPaint = Paint().apply {
            style = Paint.Style.FILL
            isAntiAlias = true
        }

        when (card.style) {
            TextCardStyle.RED -> {
                // RED: #E21B1B background, white serif italic Playfair Display Bold Italic text, one gold #FFD400 key word
                bgPaint.color = 0xFFE21B1B.toInt()
                bgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), bgPaint)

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
                // BLACK: black background, white mixed heavy sans and light italic
                bgPaint.color = 0xFF000000.toInt()
                bgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), bgPaint)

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
                // BRAND: current template's highlight color as background, readable text color
                val brandColor = template.highlightColor.toInt()
                bgPaint.color = brandColor
                bgPaint.alpha = (cardAlpha * 255).toInt()
                canvas.drawRect(0f, 0f, frameW.toFloat(), frameH.toFloat(), bgPaint)

                val textColor = if (ColorUtils.calculateLuminance(brandColor) > 0.45) 0xFF08130E.toInt() else 0xFFF2F3F5.toInt()

                drawCardWords(
                    context = context,
                    canvas = canvas,
                    text = card.text,
                    baseTypeface = FontRepository.resolve(context, template.fontRef),
                    baseColor = textColor,
                    keyWordColor = textColor,
                    keyWordTypeface = FontRepository.resolve(context, template.fontRef),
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

        val baseFontSize = frameH * 0.052f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = baseFontSize
            typeface = baseTypeface
            color = baseColor
            alpha = (cardAlpha * 255).toInt()
        }

        // Identify key word: numbers/percentages or longest word
        val keyWordIdx = words.indexOfFirst {
            it.any { c -> c.isDigit() } || it.contains("%") || it.contains("$")
        }.let { idx ->
            if (idx >= 0) idx
            else words.indices.maxByOrNull { words[it].length } ?: 0
        }

        // Layout words into lines fitting maxLineWidth
        val maxLineWidth = frameW * 0.82f
        val lines = mutableListOf<MutableList<String>>()
        var curLine = mutableListOf<String>()
        var curWidth = 0f

        val spaceW = paint.measureText(" ")

        for (w in words) {
            val wW = paint.measureText(w)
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
            val lineTotalW = line.sumOf { paint.measureText(it).toDouble() }.toFloat() + (line.size - 1) * spaceW
            var curX = (frameW - lineTotalW) / 2f

            for (w in line) {
                val isKey = globalWordIdx == keyWordIdx
                paint.typeface = if (isKey) keyWordTypeface else baseTypeface
                paint.color = if (isKey) keyWordColor else baseColor
                paint.alpha = (cardAlpha * 255).toInt()

                canvas.save()
                canvas.translate(curX, curY)
                if (isKey) {
                    canvas.scale(keyWordPopScale, keyWordPopScale)
                }
                canvas.drawText(w, 0f, 0f, paint)
                canvas.restore()

                curX += paint.measureText(w) + spaceW
                globalWordIdx++
            }
            curY += lineHeight
        }
    }
}
