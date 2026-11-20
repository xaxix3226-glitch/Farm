package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.media3.exoplayer.SeekParameters
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.player.ClipPlayer
import com.example.ui.MainViewModel
import com.example.ui.components.ClipPrecisionMath
import com.example.ui.components.ClipScrubMagnifier
import com.example.ui.components.CutPreviewLoopMode
import com.example.ui.screens.ClipScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.TimeUtil
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipPrecisionTest {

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
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    @Test
    fun timeUtil_formatsSubSecondTenthsUnderAndOverOneHour() {
        assertEquals("0:00.0", TimeUtil.formatMsWithTenths(0L))
        assertEquals("0:05.3", TimeUtil.formatMsWithTenths(5_340L))
        assertEquals("12:04.9", TimeUtil.formatMsWithTenths(724_950L))
        assertEquals("1:00:00.0", TimeUtil.formatMsWithTenths(3_600_000L))
        assertEquals("1:30:25.7", TimeUtil.formatMsWithTenths(5_425_720L))
    }

    @Test
    fun clipPrecisionMath_magnifierWindowWindowShiftPlayAroundAndAudioScrub() {
        val twoHoursMs = 7_200_000L
        val midWin = ClipPrecisionMath.computeMagnifierWindow(3_600_000L, twoHoursMs)
        assertEquals(10_000L, midWin.spanMs)
        assertEquals(3_595_000L, midWin.windowStartMs)
        assertEquals(3_605_000L, midWin.windowEndMs)

        val edgeWin = ClipPrecisionMath.computeMagnifierWindow(1_200L, twoHoursMs)
        assertEquals(0L, edgeWin.windowStartMs)
        assertEquals(10_000L, edgeWin.windowEndMs)

        // Window shift preserves duration
        val (shiftedS, shiftedE) = ClipPrecisionMath.shiftClipWindow(10_000L, 25_000L, 5_000L, 60_000L)
        assertEquals(15_000L, shiftedS)
        assertEquals(30_000L, shiftedE)

        // Play around start: 2s before, 3s after
        assertEquals(8_000L to 13_000L, ClipPrecisionMath.playAroundStartBounds(10_000L, 60_000L))
        assertEquals(0L to 4_000L, ClipPrecisionMath.playAroundStartBounds(1_000L, 60_000L))

        // Play around end: 3s before, 2s after
        assertEquals(22_000L to 27_000L, ClipPrecisionMath.playAroundEndBounds(25_000L, 60_000L))
        assertEquals(56_000L to 60_000L, ClipPrecisionMath.playAroundEndBounds(59_000L, 60_000L))

        // Audio scrub speed gate
        assertTrue(ClipPrecisionMath.shouldTriggerAudioScrub(enabled = true, deltaMediaMs = 40L, deltaWallMs = 30L, timeSinceLastSnippetMs = 200L))
        assertFalse(ClipPrecisionMath.shouldTriggerAudioScrub(enabled = false, deltaMediaMs = 40L, deltaWallMs = 30L, timeSinceLastSnippetMs = 200L))
        assertFalse(ClipPrecisionMath.shouldTriggerAudioScrub(enabled = true, deltaMediaMs = 20_000L, deltaWallMs = 16L, timeSinceLastSnippetMs = 200L))
        assertFalse(ClipPrecisionMath.shouldTriggerAudioScrub(enabled = true, deltaMediaMs = 40L, deltaWallMs = 30L, timeSinceLastSnippetMs = 50L))
    }

    @Test
    fun clipPlayer_usesClosestSyncDuringScrubAndExactOnReleaseAndSupportsHoldAndLoop() {
        val player = ClipPlayer(app)
        try {
            assertTrue("Audio scrub should default to ON", player.audioScrubEnabled.value)
            assertEquals(SeekParameters.EXACT, player.activeSeekParameters.value)

            player.onScrubStart()
            assertEquals(SeekParameters.CLOSEST_SYNC, player.activeSeekParameters.value)

            player.onScrubProgress(12_300L, deltaMediaMs = 30L, deltaWallMs = 20L)
            assertEquals(12_300L, player.currentPositionMs.value)
            assertEquals(SeekParameters.CLOSEST_SYNC, player.activeSeekParameters.value)

            player.onScrubEnd(12_340L)
            assertEquals(SeekParameters.EXACT, player.activeSeekParameters.value)
            assertEquals(12_340L, player.currentPositionMs.value)

            // Hold-to-play state
            player.startHoldToPlay(10_000L)
            assertTrue(player.isHoldToPlayActive.value)
            assertEquals(10_000L, player.currentPositionMs.value)
            player.stopHoldToPlay()
            assertFalse(player.isHoldToPlayActive.value)
            assertEquals(SeekParameters.EXACT, player.activeSeekParameters.value)

            // Play around start / end toggle
            player.togglePlayAroundStart(10_000L, 60_000L)
            assertEquals(CutPreviewLoopMode.PLAY_START, player.cutPreviewLoopMode.value)
            assertEquals(8_000L, player.currentPositionMs.value)
            player.togglePlayAroundStart(10_000L, 60_000L)
            assertEquals(CutPreviewLoopMode.NONE, player.cutPreviewLoopMode.value)

            player.togglePlayAroundEnd(25_000L, 60_000L)
            assertEquals(CutPreviewLoopMode.PLAY_END, player.cutPreviewLoopMode.value)
            assertEquals(22_000L, player.currentPositionMs.value)
            player.stopCutPreviewLoop()
            assertEquals(CutPreviewLoopMode.NONE, player.cutPreviewLoopMode.value)

            player.setAudioScrubEnabled(false)
            assertFalse(player.audioScrubEnabled.value)
        } finally {
            player.release()
        }
    }

    @Test
    fun clipScreen_liveDragShowsBubbleAndMagnifier_andPlayAroundAndAudioScrubControlsWork() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 505L,
                uri = "content://media/external/video/media/505",
                title = "Long Podcast 2h",
                durationMs = 7_200_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()
        composeTestRule.runOnUiThread {
            viewModel.updateActiveClipBounds(1_800_000L, 3_600_000L)
        }

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Drag the middle window rightwards to shift start & end while preserving duration
        composeTestRule.onNodeWithTag("clip_range_slider").performTouchInput {
            down(Offset(width * 0.375f, height / 2f))
            moveBy(Offset(width * 0.10f, 0f))
            // Keep finger held during assertion if needed or inspect magnifier linger right after up
            up()
        }
        composeTestRule.waitForIdle()

        val clipAfterWindowDrag = viewModel.currentJob.value!!.clips.first()
        assertTrue("Expected start > 1800000 after window drag, was ${clipAfterWindowDrag.startMs}", clipAfterWindowDrag.startMs > 1_800_000L)
        val durationAfterShift = clipAfterWindowDrag.endMs - clipAfterWindowDrag.startMs
        assertTrue("Window drag should preserve 1800s duration (~1800000ms), got $durationAfterShift", kotlin.math.abs(durationAfterShift - 1_800_000L) < 50_000L)

        // Magnifier lingers briefly after drag so fine adjustment inside it is accessible
        composeTestRule.onNodeWithTag("clip_magnifier_strip").assertExists()
        composeTestRule.onNodeWithTag("clip_magnifier_track").performScrollTo().assertIsDisplayed()

        // Drag inside magnifier to move active handle in fine steps
        val startBeforeMag = clipAfterWindowDrag.startMs
        composeTestRule.onNodeWithTag("clip_magnifier_track").performTouchInput {
            down(Offset(width * 0.50f, height / 2f))
            moveBy(Offset(width * 0.15f, 0f))
            up()
        }
        composeTestRule.waitForIdle()
        val startAfterMag = viewModel.currentJob.value!!.clips.first().startMs
        assertTrue(
            "Dragging inside magnifier should move start by fine steps (< 5000ms), delta=${startAfterMag - startBeforeMag}",
            startAfterMag > startBeforeMag && (startAfterMag - startBeforeMag) < 5_000L
        )

        // Play around start / end toggle buttons work and show playing indicator
        composeTestRule.onNodeWithTag("play_around_start_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(CutPreviewLoopMode.PLAY_START, viewModel.clipPlayer.cutPreviewLoopMode.value)
        composeTestRule.onNodeWithTag("clip_preview_playing_pill").assertExists()

        composeTestRule.onNodeWithTag("play_around_end_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(CutPreviewLoopMode.PLAY_END, viewModel.clipPlayer.cutPreviewLoopMode.value)

        composeTestRule.onNodeWithTag("play_around_end_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(CutPreviewLoopMode.NONE, viewModel.clipPlayer.cutPreviewLoopMode.value)

        // Audio scrub toggle switch defaults ON and toggles OFF cleanly
        assertTrue(viewModel.clipPlayer.audioScrubEnabled.value)
        composeTestRule.onNodeWithTag("audio_scrub_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(viewModel.clipPlayer.audioScrubEnabled.value)

        // Check edges button still exists and invokes checkEdges cleanly
        composeTestRule.onNodeWithTag("clip_check_edges_button").performScrollTo().assertExists().performClick()
    }

    @Test
    fun clipScrubMagnifier_displaysHourFormattedTenthsOverOneHour() {
        var currentStart = 3_661_400L // 1:01:01.4
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipScrubMagnifier(
                    durationMs = 7_200_000L,
                    clipStartMs = currentStart,
                    clipEndMs = 3_720_000L,
                    activeEdgeIsStart = true,
                    sourceFps = 30f,
                    isActivelyDraggingMain = true,
                    onSelectEdge = {},
                    onRangeChange = { s, _ -> currentStart = s },
                    onScrubStart = {},
                    onScrubProgress = { _, _, _ -> },
                    onScrubEnd = {},
                    onDragInsideChanged = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("magnifier_active_time").assertTextContains("1:01:01.4")
    }
}
