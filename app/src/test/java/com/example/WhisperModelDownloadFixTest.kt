package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.domain.ClipAudioRange
import com.example.domain.WhisperProvider
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.ModelDownloadState
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WordCleaner
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.theme.ClipFarmTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

@RunWith(RobolectricTestRunner::class)
class WhisperModelDownloadFixTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        val modelsDir = File(app.filesDir, "whisper_models")
        modelsDir.deleteRecursively()
        modelsDir.mkdirs()
        setWifiNetwork(app)
    }

    private fun setWifiNetwork(context: Context) {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        shadowCm.setDefaultNetworkActive(true)
        val network = cm.activeNetwork
        if (network != null) {
            val caps = ShadowNetworkCapabilities.newInstance()
            val shadowCaps = Shadows.shadowOf(caps)
            shadowCaps.addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            shadowCaps.addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            shadowCm.setNetworkCapabilities(network, caps)
        }
    }

    private class FakeHttpURLConnection(
        private val responseCodeValue: Int,
        private val contentLengthValue: Long,
        private val streamProvider: () -> InputStream
    ) : HttpURLConnection(URL("https://example.com/model.bin")) {
        override fun disconnect() {}
        override fun usingProxy(): Boolean = false
        override fun connect() {}
        override fun getResponseCode(): Int = responseCodeValue
        override fun getContentLengthLong(): Long = contentLengthValue
        override fun getInputStream(): InputStream = streamProvider()
    }

    @Test
    fun scanAndValidation_deletesCorrupt40MbTinyFileAutomatically() {
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        // 40 MB is >110% of fast's 32.2 MB estimatedSizeBytes (max ~35.42 MB)
        RandomAccessFile(fastFile, "rw").use { it.setLength(40_000_000L) }
        assertTrue(fastFile.exists())

        manager.refreshDownloadedModels()
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
        assertFalse("Corrupt 40 MB tiny file must delete itself", fastFile.exists())
        assertFalse(manager.isModelDownloaded("fast"))

        // Also test too-small file (2048 bytes) is deleted by getModelFile / isModelDownloaded
        fastFile.writeBytes(ByteArray(2048) { 0x3 })
        assertFalse(manager.isModelDownloaded("fast"))
        assertFalse("Too-small file must delete itself", fastFile.exists())

        // Exact valid size within 90%-110% is accepted
        RandomAccessFile(fastFile, "rw").use { it.setLength(manager.modelFast.estimatedSizeBytes) }
        manager.refreshDownloadedModels()
        assertTrue(manager.isModelDownloaded("fast"))
        assertTrue(manager.downloadedModelIds.value.contains("fast"))
    }

    @Test
    fun downloadModel_verifiesContentLengthAndEstimatedSizeRange() = runBlocking {
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        val partFile = File(fastFile.parentFile, "${fastFile.name}.part")

        // Case 1: Content-Length mismatch -> deletes .part and emits Error
        val smallPayload = ByteArray(1024) { 0x1 }
        manager.connectionFactory = {
            FakeHttpURLConnection(
                responseCodeValue = HttpURLConnection.HTTP_OK,
                contentLengthValue = manager.modelFast.estimatedSizeBytes,
                streamProvider = { ByteArrayInputStream(smallPayload) }
            )
        }
        manager.downloadModel("fast", allowMobileData = true)
        val mismatchState = manager.downloadStates.value["fast"]
        assertTrue("Expected Error on Content-Length mismatch, got $mismatchState", mismatchState is ModelDownloadState.Error)
        assertFalse(partFile.exists())
        assertFalse(fastFile.exists())

        // Case 2: Content-Length matches stream, but size is outside 90%-110% of estimatedSizeBytes
        val undersizedPayload = ByteArray(4096) { 0x2 }
        manager.connectionFactory = {
            FakeHttpURLConnection(
                responseCodeValue = HttpURLConnection.HTTP_OK,
                contentLengthValue = undersizedPayload.size.toLong(),
                streamProvider = { ByteArrayInputStream(undersizedPayload) }
            )
        }
        manager.downloadModel("fast", allowMobileData = true)
        val sizeErrorState = manager.downloadStates.value["fast"]
        assertTrue("Expected Error on 90%-110% check failure, got $sizeErrorState", sizeErrorState is ModelDownloadState.Error)
        assertFalse(partFile.exists())
        assertFalse(fastFile.exists())
    }

    @Test
    fun downloadModel_blocksSecondConcurrentDownloadWithFinishDownloadingMessageAndIsolatesMap() = runBlocking {
        val manager = WhisperModelManager(app)
        val startedGate = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()

        // Stream that blocks on releaseGate so first download stays active
        manager.connectionFactory = {
            FakeHttpURLConnection(
                responseCodeValue = HttpURLConnection.HTTP_OK,
                contentLengthValue = 1024L,
                streamProvider = {
                    object : InputStream() {
                        override fun read(): Int = -1
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            startedGate.complete(Unit)
                            runBlocking { releaseGate.await() }
                            return -1
                        }
                    }
                }
            )
        }

        val firstJob = async(Dispatchers.Default) {
            manager.downloadModel("fast", allowMobileData = true)
        }
        startedGate.await()

        assertTrue(manager.activeDownloadIds.value.contains("fast"))
        assertTrue(manager.downloadStates.value["fast"] is ModelDownloadState.Downloading)
        assertEquals(null, manager.downloadStates.value["accurate"])

        // Duplicate call for same model returns immediately without disturbing active state
        manager.downloadModel("fast", allowMobileData = true)
        assertTrue(manager.activeDownloadIds.value.contains("fast"))

        // Second model download while fast is running shows "Finish downloading <name> first"
        manager.downloadModel("accurate", allowMobileData = true)
        val accState = manager.downloadStates.value["accurate"]
        assertTrue("Expected Error state on accurate, got $accState", accState is ModelDownloadState.Error)
        assertEquals("Finish downloading ${manager.modelFast.displayName} first", (accState as ModelDownloadState.Error).message)
        // Fast download remains active and untouched
        assertTrue(manager.activeDownloadIds.value.contains("fast"))
        assertTrue(manager.downloadStates.value["fast"] is ModelDownloadState.Downloading)

        releaseGate.complete(Unit)
        firstJob.await()
        // Wait briefly for finally block cleanup
        var attempts = 0
        while (manager.activeDownloadIds.value.isNotEmpty() && attempts < 20) {
            delay(10)
            attempts++
        }
        assertFalse(manager.activeDownloadIds.value.contains("fast"))
    }

    @Test
    fun whisperProvider_initContextZeroDeletesModelAndThrowsCorruptedMessage() = runBlocking {
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        RandomAccessFile(fastFile, "rw").use { it.setLength(manager.modelFast.estimatedSizeBytes) }
        manager.refreshDownloadedModels()
        manager.selectModel("fast")
        assertTrue(manager.isModelDownloaded("fast"))

        val provider = WhisperProvider(app, manager).apply {
            nativeLoadedCheck = { true }
            initContextFn = { 0L }
            audioExtractorFn = { _, _, _, _, _ ->
                // Non-silent audio so VAD doesn't short-circuit before initContext
                FloatArray(16_000) { idx -> kotlin.math.sin(idx * 0.1f) * 0.4f }
            }
        }

        var caught: Throwable? = null
        try {
            provider.transcribeDetailed(
                ClipAudioRange(
                    sourceUri = "content://media/external/video/media/1",
                    startMs = 0L,
                    endMs = 1000L
                )
            )
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue(caught is IllegalStateException)
        assertEquals("Model file was corrupted and removed. Download it again.", caught?.message)
        assertFalse("Corrupted model file must be deleted on initContext == 0", fastFile.exists())
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
        val state = manager.downloadStates.value["fast"]
        assertTrue(state is ModelDownloadState.Error)
        assertEquals("Model file was corrupted and removed. Download it again.", (state as ModelDownloadState.Error).message)
    }

    @Test
    fun whisperProvider_rejectsAndDeletesOversized40MbTinyFileBeforeExtraction() = runBlocking {
        val manager = WhisperModelManager(app)
        val fastFile = manager.getModelFile("fast")
        fastFile.parentFile?.mkdirs()
        RandomAccessFile(fastFile, "rw").use { it.setLength(40_000_000L) }
        manager.selectModel("fast")

        val provider = WhisperProvider(app, manager).apply {
            nativeLoadedCheck = { true }
        }

        var caught: Throwable? = null
        try {
            provider.transcribeDetailed(
                ClipAudioRange(
                    sourceUri = "content://media/external/video/media/1",
                    startMs = 0L,
                    endMs = 1000L
                )
            )
        } catch (t: Throwable) {
            caught = t
        }

        assertTrue(caught is IllegalStateException)
        assertFalse("40 MB corrupt tiny file must be deleted", fastFile.exists())
        assertFalse(manager.downloadedModelIds.value.contains("fast"))
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun transcriptionSettingsSheet_isolatesCardProgressAndDisablesAllDownloadButtonsWhenRunning() {
        val manager = WhisperModelManager(app)
        val startedGate = CompletableDeferred<Unit>()
        val releaseGate = CompletableDeferred<Unit>()

        manager.connectionFactory = {
            FakeHttpURLConnection(
                responseCodeValue = HttpURLConnection.HTTP_OK,
                contentLengthValue = manager.modelFast.estimatedSizeBytes,
                streamProvider = {
                    object : InputStream() {
                        override fun read(): Int = -1
                        override fun read(b: ByteArray, off: Int, len: Int): Int {
                            startedGate.complete(Unit)
                            runBlocking { releaseGate.await() }
                            return -1
                        }
                    }
                }
            )
        }

        val job = kotlinx.coroutines.CoroutineScope(Dispatchers.Default).async {
            manager.downloadModel("fast", allowMobileData = true)
        }
        runBlocking { startedGate.await() }

        composeTestRule.setContent {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ClipFarmTheme {
                TranscriptionSettingsSheet(
                    modelManager = manager,
                    onDownloadModel = {},
                    onDeleteModel = {},
                    onSelectModel = {},
                    onDismiss = {},
                    sheetState = sheetState
                )
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("change_whisper_model_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // Accurate card must NOT show Fast's download progress, and its Download button must be disabled
        composeTestRule.onNodeWithTag("download_model_accurate")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsNotEnabled()
        composeTestRule.onNodeWithTag("cancel_download_model_fast")
            .performScrollTo()
            .assertIsDisplayed()

        releaseGate.complete(Unit)
        runBlocking { job.await() }
        composeTestRule.waitForIdle()

        // Once finished (even with error), Download/Retry on accurate is enabled again
        composeTestRule.onNodeWithTag("download_model_accurate")
            .performScrollTo()
            .assertIsEnabled()
    }

    @Test
    fun cloudTranscriptionProvider_zeroGapWordsFromGeminiJson_remainElevenSeparateWords() {
        val cloud = CloudTranscriptionProvider(app, com.example.util.NetworkMonitor(app))
        val json = """
            {
              "languageCode": "en",
              "confidence": 0.99,
              "words": [
                {"text":"So","startMs":0,"endMs":200},
                {"text":"basically","startMs":200,"endMs":400},
                {"text":"what","startMs":400,"endMs":600},
                {"text":"I'm","startMs":600,"endMs":800},
                {"text":"saying","startMs":800,"endMs":1000},
                {"text":"there","startMs":1000,"endMs":1200},
                {"text":"is","startMs":1200,"endMs":1400},
                {"text":"we","startMs":1400,"endMs":1600},
                {"text":"need","startMs":1600,"endMs":1800},
                {"text":"to","startMs":1800,"endMs":2000},
                {"text":"fall","startMs":2000,"endMs":2200}
              ]
            }
        """.trimIndent()
        val parsed = cloud.parseChunkResponseJson(json, maxDurationMs = 5000L)
        val cleaned = WordCleaner.cleanWords(parsed.words)
        assertEquals(
            listOf("So", "basically", "what", "I'm", "saying", "there", "is", "we", "need", "to", "fall"),
            cleaned.map { it.text }
        )
    }
}
