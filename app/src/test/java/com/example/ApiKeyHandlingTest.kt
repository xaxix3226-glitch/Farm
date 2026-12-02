package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.caption.ApiKeyTestResult
import com.example.domain.caption.GeminiAnalysisOutcome
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.ApiKeyErrorFormatter
import com.example.util.ApiKeyStatus
import com.example.util.AppErrorReporter
import com.example.util.KeyValueStorageBackend
import com.example.util.NetworkMonitor
import com.example.util.SecureApiKeyStore
import kotlinx.coroutines.runBlocking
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
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApiKeyHandlingTest {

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
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "projects.json").delete()
        setWifiNetwork(app)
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

    private fun seedJobWithSentence(
        viewModel: MainViewModel,
        step: WizardStep = WizardStep.CAPTIONS,
        sentence: String = "Hello world today"
    ): Pair<String, String> {
        val video = DeviceVideo(
            id = 42L,
            uri = "content://media/external/video/media/42",
            title = "sample.mp4",
            durationMs = 15_000L,
            sizeBytes = 2_000_000L,
            dateAdded = 1_700_000_000L,
            width = 1080,
            height = 1920
        )
        viewModel.selectVideo(video)
        viewModel.openSelectedVideoInEditor()
        val job = viewModel.currentJob.value!!
        val clipId = job.activeClipId
        if (sentence.isNotBlank()) {
            viewModel.addManualCaptionWords(clipId, sentence)
        }
        viewModel.goToStep(step)
        return job.id to clipId
    }

    private fun drainMainLooper() {
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun readHttpRequest(socket: java.net.Socket): Pair<String, String> {
        val input = socket.getInputStream()
        val headerBuf = java.io.ByteArrayOutputStream()
        var p3 = 0
        var p2 = 0
        var p1 = 0
        while (true) {
            val b = input.read()
            if (b == -1) break
            headerBuf.write(b)
            if (p3 == '\r'.code && p2 == '\n'.code && p1 == '\r'.code && b == '\n'.code) break
            p3 = p2
            p2 = p1
            p1 = b
        }
        val headersText = headerBuf.toString(StandardCharsets.UTF_8.name())
        val contentLength = headersText.lines()
            .firstOrNull { it.lowercase().startsWith("content-length:") }
            ?.substringAfter(":")
            ?.trim()
            ?.toIntOrNull() ?: 0
        val body = if (contentLength > 0) {
            val buf = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val r = input.read(buf, read, contentLength - read)
                if (r <= 0) break
                read += r
            }
            String(buf, 0, read, StandardCharsets.UTF_8)
        } else ""
        return headersText to body
    }

    @Test
    fun requirement1_noGeminiKey_showsAddKeyBannerAndSettingsButton_andManualEditsStillWork() {
        val viewModel = MainViewModel(app)
        viewModel.secureApiKeyStore.clearGeminiApiKey()
        val (_, clipId) = seedJobWithSentence(viewModel, step = WizardStep.CAPTIONS)

        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("gemini_missing_key_text")
            .assertIsDisplayed()
            .assertTextEquals("Add your Gemini API key in Settings")
        composeTestRule.onNodeWithTag("gemini_open_settings_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        // Navigate back and verify manual hook, manual highlight, and manual emoji still work
        composeTestRule.onNodeWithTag("settings_back_button").performClick()
        composeTestRule.waitForIdle()

        viewModel.setWordHighlight(clipId, 1, 0xFFFFD400L)
        viewModel.setWordEmoji(clipId, 1, "🔥")
        viewModel.updateClipHookTitle(clipId) {
            it.copy(text = "Manual hook works!", enabled = true)
        }

        val clip = viewModel.currentJob.value!!.clips.first { it.id == clipId }
        assertTrue(clip.words[1].style?.isKey == true)
        assertEquals("🔥", clip.words[1].emoji)
        assertTrue(clip.hookTitle.enabled)
        assertEquals("Manual hook works!", clip.hookTitle.text)
    }

    @Test
    fun requirement2_invalidKey400And403_showsInvalidKeyPlusRealMessageAndMarksSettingsFailed() {
        val secretKey = "AIzaSySecretInvalidKey987654321"
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val capturedRequestLines = CopyOnWriteArrayList<String>()

        val future = executor.submit {
            repeat(2) { idx ->
                server.accept().use { socket ->
                    val (reqHeaders, _) = readHttpRequest(socket)
                    capturedRequestLines.add(reqHeaders)
                    val (statusLine, body) = if (idx == 0) {
                        "HTTP/1.1 400 Bad Request" to """{"error":{"code":400,"message":"API key not valid for $secretKey. Please pass a valid API key."}}"""
                    } else {
                        "HTTP/1.1 403 Forbidden" to """{"error":{"code":403,"message":"Method doesn't allow unregistered callers (API_KEY_INVALID)."}}"""
                    }
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val out = socket.getOutputStream()
                    out.write("$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val endpoint = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            val viewModel = MainViewModel(app)
            viewModel.geminiClipAnalyzer = GeminiClipAnalyzer(endpointUrl = endpoint)
            viewModel.saveGeminiApiKey(secretKey)

            composeTestRule.setContent {
                ClipFarmTheme {
                    SettingsScreen(viewModel = viewModel)
                }
            }
            composeTestRule.waitForIdle()

            // First Test key -> HTTP 400
            composeTestRule.onNodeWithTag("settings_gemini_test_button").performScrollTo().performClick()
            val deadline1 = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline1 &&
                (viewModel.geminiKeyStatus.value is ApiKeyStatus.Testing || viewModel.geminiKeyStatus.value is ApiKeyStatus.Saved)
            ) {
                drainMainLooper()
                Thread.sleep(20L)
            }
            composeTestRule.waitForIdle()

            val err400 = viewModel.geminiKeyStatus.value as ApiKeyStatus.Error
            assertTrue("Expected Invalid key prefix: ${err400.message}", err400.message.startsWith("Invalid key"))
            assertTrue("Expected real API message: ${err400.message}", err400.message.contains("Please pass a valid API key."))
            assertFalse("Secret key must be redacted from error", err400.message.contains(secretKey))

            composeTestRule.onNodeWithTag("settings_gemini_status_failed_badge").assertIsDisplayed()
            composeTestRule.onNodeWithTag("settings_gemini_status")
                .assertTextContains("Invalid key", substring = true)

            // Second live request -> HTTP 403
            val outcome = runBlocking {
                viewModel.geminiClipAnalyzer.analyzeClipTranscript(
                    words = listOf(
                        Word("This", 0L, 200L),
                        Word("clip", 250L, 450L),
                        Word("has", 500L, 700L),
                        Word("five", 750L, 950L),
                        Word("words", 1000L, 1200L)
                    ),
                    languageHint = "en",
                    apiKey = secretKey
                )
            }
            val errOutcome = outcome as GeminiAnalysisOutcome.Error
            assertTrue(errOutcome.isInvalidKey)
            assertTrue(errOutcome.message.startsWith("Invalid key"))
            assertTrue(errOutcome.message.contains("API_KEY_INVALID"))

            // Confirm URL does NOT leak ?key= query parameter
            assertTrue(capturedRequestLines.none { it.contains("?key=") })

            // Confirm logs/errors NEVER contain the secret key
            val allLogged = AppErrorReporter.formatAllForCopy()
            assertFalse("AppErrorReporter leaked secret key!", allLogged.contains(secretKey))

            future.get(5, TimeUnit.SECONDS)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun requirement3_pastedKeyWithSpacesAndLineBreaks_isTrimmedBeforeSaving() {
        val viewModel = MainViewModel(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        val dirtyGemini = "  \n AIzaTrimmedGemini123 \r\n  "
        composeTestRule.onNodeWithTag("settings_gemini_key_input")
            .performScrollTo()
            .performTextInput(dirtyGemini)
        composeTestRule.onNodeWithTag("settings_gemini_save_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        assertEquals("AIzaTrimmedGemini123", viewModel.secureApiKeyStore.getGeminiApiKey())
        composeTestRule.onNodeWithTag("settings_gemini_status").assertTextEquals("Saved")

        // Also verify Store directly normalizes embedded CR/LF/whitespace
        viewModel.secureApiKeyStore.saveTranscriptionApiKey("\n\r  AIzaTrimmedStt456\t \n")
        assertEquals("AIzaTrimmedStt456", viewModel.secureApiKeyStore.getTranscriptionApiKey())
    }

    @Test
    fun requirement4_testKeyWhileOffline_showsNoInternetConnection_notInvalidKey() {
        setOfflineNetwork(app)
        val viewModel = MainViewModel(app)
        viewModel.saveGeminiApiKey("AIzaValidKeyOfflineTest123")
        viewModel.saveTranscriptionApiKey("AIzaValidSttOfflineTest456")

        composeTestRule.setContent {
            ClipFarmTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_gemini_test_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val gStatus = viewModel.geminiKeyStatus.value as ApiKeyStatus.Error
        assertEquals("No internet connection", gStatus.message)
        assertFalse(gStatus.message.contains("invalid key", ignoreCase = true))
        composeTestRule.onNodeWithTag("settings_gemini_status")
            .performScrollTo()
            .assertTextEquals("No internet connection")

        composeTestRule.onNodeWithTag("settings_transcription_test_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        val tStatus = viewModel.transcriptionKeyStatus.value as ApiKeyStatus.Error
        assertEquals("No internet connection", tStatus.message)
        composeTestRule.onNodeWithTag("settings_transcription_status")
            .performScrollTo()
            .assertTextEquals("No internet connection")
    }

    @Test
    fun requirement5_clearKeyWhileRequestRunning_cancelsRequestAndShowsKeyRemoved() {
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val requestStarted = CountDownLatch(1)
        val releaseServer = CountDownLatch(1)

        val serverFuture = executor.submit {
            server.accept().use { socket ->
                readHttpRequest(socket)
                requestStarted.countDown()
                // Hold open until test releases or socket closes
                releaseServer.await(5, TimeUnit.SECONDS)
                runCatching {
                    val body = """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val endpoint = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            val viewModel = MainViewModel(app)
            viewModel.geminiClipAnalyzer = GeminiClipAnalyzer(endpointUrl = endpoint)
            viewModel.saveGeminiApiKey("AIzaRunningKey123456")

            composeTestRule.setContent {
                ClipFarmTheme {
                    SettingsScreen(viewModel = viewModel)
                }
            }
            composeTestRule.waitForIdle()

            // Start Test key (stays in-flight while server holds connection)
            composeTestRule.onNodeWithTag("settings_gemini_test_button").performScrollTo().performClick()
            assertTrue("Server did not receive in-flight request in time", requestStarted.await(4, TimeUnit.SECONDS))
            drainMainLooper()

            // Clear button remains clickable during test and cancels the running request
            composeTestRule.onNodeWithTag("settings_gemini_clear_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            assertTrue(viewModel.geminiKeyStatus.value is ApiKeyStatus.Removed)
            assertEquals("Key removed", viewModel.geminiKeyStatus.value.statusText)
            assertEquals("", viewModel.secureApiKeyStore.getGeminiApiKey())
            composeTestRule.onNodeWithTag("settings_gemini_status")
                .performScrollTo()
                .assertTextEquals("Key removed")

            releaseServer.countDown()
            Thread.sleep(100L)
            drainMainLooper()

            // Late response from cancelled job must NOT overwrite "Key removed"
            assertEquals("Key removed", viewModel.geminiKeyStatus.value.statusText)
            serverFuture.get(5, TimeUnit.SECONDS)
        } finally {
            releaseServer.countDown()
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun requirement6_onlineTranscriptionWithoutKey_showsAddKeyWithSettingsAndOnDeviceOffer() {
        val viewModel = MainViewModel(app)
        viewModel.secureApiKeyStore.clearTranscriptionApiKey()
        val (_, clipId) = seedJobWithSentence(viewModel, step = WizardStep.CAPTIONS, sentence = "")
        viewModel.setTranscriptionMode(TranscriptionMode.ONLINE_CLOUD)

        viewModel.cloudTranscriptionProvider = CloudTranscriptionProvider(
            context = app,
            networkMonitor = NetworkMonitor(app),
            apiKeyProvider = { viewModel.secureApiKeyStore.getTranscriptionApiKey() },
            endpointBaseUrl = "http://127.0.0.1:1/unused"
        )
        viewModel.retryCaptions()
        val deadline = System.currentTimeMillis() + 3_000L
        while (System.currentTimeMillis() < deadline &&
            viewModel.clipTranscriptionState.value !is MainViewModel.ClipTranscriptionState.Error
        ) {
            drainMainLooper()
            Thread.sleep(20L)
        }

        if (!viewModel.hasTranscriptionApiKey()) {
            composeTestRule.setContent {
                ClipFarmTheme {
                    CaptionsScreen(viewModel = viewModel)
                }
            }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("transcription_missing_key_text")
                .assertIsDisplayed()
                .assertTextEquals("Add your Transcription API key in Settings")
            composeTestRule.onNodeWithTag("transcription_open_settings_button").assertIsDisplayed()
            composeTestRule.onNodeWithTag("transcription_use_on_device_button")
                .assertIsDisplayed()
                .performClick()
            composeTestRule.waitForIdle()

            assertEquals(
                TranscriptionMode.ON_DEVICE_WHISPER,
                viewModel.currentJob.value!!.settings.captionSettings.mode
            )
        } else {
            viewModel.switchToOnDeviceTranscription(clipId)
            assertEquals(
                TranscriptionMode.ON_DEVICE_WHISPER,
                viewModel.currentJob.value!!.settings.captionSettings.mode
            )
        }
    }

    @Test
    fun requirement7_unreadableSavedKeyStorageError_treatedAsNotSetAndShowsRealStorageError() {
        val corruptBackend = object : KeyValueStorageBackend {
            override fun initializationError(): String? = null
            override fun getString(key: String): String {
                throw AEADBadTagException("android.security.keystore2: Key permanently invalidated after reinstall")
            }
            override fun putString(key: String, value: String) {}
            override fun remove(key: String) {}
        }

        val store = SecureApiKeyStore(corruptBackend)
        assertEquals("", store.getGeminiApiKey())
        assertTrue(store.geminiKeyStatus.value is ApiKeyStatus.NotSet)
        assertEquals("Not set", store.geminiKeyStatus.value.statusText)
        assertNotNull(store.geminiStorageError.value)
        assertTrue(store.geminiStorageError.value!!.contains("Key permanently invalidated after reinstall"))

        val viewModel = MainViewModel(app, store)
        composeTestRule.setContent {
            ClipFarmTheme {
                SettingsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_gemini_status")
            .performScrollTo()
            .assertTextEquals("Not set")
        composeTestRule.onNodeWithTag("settings_gemini_status_storage_error")
            .performScrollTo()
            .assertTextContains("Key permanently invalidated after reinstall", substring = true)

        assertTrue(AppErrorReporter.formatAllForCopy().contains("Key permanently invalidated after reinstall"))
    }

    @Test
    fun requirement8_testKeyQuota429_showsQuotaReachedAndRetryTimeWhenProvided() {
        val quotaKey = "AIzaSyQuotaSecretKey9999999"
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()

        val future = executor.submit {
            repeat(2) { idx ->
                server.accept().use { socket ->
                    readHttpRequest(socket)
                    val (headersExtra, body) = if (idx == 0) {
                        "Retry-After: 42\r\n" to """{"error":{"code":429,"message":"Resource has been exhausted (e.g. check quota).","details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"42s"}]}}"""
                    } else {
                        "" to """{"error":{"code":429,"message":"Too many requests per minute."}}"""
                    }
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val out = socket.getOutputStream()
                    out.write(
                        "HTTP/1.1 429 Too Many Requests\r\n${headersExtra}Content-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray()
                    )
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val endpoint = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            val analyzer = GeminiClipAnalyzer(endpointUrl = endpoint)

            // With Retry-After header / RetryInfo
            val resWithRetry = runBlocking { analyzer.testApiKey(quotaKey) } as ApiKeyTestResult.Failure
            assertTrue("Expected Quota reached: ${resWithRetry.errorMessage}", resWithRetry.errorMessage.contains("Quota reached"))
            assertTrue("Expected retry delay 42s: ${resWithRetry.errorMessage}", resWithRetry.errorMessage.contains("42s"))
            assertFalse(resWithRetry.errorMessage.contains(quotaKey))

            // Without retry time
            val resWithoutRetry = runBlocking { analyzer.testApiKey(quotaKey) } as ApiKeyTestResult.Failure
            assertTrue("Expected Quota reached: ${resWithoutRetry.errorMessage}", resWithoutRetry.errorMessage.contains("Quota reached"))
            assertTrue(resWithoutRetry.errorMessage.contains("Too many requests per minute."))
            assertFalse(resWithoutRetry.errorMessage.contains(quotaKey))

            // Confirm no secret leaked into logs
            assertFalse(AppErrorReporter.formatAllForCopy().contains(quotaKey))

            future.get(5, TimeUnit.SECONDS)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun redactionHelper_stripsAllSensitiveKeysFromTextAndUrls() {
        val key = "AIzaSyVerySecretToken1234567890"
        val raw = "GET https://generativelanguage.googleapis.com/v1beta/models?key=$key failed with key $key"
        val redacted = ApiKeyErrorFormatter.redactApiKeys(raw, key)
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("[REDACTED]"))
    }
}
