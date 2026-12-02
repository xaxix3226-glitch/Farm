package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.DisplayMode
import com.example.domain.model.EntryAnimation
import com.example.domain.model.ExitAnimation
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.ManualBreaks
import com.example.domain.model.Word
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import kotlin.math.PI
import kotlin.math.sin

data class WordTimelineState(
    val wordIndex: Int,
    val visible: Boolean,
    val alpha: Float,
    val scale: Float,
    val translateY: Float,
    val translateX: Float,
    val wipeFraction: Float,
    val isActive: Boolean,
    val animProgress: Float,
    val effectiveStartMs: Long,
    val effectiveEndMs: Long,
    val visibleCharCount: Int? = null,
    val showTypewriterCursor: Boolean = false,
    val wobbleDeg: Float = 0f,
    val glowAlpha: Float = 0f,
    val gradientAlpha: Float = 0f,
    val karaokeFillFraction: Float = 0f,
    val colorBlendFraction: Float = 1f
)

data class GroupTimelineState(
    val activeWordIndex: Int,
    val isGroupVisible: Boolean,
    val groupAlpha: Float,
    val groupScale: Float,
    val groupTranslateY: Float,
    val groupWipeFraction: Float,
    val wordStates: List<WordTimelineState>,
    val prevActiveWordIndex: Int = -1,
    val slidingBoxProgress: Float = 1f
)

data class CaptionTimingViolation(
    val wordText: String,
    val timeMs: Long,
    val rule: String,
    val details: String
)

data class CaptionTimingCheckResult(
    val clipTitle: String,
    val templateId: String,
    val templateName: String,
    val wordCount: Int,
    val groupCount: Int,
    val checkedSampleCount: Int,
    val hasTranscript: Boolean,
    val violations: List<CaptionTimingViolation>
)

/**
 * Pure, stateless, deterministic caption timeline sequencer shared by preview, export, and diagnostics.
 * Holds zero mutable state between frames.
 */
object CaptionTimeline {

