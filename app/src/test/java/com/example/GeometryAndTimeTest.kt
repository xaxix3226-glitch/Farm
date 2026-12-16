package com.example

import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionGrouping
import com.example.domain.model.CaptionSettings
import com.example.domain.model.Clip
import com.example.domain.model.DisplayMode
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Word
import com.example.util.TimeUtil
import com.example.util.cropRect
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeometryAndTimeTest {

    @Test
    fun testTimeFormatting() {
        assertEquals("0:45", TimeUtil.formatMs(45_000L))
        assertEquals("2:30", TimeUtil.formatMs(150_000L))
        assertEquals("1:05:23", TimeUtil.formatMs(3923_000L))
    }

    @Test
    fun testDigitsParsing() {
        // Typing 10523 gives 1:05:23 -> (1*3600 + 5*60 + 23) * 1000 = 3923000 ms
        assertEquals(3923000L, TimeUtil.digitsToMs("10523"))
        assertEquals("1:05:23", TimeUtil.formatDigitsDisplay("10523"))

        // Typing 45 gives 0:45
        assertEquals(45000L, TimeUtil.digitsToMs("45"))
        assertEquals("0:45", TimeUtil.formatDigitsDisplay("45"))
    }

    @Test
    fun testCropRectPureFunction() {
        // Source 1920x1080 (16:9), target 1080x1920 (9:16)
        val rect = cropRect(
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            panX = 0.5f,
            panY = 0.5f,
            scale = 1.0f
        )

        // Must be clamped inside source
        assertTrue(rect.left >= 0f)
        assertTrue(rect.top >= 0f)
        assertTrue(rect.right <= 1920f)
        assertTrue(rect.bottom <= 1080f)

        // Aspect ratio must equal 9/16 = 0.5625
        val expectedAspect = 1080f / 1920f
        val actualAspect = rect.width / rect.height
        assertEquals(expectedAspect, actualAspect, 0.01f)
    }

    @Test
    fun testJobSerializationWithCaptions() {
        val json = Json { ignoreUnknownKeys = true }
        val job = Job(
            sourceUri = "content://media/123",
            sourceName = "Podcast.mp4",
            sourceDurationMs = 60000L,
            clips = listOf(
                Clip(
                    id = "c1",
                    title = "Intro",
                    startMs = 0L,
                    endMs = 15000L,
                    words = listOf(Word("Hello", 0L, 500L), Word("world", 600L, 1200L))
                )
            ),
            settings = JobSettings(
                resolution = "1080p",
                captionSettings = CaptionSettings(
                    enabled = true,
                    templateId = "highlight_box",
                    sizeScale = 1.2f
                )
            )
        )

        val str = json.encodeToString(job)
        val decoded = json.decodeFromString<Job>(str)
        assertEquals(job.sourceName, decoded.sourceName)
        assertEquals(1, decoded.clips.size)
        assertEquals(15000L, decoded.clips[0].endMs)
        assertEquals(2, decoded.clips[0].words.size)
        assertEquals("highlight_box", decoded.settings.captionSettings.templateId)
        assertEquals(1.2f, decoded.settings.captionSettings.sizeScale, 0.001f)
    }

    @Test
    fun testBuiltInTemplatesCount() {
        assertEquals(31, BuiltInTemplates.TEMPLATES.size)
        assertNotNull(BuiltInTemplates.getById("creator_clean"))
        assertNotNull(BuiltInTemplates.getById("bold_outline"))
        assertNotNull(BuiltInTemplates.getById("boxed_highlight"))
        assertNotNull(BuiltInTemplates.getById("karaoke"))
        assertNotNull(BuiltInTemplates.getById("pop_scale"))
        assertNotNull(BuiltInTemplates.getById("neon_glow"))
        assertNotNull(BuiltInTemplates.getById("gradient_fill"))
        assertNotNull(BuiltInTemplates.getById("minimal_lowercase"))
        assertNotNull(BuiltInTemplates.getById("impact_caps"))
        assertNotNull(BuiltInTemplates.getById("stacked_key_word"))
        assertNotNull(BuiltInTemplates.getById("typewriter"))
        assertNotNull(BuiltInTemplates.getById("slide_up"))
        assertNotNull(BuiltInTemplates.getById("sticker"))
        assertNotNull(BuiltInTemplates.getById("retro_comic"))
        assertNotNull(BuiltInTemplates.getById("editorial_italic"))
        assertNotNull(BuiltInTemplates.getById("calm_single_word"))
        assertNotNull(BuiltInTemplates.getById("yellow_word_highlight"))
        assertNotNull(BuiltInTemplates.getById("rounded_pop_word"))
        assertNotNull(BuiltInTemplates.getById("cyan_heavy_caps"))
        assertNotNull(BuiltInTemplates.getById("green_box_highlight"))
        assertNotNull(BuiltInTemplates.getById("neon_yellow_word"))
        assertNotNull(BuiltInTemplates.getById("typewriter_yellow_cursor"))
        assertNotNull(BuiltInTemplates.getById("chrome_glow_reveal"))
        assertNotNull(BuiltInTemplates.getById("red_glitch_spotlight"))
        assertNotNull(BuiltInTemplates.getById("blur_in_heavy_word"))
        assertNotNull(BuiltInTemplates.getById("handwritten_underline"))
        assertNotNull(BuiltInTemplates.getById("bouncy_black_word"))
        assertNotNull(BuiltInTemplates.getById("navy_on_white_halo"))
        assertNotNull(BuiltInTemplates.getById("build_up_fade"))
        assertNotNull(BuiltInTemplates.getById("clean_subtitle"))
        assertNotNull(BuiltInTemplates.getById("tight_word"))
    }

    @Test
    fun testCaptionGroupingDerived() {
        val words = listOf(
            Word("The", 0L, 200L),
            Word("secret", 250L, 600L),
            Word("plan", 650L, 850L),
            Word("here.", 900L, 1200L),
            Word("Nobody", 1800L, 2200L), // Gap > 400ms
            Word("tells", 2250L, 2500L),
            Word("you", 2550L, 2800L)
        )

        // ONE_WORD: each word is a group
        val oneWordGroups = CaptionGrouping.deriveGroups(words, DisplayMode.ONE_WORD)
        assertEquals(7, oneWordGroups.size)

        // FEW_WORDS (maxWords = 3): splits at punctuation or gap > 300ms while avoiding 1-word orphans
        val fewWordsGroups = CaptionGrouping.deriveGroups(words, DisplayMode.FEW_WORDS)
        assertEquals(3, fewWordsGroups.size)
        assertTrue(fewWordsGroups.all { it.words.size in 2..3 })

        val active = CaptionGrouping.findActiveGroup(fewWordsGroups, 400L)
        assertNotNull(active)
        assertEquals("The", active?.words?.first()?.text)
    }
}
