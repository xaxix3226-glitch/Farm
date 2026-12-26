package com.example.domain.model

import com.example.domain.transcription.PauseSensitivity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoTemplateTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    private fun sampleSourceJob(): Job {
        val clip = Clip(
            id = "clip-src",
            title = "Source clip",
            startMs = 12_000L,
            endMs = 45_000L,
            words = listOf(
                Word(text = "Hello", startMs = 0L, endMs = 400L),
                Word(text = "world", startMs = 450L, endMs = 900L)
            ),
            manualBreaks = ManualBreaks(forcedBreaks = setOf(1)),
            hasManualTranscriptEdits = true,
            pauseCuts = listOf(PauseCutEdit(id = "p1", startMs = 400L, endMs = 450L)),
            hookFlashes = listOf(HookFlash(id = "f1", startSec = 1.5f, colorArgb = 0xFFFF2020L, intensity = 0.9f)),
            textCards = listOf(TextCard(id = "tc1", startMs = 1000L, durationMs = 1200L, text = "SOURCE CARD")),
            captionStyleOverrides = CaptionStyleOverrides(
                templateId = "bold_impact",
                sizeScale = 1.35f,
                textColor = 0xFFFFFF00L,
                positionY = 0.72f
            ),
            hookTitle = HookTitle(
                text = "SOURCE HOOK TEXT",
                enabled = true,
                style = HookTitleStyle.YELLOW_BOX,
                fontId = "anton",
                sizeScale = 1.25f,
                textColor = 0xFF112233L,
                boxColor = 0xFFFFD400L,
                positionY = 0.22f,
                entranceAnimation = HookEntranceAnimation.POP
            ),
            layoutOverride = Layout.Canvas(
                window = VideoWindow(scale = 1.4f, panX = 0.3f, panY = 0.4f, cornerRadiusDp = 16f),
                background = Background.Blur(0.85f)
            ),
            colorOverride = ColorAdjustments(brightness = 0.2f, contrast = 0.3f, saturation = -0.1f, warmth = 0.4f, tint = -0.2f),
            audioOverride = AudioSettings(normalizeLoudness = false, volumePct = 130f, cleanAudio = true, cleanAudioMode = "Light")
        )
        return Job(
            id = "job-src",
            name = "Source Project",
            sourceUri = "content://src",
            clips = listOf(clip),
            activeClipId = clip.id,
            layoutApplyToAllClips = false,
            settings = JobSettings(
                captionsEnabled = true,
                customWords = "BrandX",
                captionSettings = CaptionSettings(
                    templateId = "bold_impact",
                    sizeScale = 1.35f,
                    quality = "base",
                    languageCode = "es",
                    mode = TranscriptionMode.ON_DEVICE_WHISPER,
                    syncMs = 80L
                ),
                textCardsEnabled = true,
                textCardsPace = "Fast",
                resolution = "1440p",
                aspect = AspectRatio.FOUR_FIVE,
                useHevc = true,
                encodingQuality = EncodingQualityPreset.MAX,
                pauseSensitivity = PauseSensitivity.TIGHT.name
            )
        )
    }

    private fun sampleTargetJob(): Job {
        val targetClip = Clip(
            id = "clip-dst",
            title = "Target clip",
            startMs = 2_000L,
            endMs = 19_000L,
            words = listOf(
                Word(text = "Keep", startMs = 0L, endMs = 300L),
                Word(text = "these", startMs = 350L, endMs = 650L),
                Word(text = "words", startMs = 700L, endMs = 1000L)
            ),
            manualBreaks = ManualBreaks(forcedJoins = setOf(1)),
            hasManualTranscriptEdits = true,
            pauseCuts = listOf(PauseCutEdit(id = "pdst", startMs = 300L, endMs = 350L)),
            hookFlashes = listOf(HookFlash(id = "fdst", startSec = 0.5f, colorArgb = 0xFF00FF00L, intensity = 0.5f)),
            textCards = listOf(TextCard(id = "tcdst", startMs = 500L, durationMs = 1000L, text = "KEEP CARD")),
            hookTitle = HookTitle(
                text = "TARGET HOOK TEXT",
                enabled = true,
                style = HookTitleStyle.WHITE_ON_BLACK_PILL,
                fontId = "inter",
                sizeScale = 1.0f,
                positionY = 0.16f
            ),
            layoutOverride = Layout.Canvas(
                window = VideoWindow(scale = 1.0f, panX = 0.5f, panY = 0.5f, cornerRadiusDp = 0f),
                background = Background.None
            )
        )
        return Job(
            id = "job-dst",
            name = "Target Project",
            sourceUri = "content://dst",
            clips = listOf(targetClip),
            activeClipId = targetClip.id,
            settings = JobSettings(
                customWords = "TargetName",
                captionSettings = CaptionSettings(
                    templateId = "creator_clean",
                    quality = "tiny",
                    languageCode = "en"
                ),
                resolution = "1080p",
                aspect = AspectRatio.NINE_SIXTEEN,
                pauseSensitivity = PauseSensitivity.GENTLE.name
            )
        )
    }

    @Test
    fun extractAndDefaults_layoutIsOffAndOverlaysAbsent() {
        val srcJob = sampleSourceJob()
        val settings = VideoTemplateMapper.extractStyleSettings(srcJob, srcJob.clips.first())
        val included = VideoTemplateMapper.availableGroups(settings)
        val template = VideoTemplate(
            name = "My Style",
            settings = settings,
            includedGroups = included
        )

        assertTrue(VideoTemplateGroup.CAPTIONS in included)
        assertTrue(VideoTemplateGroup.HOOK_STYLE in included)
        assertTrue(VideoTemplateGroup.BACKGROUND in included)
        assertTrue(VideoTemplateGroup.COLOR in included)
        assertTrue(VideoTemplateGroup.EFFECTS in included)
        assertTrue(VideoTemplateGroup.AUDIO in included)
        assertTrue(VideoTemplateGroup.EXPORT in included)
        assertTrue(VideoTemplateGroup.LAYOUT in included)
        assertFalse("Overlays do not exist in this project", VideoTemplateGroup.OVERLAYS in included)

        assertTrue(template.isGroupEnabled(VideoTemplateGroup.CAPTIONS))
        assertTrue(template.isGroupEnabled(VideoTemplateGroup.BACKGROUND))
        assertFalse("Layout must be OFF by default", template.isGroupEnabled(VideoTemplateGroup.LAYOUT))
    }

    @Test
    fun applyTemplate_neverOverwritesClipContent_andRespectsLayoutDefaultOff() {
        val srcJob = sampleSourceJob()
        val dstJob = sampleTargetJob()
        val settings = VideoTemplateMapper.extractStyleSettings(srcJob, srcJob.clips.first())
        val template = VideoTemplate(name = "Podcast Look", settings = settings)

        val result = VideoTemplateMapper.applyVideoTemplate(
            job = dstJob,
            template = template,
            applyToAllClips = true
        )

        val srcClip = dstJob.clips.first()
        val outClip = result.clips.first()

        // Content MUST remain untouched
        assertEquals(srcClip.startMs, outClip.startMs)
        assertEquals(srcClip.endMs, outClip.endMs)
        assertEquals(srcClip.words, outClip.words)
        assertEquals(srcClip.manualBreaks, outClip.manualBreaks)
        assertEquals(srcClip.hasManualTranscriptEdits, outClip.hasManualTranscriptEdits)
        assertEquals(srcClip.pauseCuts, outClip.pauseCuts)
        assertEquals(srcClip.hookFlashes, outClip.hookFlashes)
        assertEquals(srcClip.textCards, outClip.textCards)
        assertEquals("TargetName", result.settings.customWords)
        assertEquals("TARGET HOOK TEXT", outClip.hookTitle.text)
        assertEquals(true, outClip.hookTitle.enabled)

        // Enabled style groups MUST apply
        assertEquals("bold_impact", result.settings.captionSettings.templateId)
        assertEquals(1.35f, result.settings.captionSettings.sizeScale, 0.001f)
        assertEquals("base", result.settings.captionSettings.quality)
        assertEquals("es", result.settings.captionSettings.languageCode)
        assertEquals(HookTitleStyle.YELLOW_BOX, outClip.hookTitle.style)
        assertEquals("anton", outClip.hookTitle.fontId)
        assertEquals(0.4f, result.settings.colorAdjustments.warmth, 0.001f)
        assertEquals(true, result.settings.textCardsEnabled)
        assertEquals("Fast", result.settings.textCardsPace)
        assertEquals(130f, result.settings.audioSettings.volumePct, 0.001f)
        assertEquals(PauseSensitivity.TIGHT.name, result.settings.pauseSensitivity)
        assertEquals("1440p", result.settings.resolution)
        assertEquals(AspectRatio.FOUR_FIVE, result.settings.aspect)
        assertTrue(result.settings.useHevc)

        // Background applies, Layout framing stays untouched (OFF by default)
        val outLayout = outClip.layoutOverride as Layout.Canvas
        assertEquals(Background.Blur(0.85f), outLayout.background)
        assertEquals(1.0f, outLayout.window.scale, 0.001f)
        assertEquals(0f, outLayout.window.cornerRadiusDp, 0.001f)
    }

    @Test
    fun applyTemplate_respectsPerTemplateTogglesAndLayoutOn() {
        val srcJob = sampleSourceJob()
        val dstJob = sampleTargetJob()
        val settings = VideoTemplateMapper.extractStyleSettings(srcJob, srcJob.clips.first())
        val template = VideoTemplate(
            name = "Layout Only",
            settings = settings,
            enabledGroups = setOf(VideoTemplateGroup.LAYOUT)
        )

        val result = VideoTemplateMapper.applyVideoTemplate(
            job = dstJob,
            template = template,
            applyToAllClips = true
        )
        val outClip = result.clips.first()

        // Captions, hook, color, export must NOT change
        assertEquals("creator_clean", result.settings.captionSettings.templateId)
        assertEquals(HookTitleStyle.WHITE_ON_BLACK_PILL, outClip.hookTitle.style)
        assertEquals(0f, result.settings.colorAdjustments.warmth, 0.001f)
        assertEquals("1080p", result.settings.resolution)

        // Layout framing MUST apply, background stays target's Background.None
        val outLayout = outClip.layoutOverride as Layout.Canvas
        assertEquals(1.4f, outLayout.window.scale, 0.001f)
        assertEquals(16f, outLayout.window.cornerRadiusDp, 0.001f)
        assertEquals(Background.None, outLayout.background)
        assertNull(outClip.renderedSettingsHash)
    }

    @Test
    fun jsonRoundTrip_preservesTemplateAndToggles() {
        val srcJob = sampleSourceJob()
        val settings = VideoTemplateMapper.extractStyleSettings(srcJob, srcJob.clips.first())
        val original = VideoTemplate(
            name = "Saved Offline",
            settings = settings,
            enabledGroups = setOf(VideoTemplateGroup.CAPTIONS, VideoTemplateGroup.COLOR)
        )

        val encoded = json.encodeToString(listOf(original))
        val decoded = json.decodeFromString<List<VideoTemplate>>(encoded)

        assertEquals(1, decoded.size)
        val restored = decoded.first()
        assertEquals(original.id, restored.id)
        assertEquals("Saved Offline", restored.name)
        assertEquals(setOf(VideoTemplateGroup.CAPTIONS, VideoTemplateGroup.COLOR), restored.enabledGroups)
        assertEquals("bold_impact", restored.settings.captions?.templateId)
        assertNotEquals("SOURCE HOOK TEXT", restored.settings.hookStyle.toString())
        assertTrue(VideoTemplateGroup.OVERLAYS !in restored.displayGroups())
    }
}
