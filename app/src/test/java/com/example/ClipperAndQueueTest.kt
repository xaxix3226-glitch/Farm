package com.example

import com.example.audio.ClipAudioProcessor
import com.example.audio.LoudnessMeter
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.caption.HookTitleSuggester
import com.example.domain.model.AudioSettings
import com.example.domain.model.Clip
import com.example.domain.model.FLASH_COLOR_OPTIONS
import com.example.domain.model.FLASH_DEFAULT_INTENSITY
import com.example.domain.model.HookFlash
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.HookTitleStyle
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.transcription.SentenceSnapper
import com.example.export.FadeVideoEffect
import com.example.export.FlashVideoEffect
import com.example.util.SrtExporter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
            Word("we", 2800L, 3050L),           // 4800..5050 -> rel -200..+50 (crosses start boundary -> outside, never cut in half)
            Word("built", 3100L, 3450L),        // 5100..5450 -> rel +100..+450 (inside)
            Word("this", 3500L, 3800L),         // 5500..5800 -> rel +500..+800 (inside)
            Word("fast", 7600L, 7950L),         // 9600..9950 -> rel 4600..4950 (strictly inside)
            Word("straddle", 7960L, 8120L),     // 9960..10120 -> rel 4960..5120 (crosses end boundary -> outside)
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
        assertTrue(tagged[7].outsideClip)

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
    fun fadeVideoEffect_customSecondsRamp() {
        // Test custom 1.0s fade in and 2.0s fade out on 5000ms clip
        val fadeIn = 1.0f
        val fadeOut = 2.0f
        assertEquals(0.0f, FadeVideoEffect.fadeBrightnessAt(0L, 5000L, fadeIn, fadeOut), 0.001f)
        assertEquals(0.5f, FadeVideoEffect.fadeBrightnessAt(500L, 5000L, fadeIn, fadeOut), 0.01f)
        assertEquals(1.0f, FadeVideoEffect.fadeBrightnessAt(1000L, 5000L, fadeIn, fadeOut), 0.001f)
        assertEquals(1.0f, FadeVideoEffect.fadeBrightnessAt(2000L, 5000L, fadeIn, fadeOut), 0.001f)
        // 4000ms has 1000ms remaining; for 2000ms fadeOut -> 1000 / 2000 = 0.5f
        assertEquals(0.5f, FadeVideoEffect.fadeBrightnessAt(4000L, 5000L, fadeIn, fadeOut), 0.01f)
        assertEquals(0.0f, FadeVideoEffect.fadeBrightnessAt(5000L, 5000L, fadeIn, fadeOut), 0.001f)

        // Off (0s) -> constant 1.0f
        assertEquals(1.0f, FadeVideoEffect.fadeBrightnessAt(0L, 5000L, 0f, 0f), 0.001f)
        assertEquals(1.0f, FadeVideoEffect.fadeBrightnessAt(5000L, 5000L, 0f, 0f), 0.001f)
    }

    @Test
    fun audioSettings_videoFadeSec_andLegacyFallback() {
        val defaultAudio = com.example.domain.model.AudioSettings()
        assertEquals(0f, defaultAudio.videoFadeInSec, 0.001f)
        assertEquals(0f, defaultAudio.videoFadeOutSec, 0.001f)
        assertEquals(0f, defaultAudio.effectiveVideoFadeInSec, 0.001f)
        assertEquals(0f, defaultAudio.effectiveVideoFadeOutSec, 0.001f)

        // Old project with boolean switch on -> treated as 0.3s
        val legacyAudio = com.example.domain.model.AudioSettings(
            videoFadeInBlack = true,
            videoFadeOutBlack = true
        )
        assertEquals(0.3f, legacyAudio.effectiveVideoFadeInSec, 0.001f)
        assertEquals(0.3f, legacyAudio.effectiveVideoFadeOutSec, 0.001f)

        // New adjustable sliders
        val customAudio = com.example.domain.model.AudioSettings(
            videoFadeInSec = 1.5f,
            videoFadeOutSec = 0.8f
        )
        assertEquals(1.5f, customAudio.effectiveVideoFadeInSec, 0.001f)
        assertEquals(0.8f, customAudio.effectiveVideoFadeOutSec, 0.001f)
    }

    @Test
    fun jobCacheKey_changesWhenVideoFadeDurationsChange() {
        val clip = com.example.domain.model.Clip(
            id = "c1",
            title = "Test Clip",
            startMs = 0L,
            endMs = 5000L
        )
        val defaultSettings = com.example.domain.model.JobSettings()
        val hash1 = com.example.domain.model.computeClipSettingsHash(clip, defaultSettings)

        val fadeSettings = defaultSettings.copy(
            audioSettings = defaultSettings.audioSettings.copy(videoFadeInSec = 1.0f)
        )
        val hash2 = com.example.domain.model.computeClipSettingsHash(clip, fadeSettings)
        org.junit.Assert.assertNotEquals("Hash must change when videoFadeInSec changes", hash1, hash2)

        val fadeOutSettings = defaultSettings.copy(
            audioSettings = defaultSettings.audioSettings.copy(videoFadeOutSec = 0.5f)
        )
        val hash3 = com.example.domain.model.computeClipSettingsHash(clip, fadeOutSettings)
        org.junit.Assert.assertNotEquals("Hash must change when videoFadeOutSec changes", hash1, hash3)
        org.junit.Assert.assertNotEquals("Hash must change between fadeIn vs fadeOut", hash2, hash3)
    }

    @Test
    fun flashColorOptions_containsAllTenPresets() {
        val expectedLabels = listOf(
            "Red", "Green", "White", "Black", "Gray",
            "Pink", "Yellow", "Blue", "Cyan", "Orange"
        )
        assertEquals(10, FLASH_COLOR_OPTIONS.size)
        assertEquals(expectedLabels, FLASH_COLOR_OPTIONS.map { it.label })
        assertEquals(0xFFFF2020L, FLASH_COLOR_OPTIONS[0].argb)
        assertEquals(0xFF20FF50L, FLASH_COLOR_OPTIONS[1].argb)
        assertEquals(0xFFFFFFFFL, FLASH_COLOR_OPTIONS[2].argb)
        assertEquals(0xFF000000L, FLASH_COLOR_OPTIONS[3].argb)
    }

    @Test
    fun flashVideoEffect_scalesProportionallyAcrossOpacitiesAndDurations() {
        val opacities = listOf(0f, 0.5f, 1.0f)
        val durations = listOf(0.2f, 0.6f, 2.0f)
        val startMs = 1000L

        for (opacity in opacities) {
            for (durationSec in durations) {
                val flash = HookFlash(
                    id = "f_${opacity}_${durationSec}",
                    startSec = 1.0f,
                    colorArgb = 0xFFFFFFFFL,
                    intensity = opacity,
                    durationSec = durationSec
                )
                val durationMs = FlashVideoEffect.resolvedDurationMs(flash)
                assertEquals((durationSec * 1000f).toLong(), durationMs)

                // Zero before start and at/after end
                assertEquals(0f, FlashVideoEffect.singleFlashAlphaAt(startMs - 1L, flash), 0.0001f)
                assertEquals(0f, FlashVideoEffect.singleFlashAlphaAt(startMs + durationMs, flash), 0.0001f)
                assertEquals(0f, FlashVideoEffect.singleFlashAlphaAt(startMs + durationMs + 100L, flash), 0.0001f)

                // Hold midpoint equals exact opacity
                val holdMidMs = startMs + (durationMs * 0.22f).toLong()
                assertEquals(
                    "Hold alpha mismatch for opacity=$opacity duration=$durationSec",
                    opacity,
                    FlashVideoEffect.singleFlashAlphaAt(holdMidMs, flash),
                    0.001f
                )

                // Never exceeds opacity anywhere in the interval
                var t = startMs
                while (t <= startMs + durationMs) {
                    val a = FlashVideoEffect.singleFlashAlphaAt(t, flash)
                    assertTrue("Alpha $a exceeded opacity $opacity at t=$t", a <= opacity + 0.0001f)
                    assertTrue("Alpha $a was negative at t=$t", a >= 0f)
                    t += (durationMs / 20L).coerceAtLeast(1L)
                }
            }
        }
    }

    @Test
    fun flashVideoEffect_fixed06SecEnvelope() {
        val flash = HookFlash(
            id = "f1",
            startSec = 1.0f,
            colorArgb = 0xFFFF2020L,
            intensity = FLASH_DEFAULT_INTENSITY // 0.80f
        )
        val flashes = listOf(flash)

        // Before start
        assertEquals(0f, FlashVideoEffect.flashOverlayAt(999L, flashes).second, 0.001f)
        // At start (0%)
        assertEquals(0f, FlashVideoEffect.flashOverlayAt(1000L, flashes).second, 0.001f)
        // Halfway up rise (40ms of 80ms)
        assertEquals(0.40f, FlashVideoEffect.flashOverlayAt(1040L, flashes).second, 0.005f)
        // Hold at peak across +80ms .. +199ms
        val (peakColor, peakAlpha) = FlashVideoEffect.flashOverlayAt(1080L, flashes)
        assertEquals(0xFFFF2020L, peakColor)
        assertEquals(0.80f, peakAlpha, 0.001f)
        assertEquals(0.80f, FlashVideoEffect.flashOverlayAt(1150L, flashes).second, 0.001f)
        assertEquals(0.80f, FlashVideoEffect.flashOverlayAt(1199L, flashes).second, 0.001f)
        // Ease-out fall: alpha = peak * (1 - t)^2 across 400ms (1200..1600ms)
        assertEquals(0.80f, FlashVideoEffect.flashOverlayAt(1200L, flashes).second, 0.001f)
        assertEquals(0.20f, FlashVideoEffect.flashOverlayAt(1400L, flashes).second, 0.005f)
        assertEquals(0.05f, FlashVideoEffect.flashOverlayAt(1500L, flashes).second, 0.005f)
        // Back to 0% at 0.6s end (1600ms)
        assertEquals(0f, FlashVideoEffect.flashOverlayAt(1600L, flashes).second, 0.001f)

        // Intensity 0% draws nothing, 50% peaks at 0.50, 100% fills solid 1.00 during hold
        assertEquals(0f, FlashVideoEffect.flashOverlayAt(1120L, listOf(flash.copy(intensity = 0f))).second, 0.001f)
        assertEquals(0.50f, FlashVideoEffect.flashOverlayAt(1120L, listOf(flash.copy(intensity = 0.5f))).second, 0.001f)
        assertEquals(1.00f, FlashVideoEffect.flashOverlayAt(1120L, listOf(flash.copy(intensity = 1.0f))).second, 0.001f)
    }

    @Test
    fun flashVideoEffect_overlapPicksStrongerAtEachMoment() {
        val red = HookFlash(
            id = "red",
            startSec = 1.0f,
            colorArgb = 0xFFFF2020L,
            intensity = 0.80f
        )
        val green = HookFlash(
            id = "green",
            startSec = 1.3f,
            colorArgb = 0xFF20FF50L,
            intensity = 0.50f
        )
        val flashes = listOf(red, green)

        // At 1150ms: Red is in hold at 0.80, Green has not started
        val at1150 = FlashVideoEffect.flashOverlayAt(1150L, flashes)
        assertEquals(0xFFFF2020L, at1150.first)
        assertEquals(0.80f, at1150.second, 0.001f)

        // At 1310ms: Red fading (110ms into 400ms -> 0.80 * (1 - 0.275)^2 = 0.4205), Green rising (10/80 * 0.50 = 0.0625)
        val at1310 = FlashVideoEffect.flashOverlayAt(1310L, flashes)
        assertEquals(0xFFFF2020L, at1310.first)
        assertEquals(0.4205f, at1310.second, 0.01f)

        // At 1400ms: Red fading (200ms into 400ms -> 0.80 * 0.25 = 0.20), Green in hold (0.50) -> Green wins
        val at1400 = FlashVideoEffect.flashOverlayAt(1400L, flashes)
        assertEquals(0xFF20FF50L, at1400.first)
        assertEquals(0.50f, at1400.second, 0.001f)
    }

    @Test
    fun jobCacheKeyAndSerialization_preserveAndTrackHookFlashes() {
        val baseClip = Clip(id = "c1", title = "Clip", startMs = 0L, endMs = 8000L)
        val settings = JobSettings()
        val h0 = computeClipSettingsHash(baseClip, settings)

        val flash = HookFlash(
            id = "f1",
            startSec = 2.0f,
            colorArgb = 0xFF20FF50L,
            intensity = 0.45f,
            durationSec = 0.6f
        )
        val withFlash = baseClip.copy(hookFlashes = listOf(flash))
        val h1 = computeClipSettingsHash(withFlash, settings)
        assertNotEquals("Adding a flash must invalidate settings cache hash", h0, h1)

        val movedFlash = withFlash.copy(hookFlashes = listOf(flash.copy(startSec = 3.5f)))
        val h2 = computeClipSettingsHash(movedFlash, settings)
        assertNotEquals("Moving a flash must invalidate settings cache hash", h1, h2)

        val brighterFlash = withFlash.copy(hookFlashes = listOf(flash.copy(intensity = 0.90f)))
        val h3 = computeClipSettingsHash(brighterFlash, settings)
        assertNotEquals("Changing flash opacity must invalidate settings cache hash", h1, h3)

        val recoloredFlash = withFlash.copy(hookFlashes = listOf(flash.copy(colorArgb = 0xFFFFFFFFL)))
        val h4 = computeClipSettingsHash(recoloredFlash, settings)
        assertNotEquals("Changing flash color must invalidate settings cache hash", h1, h4)

        val resizedFlash = withFlash.copy(hookFlashes = listOf(flash.copy(durationSec = 1.4f)))
        val h5 = computeClipSettingsHash(resizedFlash, settings)
        assertNotEquals("Changing flash duration must invalidate settings cache hash", h1, h5)

        val json = Json { ignoreUnknownKeys = true }
        val encoded = json.encodeToString(withFlash)
        val decoded = json.decodeFromString<Clip>(encoded)
        assertEquals(1, decoded.hookFlashes.size)
        assertEquals(flash, decoded.hookFlashes.first())
    }

    @Test
    fun hookFlashLegacyJsonWithoutDurationSec_defaultsTo06Sec() {
        val json = Json { ignoreUnknownKeys = true }
        val legacyJson = """{"id":"legacy1","startSec":1.25,"colorArgb":4294909984,"intensity":0.75}"""
        val decoded = json.decodeFromString<HookFlash>(legacyJson)
        assertEquals("legacy1", decoded.id)
        assertEquals(1.25f, decoded.startSec, 0.0001f)
        assertEquals(0.75f, decoded.intensity, 0.0001f)
        assertEquals(0.6f, decoded.durationSec, 0.0001f)
    }

    @Test
    fun jobCacheKey_changesForEachOfTheFiveColorSliders() {
        val baseClip = Clip(id = "c1", title = "Clip", startMs = 0L, endMs = 8000L)
        val baseSettings = JobSettings()
        val baseHash = computeClipSettingsHash(baseClip, baseSettings)
        val baseColor = baseSettings.colorAdjustments

        assertNotEquals(
            "Brightness must invalidate hash",
            baseHash,
            computeClipSettingsHash(baseClip, baseSettings.copy(colorAdjustments = baseColor.copy(brightness = 0.2f)))
        )
        assertNotEquals(
            "Contrast must invalidate hash",
            baseHash,
            computeClipSettingsHash(baseClip, baseSettings.copy(colorAdjustments = baseColor.copy(contrast = -0.3f)))
        )
        assertNotEquals(
            "Saturation must invalidate hash",
            baseHash,
            computeClipSettingsHash(baseClip, baseSettings.copy(colorAdjustments = baseColor.copy(saturation = 0.4f)))
        )
        assertNotEquals(
            "Warmth/Temperature must invalidate hash",
            baseHash,
            computeClipSettingsHash(baseClip, baseSettings.copy(colorAdjustments = baseColor.copy(warmth = -0.5f)))
        )
        assertNotEquals(
            "Tint must invalidate hash",
            baseHash,
            computeClipSettingsHash(baseClip, baseSettings.copy(colorAdjustments = baseColor.copy(tint = 0.6f)))
        )
    }

    @Test
    fun transcriptPdfLines_usesOriginalVideoTimestampsBreaksEvery8sAndAppliesFilters() {
        val clipStartMs = (15L * 60L + 23L) * 1000L // 0:15:23
        val clip = Clip(
            id = "c1",
            title = "Hook Clip",
            startMs = clipStartMs,
            endMs = clipStartMs + 25_000L,
            words = listOf(
                Word("skipped", -500L, -100L, outsideClip = true),
                Word("Hello", 0L, 400L),
                Word("shit", 4_000L, 4_400L),
                Word("everyone", 7_500L, 7_900L),
                // >= 8s from first word (0ms -> 8200ms): starts new line at 0:15:31
                Word("Next", 8_200L, 8_600L),
                Word("section", 12_000L, 12_400L),
                // >= 8s from 8200ms (16500ms - 8200ms = 8300ms): starts new line at 0:15:39
                Word("Finally", 16_500L, 17_000L)
            )
        )
        val settings = JobSettings(
            captionSettings = com.example.domain.model.CaptionSettings(censorProfanity = true)
        )
        val lines = SrtExporter.buildTranscriptPdfLines(clip, settings)
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("[0:15:23] "))
        assertFalse(lines[0].contains("skipped"))
        assertFalse(lines[0].contains("shit"))
        assertTrue(lines[0].contains("everyone"))
        assertTrue(lines[1].startsWith("[0:15:31] Next section"))
        assertTrue(lines[2].startsWith("[0:15:39] Finally"))

        // Verify H:MM:SS timestamps can be parsed directly by PasteClipRangesParser
        val t0 = lines[0].substringAfter('[').substringBefore(']')
        val t1 = lines[1].substringAfter('[').substringBefore(']')
        val parsed = com.example.util.PasteClipRangesParser.parse("$t0-$t1", clipStartMs + 30_000L)
        assertTrue(parsed.errors.isEmpty())
        assertEquals(1, parsed.ranges.size)
        assertEquals(clipStartMs, parsed.ranges[0].startMs)
        assertEquals(clipStartMs + 8_000L, parsed.ranges[0].endMs)
    }

    @Test
    fun transcriptPdfWrapping_wrapsLongLineAtWordBoundaries() {
        val wrapped = SrtExporter.wrapTextByWidth(
            text = "[0:15:23] one two three four five six seven eight",
            maxWidth = 120f,
            measureWidth = { s -> s.length * 8f } // max 15 chars per line
        )
        assertTrue(wrapped.size >= 3)
        assertTrue(wrapped.all { it.length * 8f <= 120f })
    }
}
