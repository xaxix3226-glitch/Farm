package com.example

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl
import com.example.data.model.DeviceVideo
import com.example.domain.WhisperTranscriptionJniResult
import com.example.domain.WhisperWordJni
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.domain.transcription.ClipAudioRange
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.OnDeviceTranscriptionWorker
import com.example.domain.transcription.TranscriptionProgressUpdate
import com.example.domain.transcription.TranscriptionStage
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import java.io.RandomAccessFile
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TranscriptionImprovementsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application
    private val trackedViewModels = mutableListOf<MainViewModel>()

    private fun createTrackedViewModel(): MainViewModel {
        return MainViewModel(app).also { trackedViewModels.add(it) }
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
        app.getSharedPreferences("clipfarm_settings", Context.MODE_PRIVATE).edit().clear().commit()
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

    private fun sampleVideo(id: Long = 801L, durationMs: Long = 10_000L): DeviceVideo {
        return DeviceVideo(
            id = id,
            uri = "content://media/external/video/media/$id",
            title = "Transcription Test Video",
            durationMs = durationMs,
            width = 1080,
            height = 1920
        )
    }

    private fun ensureFastWhisperModelDownloaded(vm: MainViewModel) {
        val manager = vm.whisperModelManager
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        RandomAccessFile(fastFile, "rw").use { it.setLength(manager.modelFast.estimatedSizeBytes) }
        manager.refreshDownloadedModels()
    }

    // -------------------------------------------------------------------------
    // Requirement 1: Pause video preview during on-device transcription
    // -------------------------------------------------------------------------

    @Test
    fun onDeviceTranscription_pausesVideoPreview_andUserCanOverrideByTappingPlay() {
        val vm = createTrackedViewModel()
        ensureFastWhisperModelDownloaded(vm)

        val stage3Gate = CompletableDeferred<Unit>()
        vm.whisperProvider.nativeLoadedCheck = { true }
        vm.whisperProvider.initContextFn = { 42L }
        vm.whisperProvider.audioExtractorFn = { _, _, _, _, onProg ->
            onProg(1f)
            FloatArray(16_000 * 5) { 0.25f }
        }
        vm.whisperProvider.transcribeWindowFn = { _, _, _, _, _ ->
            kotlinx.coroutines.runBlocking { stage3Gate.await() }
            WhisperTranscriptionJniResult(
                words = arrayOf(
                    WhisperWordJni("Hello", 100L, 450L),
                    WhisperWordJni("world", 500L, 900L)
                ),
                detectedLanguageCode = "en",
                languageConfidence = 0.99f
            )
        }

        vm.selectVideo(sampleVideo(801L))
        vm.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        vm.updateCaptionSettings { it.copy(quality = "fast") }

        // Start playback before entering Captions / starting on-device transcription
        vm.clipPlayer.play()
        assertTrue("Precondition: player should be playing before transcription", vm.clipPlayer.exoPlayer.playWhenReady)

        vm.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running &&
                !vm.clipPlayer.exoPlayer.playWhenReady
        }
        assertFalse(
            "Video preview must be paused while on-device transcription is running",
            vm.clipPlayer.exoPlayer.playWhenReady
        )

        // Stays paused while on-device transcription emits progress updates
        assertFalse(
            "Video preview must stay paused while on-device transcription runs",
            vm.clipPlayer.exoPlayer.playWhenReady
        )

        // User taps play -> override must stick and let playback stay active
        vm.clipPlayer.togglePlayPause()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(
            "User tap to play must override the pause while on-device transcription is running",
            vm.clipPlayer.exoPlayer.playWhenReady
        )

        stage3Gate.complete(Unit)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }

        // Next run when paused should stay paused on completion (no auto-resume)
        vm.clipPlayer.pause()
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertFalse(vm.clipPlayer.exoPlayer.playWhenReady)

        val secondGate = CompletableDeferred<Unit>()
        vm.whisperProvider.transcribeWindowFn = { _, _, _, _, _ ->
            kotlinx.coroutines.runBlocking { secondGate.await() }
            WhisperTranscriptionJniResult(
                words = arrayOf(WhisperWordJni("Done", 100L, 400L)),
                detectedLanguageCode = "en",
                languageConfidence = 0.99f
            )
        }
        vm.clipPlayer.play()
        assertTrue(vm.clipPlayer.exoPlayer.playWhenReady)
        vm.transcribeClipById(clearTranscriptHash = true)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running &&
                !vm.clipPlayer.exoPlayer.playWhenReady
        }
        secondGate.complete(Unit)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }
        assertFalse("Preview must remain paused after on-device transcription finishes", vm.clipPlayer.exoPlayer.playWhenReady)
    }

    @Test
    fun onlineCloudTranscription_doesNotForcePauseVideoPreview() {
        val gate = CompletableDeferred<Unit>()
        val customUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                kotlinx.coroutines.runBlocking { gate.await() }
                val payload = JSONObject().put("languageCode", "en").put("confidence", 0.95)
                    .put("words", org.json.JSONArray())
                val body = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(payload.toString())}}]}}]}"""
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()

        val vm = createTrackedViewModel()
        vm.secureApiKeyStore.saveTranscriptionApiKey("AIzaSyOnlinePreviewTestKey")
        vm.cloudTranscriptionProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = vm.networkMonitor,
            apiKeyProvider = { "AIzaSyOnlinePreviewTestKey" },
            httpClient = client,
            endpointBaseUrl = customUrl
        ).apply {
            pcmExtractorOverrideForTests = { _, _ -> FloatArray(16_000 * 3) { 0.25f } }
        }

        vm.selectVideo(sampleVideo(802L))
        vm.setTranscriptionMode(TranscriptionMode.ONLINE_CLOUD)
        vm.clipPlayer.play()
        assertTrue(vm.clipPlayer.exoPlayer.playWhenReady)

        vm.goToStep(WizardStep.CAPTIONS)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running
        }
        assertTrue(
            "Online transcription must NOT force-pause the video preview",
            vm.clipPlayer.exoPlayer.playWhenReady
        )
        gate.complete(Unit)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }
    }

    // -------------------------------------------------------------------------
    // Requirement 2: CloudTranscriptionProvider Semaphore(3), ordered merge & 429 retry
    // -------------------------------------------------------------------------

    @Test
    fun cloudTranscriptionProvider_runsUpTo3ChunksConcurrently_updatesProgress_andMergesInOrder() = runBlocking {
        val networkMonitor = NetworkMonitor(app)
        try {
            val activeCount = AtomicInteger(0)
            val maxConcurrent = AtomicInteger(0)
            val requestSeq = AtomicInteger(0)
            val threeConcurrentReached = CountDownLatch(3)
            val customUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"

            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val current = activeCount.incrementAndGet()
                    maxConcurrent.updateAndGet { prev -> maxOf(prev, current) }
                    threeConcurrentReached.countDown()
                    val callNum = requestSeq.getAndIncrement()
                    try {
                        // Wait until all 3 slots are occupied on the first batch to prove concurrency = 3
                        if (callNum < 3) {
                            threeConcurrentReached.await(3, TimeUnit.SECONDS)
                        }
                        val reqBody = chain.request().body
                        val buffer = okio.Buffer()
                        reqBody?.writeTo(buffer)
                        val jsonText = buffer.readUtf8()
                        val b64 = JSONObject(jsonText)
                            .getJSONArray("contents").getJSONObject(0)
                            .getJSONArray("parts").getJSONObject(0)
                            .getJSONObject("inlineData").getString("data")
                        // Tag chunk index via PCM sample amplitude encoded in WAV header/data -> simpler: track via byte length or delay!
                        // Instead, decode sample 0 from WAV bytes (offset 44..45 little endian short)
                        val wavBytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                        val lo = wavBytes[44].toInt() and 0xFF
                        val hi = wavBytes[45].toInt()
                        val sample0 = (hi shl 8) or lo
                        // Encode chunk index as sample0 = (chunkIndex + 1) * 1000
                        val chunkIndex = ((sample0 + 500) / 1000) - 1

                        // Intentionally slow down earlier chunks so later chunks finish first!
                        if (chunkIndex == 0) Thread.sleep(80)
                        if (chunkIndex == 1) Thread.sleep(40)

                        val respPayload = JSONObject()
                            .put("languageCode", "en")
                            .put("confidence", 0.9f)
                            .put(
                                "words",
                                org.json.JSONArray().put(
                                    JSONObject()
                                        .put("text", "chunk$chunkIndex")
                                        .put("startMs", 1000L)
                                        .put("endMs", 1500L)
                                )
                            )
                        val wrapper = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(respPayload.toString())}}]}}]}"""
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(wrapper.toResponseBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                    } finally {
                        activeCount.decrementAndGet()
                    }
                })
                .build()

            val provider = CloudTranscriptionProvider(
                context = app,
                networkMonitor = networkMonitor,
                apiKeyProvider = { "AIzaSyTestParallelKey" },
                httpClient = client,
                endpointBaseUrl = customUrl
            ).apply {
                // 6 chunks x 30s = 180s at 16 kHz. Stamp first sample of each chunk to identify its index cleanly.
                pcmExtractorOverrideForTests = { _, _ ->
                    val samplesPerChunk = 16_000 * 30
                    FloatArray(samplesPerChunk * 6) { idx ->
                        val chunkIdx = idx / samplesPerChunk
                        val posInChunk = idx % samplesPerChunk
                        if (posInChunk == 0) {
                            ((chunkIdx + 1) * 1000) / 32767f
                        } else {
                            0.25f
                        }
                    }
                }
            }

            val progressUpdates = Collections.synchronizedList(mutableListOf<TranscriptionProgressUpdate>())
            val result = provider.transcribeOnlineDetailed(
                clipAudioRange = ClipAudioRange("content://media/external/video/media/999", 0L, 180_000L),
                customWords = "",
                allowMobileData = true,
                onProgressUpdate = { progressUpdates.add(it) }
            )

            assertEquals("Expected max 3 concurrent chunk requests", 3, maxConcurrent.get())
            assertEquals(
                listOf("chunk0", "chunk1", "chunk2", "chunk3", "chunk4", "chunk5"),
                result.words.map { it.text }
            )
            // Verify shifted timestamps are strictly increasing across chunks
            assertTrue(result.words.zipWithNext().all { (a, b) -> a.startMs < b.startMs })

            val transcribeProgressFracs = progressUpdates
                .filter { it.stage == TranscriptionStage.TRANSCRIBE && it.isGranular }
                .map { it.overallProgress }
            assertEquals("Expected 6 per-chunk progress updates during TRANSCRIBE", 6, transcribeProgressFracs.size)
            assertTrue(
                "Progress updates should be monotonically increasing",
                transcribeProgressFracs.zipWithNext().all { (a, b) -> a <= b }
            )
        } finally {
            networkMonitor.unregister()
        }
    }

    @Test
    fun cloudTranscriptionProvider_onHttp429_retriesRemainingChunksOneAtATime() = runBlocking {
        val networkMonitor = NetworkMonitor(app)
        try {
            val activeCount = AtomicInteger(0)
            val requestOrder = AtomicInteger(0)
            val rateLimitedAtLeastOnce = AtomicInteger(0)
            val maxConcurrentDuringSequentialRetry = AtomicInteger(0)
            val threeConcurrentGate = CountDownLatch(3)
            val first429ReturnedGate = CountDownLatch(1)
            val customUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"

            val client = OkHttpClient.Builder()
                .addInterceptor(Interceptor { chain ->
                    val current = activeCount.incrementAndGet()
                    val callNum = requestOrder.incrementAndGet()
                    try {
                        val buffer = okio.Buffer()
                        chain.request().body?.writeTo(buffer)
                        val b64 = JSONObject(buffer.readUtf8())
                            .getJSONArray("contents").getJSONObject(0)
                            .getJSONArray("parts").getJSONObject(0)
                            .getJSONObject("inlineData").getString("data")
                        val wavBytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                        val lo = wavBytes[44].toInt() and 0xFF
                        val hi = wavBytes[45].toInt()
                        val sample0 = (hi shl 8) or lo
                        val chunkIndex = ((sample0 + 500) / 1000) - 1

                        if (callNum <= 3) {
                            // First parallel batch of 3 requests
                            threeConcurrentGate.countDown()
                            threeConcurrentGate.await(2, TimeUnit.SECONDS)
                            if (callNum == 1 && rateLimitedAtLeastOnce.compareAndSet(0, 1)) {
                                first429ReturnedGate.countDown()
                                return@Interceptor Response.Builder()
                                    .request(chain.request())
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(429)
                                    .message("Too Many Requests")
                                    .body("""{"error":{"code":429,"message":"Rate limited"}}""".toResponseBody("application/json; charset=utf-8".toMediaType()))
                                    .build()
                            }
                            first429ReturnedGate.await(2, TimeUnit.SECONDS)
                            // Allow call 1's coroutine to unwind HTTP 429 and set rateLimitHit before freeing semaphore permits
                            Thread.sleep(60)
                        } else {
                            // Sequential retry phase: every request must execute one at a time
                            maxConcurrentDuringSequentialRetry.updateAndGet { prev -> maxOf(prev, current) }
                        }

                        val respPayload = JSONObject()
                            .put("languageCode", "en")
                            .put("confidence", 0.92f)
                            .put(
                                "words",
                                org.json.JSONArray().put(
                                    JSONObject()
                                        .put("text", "word$chunkIndex")
                                        .put("startMs", 500L)
                                        .put("endMs", 900L)
                                )
                            )
                        val wrapper = """{"candidates":[{"content":{"parts":[{"text":${JSONObject.quote(respPayload.toString())}}]}}]}"""
                        Response.Builder()
                            .request(chain.request())
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .body(wrapper.toResponseBody("application/json; charset=utf-8".toMediaType()))
                            .build()
                    } finally {
                        activeCount.decrementAndGet()
                    }
                })
                .build()

            val provider = CloudTranscriptionProvider(
                context = app,
                networkMonitor = networkMonitor,
                apiKeyProvider = { "AIzaSyTest429RetryKey" },
                httpClient = client,
                endpointBaseUrl = customUrl
            ).apply {
                pcmExtractorOverrideForTests = { _, _ ->
                    val samplesPerChunk = 16_000 * 30
                    FloatArray(samplesPerChunk * 5) { idx ->
                        val chunkIdx = idx / samplesPerChunk
                        val posInChunk = idx % samplesPerChunk
                        if (posInChunk == 0) ((chunkIdx + 1) * 1000) / 32767f else 0.25f
                    }
                }
            }

            val result = provider.transcribeOnlineDetailed(
                clipAudioRange = ClipAudioRange("content://media/external/video/media/998", 0L, 150_000L),
                customWords = "",
                allowMobileData = true
            )

            assertEquals(1, rateLimitedAtLeastOnce.get())
            assertEquals(
                "Sequential retry phase must run chunks one at a time",
                1,
                maxConcurrentDuringSequentialRetry.get()
            )
            assertEquals(
                listOf("word0", "word1", "word2", "word3", "word4"),
                result.words.map { it.text }
            )
        } finally {
            networkMonitor.unregister()
        }
    }

    // -------------------------------------------------------------------------
    // Requirement 3: Expedited OnDeviceTranscriptionWorker + "Generating captions…" + survives leaving app
    // -------------------------------------------------------------------------

    @Test
    fun onDeviceTranscription_enqueuesExpeditedForegroundWorker_survivesLeavingApp_andCaptionsScreenReadsProgressAndResult() {
        val vm1 = createTrackedViewModel()
        ensureFastWhisperModelDownloaded(vm1)

        val stage3Gate = CompletableDeferred<Unit>()
        vm1.whisperProvider.nativeLoadedCheck = { true }
        vm1.whisperProvider.initContextFn = { 77L }
        vm1.whisperProvider.audioExtractorFn = { _, _, _, _, onProg ->
            onProg(1f)
            FloatArray(16_000 * 5) { 0.25f }
        }
        vm1.whisperProvider.transcribeWindowFn = { _, _, _, _, _ ->
            kotlinx.coroutines.runBlocking { stage3Gate.await() }
            WhisperTranscriptionJniResult(
                words = arrayOf(
                    WhisperWordJni("Worker", 200L, 500L),
                    WhisperWordJni("captions", 550L, 950L),
                    WhisperWordJni("ready", 1000L, 1400L)
                ),
                detectedLanguageCode = "en",
                languageConfidence = 0.98f
            )
        }

        vm1.selectVideo(sampleVideo(803L))
        vm1.setTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER)
        vm1.updateCaptionSettings { it.copy(quality = "fast") }
        vm1.goToStep(WizardStep.CAPTIONS)

        val job = vm1.currentJob.value!!
        val clip = job.clips.first()
        val uniqueWorkName = OnDeviceTranscriptionWorker.uniqueWorkName(job.id, clip.id)
        val wm = WorkManager.getInstance(app)

        // Wait until worker is running and emitting progress
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            val running = vm1.clipTranscriptionState.value as? MainViewModel.ClipTranscriptionState.Running
            val info = wm.getWorkInfosForUniqueWork(uniqueWorkName).get().firstOrNull()
            running != null && info != null && info.state == WorkInfo.State.RUNNING && running.progress > 0f
        }

        val workInfo = wm.getWorkInfosForUniqueWork(uniqueWorkName).get().first()
        val workSpec = runBlocking(Dispatchers.IO) {
            WorkManagerImpl.getInstance(app).workDatabase.workSpecDao().getWorkSpec(workInfo.id.toString())
        }
        assertNotNull(workSpec)
        assertTrue("Worker must be expedited", workSpec!!.expedited)
        assertEquals(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST, workSpec.outOfQuotaPolicy)

        // Verify visible foreground notification with "Generating captions…"
        val notifMgr = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val activeNotifications = Shadows.shadowOf(notifMgr).allNotifications
        assertTrue(
            "Expected notification titled 'Generating captions…'",
            activeNotifications.any { n ->
                n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "Generating captions…"
            }
        )

        // Simulate user leaving the app -> onCleared() on vm1 MUST NOT cancel the WorkManager worker
        vm1.flushPersistenceSync()
        val clearMethod = MainViewModel::class.java.getDeclaredMethod("onCleared")
        clearMethod.isAccessible = true
        clearMethod.invoke(vm1)

        val infoAfterLeave = wm.getWorkInfosForUniqueWork(uniqueWorkName).get().first()
        assertFalse(
            "Worker must continue running when user leaves the app",
            infoAfterLeave.state.isFinished
        )

        // User re-opens app / CaptionsScreen with a fresh ViewModel while worker is still running
        val vm2 = createTrackedViewModel()
        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = vm2)
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm2.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Running
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("captions_slim_banner").assertIsDisplayed()
        assertTrue(
            composeTestRule.onAllNodesWithText("Captions: transcribing", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )

        // Release worker gate -> worker completes and CaptionsScreen receives the final result words
        stage3Gate.complete(Unit)
        composeTestRule.waitUntil(timeoutMillis = 5000) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            vm2.clipTranscriptionState.value is MainViewModel.ClipTranscriptionState.Success
        }
        composeTestRule.waitForIdle()

        val infosDiag = wm.getWorkInfosForUniqueWork(uniqueWorkName).get()
        val diskJobDiag = vm2.jobRepository.findPersistedJobById(job.id)
        val diskDiag = diskJobDiag?.clips?.firstOrNull()?.words?.map { it.text }
        val errorsDiag = AppErrorReporter.entries.value.map { "${it.source}:${it.message}" }
        val lastJobText = File(app.filesDir, "last_job.json").takeIf { it.exists() }?.readText()
        val projectsText = File(app.filesDir, "projects.json").takeIf { it.exists() }?.readText()
        val finalWords = vm2.currentJob.value!!.clips.first().words
        assertEquals(
            "jobId=${job.id}, state=${vm2.clipTranscriptionState.value}, diskDiag=$diskDiag, errs=$errorsDiag, projects=${projectsText?.take(600)}, hasWorker=${projectsText?.contains("Worker")}, work=${infosDiag.map { "${it.state}:${it.outputData.keyValueMap}" }}",
            listOf("Worker", "captions", "ready"),
            finalWords.map { it.text }
        )
    }
}
