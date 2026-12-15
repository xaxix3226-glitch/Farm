package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.media3.exoplayer.SeekParameters
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.WizardStep
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.components.ClipTimelineMath
import com.example.ui.components.TimelineSegment
import com.example.ui.components.TimelineViewport
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ClipTimelineTest {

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

    @Test
    fun segmentSplitDeleteAndBounds_enforcesSingleContinuousSegmentForContinue() {
        val oneHourMs = 3_600_000L
        val initial = ClipTimelineMath.initialSegments(0L, oneHourMs, oneHourMs)
        assertTrue(ClipTimelineMath.isSingleValidSegment(initial))

        // Split at 15:00 -> 2 segments -> Continue disabled
        val (splitOnce, right1) = ClipTimelineMath.splitAt(initial, 900_000L, "seg_1")
        assertEquals(2, splitOnce.size)
        assertEquals("seg_1", right1)
        assertFalse(ClipTimelineMath.isSingleValidSegment(splitOnce))

        // Split again at 15:30 -> 3 segments ([0..15:00], [15:00..15:30], [15:30..60:00])
        val (splitTwice, right2) = ClipTimelineMath.splitAt(splitOnce, 930_000L, "seg_2")
        assertEquals(3, splitTwice.size)
        assertEquals("seg_2", right2)

        // Delete left segment ("seg_0") and right segment ("seg_2"), leaving [15:00..15:30]
        val (afterLeftDel, _) = ClipTimelineMath.deleteSegment(splitTwice, "seg_0")
        assertEquals(2, afterLeftDel.size)
        assertFalse(ClipTimelineMath.isSingleValidSegment(afterLeftDel))

        val (afterRightDel, remainingSel) = ClipTimelineMath.deleteSegment(afterLeftDel, "seg_2")
        assertEquals(1, afterRightDel.size)
        assertEquals("seg_1", remainingSel)
        assertTrue(ClipTimelineMath.isSingleValidSegment(afterRightDel))
        assertEquals(900_000L, afterRightDel[0].startMs)
        assertEquals(930_000L, afterRightDel[0].endMs)
        assertEquals(30_000L, afterRightDel[0].durationMs)

        // Cannot delete the final remaining segment
        val (unchanged, _) = ClipTimelineMath.deleteSegment(afterRightDel, "seg_1")
        assertEquals(1, unchanged.size)
    }

    @Test
    fun trimSegmentEdges_respectsNeighborBoundsAndMinimumDuration() {
        val segments = listOf(
            TimelineSegment("seg_0", 0L, 10_000L),
            TimelineSegment("seg_1", 12_000L, 25_000L),
            TimelineSegment("seg_2", 30_000L, 60_000L)
        )
        val (minStart, maxEnd) = ClipTimelineMath.segmentAllowedBounds(segments, "seg_1", 60_000L)
        assertEquals(10_000L, minStart)
        assertEquals(30_000L, maxEnd)

        val clampedStart = ClipTimelineMath.trimSegmentStart(segments, "seg_1", 5_000L, 60_000L)
        assertEquals(10_000L, clampedStart[1].startMs)

        val clampedEnd = ClipTimelineMath.trimSegmentEnd(clampedStart, "seg_1", 40_000L, 60_000L)
        assertEquals(30_000L, clampedEnd[1].endMs)

        val clampedMinLen = ClipTimelineMath.trimSegmentStart(segments, "seg_1", 25_000L, 60_000L)
        assertEquals(25_000L - ClipTimelineMath.MIN_SEGMENT_MS, clampedMinLen[1].startMs)
    }

    @Test
    fun speedSensitiveScrubAndMomentum_slowIsPreciseAndFastAcceleratesAcrossOneHour() {
        val oneHourMs = 3_600_000L
        val trackWidth = 1_000f
        val density = 2f

        // Slow tiny drag (~20 dp/sec): damped below 1:1 ratio (3600 ms/px) for exact positioning
        val slowDelta = ClipTimelineMath.computeScrubDeltaMs(
            deltaPx = 2f,
            dtMs = 50L,
            sustainedFastMs = 0L,
            trackWidthPx = trackWidth,
            visibleSpanMs = oneHourMs,
            density = density
        )
        assertTrue("Slow delta ($slowDelta) should be damped below raw 7200ms", slowDelta in 1L..3_500L)

        // Sustained fast drag: gain > 1x raw distance
        val fastDelta = ClipTimelineMath.computeScrubDeltaMs(
            deltaPx = 40f,
            dtMs = 16L,
            sustainedFastMs = 600L,
            trackWidthPx = trackWidth,
            visibleSpanMs = oneHourMs,
            density = density
        )
        val linearRawMs = (40.0 / trackWidth * oneHourMs).toLong()
        assertTrue("Fast sustained delta ($fastDelta) should exceed linear ($linearRawMs)", fastDelta > linearRawMs)

        // Momentum velocity decays monotonically toward zero
        val v0 = 12_000f
        val v1 = ClipTimelineMath.decayMomentumVelocity(v0, 0.016f)
        val v2 = ClipTimelineMath.decayMomentumVelocity(v1, 0.016f)
        assertTrue(v1 > 0f && v1 < v0)
        assertTrue(v2 > 0f && v2 < v1)
    }

    @Test
    fun pinchZoomAndPlayheadFollow_zoomsDownToFrameDetailAndClampsBackToFullVideo() {
        val totalMs = 3_600_000L
        var vp = TimelineViewport(0L, totalMs, 1f)
        val playhead = 1_800_000L

        // Zoom in repeatedly toward frame level (~1.5s span for 30fps)
        repeat(20) {
            vp = ClipTimelineMath.applyPinchZoom(vp, zoomFactor = 1.6f, playheadMs = playhead, totalDurationMs = totalMs, sourceFps = 30f)
        }
        assertTrue("Expected zoomed-in span <= 2500ms, got ${vp.visibleSpanMs}", vp.visibleSpanMs <= 2_500L)
        assertTrue("Playhead should remain inside visible viewport", playhead in vp.visibleStartMs..vp.visibleEndMs)

        // Playhead moving past right margin shifts viewport forward
        val movedPlayhead = vp.visibleEndMs + 500L
        val followed = ClipTimelineMath.followPlayhead(vp, movedPlayhead, totalMs)
        assertTrue(followed.visibleStartMs > vp.visibleStartMs)
        assertTrue(movedPlayhead in followed.visibleStartMs..followed.visibleEndMs)

        // Pinching back out returns to stationary 1x full video
        repeat(25) {
            vp = ClipTimelineMath.applyPinchZoom(vp, zoomFactor = 0.5f, playheadMs = playhead, totalDurationMs = totalMs, sourceFps = 30f)
        }
        assertEquals(1f, vp.zoomScale, 0.001f)
        assertEquals(0L, vp.visibleStartMs)
        assertEquals(totalMs, vp.visibleEndMs)
    }

    @Test
    fun lodThumbnailBuckets_sparseWhenZoomedOutAndDenseWhenZoomedIn() {
        val oneHourMs = 3_600_000L
        val (outStep, outBuckets) = ClipTimelineMath.computeVisibleThumbnailBuckets(
            visibleStartMs = 0L,
            visibleEndMs = oneHourMs,
            totalDurationMs = oneHourMs,
            slotCount = 8
        )
        val (inStep, inBuckets) = ClipTimelineMath.computeVisibleThumbnailBuckets(
            visibleStartMs = 1_200_000L,
            visibleEndMs = 1_202_000L,
            totalDurationMs = oneHourMs,
            slotCount = 8
        )
        assertTrue("Zoomed-out 1h step should be >= 60s, was $outStep", outStep >= 60_000L)
        assertTrue("Zoomed-in 2s step should be <= 500ms, was $inStep", inStep <= 500L)
        assertTrue(outBuckets.size in 4..12)
        assertTrue(inBuckets.size in 4..12)
    }

    @Test
    fun clipPlayer_scrubThrottlingUsesClosestSyncDuringDragAndExactOnRelease() {
        val viewModel = MainViewModel(app)
        val player = viewModel.clipPlayer
        player.setClipBounds(5_000L, 25_000L, loop = false)

        player.onScrubStart()
        assertTrue(player.isUserScrubbing)
        assertEquals(SeekParameters.CLOSEST_SYNC, player.activeSeekParameters.value)

        player.onScrubProgress(12_345L)
        assertEquals(12_345L, player.currentPositionMs.value)
        assertEquals(SeekParameters.CLOSEST_SYNC, player.activeSeekParameters.value)

        player.onScrubEnd(12_500L)
        assertFalse(player.isUserScrubbing)
        assertEquals(12_500L, player.currentPositionMs.value)
        assertEquals(SeekParameters.EXACT, player.activeSeekParameters.value)
    }

    @Test
    fun mainViewModel_splitDeleteUndoAndLeaveClipReleasesTimelineResources() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 91L,
                uri = "file:///nonexistent_1h_video.mp4",
                title = "Long Talk",
                durationMs = 3_600_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()

        assertTrue(viewModel.canContinueFromClip.value)
        assertEquals(3_600_000L, viewModel.clipContinueLengthMs.value)

        // Split at 10:00 -> 2 segments -> Continue stays enabled (Cut step always lets user continue)
        viewModel.splitClipAtPlayhead(600_000L)
        assertEquals(2, viewModel.clipSegments.value.size)
        assertTrue(viewModel.canContinueFromClip.value)
        assertTrue(viewModel.canUndoClipTimeline.value)

        // Split again at 10:45 -> 3 segments
        viewModel.splitClipAtPlayhead(645_000L)
        assertEquals(3, viewModel.clipSegments.value.size)

        // Delete left and right segments, keeping middle [10:00..10:45]
        viewModel.selectClipSegment("seg_0")
        viewModel.deleteSelectedClipSegment()
        viewModel.selectClipSegment("seg_2")
        viewModel.deleteSelectedClipSegment()

        assertEquals(1, viewModel.clipSegments.value.size)
        assertTrue(viewModel.canContinueFromClip.value)
        assertEquals(45_000L, viewModel.clipContinueLengthMs.value)

        val activeClip = viewModel.currentJob.value!!.clips.first()
        assertEquals(600_000L, activeClip.startMs)
        assertEquals(645_000L, activeClip.endMs)

        // Undo restores the deleted right segment -> Continue remains enabled
        viewModel.undoClipTimelineEdit()
        assertEquals(2, viewModel.clipSegments.value.size)
        assertTrue(viewModel.canContinueFromClip.value)

        // Delete again so 1 valid segment remains, then move to Captions step -> timeline caches released
        viewModel.selectClipSegment("seg_2")
        viewModel.deleteSelectedClipSegment()
        assertTrue(viewModel.canContinueFromClip.value)

        viewModel.goToStep(WizardStep.CAPTIONS)
        assertTrue(viewModel.thumbnailRepository.snapshotTimelineCache().isEmpty())
    }

    @Test
    fun clipScreenUi_splitDisablesContinue_deleteReenablesWithLength_andRemovedControlsStayAbsent() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 515L,
                uri = "file:///nonexistent_clip_ui.mp4",
                title = "Podcast Recording",
                durationMs = 120_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Cut step layout elements (Split, Delete, Clean audio, Play/Pause, no typed start/end pills)
        composeTestRule.onNodeWithTag("clip_preview_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_length_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_playback_time_text").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_timeline").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_split_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_delete_button").assertIsDisplayed().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("clip_clean_audio_button").assertIsDisplayed()

        // Removed legacy controls & typed start/end pills must not exist
        composeTestRule.onNodeWithTag("clip_start_time_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("clip_end_time_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("cut_mode_switch").assertDoesNotExist()
        composeTestRule.onNodeWithText("-30s").assertDoesNotExist()
        composeTestRule.onNodeWithText("Check edges (preview In then Out)").assertDoesNotExist()
        composeTestRule.onNodeWithText("New Clip").assertDoesNotExist()
        composeTestRule.onNodeWithText("Audio scrub").assertDoesNotExist()
        composeTestRule.onNodeWithText("Play start").assertDoesNotExist()
        composeTestRule.onNodeWithText("Trim outside").assertDoesNotExist()

        // Continue starts enabled with Clip 2:00 badge
        composeTestRule.onNodeWithTag("wizard_continue_button").assertIsEnabled()
        composeTestRule.onNodeWithText("Clip 2:00").assertIsDisplayed()

        // Seek playhead to 30s and Split -> Continue stays enabled & Delete enables
        composeTestRule.runOnUiThread {
            viewModel.clipPlayer.seekTo(30_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_split_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wizard_continue_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("clip_delete_button").assertIsEnabled()

        // Delete removes selected right segment [0:30..2:00], leaving [0:00..0:30] -> Clip 0:30
        composeTestRule.onNodeWithTag("clip_delete_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("wizard_continue_button").assertIsEnabled()
        composeTestRule.onNodeWithText("Clip 0:30").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_delete_button").assertIsEnabled()

        // Undo restores the 2 split segments -> Continue still stays enabled
        composeTestRule.runOnUiThread {
            viewModel.undoClipTimelineEdit()
        }
        composeTestRule.waitForIdle()
        assertEquals(2, viewModel.clipSegments.value.size)
        composeTestRule.onNodeWithTag("wizard_continue_button").assertIsEnabled()
    }

    @Test
    fun pinchZoomAndFollowPlayhead_withSubRangeDomain_staysInsideDomain() {
        val totalMs = 3_600_000L
        val domStart = 600_000L
        val domEnd = 645_000L
        var vp = TimelineViewport(domStart, domEnd, 1f)
        val playhead = 622_500L

        // Zoom in repeatedly toward frame detail inside [domStart, domEnd]
        repeat(15) {
            vp = ClipTimelineMath.applyPinchZoom(
                viewport = vp,
                zoomFactor = 1.6f,
                playheadMs = playhead,
                totalDurationMs = totalMs,
                sourceFps = 30f,
                domainStartMs = domStart,
                domainEndMs = domEnd
            )
        }
        assertTrue("Expected zoomed-in span <= 2500ms, got ${vp.visibleSpanMs}", vp.visibleSpanMs <= 2_500L)
        assertTrue(vp.visibleStartMs >= domStart)
        assertTrue(vp.visibleEndMs <= domEnd)
        assertTrue(playhead in vp.visibleStartMs..vp.visibleEndMs)

        // followPlayhead clamps inside domain even if playhead approaches domain edges
        val followedEnd = ClipTimelineMath.followPlayhead(
            viewport = vp,
            playheadMs = domEnd,
            totalDurationMs = totalMs,
            domainStartMs = domStart,
            domainEndMs = domEnd
        )
        assertTrue(followedEnd.visibleStartMs >= domStart)
        assertTrue(followedEnd.visibleEndMs <= domEnd)

        // Pinching out returns to 1x across [domStart, domEnd]
        repeat(20) {
            vp = ClipTimelineMath.applyPinchZoom(
                viewport = vp,
                zoomFactor = 0.5f,
                playheadMs = playhead,
                totalDurationMs = totalMs,
                sourceFps = 30f,
                domainStartMs = domStart,
                domainEndMs = domEnd
            )
        }
        assertEquals(1f, vp.zoomScale, 0.001f)
        assertEquals(domStart, vp.visibleStartMs)
        assertEquals(domEnd, vp.visibleEndMs)
    }

    @Test
    fun mainViewModel_clipTimelineDomain_updatesOnFinalDelete_restoresOnUndo_andResetsOnNewJob() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 92L,
                uri = "file:///nonexistent_domain_video.mp4",
                title = "Domain Test",
                durationMs = 120_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()

        assertEquals(null, viewModel.clipTimelineDomain.value)

        // Split twice -> 3 segments: [0..20s], [20s..50s], [50s..120s]
        viewModel.splitClipAtPlayhead(20_000L)
        viewModel.splitClipAtPlayhead(50_000L)
        assertEquals(3, viewModel.clipSegments.value.size)
        assertEquals(null, viewModel.clipTimelineDomain.value)

        // Delete first segment -> 2 segments remain -> domain unchanged (still null)
        viewModel.selectClipSegment("seg_0")
        viewModel.deleteSelectedClipSegment()
        assertEquals(2, viewModel.clipSegments.value.size)
        assertEquals(null, viewModel.clipTimelineDomain.value)

        // Delete third segment -> 1 segment remains ([20s..50s]) -> domain narrows to (20_000L to 50_000L)
        viewModel.selectClipSegment("seg_2")
        viewModel.deleteSelectedClipSegment()
        assertEquals(1, viewModel.clipSegments.value.size)
        assertEquals(20_000L to 50_000L, viewModel.clipTimelineDomain.value)

        // Undo restores 2 segments and restores previous domain (null)
        viewModel.undoClipTimelineEdit()
        assertEquals(2, viewModel.clipSegments.value.size)
        assertEquals(null, viewModel.clipTimelineDomain.value)

        // Delete again -> domain narrows again, then opening a different video resets domain to null
        viewModel.selectClipSegment("seg_2")
        viewModel.deleteSelectedClipSegment()
        assertEquals(20_000L to 50_000L, viewModel.clipTimelineDomain.value)

        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 93L,
                uri = "file:///nonexistent_domain_video_2.mp4",
                title = "Other Video",
                durationMs = 60_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()
        assertEquals(null, viewModel.clipTimelineDomain.value)
    }

    @Test
    fun clipScreenUi_afterDeletingFirst30sOfTwoMinuteVideo_displaysZeroBasedTimesAndPreservesSourceBounds() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 94L,
                uri = "file:///nonexistent_capcut_display_video.mp4",
                title = "Two Minute Video",
                durationMs = 120_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Before cutting: 0:00 / 2:00
        composeTestRule.onNodeWithTag("clip_playback_time_text").assertIsDisplayed()
        composeTestRule.onNodeWithText("0:00 / 2:00").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Timeline ruler from 0:00 to 2:00").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Clip handles 0:00 to 2:00").assertIsDisplayed()

        // Split at 0:30, select first segment [0:00..0:30], and delete it
        composeTestRule.runOnUiThread {
            viewModel.clipPlayer.seekTo(30_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_split_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.runOnUiThread {
            viewModel.selectClipSegment("seg_0")
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_delete_button").performClick()
        composeTestRule.waitForIdle()

        // Internal source timestamps stay intact for captions, export, and Find Clips
        val activeClip = viewModel.currentJob.value!!.clips.first()
        assertEquals(30_000L, activeClip.startMs)
        assertEquals(120_000L, activeClip.endMs)

        // Display shows 0:00 / 1:30 (NOT 0:30 / 2:00) across playhead/total, ruler, and handles
        composeTestRule.onNodeWithText("0:00 / 1:30").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Timeline ruler from 0:00 to 1:30").assertIsDisplayed()
        composeTestRule.onNodeWithContentDescription("Clip handles 0:00 to 1:30").assertIsDisplayed()

        // Seeking 15s into the kept clip (source 45s) shows 0:15 / 1:30
        composeTestRule.runOnUiThread {
            viewModel.clipPlayer.seekTo(45_000L)
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("0:15 / 1:30").assertIsDisplayed()
    }
}
