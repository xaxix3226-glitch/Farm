package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.EntryAnimation
import com.example.domain.model.ManualBreaks
import com.example.domain.model.Word
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import com.example.domain.model.WordStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionTimelineTest {

    private fun oneWordGapped(): List<Word> = listOf(
        Word("Focus", 200L, 650L)
    )

    private fun twoWordsWithGap(): List<Word> = listOf(
        Word("Stay", 100L, 350L),
        Word("sharp", 550L, 950L)
    )

    private fun twoWordsOverlapping(): List<Word> = listOf(
        Word("Stay", 100L, 500L),
        Word("sharp", 320L, 800L)
    )

    private fun fiveWordsWithGaps(): List<Word> = listOf(
        Word("This", 120L, 320L),
        Word("secret", 420L, 700L),
        Word("method", 820L, 1150L),
        Word("actually", 1300L, 1680L),
        Word("works", 1800L, 2200L)
    )

    private fun fiveWordsWithOverlapsAndDisorder(): List<Word> = listOf(
        Word("Grow", 100L, 480L),
        Word("your", 300L, 620L),
        Word("channel", 280L, 750L), // overlaps + starts slightly earlier than prev
        Word("100%", 700L, 1100L),
        Word("faster", 950L, 1450L)
    )

    @Test
    fun allBuiltInTemplates_obeyAllTimelineInvariants_for1_2_and_5Words_withGapsAndOverlaps() {
        val scenarios = listOf(
            "1 word" to oneWordGapped(),
            "2 words gapped" to twoWordsWithGap(),
            "2 words overlapping" to twoWordsOverlapping(),
            "5 words gapped" to fiveWordsWithGaps(),
            "5 words overlapping" to fiveWordsWithOverlapsAndDisorder()
        )

        for (template in BuiltInTemplates.TEMPLATES) {
            for ((scenarioName, words) in scenarios) {
                val groups = CaptionGrouper.group(
                    words = words,
                    template = template,
                    manualBreaks = ManualBreaks(),
                    syncMs = 0L,
                    is916 = true
                )
                assertTrue(
                    "Template ${template.id} ($scenarioName) should produce groups",
                    groups.isNotEmpty()
                )

                val isSingleWord = template.groupMode == CaptionGroupMode.SINGLE_WORD
                if (isSingleWord) {
                    assertEquals(
                        "Single word template ${template.id} must create 1 group per word ($scenarioName)",
                        words.size,
                        groups.size
                    )
                    assertTrue(
                        "Single word template ${template.id} groups must have 1 word each ($scenarioName)",
                        groups.all { it.words.size == 1 }
                    )
                }

                for (group in groups) {
                    val minT = (group.startMs - 80L).coerceAtLeast(0L)
                    val maxT = group.endMs + 80L

                    // Build dense sample timestamps across the group, boundaries, gaps, and outside window
                    val sampleTimes = sortedSetOf<Long>()
                    var cur = minT
                    while (cur <= maxT) {
                        sampleTimes.add(cur)
                        cur += 10L
                    }
                    sampleTimes.add((group.startMs - 1L).coerceAtLeast(0L))
                    sampleTimes.add(group.startMs)
                    sampleTimes.add(group.endMs)
                    sampleTimes.add(group.endMs + 1L)
                    for (w in group.words) {
                        if (w.startMs > 0L) sampleTimes.add(w.startMs - 1L)
                        sampleTimes.add(w.startMs)
                        sampleTimes.add(w.startMs + 1L)
                        sampleTimes.add(w.endMs)
                    }

                    var lastActiveIdx = -1
                    for (t in sampleTimes) {
                        val s1 = CaptionTimeline.wordStatesAt(group, template, null, t)
                        val s2 = CaptionTimeline.wordStatesAt(group, template, null, t)

                        // Invariant 6: pure deterministic output on repeated calls
                        assertEquals(
                            "${template.id} ($scenarioName) non-deterministic at $t ms",
                            s1,
                            s2
                        )

                        val inGroupWindow = t in group.startMs..group.endMs
                        if (!inGroupWindow) {
                            // Invariant 5: nothing visible outside its group window
                            assertFalse(
                                "${template.id} ($scenarioName) visible outside group at $t ms",
                                s1.isGroupVisible || s1.wordStates.any { it.visible || it.alpha > 0f || it.animProgress > 0f || it.isActive }
                            )
                            continue
                        }

                        // Invariant 2: active index never decreases and never exceeds spoken order
                        assertTrue(
                            "${template.id} ($scenarioName) activeIndex decreased from $lastActiveIdx to ${s1.activeWordIndex} at $t ms",
                            s1.activeWordIndex >= lastActiveIdx
                        )
                        lastActiveIdx = s1.activeWordIndex
                        if (s1.activeWordIndex >= 0) {
                            val activeState = s1.wordStates[s1.activeWordIndex]
                            assertTrue(
                                "${template.id} ($scenarioName) active word started after $t ms",
                                activeState.effectiveStartMs <= t
                            )
                            for (j in (s1.activeWordIndex + 1) until s1.wordStates.size) {
                                assertTrue(
                                    "${template.id} ($scenarioName) skipped word $j already started at $t ms",
                                    s1.wordStates[j].effectiveStartMs > t
                                )
                            }
                        }

                        // Invariant 4: single-word templates show exactly one word at any time inside their group
                        if (isSingleWord) {
                            val visibleCount = s1.wordStates.count { it.visible }
                            assertEquals(
                                "${template.id} ($scenarioName) must show exactly 1 word at $t ms",
                                1,
                                visibleCount
                            )
                        } else {
                            // Invariant 1: word k+1 never becomes visible before word k
                            for (k in 0 until s1.wordStates.lastIndex) {
                                assertFalse(
                                    "${template.id} ($scenarioName) word ${k + 1} visible before word $k at $t ms",
                                    s1.wordStates[k + 1].visible && !s1.wordStates[k].visible
                                )
                            }
                        }

                        // Invariant 3: no animation progress (and no visibility for WORD_BY_WORD/SINGLE_WORD) before word start
                        for (k in s1.wordStates.indices) {
                            val ws = s1.wordStates[k]
                            if (t < ws.effectiveStartMs) {
                                assertEquals(
                                    "${template.id} ($scenarioName) word $k animProgress > 0 before start at $t ms",
                                    0f,
                                    ws.animProgress,
                                    0.0001f
                                )
                                if (template.wordReveal == WordRevealMode.WORD_BY_WORD || isSingleWord) {
                                    assertFalse(
                                        "${template.id} ($scenarioName) word $k visible before start at $t ms",
                                        ws.visible
                                    )
                                    assertEquals(0f, ws.alpha, 0.0001f)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    fun activeWord_neverJumpsToLastDuringGaps_andNoneActiveBeforeFirstWord() {
        val words = listOf(
            Word("One", 200L, 350L),
            Word("two", 600L, 750L),
            Word("three", 1000L, 1200L)
        )
        val group = CaptionGroup(words = words, startMs = 140L, endMs = 1350L)
        val tpl = BuiltInTemplates.CREATOR_CLEAN

        // Before first word starts -> -1 (no word active)
        val beforeFirst = CaptionTimeline.wordStatesAt(group, tpl, null, 160L)
        assertEquals(-1, beforeFirst.activeWordIndex)
        assertTrue(beforeFirst.wordStates.none { it.isActive })

        // Gap after word 0 -> keeps word 0 active (does NOT jump to word 2!)
        val gapAfterFirst = CaptionTimeline.wordStatesAt(group, tpl, null, 480L)
        assertEquals(0, gapAfterFirst.activeWordIndex)
        assertTrue(gapAfterFirst.wordStates[0].isActive)
        assertFalse(gapAfterFirst.wordStates[2].isActive)

        // Gap after word 1 -> keeps word 1 active
        val gapAfterSecond = CaptionTimeline.wordStatesAt(group, tpl, null, 900L)
        assertEquals(1, gapAfterSecond.activeWordIndex)

        // After last word ends until group ends -> keeps last word active
        val tailHold = CaptionTimeline.wordStatesAt(group, tpl, null, 1300L)
        assertEquals(2, tailHold.activeWordIndex)
    }

    @Test
    fun popTemplate_overshootsAndSettlesWhileActive_andEasesBackOver120msWhenNextStarts() {
        val words = listOf(
            Word("Boom", 100L, 350L),
            Word("now", 400L, 700L)
        )
        val group = CaptionGroup(words = words, startMs = 40L, endMs = 850L)
        val popTpl = BuiltInTemplates.POP_SCALE

        // After entry & active pop finish (at 280ms), word 0 rests at activePopScale (1.25x)
        val midWord0 = CaptionTimeline.wordStatesAt(group, popTpl, null, 280L)
        assertEquals(0, midWord0.activeWordIndex)
        assertEquals(popTpl.activePopScale, midWord0.wordStates[0].scale, 0.01f)
        assertFalse(midWord0.wordStates[1].visible)

        // At 400ms (next word starts), word 0 starts easing back from activePopScale
        val nextStart = CaptionTimeline.wordStatesAt(group, popTpl, null, 400L)
        assertEquals(1, nextStart.activeWordIndex)
        assertEquals(popTpl.activePopScale, nextStart.wordStates[0].scale, 0.01f)
        assertTrue(nextStart.wordStates[1].visible)

        // Midway at 460ms (60ms into 120ms ease-back), word 0 is strictly between 1.0f and activePopScale
        val midEaseBack = CaptionTimeline.wordStatesAt(group, popTpl, null, 460L)
        assertTrue(midEaseBack.wordStates[0].scale in 1.005f..(popTpl.activePopScale - 0.005f))

        // At 525ms (after 120ms ease-back), word 0 is back at 1.0f
        val settled = CaptionTimeline.wordStatesAt(group, popTpl, null, 525L)
        assertEquals(1.0f, settled.wordStates[0].scale, 0.005f)
    }

    @Test
    fun stackedKeyWord_popsAtOwnStartMs_notGroupStartMs_andConnectingWordsStayStatic() {
        val words = listOf(
            Word("the", 200L, 350L, style = WordStyle(isKey = false)),
            Word("SECRET", 600L, 1000L, style = WordStyle(isKey = true))
        )
        val group = CaptionGroup(words = words, startMs = 140L, endMs = 1150L)
        val tpl = BuiltInTemplates.STACKED_KEY_WORD

        // At 250ms (inside group, well past group.startMs=140, BEFORE key word start=600ms):
        // Key word must NOT have started its pop yet!
        val beforeKey = CaptionTimeline.wordStatesAt(group, tpl, null, 250L)
        assertEquals(0f, beforeKey.wordStates[1].animProgress, 0.001f)
        assertEquals(tpl.entryStartScale, beforeKey.wordStates[1].scale, 0.001f)
        assertEquals(1.0f, beforeKey.wordStates[0].scale, 0.001f)

        // Midway through key word pop (675ms = 600 + 75ms out of 150ms)
        val midKeyPop = CaptionTimeline.wordStatesAt(group, tpl, null, 675L)
        assertTrue(midKeyPop.wordStates[1].animProgress > 0.5f && midKeyPop.wordStates[1].animProgress < 1f)
        assertTrue(midKeyPop.wordStates[1].scale > tpl.entryStartScale && midKeyPop.wordStates[1].scale < 1.0f)
        // Connecting word stays static
        assertEquals(1.0f, midKeyPop.wordStates[0].scale, 0.001f)
        assertEquals(0f, midKeyPop.wordStates[0].animProgress, 0.001f)

        // Finished pop (760ms = 600 + 160ms)
        val donePop = CaptionTimeline.wordStatesAt(group, tpl, null, 760L)
        assertEquals(1.0f, donePop.wordStates[1].animProgress, 0.001f)
        assertEquals(1.0f, donePop.wordStates[1].scale, 0.001f)
    }

    @Test
    fun wipeWordEntry_wipesLeftToRightPerWordOver120ms() {
        val wipeTemplate = BuiltInTemplates.CALM_SINGLE_WORD.copy(
            wordEntry = WordEntryAnimation.WIPE
        )
        val words = listOf(Word("BOLD", 300L, 700L))
        val groups = CaptionGrouper.group(words, wipeTemplate)
        assertEquals(1, groups.size)
        val g = groups[0]
        assertEquals(300L, g.startMs)

        val at0 = CaptionTimeline.wordStatesAt(g, wipeTemplate, null, 300L)
        assertTrue(at0.wordStates[0].visible)
        assertEquals(0f, at0.wordStates[0].wipeFraction, 0.01f)

        val atMid = CaptionTimeline.wordStatesAt(g, wipeTemplate, null, 360L)
        assertTrue(atMid.wordStates[0].wipeFraction in 0.45f..0.95f)

        val atDone = CaptionTimeline.wordStatesAt(g, wipeTemplate, null, 425L)
        assertEquals(1.0f, atDone.wordStates[0].wipeFraction, 0.01f)
    }

    @Test
    fun perWordStyleEntryAnimationAndSpeed_areHonoredAtWordStart() {
        val fastWord = Word(
            text = "ShakeFast",
            startMs = 500L,
            endMs = 900L,
            style = WordStyle(entryAnimation = EntryAnimation.SHAKE, animationSpeed = AnimationSpeed.FAST)
        )
        val group = CaptionGroup(words = listOf(fastWord), startMs = 440L, endMs = 1050L)
        val tpl = BuiltInTemplates.CLASSIC_SUBTITLE

        // Before word start: zero animation progress and zero shake offset
        val before = CaptionTimeline.wordStatesAt(group, tpl, null, 480L)
        assertEquals(0f, before.wordStates[0].animProgress, 0.001f)
        assertEquals(0f, before.wordStates[0].translateX, 0.0001f)

        // At 530ms (during SHAKE): non-zero animProgress and offset
        val mid = CaptionTimeline.wordStatesAt(group, tpl, null, 520L)
        assertTrue(mid.wordStates[0].animProgress > 0f && mid.wordStates[0].animProgress < 1f)
        assertTrue(kotlin.math.abs(mid.wordStates[0].translateX) > 0.0001f)

        // Completed after ~132ms (220 * 0.6)
        val done = CaptionTimeline.wordStatesAt(group, tpl, null, 640L)
        assertEquals(1.0f, done.wordStates[0].animProgress, 0.01f)
        assertEquals(0f, done.wordStates[0].translateX, 0.0001f)
    }

    @Test
    fun syncMs_isAppliedStrictlyOnce() {
        val words = listOf(
            Word("Hello", 400L, 650L),
            Word("world", 700L, 950L)
        )
        val groups = CaptionGrouper.group(
            words = words,
            template = BuiltInTemplates.POP,
            syncMs = 150L
        )
        assertEquals(1, groups.size)
        val g = groups[0]
        assertEquals(150L, g.syncMs)
        // Word 0 raw start 400 + 150 = 550ms (must NOT be double shifted to 700ms!)
        val stateAt540 = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.POP, CaptionStyleOverrides(syncMs = 150L), 540L)
        assertFalse(stateAt540.wordStates[0].visible)

        val stateAt555 = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.POP, CaptionStyleOverrides(syncMs = 150L), 555L)
        assertTrue(stateAt555.wordStates[0].visible)
        assertEquals(550L, stateAt555.wordStates[0].effectiveStartMs)
        assertEquals(850L, stateAt555.wordStates[1].effectiveStartMs)
    }

    @Test
    fun captionTimingChecker_reportsEmptyWithoutFakeData_andPassesRealWords() {
        val emptyCheck = CaptionTimingChecker.checkWords(
            clipTitle = "Empty Clip",
            words = emptyList(),
            template = BuiltInTemplates.POP
        )
        assertFalse(emptyCheck.hasTranscript)
        assertEquals(0, emptyCheck.wordCount)

        for (tpl in BuiltInTemplates.TEMPLATES) {
            val check = CaptionTimingChecker.checkWords(
                clipTitle = "Real Clip",
                words = fiveWordsWithGaps(),
                template = tpl
            )
            assertTrue(check.hasTranscript)
            assertTrue(
                "Template ${tpl.id} reported violations: ${check.violations}",
                check.violations.isEmpty()
            )
        }
    }

    @Test
    fun typewriterTemplate_revealsCharactersLeftToRightDeterministically_andCatalogHas31Templates() {
        assertEquals(31, BuiltInTemplates.TEMPLATES.size)
        assertTrue(BuiltInTemplates.TEMPLATES.any { it.id == "typewriter" })

        val words = listOf(
            Word("Hello", 100L, 400L),
            Word("world", 450L, 850L)
        )
        val groups = CaptionGrouper.group(words, BuiltInTemplates.TYPEWRITER)
        assertEquals(1, groups.size)
        val g = groups[0]

        val atStart = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.TYPEWRITER, null, 100L)
        assertTrue(atStart.wordStates[0].visible)
        assertEquals(1, atStart.wordStates[0].visibleCharCount)
        assertFalse(atStart.wordStates[1].visible)

        val atSecondWordMid = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.TYPEWRITER, null, 650L)
        assertTrue(atSecondWordMid.wordStates[0].visible)
        assertEquals(5, atSecondWordMid.wordStates[0].visibleCharCount)
        assertTrue(atSecondWordMid.wordStates[1].visible)
        assertTrue(atSecondWordMid.wordStates[1].visibleCharCount in 1..4)

        val atEnd = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.TYPEWRITER, null, 850L)
        assertEquals(5, atEnd.wordStates[1].visibleCharCount)

        val afterEnd = CaptionTimeline.wordStatesAt(g, BuiltInTemplates.TYPEWRITER, null, g.endMs + 20L)
        assertFalse(afterEnd.isGroupVisible)
    }
}
