package com.example

import android.app.Application
import android.content.Context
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
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.SuggestedEmoji
import com.example.domain.model.WizardStep
import com.example.domain.model.Word
import com.example.domain.model.WordStyle
import com.example.ui.MainViewModel
import com.example.ui.screens.HookScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import org.json.JSONObject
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class HookRegenerateInstructionTest {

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

    private fun sampleWords(): List<Word> = listOf(
        Word("The", 100L, 350L, isSuggestedHighlight = true, style = WordStyle(isKey = true)),
        Word("lawyer", 360L, 700L),
        Word("dropped", 710L, 1100L, emoji = "⚖️", isSuggestedEmoji = true),
        Word("shocking", 1120L, 1600L),
        Word("new", 1620L, 1900L),
        Word("evidence", 1920L, 2500L)
    )

    private fun seedHookClip(vm: MainViewModel): String {
        val video = DeviceVideo(
            id = 808L,
            uri = "content://media/external/video/media/808",
            title = "Hook Instruction Test",
            durationMs = 15_000L,
            width = 1080,
            height = 1920
        )
        vm.selectVideo(video)
        val job = vm.currentJob.value!!
        val clip = job.clips.first()
        val words = sampleWords()
        val stampedClip = clip.copy(
            words = words,
            sourceHash = JobDependencyMap.computeSourceHash(job.sourceUri, clip),
            transcriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings),
            geminiAnalysis = GeminiClipAnalysis(
                status = GeminiAnalysisStatus.READY,
                hooks = listOf("Old courtroom hook"),
                highlightWordIndices = listOf(0),
                emojis = listOf(SuggestedEmoji(wordIndex = 2, emoji = "⚖️")),
                analyzedTranscriptHash = JobDependencyMap.computeTranscriptHash(job.sourceUri, clip, job.settings)
            )
        )
        vm.jobRepository.updateJobAndPersistImmediately(
            job.copy(
                currentStepId = WizardStep.HOOK.id,
                clips = listOf(stampedClip)
            )
        )
        vm.goToStep(WizardStep.HOOK)
        return stampedClip.id
    }

    private fun readHttpRequestBody(socket: Socket): String {
        val inp = socket.getInputStream()
        val headerBuf = ByteArray(16384)
        var total = 0
        var headerEnd = -1
        while (total < headerBuf.size) {
            val b = inp.read()
            if (b == -1) break
            headerBuf[total++] = b.toByte()
            if (total >= 4 &&
                headerBuf[total - 4] == '\r'.code.toByte() &&
                headerBuf[total - 3] == '\n'.code.toByte() &&
                headerBuf[total - 2] == '\r'.code.toByte() &&
                headerBuf[total - 1] == '\n'.code.toByte()
            ) {
                headerEnd = total
                break
            }
        }
        if (headerEnd <= 0) return ""
        val headerText = String(headerBuf, 0, headerEnd, StandardCharsets.UTF_8)
        val contentLength = Regex("Content-Length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
            .find(headerText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val bodyBytes = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = inp.read(bodyBytes, read, contentLength - read)
            if (n <= 0) break
            read += n
        }
        return String(bodyBytes, 0, read, StandardCharsets.UTF_8)
    }

    private fun writeHttpJson(socket: Socket, statusLine: String, json: String) {
        val bodyBytes = json.toByteArray(StandardCharsets.UTF_8)
        val headers = "$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(StandardCharsets.UTF_8))
        out.write(bodyBytes)
        out.flush()
    }

    private fun extractPromptText(payloadJson: String): String {
        return JSONObject(payloadJson)
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
    }

    @Test
    fun buildAnalysisRequestJson_usesNewHookInstructionAndOptionalUserInstruction() {
        val analyzer = GeminiClipAnalyzer()
        val words = sampleWords()

        val emptyJson = analyzer.buildAnalysisRequestJson(words, "en", "   ")
        val emptyPrompt = emptyJson
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(emptyPrompt.contains(GeminiClipAnalyzer.HOOK_INSTRUCTION))
        assertFalse(emptyPrompt.contains("User instruction for the hooks:"))

        val customJson = analyzer.buildAnalysisRequestJson(words, "en", "more dramatic, include the lawyer's name")
        val customPrompt = customJson
            .getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")
        assertTrue(customPrompt.contains(GeminiClipAnalyzer.HOOK_INSTRUCTION))
        assertTrue(customPrompt.contains("User instruction for the hooks: more dramatic, include the lawyer's name. Follow it for all hooks."))
    }

    @Test
    fun parseAndValidateAnalysisJson_keepsUpTo12WordsAndDiscardsOver12Words() {
        val twelveWordHook = "One two three four five six seven eight nine ten eleven twelve"
        val thirteenWordHook = "One two three four five six seven eight nine ten eleven twelve thirteen"
        val raw = """
            {
              "hooks": [
                "$twelveWordHook",
                "$thirteenWordHook"
              ],
              "highlightWords": [],
              "emojis": []
            }
        """.trimIndent()

        val parsed = GeminiClipAnalyzer.parseAndValidateAnalysisJson(raw, sampleWords(), "en")
        assertEquals(listOf(twelveWordHook), parsed.hooks)
        assertEquals(12, GeminiClipAnalyzer.MAX_HOOK_WORDS)
    }

    @Test
    fun hookScreen_regenerateWithInstruction_passesPromptLine_keepsBoxText_andPreservesHighlightsAndEmojis() {
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val capturedBodies = mutableListOf<String>()

        val future = executor.submit {
            // Request 1: non-empty user instruction
            server.accept().use { socket ->
                capturedBodies.add(readHttpRequestBody(socket))
                val respJson = JSONObject.quote(
                    """
                    {
                      "hooks": [
                        "Atticus exposes the hidden courtroom twist tonight",
                        "Why did the lawyer drop this evidence",
                        "One ruling changed the entire trial"
                      ],
                      "highlightWords": [{"wordIndex": 5}],
                      "emojis": [{"wordIndex": 1, "emoji": "🔥"}]
                    }
                    """.trimIndent()
                )
                writeHttpJson(
                    socket,
                    "HTTP/1.1 200 OK",
                    """{"candidates":[{"content":{"parts":[{"text":$respJson}]}}]}"""
                )
            }
            // Request 2: fails (HTTP 500 x2 retries -> Error), must preserve hooks from Request 1
            repeat(2) {
                server.accept().use { socket ->
                    capturedBodies.add(readHttpRequestBody(socket))
                    writeHttpJson(
                        socket,
                        "HTTP/1.1 500 Internal Server Error",
                        """{"error":{"message":"Upstream Gemini failure"}}"""
                    )
                }
            }
        }

        try {
            val vm = MainViewModel(app)
            vm.saveGeminiApiKey("AIzaHookRegenTestKey")
            vm.geminiClipAnalyzer = GeminiClipAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-2.5-flash:generateContent"
            )
            val clipId = seedHookClip(vm)

            composeTestRule.setContent {
                ClipFarmTheme {
                    HookScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            // Verify hint text and placement directly above hook_regenerate_button
            composeTestRule.onNodeWithTag("hook_instruction_input")
                .performScrollTo()
                .assertIsDisplayed()
                .assertTextContains("Tell it what you want (e.g. more dramatic, include the lawyer's name)")
            composeTestRule.onNodeWithTag("hook_regenerate_button")
                .performScrollTo()
                .assertIsDisplayed()

            val instructionBounds = composeTestRule.onNodeWithTag("hook_instruction_input").fetchSemanticsNode().boundsInRoot
            val regenBounds = composeTestRule.onNodeWithTag("hook_regenerate_button").fetchSemanticsNode().boundsInRoot
            assertTrue(
                "Instruction input must sit above Regenerate button",
                instructionBounds.bottom <= regenBounds.top + 1f
            )

            // Type instruction and tap Regenerate
            val userInstruction = "more dramatic, include Atticus"
            composeTestRule.onNodeWithTag("hook_instruction_input").performScrollTo().performTextInput(userInstruction)
            composeTestRule.waitForIdle()
            composeTestRule.onNodeWithTag("hook_regenerate_button").performScrollTo().performClick()

            val deadline1 = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline1 &&
                vm.currentJob.value!!.clips.first { it.id == clipId }.geminiAnalysis.hooks.firstOrNull() != "Atticus exposes the hidden courtroom twist tonight"
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.waitForIdle()

            // Verify prompt contained the exact instruction line
            val sentPrompt = extractPromptText(capturedBodies[0])
            assertTrue(sentPrompt.contains("User instruction for the hooks: more dramatic, include Atticus. Follow it for all hooks."))

            // Verify box text is KEPT after regenerating so user can tweak and retry
            composeTestRule.onNodeWithTag("hook_instruction_input").performScrollTo().assertTextContains(userInstruction)

            // Verify ONLY hooks changed; highlightWords, emojis, and clip.words stayed untouched
            val afterSuccessClip = vm.currentJob.value!!.clips.first { it.id == clipId }
            assertEquals(
                listOf(
                    "Atticus exposes the hidden courtroom twist tonight",
                    "Why did the lawyer drop this evidence",
                    "One ruling changed the entire trial"
                ),
                afterSuccessClip.geminiAnalysis.hooks
            )
            assertEquals(listOf(0), afterSuccessClip.geminiAnalysis.highlightWordIndices)
            assertEquals(listOf(SuggestedEmoji(wordIndex = 2, emoji = "⚖️")), afterSuccessClip.geminiAnalysis.emojis)
            assertTrue(afterSuccessClip.words[0].style?.isKey == true)
            assertNull(afterSuccessClip.words[5].style?.isKey)
            assertEquals("⚖️", afterSuccessClip.words[2].emoji)
            assertNull(afterSuccessClip.words[1].emoji)

            // Tap Regenerate again -> server fails -> old hooks preserved & error shown
            composeTestRule.onNodeWithTag("hook_regenerate_button").performScrollTo().performClick()
            val deadline2 = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < deadline2 &&
                vm.currentJob.value!!.clips.first { it.id == clipId }.geminiAnalysis.status != GeminiAnalysisStatus.ERROR
            ) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                Thread.sleep(20L)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            composeTestRule.waitForIdle()
            future.get(5, TimeUnit.SECONDS)

            val afterErrorClip = vm.currentJob.value!!.clips.first { it.id == clipId }
            assertEquals(GeminiAnalysisStatus.ERROR, afterErrorClip.geminiAnalysis.status)
            assertEquals(
                listOf(
                    "Atticus exposes the hidden courtroom twist tonight",
                    "Why did the lawyer drop this evidence",
                    "One ruling changed the entire trial"
                ),
                afterErrorClip.geminiAnalysis.hooks
            )
            assertEquals(listOf(0), afterErrorClip.geminiAnalysis.highlightWordIndices)
            assertEquals(listOf(SuggestedEmoji(wordIndex = 2, emoji = "⚖️")), afterErrorClip.geminiAnalysis.emojis)
            composeTestRule.onNodeWithTag("hook_error_banner").performScrollTo().assertIsDisplayed()
            composeTestRule.onNodeWithText("Atticus exposes the hidden courtroom twist tonight").performScrollTo().assertIsDisplayed()
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }
}
