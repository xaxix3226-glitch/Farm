package com.example.domain.caption

import com.example.domain.model.CaptionBehaviorSettings
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.util.SrtExporter
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptionLookBehaviorSeparationTest {

    private val sampleWords = listOf(
        Word("Stop", 0L, 280L),
        Word("scrolling", 290L, 640L, isSuggestedHighlight = true),
        Word("right", 650L, 920L),
        Word("now,", 930L, 1240L),
        Word("this", 1580L, 1820L),
        Word("is", 1830L, 2020L),
        Word("huge!", 2030L, 2450L, style = WordStyle(isKey = true, textColor = 0xFFFF3B30L))
    )

    @Test
    fun resolveBehavior_isIdenticalAcrossAllTemplatesStylesEffectsAndRedVsGreen() {
        val settings = CaptionSettings(
            wordsPerCaption = 3,
            syncMs = 40L,
            positionX = 0.45f,
            positionY = 0.68f,
            removePunctuation = false,
            behavior = CaptionBehaviorSettings(
                wordsPerCaption = 3,
                maxWords = 3,
                syncMs = 40L,
                positionX = 0.45f,
                positionY = 0.68f,
                removePunctuation = false,
                highlightTransition = HighlightTransitionMode.SLIDE,
                motionEffectId = "wave",
                motionIntensity = 65f
            )
        )
        val baseline = settings.resolveBehavior()

        for (template in BuiltInTemplates.TEMPLATES) {
            val withTemplate = settings.resolveBehavior(
                overrides = CaptionStyleOverrides(templateId = template.id)
            )
            assertEquals("Template ${template.id} altered behavior", baseline, withTemplate)
        }

        for (stylePreset in CaptionCustomizationPresets.STYLE_PRESETS) {
            val withStyle = settings.resolveBehavior(
                overrides = CaptionStyleOverrides(stylePresetId = stylePreset.id)
            )
            assertEquals("Style ${stylePreset.id} altered behavior", baseline, withStyle)
        }

        for (look in CaptionCustomizationPresets.LOOK_EFFECT_PRESETS) {
            val withLook = settings.resolveBehavior(
                overrides = CaptionStyleOverrides(lookEffectId = look.id, lookEffectStrength = 85f)
            )
            assertEquals("Look ${look.id} altered behavior", baseline, withLook)
        }

        for (bubble in CaptionCustomizationPresets.BUBBLE_PRESETS) {
            val withBubble = settings.resolveBehavior(
                overrides = CaptionStyleOverrides(bubbleId = bubble.id)
            )
            assertEquals("Bubble ${bubble.id} altered behavior", baseline, withBubble)
        }

        val redOverride = settings.resolveBehavior(
            overrides = CaptionStyleOverrides(
                highlightColor = 0xFFFF3B30L,
                emphasisColor = 0xFFFF3B30L,
                textColor = 0xFFFFFFFFL
            )
        )
        val greenOverride = settings.resolveBehavior(
            overrides = CaptionStyleOverrides(
                highlightColor = 0xFF22C55EL,
                emphasisColor = 0xFF22C55EL,
                textColor = 0xFFFFFFFFL
            )
        )
        assertEquals(baseline, redOverride)
        assertEquals(baseline, greenOverride)
    }

    @Test
    fun captionGrouper_withBehavior_isIdenticalAcrossTemplatesAndRedVsGreen() {
        val behavior = CaptionBehaviorSettings(
            wordsPerCaption = 3,
            maxWords = 3,
            syncMs = 25L,
            removePunctuation = true
        )

        val baselineTpl = BuiltInTemplates.CREATOR_CLEAN
        val baselineGroups = CaptionGrouper.group(
            words = sampleWords,
            template = baselineTpl,
            behavior = behavior
        )

        val representativeTemplates = listOf(
            "creator_clean",
            "calm_single_word",
            "typewriter_yellow_cursor",
            "stacked_key_word",
            "green_box_highlight",
            "yellow_word_highlight",
            "red_glitch_spotlight"
        )
        for (tplId in representativeTemplates) {
            val tpl = BuiltInTemplates.getById(tplId)
            val grouped = CaptionGrouper.group(
                words = sampleWords,
                template = tpl,
                behavior = behavior
            )
            assertEquals("Group count changed for template $tplId", baselineGroups.size, grouped.size)
            for (i in baselineGroups.indices) {
                assertEquals(baselineGroups[i].startMs, grouped[i].startMs)
                assertEquals(baselineGroups[i].endMs, grouped[i].endMs)
                assertEquals(baselineGroups[i].lines, grouped[i].lines)
                assertEquals(
                    baselineGroups[i].words.map { it.text to (it.startMs to it.endMs) },
                    grouped[i].words.map { it.text to (it.startMs to it.endMs) }
                )
            }
        }

        val redWords = sampleWords.map {
            if (it.style?.isKey == true || it.isSuggestedHighlight) {
                it.copy(style = (it.style ?: WordStyle()).copy(isKey = true, textColor = 0xFFFF3B30L))
            } else it
        }
        val greenWords = sampleWords.map {
            if (it.style?.isKey == true || it.isSuggestedHighlight) {
                it.copy(style = (it.style ?: WordStyle()).copy(isKey = true, textColor = 0xFF22C55EL))
            } else it
        }
        val redGroups = CaptionGrouper.group(
            words = redWords,
            template = BuiltInTemplates.getById("green_box_highlight"),
            behavior = behavior
        )
        val greenGroups = CaptionGrouper.group(
            words = greenWords,
            template = BuiltInTemplates.getById("green_box_highlight"),
            behavior = behavior
        )
        assertEquals(redGroups.size, greenGroups.size)
        for (i in redGroups.indices) {
            assertEquals(redGroups[i].startMs, greenGroups[i].startMs)
            assertEquals(redGroups[i].endMs, greenGroups[i].endMs)
            assertEquals(redGroups[i].lines.map { it.text }, greenGroups[i].lines.map { it.text })
            assertEquals(redGroups[i].words.map { it.text }, greenGroups[i].words.map { it.text })
        }
    }

    @Test
    fun captionTimeline_withBehavior_producesIdenticalTimingAndMotionAcrossStylesAndColors() {
        val behavior = CaptionBehaviorSettings(
            wordsPerCaption = 3,
            maxWords = 3,
            syncMs = 0L,
            highlightTransition = HighlightTransitionMode.SMOOTH,
            motionEffectId = "glitch_rgb",
            motionIntensity = 75f
        )
        val group = CaptionGrouper.group(
            words = sampleWords.take(4),
            template = BuiltInTemplates.CREATOR_CLEAN,
            behavior = behavior
        ).first()

        val templates = listOf(
            "creator_clean",
            "calm_single_word",
            "typewriter_yellow_cursor",
            "stacked_key_word",
            "green_box_highlight"
        )
        val sampleTimes = listOf(50L, 350L, 700L, 1050L)

        for (tMs in sampleTimes) {
            val baseState = CaptionTimeline.wordStatesAt(
                group = group,
                template = BuiltInTemplates.CREATOR_CLEAN,
                overrides = CaptionStyleOverrides(
                    lookEffectId = "glitch_print",
                    highlightColor = 0xFFFF3B30L,
                    emphasisColor = 0xFFFF3B30L
                ),
                timeMs = tMs,
                behavior = behavior
            )

            for (tplId in templates) {
                val otherState = CaptionTimeline.wordStatesAt(
                    group = group,
                    template = BuiltInTemplates.getById(tplId),
                    overrides = CaptionStyleOverrides(
                        lookEffectId = "neon_teal",
                        highlightColor = 0xFF22C55EL,
                        emphasisColor = 0xFF22C55EL
                    ),
                    timeMs = tMs,
                    behavior = behavior
                )
                assertEquals(baseState.isGroupVisible, otherState.isGroupVisible)
                assertEquals(baseState.activeWordIndex, otherState.activeWordIndex)
                assertEquals(baseState.groupAlpha, otherState.groupAlpha, 0.0001f)
                assertEquals(baseState.groupScale, otherState.groupScale, 0.0001f)
                assertEquals(baseState.groupTranslateY, otherState.groupTranslateY, 0.0001f)
                assertEquals(baseState.wordStates.size, otherState.wordStates.size)
                for (wIdx in baseState.wordStates.indices) {
                    val bw = baseState.wordStates[wIdx]
                    val ow = otherState.wordStates[wIdx]
                    assertEquals(bw.visible, ow.visible)
                    assertEquals(bw.effectiveStartMs, ow.effectiveStartMs)
                    assertEquals(bw.effectiveEndMs, ow.effectiveEndMs)
                    assertEquals(bw.alpha, ow.alpha, 0.0001f)
                    assertEquals(bw.scale, ow.scale, 0.0001f)
                    assertEquals(bw.translateX, ow.translateX, 0.0001f)
                    assertEquals(bw.translateY, ow.translateY, 0.0001f)
                    assertEquals(bw.colorBlendFraction, ow.colorBlendFraction, 0.0001f)
                }
            }
        }
    }

    @Test
    fun srtExporter_ignoresStyleAndColorChanges() {
        val clipRed = Clip(
            id = "clip_red",
            title = "Clip Red",
            startMs = 0L,
            endMs = 3000L,
            words = sampleWords,
            captionStyleOverrides = CaptionStyleOverrides(
                templateId = "red_glitch_spotlight",
                highlightColor = 0xFFFF3B30L,
                emphasisColor = 0xFFFF3B30L
            )
        )
        val clipGreen = Clip(
            id = "clip_green",
            title = "Clip Green",
            startMs = 0L,
            endMs = 3000L,
            words = sampleWords,
            captionStyleOverrides = CaptionStyleOverrides(
                templateId = "calm_single_word",
                highlightColor = 0xFF22C55EL,
                emphasisColor = 0xFF22C55EL
            )
        )
        val settings = JobSettings(
            captionSettings = CaptionSettings(
                behavior = CaptionBehaviorSettings(wordsPerCaption = 3, maxWords = 3, removePunctuation = true)
            )
        )
        val srtRed = SrtExporter.buildSrt(clipRed, settings)
        val srtGreen = SrtExporter.buildSrt(clipGreen, settings)
        assertEquals(srtRed, srtGreen)
    }
}