    private const val TYPED_KEY_POP_MS = 150L
    private const val POP_ACTIVE_SCALE = 1.15f
    private const val POP_EASE_BACK_MS = 120L
    private const val MAX_TRANSITION_MS = 200L

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    fun wordStatesAt(
        group: CaptionGroup,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides? = null,
        timeMs: Long,
        keyWordIndicesInGroup: Set<Int>? = null
    ): GroupTimelineState {
        if (group.words.isEmpty()) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = emptyList()
            )
        }

        val wordSyncMs = overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, effectiveStarts[k - 1] + 130L)
            }
            effectiveEnds[k] = maxOf(w.endMs + wordSyncMs, effectiveStarts[k] + 150L)
        }

        // Hard Rule: Nothing animates or is visible outside its group's [startMs, endMs] window
        if (timeMs < groupStart || timeMs > groupEnd) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = group.words.indices.map { k ->
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = effectiveStarts[k],
                        effectiveEndMs = effectiveEnds[k]
                    )
                }
            )
        }

        var activeWordIndex = -1
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }
        val prevActiveWordIndex = if (activeWordIndex > 0) activeWordIndex - 1 else -1

        val speedMultiplier = (overrides?.animationSpeed ?: AnimationSpeed.NORMAL).multiplier
        val isSingleWordMode = template.groupMode == CaptionGroupMode.SINGLE_WORD ||
            overrides?.maxWordsPerGroup == 1
        val resolvedReveal = if (isSingleWordMode) {
            WordRevealMode.WORD_BY_WORD
        } else {
            overrides?.wordReveal ?: template.wordReveal
        }
        val resolvedWordEntry = overrides?.wordEntry ?: template.wordEntry
        val resolvedGroupEntry = overrides?.entryAnimation ?: template.groupEntry
        val resolvedExitAnim = overrides?.exitAnimation ?: template.exitAnimation
        val resolvedActiveWordMode = overrides?.activeWordStyle ?: template.activeWord

        // Level (a): Group container entry & exit animation (always eased, <= 200ms at normal speed)
        val groupEntryDurMs = (template.entryMs * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        val elapsedGroupMs = (timeMs - groupStart).coerceAtLeast(0L)
        val rawEntryFrac = if (groupEntryDurMs > 0L) {
            (elapsedGroupMs.toFloat() / groupEntryDurMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val groupEntryFrac = easeOutCubic(rawEntryFrac)

        var groupAlpha = 1.0f
        var groupScale = 1.0f
        var groupTranslateY = 0.0f
        var groupWipeFraction = 1.0f

        when (resolvedGroupEntry) {
            GroupEntryAnimation.FADE -> {
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SOFT_POP -> {
                groupScale = 0.90f + 0.10f * groupEntryFrac
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SLIDE_UP -> {
                groupTranslateY = (1f - groupEntryFrac) * 0.020f
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.BOUNCE -> {
                groupTranslateY = -sin(groupEntryFrac * PI.toFloat()) * 0.016f
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.WIPE -> {
                groupWipeFraction = groupEntryFrac
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.NONE -> Unit
        }

        val exitDurMs = (template.exitMs * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        if (exitDurMs > 0L && resolvedExitAnim == ExitAnimation.FADE) {
            val remainingMs = groupEnd - timeMs
            if (remainingMs in 0L..exitDurMs) {
                val rawRem = (remainingMs.toFloat() / exitDurMs.toFloat()).coerceIn(0f, 1f)
                groupAlpha *= easeOutCubic(rawRem)
            }
        }
        groupAlpha = groupAlpha.coerceIn(0f, 1f)

        // Sliding active-word pill interpolation (#3 Boxed Highlight)
        val slidingBoxProgress = if (template.slidingActiveBoxMs > 0L && activeWordIndex >= 0 && prevActiveWordIndex >= 0) {
            val slideDur = (template.slidingActiveBoxMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
            val sinceActive = (timeMs - effectiveStarts[activeWordIndex]).coerceAtLeast(0L)
            easeOutCubic((sinceActive.toFloat() / slideDur.toFloat()).coerceIn(0f, 1f))
        } else {
            1f
        }

        val isStackedKeyWord = template.stackedKeyWord || template.id == "stacked_key_word" || template.id == "typographic"
        val resolvedKeyIndices: Set<Int> = if (isStackedKeyWord) {
            keyWordIndicesInGroup ?: resolveGroupLocalTypographicKeys(group)
        } else {
            emptySet()
        }

        val defaultEntryDur = if (resolvedWordEntry == WordEntryAnimation.SLIDE_UP && template.wordSlideUpPx > 0f) {
            140L
        } else {
            resolvedWordEntry.durationMs
        }
        val wordEntryDurMs = (defaultEntryDur * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        val popEaseBackDurMs = (POP_EASE_BACK_MS * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
        val isTypewriter = template.typewriterEffect || template.displayMode == DisplayMode.TYPEWRITER || template.id == "typewriter"
        val typewriterCursorOn = isTypewriter && ((timeMs / 450L) % 2L == 0L)

        // Level (b): Per-word reveal & active word state
        val states = ArrayList<WordTimelineState>(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val wStart = effectiveStarts[k]
            val wEnd = effectiveEnds[k]
            val isWordActive = (k == activeWordIndex)

            val visible = when {
                isSingleWordMode -> isWordActive && timeMs >= wStart
                resolvedReveal == WordRevealMode.WORD_BY_WORD -> timeMs >= wStart
                else -> true
            }

            if (!visible) {
                states.add(
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = wStart,
                        effectiveEndMs = wEnd
                    )
                )
                continue
            }

            var wordAlpha = 1f
            var wordScale = 1f
            var wordTranslateY = 0f
            var wordTranslateX = 0f
            var wordWipe = 1f
            var wordProgress = 0f
            var visibleCharCount: Int? = null
            var showTypewriterCursor = false
            var wordWobbleDeg = 0f

            // 1. Template per-word reveal animation (Typewriter or WORD_BY_WORD / SINGLE_WORD)
            if (isTypewriter) {
                val rawTypeEndMs = if (k < group.words.lastIndex) {
                    maxOf(effectiveStarts[k + 1], wStart + 1L)
                } else {
                    maxOf(wEnd, wStart + 1L)
                }
                val typeEndMs = minOf(rawTypeEndMs, maxOf(groupEnd, wStart + 1L))
                val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
                val typeDurMs = (typeEndMs - wStart).coerceAtLeast(1L)
                val frac = (elapsedWordMs.toFloat() / typeDurMs.toFloat()).coerceIn(0f, 1f)
                val len = countGraphemes(w.text).coerceAtLeast(1)
                visibleCharCount = kotlin.math.ceil(frac * len).toInt().coerceIn(1, len)
                wordProgress = frac
                val finishedTypingGroup = (k == group.words.lastIndex && timeMs >= typeEndMs)
                showTypewriterCursor = isWordActive && !finishedTypingGroup && typewriterCursorOn
            } else if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
                wordProgress = if (wordEntryDurMs <= 0L) {
                    1f
                } else {
                    (elapsedWordMs.toFloat() / wordEntryDurMs.toFloat()).coerceIn(0f, 1f)
                }
                val eased = easeOutCubic(wordProgress)

                when (resolvedWordEntry) {
                    WordEntryAnimation.NONE -> Unit
                    WordEntryAnimation.FADE -> {
                        wordAlpha *= eased
                    }
                    WordEntryAnimation.POP -> {
                        val startScale = if (template.entryStartScale < 0.99f) template.entryStartScale else 0.80f
                        val peakScale = if (template.entryBounce) 1.04f else 1.06f
                        val popCurve = if (wordProgress < 0.65f) {
                            val t = easeOutCubic(wordProgress / 0.65f)
                            startScale + (peakScale - startScale) * t
                        } else {
                            val t = easeOutCubic((wordProgress - 0.65f) / 0.35f)
                            peakScale - (peakScale - 1.0f) * t
                        }
                        wordScale *= popCurve
                        wordAlpha *= easeOutCubic((wordProgress * 2.5f).coerceIn(0f, 1f))
                    }
                    WordEntryAnimation.SLIDE_UP -> {
                        val slideOffsetNorm = if (template.wordSlideUpPx > 0f) {
                            template.wordSlideUpPx / 1920f
                        } else {
                            0.008f
                        }
                        wordTranslateY += (1f - eased) * slideOffsetNorm
                        wordAlpha *= eased
                    }
                    WordEntryAnimation.BOUNCE -> {
                        wordTranslateY += -sin(eased * PI.toFloat()) * 0.014f
                        wordAlpha *= easeOutCubic((wordProgress * 3f).coerceIn(0f, 1f))
                    }
                    WordEntryAnimation.WIPE -> {
                        wordWipe = eased
                    }
                }
            }

            // 2. Active-word SCALE boost (Bold Outline 1.12x / Pop Scale 1.30x -> 1.25x -> 1.0x)
            if (resolvedActiveWordMode == ActiveWordMode.SCALE) {
                val restScale = if (template.activePopScale > 1.01f) template.activePopScale else POP_ACTIVE_SCALE
                val peakScale = maxOf(restScale, template.activeOvershootScale)
                val popDur = (template.activePopMs * speedMultiplier).toLong().coerceIn(40L, MAX_TRANSITION_MS)
                if (isWordActive) {
                    val sinceActive = (timeMs - wStart).coerceAtLeast(0L)
                    val pFrac = (sinceActive.toFloat() / popDur.toFloat()).coerceIn(0f, 1f)
                    wordScale *= if (peakScale > restScale + 0.005f) {
                        if (pFrac < 0.60f) {
                            val t = easeOutCubic(pFrac / 0.60f)
                            1.0f + (peakScale - 1.0f) * t
                        } else {
                            val t = easeOutCubic((pFrac - 0.60f) / 0.40f)
                            peakScale - (peakScale - restScale) * t
                        }
                    } else {
                        1.0f + (restScale - 1.0f) * easeOutCubic(pFrac)
                    }
                    wordProgress = maxOf(wordProgress, pFrac)
                } else if (k < activeWordIndex && k < group.words.lastIndex) {
                    val nextStart = effectiveStarts[k + 1]
                    val sinceNext = timeMs - nextStart
                    if (sinceNext in 0L..popEaseBackDurMs) {
                        val backFrac = (sinceNext.toFloat() / popEaseBackDurMs.toFloat()).coerceIn(0f, 1f)
                        val easedBack = easeOutCubic(backFrac)
                        wordScale *= (restScale - (restScale - 1.0f) * easedBack)
                    }
                }
            }

            // 3. Stacked Key Word: key word pops 0.80x -> 1.0x eased over 150ms at its own start; connecting words fade gently
            if (isStackedKeyWord && k in resolvedKeyIndices) {
                val popDurMs = (template.activePopMs.coerceIn(80L, MAX_TRANSITION_MS) * speedMultiplier).toLong().coerceAtLeast(1L)
                val popProg = if (timeMs < wStart) {
                    0f
                } else {
                    easeOutCubic(((timeMs - wStart).toFloat() / popDurMs.toFloat()).coerceIn(0f, 1f))
                }
                val startScale = template.entryStartScale.coerceIn(0.75f, 0.98f)
                wordScale *= (startScale + (1.0f - startScale) * popProg)
                wordProgress = maxOf(wordProgress, popProg)
            }

            // 4. Damped Wobble (#14 Retro Comic +/-3 deg on entry/activation)
            if (template.wobbleDeg > 0f && template.wobbleMs > 0L && timeMs >= wStart) {
                val wobbleDur = (template.wobbleMs * speedMultiplier).toLong().coerceIn(40L, MAX_TRANSITION_MS)
                val elapsed = (timeMs - wStart).coerceAtLeast(0L)
                if (elapsed <= wobbleDur) {
                    val prog = (elapsed.toFloat() / wobbleDur.toFloat()).coerceIn(0f, 1f)
                    wordWobbleDeg = sin(prog * 2f * PI.toFloat()) * (1f - prog) * template.wobbleDeg
                    wordProgress = maxOf(wordProgress, prog)
                }
            }

            // 5. Color crossfade / hard-cut / karaoke sweep / glow / gradient progress
            val colorBlendFraction = if (isWordActive) {
                when {
                    template.hardCutMs > 0L -> {
                        val cutDur = (template.hardCutMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                        if ((timeMs - wStart) >= 0L) easeOutCubic(((timeMs - wStart).toFloat() / cutDur.toFloat()).coerceIn(0f, 1f)) else 1f
                    }
                    template.wordFadeBetweenMs > 0L -> {
                        val fadeDur = (template.wordFadeBetweenMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                        easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f))
                    }
                    else -> {
                        val quickFade = (85L * speedMultiplier).toLong().coerceAtLeast(1L)
                        easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / quickFade.toFloat()).coerceIn(0f, 1f))
                    }
                }
            } else {
                1f
            }

            val karaokeFillFraction = if (template.karaokeSweep) {
                when {
                    timeMs < wStart -> 0f
                    isWordActive -> {
                        val sweepEnd = if (k < group.words.lastIndex) {
                            minOf(effectiveStarts[k + 1], maxOf(wEnd, wStart + 60L))
                        } else {
                            maxOf(wEnd, wStart + 80L)
                        }
                        val dur = (sweepEnd - wStart).coerceAtLeast(1L)
                        ((timeMs - wStart).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                    k < activeWordIndex -> 1f
                    else -> 0f
                }
            } else {
                0f
            }

            val glowAlpha = if (!template.activeGlowOnly) {
                1f
            } else if (isWordActive) {
                val glowFadeIn = (120L * speedMultiplier).toLong().coerceAtLeast(1L)
                easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / glowFadeIn.toFloat()).coerceIn(0f, 1f))
            } else if (k < activeWordIndex && k < group.words.lastIndex) {
                val sinceNext = (timeMs - effectiveStarts[k + 1]).coerceAtLeast(0L)
                val glowFadeOut = (100L * speedMultiplier).toLong().coerceAtLeast(1L)
                (1f - easeOutCubic((sinceNext.toFloat() / glowFadeOut.toFloat()).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            } else {
                0f
            }

            val gradientAlpha = if (template.gradientTopColor != null && template.gradientBottomColor != null && isWordActive) {
                colorBlendFraction
            } else {
                0f
            }

            // 6. Explicit per-word WordStyle.entryAnimation & WordStyle.animationSpeed
            val wsAnim = w.style?.entryAnimation ?: EntryAnimation.NONE
            if (wsAnim != EntryAnimation.NONE) {
                val wsSpeedMult = (w.style?.animationSpeed ?: (overrides?.animationSpeed ?: AnimationSpeed.NORMAL)).multiplier
                val baseDur = when (wsAnim) {
                    EntryAnimation.FADE -> 140L
                    EntryAnimation.POP_IN -> 160L
                    EntryAnimation.SLIDE_UP -> 140L
                    EntryAnimation.BOUNCE -> 180L
                    EntryAnimation.SHAKE -> 180L
                    EntryAnimation.ZOOM_IN -> 160L
                    EntryAnimation.NONE -> 0L
                }
                val wsDurMs = (baseDur * wsSpeedMult).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                val wsProg = if (timeMs < wStart) {
                    0f
                } else {
                    ((timeMs - wStart).toFloat() / wsDurMs.toFloat()).coerceIn(0f, 1f)
                }
                if (timeMs >= wStart) {
                    wordProgress = maxOf(wordProgress, wsProg)
                    val easedWs = easeOutCubic(wsProg)
                    when (wsAnim) {
                        EntryAnimation.POP_IN -> {
                            wordScale *= if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                                1.0f + 0.14f * sin(easedWs * PI.toFloat())
                            } else {
                                1.0f + 0.22f * sin(easedWs * PI.toFloat())
                            }
                        }
                        EntryAnimation.ZOOM_IN -> {
                            wordScale *= (1.0f + 0.25f * sin(easedWs * PI.toFloat()))
                        }
                        EntryAnimation.BOUNCE -> {
                            wordTranslateY += -sin(easedWs * PI.toFloat()) * 0.016f
                        }
                        EntryAnimation.SHAKE -> {
                            wordTranslateX += sin(wsProg * 4f * PI.toFloat()) * (1f - wsProg) * 0.012f
                        }
                        EntryAnimation.FADE -> {
                            wordAlpha *= easedWs
                        }
                        EntryAnimation.SLIDE_UP -> {
                            wordTranslateY += (1f - easedWs) * 0.016f
                            wordAlpha *= (0.25f + 0.75f * easedWs)
                        }
                        EntryAnimation.NONE -> Unit
                    }
                } else if (wsAnim == EntryAnimation.FADE) {
                    wordAlpha = 0f
                }
            }

            val combinedAlpha = (groupAlpha * wordAlpha).coerceIn(0f, 1f)
            val combinedWipe = minOf(groupWipeFraction, wordWipe).coerceIn(0f, 1f)

            states.add(
                WordTimelineState(
                    wordIndex = k,
                    visible = true,
                    alpha = combinedAlpha,
                    scale = wordScale,
                    translateY = wordTranslateY,
                    translateX = wordTranslateX,
                    wipeFraction = combinedWipe,
                    isActive = isWordActive,
                    animProgress = wordProgress,
                    effectiveStartMs = wStart,
                    effectiveEndMs = wEnd,
                    visibleCharCount = visibleCharCount,
                    showTypewriterCursor = showTypewriterCursor,
                    wobbleDeg = wordWobbleDeg,
                    glowAlpha = glowAlpha,
                    gradientAlpha = gradientAlpha,
                    karaokeFillFraction = karaokeFillFraction,
                    colorBlendFraction = colorBlendFraction
                )
            )
        }

        return GroupTimelineState(
            activeWordIndex = activeWordIndex,
            isGroupVisible = true,
            groupAlpha = groupAlpha,
            groupScale = groupScale,
            groupTranslateY = groupTranslateY,
            groupWipeFraction = groupWipeFraction,
            wordStates = states,
            prevActiveWordIndex = prevActiveWordIndex,
            slidingBoxProgress = slidingBoxProgress
        )
    }

    private fun resolveGroupLocalTypographicKeys(group: CaptionGroup): Set<Int> {
        val picked = RuleBasedKeywordPicker.pick(listOf(group), group.words)
        val keys = mutableSetOf<Int>()
        for (k in group.words.indices) {
            val w = group.words[k]
            if (w.style?.isKey == true || (w.style?.isKey != false && k in picked)) {
                keys.add(k)
            }
        }
        return keys
    }

    internal fun countGraphemes(text: String): Int {
        if (text.isEmpty()) return 0
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(text)
        var count = 0
        while (it.next() != java.text.BreakIterator.DONE) {
            count++
        }
        return count
    }
}

/**
 * Verifies strict animation & timing invariants across all groups and sample timestamps
 * of a clip's REAL words under a template + overrides.
 */
object CaptionTimingChecker {

    fun checkWords(
        clipTitle: String,
        words: List<Word>,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides? = null,
        syncMs: Long = 0L,
        manualBreaks: ManualBreaks = ManualBreaks(),
        is916: Boolean = true,
        wordsPerCaption: Int? = null
    ): CaptionTimingCheckResult {
        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) {
            return CaptionTimingCheckResult(
                clipTitle = clipTitle,
                templateId = template.id,
                templateName = template.name,
                wordCount = 0,
                groupCount = 0,
                checkedSampleCount = 0,
                hasTranscript = false,
                violations = emptyList()
            )
        }

        val effectiveSyncMs = overrides?.syncMs ?: syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else {
            (overrides?.maxWordsPerGroup ?: wordsPerCaption ?: template.maxWords).coerceIn(2, 4)
        }
        val effTemplate = if (effectiveMaxWords != template.maxWords) {
            template.copy(maxWords = effectiveMaxWords)
        } else {
            template
        }

        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = effTemplate,
            manualBreaks = manualBreaks,
            syncMs = effectiveSyncMs,
            is916 = is916,
            wordsPerCaption = wordsPerCaption,
            removePunctuation = overrides?.removePunctuation ?: (overrides?.showPunctuation?.let { !it } ?: true)
        )

        val violations = mutableListOf<CaptionTimingViolation>()

        // Raw transcript sanity checks (still checked against timeline invariants below)
        for (i in visibleWords.indices) {
            val w = visibleWords[i]
            if (w.endMs < w.startMs) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = w.text,
                        timeMs = w.startMs,
                        rule = "Word duration",
                        details = "endMs (${w.endMs}) is before startMs (${w.startMs})"
                    )
                )
            }
            if (i > 0 && w.startMs < visibleWords[i - 1].startMs) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = w.text,
                        timeMs = w.startMs,
                        rule = "Transcript order",
                        details = "starts at ${w.startMs}ms before previous word '${visibleWords[i - 1].text}' (${visibleWords[i - 1].startMs}ms)"
                    )
                )
            }
        }

        val isSingleWordMode = effTemplate.groupMode == CaptionGroupMode.SINGLE_WORD || effTemplate.maxWords == 1
        val resolvedReveal = if (isSingleWordMode) WordRevealMode.WORD_BY_WORD else (overrides?.wordReveal ?: effTemplate.wordReveal)

        // Check group disjointness + 40ms gap & SINGLE_WORD grouping
        for (gIdx in groups.indices) {
            val g = groups[gIdx]
            if (isSingleWordMode && g.words.size != 1) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = g.text,
                        timeMs = g.startMs,
                        rule = "Single-word group size",
                        details = "Expected 1 word in group, found ${g.words.size}"
                    )
                )
            }
            if (gIdx > 0) {
                val gapMs = g.startMs - groups[gIdx - 1].endMs
                if (gapMs <= 0L) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: g.text,
                            timeMs = g.startMs,
                            rule = "Group overlap",
                            details = "Group starts at ${g.startMs}ms <= previous group end ${groups[gIdx - 1].endMs}ms"
                        )
                    )
                } else if (gapMs < CaptionGrouper.MIN_GROUP_GAP_MS) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: g.text,
                            timeMs = g.startMs,
                            rule = "Group gap < 40ms",
                            details = "Gap between groups is ${gapMs}ms (< ${CaptionGrouper.MIN_GROUP_GAP_MS}ms)"
                        )
                    )
                }
            }
        }

        var sampleCount = 0
        for (g in groups) {
            val sampleSet = sortedSetOf<Long>()
            sampleSet.add((g.startMs - 50L).coerceAtLeast(0L))
            sampleSet.add((g.startMs - 1L).coerceAtLeast(0L))
            sampleSet.add(g.startMs)
            sampleSet.add(g.startMs + 20L)
            for (w in g.words) {
                val ws = (w.startMs + effectiveSyncMs).coerceAtLeast(g.startMs)
                val we = maxOf(w.endMs + effectiveSyncMs, ws)
                if (ws > 0L) sampleSet.add(ws - 1L)
                sampleSet.add(ws)
                sampleSet.add(ws + 10L)
                sampleSet.add(ws + 60L)
                sampleSet.add((ws + we) / 2L)
                sampleSet.add(we)
                sampleSet.add(we + 20L)
            }
            if (g.endMs > 0L) sampleSet.add(g.endMs - 1L)
            sampleSet.add(g.endMs)
            sampleSet.add(g.endMs + 1L)
            sampleSet.add(g.endMs + 50L)

            var prevActiveIndex = -1
            for (t in sampleSet) {
                sampleCount++
                val s1 = CaptionTimeline.wordStatesAt(g, effTemplate, overrides, t)
                val s2 = CaptionTimeline.wordStatesAt(g, effTemplate, overrides, t)
                if (s1 != s2) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: "",
                            timeMs = t,
                            rule = "Determinism",
                            details = "Repeated wordStatesAt calls differed at ${t}ms"
                        )
                    )
                }

                val inWindow = t in g.startMs..g.endMs
                if (!inWindow) {
                    val anyVis = s1.isGroupVisible || s1.wordStates.any { it.visible || it.alpha > 0f || it.animProgress > 0f || it.isActive }
                    if (anyVis) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words.firstOrNull()?.text ?: "",
                                timeMs = t,
                                rule = "Outside group window",
                                details = "Visible or active outside [${g.startMs}, ${g.endMs}]"
                            )
                        )
                    }
                    continue
                }

                // Active word monotonicity & spoken order inside window
                if (s1.activeWordIndex < prevActiveIndex) {
                    val wordTxt = g.words.getOrNull(s1.activeWordIndex.coerceAtLeast(0))?.text ?: ""
                    violations.add(
                        CaptionTimingViolation(
                            wordText = wordTxt,
                            timeMs = t,
                            rule = "Active index decreased",
                            details = "Decreased from $prevActiveIndex to ${s1.activeWordIndex}"
                        )
                    )
                }
                prevActiveIndex = maxOf(prevActiveIndex, s1.activeWordIndex)

                if (s1.activeWordIndex >= 0) {
                    val activeState = s1.wordStates[s1.activeWordIndex]
                    if (activeState.effectiveStartMs > t) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words[s1.activeWordIndex].text,
                                timeMs = t,
                                rule = "Active word ahead of spoken order",
                                details = "Active at ${t}ms before word start ${activeState.effectiveStartMs}ms"
                            )
                        )
                    }
                }

                if (isSingleWordMode) {
                    val visCount = s1.wordStates.count { it.visible }
                    val expectedVis = 1
                    if (s1.wordStates.isNotEmpty() && t >= s1.wordStates[0].effectiveStartMs && visCount != expectedVis) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words.firstOrNull()?.text ?: "",
                                timeMs = t,
                                rule = "Single word count",
                                details = "Expected $expectedVis visible word(s) at ${t}ms, got $visCount"
                            )
                        )
                    }
                } else {
                    for (k in 0 until s1.wordStates.lastIndex) {
                        if (s1.wordStates[k + 1].visible && !s1.wordStates[k].visible) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k + 1].text,
                                    timeMs = t,
                                    rule = "Reveal order",
                                    details = "Word '${g.words[k + 1].text}' became visible before '${g.words[k].text}'"
                                )
                            )
                        }
                    }
                }

                for (k in s1.wordStates.indices) {
                    val ws = s1.wordStates[k]
                    if (t < ws.effectiveStartMs) {
                        if (ws.animProgress > 0f) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k].text,
                                    timeMs = t,
                                    rule = "Pre-start animation",
                                    details = "animProgress=${ws.animProgress} before start ${ws.effectiveStartMs}ms"
                                )
                            )
                        }
                        if (resolvedReveal == WordRevealMode.WORD_BY_WORD && (ws.visible || ws.alpha > 0f)) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k].text,
                                    timeMs = t,
                                    rule = "Pre-start visibility",
                                    details = "Visible before start ${ws.effectiveStartMs}ms"
                                )
                            )
                        }
                    }
                }
            }
        }

        return CaptionTimingCheckResult(
            clipTitle = clipTitle,
            templateId = effTemplate.id,
            templateName = effTemplate.name,
            wordCount = visibleWords.size,
            groupCount = groups.size,
            checkedSampleCount = sampleCount,
            hasTranscript = true,
            violations = violations
        )
    }
}
