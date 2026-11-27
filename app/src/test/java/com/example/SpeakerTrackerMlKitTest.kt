package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.domain.layout.FrameFaceDetector
import com.example.domain.layout.SpeakerTracker
import com.example.domain.model.AspectRatio
import com.example.domain.model.Clip
import com.example.domain.model.DetectedFaceBox
import com.example.domain.model.Job
import com.example.domain.model.JobSettings
import com.example.domain.model.Layout
import com.example.domain.model.SpeakerTrackCache
import com.example.domain.model.SpeakerTrackFrame
import com.example.domain.model.VideoWindow
import com.example.domain.model.WizardStep
import com.example.export.ExportQueueRepository
import com.example.ui.MainViewModel
import com.example.ui.screens.LayoutScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import kotlinx.coroutines.runBlocking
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
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class SpeakerTrackerMlKitTest {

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
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "export_queue.json").delete()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
    }

    @Test
    fun sampleTimestamps_targetsFourFpsAndCapsLongClips() {
        val shortSamples = SpeakerTracker.sampleTimestampsMs(clipStartMs = 1_000L, clipEndMs = 3_000L)
        assertEquals(9, shortSamples.size)
        assertEquals(1_000L, shortSamples.first())
        assertEquals(3_000L, shortSamples.last())

        val longSamples = SpeakerTracker.sampleTimestampsMs(clipStartMs = 0L, clipEndMs = 600_000L)
        assertTrue(longSamples.size <= SpeakerTracker.MAX_SAMPLE_FRAMES)
        assertTrue(longSamples.size >= 400)
    }

    @Test
    fun chooseTargetFace_defaultsToLargestCenteredAndFollowsTrackingOrTapAnchor() {
        val smallSide = DetectedFaceBox(0.15f, 0.5f, 0.10f, 0.40f, 0.20f, 0.60f, trackingId = 10)
        val bigCenter = DetectedFaceBox(0.55f, 0.45f, 0.42f, 0.25f, 0.68f, 0.65f, trackingId = 22)

        val defaultPick = SpeakerTracker.chooseTargetFace(listOf(smallSide, bigCenter))
        assertEquals(bigCenter, defaultPick)

        val idPick = SpeakerTracker.chooseTargetFace(listOf(smallSide, bigCenter), preferredTrackingId = 10)
        assertEquals(smallSide, idPick)

        val tapPick = SpeakerTracker.chooseTargetFace(
            faces = listOf(smallSide, bigCenter),
            anchorX = 0.14f,
            anchorY = 0.52f
        )
        assertEquals(smallSide, tapPick)
    }

    @Test
    fun buildSmoothedCropPath_smoothsJitter_holdsGaps_andBackfillsLeadingEmptyFrames() {
        val frames = listOf(
            // Leading gap: no face at t=0
            SpeakerTrackFrame(timeMs = 0L, faces = emptyList()),
            // Face on left
            SpeakerTrackFrame(timeMs = 250L, faces = listOf(DetectedFaceBox(0.20f, 0.50f, 0.15f, 0.40f, 0.25f, 0.60f, trackingId = 1))),
            // Micro jitter inside dead zone (< 0.025)
            SpeakerTrackFrame(timeMs = 500L, faces = listOf(DetectedFaceBox(0.205f, 0.50f, 0.155f, 0.40f, 0.255f, 0.60f, trackingId = 1))),
            // Momentary occlusion gap: must hold left position rather than jumping to 0.5
            SpeakerTrackFrame(timeMs = 750L, faces = emptyList()),
            // Moves toward right side
            SpeakerTrackFrame(timeMs = 1000L, faces = listOf(DetectedFaceBox(0.80f, 0.50f, 0.75f, 0.40f, 0.85f, 0.60f, trackingId = 1))),
            SpeakerTrackFrame(timeMs = 1250L, faces = listOf(DetectedFaceBox(0.82f, 0.50f, 0.77f, 0.40f, 0.87f, 0.60f, trackingId = 1)))
        )

        val res = SpeakerTracker.buildSmoothedCropPath(
            sampledFrames = frames,
            baseWindow = VideoWindow(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )

        assertTrue(res.hasFaces)
        assertNull(res.fallbackMessage)
        assertEquals(frames.size, res.keyframes.size)
        // Leading missing frame backfilled near left speaker (panX > 0.5 centers left speaker in portrait)
        assertTrue(res.keyframes.first().panX > 0.6f)
        // Clamped within [0, 1]
        assertTrue(res.keyframes.all { it.panX in 0f..1f && it.panY in 0f..1f })
        // Moves smoothly toward right speaker by end
        assertTrue(res.keyframes.last().panX < res.keyframes.first().panX)
        // Gap hold prevents sharp dip at index 3
        val diffAtGap = abs(res.keyframes[3].panX - res.keyframes[2].panX)
        assertTrue(diffAtGap < 0.35f)
    }

    @Test
    fun trackClip_usesCacheWithoutReRunningDetector_andReportsFallbackOnZeroFacesOrError() = runBlocking {
        var detectorCalls = 0
        val emptyCache = SpeakerTrackCache(
            rawDetectionKey = SpeakerTracker.rawDetectionKey("file:///tmp/noface.mp4", 0L, 4_000L),
            sampledFrames = listOf(
                SpeakerTrackFrame(0L, emptyList()),
                SpeakerTrackFrame(250L, emptyList())
            )
        )
        val noFaceResult = SpeakerTracker.trackClip(
            context = app,
            sourceUriString = "file:///tmp/noface.mp4",
            clipStartMs = 0L,
            clipEndMs = 4_000L,
            baseWindow = VideoWindow(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920,
            existingCache = emptyCache,
            detectorFactory = {
                detectorCalls++
                object : FrameFaceDetector {
                    override suspend fun detectFaces(bitmap: android.graphics.Bitmap) = emptyList<DetectedFaceBox>()
                }
            }
        )
        assertEquals(0, detectorCalls)
        assertFalse(noFaceResult.cache.hasFaces)
        assertNotNull(noFaceResult.fallbackMessage)
        assertTrue(noFaceResult.fallbackMessage!!.contains("No faces detected"))

        // Error case (invalid source URI -> retriever error) surfaces visible fallback notice
        val errResult = SpeakerTracker.trackClip(
            context = app,
            sourceUriString = "file:///tmp/nonexistent_video_999.mp4",
            clipStartMs = 0L,
            clipEndMs = 4_000L,
            baseWindow = VideoWindow(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )
        assertFalse(errResult.cache.hasFaces)
        assertNotNull(errResult.fallbackMessage)
    }

    @Test
    fun layoutScreen_showsDetectedFaceBoxesAndSwitchesSpeakerOnTapWithoutRedetecting() {
        val viewModel = MainViewModel(app)
        val leftFace = DetectedFaceBox(0.41f, 0.45f, 0.37f, 0.30f, 0.45f, 0.60f, trackingId = 1)
        val rightFace = DetectedFaceBox(0.58f, 0.45f, 0.52f, 0.30f, 0.64f, 0.60f, trackingId = 2)
        val sampled = listOf(
            SpeakerTrackFrame(0L, listOf(leftFace, rightFace)),
            SpeakerTrackFrame(250L, listOf(leftFace, rightFace))
        )
        val initialPath = SpeakerTracker.buildSmoothedCropPath(
            sampledFrames = sampled,
            baseWindow = VideoWindow(),
            srcW = 1920,
            srcH = 1080,
            dstW = 1080,
            dstH = 1920
        )
        val cache = SpeakerTrackCache(
            rawDetectionKey = SpeakerTracker.rawDetectionKey("file:///tmp/two.mp4", 0L, 5_000L),
            sampledFrames = sampled,
            keyframes = initialPath.keyframes,
            chosenTrackingId = initialPath.chosenTrackingId,
            hasFaces = true,
            fallbackMessage = null
        )

        val job = Job(
            id = "job_faces_ui",
            name = "Two Speakers",
            sourceUri = "file:///tmp/two.mp4",
            sourceName = "two.mp4",
            sourceDurationMs = 10_000L,
            sourceWidth = 1920,
            sourceHeight = 1080,
            clips = listOf(
                Clip(
                    id = "c1",
                    title = "Debate",
                    startMs = 0L,
                    endMs = 5_000L,
                    speakerTrackCache = cache,
                    selectedSpeakerId = initialPath.chosenTrackingId
                )
            ),
            settings = JobSettings(
                aspect = AspectRatio.NINE_SIXTEEN,
                layout = Layout.Canvas(window = initialPath.centeredWindow, followSpeaker = true)
            ),
            currentStepId = WizardStep.LAYOUT.id,
            activeClipId = "c1"
        )
        viewModel.jobRepository.updateJob(job)

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("layout_face_box_0").assertExists()
        composeTestRule.onNodeWithTag("layout_face_box_1").assertExists()

        // Tap left speaker face box (index 0) and confirm selectedSpeakerId updates cleanly from cache
        composeTestRule.onNodeWithTag("layout_face_box_0").performClick()
        composeTestRule.waitForIdle()

        val updatedClip = viewModel.currentJob.value!!.clips.first()
        assertEquals(1, updatedClip.selectedSpeakerId)

        // Switching back via Speaker 2 chip also updates cleanly without re-running detection
        composeTestRule.onNodeWithTag("layout_speaker_chips_row").performScrollTo()
        composeTestRule.onNodeWithTag("layout_speaker_chip_1").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, viewModel.currentJob.value!!.clips.first().selectedSpeakerId)
    }

    @Test
    fun layoutScreen_showsVisibleFallbackNoticeWhenNoFacesDetected() {
        val viewModel = MainViewModel(app)
        val fallbackMsg = "No faces detected in this clip; using centered crop."
        val emptyCache = SpeakerTrackCache(
            rawDetectionKey = SpeakerTracker.rawDetectionKey("file:///tmp/landscape.mp4", 0L, 5_000L),
            sampledFrames = listOf(SpeakerTrackFrame(0L, emptyList())),
            keyframes = emptyList(),
            hasFaces = false,
            fallbackMessage = fallbackMsg
        )
        val job = Job(
            id = "job_no_faces_ui",
            name = "Scenery",
            sourceUri = "file:///tmp/landscape.mp4",
            sourceName = "landscape.mp4",
            sourceDurationMs = 10_000L,
            clips = listOf(
                Clip(
                    id = "c1",
                    title = "Mountains",
                    startMs = 0L,
                    endMs = 5_000L,
                    speakerTrackCache = emptyCache
                )
            ),
            settings = JobSettings(
                aspect = AspectRatio.NINE_SIXTEEN,
                layout = Layout.Canvas(followSpeaker = true)
            ),
            currentStepId = WizardStep.LAYOUT.id,
            activeClipId = "c1"
        )
        viewModel.jobRepository.updateJob(job)

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("layout_speaker_fallback_notice").assertExists()
        composeTestRule.onNodeWithText(fallbackMsg).assertExists()
    }
}
