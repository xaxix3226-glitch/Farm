package com.example

import androidx.work.NetworkType
import com.example.audio.ClipAudioProcessor
import com.example.audio.LoudnessMeter
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.model.AudioSettings
import com.example.domain.model.Clip
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.domain.model.JobSettings
import com.example.domain.model.QueueSettings
import com.example.domain.model.RunConstraint
import com.example.domain.model.Word
import com.example.domain.transcription.SentenceSnapper
import com.example.export.FadeVideoEffect
import com.example.export.QueueScheduler
import com.example.util.SrtExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class ClipperAndQueueTest {

    @Test
    fun loudnessMeter_silentInputReturnsFloorAndNeutralGain() {
        val silence = FloatArray(16000) { 0f }
        val lufs = LoudnessMeter.measureIntegratedLufs(silence, 16000)
        assertEquals(-70f, lufs, 0.01f)
        val gain = LoudnessMeter.computeNormalizationGainLinear(lufs)
        assertEquals(1.0f, gain, 0.001f)
    }

    @Test
    fun loudnessMeter_quietToneGetsPositiveGainTowardMinus14Lufs() {
        val sampleRate = 16000
        val samples = FloatArray(sampleRate) { i ->
            (0.05 * sin(2.0 * PI * 1000.0 * i / sampleRate)).toFloat()
        }
        val measured = LoudnessMeter.measureIntegratedLufs(samples, sampleRate)
        assertTrue("Expected quiet tone under -14 LUFS, got $measured", measured < -14.0f && measured > -45.0f)

        val gain = LoudnessMeter.computeNormalizationGainLinear(measured)
        assertTrue("Expected boost gain > 1.0, got $gain", gain > 1.2f)
    }

    @Test
    fun audioProcessor_limiterCapsPeaksAtMinus1DbfsAndRespectsMuteAndFades() {
        val sampleRate = 1000
        val loudSamples = FloatArray(2000) { 0.9f }

        // Test -1 dBFS ceiling under 200% volume + normalization boost
        val boostedSettings = AudioSettings(
            normalizeLoudness = true,
            volumePct = 200f,
            muted = false,
            fadeInSec = 0f,
            fadeOutSec = 0f
        )
        val boostedOut = ClipAudioProcessor.processPcmSamples(loudSamples, sampleRate, boostedSettings, normalizationGainLinear = 4.0f)
        val maxPeak = boostedOut.maxOf { abs(it) }
        assertTrue("Peak $maxPeak exceeded -1 dBFS ceiling", maxPeak <= LoudnessMeter.LIMITER_CEILING_LINEAR + 1e-4f)

        // Test mute outputs exact silence
        val mutedOut = ClipAudioProcessor.processPcmSamples(
            loudSamples,
            sampleRate,
            boostedSettings.copy(muted = true),
            normalizationGainLinear = 2.0f
        )
        assertTrue(mutedOut.all { it == 0f })

        // Test 0.3s black fade applies fade envelope at edges and full level in center
        val fadeSettings = AudioSettings(
            normalizeLoudness = false,
            volumePct = 100f,
            muted = false,
            fadeInSec = 0f,
            fadeOutSec = 0f,
            videoFadeInBlack = true,
            videoFadeOutBlack = true
        )
        val uniformSamples = FloatArray(2000) { 0.5f }
        val fadeOut = ClipAudioProcessor.processPcmSamples(uniformSamples, sampleRate, fadeSettings, 1.0f)
        assertEquals(0f, fadeOut[0], 0.001f)
        assertEquals(0.5f, fadeOut[1000], 0.01f)
        assertEquals(0f, fadeOut[1999], 0.001f)
    }

    @Test
    fun sentenceSnapper_tagsOutsideClipAndDetectsAndRemapsCleanly() {
        // Clip was [5000 .. 10000], padded window [2000 .. 13000]
        val wordsFromWhisper = listOf(
            Word("Earlier.", 400L, 900L),      // 2400..2900 -> rel -2600..-2100 (outside)
            Word("So", 2400L, 2650L),           // 4400..4650 -> rel -600..-350 (outside, start of sentence!)
            Word("we", 2800L, 3050L),           // 4800..5050 -> rel -200..+50 (mid < 0, outside)
            Word("built", 3100L, 3450L),        // 5100..5450 -> rel +100..+450 (inside)
            Word("this", 3500L, 3800L),         // 5500..5800 -> rel +500..+800 (inside)
            Word("fast", 7600L, 8100L),         // 9600..10100 -> rel 4600..5100 (inside)
            Word("today.", 8150L, 8600L)        // 10150..10600 -> rel 5150..5600 (outside, sentence end!)
        )

        val tagged = SentenceSnapper.tagWordsForClipBounds(
            wordsRelativeToPaddedStart = wordsFromWhisper,
            paddedStartMs = 2000L,
            clipStartMs = 5000L,
            clipEndMs = 10000L
        )
        assertTrue(tagged[0].outsideClip)
        assertTrue(tagged[1].outsideClip)
        assertTrue(tagged[2].outsideClip)
        assertFalse(tagged[3].outsideClip)
        assertFalse(tagged[4].outsideClip)
        assertFalse(tagged[5].outsideClip)
        assertTrue(tagged[6].outsideClip)

        val suggestions = SentenceSnapper.detectCutEdges(
            clipStartMs = 5000L,
            clipEndMs = 10000L,
            sourceDurationMs = 20000L,
            words = tagged
        )
        assertTrue("Expected start cut suggestion", suggestions.any { it.isStart })
        assertTrue("Expected end cut suggestion", suggestions.any { !it.isStart })

        // Apply start snap backwards to ~4340 ms and verify remapped word count & timing without re-transcribing
        val startSug = suggestions.first { it.isStart }
        val remapped = SentenceSnapper.remapWordsForNewBounds(
            words = tagged,
            oldStartMs = 5000L,
            newStartMs = startSug.newEdgeSourceMs,
            newEndMs = 10000L
        )
        // "So" and "we" should now be inside the clip
        assertFalse(remapped[1].outsideClip)
        assertFalse(remapped[2].outsideClip)
    }

    @Test
    fun hookTitleSuggesterAndSafeZone_enforceRulesAndNonOverlap() {
        val words = listOf(
            Word("Wait.", -500L, -100L, outsideClip = true),
            Word("Never", 100L, 400L),
            Word("skip", 420L, 700L),
            Word("this", 720L, 950L),
            Word("simple", 970L, 1250L),
            Word("three", 1270L, 1500L),
            Word("step", 1520L, 1750L),
            Word("edit", 1770L, 2000L),
            Word("workflow", 2020L, 2300L),
            Word("trick", 2320L, 2600L),
            Word("today!", 2620L, 2900L)
        )
        val suggested = HookTitleSuggester.suggest(words)
        assertEquals(8, suggested.split(" ").size)
        assertFalse(suggested.contains("Wait"))

        // Safe zone clamping: positionY stays in 0.10..0.25 and avoids overlapping top captions
        val title = HookTitle(
            text = suggested,
            style = HookTitleStyle.WHITE_ON_BLACK_PILL,
            enabled = true,
            durationMode = HookTitleDuration.FirstSeconds(5),
            positionY = 0.22f
        )
        val safeWhenCaptionAtBottom = HookTitleRenderer.resolveSafePositionY(title, captionPosY = 0.82f, captionsEnabled = true)
        assertEquals(0.22f, safeWhenCaptionAtBottom, 0.001f)

        val safeWhenCaptionNearTop = HookTitleRenderer.resolveSafePositionY(title, captionPosY = 0.23f, captionsEnabled = true)
        assertTrue("Hook title must stay >= 9% away from captionPosY when captions enabled", abs(safeWhenCaptionNearTop - 0.23f) >= 0.089f)
        assertTrue(safeWhenCaptionNearTop in 0.10f..0.25f)

        assertTrue(HookTitleRenderer.isVisibleAt(title, 2500L))
        assertFalse(HookTitleRenderer.isVisibleAt(title, 5500L))
    }

    @Test
    fun srtExporter_buildsValidSrtIgnoringOutsideClipWords() {
        val clip = Clip(
            id = "c1",
            title = "Clip 1",
            startMs = 1000L,
            endMs = 6000L,
            words = listOf(
                Word("ignored", -400L, -100L, outsideClip = true),
                Word("First", 200L, 600L),
                Word("caption", 650L, 1100L),
                Word("line", 1150L, 1500L)
            )
        )
        val srt = SrtExporter.buildSrt(clip, JobSettings())
        assertTrue(srt.startsWith("1\n"))
        assertTrue(srt.contains("-->"))
        assertTrue(srt.contains("First"))
        assertFalse(srt.contains("ignored"))
        assertEquals("00:01:05,042", SrtExporter.formatSrtTime(65_042L))
    }

    @Test
    fun fadeVideoEffect_rampMatches03SecSpecification() {
        assertEquals(0.0f, FadeVideoEffect.fadeBrightnessAt(0L, 5000L, fadeInBlack = true, fadeOutBlack = true), 0.001f)
        assertEquals(0.5f, FadeVideoEffect.fadeBrightnessAt(150L, 5000L, fadeInBlack = true, fadeOutBlack = true), 0.02f)
        assertEquals(1.0f, FadeVideoEffect.fadeBrightnessAt(2500L, 5000L, fadeInBlack = true, fadeOutBlack = true), 0.001f)
        assertEquals(0.5f, FadeVideoEffect.fadeBrightnessAt(4850L, 5000L, fadeInBlack = true, fadeOutBlack = true), 0.02f)
        assertEquals(0.0f, FadeVideoEffect.fadeBrightnessAt(5000L, 5000L, fadeInBlack = true, fadeOutBlack = true), 0.001f)
    }

    @Test
    fun queueScheduler_computesZeroDelayWhenUnscheduledAndPositiveDelayWhenScheduled() {
        val unscheduled = QueueSettings(scheduleEnabled = false)
        assertEquals(0L, QueueScheduler.computeInitialDelayMs(unscheduled, 1_700_000_000_000L))

        val scheduled = QueueSettings(scheduleEnabled = true, startHour = 23, startMinute = 59)
        val delay = QueueScheduler.computeInitialDelayMs(scheduled, 1_700_000_000_000L)
        assertTrue(delay in 1L..(24L * 3600L * 1000L))
    }

    @Test
    fun queueScheduler_onlineAnytimeAllowsMobileDataWithConnectedConstraint() {
        val anytimeConstraints = QueueScheduler.buildConstraints(
            settings = QueueSettings(runWhen = RunConstraint.ANYTIME),
            requiresOnline = true
        )
        assertEquals(NetworkType.CONNECTED, anytimeConstraints.requiredNetworkType)

        val wifiOnlyConstraints = QueueScheduler.buildConstraints(
            settings = QueueSettings(runWhen = RunConstraint.WIFI_ONLY),
            requiresOnline = true
        )
        assertEquals(NetworkType.UNMETERED, wifiOnlyConstraints.requiredNetworkType)
    }
}
