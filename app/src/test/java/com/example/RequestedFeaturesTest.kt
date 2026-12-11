package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.data.repository.FindClipsRepository
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.TranscriptChunkWindow
import com.example.domain.model.Clip
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.OnDeviceTranscriptionWorker
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.FindClipsStartScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.InMemoryKeyStorageBackend
import com.example.util.SecureApiKeyStore
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RequestedFeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private val trackedViewModels = mutableListOf<MainViewModel>()

    private fun createTrackedViewModel(): MainViewModel {
        return MainViewModel(app, SecureApiKeyStore(InMemoryKeyStorageBackend())).also {
            trackedViewModels.add(it)
        }
    }

    private fun clearViewModel(vm: MainViewModel) {
        runCatching {
            vm.flushPersistenceSync()
            val clearMethod = MainViewModel::class.java.getDeclaredMethod("onCleared")
            clearMethod.isAccessible = true
            clearMethod.invoke(vm)
        }
    }

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        TestWorkManagerHelper.reinitializeForTest(app)
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        File(app.filesDir, "find_clips_state.json").delete()
        app.getSharedPreferences("clipfarm_settings", Context.MODE_PRIVATE).edit().clear().commit()
        FindClipsRepository(app).resetToIdle()
        setWifiNetwork(app)
    }

    @After
    fun tearDown() {
        trackedViewModels.forEach { clearViewModel(it) }
        trackedViewModels.clear()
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

    private fun sampleVideo(id: Long, title: String = "Demo Video", durationMs: Long = 120_000L): DeviceVideo {
        return DeviceVideo(
            id = id,
            uri = "content://media/external/video/media/$id",
            title = title,
            durationMs = durationMs,
            width = 1080,
            height = 1920
        )
    }

    @Test
    fun findClipsStart_optionalLookForInput_passesToPromptPayload_andEmptyMatchesDefault() {
        val vm = createTrackedViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                FindClipsStartScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("What should it look for?")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("find_clips_look_for_input")
            .performScrollTo()
            .performTextInput("funny moments with Alex")
        composeTestRule.waitForIdle()

        assertEquals("funny moments with Alex", vm.findClipsLookForQuery.value)

        val analyzer = FindClipsMomentAnalyzer()
        val chunk = TranscriptChunkWindow(
            chunkIndex = 0,
            startMs = 0L,
            endMs = 60_000L,
            words = listOf(Word("hello", 0L, 400L), Word("world", 500L, 900L))
        )
        val defaultPayload = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1
        ).toString()
        val blankPayload = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            lookForQuery = "   "
        ).toString()
        assertEquals("Blank lookForQuery must produce exact same prompt as default", defaultPayload, blankPayload)
        assertFalse(defaultPayload.contains("Prioritise moments matching:"))

        val focusedPayload = analyzer.buildPromptPayload(
            chunk = chunk,
            targetClipCount = 3,
            clipLength = ClipLengthOption.MEDIUM,
            totalChunks = 1,
            lookForQuery = vm.findClipsLookForQuery.value
        ).toString()
        assertTrue(focusedPayload.contains("Prioritise moments matching: funny moments with Alex"))
    }

    @Test
    fun captionsScreen_downloadTranscriptButton_disabledWhileTranscribing_enabledWhenDone_andExportsSrt() {
        val gate = CompletableDeferred<Unit>()
        val vm = createTrackedViewModel()
        vm.secureApiKeyStore.saveTranscriptionApiKey("AIzaSyDownloadSrtTestKey")
        vm.cloudTranscriptionProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = vm.networkMonitor,
            apiKeyProvider = { "AIzaSyDownloadSrtTestKey" },
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    kotlinx.coroutines.runBlocking { gate.await() }
                    val payload = JSONObject()
                        .put("languageCode", "en")
                        .put("confidence", 0.96)
                        .put(
                            "words",
                            JSONArray()
                                .put(JSONObject().put("text", "First").put("startMs", 200L).put("endMs", 500L))
                                .put(JSONObject().put("text", "caption").put("startMs", 600L).put("endMs", 950L))
                        )
                    val wrapper = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(payload.toString())}}]}}]}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(wrapper.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                })
                .build(),
            endpointBaseUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"
        ).apply {
            pcmExtractorOverrideForTests = { _, _ -> FloatArray(16_000 * 3) { 0.2f } }
        }

        vm.selectVideo(sampleVideo(901L, title = "SRT Clip", durationMs = 15_000L))
        vm.setTranscriptionMode(TranscriptionMode.ONLINE_CLOUD)

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }

        try {
            vm.goToStep(WizardStep.CAPTIONS)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("captions_download_transcript_button")
                .assertIsDisplayed()
                .assertIsNotEnabled()

            gate.complete(Unit)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("captions_download_transcript_button")
                .assertIsEnabled()
                .performClick()

            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.paritySavedMessage.value != null
            }
            assertTrue(
                "Expected saved SRT message, got ${vm.paritySavedMessage.value}",
                vm.paritySavedMessage.value!!.contains("Saved SRT", ignoreCase = true)
            )
        } finally {
            gate.complete(Unit)
        }
    }

    @Test
    fun captionsScreen_multiClipStatuses_chunkStreaming_andEditReadyClipWhileNextClipTranscribes() {
        val chunk1Gate = CompletableDeferred<Unit>()
        val chunk2Gate = CompletableDeferred<Unit>()
        val clip2Gate = CompletableDeferred<Unit>()
        val requestCount = AtomicInteger(0)

        val vm = createTrackedViewModel()
        vm.secureApiKeyStore.saveTranscriptionApiKey("AIzaSyMultiClipStreamKey")
        vm.cloudTranscriptionProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = vm.networkMonitor,
            apiKeyProvider = { "AIzaSyMultiClipStreamKey" },
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val n = requestCount.incrementAndGet()
                    when (n) {
                        1 -> kotlinx.coroutines.runBlocking { chunk1Gate.await() }
                        2 -> kotlinx.coroutines.runBlocking { chunk2Gate.await() }
                        else -> kotlinx.coroutines.runBlocking { clip2Gate.await() }
                    }
                    val wordText = when (n) {
                        1 -> "ChunkOneWord"
                        2 -> "ChunkTwoWord"
                        else -> "SecondClipWord"
                    }
                    val payload = JSONObject()
                        .put("languageCode", "en")
                        .put("confidence", 0.95)
                        .put(
                            "words",
                            JSONArray().put(
                                JSONObject().put("text", wordText).put("startMs", 300L).put("endMs", 700L)
                            )
                        )
                    val wrapper = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(payload.toString())}}]}}]}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(wrapper.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                })
                .build(),
            endpointBaseUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"
        ).apply {
            pcmExtractorOverrideForTests = { range, _ ->
                val durSec = ((range.endMs - range.startMs) / 1000L).coerceAtLeast(1L).toInt()
                FloatArray(16_000 * durSec) { 0.25f }
            }
        }

        vm.selectVideo(sampleVideo(902L, title = "Multi Clip", durationMs = 90_000L))
        vm.setTranscriptionMode(TranscriptionMode.ONLINE_CLOUD)

        // Two clips: Clip 1 (0..45s -> 2 chunks of 30s+15s), Clip 2 (60s..75s -> 1 chunk)
        val job0 = vm.currentJob.value!!
        val clip1 = Clip(id = "clip_1", title = "Clip 1", startMs = 0L, endMs = 45_000L)
        val clip2 = Clip(id = "clip_2", title = "Clip 2", startMs = 60_000L, endMs = 75_000L)
        vm.jobRepository.updateJob(job0.copy(clips = listOf(clip1, clip2), activeClipId = clip1.id))

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm)
            }
        }

        try {
            vm.goToStep(WizardStep.CAPTIONS)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionStatuses.value["clip_1"] == MainViewModel.ClipTranscriptionStatus.TRANSCRIBING &&
                    vm.clipTranscriptionStatuses.value["clip_2"] == MainViewModel.ClipTranscriptionStatus.WAITING
            }
            composeTestRule.waitForIdle()

            // Verify status badges: clip_1 is transcribing, clip_2 is waiting
            composeTestRule.onNodeWithTag("captions_clip_status_clip_1", useUnmergedTree = true)
                .assertTextEquals("transcribing")
            composeTestRule.onNodeWithTag("captions_clip_status_clip_2", useUnmergedTree = true)
                .assertTextEquals("waiting")

            // Release first 30s chunk of clip_1 while chunk 2 is still running
            chunk1Gate.complete(Unit)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                val running = vm.clipTranscriptionState.value as? MainViewModel.ClipTranscriptionState.Running
                running?.partialWords?.any { it.text == "ChunkOneWord" } == true
            }
            composeTestRule.waitForIdle()

            // Switch to Highlight tab and verify streamed chunk word appears immediately before clip_1 completes
            composeTestRule.onNodeWithTag("captions_tab_highlight").performClick()
            composeTestRule.waitForIdle()
            assertTrue(
                "Expected ChunkOneWord from 30s chunk in Highlight tab before clip finishes",
                composeTestRule.onAllNodesWithText("ChunkOneWord").fetchSemanticsNodes().isNotEmpty()
            )
            // Download transcript stays disabled while clip_1 is still transcribing
            composeTestRule.onNodeWithTag("captions_download_transcript_button").assertIsNotEnabled()

            // Finish chunk 2 of clip_1 -> clip_1 becomes READY immediately while clip_2 starts TRANSCRIBING
            chunk2Gate.complete(Unit)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionStatuses.value["clip_1"] == MainViewModel.ClipTranscriptionStatus.READY &&
                    vm.clipTranscriptionStatuses.value["clip_2"] == MainViewModel.ClipTranscriptionStatus.TRANSCRIBING
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("captions_clip_status_clip_1", useUnmergedTree = true)
                .assertTextEquals("ready")
            composeTestRule.onNodeWithTag("captions_clip_status_clip_2", useUnmergedTree = true)
                .assertTextEquals("transcribing")

            // Open and edit ready Clip 1 while Clip 2 is still transcribing
            composeTestRule.onNodeWithTag("captions_clip_chip_clip_1").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("captions_download_transcript_button").assertIsEnabled()

            vm.updateWordText("clip_1", 0, "EditedFirstWord")
            composeTestRule.waitForIdle()
            assertEquals(
                "EditedFirstWord",
                vm.currentJob.value!!.clips.first { it.id == "clip_1" }.words.first().text
            )

            // Now complete Clip 2; both clips are READY and Clip 1's manual edit is preserved
            clip2Gate.complete(Unit)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionStatuses.value["clip_2"] == MainViewModel.ClipTranscriptionStatus.READY &&
                    vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
            }

            val finalJob = vm.currentJob.value!!
            assertEquals("EditedFirstWord", finalJob.clips.first { it.id == "clip_1" }.words.first().text)
            assertEquals(listOf("SecondClipWord"), finalJob.clips.first { it.id == "clip_2" }.words.map { it.text })
        } finally {
            chunk1Gate.complete(Unit)
            chunk2Gate.complete(Unit)
            clip2Gate.complete(Unit)
        }
    }

    @Test
    fun switchingProjects_keepsTranscriptionRunningInBackground_savesResults_andShowsRecentLabel() {
        val gate = CompletableDeferred<Unit>()
        val vm = createTrackedViewModel()
        vm.secureApiKeyStore.saveTranscriptionApiKey("AIzaSyBgProjectSwitchKey")
        vm.cloudTranscriptionProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = vm.networkMonitor,
            apiKeyProvider = { "AIzaSyBgProjectSwitchKey" },
            httpClient = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    kotlinx.coroutines.runBlocking { gate.await() }
                    val payload = JSONObject()
                        .put("languageCode", "en")
                        .put("confidence", 0.97)
                        .put(
                            "words",
                            JSONArray().put(
                                JSONObject().put("text", "BackgroundSavedWord").put("startMs", 250L).put("endMs", 700L)
                            )
                        )
                    val wrapper = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(payload.toString())}}]}}]}"""
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(wrapper.toResponseBody("application/json; charset=utf-8".toMediaType()))
                        .build()
                })
                .build(),
            endpointBaseUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"
        ).apply {
            pcmExtractorOverrideForTests = { _, _ -> FloatArray(16_000 * 3) { 0.25f } }
        }

        // Create Project A and start transcription
        vm.selectVideo(sampleVideo(903L, title = "Project A", durationMs = 15_000L))
        vm.setTranscriptionMode(TranscriptionMode.ONLINE_CLOUD)
        val projectAId = vm.currentJob.value!!.id
        try {
            vm.goToStep(WizardStep.CAPTIONS)

            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running &&
                    projectAId in vm.transcribingProjectIds.value
            }

            // Leave Project A via startNewVideoFromHome -> Project A keeps transcribing in background
            vm.startNewVideoFromHome()
            assertTrue(
                "Project A must remain in transcribingProjectIds after startNewVideoFromHome",
                projectAId in vm.transcribingProjectIds.value
            )

            // Create Project B, then switch back to Home and resume Project A or check Recent card label
            vm.selectVideo(sampleVideo(904L, title = "Project B", durationMs = 15_000L))
            val projectBId = vm.currentJob.value!!.id
            assertTrue(projectBId != projectAId)

            // Show HomeScreen and confirm "Transcribing…" appears on Project A's card in Recent
            composeTestRule.setContent {
                ClipFarmTheme {
                    HomeScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("home_lazy_list")
                .performScrollToNode(hasTestTag("project_card_$projectAId"))
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("project_transcribing_$projectAId", useUnmergedTree = true)
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextEquals("Transcribing\u2026")

            // Calling resumeProjectFromHome(projectBId) also keeps Project A transcribing in background
            vm.resumeProjectFromHome(projectBId)
            assertTrue(
                "Project A must remain in transcribingProjectIds after resumeProjectFromHome",
                projectAId in vm.transcribingProjectIds.value
            )

            // Complete Project A's transcription while Project B is the active foreground project
            gate.complete(Unit)
            composeTestRule.waitUntil(timeoutMillis = 5000) {
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                projectAId !in vm.transcribingProjectIds.value
            }

            // Verify Project B stayed active and Project A saved its background results
            assertEquals(projectBId, vm.currentJob.value!!.id)
            val savedProjectA = vm.jobRepository.findJobById(projectAId)
            assertNotNull(savedProjectA)
            assertEquals(
                listOf("BackgroundSavedWord"),
                savedProjectA!!.clips.first().words.map { it.text }
            )
            val persistedProjectA = vm.jobRepository.findPersistedJobById(projectAId)
            assertNotNull(persistedProjectA)
            assertEquals(
                listOf("BackgroundSavedWord"),
                persistedProjectA!!.clips.first().words.map { it.text }
            )
        } finally {
            gate.complete(Unit)
        }
    }
}
