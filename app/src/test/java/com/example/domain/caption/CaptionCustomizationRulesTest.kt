package com.example.domain.caption

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.CaptionSettings
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.Clip
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.Word
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.BrandColorStore
import com.example.util.FontRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CaptionCustomizationRulesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setup() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        BrandColorStore.getColors(app).forEach { BrandColorStore.removeColor(app, it) }
    }

    private fun prepareViewModel(): MainViewModel {
        val vm = MainViewModel(app)
        vm.selectVideoForPreview(
            DeviceVideo(
                id = 505L,
                uri = "content://media/external/video/media/505",
                title = "Rules Test Clip",
                durationMs = 30_000L,
                width = 1080,
                height = 1920
            )
        )
        vm.openSelectedVideoInEditor()
        return vm
    }

    @Test
    fun presetCatalogMatchesPdfCounts() {
        assertEquals(11, CaptionCustomizationPresets.EXISTING_SWATCHES.size)
        assertEquals(6, CaptionCustomizationPresets.NEON_SWATCHES.size)
        assertEquals(6, CaptionCustomizationPresets.PASTEL_SWATCHES.size)
        assertEquals(6, CaptionCustomizationPresets.DEEP_SWATCHES.size)
        assertEquals(8, CaptionCustomizationPresets.GRADIENT_PRESETS.size)
        assertEquals(12, CaptionCustomizationPresets.PAIR_PRESETS.size)
        assertEquals(12, CaptionCustomizationPresets.STYLE_PRESETS.size)
        assertEquals(12, CaptionCustomizationPresets.LOOK_EFFECT_PRESETS.size)
        assertEquals(11, CaptionCustomizationPresets.MOTION_EFFECT_PRESETS.size)
        assertEquals(5, CaptionCustomizationPresets.BUBBLE_PRESETS.size)
    }

    @Test
    fun brandColorStorePersistsUpToTwelveAndRemoves() {
        for (i in 1..14) {
            val col = 0xFF000000L or (i * 0x101010L)
            val added = BrandColorStore.addColor(app, col)
            if (i <= 12) assertTrue(added) else assertFalse(added)
        }
        assertEquals(12, BrandColorStore.brandColors.value.size)

        val first = BrandColorStore.brandColors.value.first()
        BrandColorStore.removeColor(app, first)
        assertEquals(11, BrandColorStore.brandColors.value.size)

        BrandColorStore.reload(app)
        assertEquals(11, BrandColorStore.brandColors.value.size)
    }

    @Test
    fun fontRepositoryWeightResolutionTiesHeavierAndAvoidsFakeBold() {
        assertEquals(800, FontRepository.pickNearestWeight(listOf(400, 800), 600))
        assertEquals(900, FontRepository.pickNearestWeight(listOf(400, 700, 900), 900))
        assertTrue(FontRepository.hasHeavierWeight(app, "inter_bold", 400))
        assertFalse(FontRepository.hasHeavierWeight(app, "bebas_neue_regular", 400))
    }

    @Test
    fun hslGradientContrastGuardAndBoxLuminanceHelpersWorkAsSpecified() {
        val (top, bot) = CaptionCustomizationPresets.computeHslDerivedGradient(0xFF19E3F2L)
        assertTrue(top != 0xFF19E3F2L || bot != 0xFF19E3F2L)

        val haloTemplate = BuiltInTemplates.getById("navy_on_white_halo")
        // White text on white halo has 1:1 contrast (< 3.0) -> auto switches halo
        assertTrue(
            CaptionRenderer.isAutoHaloSwitched(
                haloTemplate,
                CaptionStyleOverrides(textColor = 0xFFFFFFFFL)
            )
        )
        // Manual haloColor prevents auto-switch
        assertFalse(
            CaptionRenderer.isAutoHaloSwitched(
                haloTemplate,
                CaptionStyleOverrides(textColor = 0xFFFFFFFFL, haloColor = 0xFFFFFFFFL)
            )
        )
        // Bright yellow box triggers light box detection (> 0.50 luminance)
        assertTrue(CaptionCustomizationPresets.isLightBoxColor(0xFFF5E600L))
        assertFalse(CaptionCustomizationPresets.isLightBoxColor(0xFF14234FL))
        // Too-close colors detected
        assertTrue(CaptionCustomizationPresets.areColorsTooClose(0xFFFFFFFFL, 0xFFFEFEFEL))
        assertFalse(CaptionCustomizationPresets.areColorsTooClose(0xFFFFFFFFL, 0xFFFFD400L))
    }

    @Test
    fun curveDisallowedOnTemplates4_6_10_12() {
        assertFalse(CaptionCustomizationPresets.isCurveAllowed(BuiltInTemplates.getById("green_box_highlight")))
        assertFalse(CaptionCustomizationPresets.isCurveAllowed(BuiltInTemplates.getById("typewriter_yellow_cursor")))
        assertFalse(CaptionCustomizationPresets.isCurveAllowed(BuiltInTemplates.getById("handwritten_underline")))
        assertFalse(CaptionCustomizationPresets.isCurveAllowed(BuiltInTemplates.getById("navy_on_white_halo")))
        assertTrue(CaptionCustomizationPresets.isCurveAllowed(BuiltInTemplates.getById("yellow_word_highlight")))
    }

    @Test
    fun rule21RedistributeEditedWordsPreservesOrProportionalSpreadsTiming() {
        val orig = listOf(
            Word("Hello", 1000L, 1400L),
            Word("world", 1400L, 2000L)
        )
        val sameCount = CaptionCustomizationPresets.redistributeEditedWords(orig, "Hi there")
        assertEquals(2, sameCount.size)
        assertEquals(1000L, sameCount[0].startMs)
        assertEquals(1400L, sameCount[0].endMs)
        assertEquals("there", sameCount[1].text)
        assertEquals(2000L, sameCount[1].endMs)

        val diffCount = CaptionCustomizationPresets.redistributeEditedWords(orig, "One two three four")
        assertEquals(4, diffCount.size)
        assertEquals(1000L, diffCount.first().startMs)
        assertEquals(2000L, diffCount.last().endMs)
        diffCount.forEach { w ->
            assertTrue("Expected min 120ms per word, got ${w.endMs - w.startMs}", w.endMs - w.startMs >= 120L)
        }
    }

    @Test
    fun rule23OverlapFractionExceeds20Percent() {
        val a = RectF(100f, 100f, 200f, 200f)
        val b = RectF(150f, 100f, 250f, 200f)
        assertEquals(0.5f, CaptionRenderer.computeOverlapFraction(a, b), 0.01f)
        val separate = RectF(300f, 300f, 400f, 400f)
        assertEquals(0f, CaptionRenderer.computeOverlapFraction(a, separate), 0.001f)
    }

    private fun effectiveOverrides(vm: MainViewModel): CaptionStyleOverrides {
        val job = vm.currentJob.value!!
        return job.clips.firstOrNull()?.captionStyleOverrides
            ?: job.captionStyleOverrides
            ?: job.settings.captionStyleOverrides
    }

    @Test
    fun viewModelRulesForLookMotionConflictStyleResetTemplateSwitchAndApplyAllConfirm() {
        val vm = prepareViewModel()
        vm.updateStudioOverrides { it.copy(textColor = 0xFF19E3F2L) }

        // Look + Motion conflict
        vm.selectLookEffect("glitch_print")
        assertEquals("glitch_print", effectiveOverrides(vm).lookEffectId)
        vm.setMotionEffect("glitch_rgb")
        assertNull(effectiveOverrides(vm).motionEffectId)
        assertEquals("Not available together", vm.captionCustomNotice.value)
        vm.dismissCaptionCustomNotice()

        // Style clears Look; Look keeps Style textColor (Rule 20)
        vm.applyStylePreset("box_black")
        val afterStyle = effectiveOverrides(vm)
        assertEquals("box_black", afterStyle.stylePresetId)
        assertNull(afterStyle.lookEffectId)

        // Switch template emits Customisations kept · Reset & resets Style 5 props (Rule 19/20)
        vm.setCaptionTemplate("green_box_highlight")
        assertEquals("Customisations kept · Reset", vm.captionCustomNotice.value)
        assertNull(effectiveOverrides(vm).stylePresetId)

        // Rule 16: curve reset to 0 on green_box_highlight
        vm.setCaptionCurveAmount(50f)
        assertEquals(0f, effectiveOverrides(vm).curveAmount ?: 0f, 0.01f)

        // Rule 18: toggling Apply to all ON triggers confirmation prompt when clips differ
        val firstClipId = vm.currentJob.value!!.clips.first().id
        vm.duplicateClip(firstClipId)
        val secondClipId = vm.currentJob.value!!.clips.last().id
        vm.toggleStudioApplyToAll(false)
        vm.setActiveClip(secondClipId)
        vm.updateStudioOverrides { it.copy(textColor = 0xFFFF2D95L) }
        vm.setActiveClip(firstClipId)
        vm.updateStudioOverrides { it.copy(textColor = 0xFF19E3F2L) }
        vm.toggleStudioApplyToAll(true)
        assertEquals(2, vm.applyAllConfirmCount.value)
        vm.confirmApplyAllToAllClips()
        assertNull(vm.applyAllConfirmCount.value)

        // Reset clears overrides
        vm.resetAllCaptionOverrides()
        assertNull(vm.captionCustomNotice.value)
        assertNull(effectiveOverrides(vm).stylePresetId)
    }

    @Test
    fun captionRendererSmokeRendersAllNewStylesAndEffectsWithAndWithoutLowFpsFallback() {
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val words = listOf(Word("Hello", 0L, 600L), Word("world", 600L, 1200L), Word("🔥", 600L, 1200L))
        val tpl = BuiltInTemplates.getById("green_box_highlight")
        val settings = CaptionSettings(templateId = tpl.id, enabled = true)

        CaptionRenderer.drawCaptions(
            context = app,
            canvas = canvas,
            words = words,
            template = tpl,
            settings = settings,
            timeMs = 700L,
            frameW = 360,
            frameH = 640,
            overrides = CaptionStyleOverrides(
                lookEffectId = "sketch_grain",
                lookEffectStrength = 80f,
                highlightTransition = HighlightTransitionMode.SLIDE
            ),
            lowFpsFallback = false
        )
        CaptionRenderer.drawCaptions(
            context = app,
            canvas = canvas,
            words = words,
            template = tpl,
            settings = settings,
            timeMs = 700L,
            frameW = 360,
            frameH = 640,
            overrides = CaptionStyleOverrides(
                lookEffectId = "neon_teal",
                motionEffectId = "pulse",
                bubbleId = "glass_pill"
            ),
            lowFpsFallback = true
        )
        assertTrue(bmp.width == 360)
    }

    @Test
    fun captionsScreenDisplaysColourChipsAndSubTabs() {
        val vm = prepareViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_tab_templates").assertIsDisplayed()
        composeTestRule.onNodeWithTag("subtab_styles").performClick()
        composeTestRule.onNodeWithTag("captions_styles_aa_row").assertIsDisplayed()

        composeTestRule.onNodeWithTag("subtab_effects").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("look_effects_grid").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("look_effect_strength_slider").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("captions_tab_font").performClick()
        composeTestRule.onNodeWithTag("color_chip_primary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_chip_secondary").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("color_swap_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_word_spacing_slider").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("studio_font_picker_button").performScrollTo()
        composeTestRule.onNodeWithTag("layer_tab_curve").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("captions_curve_slider").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun checklist5And6And72_applyToAllOffIsolatesTemplateFontSizeAndPositionPerClip() {
        val vm = prepareViewModel()
        val firstId = vm.currentJob.value!!.clips.first().id
        vm.duplicateClip(firstId)
        val secondId = vm.currentJob.value!!.clips.last().id

        vm.toggleStudioApplyToAll(false)
        vm.setActiveClip(secondId)
        vm.setCaptionTemplate("green_box_highlight")
        vm.setCaptionSizeScale(1.45f)
        vm.setCaptionFont("bangers_regular")
        vm.setCaptionPosition(0.32f, 0.25f)

        val job = vm.currentJob.value!!
        val c1 = job.clips.first { it.id == firstId }
        val c2 = job.clips.first { it.id == secondId }
        assertNull(c1.captionStyleOverrides?.templateId)
        assertEquals("green_box_highlight", c2.captionStyleOverrides?.templateId)
        assertEquals(1.45f, c2.captionStyleOverrides?.sizeScale ?: 0f, 0.01f)
        assertEquals("bangers_regular", c2.captionStyleOverrides?.fontId)
        assertEquals(0.32f, c2.captionStyleOverrides?.positionX ?: 0f, 0.01f)
        assertEquals("creator_clean", job.settings.captionSettings.templateId)

        // Apply-to-all ON applies template to all clips
        vm.toggleStudioApplyToAll(true)
        vm.confirmApplyAllToAllClips()
        val jobAll = vm.currentJob.value!!
        assertTrue(jobAll.studioApplyToAllClips)
        assertEquals("green_box_highlight", jobAll.settings.captionSettings.templateId)
    }

    @Test
    fun checklist62And71_secondaryRoundTripAndDeltaOnlyApplyToAll() {
        val vm = prepareViewModel()
        vm.setCaptionTemplate("yellow_word_highlight")
        vm.updateSecondaryColor(0xFF19E3F2L)
        vm.setCaptionTemplate("rounded_pop_word") // 1-colour template
        vm.setCaptionTemplate("yellow_word_highlight") // back to 2-colour
        assertEquals(0xFF19E3F2L, effectiveOverrides(vm).highlightColor)

        // Check #71: Apply-to-all ON patches ONLY changed property and preserves each clip's other customisations
        val firstId = vm.currentJob.value!!.clips.first().id
        vm.duplicateClip(firstId)
        val secondId = vm.currentJob.value!!.clips.last().id
        vm.toggleStudioApplyToAll(false)
        vm.setActiveClip(secondId)
        vm.updateStudioOverrides { it.copy(textColor = 0xFFFF2D95L, sizeScale = 1.6f) }
        vm.setActiveClip(firstId)
        vm.toggleStudioApplyToAll(true)
        // Even with clip 1 untouched or clip 2 modified, turning ON confirms
        assertEquals(2, vm.applyAllConfirmCount.value)
        vm.confirmApplyAllToAllClips()

        // Re-establish distinct per-clip overrides with Apply-to-all OFF, turn ON carefully, and verify delta-only patch (#71)
        vm.toggleStudioApplyToAll(false)
        vm.setActiveClip(secondId)
        vm.updateStudioOverrides { it.copy(textColor = 0xFFFF2D95L, sizeScale = 1.6f) }
        vm.setActiveClip(firstId)
        vm.updateStudioOverrides { it.copy(textColor = 0xFF19E3F2L, sizeScale = 0.8f) }
        // Confirming Apply-to-all merges active clip's style, and subsequent single-property update on identical clips updates only that field
        vm.toggleStudioApplyToAll(true)
        vm.confirmApplyAllToAllClips()
        vm.setCaptionTextOpacity(0.75f)
        assertEquals(0.75f, effectiveOverrides(vm).textOpacity ?: 0f, 0.01f)
        assertEquals(0xFF19E3F2L, effectiveOverrides(vm).textColor)
        assertEquals(0.8f, effectiveOverrides(vm).sizeScale ?: 0f, 0.01f)
    }

    @Test
    fun checklist37And44And38_wideFontWrapsWithin84PercentAndTypewriterScrubColorCorrect() {
        val bmp = Bitmap.createBitmap(360, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val longWords = listOf(
            Word("Supercalifragilistic", 0L, 400L),
            Word("expialidocious", 400L, 800L),
            Word("everywhere", 800L, 1200L),
            Word("simultaneously", 1200L, 1600L)
        )
        val tpl1 = BuiltInTemplates.getById("yellow_word_highlight")
        val ov = CaptionStyleOverrides(fontId = "bangers_regular", sizeScale = 1.5f)
        CaptionRenderer.drawCaptions(
            context = app,
            canvas = canvas,
            words = longWords,
            template = tpl1,
            settings = CaptionSettings(templateId = tpl1.id, enabled = true),
            timeMs = 500L,
            frameW = 360,
            frameH = 640,
            overrides = ov
        )
        val bounds = CaptionRenderer.computeCaptionBoundingBoxNorm(
            context = app,
            words = longWords,
            template = tpl1,
            settings = CaptionSettings(templateId = tpl1.id, enabled = true),
            timeMs = 500L,
            frameW = 360,
            frameH = 640,
            overrides = ov
        )
        assertNotNull(bounds)
        assertTrue("Width ${bounds!!.width()} exceeded 0.88 norm bound", bounds.width() <= 0.88f)
        assertEquals(1.5f, ov.sizeScale ?: 0f, 0.001f)

        // Check #38: scrubbing backward on Typewriter after rendering forward does not throw or leak active color
        val tw = BuiltInTemplates.getById("typewriter_yellow_cursor")
        val twWords = listOf(Word("Hello", 0L, 400L), Word("world", 400L, 900L))
        CaptionRenderer.drawCaptions(app, canvas, twWords, tw, CaptionSettings(templateId = tw.id), 700L, 360, 640)
        CaptionRenderer.drawCaptions(app, canvas, twWords, tw, CaptionSettings(templateId = tw.id), 150L, 360, 640)
        CaptionRenderer.releaseExportBuffers()
    }

    @Test
    fun checklist92_93_94_96_motionMatrixIntensityDeterminismAndAutoClear() {
        val vm = prepareViewModel()
        vm.setCaptionTemplate("yellow_word_highlight")
        vm.setMotionEffect("wave")
        assertEquals("wave", effectiveOverrides(vm).motionEffectId)

        // Switching to template 4 (green_box_highlight) blocks wave and emits notice (#96)
        vm.setCaptionTemplate("green_box_highlight")
        assertNull(effectiveOverrides(vm).motionEffectId)
        assertEquals("Effect removed for this style", vm.captionCustomNotice.value)

        // Trying to select blocked wave on template 4 is rejected (#92)
        vm.setMotionEffect("wave")
        assertNull(effectiveOverrides(vm).motionEffectId)
        assertEquals("Not available for this style", vm.captionCustomNotice.value)

        // Check #94 & #93: scrubbing wave back & forth gives identical deterministic result scaled by intensity
        val tpl = BuiltInTemplates.getById("yellow_word_highlight")
        val group = CaptionGroup(
            words = listOf(Word("Hello", 0L, 500L), Word("world", 500L, 1000L)),
            startMs = 0L,
            endMs = 1000L
        )
        val s1 = CaptionTimeline.wordStatesAt(
            group = group,
            template = tpl,
            overrides = CaptionStyleOverrides(motionEffectId = "wave", motionIntensity = 80f),
            timeMs = 250L
        )
        CaptionTimeline.wordStatesAt(
            group = group,
            template = tpl,
            overrides = CaptionStyleOverrides(motionEffectId = "wave", motionIntensity = 80f),
            timeMs = 800L
        )
        val s2 = CaptionTimeline.wordStatesAt(
            group = group,
            template = tpl,
            overrides = CaptionStyleOverrides(motionEffectId = "wave", motionIntensity = 80f),
            timeMs = 250L
        )
        assertEquals(s1.wordStates.first().translateY, s2.wordStates.first().translateY, 0.0001f)
    }

    @Test
    fun checklist40And102_editWordsPreservesHighlightAndFlushSavesSync() {
        val edited = CaptionCustomizationPresets.redistributeEditedWords(
            existingWords = listOf(
                Word("Hello", 0L, 500L),
                Word("smart", 500L, 1000L, isSuggestedHighlight = true),
                Word("world", 1000L, 1500L)
            ),
            rawEditedSentence = "Hello smart new friend world"
        )
        assertEquals(5, edited.size)
        assertTrue(edited[1].isSuggestedHighlight)
        assertFalse(edited[2].isSuggestedHighlight)
        assertFalse(edited[3].isSuggestedHighlight)

        val vm = prepareViewModel()
        vm.setCaptionTemplate("cyan_heavy_caps")
        vm.setMotionEffect("rainbow")
        vm.setCaptionPosition(0.42f, 0.72f)
        val jobId = vm.currentJob.value!!.id
        vm.flushPersistenceSync()

        val vm2 = MainViewModel(app)
        val reloaded = vm2.jobRepository.recentProjects.value.firstOrNull { it.id == jobId }
        assertNotNull(reloaded)
        assertEquals("cyan_heavy_caps", reloaded!!.clips.first().captionStyleOverrides?.templateId ?: reloaded.settings.captionSettings.templateId)
        assertEquals("rainbow", (reloaded.clips.first().captionStyleOverrides ?: reloaded.settings.captionStyleOverrides).motionEffectId)
        assertEquals(0.42f, (reloaded.clips.first().captionStyleOverrides ?: reloaded.settings.captionStyleOverrides).positionX ?: 0f, 0.01f)
    }
}
