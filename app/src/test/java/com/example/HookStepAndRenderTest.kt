package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.os.Looper
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.CaptionSettings
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.HookEntranceAnimation
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.wizardSteps
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.HookScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class HookStepAndRenderTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(
                app,
                Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
            )
        }
        WorkManager.getInstance(app).cancelAllWork()
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
    }

    private fun sampleWords(): List<Word> = listOf(
        Word("Stop", 100L, 450L, emoji = "🛑", isSuggestedHighlight = true),
        Word("scrolling", 500L, 950L),
        Word("right", 1000L, 1300L),
        Word("now", 1350L, 1800L, emoji = "🔥")
    )

    private fun prepareViewModelWithHookClip(
        analysis: GeminiClipAnalysis = GeminiClipAnalysis(
            status = GeminiAnalysisStatus.READY,
            hooks = listOf(
                "3 secrets they hide",
                "Stop scrolling right now",
                "Nobody talks about this"
            )
        )
    ): MainViewModel {
        val vm = MainViewModel(app)
        val video = DeviceVideo(
            id = 55L,
            uri = "file:///tmp/hook_test.mp4",
            title = "Hook Test Video",
            durationMs = 15_000L,
            width = 1080,
            height = 1920,
            sizeBytes = 2048L,
            dateAdded = 1000L
        )
        vm.selectVideo(video)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val job = vm.currentJob.value!!
        val clip0 = job.clips.first()
        val expectedHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip0, job.settings)
        val updatedClip = clip0.copy(
            words = sampleWords(),
            transcriptHash = expectedHash,
            geminiAnalysis = analysis.copy(analyzedTranscriptHash = expectedHash)
        )
        vm.jobRepository.updateJobAndPersistImmediately(
            job.copy(clips = listOf(updatedClip), activeClipId = clip0.id, currentStepId = WizardStep.HOOK.id)
        )
        vm.goToStep(WizardStep.HOOK)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return vm
    }

    @Test
    fun wizardSteps_containsSixStepsWithHookBetweenLayoutAndExport() {
        assertEquals(6, wizardSteps.size)
        assertEquals(
            listOf(
                WizardStep.IMPORT,
                WizardStep.CUT,
                WizardStep.CAPTIONS,
                WizardStep.LAYOUT,
                WizardStep.HOOK,
                WizardStep.EXPORT
            ),
            wizardSteps
        )

        val vm = prepareViewModelWithHookClip()
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Hook").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_next_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_screen").assertIsDisplayed()

        composeTestRule.onNodeWithTag("hook_next_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("6 / 6").assertIsDisplayed()
        composeTestRule.onNodeWithTag("output_screen").assertIsDisplayed()
    }

    @Test
    fun hookTitleRenderer_respectsDurationSec_customStyling_andEntranceAnimations() {
        val hook = HookTitle(
            text = "Watch Until The End",
            enabled = true,
            durationSec = 3.5f,
            durationMode = HookTitleDuration.FirstSeconds(4),
            positionPreset = HookPositionPreset.MIDDLE,
            positionY = 0.48f,
            fontId = "montserrat_extrabold",
            textColor = 0xFFFFF066L,
            textGradientEndColor = 0xFFF97316L,
            sizeScale = 1.3f,
            opacity = 0.85f,
            boxEnabled = true,
            boxColor = 0xFF2563EBL,
            boxGradientEndColor = 0xFF06B6D4L,
            boxCornerRadiusDp = 20f,
            entranceAnimation = HookEntranceAnimation.POP,
            useCustomStyling = true
        )

        assertTrue(HookTitleRenderer.isVisibleAt(hook, 0L))
        assertTrue(HookTitleRenderer.isVisibleAt(hook, 3490L))
        assertFalse(HookTitleRenderer.isVisibleAt(hook, 3501L))

        val bmp = Bitmap.createBitmap(540, 960, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val boundsStart = HookTitleRenderer.drawHookTitleAndGetBounds(
            context = app,
            canvas = canvas,
            hookTitle = hook,
            timeMs = 150L,
            frameW = 540,
            frameH = 960
        )
        assertNotNull(boundsStart)
        assertTrue(boundsStart!!.centerY() in 380f..560f)

        val noBoxHook = hook.copy(boxEnabled = false, entranceAnimation = HookEntranceAnimation.NONE)
        val boundsNoBox = HookTitleRenderer.drawHookTitleAndGetBounds(
            context = app,
            canvas = canvas,
            hookTitle = noBoxHook,
            timeMs = 0L,
            frameW = 540,
            frameH = 960
        )
        assertNotNull(boundsNoBox)
    }

    @Test
    fun hookTitleAndCaptionWordsAndEmojis_neverCollideEvenAtSameVerticalPosition() {
        val template = BuiltInTemplates.getById("hormozi_classic")
        val settings = CaptionSettings(
            enabled = true,
            emojisEnabled = true,
            positionY = 0.50f
        )
        val overlappingHook = HookTitle(
            text = "This Secret Changed Everything",
            enabled = true,
            positionPreset = HookPositionPreset.CUSTOM,
            positionX = 0.5f,
            positionY = 0.50f,
            sizeScale = 1.2f,
            boxEnabled = true,
            useCustomStyling = true
        )

        val inspection = CaptionRenderer.inspectFrameLayoutAndEmojis(
            context = app,
            words = sampleWords(),
            template = template,
            settings = settings,
            timeMs = 1500L,
            frameW = 720,
            frameH = 1280,
            hookTitle = overlappingHook
        )

        val hookBounds = inspection.hookBounds
        assertNotNull("Expected non-null hook bounds", hookBounds)
        assertTrue("Expected caption word rects", inspection.wordRects.isNotEmpty())
        assertTrue("Expected active emoji placements", inspection.emojiPlacements.isNotEmpty())

        for (wordRect in inspection.wordRects) {
            assertFalse(
                "Hook $hookBounds overlapped word $wordRect",
                RectF.intersects(hookBounds!!, wordRect)
            )
        }
        for (ep in inspection.emojiPlacements) {
            assertFalse(
                "Hook $hookBounds overlapped emoji ${ep.bounds}",
                RectF.intersects(hookBounds!!, ep.bounds)
            )
            for (wordRect in inspection.wordRects) {
                assertFalse(
                    "Emoji ${ep.bounds} overlapped word $wordRect",
                    RectF.intersects(ep.bounds, wordRect)
                )
            }
        }
    }

    @Test
    fun hookScreen_tappableGeminiCards_none_manualInput_styleControls_andErrorState() {
        val vm = prepareViewModelWithHookClip(
            analysis = GeminiClipAnalysis(
                status = GeminiAnalysisStatus.READY,
                hooks = listOf("First viral hook", "Second viral hook")
            )
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                HookScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Pick Gemini card 0 (Text -> Ideas is open first, no vertical scrolling)
        composeTestRule.onNodeWithTag("hook_option_card_0").performClick()
        composeTestRule.waitForIdle()
        var hook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(hook.enabled)
        assertEquals("First viral hook", hook.text)

        // Choose "None"
        composeTestRule.onNodeWithTag("hook_option_none_card").performClick()
        composeTestRule.waitForIdle()
        hook = vm.currentJob.value!!.clips.first().hookTitle
        assertFalse(hook.enabled)

        // Type custom hook manually
        composeTestRule.onNodeWithTag("hook_text_input").performTextInput("My custom hook")
        composeTestRule.waitForIdle()
        hook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(hook.enabled)
        assertTrue(hook.text.contains("My custom hook"))

        // Change position preset to Bottom via Text -> Placement sub-tab
        composeTestRule.onNodeWithTag("hook_text_subtab_placement").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_pos_bottom").performClick()
        composeTestRule.waitForIdle()
        hook = vm.currentJob.value!!.clips.first().hookTitle
        assertEquals(HookPositionPreset.BOTTOM, hook.positionPreset)
        assertTrue(hook.positionY >= 0.70f)

        // Switch to Style tool for entrance animation, box style, and font picker
        composeTestRule.onNodeWithTag("hook_rail_style").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_entrance_slide").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(HookEntranceAnimation.SLIDE, vm.currentJob.value!!.clips.first().hookTitle.entranceAnimation)

        // Set Box behind text to None -> White -> Black
        composeTestRule.onNodeWithTag("hook_box_none_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(vm.currentJob.value!!.clips.first().hookTitle.boxEnabled)

        composeTestRule.onNodeWithTag("hook_box_white_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(vm.currentJob.value!!.clips.first().hookTitle.boxEnabled)

        // Open Font Picker Bottom Sheet
        composeTestRule.onNodeWithTag("hook_font_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("font_picker_sheet").assertIsDisplayed()
    }

    @Test
    fun hookScreen_showsRealGeminiErrorAndAllowsManualInput() {
        val vm = prepareViewModelWithHookClip(
            analysis = GeminiClipAnalysis(
                status = GeminiAnalysisStatus.ERROR,
                errorMessage = "Gemini API returned HTTP 429 rate limit exceeded"
            )
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                HookScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("hook_error_text")
            .assertIsDisplayed()
            .assertTextContains("Gemini API returned HTTP 429 rate limit exceeded")

        composeTestRule.onNodeWithTag("hook_text_input")
            .performTextInput("Manual hook after failure")
        composeTestRule.waitForIdle()

        val hook = vm.currentJob.value!!.clips.first().hookTitle
        assertTrue(hook.enabled)
        assertEquals("Manual hook after failure", hook.text)
    }
}
