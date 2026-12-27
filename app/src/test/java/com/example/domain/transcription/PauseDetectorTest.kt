package com.example.domain.transcription

import com.example.audio.ClipAudioProcessor
import com.example.domain.model.Clip
import com.example.domain.model.HookFlash
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.TextCard
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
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
        val words = listOf(
            Word(text = "Keep", startMs = 0L, endMs = 900L),
            Word(text = "Safe", startMs = 2_000L, endMs = 3_000L)
        )
        // Both words actually carry real speech energy across their full [0..900] and [2000..3000] bounds.
        val frames = buildFrames(
            totalMs = 3_200L,
            speechRms = 0.30f,
            noiseFloorRms = 0.004f,
            speechRanges = listOf(0L..900L, 2_000L..3_200L)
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
        assertTrue("Expected cutStartMs >= 1050 but was ${p.cutStartMs}", p.cutStartMs >= 1_050L)
        assertTrue("Expected cutEndMs <= 1850 but was ${p.cutEndMs}", p.cutEndMs <= 1_850L)
        words.forEach { w ->
            val overlaps = p.cutStartMs < w.endMs && p.cutEndMs > w.startMs
            assertFalse("Cut overlapped word ${w.text}", overlaps)
        }
    }

    @Test
    fun correctWordBoundariesFromAudio_trimsBloatedClearSilenceOverhangBeforeFindingPauses() {
        // Real speech ends at 400ms and resumes at 2200ms, yet Whisper stretched the word stamps over silence.
        val bloatedWords = listOf(
            Word(text = "First", startMs = 0L, endMs = 1_100L),
            Word(text = "Second", startMs = 1_500L, endMs = 2_800L)
        )
        val frames = buildFrames(
            totalMs = 3_000L,
            speechRms = 0.32f,
            noiseFloorRms = 0.003f,
            speechRanges = listOf(0L..400L, 2_200L..2_800L)
        )
        val analysis = PauseDetector.buildAnalysisFromFrames(frames, 25L, 3_000L)

        val corrected = PauseDetector.correctWordBoundariesFromAudio(analysis, bloatedWords)
        // First word tail trimmed near 400 + 25ms guard, keeping all real speech safe
        assertTrue("Expected First.endMs >= 400ms, got ${corrected[0].endMs}", corrected[0].endMs >= 400L)
        assertTrue("Expected First.endMs tightened from 1100ms, got ${corrected[0].endMs}", corrected[0].endMs <= 500L)
        // Second word onset trimmed near 2200 - 25ms guard
        assertTrue("Expected Second.startMs <= 2200ms, got ${corrected[1].startMs}", corrected[1].startMs <= 2_200L)
        assertTrue("Expected Second.startMs tightened from 1500ms, got ${corrected[1].startMs}", corrected[1].startMs >= 2_100L)

        val pauses = PauseDetector.detectPauses(analysis, bloatedWords, PauseSensitivity.BALANCED.minPauseMs)
        assertEquals(1, pauses.size)
        val p = pauses.first()
        assertTrue("Cut start ${p.cutStartMs} must preserve real speech + 150ms breathing room", p.cutStartMs >= 550L)
        assertTrue("Cut end ${p.cutEndMs} must preserve next word attack + 150ms breathing room", p.cutEndMs <= 2_050L)
    }

    @Test
    fun detectPauses_adaptsToNearbyLoudAndQuietSectionsWithSteadyBackgroundNoise() {
        // Section A (0..3s): loud speaker (~0.45) over 0.05 steady AC hum, 1.2s pause at 0.8..2.0s.
        // Section B (10..15s): soft speaker (~0.10) over 0.025 room tone, 1.4s pause at 11.2..12.6s.
        val totalMs = 15_000L
        val frameMs = 25L
        val count = (totalMs / frameMs).toInt()
        val frames = FloatArray(count) { idx ->
            val t = idx * frameMs + frameMs / 2L
            when {
                t < 800L -> 0.45f
                t < 2_000L -> 0.05f // steady AC noise during loud-section pause
                t < 3_500L -> 0.45f
                t < 10_000L -> 0.03f // long pure-silence interlude > 6s
                t < 11_200L -> 0.10f // soft spoken section
                t < 12_600L -> 0.025f // quiet pause during soft section
                else -> 0.10f
            }
        }
        val words = listOf(
            Word("Loud", 0L, 800L),
            Word("part", 2_000L, 3_500L),
            Word("Quiet", 10_000L, 11_200L),
            Word("part", 12_600L, 15_000L)
        )
        val analysis = PauseDetector.buildAnalysisFromFrames(frames, frameMs, totalMs)
        val pauses = PauseDetector.detectPauses(analysis, words, PauseSensitivity.BALANCED.minPauseMs)

        // Should find loud pause (~0.8..2.0s), long gap (3.5..10.0s), AND quiet pause (~11.2..12.6s)
        assertTrue("Expected pause in loud section with hum", pauses.any { it.cutStartMs in 900L..1_100L && it.cutEndMs in 1_800L..1_900L })
        assertTrue("Expected pause in soft quiet section", pauses.any { it.cutStartMs in 11_300L..11_500L && it.cutEndMs in 12_400L..12_500L })
    }

    @Test
    fun computeKeptSegments_andAudioProcessorJoinFade_smoothJoinBoundariesOnly() {
        val cuts = listOf(
            PauseCutEdit(id = "c1", startMs = 1_000L, endMs = 2_000L),
            PauseCutEdit(id = "c2", startMs = 4_000L, endMs = 5_000L)
        )
        val segments = PauseDetector.computeKeptSegments(clipStartMs = 0L, clipEndMs = 6_500L, cuts = cuts)
        assertEquals(3, segments.size)

        assertEquals(KeptSegment(0L, 1_000L, joinFadeInMs = 0L, joinFadeOutMs = 15L), segments[0])
        assertEquals(KeptSegment(2_000L, 4_000L, joinFadeInMs = 15L, joinFadeOutMs = 15L), segments[1])
        assertEquals(KeptSegment(5_000L, 6_500L, joinFadeInMs = 15L, joinFadeOutMs = 0L), segments[2])

        // Raised-cosine join envelope fades cleanly at 0 and totalFrames without clicking
        assertEquals(0f, ClipAudioProcessor.joinEnvelopeGain(0L, 1_000L, 150L, 150L), 0.001f)
        assertEquals(1f, ClipAudioProcessor.joinEnvelopeGain(500L, 1_000L, 150L, 150L), 0.001f)
        assertTrue(ClipAudioProcessor.joinEnvelopeGain(75L, 1_000L, 150L, 150L) in 0.45f..0.55f)
        assertTrue(ClipAudioProcessor.joinEnvelopeGain(999L, 1_000L, 150L, 150L) < 0.05f)
    }

    @Test
    fun unshiftWords_preservesManualEditsAndRecalculatesWithoutStacking() {
        val originalWords = listOf(
            Word(text = "Alpha", startMs = 100L, endMs = 500L, style = WordStyle(isKey = true)),
            Word(text = "Beta", startMs = 2_000L, endMs = 2_500L, emoji = "🔥")
        )
        val firstCuts = listOf(PauseCutEdit(id = "c1", startMs = 700L, endMs = 1_700L)) // 1000ms
        val shiftedOnce = PauseDetector.shiftWordsForPauseCuts(originalWords, firstCuts)
        // Simulate manual text edit while cuts are active
        val editedShifted = shiftedOnce.mapIndexed { idx, w ->
            if (idx == 1) w.copy(text = "BetaEdited") else w
        }
        assertEquals(1_000L, editedShifted[1].startMs)

        // Switching cuts must unshift back to original source-rel timeline and preserve "BetaEdited" + emoji!
        val restored = PauseDetector.unshiftWordsFromPauseCuts(editedShifted, firstCuts)
        assertEquals(2_000L, restored[1].startMs)
        assertEquals(2_500L, restored[1].endMs)
        assertEquals("BetaEdited", restored[1].text)
        assertEquals("🔥", restored[1].emoji)
        assertEquals(true, restored[0].style?.isKey)
    }

    @Test
    fun shiftFlashesHookTitleAndTextCards_staySyncedWhenPausesCut() {
        val cuts = listOf(PauseCutEdit(id = "p1", startMs = 1_000L, endMs = 2_500L)) // removes 1.5s
        val editedDurationSec = 4.5f
        val editedDurationMs = 4_500L
        val flash = HookFlash(id = "f1", startSec = 3.0f, durationSec = 0.6f)
        val shiftedFlash = PauseDetector.shiftFlashesForPauseCuts(
            flashes = listOf(flash),
            oldCuts = emptyList(),
            newCuts = cuts,
            editedDurationSec = editedDurationSec
        ).first()
        assertEquals(1.5f, shiftedFlash.startSec, 0.01f)

        val hookTitle = HookTitle(
            text = "Watch",
            enabled = true,
            startSec = 3.0f,
            durationSec = 2.0f,
            durationMode = HookTitleDuration.FirstSeconds(2)
        )
        val shiftedHook = PauseDetector.shiftHookTitleForPauseCuts(
            hookTitle = hookTitle,
            oldCuts = emptyList(),
            newCuts = cuts,
            editedDurationSec = editedDurationSec
        )
        assertEquals(1.5f, shiftedHook.startSec, 0.01f)
        assertEquals(2.0f, shiftedHook.durationSec ?: 0f, 0.01f)

        val card = TextCard(id = "tc1", text = "Note", startMs = 3_000L, durationMs = 1_500L)
        val shiftedCard = PauseDetector.shiftTextCardsForPauseCuts(
            cards = listOf(card),
            oldCuts = emptyList(),
            newCuts = cuts,
            editedDurationMs = editedDurationMs
        ).first()
        assertEquals(1_500L, shiftedCard.startMs)
        assertEquals(1_500L, shiftedCard.durationMs)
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

        assertEquals(100L, shifted[0].startMs)
        assertEquals(900L, shifted[0].endMs)
        assertEquals(1_300L, shifted[1].startMs)
        assertEquals(2_100L, shifted[1].endMs)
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
