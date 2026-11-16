package com.example.domain.transcription

import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioTimingRefinerTest {

    @Test
    fun testHallucinationFilter_dropsPhantomPhrases() {
        val phantomWords = listOf(
            Word("Thank", 0L, 200L),
            Word("you", 210L, 400L),
            Word("for", 410L, 600L),
            Word("watching!", 610L, 900L)
        )

        val filtered = AudioTimingRefiner.filterHallucinations(phantomWords)
        assertTrue("Expected phantom words to be filtered out", filtered.isEmpty())
    }

    @Test
    fun testHallucinationFilter_dropsRepetitiveLoops() {
        // Repeated phrase loop: "Please like and subscribe Please like and subscribe Please like and subscribe"
        val repeatedWords = mutableListOf<Word>()
        var t = 0L
        repeat(4) {
            repeatedWords.add(Word("Please", t, t + 200)); t += 210
            repeatedWords.add(Word("like", t, t + 200)); t += 210
            repeatedWords.add(Word("and", t, t + 200)); t += 210
            repeatedWords.add(Word("subscribe", t, t + 300)); t += 310
        }

        val filtered = AudioTimingRefiner.filterHallucinations(repeatedWords)
        assertTrue("Expected repeated loop to be detected and pruned", filtered.size < repeatedWords.size)
    }

    @Test
    fun testHallucinationFilter_keepsLegitimateSpeech() {
        val goodWords = listOf(
            Word("Three", 0L, 200L),
            Word("simple", 210L, 450L),
            Word("tips", 460L, 700L),
            Word("to", 710L, 850L),
            Word("grow", 860L, 1100L),
            Word("faster", 1110L, 1400L)
        )

        val filtered = AudioTimingRefiner.filterHallucinations(goodWords)
        assertEquals(6, filtered.size)
        assertEquals("Three", filtered.first().text)
        assertEquals("faster", filtered.last().text)
    }

    @Test
    fun testTimingRefinement_enforcesMonotonicTimes() {
        // Inverted or overlapping words
        val words = listOf(
            Word("First", 200L, 500L),
            Word("Second", 150L, 400L), // Earlier than first!
            Word("Third", 300L, 600L)
        )

        val refined = AudioTimingRefiner.refineWordTimings(
            words = words,
            pcm = FloatArray(16000), // 1 second of silence
            sampleRate = 16000
        )

        assertEquals(3, refined.size)
        // Verify monotonic strictly ordered
        for (i in 0 until refined.size - 1) {
            assertTrue("Word start must be <= end", refined[i].startMs <= refined[i].endMs)
            assertTrue("Word $i end must be <= word ${i + 1} start", refined[i].endMs <= refined[i + 1].startMs)
        }
    }
}
