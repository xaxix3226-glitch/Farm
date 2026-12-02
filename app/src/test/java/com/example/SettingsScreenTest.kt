package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.theme.ClipFarmTheme
import com.example.util.ApiKeyStatus
import com.example.util.AppErrorReporter
import com.example.util.KeyValueStorageBackend
import com.example.util.NetworkMonitor
import com.example.util.SecureApiKeyStore
import org.junit.Assert.assertEquals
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
import java.net.ServerSocket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsScreenTest {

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

    private fun drainHttpRequest(socket: java.net.Socket) {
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
        if (contentLength > 0) {
            val buf = ByteArray(contentLength)
            var read = 0
            while (read < contentLength) {
                val r = input.read(buf, read, contentLength - read)
                if (r <= 0) break
                read += r
            }
        }
    }

    @Test
    fun homeGearIconOpensSettings_andSaveClearShowHideAndGoogleAiStudioLinkWork() {
        val viewModel = MainViewModel(app)
        composeTestRule.setContent {
            ClipFarmTheme {
                ClipFarmApp(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        // Tap gear icon on Home
        composeTestRule.onNodeWithTag("home_settings_button").assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Gemini API key").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_gemini_status").performScrollTo().assertTextEquals("Not set")
        composeTestRule.onNodeWithText("Transcription API key").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_transcription_status").performScrollTo().assertTextEquals("Not set")

        // Empty save reports real error instead of pretending Saved
        composeTestRule.onNodeWithTag("settings_gemini_save_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_gemini_status")
            .performScrollTo()
            .assertTextContains("Enter an API key", substring = true)

        // Enter Gemini key (masked by default) and toggle visibility
        composeTestRule.onNodeWithTag("settings_gemini_key_input").performScrollTo().performTextInput("AIzaTestGemini123")
        composeTestRule.waitForIdle()
        val isPasswordMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.Password)
        composeTestRule.onNodeWithTag("settings_gemini_key_input").assert(isPasswordMatcher)

        composeTestRule.onNodeWithTag("settings_gemini_toggle_visibility").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_gemini_key_input").assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Password))

        // Save Gemini key
        composeTestRule.onNodeWithTag("settings_gemini_save_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_gemini_status").performScrollTo().assertTextEquals("Saved")
        assertEquals("AIzaTestGemini123", viewModel.secureApiKeyStore.getGeminiApiKey())

        // Enter & save Transcription key
        composeTestRule.onNodeWithTag("settings_transcription_key_input")
            .performScrollTo()
            .performTextInput("AIzaTestStt456")
        composeTestRule.onNodeWithTag("settings_transcription_save_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_transcription_status").assertTextEquals("Saved")
        assertEquals("AIzaTestStt456", viewModel.secureApiKeyStore.getTranscriptionApiKey())

        // Clear Gemini key
        composeTestRule.onNodeWithTag("settings_gemini_clear_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_gemini_status").assertTextEquals("Not set")
        assertEquals("", viewModel.secureApiKeyStore.getGeminiApiKey())

        // "Get a free Gemini key" opens Google AI Studio
        composeTestRule.onNodeWithTag("settings_get_gemini_key_link")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        val nextIntent = Shadows.shadowOf(app).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, nextIntent.action)
        assertEquals(SecureApiKeyStore.GEMINI_AI_STUDIO_URL, nextIntent.dataString)

        // Back button returns to Home
        composeTestRule.onNodeWithTag("settings_back_button")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("home_screen").assertIsDisplayed()
    }

    @Test
    fun testKeyButtonsMakeRealRequestsAndShowTrueSuccessOrRealError() {
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val serverFuture = executor.submit {
            // Serve 3 requests:
            // 1. Gemini 200 OK
            // 2. Gemini 403 Invalid API key
            // 3. Transcription 200 OK
            repeat(3) { idx ->
                server.accept().use { socket ->
                    drainHttpRequest(socket)
                    val (statusLine, body) = when (idx) {
                        0, 2 -> "HTTP/1.1 200 OK" to """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""
                        else -> "HTTP/1.1 403 Forbidden" to """{"error":{"message":"API key expired or invalid."}}"""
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
            viewModel.cloudTranscriptionProvider = CloudTranscriptionProvider(
                context = app,
                networkMonitor = NetworkMonitor(app),
                apiKeyProvider = { viewModel.secureApiKeyStore.getTranscriptionApiKey() },
                endpointBaseUrl = endpoint
            )

            composeTestRule.setContent {
                ClipFarmTheme {
                    ClipFarmApp(viewModel = viewModel)
                }
            }
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("home_settings_button").performClick()
            composeTestRule.waitForIdle()

            fun waitForGeminiStatusDone() {
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline &&
                    (viewModel.geminiKeyStatus.value is ApiKeyStatus.Testing ||
                        viewModel.geminiKeyStatus.value is ApiKeyStatus.Saved)
                ) {
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(25L)
                }
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            }

            fun waitForTranscriptionStatusDone() {
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline &&
                    (viewModel.transcriptionKeyStatus.value is ApiKeyStatus.Testing ||
                        viewModel.transcriptionKeyStatus.value is ApiKeyStatus.Saved)
                ) {
                    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
                    Thread.sleep(25L)
                }
                Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            }

            // 1. Valid Gemini key -> Saved · Key verified
            composeTestRule.onNodeWithTag("settings_gemini_key_input").performScrollTo().performTextInput("valid-gemini-key")
            composeTestRule.onNodeWithTag("settings_gemini_save_button").performScrollTo().performClick()
            composeTestRule.onNodeWithTag("settings_gemini_test_button").performScrollTo().performClick()
            waitForGeminiStatusDone()
            assertEquals(
                "Expected Verified but was ${viewModel.geminiKeyStatus.value}",
                "Saved · Key verified",
                viewModel.geminiKeyStatus.value.statusText
            )
            composeTestRule.onNodeWithTag("settings_gemini_status")
                .performScrollTo()
                .assertTextEquals("Saved · Key verified")

            // 2. Invalid Gemini key -> real HTTP 403 error message
            composeTestRule.onNodeWithTag("settings_gemini_key_input").performScrollTo().performTextClearance()
            composeTestRule.onNodeWithTag("settings_gemini_key_input").performScrollTo().performTextInput("bad-gemini-key")
            composeTestRule.onNodeWithTag("settings_gemini_test_button").performScrollTo().performClick()
            waitForGeminiStatusDone()
            assertTrue(
                "Expected Error but was ${viewModel.geminiKeyStatus.value}",
                viewModel.geminiKeyStatus.value is ApiKeyStatus.Error
            )
            composeTestRule.onNodeWithTag("settings_gemini_status")
                .performScrollTo()
                .assertTextContains("API key expired or invalid.", substring = true)

            // 3. Valid Transcription key -> Saved · Key verified
            composeTestRule.onNodeWithTag("settings_transcription_key_input")
                .performScrollTo()
                .performTextInput("valid-stt-key")
            composeTestRule.onNodeWithTag("settings_transcription_save_button")
                .performScrollTo()
                .performClick()
            composeTestRule.onNodeWithTag("settings_transcription_test_button")
                .performScrollTo()
                .performClick()
            waitForTranscriptionStatusDone()
            assertEquals(
                "Expected Verified but was ${viewModel.transcriptionKeyStatus.value}",
                "Saved · Key verified",
                viewModel.transcriptionKeyStatus.value.statusText
            )
            composeTestRule.onNodeWithTag("settings_transcription_status")
                .performScrollTo()
                .assertTextEquals("Saved · Key verified")

            serverFuture.get()
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun secureApiKeyStore_neverHidesEncryptedStorageErrors() {
        val failingBackend = object : KeyValueStorageBackend {
            override fun initializationError(): String = "Encrypted storage init failed: KeyStore corrupted"
            override fun getString(key: String): String = ""
            override fun putString(key: String, value: String) {
                throw IllegalStateException("KeyStore write error")
            }
            override fun remove(key: String) {
                throw IllegalStateException("KeyStore remove error")
            }
        }
        val store = SecureApiKeyStore(failingBackend)
        assertTrue(store.geminiKeyStatus.value is ApiKeyStatus.NotSet)
        assertEquals("Not set", store.geminiKeyStatus.value.statusText)
        assertEquals(
            "Encrypted storage init failed: KeyStore corrupted",
            store.geminiStorageError.value
        )

        store.saveGeminiApiKey("abc")
        assertTrue(store.geminiKeyStatus.value is ApiKeyStatus.Error)
        assertTrue(store.geminiKeyStatus.value.statusText.contains("KeyStore write error"))
    }
}
