package com.example

import android.app.Application
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.export.TrimExportState
import com.example.export.TrimmedClipExporter
import com.example.ui.MainViewModel
import com.example.ui.screens.ClipScreen
import com.example.ui.screens.ClipTrimExportControls
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowToast

@RunWith(RobolectricTestRunner::class)
class TrimmedExportTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setupWorkManagerAndCleanQueue() {
        ShadowToast.reset()
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    @OptIn(UnstableApi::class)
    @Test
    fun buildTrimmedEditedMediaItem_setsExactAndClampedClippingConfiguration() {
        val item = TrimmedClipExporter.buildTrimmedEditedMediaItem(
            sourceUriString = "content://media/external/video/media/77",
            startMs = 4_500L,
            endMs = 19_250L,
            durationMs = 45_000L
        )
        assertEquals(4_500L, item.mediaItem.clippingConfiguration.startPositionMs)
        assertEquals(19_250L, item.mediaItem.clippingConfiguration.endPositionMs)

        // Clamps negative start and out-of-bounds end cleanly
        val clamped = TrimmedClipExporter.buildTrimmedMediaItem(
            sourceUriString = "content://media/external/video/media/77",
            startMs = -500L,
            endMs = 60_000L,
            durationMs = 30_000L
        )
        assertEquals(0L, clamped.clippingConfiguration.startPositionMs)
        assertEquals(30_000L, clamped.clippingConfiguration.endPositionMs)

        // Sanitizes unsafe filename characters
        val fileName = TrimmedClipExporter.sanitizeTrimFileName(
            sourceName = "My Video: Take #1!.mp4",
            clipTitle = "Clip 1",
            startMs = 5_000L,
            endMs = 20_000L
        )
        assertTrue(fileName.contains("trim_0-05_to_0-20"))
        assertTrue(!fileName.contains(":"))
        assertTrue(!fileName.contains("!"))
    }

    @Test
    fun clipScreen_displaysExportTrimButtonSyncedWithRangeSliderBounds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 501L,
                uri = "content://media/external/video/media/501",
                title = "Podcast Segment",
                durationMs = 60_000L,
                width = 1920,
                height = 1080
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipScreen(viewModel = viewModel)
            }
        }

        composeTestRule.runOnUiThread {
            viewModel.updateActiveClipBounds(8_000L, 24_000L)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("clip_export_trimmed_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Export Trim (0:08", substring = true)
            .assertTextContains("0:24)", substring = true)
    }

    @Test
    fun clipTrimExportControls_rendersCircularProgressToastAndActionCallbacks() {
        ShadowToast.reset()
        var state by mutableStateOf<TrimExportState>(TrimExportState.Idle)
        var exportClicked = 0
        var cancelClicked = 0
        var dismissClicked = 0

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipTrimExportControls(
                    startMs = 5_000L,
                    endMs = 15_000L,
                    trimExportState = state,
                    onExportClick = { exportClicked++ },
                    onCancelClick = { cancelClicked++ },
                    onDismissClick = { dismissClicked++ }
                )
            }
        }

        // Idle state: Export button enabled, no toast fired
        assertNull(ShadowToast.getTextOfLatestToast())
        composeTestRule.onNodeWithTag("clip_export_trimmed_button")
            .assertIsEnabled()
            .performClick()
        assertEquals(1, exportClicked)

        // Exporting state: button disabled, circular progress & banner visible, toast shown once
        composeTestRule.runOnUiThread {
            state = TrimExportState.Exporting(progressPercent = 42, startMs = 5_000L, endMs = 15_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_export_trimmed_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("trim_export_progress_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trim_export_circular_progress").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trim_export_progress_text")
            .assertIsDisplayed()
            .assertTextContains("42%", substring = true)
        assertEquals("Exporting trimmed clip...", ShadowToast.getTextOfLatestToast())
        val toastCountAfterStart = ShadowToast.shownToastCount()

        // Progress tick does not spam duplicate start toasts
        composeTestRule.runOnUiThread {
            state = TrimExportState.Exporting(progressPercent = 65, startMs = 5_000L, endMs = 15_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trim_export_circular_progress").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trim_export_progress_text")
            .assertTextContains("65%", substring = true)
        assertEquals(toastCountAfterStart, ShadowToast.shownToastCount())

        // Cancel click fires cancel callback and toast
        composeTestRule.onNodeWithTag("cancel_trim_export_button").performClick()
        assertEquals(1, cancelClicked)
        assertEquals("Export cancelled", ShadowToast.getTextOfLatestToast())

        // Success state: banner displays destination, toast announces saved clip, dismiss works
        composeTestRule.runOnUiThread {
            state = TrimExportState.Success(
                outputUriString = "content://media/external/video/media/999",
                fileName = "Podcast_trim_0-05_to_0-15.mp4",
                startMs = 5_000L,
                endMs = 15_000L
            )
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trim_export_success_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trim_export_success_text")
            .assertIsDisplayed()
            .assertTextContains("Movies/Clip Farm", substring = true)
            .assertTextContains("Podcast_trim_0-05_to_0-15.mp4", substring = true)
        val successToast = ShadowToast.getTextOfLatestToast() ?: ""
        assertTrue(successToast.contains("Export complete:"))
        assertTrue(successToast.contains("Movies/Clip Farm"))
        composeTestRule.onNodeWithTag("dismiss_trim_export_button").performClick()
        assertEquals(1, dismissClicked)

        // Error state: retry, dismiss, and error toast work
        composeTestRule.runOnUiThread {
            state = TrimExportState.Error("Codec initialization failed")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("trim_export_error_banner").assertIsDisplayed()
        composeTestRule.onNodeWithTag("trim_export_error_text")
            .assertIsDisplayed()
            .assertTextContains("Codec initialization failed", substring = true)
        assertEquals(
            "Export failed: Codec initialization failed",
            ShadowToast.getTextOfLatestToast()
        )
        composeTestRule.onNodeWithTag("retry_trim_export_button").performClick()
        assertEquals(2, exportClicked)
        composeTestRule.onNodeWithTag("dismiss_trim_export_button").performClick()
        assertEquals(2, dismissClicked)
    }
}
