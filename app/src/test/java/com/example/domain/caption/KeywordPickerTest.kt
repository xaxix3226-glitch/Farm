package com.example.domain.caption

import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeywordPickerTest {

    private fun makeGroup(vararg words: Word): CaptionGroup {
        val wordList = words.toList()
        return CaptionGroup(
            words = wordList,
            startMs = wordList.firstOrNull()?.startMs ?: 0L,
            endMs = wordList.lastOrNull()?.endMs ?: 1000L
        )
    }

    @Test
    fun testStopwordsAndShortWordsFiltered() {
        val words = listOf(
            Word("The", 0L, 200L),
            Word("and", 210L, 400L),
            Word("cat", 410L, 600L), // 3 letters, filtered
            Word("jumped", 610L, 1000L) // 6 letters, valid
        )
        val group = makeGroup(*words.toTypedArray())
        val pickedIndices = RuleBasedKeywordPicker.pick(listOf(group), words)

        // Only "jumped" (index 3) should be a candidate
        assertEquals(1, pickedIndices.size)
        assertTrue(pickedIndices.contains(3))
    }

    @Test
    fun testNumbersPercentagesAndCurrenciesAlwaysPicked() {
        val words = listOf(
            Word("I", 0L, 100L),
            Word("made", 110L, 300L),
            Word("$500", 310L, 600L), // Currency
            Word("in", 610L, 700L),
            Word("three", 710L, 900L),
            Word("hours", 910L, 1200L)
        )
        val group = makeGroup(*words.toTypedArray())
        val pickedIndices = RuleBasedKeywordPicker.pick(listOf(group), words)

        // "$500" at index 2 must be picked
        assertTrue("$500 must be picked", pickedIndices.contains(2))
    }

    @Test
    fun testEmphasisWordsPreferred() {
        val words = listOf(
            Word("This", 0L, 200L),
            Word("is", 210L, 400L),
            Word("the", 410L, 500L),
            Word("secret", 510L, 900L), // Emphasis word!
            Word("formula", 910L, 1300L)
        )
        val group = makeGroup(*words.toTypedArray())
        val pickedIndices = RuleBasedKeywordPicker.pick(listOf(group), words)

        // In 5 words, maxKeywords is 2, secret (index 3) must be picked
        assertTrue("Emphasis word 'secret' must be picked", pickedIndices.contains(3))
    }

    @Test
    fun testMaxKeywordsConstraintAndNoAdjacent() {
        // Group with <= 4 words gets at most 1 keyword
        val shortWords = listOf(
            Word("Discover", 0L, 300L),
            Word("golden", 310L, 600L),
            Word("secret", 610L, 900L)
        )
        val shortGroup = makeGroup(*shortWords.toTypedArray())
        val shortPicked = RuleBasedKeywordPicker.pick(listOf(shortGroup), shortWords)
        assertEquals("Groups with <= 4 words pick at most 1 keyword", 1, shortPicked.size)

        // Group with > 4 words picks at most 2 keywords, never adjacent
        val longWords = listOf(
            Word("Discover", 0L, 300L),
            Word("incredible", 310L, 600L),
            Word("golden", 610L, 900L),
            Word("hidden", 910L, 1200L),
            Word("treasures", 1210L, 1600L)
        )
        val longGroup = makeGroup(*longWords.toTypedArray())
        val longPicked = RuleBasedKeywordPicker.pick(listOf(longGroup), longWords)

        assertTrue("At most 2 keywords", longPicked.size <= 2)
        if (longPicked.size == 2) {
            val list = longPicked.toList()
            val diff = Math.abs(list[0] - list[1])
            assertTrue("Never two adjacent keywords", diff > 1)
        }
    }

    @Test
    fun testUserOverrideHonored() {
        val words = listOf(
            Word("normal", 0L, 300L, style = WordStyle(isKey = true)), // Force pick
            Word("secret", 310L, 600L, style = WordStyle(isKey = false)), // Force NOT pick
            Word("regular", 610L, 900L)
        )
        val group = makeGroup(*words.toTypedArray())
        val picked = RuleBasedKeywordPicker.pick(listOf(group), words)

        assertTrue("User-forced keyword must be picked", picked.contains(0))
        assertFalse("User-disabled keyword must not be picked", picked.contains(1))
    }
}
