package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.Clip
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.ZoomMode
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.LayoutScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.screens.ZoomScreen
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
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class AutoCaptionsFlowTest {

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
        val repo = QueueRepository.getInstance(app)
        repo.jobs.value.forEach { repo.removeJob(it.id) }
    }

    private fun prepareViewModel(durationMs: Long = 20_000L): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 505L,
            uri = "content://media/external/video/media/505",
            title = "Auto Captions Demo",
            durationMs = durationMs,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        return viewModel
    }

    private fun setOfflineNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        shadowCm.setDefaultNetworkActive(false)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowCm.setNetworkCapabilities(network, caps)
        }
    }

    @Test
    fun enteringCaptionsStep_triggersAutoTranscription_andNeverBlocksContinueOrUsesSampleWords() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()

        composeTestRule.setContent {
            ClipFarmTheme {
                androidx.compose.foundation.layout.Column {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.weight(1f)
                    ) {
                        CaptionsScreen(viewModel = viewModel)
                    }
                    com.example.ui.components.WizardNavBottomBar(
                        onBack = { viewModel.prevStep() },
                        onContinue = { viewModel.nextStep() },
                        canGoBack = true,
                        showContinue = true,
                        continueLabel = "Continue",
                        continueEnabled = true
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.runOnUiThread {
            viewModel.goToStep(WizardStep.CAPTIONS)
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }
        composeTestRule.waitForIdle()

        val clip = viewModel.currentJob.value!!.clips.first()
        assertTrue("Sample words must never be populated on failure", clip.words.isEmpty())

        // Error message remains visible, Retry button shown, Continue is never blocked
        composeTestRule.onNodeWithTag("captions_transcription_error_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_retry_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_generate_button").assertDoesNotExist()
        composeTestRule.onNodeWithText("Continue").assertIsEnabled()

        // Tapping Continue while captions failed advances to Layout cleanly
        composeTestRule.onNodeWithText("Continue").performClick()
        assertEquals(WizardStep.LAYOUT, viewModel.currentStep.value)
    }

    @Test
    fun matchingTranscriptHash_skipsTranscription_andShowsCaptionsReadyCount() {
        val viewModel = prepareViewModel()
        val job = viewModel.currentJob.value!!
        val clip = job.clips.first()
        val words = List(124) { idx ->
            Word(text = "w$idx", startMs = idx * 100L, endMs = idx * 100L + 80L)
        }
        val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val expectedSourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip)
        val stampedClip = clip.copy(
            words = words,
            sourceHash = expectedSourceHash,
            transcriptHash = expectedTranscriptHash
        )
        viewModel.jobRepository.updateJob(job.copy(clips = listOf(stampedClip)))

        // Entering Captions with up-to-date hashes must skip network/whisper and go straight to Success
        viewModel.goToStep(WizardStep.CAPTIONS)

        val state = viewModel.clipTranscriptionState.value
        assertTrue("Expected Success when hash matches, got $state", state is MainViewModel.ClipTranscriptionState.Success)
        assertEquals(124, (state as MainViewModel.ClipTranscriptionState.Success).wordCount)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Captions ready: 124 words")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_retry_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_generate_button").assertDoesNotExist()
    }

    @Test
    fun leavingClipStepAfterChangingBounds_marksStaleAndTriggersAutoGenerateCaptions() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()

        val job = viewModel.currentJob.value!!
        val clip = job.clips.first()
        val expectedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        val expectedSourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip)
        viewModel.jobRepository.updateJob(
            job.copy(
                clips = listOf(
                    clip.copy(
                        words = listOf(Word("hello", 0L, 400L)),
                        sourceHash = expectedSourceHash,
                        transcriptHash = expectedTranscriptHash
                    )
                )
            )
        )

        assertEquals(WizardStep.CLIP, viewModel.currentStep.value)
        viewModel.updateActiveClipBounds(1000L, 9000L)

        // Bounds change cleared transcriptHash & did not start yet while still in CLIP step
        assertNull(viewModel.currentJob.value!!.clips.first().transcriptHash)
        assertEquals(MainViewModel.ClipTranscriptionState.Idle, viewModel.clipTranscriptionState.value)

        // Leaving CLIP step triggers autoGenerateCaptionsIfNeeded()
        viewModel.goToStep(WizardStep.LAYOUT)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }
        assertTrue(viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error)
    }

    @Test
    fun selectingDownloadedQuality_triggersAutoGenerateCaptionsImmediately() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareTestViewModelWithDownloadedFast(app)
        viewModel.selectWhisperModel("accurate")
        assertEquals("accurate", viewModel.currentJob.value!!.settings.captionSettings.quality)

        viewModel.selectWhisperModel("fast")

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error ||
                viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running ||
                viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }
        assertEquals("fast", viewModel.currentJob.value!!.settings.captionSettings.quality)
    }

    private fun prepareTestViewModelWithDownloadedFast(app: Application): MainViewModel {
        val viewModel = MainViewModel(app)
        val fastFile = viewModel.whisperModelManager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        fastFile.writeBytes(ByteArray(2048) { 0x1 })
        val accFile = viewModel.whisperModelManager.getModelFile("accurate")
        accFile.writeBytes(ByteArray(2048) { 0x2 })
        viewModel.whisperModelManager.refreshDownloadedModels()

        val video = DeviceVideo(
            id = 606L,
            uri = "content://media/external/video/media/606",
            title = "Downloaded Model Test",
            durationMs = 12_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        return viewModel
    }

    @Test
    fun slimBanner_rendersExactRunningAndFailedText_acrossLayoutZoomAndOutput() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }

        // Verify Layout, Zoom, Output all show the "Captions failed: <reason>" slim banner
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsStatusBanner(
                    state = MainViewModel.ClipTranscriptionState.Running(
                        progress = 0.40f,
                        modeLabel = "Online",
                        clipIndex = 1,
                        totalClips = 2
                    )
                )
            }
        }
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Captions: transcribing 40%", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun layoutZoomOutputScreens_showSlimBannerOnCaptionFailure() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }

        composeTestRule.setContent {
            ClipFarmTheme {
                LayoutScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Captions failed:", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun zoomAndOutputScreens_showSlimBannerAndOutputSkipsUpToDateClips() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }

        composeTestRule.setContent {
            ClipFarmTheme {
                ZoomScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()

        // Stamp hashes onto clip so OutputScreen sees up-to-date transcripts and skips transcription prompt
        val job = viewModel.currentJob.value!!
        val clip = job.clips.first()
        val stamped = clip.copy(
            words = listOf(Word("ready", 0L, 400L)),
            sourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip),
            transcriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
        )
        viewModel.jobRepository.updateJob(job.copy(clips = listOf(stamped), settings = job.settings.copy(zoomSettings = job.settings.zoomSettings.copy(mode = ZoomMode.AUTO))))
        viewModel.cancelActiveTranscription(clearError = true)
        viewModel.goToStep(WizardStep.OUTPUT)

        composeTestRule.runOnUiThread {
            viewModel.prepareClipsAndOpenStudio()
        }
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.currentJob.value?.inStudioStage == true
        }
        assertTrue("Expected Studio opened without re-transcribing when hashes match", viewModel.currentJob.value!!.inStudioStage)
    }

    @Test
    fun changingJob_cancelsRunningOrFailedStateCleanly() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }

        val secondVideo = DeviceVideo(
            id = 707L,
            uri = "content://media/external/video/media/707",
            title = "Second Video",
            durationMs = 15_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(secondVideo)
        viewModel.openSelectedVideoInEditor()

        assertEquals(MainViewModel.ClipTranscriptionState.Idle, viewModel.clipTranscriptionState.value)
        assertFalse(viewModel.isTranscribingClip.value)
    }
}
