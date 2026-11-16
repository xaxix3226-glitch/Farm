package com.example

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.ui.MainViewModel
import com.example.ui.components.ClipRangeMath
import com.example.ui.components.ClipRangeSlider
import com.example.ui.screens.ClipScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipRangeSliderTest {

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
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    @Test
    fun clipRangeMath_clampsBoundsAndEnforcesMinGap() {
        val (s1, e1) = ClipRangeMath.clampRangeMs(
            rawStartMs = 9800L,
            rawEndMs = 9900L,
            durationMs = 10_000L,
            minGapMs = 500L
        )
        assertEquals(9500L, s1)
        assertEquals(10_000L, e1)
        assertTrue(e1 - s1 >= 500L)

        val (s2, e2) = ClipRangeMath.clampRangeMs(
            rawStartMs = -200L,
            rawEndMs = 200L,
            durationMs = 10_000L,
            minGapMs = 500L
        )
        assertEquals(0L, s2)
        assertEquals(500L, e2)

        val frac = ClipRangeMath.msToFraction(15_000L, 60_000L)
        assertEquals(0.25f, frac, 0.0001f)
        assertEquals(15_000L, ClipRangeMath.fractionToMs(frac, 60_000L))
    }

    @Test
    fun clipRangeSlider_displaysFormattedTimestampsAndRespondsToDrag() {
        var currentStart by mutableLongStateOf(5_000L)
        var currentEnd by mutableLongStateOf(25_000L)
        var finishedCalled = false

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipRangeSlider(
                    durationMs = 60_000L,
                    clipStartMs = currentStart,
                    clipEndMs = currentEnd,
                    currentPositionMs = 10_000L,
                    onRangeChange = { s, e ->
                        currentStart = s
                        currentEnd = e
                    },
                    onScrubEnd = { finishedCalled = true }
                )
            }
        }

        composeTestRule.onNodeWithTag("clip_range_slider_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_range_slider").assertIsDisplayed()
        composeTestRule.onNodeWithTag("range_slider_start_timestamp").assertTextContains("0:05", substring = true)
        composeTestRule.onNodeWithTag("range_slider_end_timestamp").assertTextContains("0:25", substring = true)
        composeTestRule.onNodeWithTag("range_slider_duration_badge").assertTextContains("0:20", substring = true)

        // Swipe right near the start handle to advance start timestamp
        composeTestRule.onNodeWithTag("clip_range_slider").performTouchInput {
            swipeRight(startX = width * 0.083f, endX = width * 0.25f, durationMillis = 150)
        }
        composeTestRule.waitForIdle()

        assertTrue("Expected startMs to advance after dragging start thumb, got $currentStart", currentStart > 5_000L)
        assertTrue("Expected endMs >= startMs + 500ms", currentEnd - currentStart >= 500L)
        assertTrue("Expected scrub finish callback", finishedCalled)
    }

    @Test
    fun clipScreen_rendersRangeSliderAndUpdatesBounds() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 202L,
                uri = "content://media/external/video/media/202",
                title = "Editor Video",
                durationMs = 45_000L,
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

        composeTestRule.onNodeWithTag("clip_range_slider_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_range_slider").assertIsDisplayed()

        // Update clip bounds through ViewModel and verify RangeSlider labels reflect them
        composeTestRule.runOnUiThread {
            viewModel.updateActiveClipBounds(6_000L, 21_000L)
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("range_slider_start_timestamp").assertTextContains("0:06", substring = true)
        composeTestRule.onNodeWithTag("range_slider_end_timestamp").assertTextContains("0:21", substring = true)
        composeTestRule.onNodeWithTag("range_slider_duration_badge").assertTextContains("0:15", substring = true)

        // Tapping Zoom toggle reveals optional fine pinch-zoom bar without crashing
        composeTestRule.onNodeWithTag("toggle_fine_timeline_button").performClick()
        composeTestRule.waitForIdle()
    }
}
