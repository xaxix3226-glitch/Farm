package com.example

import android.app.Application
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.data.repository.WaveformExtractor
import com.example.ui.MainViewModel
import com.example.ui.components.ClipAudioWaveformOverlay
import com.example.ui.components.ClipWaveformMath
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
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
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
    fun waveformOverlay_displaysLegendAndNoAudioFallback_andTapSeeks() {
        var seekedToMs: Long? = null
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipAudioWaveformOverlay(
                    waveformState = WaveformUiState.Ready(
                        bins = listOf(0.05f, 0.45f, 0.92f, 0.10f),
                        hasAudioTrack = true
                    ),
                    durationMs = 60_000L,
                    clipStartMs = 10_000L,
                    clipEndMs = 40_000L,
                    currentPositionMs = 15_000L,
                    onSeekTo = { seekedToMs = it }
                )
            }
        }

        composeTestRule.onNodeWithTag("clip_waveform_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithText("Audio waveform").assertIsDisplayed()
        composeTestRule.onNodeWithText("Quiet").assertIsDisplayed()
        composeTestRule.onNodeWithText("Speech").assertIsDisplayed()
        composeTestRule.onNodeWithText("Peak").assertIsDisplayed()

        // Tap near the center of the waveform canvas (~30_000ms)
        composeTestRule.onNodeWithTag("clip_waveform_canvas").performTouchInput {
            click(Offset(width * 0.5f, height * 0.5f))
        }
        composeTestRule.waitForIdle()
        val seeked = seekedToMs ?: -1L
        assertTrue("Expected tap near center to seek around 30000ms, got $seeked", seeked in 27_000L..33_000L)
    }

    @Test
    fun waveformOverlay_showsNoAudioLabelWhenNoAudioTrack() {
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipAudioWaveformOverlay(
                    waveformState = WaveformUiState.Ready(
                        bins = List(24) { 0f },
                        hasAudioTrack = false
                    ),
                    durationMs = 30_000L,
                    clipStartMs = 0L,
                    clipEndMs = 15_000L,
                    currentPositionMs = 0L,
                    onSeekTo = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Audio waveform (no audio)").assertIsDisplayed()
    }

    @Test
    fun clipScreen_rendersWaveformOverlayBelowTimeline() {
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

        composeTestRule.onNodeWithTag("clip_range_slider_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_waveform_overlay").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("clip_waveform_canvas").assertIsDisplayed()
    }
}
