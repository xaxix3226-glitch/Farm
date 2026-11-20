package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.QueueRepository
import com.example.domain.layout.SharpnessMeter
import com.example.domain.model.Layout
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.ZoomType
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.MainViewModel
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.OutputScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.NetworkStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class TranscriptionModalTest {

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

    private fun prepareTestViewModel(): MainViewModel {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 101L,
            uri = "content://media/external/video/media/101",
            title = "Sample Clip",
            durationMs = 15_000L,
            width = 1920,
            height = 1080
        )
        viewModel.selectVideoForPreview(video)
        viewModel.openSelectedVideoInEditor()
        return viewModel
    }

    private fun setCellularNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            val shadowCaps = Shadows.shadowOf(caps)
            shadowCaps.addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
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
    fun newJob_defaultsToOnlineCloudAndAllowsMobileData() {
        val viewModel = prepareTestViewModel()
        val captionSettings = viewModel.currentJob.value?.settings?.captionSettings
        assertEquals(TranscriptionMode.ONLINE_CLOUD, captionSettings?.mode)
        assertEquals(true, captionSettings?.allowMobileData)
    }

    @Test
    fun captionsScreen_tappingModelsPill_opensTranscriptionModal() {
        val viewModel = prepareTestViewModel()

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("manage_whisper_models_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_online_cloud").assertExists()
        composeTestRule.onNodeWithTag("allow_mobile_data_switch").assertExists()
        composeTestRule.onNodeWithTag("model_card_fast").assertExists()
        composeTestRule.onNodeWithTag("model_card_accurate").assertExists()
    }

    @Test
    fun captionsScreen_selectingUndownloadedQualityInOnDeviceMode_syncsAndOpensModal() {
        val viewModel = prepareTestViewModel()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("fast")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("quality_option_fast").performClick()
        composeTestRule.waitForIdle()

        assertEquals("fast", viewModel.whisperModelManager.selectedModelId.value)
        assertEquals("fast", viewModel.currentJob.value?.settings?.captionSettings?.quality)
        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
    }

    @Test
    fun outputScreen_workItOutWithoutModelInOnDeviceMode_requiresDownloadOrSwitchOnline() {
        val viewModel = prepareTestViewModel()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("work_it_out_and_review_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("require_model_download_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("continue_without_download_button").assertDoesNotExist()
    }

    @Test
    fun outputScreen_workItOutWhenOnlineConnected_alwaysAsksOnlineOrOnDevice() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setCellularNetwork(app)
        val viewModel = prepareTestViewModel()
        viewModel.networkMonitor.refresh()
        assertEquals(NetworkStatus.ONLINE_CELLULAR, viewModel.networkMonitor.currentStatus())

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("work_it_out_and_review_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("continue_online_button")
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun captionsScreen_retryAndEngineChooser_showsRetryOnlyAndOpensChooser() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setCellularNetwork(app)
        val viewModel = prepareTestViewModel()
        viewModel.networkMonitor.refresh()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("captions_generate_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("captions_retry_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_online_cloud").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_on_device_whisper").assertIsDisplayed()
    }

    @Test
    fun captionsScreen_failedTranscription_showsErrorAndRetryButton() {
        val viewModel = prepareTestViewModel()
        viewModel.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        viewModel.deleteWhisperModel("accurate")

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }

        viewModel.transcribeClipById(clearTranscriptHash = true)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            viewModel.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_transcription_error_card")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_retry_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("captions_switch_engine_button").assertIsDisplayed()
    }

    @Test
    fun mainViewModel_enforcesSoftZoomCapOnManualMoments() {
        val viewModel = prepareTestViewModel()
        val job = viewModel.currentJob.value!!
        val clip = job.clips.first()

        // 1920x1080 source in 9:16 Fill layout -> softCapScale is 1.0f, but floor is 1.12f so zoom stays visible
        viewModel.updateActiveLayout(Layout.Fill())
        viewModel.addMomentAtPlayhead(clip.id)
        val clipAfterFill = viewModel.currentJob.value!!.clips.first()
        assertTrue(
            "Expected manual zoom moment added with >= 1.12f scale in Fill",
            clipAfterFill.zoomMoments.isNotEmpty()
        )
        assertEquals(1.12f, clipAfterFill.zoomMoments.first().toScale, 0.001f)

        // Switch to Fit Blur -> softCapScale > 1.12f -> trying 2.2x should clamp cleanly to cap
        val fitLayout = Layout.Fit()
        viewModel.updateActiveLayout(fitLayout)
        val (outW, outH) = SharpnessMeter.outputDimensions(job.settings.resolution, job.settings.aspect)
        val expectedCap = SharpnessMeter.softZoomCapScale(fitLayout, job.sourceWidth, job.sourceHeight, outW, outH)
        viewModel.addMomentAtPlayhead(clip.id)
        val addedMoment = viewModel.currentJob.value!!.clips.first().zoomMoments.first()
        viewModel.updateMomentScale(clip.id, addedMoment.id, 2.2f)

        val clampedMoment = viewModel.currentJob.value!!.clips.first().zoomMoments.first()
        assertTrue(
            "Expected clamped scale <= $expectedCap, got ${clampedMoment.toScale}",
            clampedMoment.toScale <= expectedCap + 0.001f
        )
        assertTrue(
            "Expected clamped scale >= 1.12f, got ${clampedMoment.toScale}",
            clampedMoment.toScale >= 1.12f - 0.001f
        )
    }

    @Test
    fun outputScreen_onlineModeWhenOffline_promptsTranscriptionModal() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setOfflineNetwork(app)
        val viewModel = prepareTestViewModel()
        viewModel.networkMonitor.refresh()
        assertEquals(NetworkStatus.OFFLINE, viewModel.networkMonitor.currentStatus())

        composeTestRule.setContent {
            ClipFarmTheme {
                OutputScreen(viewModel = viewModel)
            }
        }

        composeTestRule.onNodeWithTag("work_it_out_and_review_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("transcription_settings_sheet").assertIsDisplayed()
    }

    @Test
    fun networkMonitor_andMicDictation_enforceOnlineConnectionAndAllowCellular() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        setCellularNetwork(app)
        val viewModel = prepareTestViewModel()
        assertEquals(NetworkStatus.ONLINE_CELLULAR, viewModel.networkMonitor.currentStatus())
        assertEquals(null, viewModel.networkMonitor.checkOnlineAllowed(allowMobileData = true, actionLabel = "mic dictation"))
        assertTrue(viewModel.networkMonitor.checkOnlineAllowed(allowMobileData = false, actionLabel = "mic dictation") != null)

        setOfflineNetwork(app)
        viewModel.networkMonitor.refresh()
        viewModel.startMicDictation()
        val state = viewModel.micDictationState.value
        assertTrue("Expected offline Error state for mic dictation, got $state", state is MainViewModel.MicDictationState.Error)
        assertTrue((state as MainViewModel.MicDictationState.Error).isOfflineError)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun whisperModelManager_tracksDownloadedModelIdsReactively() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        fastFile.writeBytes(ByteArray(2048) { 0x2 })

        manager.refreshDownloadedModels()
        assertTrue(manager.downloadedModelIds.value.contains("fast"))

        var selectedId = ""
        composeTestRule.setContent {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ClipFarmTheme {
                TranscriptionSettingsSheet(
                    modelManager = manager,
                    onDownloadModel = {},
                    onDeleteModel = { manager.deleteModel(it) },
                    onSelectModel = {
                        selectedId = it
                        manager.selectModel(it)
                    },
                    onDismiss = {},
                    sheetState = sheetState
                )
            }
        }

        composeTestRule.onNodeWithTag("model_card_fast")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertEquals("fast", selectedId)

        composeTestRule.onNodeWithTag("delete_model_fast")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
    }
}
