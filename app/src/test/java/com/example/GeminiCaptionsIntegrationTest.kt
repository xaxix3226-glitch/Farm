package com.example

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.RectF
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.util.Log
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkManager
import com.example.data.model.DeviceVideo
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.GeminiAnalysisOutcome
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.CaptionSettings
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.ui.ClipFarmApp
import com.example.ui.MainViewModel
import com.example.ui.screens.CaptionsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiCaptionsIntegrationTest {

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

    private fun sampleTranscriptWords(): List<Word> = listOf(
        Word("Wait", -400L, -100L, outsideClip = true),
        Word("Stop", 100L, 400L),
        Word("editing", 450L, 900L),
        Word("slowly", 950L, 1400L),
        Word("right", 1450L, 1750L),
        Word("now", 1800L, 2150L),
        Word("because", 2200L, 2600L),
        Word("rocket", 2650L, 3100L),
        Word("speed", 3150L, 3600L),
        Word("wins", 5200L, 5700L)
    )

    private fun readHttpRequestBody(socket: java.net.Socket): String {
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
        if (contentLength <= 0) return ""
        val buf = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val r = input.read(buf, read, contentLength - read)
            if (r <= 0) break
            read += r
        }
        return String(buf, 0, read, StandardCharsets.UTF_8)
    }

    private fun writeHttpJson(socket: java.net.Socket, statusLine: String, jsonBody: String) {
        val bytes = jsonBody.toByteArray(StandardCharsets.UTF_8)
        val out = socket.getOutputStream()
        out.write(
            "$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                .toByteArray(StandardCharsets.UTF_8)
        )
        out.write(bytes)
        out.flush()
    }

    @Test
    fun geminiClipAnalyzer_sendsOnlyTranscriptTextWithTimestamps_retriesOnce_andEnforcesRules() =
        kotlinx.coroutines.runBlocking {
            val capturedBodies = CopyOnWriteArrayList<String>()
            val server = ServerSocket(0)
            val port = server.localPort
            val executor = Executors.newSingleThreadExecutor()
            val attempts = AtomicInteger(0)

            val future = executor.submit {
                // Attempt 0: bad JSON / failure -> triggers automatic retry
                // Attempt 1: fenced JSON with valid hooks, highlights, and tight-spaced emojis
                repeat(2) {
                    server.accept().use { socket ->
                        capturedBodies.add(readHttpRequestBody(socket))
                        val idx = attempts.getAndIncrement()
                        if (idx == 0) {
                            writeHttpJson(
                                socket,
                                "HTTP/1.1 200 OK",
                                """{"candidates":[{"content":{"parts":[{"text":"NOT VALID JSON AT ALL"}]}}]}"""
                            )
                        } else {
                            val fencedJson = """
                                ```json
                                {
                                  "hooks": [
                                    "Stop editing slowly right now",
                                    "Rocket speed wins every single clip view every day all year long always",
                                    "Edit faster today"
                                  ],
                                  "highlightWords": [
                                    {"wordIndex": 0},
                                    {"wordIndex": 6}
                                  ],
                                  "emojis": [
                                    {"wordIndex": 0, "emoji": "🛑"},
                                    {"wordIndex": 2, "emoji": "🐢"},
                                    {"wordIndex": 6, "emoji": "🚀"},
                                    {"wordIndex": 8, "emoji": "🏆"}
                                  ]
                                }
                                ```
                            """.trimIndent()
                            val escaped = org.json.JSONObject.quote(fencedJson)
                            writeHttpJson(
                                socket,
                                "HTTP/1.1 200 OK",
                                """{"candidates":[{"content":{"parts":[{"text":$escaped}]}}]}"""
                            )
                        }
                    }
                }
            }

            try {
                val analyzer = GeminiClipAnalyzer(
                    endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
                )
                val outcome = analyzer.analyzeClipTranscript(
                    words = sampleTranscriptWords(),
                    languageHint = "en",
                    apiKey = "test-key-123"
                )
                future.get()

                assertEquals("Should retry once on failure (2 attempts total)", 2, capturedBodies.size)
                val requestPayload = capturedBodies.first()
                assertTrue("Must include visible transcript text and timestamps", requestPayload.contains("[0] 100ms-400ms: Stop"))
                assertFalse("Must exclude outsideClip words", requestPayload.contains("Wait"))
                assertFalse("Must send text only, never video", requestPayload.contains("video/"))
                assertFalse("Must not include base64 inlineData", requestPayload.contains("inlineData"))

                assertTrue("Expected Success after retry, got $outcome", outcome is GeminiAnalysisOutcome.Success)
                val res = (outcome as GeminiAnalysisOutcome.Success).result
                // Hooks > 12 words are discarded (not truncated), leaving the 2 valid hooks
                assertEquals(2, res.hooks.size)
                assertTrue(res.hooks.all { it.split(" ").size <= GeminiClipAnalyzer.MAX_HOOK_WORDS })
                assertEquals(setOf(0, 6), res.highlightWordIndices)

                // Word 0 (100ms) accepted; word 2 (950ms) dropped (< 2000ms spacing);
                // word 6 (2650ms) accepted (2650 - 100 >= 2000); word 8 (5200ms) accepted (5200 - 2650 >= 2000)
                assertEquals(listOf(0, 6, 8), res.emojis.map { it.wordIndex })
                assertEquals(listOf("🛑", "🚀", "🏆"), res.emojis.map { it.emoji })
            } finally {
                server.close()
                executor.shutdownNow()
            }
        }

    @Test
    fun missingKeyShowsSettingsPrompt_opensSettingsAndReturnsToCaptions_andErrorSupportsRetryWithManualWork() {
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val callCount = AtomicInteger(0)

        // Serve 2 calls:
        // 1 -> HTTP 429 quota error (no retry loop on 429)
        // 2 -> 200 OK valid response on user Retry
        val future = executor.submit {
            repeat(2) {
                server.accept().use { socket ->
                    readHttpRequestBody(socket)
                    val idx = callCount.getAndIncrement()
                    if (idx == 0) {
                        writeHttpJson(
                            socket,
                            "HTTP/1.1 429 Too Many Requests",
                            """{"error":{"message":"Quota exceeded for Gemini API."}}"""
                        )
                    } else {
                        val valid = org.json.JSONObject.quote(
                            """{"hooks":["Make fast edits today","Rocket speed editing trick","Cut slow clips now"],"highlightWords":[{"wordIndex":0},{"wordIndex":6}],"emojis":[{"wordIndex":6,"emoji":"🚀"}]}"""
                        )
                        writeHttpJson(
                            socket,
                            "HTTP/1.1 200 OK",
                            """{"candidates":[{"content":{"parts":[{"text":$valid}]}}]}"""
                        )
                    }
                }
            }
        }

        try {
            val viewModel = MainViewModel(app)
            viewModel.geminiClipAnalyzer = GeminiClipAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            )
            viewModel.secureApiKeyStore.clearGeminiApiKey()

            val video = DeviceVideo(
                id = 900L,
                uri = "content://media/external/video/media/900",
                title = "Gemini Flow Clip",
                durationMs = 15_000L,
                width = 1080,
                height = 1920
            )
            viewModel.selectVideo(video)
            val job0 = viewModel.currentJob.value!!
            val clip0 = job0.clips.first()
            val expectedHash = JobDependencyMap.computeTranscriptHash(job0.sourceUri, clip0, job0.settings)
            val readyClip = clip0.copy(
                words = sampleTranscriptWords(),
                transcriptHash = expectedHash,
                sourceHash = JobDependencyMap.computeSourceHash(job0.sourceUri, clip0)
            )
            viewModel.jobRepository.updateJobAndPersistImmediately(
                job0.copy(clips = listOf(readyClip), currentStepId = WizardStep.CAPTIONS.id)
            )

            composeTestRule.setContent {
                ClipFarmTheme {
                    ClipFarmApp(viewModel = viewModel)
                }
            }
            composeTestRule.waitForIdle()

            // Navigate to Captions -> with no key set, auto-triggers MISSING_KEY banner
            composeTestRule.runOnUiThread { viewModel.goToStep(WizardStep.CAPTIONS) }
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("gemini_missing_key_text")
                .assertIsDisplayed()
                .assertTextContains("Add your Gemini API key in Settings", substring = true)
            assertTrue(
                "Must never insert placeholder hooks when key is missing",
                viewModel.currentJob.value!!.clips.first().geminiAnalysis.hooks.isEmpty()
            )

            // Tap Settings button on banner -> opens Settings, save key, tap Back -> returns to Captions and auto-runs Gemini (429 error after 1 retry)
            composeTestRule.onNodeWithTag("gemini_open_settings_button").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("settings_screen").assertIsDisplayed()

            composeTestRule.onNodeWithTag("settings_gemini_key_input").performScrollTo().performTextInput("AIzaFakeKeyForTest")
            composeTestRule.onNodeWithTag("settings_gemini_save_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            composeTestRule.onNodeWithTag("settings_back_button").performScrollTo().performClick()
            composeTestRule.waitForIdle()

            // Returned to Captions (not Home) and ran Gemini -> hit HTTP 429 error
            composeTestRule.onNodeWithTag("captions_screen").assertIsDisplayed()
            val deadlineErr = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadlineErr &&
                viewModel.currentJob.value!!.clips.first().geminiAnalysis.status != GeminiAnalysisStatus.ERROR
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.waitForIdle()

            assertEquals(GeminiAnalysisStatus.ERROR, viewModel.currentJob.value!!.clips.first().geminiAnalysis.status)
            assertTrue(viewModel.currentJob.value!!.clips.first().geminiAnalysis.hooks.isEmpty())
            composeTestRule.onNodeWithTag("gemini_error_text")
                .assertIsDisplayed()
                .assertTextContains("Quota exceeded for Gemini API", substring = true)
            composeTestRule.onNodeWithTag("gemini_retry_button").assertIsDisplayed()

            // Manual highlights STILL work via Highlight tab while Gemini is in ERROR state
            composeTestRule.onNodeWithTag("captions_tab_highlight").performClick()
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("highlight_word_chip_1").performScrollTo().performClick()
            composeTestRule.waitForIdle()
            val manuallyEdited = viewModel.currentJob.value!!.clips.first().words[1]
            assertTrue(manuallyEdited.style?.isKey == true)

            // Tap Retry -> succeeds on 3rd HTTP request & merges Gemini suggestions while preserving manual edit!
            composeTestRule.onNodeWithTag("gemini_retry_button").performClick()
            val deadlineReady = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadlineReady &&
                viewModel.currentJob.value!!.clips.first().geminiAnalysis.status != GeminiAnalysisStatus.READY
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(25L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.waitForIdle()
            future.get()

            val finalClip = viewModel.currentJob.value!!.clips.first()
            assertEquals(GeminiAnalysisStatus.READY, finalClip.geminiAnalysis.status)
            assertEquals(3, finalClip.geminiAnalysis.hooks.size)
            // Word at visible index 6 (actual index 7 because index 0 is outsideClip=true) got 🚀 from Gemini
            assertEquals("🚀", finalClip.words[7].emoji)
            assertTrue(finalClip.words[7].isSuggestedEmoji)
            // Manual highlight on index 1 remained untouched!
            assertTrue(finalClip.words[1].style?.isKey == true)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun captionsScreen_showsGeminiHighlightsAndEmojis_andAllowsKeepChangeRemoveAndToggle() {
        val viewModel = MainViewModel(app)
        val video = DeviceVideo(
            id = 901L,
            uri = "content://media/external/video/media/901",
            title = "Suggestions Clip",
            durationMs = 10_000L,
            width = 1080,
            height = 1920
        )
        viewModel.selectVideo(video)
        val job0 = viewModel.currentJob.value!!
        val clip0 = job0.clips.first().copy(
            words = listOf(
                Word("Build", 100L, 450L, style = WordStyle(isKey = true), isSuggestedHighlight = true, emoji = "🛠️", isSuggestedEmoji = true),
                Word("faster", 500L, 950L),
                Word("videos", 2500L, 3000L, emoji = "🎬", isSuggestedEmoji = true)
            ),
            geminiAnalysis = GeminiClipAnalysis(
                status = GeminiAnalysisStatus.READY,
                hooks = listOf("Build videos twice as fast")
            )
        )
        viewModel.jobRepository.updateJobAndPersistImmediately(
            job0.copy(clips = listOf(clip0), currentStepId = WizardStep.CAPTIONS.id, activeClipId = clip0.id)
        )

        composeTestRule.setContent {
            ClipFarmTheme {
                CaptionsScreen(viewModel = viewModel)
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("captions_tab_highlight").performClick()
        composeTestRule.waitForIdle()

        // Tap highlighted word 0 -> removes highlight; tap again -> restores manual highlight
        composeTestRule.onNodeWithTag("highlight_word_chip_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(viewModel.currentJob.value!!.clips.first().words[0].style?.isKey == true)

        composeTestRule.onNodeWithTag("highlight_word_chip_0").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(viewModel.currentJob.value!!.clips.first().words[0].style?.isKey == true)

        // Highlight color swatch updates override highlightColor
        composeTestRule.onNodeWithTag("captions_highlight_color_1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(0xFFFFD400L, viewModel.currentJob.value!!.settings.captionStyleOverrides.highlightColor)
    }

    @Test
    fun captionsRenderer_emojisPopInWhenSpoken_neverOverlapWords_andRespectToggle() {
        val words = listOf(
            Word("Create", 100L, 450L, emoji = "✨", isSuggestedEmoji = true),
            Word("viral", 500L, 900L, style = WordStyle(isKey = true), isSuggestedHighlight = true),
            Word("short", 950L, 1300L),
            Word("clips", 1350L, 1750L, emoji = "🔥", isSuggestedEmoji = true),
            Word("daily", 1800L, 2200L)
        )
        val templates = listOf(
            BuiltInTemplates.getById("creator_clean"),
            BuiltInTemplates.getById("stacked_key_word")
        )
        val settingsOn = CaptionSettings(enabled = true, emojisEnabled = true, wordsPerCaption = 5)
        val settingsOff = settingsOn.copy(emojisEnabled = false)

        for (tpl in templates) {
            // Before second emoji word (1350ms): only ✨ (100ms) is visible, 🔥 is NOT yet visible
            val beforeSecondWord = CaptionRenderer.inspectFrameLayoutAndEmojis(
                context = app,
                words = words,
                template = tpl,
                settings = settingsOn,
                timeMs = 700L,
                frameW = 1080,
                frameH = 1920
            )
            assertEquals(listOf("✨"), beforeSecondWord.emojiPlacements.map { it.emoji })

            // During pop-in of 🔥 right after 1350ms (1410ms): both visible, 🔥 animating scale/alpha
            val duringPop = CaptionRenderer.inspectFrameLayoutAndEmojis(
                context = app,
                words = words,
                template = tpl,
                settings = settingsOn,
                timeMs = 1410L,
                frameW = 1080,
                frameH = 1920
            )
            assertEquals(listOf("✨", "🔥"), duringPop.emojiPlacements.map { it.emoji })
            val firePop = duringPop.emojiPlacements.last()
            assertTrue("Expected pop animation alpha in (0..1], got ${firePop.alpha}", firePop.alpha in 0.05f..1f)
            assertTrue("Expected pop scale > 0.55, got ${firePop.scale}", firePop.scale > 0.55f)

            // Strict non-overlap: no emoji rectangle may intersect ANY word rectangle OR another emoji
            assertTrue(duringPop.wordRects.isNotEmpty())
            for (ep in duringPop.emojiPlacements) {
                for (wr in duringPop.wordRects) {
                    assertFalse(
                        "Emoji ${ep.emoji} ${ep.bounds} overlapped word rect $wr in template ${tpl.id}",
                        RectF.intersects(ep.bounds, wr)
                    )
                }
            }
            for (i in duringPop.emojiPlacements.indices) {
                for (j in i + 1 until duringPop.emojiPlacements.size) {
                    assertFalse(
                        "Emojis overlapped each other in template ${tpl.id}",
                        RectF.intersects(duringPop.emojiPlacements[i].bounds, duringPop.emojiPlacements[j].bounds)
                    )
                }
            }

            // Full draw pass succeeds without error for both ON and OFF
            val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            CaptionRenderer.drawCaptions(app, canvas, words, tpl, settingsOn, 1410L, 1080, 1920)
            bmp.recycle()

            // When Emojis toggle is OFF, zero emoji placements are produced
            val whenDisabled = CaptionRenderer.inspectFrameLayoutAndEmojis(
                context = app,
                words = words,
                template = tpl,
                settings = settingsOff,
                timeMs = 1600L,
                frameW = 1080,
                frameH = 1920
            )
            assertTrue("No emojis should render when emojisEnabled = false", whenDisabled.emojiPlacements.isEmpty())
        }
    }
}
