package com.example.util

import com.example.domain.WhisperProvider
import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptPdfExporterTest {

    @Test
    fun formatTimestamp_usesMmSsUnderOneHourAndHMmSsOverOneHour_andMatchesCutParser() {
        assertEquals("00:05", TranscriptPdfExporter.formatTimestamp(5_000L))
        assertEquals("12:34", TranscriptPdfExporter.formatTimestamp(754_000L))
        assertEquals("59:59", TranscriptPdfExporter.formatTimestamp(3_599_000L))
        assertEquals("1:00:00", TranscriptPdfExporter.formatTimestamp(3_600_000L))
        assertEquals("1:02:10", TranscriptPdfExporter.formatTimestamp(3_730_000L))

        val t1 = TranscriptPdfExporter.formatTimestamp(754_000L)
        val t2 = TranscriptPdfExporter.formatTimestamp(3_730_000L)
        val parsed = PasteClipRangesParser.parse("$t1-$t2", 4_000_000L)
        assertTrue("Expected no parser errors, got ${parsed.errors}", parsed.errors.isEmpty())
        assertEquals(1, parsed.ranges.size)
        assertEquals(754_000L, parsed.ranges[0].startMs)
        assertEquals(3_730_000L, parsed.ranges[0].endMs)
    }

    @Test
    fun buildPhraseLines_breaksOnPauseSentenceEndAnd20Words_andKeepsAccents() {
        val words = mutableListOf(
            Word("Café", 0L, 400L),
            Word("crème", 500L, 900L),          // gap 100ms -> same phrase
            Word("brûlée.", 1_000L, 1_400L),    // sentence end -> flush
            Word("Voici", 1_500L, 1_800L),
            Word("l'été", 1_900L, 2_200L),
            Word("être", 2_800L, 3_100L),       // gap 600ms > 500ms -> new phrase
            Word("Noël", 3_200L, 3_500L),
            Word("naïf", 3_600L, 3_900L),
            Word("hôtel!", 4_000L, 4_300L)      // sentence end -> flush
        )
        // Add 25 words without punctuation or >0.5s pauses to test 20-word cap
        for (i in 0 until 25) {
            val s = 5_000L + i * 300L
            words.add(Word("mot$i", s, s + 250L))
        }

        val lines = TranscriptPdfExporter.buildPhraseLines(words)
        assertEquals(5, lines.size)
        assertEquals("[00:00] Café crème brûlée.", lines[0])
        assertEquals("[00:01] Voici l'été", lines[1])
        assertEquals("[00:02] être Noël naïf hôtel!", lines[2])
        assertTrue(lines[3].startsWith("[00:05] mot0 "))
        assertEquals(20, lines[3].substringAfter("] ").split(" ").size)
        assertTrue(lines[4].startsWith("[00:11] mot20 "))
        assertEquals(5, lines[4].substringAfter("] ").split(" ").size)
    }

    @Test
    fun splitIntoPageParts_andFileNames_splitAt80Pages() {
        val fakePages = (1..161).map { "Page $it" }
        val parts = TranscriptPdfExporter.splitIntoPageParts(fakePages, maxPagesPerPart = 80)
        assertEquals(3, parts.size)
        assertEquals(80, parts[0].size)
        assertEquals(80, parts[1].size)
        assertEquals(1, parts[2].size)

        assertEquals(
            "My Podcast Ep 1 transcript.pdf",
            TranscriptPdfExporter.buildPdfFileName("My Podcast Ep 1.mp4", partNumber = 1, totalParts = 1)
        )
        assertEquals(
            "My_Podcast transcript part 1.pdf",
            TranscriptPdfExporter.buildPdfFileName("My:Podcast.mkv", partNumber = 1, totalParts = 3)
        )
        assertEquals(
            "My_Podcast transcript part 3.pdf",
            TranscriptPdfExporter.buildPdfFileName("My:Podcast.mkv", partNumber = 3, totalParts = 3)
        )
    }

    @Test
    fun planTimeWindows_oneHourVideo_uses30sWindowsWith2sOverlapAndNoDrift() {
        val oneHourMs = 60L * 60L * 1000L
        val windows = WhisperProvider.planTimeWindows(
            startMs = 0L,
            endMs = oneHourMs,
            chunkSeconds = 30,
            overlapSeconds = 2
        )
        assertTrue("Expected > 120 windows for 1 hour", windows.size >= 128)
        assertEquals(0L, windows.first().startMs)
        assertEquals(30_000L, windows.first().endMs)
        assertEquals(28_000L, windows[1].startMs)
        assertEquals(58_000L, windows[1].endMs)
        assertEquals(oneHourMs, windows.last().endMs)

        for (i in 1 until windows.size) {
            assertEquals("Step must be exactly 28s with zero drift", windows[i - 1].startMs + 28_000L, windows[i].startMs)
            assertTrue("Adjacent windows must overlap or finish cleanly", windows[i - 1].endMs - windows[i].startMs == 2_000L)
        }
    }

    @Test
    fun estimateRemainingMsAndFormatEta_workReasonably() {
        assertNull(TranscriptPdfExporter.estimateRemainingMs(elapsedMs = 500L, progressFraction = 0.2f))
        assertNull(TranscriptPdfExporter.estimateRemainingMs(elapsedMs = 5_000L, progressFraction = 0.01f))
        val remaining = TranscriptPdfExporter.estimateRemainingMs(elapsedMs = 30_000L, progressFraction = 0.25f)
        assertNotNull(remaining)
        assertEquals(90_000L, remaining!!)
        assertEquals("About 1m 30s left", TranscriptPdfExporter.formatEta(remaining))
        assertEquals("About 45s left", TranscriptPdfExporter.formatEta(45_000L))
    }
}
