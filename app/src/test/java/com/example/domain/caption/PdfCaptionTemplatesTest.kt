package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.Word
import com.example.domain.model.WordRevealMode
import com.example.util.FontRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfCaptionTemplatesTest {

    private val allPdfTemplates = listOf(
        BuiltInTemplates.YELLOW_WORD_HIGHLIGHT,
        BuiltInTemplates.ROUNDED_POP_WORD,
        BuiltInTemplates.CYAN_HEAVY_CAPS,
        BuiltInTemplates.GREEN_BOX_HIGHLIGHT,
        BuiltInTemplates.NEON_YELLOW_WORD,
        BuiltInTemplates.TYPEWRITER_YELLOW_CURSOR,
        BuiltInTemplates.CHROME_GLOW_REVEAL,
        BuiltInTemplates.RED_GLITCH_SPOTLIGHT,
        BuiltInTemplates.BLUR_IN_HEAVY_WORD,
        BuiltInTemplates.HANDWRITTEN_UNDERLINE,
        BuiltInTemplates.BOUNCY_BLACK_WORD,
        BuiltInTemplates.NAVY_ON_WHITE_HALO
    )

    @Test
    fun all12PdfTemplates_matchExactSpecNumbersFromPdfs() {
        assertEquals(29, BuiltInTemplates.TEMPLATES.size)
        assertEquals(12, allPdfTemplates.map { it.id }.toSet().size)
        assertTrue(allPdfTemplates.all { it.usesPdfTimingSpec && it.sizeUsesFrameWidth })

        // 1. Yellow Word Highlight
        BuiltInTemplates.YELLOW_WORD_HIGHLIGHT.let { t ->
            assertEquals(FontRef.POPPINS_EXTRABOLD, t.fontRef)
            assertEquals(0.050f, t.fontSize, 0.0001f)
            assertTrue(t.allCaps)
            assertEquals(0xFFFFFFFF, t.textColor)
            assertEquals(0xFFF5E600, t.highlightColor)
            assertEquals(0xFF000000, t.outlineColor)
            assertEquals(0.011f, t.outlineWidth, 0.0001f)
            assertTrue(t.shadow && t.shadowSoft)
            assertEquals(0.006f, t.shadowDyRatio, 0.0001f)
            assertEquals(0.012f, t.shadowBlurRatio, 0.0001f)
            assertEquals(0.60f, t.shadowOpacity, 0.001f)
            assertEquals(0.72f, t.defaultPositionY!!, 0.001f)
            assertEquals(2, t.minWords)
            assertEquals(4, t.maxWords)
            assertEquals(1, t.maxLines)
            assertEquals(0.84f, t.maxWidthFraction!!, 0.001f)
            assertEquals(350L, t.pauseSplitMs)
            assertEquals(120L, t.exitHoldMs)
        }

        // 2. Rounded Pop Word
        BuiltInTemplates.ROUNDED_POP_WORD.let { t ->
            assertEquals(FontRef.FREDOKA_SEMIBOLD, t.fontRef)
            assertEquals(0.085f, t.fontSize, 0.0001f)
            assertTrue(t.lowercaseOnly)
            assertEquals(0xFFFFFFFF, t.textColor)
            assertEquals(0xFF9A9A9A, t.outlineColor)
            assertEquals(0.004f, t.outlineWidth, 0.0001f)
            assertEquals(0.004f, t.shadowDxRatio, 0.0001f)
            assertEquals(0.010f, t.shadowDyRatio, 0.0001f)
            assertEquals(0.008f, t.shadowBlurRatio, 0.0001f)
            assertEquals(0.60f, t.shadowOpacity, 0.001f)
            assertEquals(0.65f, t.defaultPositionY!!, 0.001f)
            assertEquals(CaptionGroupMode.SINGLE_WORD, t.groupMode)
            assertEquals(0.85f, t.popScaleStart, 0.001f)
            assertEquals(1.05f, t.popScalePeak, 0.001f)
            assertEquals(66L, t.popPhase1Ms)
            assertEquals(67L, t.popPhase2Ms)
            assertEquals(400L, t.singleWordFadePauseThresholdMs)
            assertEquals(100L, t.singleWordFadeDelayMs)
            assertEquals(150L, t.exitFadeMs)
            assertTrue(t.stripAllPunctuationExceptApostrophes)
        }

        // 3. Cyan Heavy Caps
        BuiltInTemplates.CYAN_HEAVY_CAPS.let { t ->
            assertEquals(FontRef.MONTSERRAT_BLACK, t.fontRef)
            assertEquals(0.062f, t.fontSize, 0.0001f)
            assertTrue(t.allCaps)
            assertEquals(0xFFFFFFFF, t.textColor)
            assertEquals(0xFF19E3F2, t.highlightColor)
            assertEquals(0.016f, t.outlineWidth, 0.0001f)
            assertTrue(t.shadow && !t.shadowSoft)
            assertEquals(0.008f, t.shadowDxRatio, 0.0001f)
            assertEquals(0.008f, t.shadowDyRatio, 0.0001f)
            assertEquals(1.0f, t.shadowOpacity, 0.001f)
            assertEquals(0.78f, t.defaultPositionY!!, 0.001f)
            assertEquals(1, t.minWords)
            assertEquals(3, t.maxWords)
            assertTrue(t.allowOneWordPhrase)
            assertEquals(250L, t.pauseSplitMs)
            assertEquals(100L, t.exitHoldMs)
        }

        // 4. Green Box Highlight
        BuiltInTemplates.GREEN_BOX_HIGHLIGHT.let { t ->
            assertEquals(FontRef.MONTSERRAT_BLACK, t.fontRef)
            assertEquals(0.062f, t.fontSize, 0.0001f)
            assertEquals(1.18f, t.lineHeightMultiplier, 0.001f)
            assertTrue(t.allCaps)
            assertEquals(0xFFFFFFFF, t.textColor)
            assertEquals(0xFF1ED628, t.box?.color)
            assertEquals(0.006f, t.outlineWidth, 0.0001f)
            assertEquals(0.18f, t.boxCornerRadiusOfFontSize!!, 0.001f)
            assertEquals(0.12f, t.boxPadHOfFontSize!!, 0.001f)
            assertEquals(0f, t.boxPadVOfFontSize!!, 0.001f)
            assertEquals(0.012f, t.boxGlowRadiusWidth, 0.0001f)
            assertEquals(0.60f, t.boxGlowOpacity, 0.001f)
            assertEquals(0.70f, t.defaultPositionY!!, 0.001f)
            assertEquals(2, t.minWords)
            assertEquals(4, t.maxWords)
            assertEquals(2, t.maxLines)
            assertTrue(t.preferBalancedTwoLinesForThreePlusWords)
            assertEquals(100L, t.slidingActiveBoxMs)
            assertTrue(t.slidingBoxUseEaseInOut)
            assertEquals(60L, t.slidingBoxCrossLineFadeMs)
        }

        // 5. Neon Yellow Word
        BuiltInTemplates.NEON_YELLOW_WORD.let { t ->
            assertEquals(FontRef.MONTSERRAT_BLACK, t.fontRef)
            assertEquals(0.095f, t.fontSize, 0.0001f)
            assertFalse(t.shadow)
            assertEquals(0f, t.outlineWidth, 0.0001f)
            assertEquals(0xFF8A8420, t.multiGlowDimColor)
            assertEquals(0xFFFFF028, t.textColor)
            assertEquals(0.010f, t.multiGlowLayer1RadiusWidth, 0.0001f)
            assertEquals(0xFFFFE600, t.multiGlowLayer1Color)
            assertEquals(0.030f, t.multiGlowLayer2RadiusWidth, 0.0001f)
            assertEquals(0xFFFFCD00, t.multiGlowLayer2Color)
            assertEquals(0.80f, t.multiGlowLayer2Opacity, 0.001f)
            assertEquals(0.070f, t.multiGlowLayer3RadiusWidth, 0.0001f)
            assertEquals(0xFFFFAA00, t.multiGlowLayer3Color)
            assertEquals(0.50f, t.multiGlowLayer3Opacity, 0.001f)
            assertEquals(180L, t.multiGlowRampMs)
            assertEquals(300L, t.singleWordFadePauseThresholdMs)
            assertEquals(120L, t.exitFadeMs)
            assertEquals(0.60f, t.defaultPositionY!!, 0.001f)
        }

        // 6. Typewriter with Yellow Cursor
        BuiltInTemplates.TYPEWRITER_YELLOW_CURSOR.let { t ->
            assertEquals(FontRef.MONTSERRAT_EXTRABOLD, t.fontRef)
            assertEquals(0.040f, t.fontSize, 0.0001f)
            assertEquals(0.02f, t.defaultLetterSpacingEm, 0.0001f)
            assertEquals(0xFFF5E600, t.highlightColor)
            assertEquals(0xFFFFFFFF, t.typewriterDoneColor)
            assertEquals(0.004f, t.shadowDyRatio, 0.0001f)
            assertEquals(0.010f, t.shadowBlurRatio, 0.0001f)
            assertEquals(0.70f, t.shadowOpacity, 0.001f)
            assertEquals(0.70f, t.defaultPositionY!!, 0.001f)
            assertEquals(28, t.maxCharsPerLineOverride)
            assertEquals(30L, t.typewriterMinMsPerChar)
            assertEquals(400L, t.typewriterCursorBlinkMs)
            assertEquals(300L, t.typewriterExitHoldMs)
            assertTrue(t.typewriterStartWithZeroChars)
        }

        // 7. Chrome Glow Reveal
        BuiltInTemplates.CHROME_GLOW_REVEAL.let { t ->
            assertEquals(FontRef.ARCHIVO_BLACK_REGULAR, t.fontRef)
            assertEquals(0.070f, t.fontSize, 0.0001f)
            assertEquals(1.10f, t.lineHeightMultiplier, 0.001f)
            assertEquals(8f, t.skewDeg, 0.01f)
            assertFalse(t.allCaps)
            assertEquals(0xFFFFFFFF, t.gradientTopColor)
            assertEquals(0xFFB9BCC2, t.gradientBottomColor)
            assertTrue(t.gradientOnAllWords)
            assertEquals(0.020f, t.glowRadiusWidth, 0.0001f)
            assertEquals(0.85f, t.glowOpacity, 0.001f)
            assertEquals(14, t.maxCharsPerLineOverride)
            assertEquals(250L, t.wordEnterDurMs)
            assertEquals(0.025f, t.wordEnterBlurWidthFraction, 0.0001f)
            assertEquals(0.30f, t.wordEnterAlphaStart, 0.001f)
            assertEquals(1.10f, t.wordEnterScaleStart, 0.001f)
            assertEquals(0.62f, t.defaultPositionY!!, 0.001f)
            assertEquals(150L, t.exitHoldMs)
            assertEquals(150L, t.exitFadeMs)
        }

        // 8. Red Glitch Spotlight
        BuiltInTemplates.RED_GLITCH_SPOTLIGHT.let { t ->
            assertEquals(FontRef.ANTON_REGULAR, t.fontRef)
            assertEquals(0.085f, t.fontSize, 0.0001f)
            assertEquals(0.03f, t.defaultLetterSpacingEm, 0.0001f)
            assertTrue(t.allCaps)
            assertEquals(0xFFE8113C, t.textColor)
            assertEquals(0xFFFFFFFF, t.glitchColor)
            assertTrue(t.spotlightEnabled)
            assertEquals(0.34f, t.spotlightDiameterWidthFraction, 0.001f)
            assertEquals(0.85f, t.spotlightActiveOpacity, 0.001f)
            assertEquals(0.30f, t.spotlightIdleOpacity, 0.001f)
            assertEquals(0.70f, t.spotlightFadeStopFraction, 0.001f)
            assertEquals(1, t.minWords)
            assertEquals(2, t.maxWords)
            assertEquals(40L, t.glitchRevealMinMsPerChar)
            assertEquals(66L, t.glitchWindowMs)
            assertEquals(0.60f, t.glitchTopFraction, 0.001f)
            assertEquals(0.012f, t.glitchShiftWidthFraction, 0.001f)
            assertEquals(0.62f, t.defaultPositionY!!, 0.001f)
        }

        // 9. Blur-In Heavy Word
        BuiltInTemplates.BLUR_IN_HEAVY_WORD.let { t ->
            assertEquals(FontRef.MONTSERRAT_BLACK, t.fontRef)
            assertEquals(0.130f, t.fontSize, 0.0001f)
            assertEquals(-0.01f, t.defaultLetterSpacingEm, 0.0001f)
            assertTrue(t.allCaps)
            assertFalse(t.shadow)
            assertEquals(160L, t.wordEnterDurMs)
            assertEquals(0.050f, t.wordEnterBlurWidthFraction, 0.0001f)
            assertEquals(0.20f, t.wordEnterAlphaStart, 0.001f)
            assertEquals(0.020f, t.wordExitBlurWidthFraction, 0.0001f)
            assertEquals(300L, t.singleWordFadePauseThresholdMs)
            assertEquals(100L, t.exitFadeMs)
            assertEquals(0.62f, t.defaultPositionY!!, 0.001f)
        }

        // 10. Handwritten Underline
        BuiltInTemplates.HANDWRITTEN_UNDERLINE.let { t ->
            assertEquals(FontRef.MONTSERRAT_SEMIBOLD_ITALIC, t.fontRef)
            assertEquals(0.050f, t.fontSize, 0.0001f)
            assertEquals(0.04f, t.defaultLetterSpacingEm, 0.0001f)
            assertTrue(t.allCaps)
            assertEquals(0.004f, t.shadowDyRatio, 0.0001f)
            assertEquals(0.010f, t.shadowBlurRatio, 0.0001f)
            assertEquals(0.80f, t.shadowOpacity, 0.001f)
            assertEquals(0.07f, t.underlineHeightOfFontSize!!, 0.001f)
            assertEquals(0.12f, t.underlineOffsetBelowBaselineOfFontSize!!, 0.001f)
            assertTrue(t.underlineLinearOverWordDuration)
            assertEquals(80L, t.wordFadeInDurMs)
            assertEquals(2, t.minWords)
            assertEquals(5, t.maxWords)
            assertEquals(0.68f, t.defaultPositionY!!, 0.001f)
            assertEquals(150L, t.exitHoldMs)
        }

        // 11. Bouncy Black Word
        BuiltInTemplates.BOUNCY_BLACK_WORD.let { t ->
            assertEquals(FontRef.MONTSERRAT_BLACK, t.fontRef)
            assertEquals(0.120f, t.fontSize, 0.0001f)
            assertTrue(t.lowercaseOnly)
            assertEquals(0.004f, t.shadowDxRatio, 0.0001f)
            assertEquals(0.012f, t.shadowDyRatio, 0.0001f)
            assertEquals(0.014f, t.shadowBlurRatio, 0.0001f)
            assertEquals(0.75f, t.shadowOpacity, 0.001f)
            assertEquals(0.62f, t.defaultPositionY!!, 0.001f)
            assertEquals(0.60f, t.popScaleStart, 0.001f)
            assertEquals(1.08f, t.popScalePeak, 0.001f)
            assertEquals(90L, t.popPhase1Ms)
            assertEquals(90L, t.popPhase2Ms)
            assertTrue(t.popPhase2EaseInOut)
            assertEquals(400L, t.singleWordFadePauseThresholdMs)
            assertEquals(100L, t.singleWordFadeDelayMs)
            assertEquals(100L, t.exitFadeMs)
        }

        // 12. Navy on White Halo
        BuiltInTemplates.NAVY_ON_WHITE_HALO.let { t ->
            assertEquals(FontRef.MONTSERRAT_EXTRABOLD, t.fontRef)
            assertEquals(0.050f, t.fontSize, 0.0001f)
            assertEquals(1.15f, t.lineHeightMultiplier, 0.001f)
            assertTrue(t.allCaps)
            assertEquals(0xFF14234F, t.textColor)
            assertFalse(t.shadow)
            assertEquals(0f, t.outlineWidth, 0.0001f)
            assertTrue(t.haloEnabled)
            assertEquals(0.95f, t.haloWidthFraction, 0.001f)
            assertEquals(0.50f, t.haloHeightWidthFraction, 0.001f)
            assertEquals(0.95f, t.haloCenterOpacity, 0.001f)
            assertEquals(0.55f, t.haloMidOpacity, 0.001f)
            assertEquals(0.45f, t.haloMidStop, 0.001f)
            assertEquals(0.72f, t.haloEndStop, 0.001f)
            assertEquals(0.02f, t.haloBlurWidthFraction, 0.001f)
            assertEquals(300L, t.haloEnterMs)
            assertEquals(150L, t.haloExitMs)
            assertEquals(3, t.minWords)
            assertEquals(5, t.maxWords)
            assertTrue(t.preferBalancedTwoLinesForThreePlusWords)
            assertEquals(0.66f, t.defaultPositionY!!, 0.001f)
        }
    }

    @Test
    fun exactCubicBezierCurves_matchSpecBehavior() {
        assertEquals(0f, CaptionTimeline.pdfEaseOut(0f), 0.001f)
        assertEquals(1f, CaptionTimeline.pdfEaseOut(1f), 0.001f)
        // cubic-bezier(0.16, 1, 0.3, 1) rises very fast initially (> 0.85 at t=0.5)
        assertTrue(CaptionTimeline.pdfEaseOut(0.5f) > 0.85f)

        assertEquals(0f, CaptionTimeline.pdfEaseInOut(0f), 0.001f)
        assertEquals(1f, CaptionTimeline.pdfEaseInOut(1f), 0.001f)
        // cubic-bezier(0.65, 0, 0.35, 1) is symmetric around 0.5
        assertEquals(0.5f, CaptionTimeline.pdfEaseInOut(0.5f), 0.02f)
    }

    @Test
    fun yellowAndCyanHighlight_groupingPunctuationAndSwapTiming() {
        val words = listOf(
            Word("Know,", 0L, 250L),
            Word("which", 280L, 530L),
            Word("one?", 560L, 720L),
            Word("It", 1050L, 1200L), // 330ms gap (>250 for Cyan, <=350, also preceded by '?')
            Word("don't", 1250L, 1500L),
            Word("fail;", 1520L, 1800L),
            Word("ever.", 1850L, 2100L)
        )

        val yellowGroups = CaptionGrouper.group(words, BuiltInTemplates.YELLOW_WORD_HIGHLIGHT)
        // Phrase 1 splits at 'one?' -> 3 words; Phrase 2 has 4 words
        assertEquals(2, yellowGroups.size)
        assertEquals(listOf("Know", "which", "one?"), yellowGroups[0].words.map { it.text })
        assertEquals(listOf("It", "don't", "fail", "ever"), yellowGroups[1].words.map { it.text })
        // Instant swap: group 0 ends at group 1 start - 1ms
        assertEquals(yellowGroups[1].startMs - 1L, yellowGroups[0].endMs)
        // Trailing hold: group 1 ends at 2100 + 120 = 2220ms
        assertEquals(2220L, yellowGroups[1].endMs)

        // Cyan allows 1-word phrases & splits at pause > 250ms
        val cyanWords = listOf(
            Word("We", 0L, 200L),
            Word("can", 250L, 450L),
            Word("deliver", 500L, 900L),
            Word("it", 1500L, 1600L),
            Word("and", 2050L, 2250L),
            Word("win", 2300L, 2500L)
        )
        val cyanGroups = CaptionGrouper.group(cyanWords, BuiltInTemplates.CYAN_HEAVY_CAPS)
        assertEquals(3, cyanGroups.size)
        assertEquals(listOf("it"), cyanGroups[1].words.map { it.text })
        // Gap 1500 - 900 = 600ms > 100ms hold -> ends at 900 + 100 = 1000ms (silence on screen)
        assertEquals(1000L, cyanGroups[0].endMs)
    }

    @Test
    fun singleWordPdfTemplates_punctuationAndPauseFadeWindowsWorkExactly() {
        val words = listOf(
            Word("anything,", 0L, 350L),
            Word("anyway?", 480L, 800L), // gap 130ms <= 400ms -> instant swap
            Word("genuinely!", 1400L, 1750L) // gap 600ms > 400ms -> fade pause
        )

        // #2 Rounded Pop Word: strip all punctuation except apostrophes
        val popGroups = CaptionGrouper.group(words, BuiltInTemplates.ROUNDED_POP_WORD)
        assertEquals(listOf("anything", "anyway", "genuinely"), popGroups.map { it.text })
        assertEquals(popGroups[1].startMs - 1L, popGroups[0].endMs)
        assertFalse(popGroups[0].hasExitFade)
        // Pause after "anyway" = 600ms > 400ms -> starts fade 100ms after end, duration 150ms -> 1050ms
        assertTrue(popGroups[1].hasExitFade)
        assertEquals(900L, popGroups[1].exitFadeStartMs)
        assertEquals(1050L, popGroups[1].endMs)

        // Overshoot curve at 0ms = 0.85, ~66ms = ~1.05, 133ms = 1.00
        val at0 = CaptionTimeline.wordStatesAt(popGroups[0], BuiltInTemplates.ROUNDED_POP_WORD, null, 0L)
        assertEquals(0.85f, at0.wordStates[0].scale, 0.01f)
        assertEquals(1.0f, at0.wordStates[0].alpha, 0.001f)
        val at66 = CaptionTimeline.wordStatesAt(popGroups[0], BuiltInTemplates.ROUNDED_POP_WORD, null, 66L)
        assertEquals(1.05f, at66.wordStates[0].scale, 0.01f)
        val at135 = CaptionTimeline.wordStatesAt(popGroups[0], BuiltInTemplates.ROUNDED_POP_WORD, null, 135L)
        assertEquals(1.0f, at135.wordStates[0].scale, 0.01f)

        // #11 Bouncy Black Word: starts at 0.60, peaks 1.08 at 90ms, settles 1.00 at 180ms
        val bouncyGroups = CaptionGrouper.group(words, BuiltInTemplates.BOUNCY_BLACK_WORD)
        val b0 = CaptionTimeline.wordStatesAt(bouncyGroups[0], BuiltInTemplates.BOUNCY_BLACK_WORD, null, 0L)
        assertEquals(0.60f, b0.wordStates[0].scale, 0.01f)
        val b90 = CaptionTimeline.wordStatesAt(bouncyGroups[0], BuiltInTemplates.BOUNCY_BLACK_WORD, null, 90L)
        assertEquals(1.08f, b90.wordStates[0].scale, 0.01f)
        val b180 = CaptionTimeline.wordStatesAt(bouncyGroups[0], BuiltInTemplates.BOUNCY_BLACK_WORD, null, 180L)
        assertEquals(1.0f, b180.wordStates[0].scale, 0.01f)

        // #5 Neon Yellow Word: ramp over 180ms, no pulse/scale change
        val neonGroups = CaptionGrouper.group(words, BuiltInTemplates.NEON_YELLOW_WORD)
        val n0 = CaptionTimeline.wordStatesAt(neonGroups[0], BuiltInTemplates.NEON_YELLOW_WORD, null, 0L)
        assertEquals(0f, n0.wordStates[0].multiGlowProgress, 0.001f)
        assertEquals(1f, n0.wordStates[0].scale, 0.001f)
        val n180 = CaptionTimeline.wordStatesAt(neonGroups[0], BuiltInTemplates.NEON_YELLOW_WORD, null, 180L)
        assertEquals(1f, n180.wordStates[0].multiGlowProgress, 0.001f)

        // #9 Blur-In Heavy Word: 160ms enter (5% blur -> 0, 20% -> 100% alpha), 100ms exit blur on >300ms gap
        val blurGroups = CaptionGrouper.group(words, BuiltInTemplates.BLUR_IN_HEAVY_WORD)
        val bl0 = CaptionTimeline.wordStatesAt(blurGroups[0], BuiltInTemplates.BLUR_IN_HEAVY_WORD, null, 0L)
        assertEquals(0.050f, bl0.wordStates[0].blurWidthFraction, 0.001f)
        assertEquals(0.20f, bl0.wordStates[0].alpha, 0.01f)
        val bl160 = CaptionTimeline.wordStatesAt(blurGroups[0], BuiltInTemplates.BLUR_IN_HEAVY_WORD, null, 160L)
        assertEquals(0f, bl160.wordStates[0].blurWidthFraction, 0.001f)
        assertEquals(1.0f, bl160.wordStates[0].alpha, 0.001f)
        assertTrue(blurGroups[1].hasExitFade)
        val blExitMid = CaptionTimeline.wordStatesAt(blurGroups[1], BuiltInTemplates.BLUR_IN_HEAVY_WORD, null, 850L)
        assertTrue(blExitMid.wordStates[0].alpha in 0.1f..0.9f)
        assertTrue(blExitMid.wordStates[0].blurWidthFraction > 0.005f)
    }

    @Test
    fun multiWordPdfTemplates_typewriterGlitchChromeUnderlineHaloAndBoxWorkAccurately() {
        val phrase = listOf(
            Word("THE", 0L, 300L),
            Word("QUICK", 350L, 650L),
            Word("BROWN", 700L, 1000L),
            Word("FOX", 1050L, 1300L)
        )

        // #6 Typewriter: starts with 0 visible chars + cursor at 0ms, yellow while typing, white when done, 300ms hold
        val twGroups = CaptionGrouper.group(phrase, BuiltInTemplates.TYPEWRITER_YELLOW_CURSOR)
        assertEquals(1, twGroups.size)
        val tw0 = CaptionTimeline.wordStatesAt(twGroups[0], BuiltInTemplates.TYPEWRITER_YELLOW_CURSOR, null, 0L)
        assertEquals(0, tw0.wordStates[0].visibleCharCount)
        assertTrue(tw0.wordStates[0].showTypewriterCursor)
        assertFalse(tw0.wordStates[0].isDoneTyping)
        val twAfterFirst = CaptionTimeline.wordStatesAt(twGroups[0], BuiltInTemplates.TYPEWRITER_YELLOW_CURSOR, null, 350L)
        assertTrue(twAfterFirst.wordStates[0].isDoneTyping)
        assertTrue(twAfterFirst.wordStates[1].visible)

        // #8 Red Glitch Spotlight: max 2 words, 40ms/char min, 66ms glitch window, 85% -> 30% spotlight opacity
        val glGroups = CaptionGrouper.group(phrase.take(2), BuiltInTemplates.RED_GLITCH_SPOTLIGHT)
        assertEquals(1, glGroups.size)
        val glActive = CaptionTimeline.wordStatesAt(glGroups[0], BuiltInTemplates.RED_GLITCH_SPOTLIGHT, null, 110L)
        assertEquals(0.85f, glActive.spotlightOpacity, 0.01f)
        val glIdle = CaptionTimeline.wordStatesAt(glGroups[0], BuiltInTemplates.RED_GLITCH_SPOTLIGHT, null, 750L)
        assertEquals(0.30f, glIdle.spotlightOpacity, 0.01f)

        // #7 Chrome Glow Reveal: 250ms per-word enter (blur 2.5%->0, alpha 30%->100%, scale 110%->100%)
        val chGroups = CaptionGrouper.group(phrase, BuiltInTemplates.CHROME_GLOW_REVEAL)
        val ch0 = CaptionTimeline.wordStatesAt(chGroups[0], BuiltInTemplates.CHROME_GLOW_REVEAL, null, 0L)
        assertEquals(0.025f, ch0.wordStates[0].blurWidthFraction, 0.001f)
        assertEquals(0.30f, ch0.wordStates[0].alpha, 0.01f)
        assertEquals(1.10f, ch0.wordStates[0].scale, 0.01f)
        val ch250 = CaptionTimeline.wordStatesAt(chGroups[0], BuiltInTemplates.CHROME_GLOW_REVEAL, null, 250L)
        assertEquals(0f, ch250.wordStates[0].blurWidthFraction, 0.001f)
        assertEquals(1.0f, ch250.wordStates[0].alpha, 0.01f)
        assertEquals(1.0f, ch250.wordStates[0].scale, 0.01f)

        // #10 Handwritten Underline: linear underline 0 -> 1 over active word, cleared on next word
        val ulGroups = CaptionGrouper.group(phrase, BuiltInTemplates.HANDWRITTEN_UNDERLINE)
        val ulMid0 = CaptionTimeline.wordStatesAt(ulGroups[0], BuiltInTemplates.HANDWRITTEN_UNDERLINE, null, 150L)
        assertEquals(0.5f, ulMid0.wordStates[0].underlineFraction, 0.02f)
        val ulNext = CaptionTimeline.wordStatesAt(ulGroups[0], BuiltInTemplates.HANDWRITTEN_UNDERLINE, null, 350L)
        assertEquals(0f, ulNext.wordStates[0].underlineFraction, 0.001f)
        assertTrue(ulNext.wordStates[1].isActive)

        // #12 Navy on White Halo: 300ms enter blur 2% -> 0, halo 0 -> 1, 150ms exit fade
        val haloGroups = CaptionGrouper.group(phrase, BuiltInTemplates.NAVY_ON_WHITE_HALO)
        assertEquals(1, haloGroups.size)
        assertTrue(haloGroups[0].hasExitFade)
        assertEquals(1300L, haloGroups[0].exitFadeStartMs)
        assertEquals(1450L, haloGroups[0].endMs)
        val h0 = CaptionTimeline.wordStatesAt(haloGroups[0], BuiltInTemplates.NAVY_ON_WHITE_HALO, null, 0L)
        assertEquals(0f, h0.haloScale, 0.01f)
        assertEquals(0.020f, h0.textBlurWidthFraction, 0.001f)
        val h300 = CaptionTimeline.wordStatesAt(haloGroups[0], BuiltInTemplates.NAVY_ON_WHITE_HALO, null, 300L)
        assertEquals(1.0f, h300.haloScale, 0.01f)
        assertEquals(0f, h300.textBlurWidthFraction, 0.001f)
        val hExitMid = CaptionTimeline.wordStatesAt(haloGroups[0], BuiltInTemplates.NAVY_ON_WHITE_HALO, null, 1375L)
        assertEquals(0.50f, hExitMid.haloAlpha, 0.02f)

        // #4 Green Box Highlight: slidingBoxProgress ramps over 100ms ease-in-out
        val boxGroups = CaptionGrouper.group(phrase, BuiltInTemplates.GREEN_BOX_HIGHLIGHT)
        val bxStart1 = CaptionTimeline.wordStatesAt(boxGroups[0], BuiltInTemplates.GREEN_BOX_HIGHLIGHT, null, 350L)
        assertEquals(1, bxStart1.activeWordIndex)
        assertEquals(0, bxStart1.prevActiveWordIndex)
        assertEquals(0f, bxStart1.slidingBoxProgress, 0.01f)
        val bxMid1 = CaptionTimeline.wordStatesAt(boxGroups[0], BuiltInTemplates.GREEN_BOX_HIGHLIGHT, null, 400L)
        assertEquals(0.5f, bxMid1.slidingBoxProgress, 0.03f)
        val bxDone1 = CaptionTimeline.wordStatesAt(boxGroups[0], BuiltInTemplates.GREEN_BOX_HIGHLIGHT, null, 450L)
        assertEquals(1.0f, bxDone1.slidingBoxProgress, 0.01f)
    }

    @Test
    fun captionTimingChecker_reportsZeroViolationsOnAll12PdfTemplates() {
        val sampleTranscript = listOf(
            Word("The", 100L, 280L),
            Word("quick,", 310L, 560L),
            Word("brown", 600L, 880L),
            Word("fox", 920L, 1180L),
            Word("jumps!", 1220L, 1520L),
            Word("Over", 2000L, 2260L),
            Word("every", 2300L, 2580L),
            Word("lazy", 2620L, 2900L),
            Word("dog.", 2940L, 3300L)
        )
        for (tpl in allPdfTemplates) {
            val result = CaptionTimingChecker.checkWords(
                clipTitle = "PDF Timing Check",
                words = sampleTranscript,
                template = tpl
            )
            assertTrue(result.hasTranscript)
            assertTrue(
                "${tpl.id} reported violations: ${result.violations}",
                result.violations.isEmpty()
            )
        }
    }
}
