package com.example.domain.caption

import com.example.domain.model.CaptionTemplate
import com.example.domain.model.ManualBreaks
import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionGrouperTest {

    private val defaultTemplate = BuiltInTemplates.CREATOR_CLEAN

    @Test
    fun testHardBreakAtSentencePunctuation() {
        val words = listOf(
            Word("Hello", 0L, 200L),
            Word("world.", 210L, 500L),
            Word("How", 520L, 700L),
            Word("are", 710L, 900L),
            Word("you", 910L, 1100L)
        )

        val groups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 0)
        // Group 1 should end at "world."
        assertEquals(2, groups.size)
        assertEquals("Hello world.", groups[0].text)
        assertEquals("How are you", groups[1].text)
    }

    @Test
    fun testHardBreakAtPausesOf300MsOrMore() {
        val words = listOf(
            Word("First", 0L, 300L),
            Word("thought", 310L, 600L),
            Word("second", 1000L, 1300L), // 400 ms pause before this word
            Word("thought", 1310L, 1600L)
        )

        val groups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 0)
        assertEquals(2, groups.size)
        assertEquals("First thought", groups[0].text)
        assertEquals("second thought", groups[1].text)
    }

    @Test
    fun testWeakWordAvoidanceAtGroupEnd() {
        // "This is a great big test"
        // Without weak-word rule, 3 words might be "This is a". But "a" is a weak word!
        val words = listOf(
            Word("This", 0L, 200L),
            Word("is", 210L, 400L),
            Word("a", 410L, 500L),
            Word("game", 510L, 800L),
            Word("changer", 810L, 1200L)
        )

        val template = defaultTemplate.copy(maxWords = 3)
        val groups = CaptionGrouper.group(words, template, ManualBreaks(), syncMs = 0)
        
        // Ensure no group ends with weak word 'a'
        for (g in groups) {
            val lastWord = g.words.last().text.trim().lowercase()
            assertFalse("Group ended on weak word '$lastWord'", CaptionGrouper.isWeakWord(lastWord))
        }
    }

    @Test
    fun testTimingCalculation() {
        val words = listOf(
            Word("Start", 100L, 300L),
            Word("End", 310L, 600L)
        )

        val groups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 0)
        assertEquals(1, groups.size)
        val group = groups[0]
        
        // Starts 60 ms before first word (100 - 60 = 40)
        assertEquals(40L, group.startMs)
        // Ends at last word end (600) + 150 ms = 750 ms (and >= startMs + 400 ms = 440 ms)
        assertEquals(750L, group.endMs)
    }

    @Test
    fun testSyncMsShift() {
        val words = listOf(
            Word("Hello", 500L, 700L),
            Word("there", 710L, 900L)
        )

        val normalGroups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 0)
        val shiftedGroups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 50)

        assertEquals(normalGroups[0].startMs + 50L, shiftedGroups[0].startMs)
        assertEquals(normalGroups[0].endMs + 50L, shiftedGroups[0].endMs)
    }

    @Test
    fun testManualBreaksOverride() {
        val words = listOf(
            Word("One", 0L, 200L),
            Word("two", 210L, 400L),
            Word("three", 410L, 600L),
            Word("four", 610L, 800L)
        )

        // Force a break at index 2 ("three")
        val manualBreaks = ManualBreaks(forcedBreaks = setOf(2))
        val groups = CaptionGrouper.group(words, defaultTemplate, manualBreaks, syncMs = 0)

        assertEquals(2, groups.size)
        assertEquals("One two", groups[0].text)
        assertEquals("three four", groups[1].text)
    }

    @Test
    fun testManualJoinsOverride() {
        val words = listOf(
            Word("Stop.", 0L, 200L), // Has punctuation, normally breaks
            Word("Continue", 220L, 500L)
        )

        // Force join at index 1 ("Continue")
        val manualBreaks = ManualBreaks(forcedJoins = setOf(1))
        val groups = CaptionGrouper.group(words, defaultTemplate, manualBreaks, syncMs = 0)

        assertEquals(1, groups.size)
        assertEquals("Stop. Continue", groups[0].text)
    }

    @Test
    fun testActiveGroupFinding() {
        val words = listOf(
            Word("First", 100L, 400L),
            Word("Second", 1000L, 1400L)
        )
        val groups = CaptionGrouper.group(words, defaultTemplate, ManualBreaks(), syncMs = 0)

        val g1 = CaptionGrouper.findActiveGroup(groups, 200L)
        val g2 = CaptionGrouper.findActiveGroup(groups, 1100L)
        val gNone = CaptionGrouper.findActiveGroup(groups, 700L)

        assertEquals("First", g1?.text)
        assertEquals("Second", g2?.text)
        assertEquals(null, gNone)
    }

    @Test
    fun testSingleWordGrouping_oneWordPerGroup() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        val words = listOf(
            Word("This", 0L, 300L),
            Word("really", 350L, 550L),
            Word("stays", 580L, 780L),
            Word("great", 820L, 1050L),
            Word("moment", 1100L, 1400L)
        )

        val groups = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)

        assertEquals(5, groups.size)
        assertEquals(listOf("This", "really", "stays", "great", "moment"), groups.map { it.text })
        assertTrue(groups.all { it.words.size == 1 })
    }

    @Test
    fun testSingleWordGrouping_fastSpeechMergesConsecutiveShortWordsAndMeetsMinDisplay() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        val words = listOf(
            Word("This", 0L, 300L),
            Word("is", 320L, 420L),   // 100ms < 150ms
            Word("a", 430L, 520L),    // 90ms < 150ms
            Word("great", 600L, 950L),
            Word("moment", 1000L, 1400L)
        )

        val groups = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)

        assertEquals(4, groups.size)
        assertEquals(listOf("This", "is a", "great", "moment"), groups.map { it.text })
        groups.forEach { g ->
            assertTrue("Expected min display >= 150ms for '${g.text}'", (g.endMs - g.startMs) >= 150L)
        }
        for (i in 0 until groups.lastIndex) {
            assertTrue(groups[i].endMs < groups[i + 1].startMs)
        }
    }

    @Test
    fun testSingleWordGrouping_timingAndNonOverlap() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        val words = listOf(
            Word("First", 100L, 200L),
            Word("Second", 500L, 850L)
        )

        val groups = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)

        assertEquals(2, groups.size)
        // Starts at the word's own start time so word is never visible before its start
        assertEquals(100L, groups[0].startMs)
        assertEquals(500L, groups[1].startMs)
        assertTrue(groups[0].endMs < groups[1].startMs)
        assertTrue((groups[0].endMs - groups[0].startMs) >= 150L)
    }

    @Test
    fun testSingleWordGrouping_syncMs() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        val words = listOf(
            Word("Direct", 200L, 600L)
        )

        val g0 = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)[0]
        val g50 = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 50)[0]

        assertEquals(g0.startMs + 50L, g50.startMs)
        assertEquals(g0.endMs + 50L, g50.endMs)
        assertEquals(50L, g50.syncMs)
    }
}
