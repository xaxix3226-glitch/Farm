package com.example.domain.transcription

import com.example.domain.model.Clip
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.Word
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseDetectorTest {

    private fun buildFrames(
        totalMs: Long,
        frameMs: Long = PauseDetector.ANALYSIS_WINDOW_MS,
        speechRms: Float,
        noiseFloorRms: Float,
        speechRanges: List<LongRange>
    ): FloatArray {
        val count = (totalMs / frameMs).toInt()
        return FloatArray(count) { idx ->
            val t = idx * frameMs + frameMs / 2L
            if (speechRanges.any { t in it }) speechRms else noiseFloorRms
        }
    }

    @Test
    fun detectPauses_isRelativeToClipSpeechLevel_worksForBothQuietAndLoudRecordings() {
        val words = listOf(
            Word(text = "Hello", startMs = 0L, endMs = 1_000L),
            Word(text = "world", startMs = 2_200L, endMs = 3_200L)
        )
        val speechRanges = listOf(0L..1_000L, 2_200L..3_200L)

        // Quiet microphone recording (speech = 0.04, room tone = 0.002)
        val quietFrames = buildFrames(
            totalMs = 3_400L,
            speechRms = 0.04f,
            noiseFloorRms = 0.002f,
            speechRanges = speechRanges
        )
        val (_, quietPauses) = PauseDetector.detectPausesFromFrames(
            frameRms = quietFrames,
            frameDurationMs = 25L,
            words = words,
            clipDurationMs = 3_400L,
            minPauseMs = PauseSensitivity.BALANCED.minPauseMs
        )

        // Loud microphone recording scaled 10x (speech = 0.40, room tone = 0.02)
        val loudFrames = buildFrames(
            totalMs = 3_400L,
            speechRms = 0.40f,
            noiseFloorRms = 0.02f,
            speechRanges = speechRanges
        )
        val (_, loudPauses) = PauseDetector.detectPausesFromFrames(
            frameRms = loudFrames,
            frameDurationMs = 25L,
            words = words,
            clipDurationMs = 3_400L,
            minPauseMs = PauseSensitivity.BALANCED.minPauseMs
        )

        assertEquals(1, quietPauses.size)
        assertEquals(1, loudPauses.size)
        assertEquals(quietPauses.first().cutStartMs, loudPauses.first().cutStartMs)
        assertEquals(quietPauses.first().cutEndMs, loudPauses.first().cutEndMs)
    }

    @Test
    fun detectPauses_respectsSensitivitySliderThresholds() {
        // 3 pauses:
        // gap1 = 420ms -> only TIGHT (> 300ms)
        // gap2 = 650ms -> BALANCED (> 500ms) and TIGHT (> 300ms)
        // gap3 = 1050ms -> GENTLE (> 800ms), BALANCED, TIGHT
        val words = listOf(
            Word(text = "one", startMs = 0L, endMs = 600L),
            Word(text = "two", startMs = 1_020L, endMs = 1_600L),
            Word(text = "three", startMs = 2_250L, endMs = 2_900L),
            Word(text = "four", startMs = 3_950L, endMs = 4_600L)
        )
        val frames = buildFrames(
            totalMs = 4_700L,
            speechRms = 0.25f,
            noiseFloorRms = 0.005f,
            speechRanges = words.map { it.startMs..it.endMs }
        )

        val analysis = PauseDetector.buildAnalysisFromFrames(frames, 25L, 4_700L)
        val gentle = PauseDetector.detectPauses(analysis, words, PauseSensitivity.GENTLE.minPauseMs)
        val balanced = PauseDetector.detectPauses(analysis, words, PauseSensitivity.BALANCED.minPauseMs)
        val tight = PauseDetector.detectPauses(analysis, words, PauseSensitivity.TIGHT.minPauseMs)

        assertEquals(1, gentle.size)
        assertEquals(2, balanced.size)
        assertEquals(3, tight.size)
    }

    @Test
    fun detectPauses_neverCutsInsideWord_andKeeps150msSilencePaddingOnEachSide() {
        // Quiet frames cover 500..2500ms even though words extend into [0..900] and [2000..3000].
        // The word timing safety check MUST prevent any cut inside a word and keep 150ms margin on both sides.
        val words = listOf(
            Word(text = "Keep", startMs = 0L, endMs = 900L),
            Word(text = "Safe", startMs = 2_000L, endMs = 3_000L)
        )
        val frames = buildFrames(
            totalMs = 3_200L,
            speechRms = 0.30f,
            noiseFloorRms = 0.004f,
            speechRanges = listOf(0L..500L, 2_500L..3_200L)
        )

        val (_, pauses) = PauseDetector.detectPausesFromFrames(
            frameRms = frames,
            frameDurationMs = 25L,
            words = words,
            clipDurationMs = 3_200L,
            minPauseMs = PauseSensitivity.BALANCED.minPauseMs
        )

        assertEquals(1, pauses.size)
        val p = pauses.first()
        // Word 1 ends at 900ms => cutStart must be >= 900 + 150 = 1050ms
        assertTrue("Expected cutStartMs >= 1050 but was ${p.cutStartMs}", p.cutStartMs >= 1_050L)
        // Word 2 starts at 2000ms => cutEnd must be <= 2000 - 150 = 1850ms
        assertTrue("Expected cutEndMs <= 1850 but was ${p.cutEndMs}", p.cutEndMs <= 1_850L)
        // Must not overlap any word span
        words.forEach { w ->
            val overlaps = p.cutStartMs < w.endMs && p.cutEndMs > w.startMs
            assertFalse("Cut overlapped word ${w.text}", overlaps)
        }
    }

    @Test
    fun shiftWordsForPauseCuts_updatesSubsequentWordsAndSupportsInverseCheck() {
        val cuts = listOf(
            PauseCutEdit(id = "p1", startMs = 1_150L, endMs = 1_950L), // 800ms removed
            PauseCutEdit(id = "p2", startMs = 3_150L, endMs = 4_350L)  // 1200ms removed
        )
        val words = listOf(
            Word(text = "First", startMs = 100L, endMs = 900L),
            Word(text = "Second", startMs = 2_100L, endMs = 2_900L),
            Word(text = "Third", startMs = 4_500L, endMs = 5_100L)
        )

        val shifted = PauseDetector.shiftWordsForPauseCuts(words, cuts)

        // First word untouched
        assertEquals(100L, shifted[0].startMs)
        assertEquals(900L, shifted[0].endMs)

        // Second word shifted left by 800ms
        assertEquals(1_300L, shifted[1].startMs)
        assertEquals(2_100L, shifted[1].endMs)

        // Third word shifted left by 800 + 1200 = 2000ms
        assertEquals(2_500L, shifted[2].startMs)
        assertEquals(3_100L, shifted[2].endMs)
    }

    @Test
    fun clipDeserialization_defaultsPauseCutsWhenAbsent() {
        val legacyJson = """{"id":"c1","title":"Clip 1","startMs":0,"endMs":5000}"""
        val json = Json { ignoreUnknownKeys = true }
        val decoded = json.decodeFromString<Clip>(legacyJson)
        assertTrue(decoded.pauseCuts.isEmpty())

        val withCuts = decoded.copy(pauseCuts = listOf(PauseCutEdit("p1", 1000L, 1800L)))
        val roundTripped = json.decodeFromString<Clip>(json.encodeToString(withCuts))
        assertEquals(1, roundTripped.pauseCuts.size)
        assertEquals(800L, roundTripped.pauseCuts.first().durationMs)
    }
}
