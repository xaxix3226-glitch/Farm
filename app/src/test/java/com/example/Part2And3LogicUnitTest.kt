package com.example

import com.example.audio.ClipAudioProcessor
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouper
import com.example.domain.caption.CaptionTimingChecker
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.AspectRatio
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Word
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class Part2And3LogicUnitTest {

    @Test
    fun cleanAudioFilter_attenuatesHumAndQuietNoiseWhilePreservingSpeech() {
        val sr = 48000
        val filter = ClipAudioProcessor.CleanAudioFilter(sampleRate = sr, channels = 1)

        // 1. Feed 50Hz low-frequency hum -> should be strongly attenuated by high-pass filter
        var humRmsSum = 0.0
        val humSamples = sr / 2
        for (i in 0 until humSamples) {
            val s = 0.35f * sin(2.0 * PI * 50.0 * i / sr).toFloat()
            val out = filter.processSample(s, 0)
            if (i > sr / 10) humRmsSum += (out * out).toDouble()
        }
        val humOutRms = sqrt(humRmsSum / (humSamples - sr / 10))
        assertTrue("Expected 50Hz hum RMS < 0.14 after CleanAudio, got $humOutRms", humOutRms < 0.14)

        // 2. Reset and feed 440Hz speech-level tone -> energy stays strong
        filter.reset()
        var speechRmsSum = 0.0
        val speechSamples = sr / 2
        for (i in 0 until speechSamples) {
            val s = 0.45f * sin(2.0 * PI * 440.0 * i / sr).toFloat()
            val out = filter.processSample(s, 0)
            if (i > sr / 10) speechRmsSum += (out * out).toDouble()
        }
        val speechOutRms = sqrt(speechRmsSum / (speechSamples - sr / 10))
        assertTrue("Expected 440Hz speech RMS > 0.25 after CleanAudio, got $speechOutRms", speechOutRms > 0.25)
    }

    @Test
    fun outputDimensionsForSource_preservesOriginalAspectRatioAt720pAnd1080p() {
        val (w1080, h1080) = SharpnessMeter.outputDimensionsForSource(
            resolution = "1080p",
            sourceWidth = 1920,
            sourceHeight = 1080,
            fallbackAspect = AspectRatio.SIXTEEN_NINE
        )
        assertEquals(1920, w1080)
        assertEquals(1080, h1080)

        val (w720, h720) = SharpnessMeter.outputDimensionsForSource(
            resolution = "720p",
            sourceWidth = 1920,
            sourceHeight = 1080,
            fallbackAspect = AspectRatio.SIXTEEN_NINE
        )
        assertEquals(1280, w720)
        assertEquals(720, h720)

        val (wPortrait, hPortrait) = SharpnessMeter.outputDimensionsForSource(
            resolution = "720p",
            sourceWidth = 1080,
            sourceHeight = 1920,
            fallbackAspect = AspectRatio.NINE_SIXTEEN
        )
        assertEquals(720, wPortrait)
        assertEquals(1280, hPortrait)
    }

    @Test
    fun captionRules_calmSingleWordOneAtATime_multiWordTwoToFour_andPunctuationPreservesQuestionExclamation() {
        val words = listOf(
            Word("Wait,", 100L, 210L),
            Word("is", 220L, 320L),
            Word("this", 330L, 430L),
            Word("real?", 440L, 700L),
            Word("Yes!", 800L, 1100L),
            Word("Do", 1150L, 1300L),
            Word("it.", 1350L, 1700L)
        )

        // 1. Calm Single Word -> strictly 1 word per group & preserves ? and ! while removing , and .
        val calmTpl = BuiltInTemplates.CALM_SINGLE_WORD
        val calmGroups = CaptionGrouper.group(words, calmTpl)
        assertEquals(7, calmGroups.size)
        assertTrue(calmGroups.all { it.words.size == 1 })
        assertEquals(listOf("Wait", "is", "this", "real?", "Yes!", "Do", "it"), calmGroups.map { it.text })

        val calmTiming = CaptionTimingChecker.checkWords("Test", words, calmTpl)
        assertTrue("Expected zero timing violations for Calm Single Word: ${calmTiming.violations}", calmTiming.violations.isEmpty())

        // 2. All other multi-word templates -> legacy FEW_WORDS 2..4 words per group; PDF & PHRASE templates honor their configured bounds
        for (tpl in BuiltInTemplates.TEMPLATES.filter { it.groupMode != CaptionGroupMode.SINGLE_WORD }) {
            if (!tpl.usesPdfTimingSpec && tpl.groupMode != CaptionGroupMode.PHRASE) {
                val gLegacy6 = CaptionGrouper.group(words, tpl, wordsPerCaption = 6)
                val minExpected = if (tpl.allowOneWordPhrase) 1 else 2
                assertTrue("${tpl.id} exceeded 4 words: ${gLegacy6.map { it.words.size }}", gLegacy6.all { it.words.size <= 4 })
                assertTrue("${tpl.id} had group < $minExpected words unexpectedly: ${gLegacy6.map { it.words.size }}", gLegacy6.all { it.words.size >= minExpected })
            } else {
                val gBounded = CaptionGrouper.group(words, tpl)
                val minExpected = if (tpl.allowOneWordPhrase || tpl.groupMode == CaptionGroupMode.PHRASE) 1 else minOf(2, tpl.minWords)
                assertTrue("${tpl.id} exceeded ${tpl.maxWords} words: ${gBounded.map { it.words.size }}", gBounded.all { it.words.size <= tpl.maxWords })
                assertTrue("${tpl.id} had unexpected short group: ${gBounded.map { it.words.size }}", gBounded.all { it.words.size >= minExpected })
            }

            val timing = CaptionTimingChecker.checkWords("Test", words, tpl)
            assertTrue("${tpl.id} timing violations: ${timing.violations}", timing.violations.isEmpty())
        }

        // 3. Default settings strip ',' and '.' while keeping '?' and '!'
        assertTrue(CaptionSettings().isRemovePunctuationEnabled(overrides = null, templateDefaultShowPunct = false))
    }
}
