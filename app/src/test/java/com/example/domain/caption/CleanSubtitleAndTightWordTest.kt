package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.ExitAnimation
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import com.example.domain.model.computeClipSettingsHash
import com.example.util.FontRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CleanSubtitleAndTightWordTest {

    @Test
    fun cleanSubtitle_templateDefaultsMatchExactSpecification() {
        val tpl = BuiltInTemplates.CLEAN_SUBTITLE
        assertEquals("Clean Subtitle", tpl.name)
        assertEquals(FontRef.ROBOTO, tpl.fontRef)
        assertFalse(tpl.allCaps)
        assertFalse(tpl.lowercaseOnly)
        assertEquals(0xFFFFFFFFL, tpl.textColor)
        assertEquals(0f, tpl.outlineWidth, 0.0001f)
        assertTrue(tpl.shadow)
        assertTrue(tpl.shadowSoft)
        assertEquals(0.35f, tpl.shadowOpacity, 0.001f)
        assertEquals(0.042f, tpl.fontSize, 0.0001f)
        assertTrue(tpl.sizeUsesFrameWidth)
        assertFalse(tpl.sizeUsesFrameHeight)
        assertEquals(0.50f, tpl.defaultPositionY!!, 0.001f)
        assertEquals(1.2f, tpl.lineHeightMultiplier, 0.001f)
        assertEquals(0.80f, tpl.maxWidthFraction!!, 0.001f)
        assertEquals(36, tpl.maxCharsPerLineOverride)
        assertEquals(2, tpl.maxLines)
        assertEquals(8, tpl.maxWords)
        assertEquals(CaptionGroupMode.PHRASE, tpl.groupMode)
        assertEquals(WordRevealMode.ALL_AT_ONCE, tpl.wordReveal)
        assertEquals(ActiveWordMode.NONE, tpl.activeWord)
        assertEquals(GroupEntryAnimation.NONE, tpl.groupEntry)
        assertEquals(ExitAnimation.NONE, tpl.exitAnimation)
        assertEquals(WordEntryAnimation.NONE, tpl.wordEntry)
    }

    @Test
    fun cleanSubtitle_groupingPreservesEllipsesAndInternalPunctuation_stripsFinalPeriodComma_andBreaksAtPausePunctOr8Words() {
        val words = listOf(
            // Phrase 1: keeps ellipsis "..", breaks at pause > 250ms (300ms gap)
            Word("Well", 0L, 200L),
            Word("ehm..", 250L, 450L),
            // Phrase 2 (gap 300ms > 250ms): keeps internal comma, breaks on sentence punctuation ".", strips final "."
            Word("Honestly,", 750L, 1000L),
            Word("that", 1050L, 1200L),
            Word("worked.", 1220L, 1500L),
            // Phrase 3 (gap 100ms <= 250ms): 9 words -> splits at 8 words, removes final comma
            Word("one", 1600L, 1750L),
            Word("two", 1770L, 1900L),
            Word("three", 1920L, 2050L),
            Word("four", 2070L, 2200L),
            Word("five", 2220L, 2350L),
            Word("six", 2370L, 2500L),
            Word("seven", 2520L, 2650L),
            Word("eight,", 2670L, 2800L),
            Word("nine!", 2850L, 3100L)
        )

        val groups = CaptionGrouper.group(words, BuiltInTemplates.CLEAN_SUBTITLE)
        assertEquals(4, groups.size)

        // Phrase 1 keeps ellipsis "Well ehm.."
        assertEquals(listOf("Well", "ehm.."), groups[0].words.map { it.text })
        // Phrase 2 keeps internal comma, drops trailing "."
        assertEquals(listOf("Honestly,", "that", "worked"), groups[1].words.map { it.text })
        // Phrase 3 capped at 8 words and strips final ","
        assertEquals(8, groups[2].words.size)
        assertEquals("eight", groups[2].words.last().text)
        // Phrase 4 keeps "!"
        assertEquals(listOf("nine!"), groups[3].words.map { it.text })
    }

    @Test
    fun cleanSubtitle_wrapsBalancedIntoAtMostTwoLinesAround36Chars() {
        val words = listOf(
            Word("This", 0L, 150L),
            Word("sentence", 160L, 350L),
            Word("should", 360L, 500L),
            Word("wrap", 510L, 650L),
            Word("cleanly", 660L, 850L),
            Word("into", 860L, 1000L),
            Word("two", 1010L, 1150L),
            Word("lines.", 1160L, 1350L)
        )
        val groups = CaptionGrouper.group(words, BuiltInTemplates.CLEAN_SUBTITLE)
        assertEquals(1, groups.size)
        assertEquals(2, groups[0].lines.size)
        for (line in groups[0].lines) {
            assertTrue("Line '${line.text}' should be <= 36 chars", line.text.length <= 36)
        }
    }

    @Test
    fun cleanSubtitle_timingHoldsShortGaps_clearsAfterLongGaps_honorsMinDisplayAndSyncMs_andHasZeroAnimation() {
        val words = listOf(
            // Phrase 1: 0..200ms, gap to phrase 2 = 400ms (>= 250ms) -> clears at max(200+150, 0+400) = 400ms
            Word("Short", 0L, 100L),
            Word("phrase.", 120L, 200L),
            // Phrase 2: 600..900ms, gap to phrase 3 = 150ms (< 250ms) -> holds until next phrase starts (1049ms)
            Word("Next", 600L, 740L),
            Word("one.", 760L, 900L),
            // Phrase 3: 1050..1300ms -> ends at max(1300+150, 1050+400) = 1450ms
            Word("Done.", 1050L, 1300L)
        )

        val groups = CaptionGrouper.group(words, BuiltInTemplates.CLEAN_SUBTITLE, syncMs = 50L)
        assertEquals(3, groups.size)

        // Sync shifted +50ms
        assertEquals(50L, groups[0].startMs)
        assertEquals(450L, groups[0].endMs) // 400ms minimum display duration
        assertEquals(650L, groups[1].startMs)
        assertEquals(1099L, groups[1].endMs) // held until phrase 3 starts at 1100ms
        assertEquals(1100L, groups[2].startMs)
        assertEquals(1500L, groups[2].endMs)

        // Zero animation at start and mid-phrase, whole phrase visible immediately
        val stateAtStart = CaptionTimeline.wordStatesAt(
            group = groups[0],
            template = BuiltInTemplates.CLEAN_SUBTITLE,
            timeMs = groups[0].startMs
        )
        assertTrue(stateAtStart.isGroupVisible)
        assertEquals(1f, stateAtStart.groupAlpha, 0.0001f)
        assertEquals(1f, stateAtStart.groupScale, 0.0001f)
        assertEquals(0f, stateAtStart.groupTranslateY, 0.0001f)
        assertTrue(stateAtStart.wordStates.all { it.visible && it.alpha == 1f && it.scale == 1f && it.translateX == 0f && it.translateY == 0f })

        val check = CaptionTimingChecker.checkWords("CleanCheck", words, BuiltInTemplates.CLEAN_SUBTITLE)
        assertTrue("Clean Subtitle timing violations: ${check.violations}", check.violations.isEmpty())
    }

    @Test
    fun tightWord_templateDefaultsAndStrictSingleWordGroupingWithZeroMerging() {
        val tpl = BuiltInTemplates.TIGHT_WORD
        assertEquals("Tight Word", tpl.name)
        assertEquals(FontRef.INTER_EXTRABOLD, tpl.fontRef)
        assertTrue(tpl.lowercaseOnly)
        assertFalse(tpl.allCaps)
        assertEquals(-0.05f, tpl.defaultLetterSpacingEm, 0.0001f)
        assertEquals(0xFFFFFFFFL, tpl.textColor)
        assertEquals(0f, tpl.outlineWidth, 0.0001f)
        assertFalse(tpl.shadow)
        assertEquals(0f, tpl.shadowOpacity, 0.0001f)
        assertEquals(0.09f, tpl.fontSize, 0.0001f)
        assertTrue(tpl.sizeUsesFrameHeight)
        assertEquals(0.50f, tpl.defaultPositionY!!, 0.001f)
        assertEquals(CaptionGroupMode.SINGLE_WORD, tpl.groupMode)
        assertEquals(1, tpl.maxWords)
        assertEquals(1, tpl.maxLines)

        // Include ultra-short function words and 2-4 frame durations (66ms, 90ms)
        val words = listOf(
            Word("of", 0L, 66L),
            Word("is", 80L, 170L),      // gap after "of" = 14ms <= 500ms
            Word("the", 350L, 440L),    // gap after "is" = 180ms <= 500ms
            Word("moment", 1100L, 1400L) // gap after "the" = 660ms > 500ms -> clear at 440+200 = 640ms
        )

        val groups = CaptionGrouper.group(words, BuiltInTemplates.TIGHT_WORD)
        assertEquals(4, groups.size)
        assertEquals(listOf("of", "is", "the", "moment"), groups.map { it.words.single().text })

        assertEquals(0L, groups[0].startMs)
        assertEquals(79L, groups[0].endMs)     // holds until "is" at 80ms
        assertEquals(80L, groups[1].startMs)
        assertEquals(349L, groups[1].endMs)    // holds until "the" at 350ms
        assertEquals(350L, groups[2].startMs)
        assertEquals(640L, groups[2].endMs)    // pause 660ms > 500ms -> clears 200ms after 440ms
        assertEquals(1100L, groups[3].startMs)
        assertEquals(1600L, groups[3].endMs)   // last word clears 200ms after 1400ms

        // Instant zero-animation word state
        val state = CaptionTimeline.wordStatesAt(
            group = groups[0],
            template = BuiltInTemplates.TIGHT_WORD,
            timeMs = 10L
        )
        assertTrue(state.isGroupVisible)
        assertEquals(1f, state.groupAlpha, 0.0001f)
        assertEquals(1f, state.groupScale, 0.0001f)
        val ws = state.wordStates.single()
        assertTrue(ws.visible)
        assertEquals(1f, ws.alpha, 0.0001f)
        assertEquals(1f, ws.scale, 0.0001f)
        assertEquals(0f, ws.translateX, 0.0001f)
        assertEquals(0f, ws.translateY, 0.0001f)

        val check = CaptionTimingChecker.checkWords("TightCheck", words, BuiltInTemplates.TIGHT_WORD)
        assertTrue("Tight Word timing violations: ${check.violations}", check.violations.isEmpty())
    }

    @Test
    fun lookChanges_doNotAlterGroupingTimingOrPosition_forCleanSubtitleAndTightWord() {
        val sampleWords = listOf(
            Word("Well", 0L, 180L),
            Word("ehm..", 200L, 420L),
            Word("this", 800L, 950L),
            Word("is", 970L, 1080L),
            Word("the", 1100L, 1220L),
            Word("test.", 1250L, 1550L)
        )
        val clip = Clip(id = "c1", title = "T", startMs = 0L, endMs = 2000L, words = sampleWords)
        val defaultSettings = CaptionSettings()

        for (tpl in listOf(BuiltInTemplates.CLEAN_SUBTITLE, BuiltInTemplates.TIGHT_WORD)) {
            val baseOverrides = CaptionStyleOverrides(templateId = tpl.id)
            val lookChangedOverrides = CaptionStyleOverrides(
                templateId = tpl.id,
                textColor = 0xFF22C55EL,
                sizeScale = 1.45f,
                shadow = BuiltInTemplates.TIGHT_WORD_READABILITY_SHADOW
            )

            val baseBehavior = defaultSettings.resolveBehavior(overrides = baseOverrides)
            val lookBehavior = defaultSettings.resolveBehavior(overrides = lookChangedOverrides)
            assertEquals(baseBehavior, lookBehavior)

            assertEquals(
                CaptionRenderer.resolveEffectivePositionY(tpl, baseBehavior, baseOverrides),
                CaptionRenderer.resolveEffectivePositionY(tpl, lookBehavior, lookChangedOverrides),
                0.0001f
            )
            assertEquals(0.50f, CaptionRenderer.resolveEffectivePositionY(tpl, baseBehavior, baseOverrides), 0.0001f)

            val baseGroups = CaptionGrouper.group(sampleWords, tpl, behavior = baseBehavior)
            val lookGroups = CaptionGrouper.group(sampleWords, tpl, behavior = lookBehavior)
            assertEquals(baseGroups, lookGroups)

            // Look changes (color, size, shadow) still invalidate export hash
            val h1 = computeClipSettingsHash(
                clip,
                JobSettings(captionSettings = defaultSettings.copy(templateId = tpl.id), captionStyleOverrides = baseOverrides)
            )
            val h2 = computeClipSettingsHash(
                clip,
                JobSettings(captionSettings = defaultSettings.copy(templateId = tpl.id), captionStyleOverrides = lookChangedOverrides)
            )
            assertNotEquals(h1, h2)
        }
    }
}
