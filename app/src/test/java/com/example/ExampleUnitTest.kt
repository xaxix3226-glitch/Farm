package com.example

import com.example.domain.model.Word
import com.example.domain.transcription.WordCleaner
import org.junit.Assert.*
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun wordCleaner_stripsSpecialTokens() {
        val raw = listOf(
            Word("[BLANK_AUDIO]", 0L, 500L),
            Word("Hello", 550L, 850L),
            Word("[MUSIC]", 900L, 1200L),
            Word("world", 1250L, 1600L),
            Word("<|transcribe|>", 1650L, 1800L)
        )
        val cleaned = WordCleaner.cleanWords(raw)
        assertEquals(2, cleaned.size)
        assertEquals("Hello", cleaned[0].text)
        assertEquals("world", cleaned[1].text)
    }

    @Test
    fun wordCleaner_attachesPunctuationToPrecedingWord() {
        val raw = listOf(
            Word("Welcome", 100L, 400L),
            Word("back", 450L, 700L),
            Word(".", 700L, 750L),
            Word("Today", 900L, 1200L),
            Word("!", 1200L, 1250L)
        )
        val cleaned = WordCleaner.cleanWords(raw)
        assertEquals(3, cleaned.size)
        assertEquals("Welcome", cleaned[0].text)
        assertEquals("back.", cleaned[1].text)
        assertEquals("Today!", cleaned[2].text)
    }

    @Test
    fun wordCleaner_enforcesMonotonicNonOverlappingTimings() {
        val raw = listOf(
            Word("WordOne", 100L, 500L),
            Word("WordTwo", 400L, 600L), // overlaps with WordOne
            Word("WordThree", 550L, 700L) // overlaps with WordTwo
        )
        val cleaned = WordCleaner.cleanWords(raw)
        assertEquals(3, cleaned.size)
        assertTrue(cleaned[0].endMs <= cleaned[1].startMs)
        assertTrue(cleaned[1].endMs <= cleaned[2].startMs)
        for (w in cleaned) {
            assertTrue(w.endMs > w.startMs)
        }
    }
}

