package com.example

import android.app.Application
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.model.Clip
import com.example.domain.model.ExportDetails
import com.example.domain.model.ExportDiagnosticSample
import com.example.domain.model.JobSettings
import com.example.domain.model.RenderedOutput
import com.example.domain.model.computeClipSettingsHash
import com.example.export.ExportDiagnostics
import com.example.export.OutputPictureVerifier
import com.example.ui.MainViewModel
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExportDiagnosticsAndVerifierTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Before
    fun setupWorkManager() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        try {
            WorkManager.getInstance(app)
        } catch (_: IllegalStateException) {
            WorkManager.initialize(app, Configuration.Builder().build())
        }
    }

    @Test
    fun exportDiagnostics_recordsAndReturnsLast5Samples() {
        val diagnostics = ExportDiagnostics()
        for (i in 0..6) {
            val frameIndex = i * 60L
            diagnostics.recordFrame(
                frameIndex = frameIndex,
                inputW = 1920,
                inputH = 1080,
                outputW = 1080,
                outputH = 1920,
                layoutType = "Fit",
                layoutMode = "Fit (Blur)",
                uMode = 2,
                uSrcRect = floatArrayOf(0f, 0f, 1f, 1f),
                uFgDstRect = floatArrayOf(0f, 0.22f, 1f, 0.78f),
                uBgSrcRect = floatArrayOf(0.2f, 0f, 0.8f, 1f),
                sharpenStrength = 0.25f,
                scalerQuality = "High",
                presentationTimeUs = frameIndex * 33_333L
            )
        }

        val last5 = diagnostics.lastSamples(5)
        assertEquals(5, last5.size)
        assertEquals(120L, last5.first().frameIndex)
        assertEquals(360L, last5.last().frameIndex)
        assertEquals("Fit (Blur)", last5.last().layoutMode)
        assertEquals(2, last5.last().uMode)
    }

    @Test
    fun outputPictureVerifier_detectsFlatVsDetailed32x32Frames() {
        val flatPixels = IntArray(32 * 32) { Color.rgb(16, 16, 16) }
        val flatVariance = OutputPictureVerifier.computeFrameVarianceFromPixels(flatPixels)
        assertTrue("Flat pixels variance should be near zero, was $flatVariance", flatVariance < 0.01)
        assertTrue(OutputPictureVerifier.isExportCollapsed(List(5) { flatVariance }))

        val detailedPixels = IntArray(32 * 32) { idx ->
            val v = if ((idx / 32 + idx % 32) % 2 == 0) 20 else 230
            Color.rgb(v, v, v)
        }
        val detailedVariance = OutputPictureVerifier.computeFrameVarianceFromPixels(detailedPixels)
        assertTrue("Detailed checkerboard variance should be high, was $detailedVariance", detailedVariance > 1000.0)
        assertFalse(OutputPictureVerifier.isExportCollapsed(List(5) { detailedVariance }))

        val fadeTimestamps = OutputPictureVerifier.computeSampleTimestampsUs(4000L, hasVideoFades = true)
        assertEquals(5, fadeTimestamps.size)
        assertTrue(fadeTimestamps.first() >= 350_000L)
        assertTrue(fadeTimestamps.last() <= 3_650_000L)
    }

    @Test
    fun basicFramingSafeSwitch_updatesSettingsAndInvalidatesHash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 202L,
            uri = "content://media/external/video/media/202",
            title = "Test Clip",
            durationMs = 10_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()

        val clip = Clip(id = "c1", title = "Clip 1", startMs = 0L, endMs = 5000L)
        val hashOff = computeClipSettingsHash(clip, JobSettings(basicFramingSafe = false))
        val hashOn = computeClipSettingsHash(clip, JobSettings(basicFramingSafe = true))
        assertNotEquals(hashOff, hashOn)

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        assertFalse(viewModel.currentJob.value?.settings?.basicFramingSafe ?: true)
        composeTestRule.onNodeWithText("More options")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("output_sharpening_off")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals(
            com.example.domain.model.SharpeningMode.OFF,
            viewModel.currentJob.value?.settings?.sharpeningMode
        )
        viewModel.updateSettings(viewModel.currentJob.value!!.settings.copy(basicFramingSafe = true))
        assertTrue(viewModel.currentJob.value?.settings?.basicFramingSafe == true)
    }

    @Test
    fun outputScreen_showsFallbackNoticeLast5SamplesAndCopyDetails() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 203L,
            uri = "content://media/external/video/media/203",
            title = "Fallback Clip",
            durationMs = 10_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()

        val samples = (0..4).map { idx ->
            ExportDiagnosticSample(
                frameIndex = idx * 60L,
                inputW = 1920,
                inputH = 1080,
                outputW = 1080,
                outputH = 1920,
                layoutType = "Fit",
                layoutMode = "Fit (Blur)",
                uMode = 2,
                uSrcRect = "[0.000, 0.000, 1.000, 1.000]",
                uFgDstRect = "[0.000, 0.220, 1.000, 0.780]",
                uBgSrcRect = "[0.200, 0.000, 0.800, 1.000]",
                sharpenStrength = 0.20f,
                scalerQuality = "High",
                presentationTimeUs = idx * 2_000_000L
            )
        }
        val details = ExportDetails(
            sourceWidth = 1920,
            sourceHeight = 1080,
            pictureWidth = 1920,
            pictureHeight = 1080,
            blackBarsDetected = false,
            outputWidth = 1080,
            outputHeight = 1920,
            layoutMode = "Basic framing (fallback)",
            effectiveUpscaleFactor = 1.0f,
            scalerUsed = "Media3 Presentation",
            sharpeningStrength = 0f,
            sharpeningModeLabel = "Off (Basic framing)",
            encoderName = "c2.android.avc.encoder",
            mimeType = "video/avc",
            targetBitrateBps = 10_000_000,
            frameRate = 30f,
            renderPath = "Basic framing (fallback)",
            fallbackNotice = "Used basic framing because the layout effect failed",
            diagnosticSamples = samples
        )
        val currentJob = viewModel.currentJob.value!!
        val firstClip = currentJob.clips.first()
        val updatedClip = firstClip.copy(
            outputs = listOf(
                RenderedOutput(
                    label = "Main",
                    uriString = "file:///tmp/fake.mp4",
                    exportDetails = details
                )
            )
        )
        viewModel.jobRepository.updateJob(currentJob.copy(clips = listOf(updatedClip)))

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("export_details_fallback_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Used basic framing because the layout effect failed").assertIsDisplayed()
        composeTestRule.onNodeWithTag("copy_export_details_button")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_diagnostic_sample_240")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
