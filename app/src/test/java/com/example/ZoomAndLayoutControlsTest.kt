package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.domain.model.Layout
import com.example.domain.model.ZoomStrength
import com.example.domain.model.ZoomType
import com.example.ui.MainViewModel
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.ZoomScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ZoomAndLayoutControlsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setup() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    private fun prepareViewModel(): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 202L,
            uri = "content://media/external/video/media/202",
            title = "Demo Clip",
            durationMs = 20_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        return viewModel
    }

    @Test
    fun zoomScreen_withoutTranscript_showsPromptAndEvenlySpacedButtonAndGenerateCaptionsChooser() {
        val viewModel = prepareViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                ZoomScreen(viewModel = viewModel)
            }
        }

        // No automatic fallback moments created when transcript words are empty
        assertTrue(viewModel.currentJob.value!!.clips.first().zoomMoments.isEmpty())

        composeTestRule.onNodeWithTag("zoom_live_scale_badge").assertExists()
        composeTestRule.onNodeWithTag("zoom_test_button").assertExists()
        composeTestRule.onNodeWithTag("zoom_preview_toggle_button").assertExists()
        composeTestRule.onNodeWithTag("zoom_needs_transcript_card")
            .performScrollTo()
            .assertIsDisplayed()

        // Explanations & renamed Output versions row
        composeTestRule.onNodeWithTag("zoom_pace_explanation").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("zoom_strength_explanation").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("zoom_output_explanation").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Output versions").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("zoom_text_cards_explanation").performScrollTo().assertIsDisplayed()

        // Generate captions opens Online / On-device chooser
        composeTestRule.onNodeWithTag("zoom_generate_captions_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        viewModel.dismissPendingTranscription()
        composeTestRule.waitForIdle()

        // Evenly spaced zooms creates varied moments and reveals moment cards + Replace type chips
        composeTestRule.onNodeWithTag("zoom_evenly_spaced_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        val moments = viewModel.currentJob.value!!.clips.first().zoomMoments
        assertTrue("Expected evenly spaced moments after clicking button", moments.isNotEmpty())

        val firstMoment = moments.first()
        composeTestRule.onNodeWithTag("zoom_moments_section")
            .performScrollTo()
        composeTestRule.onNodeWithTag("zoom_moment_card_${firstMoment.id}")
            .performScrollTo()
            .assertIsDisplayed()

        // Replace type chip switches selected moment type immediately
        val targetType = if (firstMoment.type == ZoomType.PUNCH) ZoomType.SLOW_PUSH else ZoomType.PUNCH
        composeTestRule.onNodeWithTag("zoom_replace_type_row")
            .performScrollTo()
        composeTestRule.onNodeWithTag("zoom_replace_type_${targetType.name.lowercase()}")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        val updatedFirst = viewModel.currentJob.value!!.clips.first().zoomMoments.first { it.id == firstMoment.id }
        assertEquals(targetType, updatedFirst.type)
    }

    @Test
    fun zoomScreen_strengthSelectorAndTestZoom_updateStateAndPreview() {
        val viewModel = prepareViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                ZoomScreen(viewModel = viewModel)
            }
        }

        // Default strength is Medium
        assertEquals(ZoomStrength.MEDIUM, viewModel.currentJob.value!!.settings.zoomSettings.strength)

        composeTestRule.onNodeWithTag("zoom_strength_strong")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals(ZoomStrength.STRONG, viewModel.currentJob.value!!.settings.zoomSettings.strength)

        // Trigger Test zoom
        composeTestRule.onNodeWithTag("zoom_test_button").performClick()
        composeTestRule.waitForIdle()
        val activeDemo = viewModel.testZoomMoment.value
        assertNotNull(activeDemo)
        assertEquals(1.5f, activeDemo!!.toScale, 0.01f)
    }

    @Test
    fun layoutScreen_showsOneLineExplanationsUnderHeightPositionCornersAndSharpness() {
        val viewModel = prepareViewModel()
        viewModel.updateActiveLayout(Layout.Fit())

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("layout_height_explanation")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_position_explanation")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_corners_explanation")
            .performScrollTo()
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("sharpness_explanation").assertIsDisplayed()

        // Switch to Fill (1920x1080 -> 1080x1920 = 1.8x Soft) to verify Soft stretched explanation
        viewModel.updateActiveLayout(Layout.Fill())
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithText("Picture sharpness: Soft means your video is being stretched", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }
}
