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
    val showTypewriterCursor: Boolean = false
)

data class GroupTimelineState(
    val activeWordIndex: Int,
    val isGroupVisible: Boolean,
    val groupAlpha: Float,
    val groupScale: Float,
    val groupTranslateY: Float,
    val groupWipeFraction: Float,
    val wordStates: List<WordTimelineState>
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

    private const val TYPED_KEY_POP_MS = 140L
    private const val POP_ACTIVE_SCALE = 1.15f
    private const val POP_EASE_BACK_MS = 120L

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

        // Apply syncMs strictly once to group boundaries and raw words.
        // If CaptionGrouper already shifted group.startMs/endMs by group.syncMs, only apply any delta.
        val wordSyncMs = overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        // Compute monotonic spoken-order effective word start/end times inside this group
        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) shiftedStart else maxOf(shiftedStart, effectiveStarts[k - 1])
            effectiveEnds[k] = maxOf(w.endMs + wordSyncMs, effectiveStarts[k])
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

        // Active word rule:
        // Last word whose effectiveStartMs <= timeMs.
        // Before first word starts -> -1 (no word active).
        // Gaps keep the previous word active. After last word ends -> last word stays active until group ends.
        var activeWordIndex = -1
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }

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

        // Level (a): Group container entry & exit animation
        val groupEntryDurMs = (template.entryMs * speedMultiplier).toLong()
        val elapsedGroupMs = (timeMs - groupStart).coerceAtLeast(0L)
        val groupEntryFrac = if (groupEntryDurMs > 0L) {
            (elapsedGroupMs.toFloat() / groupEntryDurMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }

        var groupAlpha = 1.0f
        var groupScale = 1.0f
        var groupTranslateY = 0.0f
        var groupWipeFraction = 1.0f

        when (resolvedGroupEntry) {
            GroupEntryAnimation.FADE -> {
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SOFT_POP -> {
                val eased = 1f - (1f - groupEntryFrac) * (1f - groupEntryFrac)
                groupScale = 0.90f + 0.10f * eased
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SLIDE_UP -> {
                groupTranslateY = (1f - groupEntryFrac) * 0.024f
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

        val exitDurMs = (template.exitMs * speedMultiplier).toLong()
        if (exitDurMs > 0L && resolvedExitAnim == ExitAnimation.FADE) {
            val remainingMs = groupEnd - timeMs
            if (remainingMs in 0L..exitDurMs) {
                groupAlpha *= (remainingMs.toFloat() / exitDurMs.toFloat()).coerceIn(0f, 1f)
            }
        }
        groupAlpha = groupAlpha.coerceIn(0f, 1f)

        val isTypographic = template.id == "typographic"
        val resolvedTypographicKeys: Set<Int> = if (isTypographic) {
            keyWordIndicesInGroup ?: resolveGroupLocalTypographicKeys(group)
        } else {
            emptySet()
        }

        val wordEntryDurMs = (resolvedWordEntry.durationMs * speedMultiplier).toLong()
        val popEaseBackDurMs = (POP_EASE_BACK_MS * speedMultiplier).toLong().coerceAtLeast(1L)
        val isTypewriter = template.displayMode == DisplayMode.TYPEWRITER || template.id == "typewriter"
        val typewriterCursorOn = isTypewriter && ((timeMs / 450L) % 2L == 0L)

        val isPairedFastSingleWord = isSingleWordMode && group.words.size > 1

        // Level (b): Per-word reveal & entry state
        val states = ArrayList<WordTimelineState>(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val wStart = effectiveStarts[k]
            val wEnd = effectiveEnds[k]
            val isWordActive = (k == activeWordIndex)

            val visible = when {
                isPairedFastSingleWord -> timeMs >= groupStart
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
                showTypewriterCursor = isWordActive && typewriterCursorOn
            } else if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
                wordProgress = if (wordEntryDurMs <= 0L) {
                    1f
                } else {
                    (elapsedWordMs.toFloat() / wordEntryDurMs.toFloat()).coerceIn(0f, 1f)
                }

                when (resolvedWordEntry) {
                    WordEntryAnimation.NONE -> Unit
                    WordEntryAnimation.FADE -> {
                        wordAlpha *= wordProgress
                    }
                    WordEntryAnimation.POP -> {
                        val popCurve = if (wordProgress < 0.7f) {
                            0.80f + 0.26f * (wordProgress / 0.7f)
                        } else {
                            1.06f - 0.06f * ((wordProgress - 0.7f) / 0.3f)
                        }
                        wordScale *= popCurve
                        wordAlpha *= (wordProgress * 2.5f).coerceIn(0f, 1f)
                    }
                    WordEntryAnimation.SLIDE_UP -> {
                        val eased = 1f - (1f - wordProgress) * (1f - wordProgress)
                        wordTranslateY += (1f - eased) * 0.022f
                        wordAlpha *= wordProgress
                    }
                    WordEntryAnimation.BOUNCE -> {
                        wordTranslateY += -sin(wordProgress * PI.toFloat()) * 0.018f
                        wordAlpha *= (wordProgress * 3f).coerceIn(0f, 1f)
                    }
                    WordEntryAnimation.WIPE -> {
                        wordWipe = wordProgress
                    }
                }
            }

            // 2. Active-word SCALE boost (pop template: 1.15x while active, eases back to 1.0x over 120ms when next word starts)
            if (resolvedActiveWordMode == ActiveWordMode.SCALE) {
                if (isWordActive) {
                    wordScale *= POP_ACTIVE_SCALE
                } else if (k < activeWordIndex && k < group.words.lastIndex) {
                    val nextStart = effectiveStarts[k + 1]
                    val sinceNext = timeMs - nextStart
                    if (sinceNext in 0L..popEaseBackDurMs) {
                        val backFrac = (sinceNext.toFloat() / popEaseBackDurMs.toFloat()).coerceIn(0f, 1f)
                        val easedBack = 1f - (1f - backFrac) * (1f - backFrac)
                        wordScale *= (POP_ACTIVE_SCALE - (POP_ACTIVE_SCALE - 1.0f) * easedBack)
                    }
                }
            }

            // 3. Typographic template: key word pops 0.85x -> 1.0x over 140ms at ITS OWN start; connecting words stay static
            if (isTypographic && k in resolvedTypographicKeys) {
                val popDurMs = (TYPED_KEY_POP_MS * speedMultiplier).toLong().coerceAtLeast(1L)
                val popProg = if (timeMs < wStart) {
                    0f
                } else {
                    ((timeMs - wStart).toFloat() / popDurMs.toFloat()).coerceIn(0f, 1f)
                }
                wordScale *= (0.85f + 0.15f * popProg)
                wordProgress = maxOf(wordProgress, popProg)
            }

            // 4. Explicit per-word WordStyle.entryAnimation & WordStyle.animationSpeed
            val wsAnim = w.style?.entryAnimation ?: EntryAnimation.NONE
            if (wsAnim != EntryAnimation.NONE) {
                val wsSpeedMult = (w.style?.animationSpeed ?: (overrides?.animationSpeed ?: AnimationSpeed.NORMAL)).multiplier
                val baseDur = when (wsAnim) {
                    EntryAnimation.FADE -> 140L
                    EntryAnimation.POP_IN -> 160L
                    EntryAnimation.SLIDE_UP -> 140L
                    EntryAnimation.BOUNCE -> 200L
                    EntryAnimation.SHAKE -> 220L
                    EntryAnimation.ZOOM_IN -> 180L
                    EntryAnimation.NONE -> 0L
                }
                val wsDurMs = (baseDur * wsSpeedMult).toLong().coerceAtLeast(1L)
                val wsProg = if (timeMs < wStart) {
                    0f
                } else {
                    ((timeMs - wStart).toFloat() / wsDurMs.toFloat()).coerceIn(0f, 1f)
                }
                if (timeMs >= wStart) {
                    wordProgress = maxOf(wordProgress, wsProg)
                    when (wsAnim) {
                        EntryAnimation.POP_IN -> {
                            wordScale *= if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                                1.0f + 0.14f * sin(wsProg * PI.toFloat())
                            } else {
                                1.0f + 0.22f * sin(wsProg * PI.toFloat())
                            }
                        }
                        EntryAnimation.ZOOM_IN -> {
                            wordScale *= (1.0f + 0.30f * sin(wsProg * PI.toFloat()))
                        }
                        EntryAnimation.BOUNCE -> {
                            wordTranslateY += -sin(wsProg * PI.toFloat()) * 0.018f
                        }
                        EntryAnimation.SHAKE -> {
                            wordTranslateX += sin(wsProg * 4f * PI.toFloat()) * (1f - wsProg) * 0.014f
                        }
                        EntryAnimation.FADE -> {
                            wordAlpha *= wsProg
                        }
                        EntryAnimation.SLIDE_UP -> {
                            val eased = 1f - (1f - wsProg) * (1f - wsProg)
                            wordTranslateY += (1f - eased) * 0.022f
                            wordAlpha *= (0.25f + 0.75f * wsProg)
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
                    showTypewriterCursor = showTypewriterCursor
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
            wordStates = states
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
            (overrides?.maxWordsPerGroup ?: wordsPerCaption ?: template.maxWords).coerceIn(1, 6)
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
            wordsPerCaption = wordsPerCaption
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

        // Check group disjointness & SINGLE_WORD (1 word or 2-word fast-speech pair) grouping
        for (gIdx in groups.indices) {
            val g = groups[gIdx]
            if (isSingleWordMode && g.words.size !in 1..2) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = g.text,
                        timeMs = g.startMs,
                        rule = "Single-word group size",
                        details = "Expected 1 or 2 words (fast-speech pair) in group, found ${g.words.size}"
                    )
                )
            }
            if (gIdx > 0 && g.startMs <= groups[gIdx - 1].endMs) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = g.words.firstOrNull()?.text ?: g.text,
                        timeMs = g.startMs,
                        rule = "Group overlap",
                        details = "Group starts at ${g.startMs}ms <= previous group end ${groups[gIdx - 1].endMs}ms"
                    )
                )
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
                    val expectedVis = if (g.words.size > 1) g.words.size else 1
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
