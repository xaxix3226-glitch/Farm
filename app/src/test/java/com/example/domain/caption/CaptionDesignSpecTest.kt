package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.BackgroundMode
import com.example.domain.model.BoxOverride
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.TemplateVariantPair
import com.example.domain.model.UserSavedTemplate
import com.example.domain.model.Word
import com.example.domain.model.computeClipSettingsHash
import com.example.util.FontRef
import com.example.util.FontRepository
import com.example.util.SrtExporter
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CaptionDesignSpecTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun builtInTemplates_containsExact28TemplatesWithUniqueIdsAndVariants() {
        val expectedIds = listOf(
            "plain_phrase",
            "phrase_highlight",
            "phrase_box",
            "creator_clean",
            "bold_outline",
            "boxed_highlight",
            "karaoke",
            "pop_scale",
            "neon_glow",
            "minimal_lowercase",
            "impact_caps",
            "stacked_key_word",
            "typewriter",
            "slide_up",
            "sticker",
            "retro_comic",
            "editorial_italic",
            "calm_single_word",
            "yellow_word_highlight",
            "rounded_pop_word",
            "cyan_heavy_caps",
            "neon_yellow_word",
            "chrome_glow_reveal",
            "red_glitch_spotlight",
            "blur_in_heavy_word",
            "handwritten_underline",
            "bouncy_black_word",
            "navy_on_white_halo",
            "build_up_fade",
            "clean_subtitle",
            "tight_word"
        )
        assertEquals(31, BuiltInTemplates.TEMPLATES.size)
        assertEquals(expectedIds, BuiltInTemplates.TEMPLATES.map { it.id })
        assertEquals(31, BuiltInTemplates.TEMPLATES.map { it.name }.toSet().size)

        for (tpl in BuiltInTemplates.TEMPLATES) {
            assertTrue("${tpl.id} must define non-blank samplePhrase", tpl.samplePhrase.isNotBlank())
            assertTrue(
                "${tpl.id} must have shadow enabled for legibility",
                tpl.shadow || tpl.usesPdfTimingSpec || tpl.box != null || tpl.id == BuiltInTemplates.TIGHT_WORD_ID
            )
            assertNotEquals(
                "${tpl.id} must define distinct A and B variants",
                tpl.variantA,
                tpl.variantB
            )
            assertTrue("${tpl.id} maxLines must be 1 or 2", tpl.maxLines in 1..2)
        }

        // Single-word template uses SINGLE_WORD groupMode and 1 word/line
        assertEquals(CaptionGroupMode.SINGLE_WORD, BuiltInTemplates.CALM_SINGLE_WORD.groupMode)
        assertEquals(1, BuiltInTemplates.CALM_SINGLE_WORD.maxWords)
        assertEquals(1, BuiltInTemplates.CALM_SINGLE_WORD.maxLines)

        // Legacy ID aliases resolve cleanly to new canonical templates
        assertEquals("creator_clean", BuiltInTemplates.getById("classic_subtitle").id)
        assertEquals("boxed_highlight", BuiltInTemplates.getById("pill").id)
        assertEquals("bold_outline", BuiltInTemplates.getById("yellow_keyword").id)
        assertEquals("pop_scale", BuiltInTemplates.getById("bounce_talk").id)
        assertEquals("neon_glow", BuiltInTemplates.getById("neon").id)
        assertEquals("stacked_key_word", BuiltInTemplates.getById("typographic").id)
        assertEquals("calm_single_word", BuiltInTemplates.getById("single_word_calm").id)
        assertEquals("retro_comic", BuiltInTemplates.getById("comic").id)
        assertEquals("editorial_italic", BuiltInTemplates.getById("editorial").id)
        assertEquals("slide_up", BuiltInTemplates.getById("banner").id)
    }

    @Test
    fun builtInTemplates_allFontRefsAreRegisteredInBundledFontsAndMappedToExistingTtfFiles() {
        val bundledIds = FontRepository.BUNDLED_FONTS.map { it.id }.toSet()
        val fontDirCandidates = listOf(
            File("app/src/main/res/font"),
            File("src/main/res/font")
        )
        val fontDir = fontDirCandidates.firstOrNull { it.exists() && it.isDirectory }
        val resFontBaseNames = fontDir?.listFiles()
            ?.map { it.nameWithoutExtension.lowercase() }
            ?.toSet()
            ?: emptySet()

        val synthesizedWeightMap = mapOf(
            FontRef.INTER_EXTRABOLD to "inter_bold",
            FontRef.INTER_SEMIBOLD to "inter_bold",
            FontRef.POPPINS_EXTRABOLD to "poppins_bold",
            FontRef.POPPINS_SEMIBOLD to "poppins_bold",
            FontRef.MONTSERRAT_BLACK to "montserrat_extrabold",
            FontRef.MONTSERRAT_SEMIBOLD_ITALIC to "montserrat",
            FontRef.FREDOKA_SEMIBOLD to "fredoka",
            FontRef.DM_SANS_MEDIUM to "dm_sans",
            FontRef.JETBRAINS_MONO_BOLD to "jetbrains_mono"
        )

        for (tpl in BuiltInTemplates.TEMPLATES) {
            assertTrue(
                "Template ${tpl.id} fontRef '${tpl.fontRef}' must be in FontRepository.BUNDLED_FONTS",
                tpl.fontRef in bundledIds
            )
            if (resFontBaseNames.isNotEmpty()) {
                val backingRes = synthesizedWeightMap[tpl.fontRef] ?: tpl.fontRef
                assertTrue(
                    "Template ${tpl.id} backing font '$backingRes.ttf' missing from res/font",
                    backingRes in resFontBaseNames
                )
            }
        }
    }

    @Test
    fun captionSettings_removePunctuationDefaultAndClipHashSensitivity() {
        val defaultSettings = CaptionSettings()
        assertTrue(defaultSettings.isRemovePunctuationEnabled(overrides = null, templateDefaultShowPunct = false))

        val explicitlyOff = defaultSettings.copy(removePunctuation = false, showPunctuation = true)
        assertFalse(explicitlyOff.isRemovePunctuationEnabled(overrides = null, templateDefaultShowPunct = false))

        val overriddenOn = explicitlyOff.isRemovePunctuationEnabled(
            overrides = CaptionStyleOverrides(removePunctuation = true),
            templateDefaultShowPunct = true
        )
        assertTrue(overriddenOn)

        val clip = Clip(
            id = "clip-hash",
            title = "Clip",
            startMs = 0L,
            endMs = 3000L,
            words = listOf(Word("Hello,", 100L, 450L), Word("world!", 500L, 900L))
        )
        val baseJobSettings = JobSettings()
        val baseHash = computeClipSettingsHash(clip, baseJobSettings)

        val variantBHash = computeClipSettingsHash(
            clip,
            baseJobSettings.copy(
                captionSettings = baseJobSettings.captionSettings.copy(activeVariantId = "B")
            )
        )
        assertNotEquals(baseHash, variantBHash)

        val removePunctOffHash = computeClipSettingsHash(
            clip,
            baseJobSettings.copy(
                captionSettings = baseJobSettings.captionSettings.copy(removePunctuation = false)
            )
        )
        assertNotEquals(baseHash, removePunctOffHash)

        val edgeSoftnessHash = computeClipSettingsHash(
            clip,
            baseJobSettings.copy(
                captionStyleOverrides = CaptionStyleOverrides(edgeSoftness = 45f)
            )
        )
        assertNotEquals(baseHash, edgeSoftnessHash)

        val glowHash = computeClipSettingsHash(
            clip,
            baseJobSettings.copy(
                captionStyleOverrides = CaptionStyleOverrides(
                    glowEnabled = true,
                    glowColor = 0xFF19D3FF,
                    glowStrength = 70f
                )
            )
        )
        assertNotEquals(baseHash, glowHash)
    }

    @Test
    fun srtExporter_honorsRemovePunctuationSettingConsistentlyWithGrouping() {
        val words = listOf(
            Word("Wait,", 100L, 420L),
            Word("don't", 460L, 760L),
            Word("spend", 800L, 1100L),
            Word("3.5,", 1140L, 1460L),
            Word("really?", 1500L, 1900L),
            Word("(now!)", 1940L, 2300L)
        )
        val clip = Clip(id = "c1", title = "SRT", startMs = 0L, endMs = 2600L, words = words)

        val defaultSrt = SrtExporter.buildSrt(clip, JobSettings())
        assertTrue(defaultSrt.contains("Wait"))
        assertFalse(defaultSrt.contains("Wait,"))
        assertTrue(defaultSrt.contains("don't"))
        assertTrue(defaultSrt.contains("3.5"))
        assertFalse(defaultSrt.contains("3.5,"))
        assertTrue(defaultSrt.contains("really?"))
        assertTrue(defaultSrt.contains("now!"))
        assertFalse(defaultSrt.contains("("))

        val rawPunctSrt = SrtExporter.buildSrt(
            clip,
            JobSettings(
                captionSettings = CaptionSettings(removePunctuation = false, showPunctuation = true)
            )
        )
        assertTrue(rawPunctSrt.contains("Wait,"))
        assertTrue(rawPunctSrt.contains("3.5,"))
        assertTrue(rawPunctSrt.contains("(now!)"))
    }

    @Test
    fun jobSerialization_roundTripsVariantsUserPresetsAndStyleControls() {
        val preset = UserSavedTemplate(
            id = "preset-1",
            name = "My Neon Look",
            baseTemplateId = "neon_glow",
            overrides = CaptionStyleOverrides(
                activeWordStyle = ActiveWordMode.COLOR,
                textColor = 0xFFFFFFFF,
                highlightColor = 0xFF19D3FF,
                edgeSoftness = 36f,
                glowEnabled = true,
                glowColor = 0xFF19D3FF,
                glowStrength = 75f,
                box = BoxOverride(
                    enabled = true,
                    mode = BackgroundMode.ROUNDED_BOX,
                    color = 0xFF0D0E11,
                    opacity = 0.7f,
                    cornerRadius = 0.015f,
                    padding = 0.02f
                ),
                removePunctuation = true
            ),
            createdAt = 123456789L
        )
        val job = Job(
            id = "job-1",
            name = "Demo",
            settings = JobSettings(
                captionSettings = CaptionSettings(
                    templateId = "neon_glow",
                    activeVariantId = "B",
                    removePunctuation = false,
                    templateVariants = mapOf(
                        "neon_glow" to TemplateVariantPair(
                            activeVariant = "B",
                            variantA = BuiltInTemplates.NEON_GLOW.variantA,
                            variantB = BuiltInTemplates.NEON_GLOW.variantB
                        )
                    )
                ),
                captionStyleOverrides = preset.overrides
            ),
            userSavedTemplates = listOf(preset),
            userSavedTemplatesJson = listOf(json.encodeToString(preset))
        )

        val encoded = json.encodeToString(job)
        val decoded = json.decodeFromString<Job>(encoded)

        assertEquals("neon_glow", decoded.settings.captionSettings.templateId)
        assertEquals("B", decoded.settings.captionSettings.activeVariantId)
        assertEquals(false, decoded.settings.captionSettings.removePunctuation)
        assertEquals(36f, decoded.settings.captionStyleOverrides.edgeSoftness!!, 0.01f)
        assertEquals(true, decoded.settings.captionStyleOverrides.glowEnabled)
        assertEquals(0xFF19D3FF, decoded.settings.captionStyleOverrides.glowColor)
        assertEquals(75f, decoded.settings.captionStyleOverrides.glowStrength!!, 0.01f)
        assertEquals(BackgroundMode.ROUNDED_BOX, decoded.settings.captionStyleOverrides.box?.mode)
        assertEquals(1, decoded.userSavedTemplates.size)
        assertEquals("My Neon Look", decoded.userSavedTemplates.first().name)
    }
}
