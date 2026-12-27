package com.example

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.AspectRatio
import com.example.domain.model.Layout
import com.example.domain.model.VideoWindow
import com.example.ui.MainViewModel
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.LayerType
import com.example.util.layoutRects
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AspectRatioSelectorTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setupWorkManagerAndCleanQueue() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
    }

    @Test
    fun aspectRatioDimensionsAndLayoutRects_matchCommonAspectRatios() {
        assertEquals(1080 to 1920, SharpnessMeter.outputDimensions("1080p", AspectRatio.NINE_SIXTEEN))
        assertEquals(1080 to 1350, SharpnessMeter.outputDimensions("1080p", AspectRatio.FOUR_FIVE))
        assertEquals(1080 to 1080, SharpnessMeter.outputDimensions("1080p", AspectRatio.ONE_ONE))
        assertEquals(1920 to 1080, SharpnessMeter.outputDimensions("1080p", AspectRatio.SIXTEEN_NINE))

        // Verify Fill layout produces exact 4:5 and 1:1 source crop ratios from 1920x1080 source
        val fit45 = layoutRects(
            layout = Layout.Fill(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1350,
            aspect = AspectRatio.FOUR_FIVE
        ).layers.first { it.type == LayerType.FOREGROUND }
        assertEquals(4f / 5f, fit45.srcWidth / fit45.srcHeight, 0.01f)

        val fit11 = layoutRects(
            layout = Layout.Fill(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1080,
            aspect = AspectRatio.ONE_ONE
        ).layers.first { it.type == LayerType.FOREGROUND }
        assertEquals(1.0f, fit11.srcWidth / fit11.srcHeight, 0.01f)
        assertEquals(1080f, fit11.srcWidth, 1f)
        assertEquals(1080f, fit11.srcHeight, 1f)

        // Verify Fit window clamps cleanly in 4:5 output frame
        val fitWindow45 = layoutRects(
            layout = Layout.Fit(window = VideoWindow(heightPct = 60f, positionY = 0.5f)),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1350,
            aspect = AspectRatio.FOUR_FIVE
        ).layers.first { it.type == LayerType.FOREGROUND }
        assertEquals(1350f * 0.6f, fitWindow45.dstHeight, 0.5f)
        assertEquals(1080f, fitWindow45.dstWidth, 0.5f)
    }

    @Test
    fun layoutScreen_aspectRatioButtonsUpdateSettingsAndPreviewCropArea() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 601L,
                uri = "content://media/external/video/media/601",
                title = "Aspect Test Video",
                durationMs = 30_000L,
                width = 1920,
                height = 1080
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }

        // Open Ratio tab
        composeTestRule.onNodeWithTag("layout_tab_ratio").performClick()
        composeTestRule.waitForIdle()

        // Default is 9:16
        composeTestRule.onNodeWithTag("aspect_ratio_selector").assertIsDisplayed()
        composeTestRule.onNodeWithTag("aspect_ratio_button_nine_sixteen").assertIsSelected()
        composeTestRule.onNodeWithTag("layout_preview_aspect_badge")
            .assertTextContains("9:16", substring = true)
            .assertTextContains("1080×1920", substring = true)

        val bounds916 = composeTestRule.onNodeWithTag("layout_preview_crop_area").getUnclippedBoundsInRoot()
        val ratio916 = bounds916.width.value / bounds916.height.value
        assertEquals(9f / 16f, ratio916, 0.05f)

        // Switch to 1:1
        composeTestRule.onNodeWithTag("aspect_ratio_button_one_one").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        assertEquals(AspectRatio.ONE_ONE, viewModel.currentJob.value?.settings?.aspect)
        composeTestRule.onNodeWithTag("aspect_ratio_button_one_one").assertIsSelected()
        composeTestRule.onNodeWithTag("layout_preview_aspect_badge")
            .assertTextContains("1:1", substring = true)
            .assertTextContains("1080×1080", substring = true)

        val bounds11 = composeTestRule.onNodeWithTag("layout_preview_crop_area").getUnclippedBoundsInRoot()
        val ratio11 = bounds11.width.value / bounds11.height.value
        assertEquals(1.0f, ratio11, 0.05f)

        // Switch to 4:5
        composeTestRule.onNodeWithTag("aspect_ratio_button_four_five").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        assertEquals(AspectRatio.FOUR_FIVE, viewModel.currentJob.value?.settings?.aspect)
        composeTestRule.onNodeWithTag("aspect_ratio_button_four_five").assertIsSelected()
        composeTestRule.onNodeWithTag("layout_preview_aspect_badge")
            .assertTextContains("4:5", substring = true)
            .assertTextContains("1080×1350", substring = true)

        val bounds45 = composeTestRule.onNodeWithTag("layout_preview_crop_area").getUnclippedBoundsInRoot()
        val ratio45 = bounds45.width.value / bounds45.height.value
        assertEquals(4f / 5f, ratio45, 0.05f)

        // Switch to 16:9
        composeTestRule.onNodeWithTag("aspect_ratio_button_sixteen_nine").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        assertEquals(AspectRatio.SIXTEEN_NINE, viewModel.currentJob.value?.settings?.aspect)
        composeTestRule.onNodeWithTag("layout_preview_aspect_badge")
            .assertTextContains("16:9", substring = true)
            .assertTextContains("1920×1080", substring = true)

        val bounds169 = composeTestRule.onNodeWithTag("layout_preview_crop_area").getUnclippedBoundsInRoot()
        val ratio169 = bounds169.width.value / bounds169.height.value
        assertEquals(16f / 9f, ratio169, 0.05f)
    }

    @Test
    fun outputScreen_displaysAspectRatioButtonsAndUpdatesPreview() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 602L,
                uri = "content://media/external/video/media/602",
                title = "Output Aspect Video",
                durationMs = 25_000L,
                width = 1920,
                height = 1080
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithText("More options").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("aspect_ratio_button_four_five").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.advanceTimeBy(300L)
        composeTestRule.waitForIdle()

        assertEquals(AspectRatio.FOUR_FIVE, viewModel.currentJob.value?.settings?.aspect)
        val outputBounds = composeTestRule.onNodeWithTag("output_preview_crop_area").getUnclippedBoundsInRoot()
        val outputRatio = outputBounds.width.value / outputBounds.height.value
        assertEquals(4f / 5f, outputRatio, 0.05f)
    }
}
