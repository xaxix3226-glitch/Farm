package com.example

import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.RawGeminiMoment
import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FindClipsAnalyzerUnitTest {

    @Test
    fun planTranscriptChunks_splitsOver30MinutesInto20MinWith2MinOverlap() {
        val thirtyMinMs = 30L * 60L * 1000L
        val fiftyMinMs = 50L * 60L * 1000L
        val shortWords = listOf(
            Word("Start", 5_000L, 5_500L),
            Word("Mid", 900_000L, 900_600L),
            Word("End30", 1_795_000L, 1_795_500L)
        )
        val longWords = listOf(
            Word("Start", 5_000L, 5_500L),
            Word("Mid", 1_100_000L, 1_100_600L),
            Word("End50", 2_950_000L, 2_950_500L)
        )

        // Exactly 30 minutes stays in 1 chunk
        val atThreshold = FindClipsMomentAnalyzer.planTranscriptChunks(shortWords, thirtyMinMs)
        assertEquals(1, atThreshold.size)
        assertEquals(0L, atThreshold[0].startMs)
        assertEquals(thirtyMinMs, atThreshold[0].endMs)

        // 50 minutes splits into 20-min windows stepping by 18-min (2-min overlap)
        val longChunks = FindClipsMomentAnalyzer.planTranscriptChunks(longWords, fiftyMinMs)
        assertEquals(3, longChunks.size)
        assertEquals(0L, longChunks[0].startMs)
        assertEquals(20L * 60L * 1000L, longChunks[0].endMs)
        assertEquals(18L * 60L * 1000L, longChunks[1].startMs)
        assertEquals(38L * 60L * 1000L, longChunks[1].endMs)
        assertEquals(36L * 60L * 1000L, longChunks[2].startMs)
        assertEquals(fiftyMinMs, longChunks[2].endMs)
    }

    @Test
    fun finalizeMoments_dedupsOverlapsKeepsHigherScoreAndOffsetsWords() {
        val totalMs = 50L * 60L * 1000L
        val words = listOf(
            Word("Intro", 1_090_000L, 1_090_500L),
            Word("hook", 1_091_000L, 1_091_400L),
            Word("point", 1_150_000L, 1_150_700L),
            Word("Second", 2_100_000L, 2_100_500L),
            Word("clip", 2_135_000L, 2_135_600L)
        )

        val raw = listOf(
            RawGeminiMoment(startMs = 1_090_000L, endMs = 1_152_000L, score = 72, hookIdeas = listOf("Weak", "Weak alt", "Weak 3"), reason = "r1"),
            RawGeminiMoment(startMs = 1_090_200L, endMs = 1_152_500L, score = 94, hookIdeas = listOf("Best hook", "Second angle", "Third angle"), reason = "r2"),
            RawGeminiMoment(startMs = 2_100_000L, endMs = 2_140_000L, score = 85, hookIdeas = listOf("Second clip", "Alt 2", "Alt 3"), reason = "r3")
        )

        val candidates = FindClipsMomentAnalyzer.finalizeMoments(
            rawMoments = raw,
            allWords = words,
            videoUri = "content://video/test",
            totalDurationMs = totalMs,
            targetClipCount = 5
        )

        assertEquals(2, candidates.size)
        assertEquals(94, candidates[0].score)
        assertEquals("Best hook", candidates[0].chosenHook)
        assertEquals(85, candidates[1].score)
        assertEquals("Second clip", candidates[1].chosenHook)
        assertTrue(candidates[0].words.isNotEmpty())
        assertTrue(candidates[0].words.all { it.startMs >= 0L && it.endMs > it.startMs && !it.outsideClip })
    }

    @Test
    fun computeOverallPercent_scalesMonotonicallyAcrossAll4Steps() {
        val p1 = FindClipsRepository.computeOverallPercent(FindClipsStep.READING_AUDIO, 50)
        val p2 = FindClipsRepository.computeOverallPercent(FindClipsStep.TRANSCRIBING, 50)
        val p3 = FindClipsRepository.computeOverallPercent(FindClipsStep.ASKING_GEMINI, 50)
        val p4 = FindClipsRepository.computeOverallPercent(FindClipsStep.PICKING_MOMENTS, 100)

        assertTrue(p1 in 1..20)
        assertTrue(p2 in 21..70)
        assertTrue(p3 in 71..92)
        assertEquals(100, p4)
    }

    @Test
    fun resolveTargetClipCount_respectsExplicitAndAutoOptions() {
        assertEquals(5, FindClipsMomentAnalyzer.resolveTargetClipCount(ClipCountOption.FIVE, 600_000L))
        assertEquals(10, FindClipsMomentAnalyzer.resolveTargetClipCount(ClipCountOption.TEN, 600_000L))
        assertEquals(3, FindClipsMomentAnalyzer.resolveTargetClipCount(ClipCountOption.AUTO, 3L * 60_000L))
        assertEquals(12, FindClipsMomentAnalyzer.resolveTargetClipCount(ClipCountOption.AUTO, 45L * 60_000L))
    }

    @Test
    fun finalizeMoments_sortsBestFirstAndPreserves3HookIdeas() {
        val words = listOf(
            Word("A", 1_000L, 1_500L),
            Word("B", 20_000L, 20_500L),
            Word("C", 40_000L, 40_500L),
            Word("D", 70_000L, 70_500L)
        )
        val raw = listOf(
            RawGeminiMoment(startMs = 1_000L, endMs = 22_000L, score = 68, hookIdeas = listOf("Hook A1", "Hook A2", "Hook A3"), reason = "Early"),
            RawGeminiMoment(startMs = 40_000L, endMs = 72_000L, score = 96, hookIdeas = listOf("Hook B1", "Hook B2", "Hook B3"), reason = "Peak")
        )
        val candidates = FindClipsMomentAnalyzer.finalizeMoments(
            rawMoments = raw,
            allWords = words,
            videoUri = "content://video/test",
            totalDurationMs = 90_000L,
            targetClipCount = 5
        )
        assertEquals(2, candidates.size)
        assertEquals(96, candidates[0].score)
        assertEquals(listOf("Hook B1", "Hook B2", "Hook B3"), candidates[0].resolvedHookIdeas())
        assertEquals(68, candidates[1].score)
    }

    @Test
    fun parseMomentsJson_rejectsMalformedJsonWithoutFabricatingClips() {
        val threw = try {
            FindClipsMomentAnalyzer.parseMomentsResponse("not valid json from server", 0L, 60_000L)
            false
        } catch (_: com.example.domain.caption.MalformedGeminiJsonException) {
            true
        }
        assertTrue("Expected failure on malformed JSON", threw)
    }
}
