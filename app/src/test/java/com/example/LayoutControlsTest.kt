package com.example

import android.app.Application
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.domain.model.wizardSteps
import com.example.ui.MainViewModel
import com.example.ui.components.WizardStepBar
import com.example.ui.screens.LayoutScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LayoutControlsTest {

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
    fun layoutScreen_showsRedesignedCapCutControlsAndHidesRemovedLegacyControls() {
        val viewModel = prepareViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }

        // Preview frame, resolution badge, reset pill, compact sharpness pill, and 4 tabs (no tray open by default)
        composeTestRule.onNodeWithTag("layout_preview_crop_area").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_preview_aspect_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_reset_button").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("layout_apply_all_switch").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_safe_zones_toggle").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_recipe_button").assertCountEquals(0)
        composeTestRule.onNodeWithTag("sharpness_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_tab_ratio").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_tab_background").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_tab_adjust").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_tab_color").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("layout_active_tray").assertCountEquals(0)

        // Tap sharpness badge -> dialog shows explanation & warning details
        composeTestRule.onNodeWithTag("sharpness_badge").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("sharpness_explanation").assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()
        composeTestRule.waitForIdle()

        // Ratio tab opens and tapping again closes it
        composeTestRule.onNodeWithTag("layout_tab_ratio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("aspect_ratio_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_tab_ratio").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("layout_active_tray").assertCountEquals(0)

        // Background tab shows all 4 tiles
        composeTestRule.onNodeWithTag("layout_tab_background").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_background_section").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bg_tile_none").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bg_tile_blur").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bg_tile_image").assertIsDisplayed()
        composeTestRule.onNodeWithTag("bg_tile_color").assertIsDisplayed()

        // Adjust tab shows Corners, Rotate 90°, Flip horizontal
        composeTestRule.onNodeWithTag("layout_tab_adjust").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_corners_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_rotate_90_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("layout_flip_horizontal_button").assertIsDisplayed()

        // Legacy controls (Height/Position sliders, Crop edges) must be removed; new Crop & Split tabs exist
        composeTestRule.onAllNodesWithTag("layout_height_explanation").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_position_explanation").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("crop_edges_toggle_button").assertCountEquals(0)
        composeTestRule.onNodeWithTag("layout_tab_crop").assertExists()
        composeTestRule.onNodeWithTag("layout_tab_split").assertExists()
    }

    @Test
    fun layoutScreen_backgroundTilesSwitchSubControlsProperly() {
        val viewModel = prepareViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }

        // Open Background tab
        composeTestRule.onNodeWithTag("layout_tab_background").performClick()
        composeTestRule.waitForIdle()

        // Default is Background.None: no blur slider, no color swatches
        composeTestRule.onAllNodesWithTag("layout_blur_strength_slider").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_color_swatches_row").assertCountEquals(0)

        // Tap Blur tile -> Blur slider (0..100) appears, no color swatches
        composeTestRule.onNodeWithTag("bg_tile_blur").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.background is Background.Blur
        )
        composeTestRule.onNodeWithTag("layout_blur_strength_slider").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("layout_color_swatches_row").assertCountEquals(0)

        // Tap Color tile -> swatches row appears and NO blur slider
        composeTestRule.onNodeWithTag("bg_tile_color").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.background is Background.Color
        )
        composeTestRule.onNodeWithTag("layout_color_swatches_row").assertIsDisplayed()
        composeTestRule.onAllNodesWithTag("layout_blur_strength_slider").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_image_blur_slider").assertCountEquals(0)

        // Tap None tile -> returns to Background.None with no sub-controls
        composeTestRule.onNodeWithTag("bg_tile_none").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            Background.None,
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.background
        )
        composeTestRule.onAllNodesWithTag("layout_blur_strength_slider").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("layout_color_swatches_row").assertCountEquals(0)
    }

    @Test
    fun layoutScreen_rotateFlipAndResetActionsUpdateLayout() {
        val viewModel = prepareViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }

        // Open Adjust tab
        composeTestRule.onNodeWithTag("layout_tab_adjust").performClick()
        composeTestRule.waitForIdle()

        // Rotate 90° cycles 0 -> 90 -> 180 -> 270 -> 0
        composeTestRule.onNodeWithTag("layout_rotate_90_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            90,
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.window?.rotationDeg
        )

        composeTestRule.onNodeWithTag("layout_rotate_90_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(
            180,
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.window?.rotationDeg
        )

        // Flip horizontal toggles true / false
        composeTestRule.onNodeWithTag("layout_flip_horizontal_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.window?.flipHorizontal == true
        )

        composeTestRule.onNodeWithTag("layout_flip_horizontal_button").performClick()
        composeTestRule.waitForIdle()
        assertFalse(
            (viewModel.currentJob.value?.settings?.layout as? Layout.Canvas)?.window?.flipHorizontal == true
        )

        // Zoom + pan then Reset returns to scale=1f, panX=0.5f, panY=0.5f
        viewModel.updateActiveLayout(
            Layout.Canvas(
                window = VideoWindow(scale = 2.0f, panX = 0.25f, panY = 0.75f, rotationDeg = 90)
            )
        )
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("layout_reset_button").performClick()
        composeTestRule.waitForIdle()

        val afterReset = (viewModel.currentJob.value?.settings?.layout as Layout.Canvas).window
        assertEquals(1.0f, afterReset.scale, 0.001f)
        assertEquals(0.5f, afterReset.panX, 0.001f)
        assertEquals(0.5f, afterReset.panY, 0.001f)
    }

    @Test
    fun layoutScreen_applyToAllSwitchIsolatesClipOverridesAndAspectResetsFit() {
        val viewModel = prepareViewModel()
        val firstClipId = viewModel.currentJob.value!!.clips.first().id
        viewModel.duplicateClip(firstClipId)
        val clips = viewModel.currentJob.value!!.clips
        assertEquals(2, clips.size)
        val secondClipId = clips[1].id
        viewModel.setActiveClip(firstClipId)

        // Disable Apply-to-all -> edit Clip 1 -> Clip 2 stays untouched
        viewModel.toggleLayoutApplyToAllClips(false)
        assertFalse(viewModel.currentJob.value!!.layoutApplyToAllClips)

        viewModel.updateActiveLayout(
            Layout.Canvas(window = VideoWindow(scale = 1.6f, panX = 0.3f, panY = 0.4f), background = Background.Blur(0.8f))
        )
        val updated = viewModel.currentJob.value!!
        val c1Override = updated.clips.first { it.id == firstClipId }.layoutOverride as Layout.Canvas
        val c2Override = updated.clips.first { it.id == secondClipId }.layoutOverride
        assertEquals(1.6f, c1Override.window.scale, 0.001f)
        assertNull(c2Override)

        // Switching aspect ratio re-fits scale=1f, pan=0.5f on both job and clip overrides
        viewModel.updateAspect(AspectRatio.ONE_ONE)
        val afterAspect = viewModel.currentJob.value!!
        assertEquals(AspectRatio.ONE_ONE, afterAspect.settings.aspect)
        val c1AfterAspect = afterAspect.clips.first { it.id == firstClipId }.layoutOverride as Layout.Canvas
        assertEquals(1.0f, c1AfterAspect.window.scale, 0.001f)
        assertEquals(0.5f, c1AfterAspect.window.panX, 0.001f)
        assertEquals(0.5f, c1AfterAspect.window.panY, 0.001f)
    }

    @Test
    fun wizardStepBar_generatesDynamicStepCounterFromWizardSteps() {
        val layoutStepIndex = wizardSteps.indexOf(WizardStep.LAYOUT) + 1
        val total = wizardSteps.size

        composeTestRule.setContent {
            ClipFarmTheme {
                WizardStepBar(
                    title = WizardStep.LAYOUT.title,
                    stepIndex = layoutStepIndex,
                    totalSteps = total
                )
            }
        }

        composeTestRule.onNodeWithText("4 / 6").assertIsDisplayed()
        assertEquals(6, total)
        assertTrue(composeTestRule.onAllNodesWithText("4 / 5").fetchSemanticsNodes().isEmpty())
    }
}
