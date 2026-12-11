package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.ClipAudioRange
import com.example.domain.WhisperProvider
import com.example.domain.model.CaptionSettings
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.OnDeviceTranscriptionWorker
import com.example.domain.transcription.TranscriptionProgressUpdate
import com.example.domain.transcription.TranscriptionResult
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.io.RandomAccessFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UserFixesVerificationTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TestWorkManagerHelper.reinitializeForTest(app)
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        app.getSharedPreferences("clipfarm_settings", Context.MODE_PRIVATE).edit().clear().commit()
        setWifiNetwork(app)
    }

    @After
    fun tearDown() {
        OnDeviceTranscriptionWorker.whisperProviderOverrideForTests = null
        WorkManager.getInstance(app).cancelAllWork()
    }

    private fun setWifiNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            val shadowCaps = Shadows.shadowOf(caps)
            shadowCaps.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
        shadowCm.setDefaultNetworkActive(true)
    }

    private fun sampleVideo(id: Long = 901L, title: String = "Test Clip"): DeviceVideo {
        return DeviceVideo(
            id = id,
            uri = "content://media/external/video/media/$id",
            title = title,
            durationMs = 15_000L,
            width = 1080,
            height = 1920
        )
    }

    @Test
    fun mainActivity_onPause_pausesPlayerAndDoesNotAutoResume() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).create().start().resume()
        val activity = controller.get()
        val vm = ViewModelProvider(activity)[MainViewModel::class.java]
        vm.selectVideo(sampleVideo())
        vm.clipPlayer.play()
        assertTrue(vm.clipPlayer.exoPlayer.playWhenReady)

        controller.pause()
        assertFalse("Player must pause when MainActivity goes to background", vm.clipPlayer.exoPlayer.playWhenReady)
        assertFalse(vm.clipPlayer.isPlaying.value)

        controller.resume()
        assertFalse("Player must not auto-resume when app returns", vm.clipPlayer.exoPlayer.playWhenReady)
        assertFalse(vm.clipPlayer.isPlaying.value)
        controller.stop().destroy()
    }

    @Test
    fun emojisDefaultFalseForNewProjects_andCaptionsSwitchTogglesIt() {
        val vm = MainViewModel(app)
        vm.selectVideo(sampleVideo())
        val initialJob = vm.currentJob.value!!
        assertFalse("emojisEnabled should default to false for new projects", initialJob.settings.captionSettings.emojisEnabled)
        assertFalse(CaptionSettings().emojisEnabled)

        vm.goToStep(WizardStep.CAPTIONS)
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_emojis_switch").assertIsDisplayed().assertIsOff()
        composeTestRule.onNodeWithTag("captions_emojis_switch").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_emojis_switch").assertIsOn()
        assertTrue(vm.currentJob.value!!.settings.captionSettings.emojisEnabled)
    }

    @Test
    fun defaultTranscriptionSetting_persistsForNewProjectsOnlyAndLeavesExistingUntouched() {
        val vm = MainViewModel(app)
        // Existing project created while default is Online
        vm.selectVideo(sampleVideo(101L, "Existing Online Project"))
        val existingJobId = vm.currentJob.value!!.id
        assertEquals(TranscriptionMode.ONLINE_CLOUD, vm.currentJob.value!!.settings.captionSettings.mode)

        // User opens Settings and selects On-device as default
        composeTestRule.setContent {
            ClipFarmTheme {
                SettingsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_default_transcription_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_default_transcription_on_device").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals(TranscriptionMode.ON_DEVICE_WHISPER, vm.defaultTranscriptionMode.value)
        // Existing active job must NOT change when setting default
        assertEquals(
            TranscriptionMode.ONLINE_CLOUD,
            vm.currentJob.value!!.settings.captionSettings.mode
        )
        vm.flushPersistenceSync()

        // New ViewModel (restarted app) reads saved preference and creates new projects with On-device
        val restartedVm = MainViewModel(app)
        assertEquals(TranscriptionMode.ON_DEVICE_WHISPER, restartedVm.defaultTranscriptionMode.value)

        // Existing saved project still keeps Online
        restartedVm.resumeProjectFromHome(existingJobId)
        assertEquals(
            TranscriptionMode.ONLINE_CLOUD,
            restartedVm.currentJob.value!!.settings.captionSettings.mode
        )

        // Brand-new project starts with On-device
        restartedVm.selectVideo(sampleVideo(202L, "New OnDevice Project"))
        assertEquals(
            TranscriptionMode.ON_DEVICE_WHISPER,
            restartedVm.currentJob.value!!.settings.captionSettings.mode
        )
    }

    @Test
    fun transcriptionOutcomes_zeroWordsCancelledAndError_alwaysShowVisibleMessage() {
        val vm = MainViewModel(app)
        vm.secureApiKeyStore.saveTranscriptionApiKey("AIzaFakeTestKeyForOutcomeTest123")

        val manager = vm.whisperModelManager
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        RandomAccessFile(fastFile, "rw").use { it.setLength(manager.modelFast.estimatedSizeBytes) }
        manager.refreshDownloadedModels()

        vm.whisperProvider.nativeLoadedCheck = { true }
        vm.whisperProvider.audioExtractorFn = { _, _, _, _, _ -> FloatArray(1600) } // silence -> 0 words

        vm.selectVideo(sampleVideo(303L, "Zero Words Test"))
        vm.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        vm.updateCaptionSettings { it.copy(quality = "fast") }
        vm.goToStep(WizardStep.CAPTIONS)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }

        // 1. Zero words -> "No speech found"
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("No speech found", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // 2. Cancelled -> "Cancelled"
        val blockGate = CompletableDeferred<Unit>()
        vm.whisperProvider.audioExtractorFn = { _, _, _, _, _ ->
            blockGate.await()
            FloatArray(1600)
        }
        vm.transcribeClipById(clearTranscriptHash = true)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running
        }
        vm.cancelActiveTranscription()
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Cancelled
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Cancelled", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        blockGate.complete(Unit)

        // 3. Error -> actual error message visible
        vm.whisperProvider.audioExtractorFn = { _, _, _, _, _ ->
            throw IllegalStateException("Decoder exploded on frame 42")
        }
        vm.transcribeClipById(clearTranscriptHash = true)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Error
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Decoder exploded on frame 42", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
    }

    @Test
    fun switchingTranscriptionModeWithManualEdits_promptsAndOnlyRetranscribesOnSwitchAnyway() {
        val vm = MainViewModel(app)
        vm.selectVideo(sampleVideo(404L, "Manual Edits Mode Switch"))
        val job = vm.currentJob.value!!
        val clip = job.clips.first()
        val editedWords = listOf(
            Word("Custom", 100L, 450L),
            Word("edited", 460L, 900L)
        )
        vm.jobRepository.updateJob(
            job.copy(
                currentStepId = WizardStep.CAPTIONS.id,
                clips = listOf(
                    clip.copy(
                        words = editedWords,
                        hasManualTranscriptEdits = true,
                        transcriptHash = "manual_hash"
                    )
                )
            )
        )
        vm.goToStep(WizardStep.CAPTIONS)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        // Try switching Online -> On-device
        vm.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        composeTestRule.waitForIdle()

        // Dialog appears; mode & edits unchanged so far
        composeTestRule.onNodeWithTag("mode_switch_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Switching will replace your edited captions.").assertIsDisplayed()
        assertEquals(TranscriptionMode.ONLINE_CLOUD, vm.currentJob.value!!.settings.captionSettings.mode)

        // Pick "Keep editing"
        composeTestRule.onNodeWithTag("mode_switch_keep_editing_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mode_switch_confirm_dialog").assertDoesNotExist()
        assertEquals(TranscriptionMode.ONLINE_CLOUD, vm.currentJob.value!!.settings.captionSettings.mode)
        assertTrue(vm.currentJob.value!!.clips.first().hasManualTranscriptEdits)
        assertEquals(editedWords, vm.currentJob.value!!.clips.first().words)

        // Switch again and pick "Switch anyway"
        vm.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("mode_switch_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mode_switch_anyway_button").performClick()
        composeTestRule.waitForIdle()

        assertNull(vm.pendingModeSwitchTarget.value)
        assertEquals(TranscriptionMode.ON_DEVICE_WHISPER, vm.currentJob.value!!.settings.captionSettings.mode)
        assertFalse(vm.currentJob.value!!.clips.first().hasManualTranscriptEdits)
    }
}
