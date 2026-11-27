package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.ThumbnailRepository
import com.example.data.repository.WaveformExtractor
import com.example.ui.MainViewModel
import com.example.ui.components.ClipTimeline
import com.example.ui.components.ClipWaveformMath
import com.example.ui.components.TimelineSegment
import com.example.ui.components.WaveformLevel
import com.example.ui.components.WaveformUiState
import com.example.ui.screens.ClipScreen
import com.example.ui.theme.ClipFarmTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ClipWaveformTest {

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
    }

    @Test
    fun waveformMath_distinguishesQuietSpeechAndPeakSegments() {
        val binCount = 30
        val samplesPerBin = 100
        val pcm = FloatArray(binCount * samplesPerBin) { idx ->
            val bin = idx / samplesPerBin
            when {
                bin < 10 -> 0.02f // quiet pause
                bin < 20 -> 0.35f // normal speech
                else -> 0.95f     // loud peak
            }
        }

        val bins = ClipWaveformMath.downsamplePcmToBins(pcm, binCount = binCount)
        assertEquals(binCount, bins.size)

        val quietLevels = bins.subList(0, 10).map { ClipWaveformMath.classifyAmplitude(it) }
        val speechLevels = bins.subList(10, 20).map { ClipWaveformMath.classifyAmplitude(it) }
        val peakLevels = bins.subList(20, 30).map { ClipWaveformMath.classifyAmplitude(it) }

        assertTrue("Quiet bins should classify as QUIET: $quietLevels", quietLevels.all { it == WaveformLevel.QUIET })
        assertTrue("Speech bins should classify as MEDIUM: $speechLevels", speechLevels.all { it == WaveformLevel.MEDIUM })
        assertTrue("Peak bins should classify as LOUD: $peakLevels", peakLevels.all { it == WaveformLevel.LOUD })
    }

    @Test
    fun waveformExtractor_missingFileReturnsNoAudioGracefully() = runBlocking {
        val result = WaveformExtractor.extractWaveform(
            context = app,
            sourceUriString = "file:///nonexistent_clip_waveform_test.mp4",
            fallbackDurationMs = 15_000L,
            binCount = 48
        )
        assertFalse(result.hasAudioTrack)
        assertEquals(48, result.bins.size)
        assertTrue(result.bins.all { it == 0f })
    }

    @Test
    fun unifiedTimeline_displaysWaveformLegendAndNoAudioFallback_andTapSeeks() {
        var seekedToMs: Long? = null
        val thumbRepo = ThumbnailRepository(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipTimeline(
                    sourceUri = "file:///nonexistent_timeline.mp4",
                    totalDurationMs = 60_000L,
                    sourceFps = 30f,
                    segments = listOf(TimelineSegment("seg_0", 0L, 60_000L)),
                    selectedSegmentId = "seg_0",
                    playheadMs = 15_000L,
                    waveformState = WaveformUiState.Ready(
                        bins = listOf(0.05f, 0.45f, 0.92f, 0.10f),
                        hasAudioTrack = true
                    ),
                    thumbnailRepository = thumbRepo,
                    onSelectSegment = {},
                    onSeekTo = { seekedToMs = it },
                    onScrubStart = {},
                    onScrubProgress = {},
                    onScrubEnd = {},
                    onTrimStart = {},
                    onTrimStartEdge = {},
                    onTrimEndEdge = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_timeline").assertIsDisplayed()
        composeTestRule.onNodeWithText("Drag track under center line · pinch to zoom").assertIsDisplayed()

        // Fixed center playhead at 15_000ms: tapping width * 0.75 (+0.25 * 60_000ms = +15_000ms) seeks around 30_000ms
        composeTestRule.onNodeWithTag("clip_timeline_canvas").performTouchInput {
            click(Offset(width * 0.75f, height * 0.7f))
        }
        composeTestRule.waitForIdle()
        val seeked = seekedToMs ?: -1L
        assertTrue("Expected tap at 0.75 width to seek around 30000ms, got $seeked", seeked in 27_000L..33_000L)
    }

    @Test
    fun unifiedTimeline_rendersCleanlyWhenNoAudioTrack() {
        val thumbRepo = ThumbnailRepository(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipTimeline(
                    sourceUri = "file:///nonexistent_no_audio.mp4",
                    totalDurationMs = 30_000L,
                    sourceFps = 30f,
                    segments = listOf(TimelineSegment("seg_0", 0L, 30_000L)),
                    selectedSegmentId = "seg_0",
                    playheadMs = 0L,
                    waveformState = WaveformUiState.Ready(
                        bins = List(24) { 0f },
                        hasAudioTrack = false
                    ),
                    thumbnailRepository = thumbRepo,
                    onSelectSegment = {},
                    onSeekTo = {},
                    onScrubStart = {},
                    onScrubProgress = {},
                    onScrubEnd = {},
                    onTrimStart = {},
                    onTrimStartEdge = {},
                    onTrimEndEdge = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("clip_timeline").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_timeline_canvas").assertIsDisplayed()
    }

    @Test
    fun clipScreen_rendersUnifiedTimelineAndWaveformWithoutScrolling() {
        val viewModel = MainViewModel(app)
        viewModel.selectVideoForPreview(
            DeviceVideo(
                id = 707L,
                uri = "file:///nonexistent_clip_screen_waveform_test.mp4",
                title = "Waveform Clip Test",
                durationMs = 90_000L,
                width = 1920,
                height = 1080,
                frameRate = 30f
            )
        )
        viewModel.openSelectedVideoInEditor()

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("clip_preview_container").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_timeline").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_timeline_canvas").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_split_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_play_pause_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_trim_outside_button").assertIsDisplayed()
    }
}
