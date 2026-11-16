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
    fun testSingleWordGrouping_mergesWeakAndTinyWordsIntoNext() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        // "This is a great test"
        // "is" and "a" are weak / under 3 letters, so they should merge into "great"
        val words = listOf(
            Word("This", 0L, 300L),
            Word("is", 350L, 450L),
            Word("a", 460L, 550L),
            Word("great", 600L, 950L),
            Word("moment", 1000L, 1400L)
        )

        val groups = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)
        
        // Group 1: "This"
        // Group 2: "is a great" (tiny/weak words merged forward)
        // Group 3: "moment"
        assertEquals(3, groups.size)
        assertEquals("This", groups[0].text)
        assertEquals("is a great", groups[1].text)
        assertEquals("moment", groups[2].text)
    }

    @Test
    fun testSingleWordGrouping_timingAndMinimumDuration() {
        val singleWordTemplate = BuiltInTemplates.SINGLE_WORD_CALM

        val words = listOf(
            Word("First", 100L, 200L),  // duration 100ms < 250ms
            Word("Second", 500L, 850L)  // 350ms
        )

        val groups = CaptionGrouper.group(words, singleWordTemplate, ManualBreaks(), syncMs = 0)

        // All groups must stay on screen at least 250 ms
        for (g in groups) {
            val duration = g.endMs - g.startMs
            assertTrue("Group '${g.text}' duration $duration ms must be >= 250 ms", duration >= 250L)
        }

        // Starts 40 ms before first word (100 - 40 = 60 ms)
        assertEquals(60L, groups[0].startMs)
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
    }
}
