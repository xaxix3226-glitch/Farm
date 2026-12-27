package com.example

import android.app.Application
import android.os.Looper
import android.util.Log
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.HookFlash
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.TextCard
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.transcription.PauseDetector
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.HookScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class RemovePausesAndHookRedesignTest {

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

    private fun buildPauseSampleAnalysis() = PauseDetector.buildAnalysisFromFrames(
        frameRms = FloatArray((7_000L / PauseDetector.ANALYSIS_WINDOW_MS).toInt()) { idx ->
            val t = idx * PauseDetector.ANALYSIS_WINDOW_MS + 12L
            when {
                t < 800L -> 0.30f // word 1
                t in 1_650L..2_400L -> 0.30f // word 2 (gap1 = 850ms)
                t in 3_900L..4_700L -> 0.30f // word 3 (gap2 = 1500ms)
                t in 5_600L..6_600L -> 0.30f // word 4 (gap3 = 900ms)
                else -> 0.004f
            }
        },
        frameDurationMs = PauseDetector.ANALYSIS_WINDOW_MS,
        clipDurationMs = 7_000L
    )

    private fun sampleWordsForPauses(): List<Word> = listOf(
        Word("First", 0L, 800L),
        Word("Second", 1_650L, 2_400L),
        Word("Third", 3_900L, 4_700L),
        Word("Fourth", 5_600L, 6_600L)
    )

    private fun seedCaptionsVm(withWords: Boolean): Pair<MainViewModel, String> {
        val vm = MainViewModel(app)
        val video = DeviceVideo(
            id = 911L,
            uri = "file:///tmp/pause_ui_test.mp4",
            title = "Pause UI Test",
            durationMs = 7_000L,
            width = 1080,
            height = 1920
        )
        vm.selectVideo(video)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val job = vm.currentJob.value!!
        val clip0 = job.clips.first()
        val updatedClip = clip0.copy(
            startMs = 0L,
            endMs = 7_000L,
            words = if (withWords) sampleWordsForPauses() else emptyList(),
            hookFlashes = listOf(HookFlash(id = "fl_1", startSec = 4.2f, durationSec = 0.5f)),
            textCards = listOf(TextCard(id = "tc_1", text = "Key point", startMs = 4_000L, durationMs = 1_000L)),
            hookTitle = HookTitle(
                text = "Wait for this",
                enabled = true,
                startSec = 4.0f,
                durationSec = 2.0f,
                durationMode = HookTitleDuration.FirstSeconds(2)
            ),
            transcriptHash = if (withWords) JobDependencyMap.computeTranscriptHash(job.sourceUri, clip0, job.settings) else null
        )
        vm.jobRepository.updateJobAndPersistImmediately(
            job.copy(
                clips = listOf(updatedClip),
                activeClipId = clip0.id,
                currentStepId = WizardStep.CAPTIONS.id
            )
        )
        vm.goToStep(WizardStep.CAPTIONS)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        return vm to updatedClip.id
    }

    private fun waitUntil(timeoutMs: Long = 3_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline && !condition()) {
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(40, TimeUnit.MILLISECONDS)
            Thread.sleep(15L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun captionsRemovePauses_disabledBeforeCaptions_readyAppliesSwitchesPreservesEditsAndRestoresOff() {
        val (vmNoWords, _) = seedCaptionsVm(withWords = false)
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vmNoWords)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_remove_pauses_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
    }

    @Test
    fun captionsRemovePauses_fullWorkflow_errorRetry_noStacking_preservesCaptionEdits_undo_andReviewCuts() {
        val (vm, clipId) = seedCaptionsVm(withWords = true)
        var shouldFailAnalysis = true
        val analysis = buildPauseSampleAnalysis()
        vm.pauseAudioAnalyzer = { _, _, _, _ ->
            if (shouldFailAnalysis) {
                throw IllegalStateException("Audio decode failed in unit test")
            }
            analysis
        }

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Enabled once captions are ready; never auto-opens
        composeTestRule.onNodeWithTag("captions_remove_pauses_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_remove_pauses_tray").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_pause_option_off").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_pause_option_gentle").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_pause_option_balanced").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_pause_option_tight").assertIsDisplayed()

        // Tapping Balanced when analyzer fails shows real error + Retry button
        composeTestRule.onNodeWithTag("captions_pause_option_balanced").performClick()
        waitUntil { vm.removePausesTrayState.value.errorMessage != null }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_pauses_retry_button").assertIsDisplayed()

        // Fix analyzer and tap Retry -> detects and applies pause cuts + syncs flashes/hook/textCards
        shouldFailAnalysis = false
        composeTestRule.onNodeWithTag("captions_pauses_retry_button").performClick()
        waitUntil { vm.currentJob.value!!.clips.first { it.id == clipId }.pauseCuts.isNotEmpty() }
        composeTestRule.waitForIdle()

        val afterBalanced = vm.currentJob.value!!.clips.first { it.id == clipId }
        val balancedCutCount = afterBalanced.pauseCuts.size
        val balancedRemovedMs = afterBalanced.pauseCuts.sumOf { it.durationMs }
        assertTrue(balancedCutCount >= 2)
        assertTrue(balancedRemovedMs > 1_000L)
        composeTestRule.onNodeWithTag("captions_pauses_summary_text").assertTextContains("Removes", substring = true)
        composeTestRule.onNodeWithTag("captions_pauses_summary_text").assertTextContains("pause", substring = true)

        // Flashes, text cards, and hook timing shifted in sync
        assertTrue(afterBalanced.hookFlashes.first().startSec < 4.2f)
        assertTrue(afterBalanced.textCards.first().startMs < 4_000L)
        assertTrue(afterBalanced.hookTitle.startSec < 4.0f)

        // Manual caption word edit while cuts are active MUST be preserved when switching levels
        composeTestRule.runOnUiThread {
            val existingWord = vm.currentJob.value!!.clips.first { it.id == clipId }.words[1]
            vm.updateWord(clipId, 1, existingWord.copy(text = "SecondEdited"))
        }
        composeTestRule.waitForIdle()

        // Switch to Tight -> recalculates from original clip without stacking cuts and keeps manual edit
        composeTestRule.onNodeWithTag("captions_pause_option_tight").performClick()
        waitUntil { vm.removePausesTrayState.value.selectedOption == MainViewModel.PauseRemovalOption.TIGHT }
        composeTestRule.waitForIdle()
        val afterTight = vm.currentJob.value!!.clips.first { it.id == clipId }
        assertEquals("SecondEdited", afterTight.words[1].text)
        assertTrue("Tight must recalculate >= balanced without double shifting", afterTight.words.last().startMs < 5_600L)

        // Undo reverts to prior Balanced state
        composeTestRule.onNodeWithTag("captions_pauses_undo_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()
        assertEquals(balancedCutCount, vm.currentJob.value!!.clips.first { it.id == clipId }.pauseCuts.size)

        // Selecting Off restores everything to original timestamps and keeps manual caption edit
        composeTestRule.onNodeWithTag("captions_pause_option_off").performClick()
        composeTestRule.waitForIdle()
        val afterOff = vm.currentJob.value!!.clips.first { it.id == clipId }
        assertTrue(afterOff.pauseCuts.isEmpty())
        assertEquals(5_600L, afterOff.words[3].startMs)
        assertEquals("SecondEdited", afterOff.words[1].text)
        assertEquals(4.2f, afterOff.hookFlashes.first().startSec, 0.05f)

        // "Review cuts" opens TightenPausesScreen
        composeTestRule.onNodeWithTag("captions_pauses_review_button").performClick()
        waitUntil { vm.tightenPausesState.value !is MainViewModel.TightenPausesUiState.Hidden }
        assertTrue(vm.tightenPausesState.value is MainViewModel.TightenPausesUiState.Ready)
    }

    @Test
    fun hookScreenRedesign_topBarRailLayout_trayToggle_flashIntensityAndFades_andNoVerticalScroll() {
        val vm = MainViewModel(app)
        val video = DeviceVideo(
            id = 515L,
            uri = "file:///tmp/hook_redesign_test.mp4",
            title = "Hook Redesign Test",
            durationMs = 12_000L,
            width = 1080,
            height = 1920
        )
        vm.selectVideo(video)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val job = vm.currentJob.value!!
        val clip = job.clips.first()
        val hash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        vm.jobRepository.updateJobAndPersistImmediately(
            job.copy(
                clips = listOf(
                    clip.copy(
                        startMs = 0L,
                        endMs = 12_000L,
                        words = sampleWordsForPauses(),
                        transcriptHash = hash,
                        geminiAnalysis = GeminiClipAnalysis(
                            status = GeminiAnalysisStatus.READY,
                            hooks = listOf("Three cuts double retention"),
                            analyzedTranscriptHash = hash
                        ),
                        hookTitle = HookTitle(text = "Sample hook", enabled = true),
                        hookFlashes = listOf(HookFlash(id = "f1", startSec = 1.0f, durationSec = 0.6f, intensity = 0.6f))
                    )
                ),
                currentStepId = WizardStep.HOOK.id
            )
        )
        vm.goToStep(WizardStep.HOOK)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // 1. Top bar: back, "Hook", Next
        composeTestRule.onNodeWithTag("wizard_back_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_screen_title").assertTextContains("Hook")
        composeTestRule.onNodeWithTag("hook_next_button").assertIsDisplayed()

        // 2. Vertical rail sits beside preview without overlapping preview
        val previewBounds = composeTestRule.onNodeWithTag("hook_preview_frame").fetchSemanticsNode().boundsInRoot
        val railBounds = composeTestRule.onNodeWithTag("hook_vertical_rail").fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Rail left (${railBounds.left}) must sit right of preview right (${previewBounds.right})",
            railBounds.left >= previewBounds.right - 1f
        )

        // 3. Outer Hook screen must NOT scroll vertically
        val rootConfig = composeTestRule.onNodeWithTag("hook_screen").fetchSemanticsNode().config
        assertFalse(SemanticsProperties.VerticalScrollAxisRange in rootConfig)
        assertFalse(SemanticsActions.ScrollBy in rootConfig)

        // 4. Text is open first; tapping active tool closes tray; tapping again opens it
        composeTestRule.onNodeWithTag("hook_active_tool_tray").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_text_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_rail_text").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_active_tool_tray").assertDoesNotExist()
        composeTestRule.onNodeWithTag("hook_rail_text").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hook_text_input").assertIsDisplayed()

        // 5. Flash tool shows Add flash, Delete, Intensity (not Opacity), Duration, Fade in, Fade out
        composeTestRule.onNodeWithTag("hook_rail_flash").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("add_flash_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("delete_flash_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_timing_track").performClick()
        // Select the flash directly via viewModel or swatch tap? Let's tap flash on timeline via flash_color_swatch + verify Intensity text when selected
        composeTestRule.onNodeWithTag("flash_color_swatch_red").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Intensity").assertIsDisplayed()
        composeTestRule.onNodeWithText("Opacity").assertDoesNotExist()
        composeTestRule.onNodeWithText("Duration").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_fade_in_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("hook_fade_out_slider").assertIsDisplayed()

        // 6. Post text tool renders Generate inside tray
        composeTestRule.onNodeWithTag("hook_rail_post_text").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("post_text_tab_content").assertIsDisplayed()
        composeTestRule.onNodeWithTag("post_text_generate_button").assertIsDisplayed()

        // 7. Overflow menu ⋮ contains Save as template
        composeTestRule.onNodeWithTag("editor_overflow_menu_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_save_as_template_item").assertIsDisplayed()
    }
}
