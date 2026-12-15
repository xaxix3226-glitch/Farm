package com.example.domain.caption

import com.example.domain.model.CaptionBehaviorSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Word
import com.example.domain.model.WordRevealMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuildUpFadeStyleTest {

    private val samplePhraseWords = listOf(
        Word("MY", 100L, 250L),
        Word("NAME", 300L, 500L),
        Word("IS", 520L, 650L),
        Word("NORVIDASS", 700L, 1100L),
        Word("WAIT", 2000L, 2200L),
        Word("WHERE", 2250L, 2450L),
        Word("ARE", 2500L, 2650L),
        Word("LITHUANIA", 2700L, 3200L)
    )

    @Test
    fun template_hasExpectedDefaults() {
        val tpl = BuiltInTemplates.BUILD_UP_FADE
        assertEquals(BuiltInTemplates.BUILD_UP_FADE_ID, tpl.id)
        assertEquals("Build-up fade", tpl.name)
        assertTrue(tpl.allCaps)
        assertEquals(1, tpl.maxLines)
        assertEquals(4, tpl.maxWords)
        assertEquals(0xFFFFFFFF, tpl.textColor)
        assertEquals(BuiltInTemplates.BUILD_UP_FADE_RED_COLOR, tpl.highlightColor)
        assertEquals(0xFF000000, tpl.outlineColor)
        assertTrue(tpl.shadow)
        assertEquals(WordRevealMode.WORD_BY_WORD, tpl.wordReveal)
        assertEquals(100L, tpl.wordFadeInDurMs)
        assertEquals(0.90f, tpl.entryStartScale, 0.001f)
        assertEquals(300L, tpl.exitHoldMs)
        assertEquals(100L, tpl.exitFadeMs)
        assertEquals(BuiltInTemplates.BUILD_UP_FADE_RED_COLOR, tpl.variantA.highlightColor)
        assertEquals(BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR, tpl.variantB.highlightColor)
    }

    @Test
    fun grouping_splitsIntoSingleLinesOfUpToFourWords() {
        val tpl = BuiltInTemplates.BUILD_UP_FADE
        val groups = CaptionGrouper.group(samplePhraseWords, tpl)

        assertEquals(2, groups.size)
        // Group 1: MY NAME IS NORVIDASS
        assertEquals(4, groups[0].words.size)
        assertEquals(1, groups[0].lines.size)
        assertEquals("MY NAME IS NORVIDASS", groups[0].lines[0].text)

        // Group 2: WAIT WHERE ARE LITHUANIA
        assertEquals(4, groups[1].words.size)
        assertEquals(1, groups[1].lines.size)
        assertEquals("WAIT WHERE ARE LITHUANIA", groups[1].lines[0].text)

        // Group 1 ends ~300ms after its last word (1100L + 300L = 1400L) since next group starts at 2000L
        assertEquals(1400L, groups[0].endMs)
    }

    @Test
    fun nextLineStarting_cutsEarlierLineNaturally() {
        val wordsWithShortGap = listOf(
            Word("MY", 100L, 250L),
            Word("NAME", 300L, 500L),
            Word("IS", 520L, 650L),
            Word("NORVIDASS", 700L, 1100L),
            Word("WAIT", 1250L, 1400L),
            Word("HERE", 1450L, 1600L)
        )
        val groups = CaptionGrouper.group(wordsWithShortGap, BuiltInTemplates.BUILD_UP_FADE)
        assertEquals(2, groups.size)
        // Next group starts at 1250L, so group 1 ends before 1250L without overlapping
        assertTrue(groups[0].endMs <= groups[1].startMs)
    }

    @Test
    fun wordsAppearWhenSpoken_andStayOnScreenLeftToRight() {
        val tpl = BuiltInTemplates.BUILD_UP_FADE
        val group = CaptionGrouper.group(samplePhraseWords.take(4), tpl)[0]

        // Before first word
        val at0 = CaptionTimeline.wordStatesAt(group, tpl, null, 50L)
        assertFalse(at0.wordStates[0].visible)
        assertFalse(at0.wordStates[1].visible)
        assertFalse(at0.wordStates[2].visible)
        assertFalse(at0.wordStates[3].visible)

        // Word 1 "MY" spoken at 100L
        val at100 = CaptionTimeline.wordStatesAt(group, tpl, null, 100L)
        assertTrue(at100.wordStates[0].visible)
        assertFalse(at100.wordStates[1].visible)
        assertFalse(at100.wordStates[2].visible)
        assertFalse(at100.wordStates[3].visible)

        // Word 2 "NAME" spoken at 300L -> "MY" STAYS visible!
        val at350 = CaptionTimeline.wordStatesAt(group, tpl, null, 350L)
        assertTrue(at350.wordStates[0].visible)
        assertTrue(at350.wordStates[1].visible)
        assertFalse(at350.wordStates[2].visible)
        assertFalse(at350.wordStates[3].visible)

        // Word 3 "IS" spoken at 520L -> "MY", "NAME" STAY visible!
        val at550 = CaptionTimeline.wordStatesAt(group, tpl, null, 550L)
        assertTrue(at550.wordStates[0].visible)
        assertTrue(at550.wordStates[1].visible)
        assertTrue(at550.wordStates[2].visible)
        assertFalse(at550.wordStates[3].visible)

        // Word 4 "NORVIDASS" spoken at 700L -> ALL 4 visible!
        val at800 = CaptionTimeline.wordStatesAt(group, tpl, null, 800L)
        assertTrue(at800.wordStates[0].visible)
        assertTrue(at800.wordStates[1].visible)
        assertTrue(at800.wordStates[2].visible)
        assertTrue(at800.wordStates[3].visible)

        // Word fade-in progress over 100ms
        assertEquals(0.90f, at100.wordStates[0].scale, 0.01f)
        val at200 = CaptionTimeline.wordStatesAt(group, tpl, null, 200L)
        assertEquals(1.0f, at200.wordStates[0].scale, 0.01f)
        assertEquals(1.0f, at200.wordStates[0].alpha, 0.01f)

        // Line exit fade-out over last 100ms before group end (1400L)
        val at1350 = CaptionTimeline.wordStatesAt(group, tpl, null, 1350L)
        assertTrue(at1350.groupAlpha in 0.01f..0.99f)
        assertTrue(at1350.wordStates[0].alpha in 0.01f..0.99f)

        // After group end
        val afterEnd = CaptionTimeline.wordStatesAt(group, tpl, null, 1420L)
        assertFalse(afterEnd.isGroupVisible)
    }

    @Test
    fun redVsGreenEmphasis_switchesGradientOnly_andPreservesGroupingAndTiming() {
        val tpl = BuiltInTemplates.BUILD_UP_FADE

        // Default Red gradient
        val redGrad = CaptionCustomizationPresets.resolveBuildUpFadeGradient(BuiltInTemplates.BUILD_UP_FADE_RED_COLOR)
        assertEquals(CaptionCustomizationPresets.BUILD_UP_FADE_RED_GRADIENT, redGrad)
        assertFalse(CaptionCustomizationPresets.isBuildUpFadeGreen(BuiltInTemplates.BUILD_UP_FADE_RED_COLOR))

        // Green gradient
        val greenGrad = CaptionCustomizationPresets.resolveBuildUpFadeGradient(BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR)
        assertEquals(CaptionCustomizationPresets.BUILD_UP_FADE_GREEN_GRADIENT, greenGrad)
        assertTrue(CaptionCustomizationPresets.isBuildUpFadeGreen(BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR))

        val redOverrides = CaptionStyleOverrides(
            templateId = BuiltInTemplates.BUILD_UP_FADE_ID,
            highlightColor = BuiltInTemplates.BUILD_UP_FADE_RED_COLOR,
            emphasisColor = BuiltInTemplates.BUILD_UP_FADE_RED_COLOR
        )
        val greenOverrides = CaptionStyleOverrides(
            templateId = BuiltInTemplates.BUILD_UP_FADE_ID,
            highlightColor = BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR,
            emphasisColor = BuiltInTemplates.BUILD_UP_FADE_GREEN_COLOR
        )

        val groupsRed = CaptionGrouper.group(samplePhraseWords, tpl)
        val groupsGreen = CaptionGrouper.group(samplePhraseWords, tpl)
        assertEquals(groupsRed.size, groupsGreen.size)
        for (i in groupsRed.indices) {
            assertEquals(groupsRed[i].startMs, groupsGreen[i].startMs)
            assertEquals(groupsRed[i].endMs, groupsGreen[i].endMs)
            assertEquals(groupsRed[i].lines, groupsGreen[i].lines)
        }

        // Timeline check
        val g0 = groupsRed[0]
        val times = listOf(100L, 200L, 400L, 700L, 1000L, 1350L)
        for (t in times) {
            val redState = CaptionTimeline.wordStatesAt(g0, tpl, redOverrides, t)
            val greenState = CaptionTimeline.wordStatesAt(g0, tpl, greenOverrides, t)
            assertEquals(redState.isGroupVisible, greenState.isGroupVisible)
            assertEquals(redState.groupAlpha, greenState.groupAlpha, 0.0001f)
            assertEquals(redState.wordStates.size, greenState.wordStates.size)
            for (k in redState.wordStates.indices) {
                assertEquals(redState.wordStates[k].visible, greenState.wordStates[k].visible)
                assertEquals(redState.wordStates[k].alpha, greenState.wordStates[k].alpha, 0.0001f)
                assertEquals(redState.wordStates[k].scale, greenState.wordStates[k].scale, 0.0001f)
            }
        }
    }
}
