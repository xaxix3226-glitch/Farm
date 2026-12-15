package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.data.repository.FindClipsRepository
import com.example.data.repository.JobRepository
import com.example.domain.GeminiModels
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsJobRecord
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.FindClipsStepProgress
import com.example.domain.findclips.FindClipsStepStatus
import com.example.domain.findclips.FindClipsTranscriptionOption
import com.example.domain.findclips.FindClipsWorker
import com.example.domain.model.Job
import com.example.domain.model.Word
import com.example.ui.MainViewModel
import com.example.ui.screens.FindClipsWorkingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ClipFarmTheme
import com.example.util.AppErrorReporter
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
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
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp")
class ReliabilityAndSettingsQuickTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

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
        GeminiModels.resetLastSucceededModel()
        FindClipsWorker.momentAnalyzerOverrideForTests = null
        FindClipsWorker.cloudProviderOverrideForTests = null
        FindClipsWorker.keyStoreOverrideForTests = null
        File(app.filesDir, "last_job.json").delete()
        File(app.filesDir, "last_job.json.bak").delete()
        File(app.filesDir, "projects.json").delete()
        File(app.filesDir, "projects.json.bak").delete()
        File(app.filesDir, "find_clips_state.json").delete()
        app.filesDir.listFiles()?.filter { it.name.startsWith("find_clips_words_") }?.forEach { it.delete() }
        setNetworkOnline(true)
    }

    @After
    fun tearDown() {
        FindClipsWorker.momentAnalyzerOverrideForTests = null
        FindClipsWorker.cloudProviderOverrideForTests = null
        FindClipsWorker.keyStoreOverrideForTests = null
        GeminiModels.resetLastSucceededModel()
    }

    private fun setNetworkOnline(online: Boolean) {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val shadowCm = Shadows.shadowOf(cm)
        if (online) {
            val caps = ShadowNetworkCapabilities.newInstance()
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            shadowCm.setNetworkCapabilities(cm.activeNetwork, caps)
        } else {
            val caps = ShadowNetworkCapabilities.newInstance()
            shadowCm.setNetworkCapabilities(cm.activeNetwork, caps)
        }
    }

    @Test
    fun jobRepository_coercesUnknownAndNullValues_backsUpCorruptProject_andKeepsOtherProjectsLoading() {
        val encodeJson = Json { encodeDefaults = true }
        val validA = Job(
            id = "proj_a",
            name = "Valid Project A",
            sourceUri = "content://video/a",
            sourceName = "a.mp4",
            lastEditedAt = 2000L
        )
        val validWithUnknowns = encodeJson.encodeToString(
            Job(
                id = "proj_b",
                name = "Coerced Project B",
                sourceUri = "content://video/b",
                sourceName = "b.mp4",
                lastEditedAt = 1000L
            )
        ).replace("\"ONLINE_CLOUD\"", "\"FUTURE_UNKNOWN_MODE\"")
            .replace("\"SIXTEEN_NINE\"", "null")

        // Corrupt last_job.json -> backup created, original kept, banner "Couldn't open this project"
        val lastJobFile = File(app.filesDir, "last_job.json")
        lastJobFile.writeText("{not valid json at all")

        // projects.json has validA + a corrupt object + validWithUnknowns
        val projectsFile = File(app.filesDir, "projects.json")
        projectsFile.writeText(
            "[${encodeJson.encodeToString(validA)},{\"id\":12345,\"sourceDurationMs\":\"bad_int\"},$validWithUnknowns]"
        )

        val repo = JobRepository(app)

        assertNull(repo.currentJob.value)
        assertTrue(lastJobFile.exists())
        val lastBackup = File(app.filesDir, "last_job.json.bak")
        assertTrue(lastBackup.exists())
        assertEquals("{not valid json at all", lastBackup.readText())

        assertTrue(projectsFile.exists())
        val projectsBackup = File(app.filesDir, "projects.json.bak")
        assertTrue(projectsBackup.exists())

        // Both valid projects kept loading!
        val loadedIds = repo.recentProjects.value.map { it.id }
        assertTrue(loadedIds.contains("proj_a"))
        assertTrue(loadedIds.contains("proj_b"))
        assertEquals(2, loadedIds.size)

        // Banner says "Couldn't open this project"
        assertEquals("Couldn't open this project", AppErrorReporter.activeBanner.value?.message)
    }

    @Test
    fun findClipsWorker_cachedWordsSkipAudioAndTranscriptionOnRetry_andExpireOrDeleteAfterSuccess() = runBlocking {
        val jobId = "fc_cache_test"
        val words = listOf(
            Word("Here", 100L, 600L),
            Word("is", 700L, 1100L),
            Word("a", 1200L, 1500L),
            Word("strong", 1600L, 2300L),
            Word("moment", 2400L, 3200L),
            Word("worth", 3300L, 4100L),
            Word("clipping", 4200L, 5200L)
        )

        // Save transcript cache as if Step 2 just finished before Gemini failed
        val cacheFile = FindClipsWorker.saveCachedTranscript(
            context = app,
            jobId = jobId,
            durationMs = 30_000L,
            words = words
        )!!
        assertTrue(cacheFile.exists())

        // Setup failed FindClipsJobRecord at ASKING_GEMINI and verify Retry button is displayed
        val repo = FindClipsRepository(app)
        repo.saveRecord(
            FindClipsJobRecord(
                jobId = jobId,
                status = FindClipsJobStatus.FAILED,
                videoUri = "content://nonexistent/never_opened.mp4",
                videoName = "cached_video.mp4",
                videoDurationMs = 30_000L,
                clipCount = ClipCountOption.AUTO,
                transcription = FindClipsTranscriptionOption.ONLINE,
                clipLength = ClipLengthOption.MEDIUM,
                clipLengths = setOf(ClipLengthOption.MEDIUM),
                currentStep = FindClipsStep.ASKING_GEMINI,
                errorMessage = "Quota reached",
                steps = listOf(
                    FindClipsStepProgress(FindClipsStep.READING_AUDIO, FindClipsStepStatus.DONE, 100),
                    FindClipsStepProgress(FindClipsStep.TRANSCRIBING, FindClipsStepStatus.DONE, 100),
                    FindClipsStepProgress(FindClipsStep.ASKING_GEMINI, FindClipsStepStatus.ERROR, 0, "Quota reached"),
                    FindClipsStepProgress(FindClipsStep.PICKING_MOMENTS, FindClipsStepStatus.WAITING, 0)
                )
            )
        )

        val vm = MainViewModel(app)
        vm.secureApiKeyStore.saveGeminiApiKey("AIzaTestKeyForFindClips123")
        composeTestRule.setContent {
            ClipFarmTheme {
                FindClipsWorkingScreen(viewModel = vm)
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("find_clips_retry_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("Retry").assertIsDisplayed()

        // Local server returning one valid clip moment for FindClipsMomentAnalyzer
        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit {
            server.accept().use { sock ->
                val rawIn = sock.getInputStream()
                val headerBuf = StringBuilder()
                var prev4 = 0
                while (true) {
                    val b = rawIn.read()
                    if (b == -1) break
                    headerBuf.append(b.toChar())
                    prev4 = (prev4 shl 8) or (b and 0xFF)
                    if (prev4 == 0x0D0A0D0A) break
                }
                val cl = headerBuf.toString().lineSequence()
                    .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                    ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
                if (cl > 0) {
                    val remaining = ByteArray(cl)
                    var off = 0
                    while (off < cl) {
                        val r = rawIn.read(remaining, off, cl - off)
                        if (r <= 0) break
                        off += r
                    }
                }
                val geminiJson = """{"candidates":[{"content":{"parts":[{"text":"{\"clips\":[{\"startMs\":100,\"endMs\":5200,\"score\":91,\"hookIdeas\":[\"Strong moment worth clipping\"],\"reason\":\"Clear peak\"}]}"}]}}]}"""
                val bytes = geminiJson.toByteArray(StandardCharsets.UTF_8)
                val out = sock.getOutputStream()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(bytes)
                out.flush()
            }
        }

        try {
            FindClipsWorker.keyStoreOverrideForTests = vm.secureApiKeyStore
            FindClipsWorker.momentAnalyzerOverrideForTests = FindClipsMomentAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-3.5-flash:generateContent",
                isOnlineProvider = { true }
            )

            // Verify executeWork skips audio/transcription (content://nonexistent never opened!) and deletes cache on success
            val inputData = workDataOf(
                FindClipsWorker.KEY_JOB_ID to jobId,
                FindClipsWorker.KEY_VIDEO_URI to "content://nonexistent/never_opened.mp4",
                FindClipsWorker.KEY_VIDEO_NAME to "cached_video.mp4",
                FindClipsWorker.KEY_VIDEO_DURATION_MS to 30_000L,
                FindClipsWorker.KEY_CLIP_COUNT to ClipCountOption.AUTO.name,
                FindClipsWorker.KEY_TRANSCRIPTION to FindClipsTranscriptionOption.ONLINE.name,
                FindClipsWorker.KEY_CLIP_LENGTH to ClipLengthOption.MEDIUM.name,
                FindClipsWorker.KEY_CLIP_LENGTHS to ClipLengthOption.MEDIUM.name
            )
            val result = FindClipsWorker.executeWork(app, inputData)
            assertTrue(result is ListenableWorker.Result.Success)
            future.get(5, TimeUnit.SECONDS)

            // File is deleted after a successful run
            assertFalse(cacheFile.exists())
            assertEquals(FindClipsJobStatus.COMPLETED, repo.currentRecord().status)
            assertTrue(repo.currentRecord().candidates.isNotEmpty())

            // Re-seed cache and verify retryFindClipsJob reuses jobId & skips READING_AUDIO/TRANSCRIBING steps
            FindClipsWorker.saveCachedTranscript(app, jobId, 30_000L, words)
            vm.retryFindClipsJob()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            assertEquals(jobId, vm.findClipsJobRecord.value.jobId)
            assertEquals(FindClipsStep.ASKING_GEMINI, vm.findClipsJobRecord.value.currentStep)
            WorkManager.getInstance(app).cancelAllWork()
        } finally {
            server.close()
            executor.shutdownNow()
        }

        // Files older than 7 days are automatically deleted
        val oldJobId = "fc_old_7d"
        val oldFile = FindClipsWorker.saveCachedTranscript(
            context = app,
            jobId = oldJobId,
            durationMs = 10_000L,
            words = words,
            nowMs = System.currentTimeMillis() - (8L * 24L * 60L * 60L * 1000L)
        )!!
        oldFile.setLastModified(System.currentTimeMillis() - (8L * 24L * 60L * 60L * 1000L))
        FindClipsWorker.cleanupExpiredTranscriptCaches(app)
        assertFalse(oldFile.exists())
    }

    @Test
    fun settings_testGeminiButton_showsWorkingWithModelName_invalidKey_quotaReached_modelNotFound_andNoInternet() {
        GeminiModels.recordSuccess("gemini-3.5-flash-lite")
        val expectedModel = GeminiModels.orderedModels().first()
        assertEquals("gemini-3.5-flash-lite", expectedModel)

        val responses = listOf(
            "HTTP/1.1 200 OK" to """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}""",
            "HTTP/1.1 401 Unauthorized" to """{"error":{"code":401,"message":"API key invalid"}}""",
            "HTTP/1.1 429 Too Many Requests" to """{"error":{"code":429,"message":"Quota exceeded"}}""",
            "HTTP/1.1 404 Not Found" to """{"error":{"code":404,"message":"Model not found"}}"""
        )

        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val future = executor.submit {
            for ((statusLine, body) in responses) {
                server.accept().use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    var cl = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.startsWith("Content-Length:", ignoreCase = true)) {
                            cl = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                    }
                    if (cl > 0) {
                        val buf = CharArray(cl)
                        var off = 0
                        while (off < cl) {
                            val r = reader.read(buf, off, cl - off)
                            if (r <= 0) break
                            off += r
                        }
                    }
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val out = sock.getOutputStream()
                    out.write("$statusLine\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val vm = MainViewModel(app)
            vm.geminiClipAnalyzer = GeminiClipAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/$expectedModel:generateContent",
                isOnlineProvider = { vm.networkMonitor.isOnline() }
            )
            vm.saveGeminiApiKey("AIzaQuickTestKey123")

            composeTestRule.setContent {
                ClipFarmTheme {
                    SettingsScreen(viewModel = vm)
                }
            }
            composeTestRule.waitForIdle()

            fun waitForQuickTestDone() {
                val deadline = System.currentTimeMillis() + 5_000L
                while (System.currentTimeMillis() < deadline &&
                    vm.geminiQuickTestState.value is MainViewModel.GeminiQuickTestState.Testing
                ) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    Thread.sleep(20L)
                }
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                composeTestRule.waitForIdle()
            }

            // 1. Working (with model name)
            composeTestRule.onNodeWithTag("settings_test_gemini_button").performScrollTo().performClick()
            waitForQuickTestDone()
            composeTestRule.onNodeWithTag("settings_test_gemini_status")
                .performScrollTo()
                .assertTextEquals("Working ($expectedModel)")

            // 2. Invalid key
            composeTestRule.onNodeWithTag("settings_test_gemini_button").performScrollTo().performClick()
            waitForQuickTestDone()
            composeTestRule.onNodeWithTag("settings_test_gemini_status")
                .performScrollTo()
                .assertTextEquals("Invalid key")

            // 3. Quota reached
            composeTestRule.onNodeWithTag("settings_test_gemini_button").performScrollTo().performClick()
            waitForQuickTestDone()
            composeTestRule.onNodeWithTag("settings_test_gemini_status")
                .performScrollTo()
                .assertTextEquals("Quota reached")

            // 4. Model not found
            composeTestRule.onNodeWithTag("settings_test_gemini_button").performScrollTo().performClick()
            waitForQuickTestDone()
            composeTestRule.onNodeWithTag("settings_test_gemini_status")
                .performScrollTo()
                .assertTextEquals("Model not found")

            future.get(5, TimeUnit.SECONDS)

            // 5. No internet
            setNetworkOnline(false)
            composeTestRule.onNodeWithTag("settings_test_gemini_button").performScrollTo().performClick()
            waitForQuickTestDone()
            composeTestRule.onNodeWithTag("settings_test_gemini_status")
                .performScrollTo()
                .assertTextEquals("No internet")
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }

    @Test
    fun geminiClipAnalyzer_hooksPrompt_filtering_andSingleRetryWhenUnderThreeHooks() = runBlocking {
        val sampleWords = listOf(
            Word("Five", 100L, 400L),
            Word("founders", 450L, 800L),
            Word("lost", 850L, 1100L),
            Word("everything", 1150L, 1600L),
            Word("before", 1650L, 2000L),
            Word("rebuilding", 2050L, 2500L)
        )
        val analyzer = GeminiClipAnalyzer(isOnlineProvider = { true })
        val payload = analyzer.buildAnalysisRequestJson(sampleWords, "en")
        val promptText = payload.getJSONArray("contents")
            .getJSONObject(0)
            .getJSONArray("parts")
            .getJSONObject(0)
            .getString("text")

        assertTrue(promptText.contains(GeminiClipAnalyzer.HOOK_INSTRUCTION))
        assertTrue(promptText.contains("bold claim"))
        assertTrue(promptText.contains("contrarian take"))
        assertTrue(promptText.contains("curiosity gap"))
        assertTrue(promptText.contains("high stakes or consequence"))
        assertTrue(promptText.contains("direct question"))
        assertTrue(promptText.contains("list of 5 objects with the fields style and text"))

        val filtered = GeminiClipAnalyzer.parseAndValidateAnalysisJson(
            rawText = """
                {
                  "hooks": [
                    "Too short",
                    "This hook definitely has way more than twelve words in total right here",
                    "You won't believe what happened next",
                    "Why five founders lost everything",
                    "WHY FIVE FOUNDERS LOST EVERYTHING",
                    "Five founders lost everything rebuilding"
                  ]
                }
            """.trimIndent(),
            visibleWords = sampleWords,
            languageHint = "en"
        )
        assertEquals(
            listOf("Why five founders lost everything", "Five founders lost everything rebuilding"),
            filtered.hooks
        )

        val server = ServerSocket(0)
        val port = server.localPort
        val executor = Executors.newSingleThreadExecutor()
        val requestCount = java.util.concurrent.atomic.AtomicInteger(0)
        val future = executor.submit {
            val responses = listOf(
                """{"candidates":[{"content":{"parts":[{"text":"{\"hooks\":[\"Short\",\"Why five founders lost everything\",\"You won't believe this story\"],\"highlightWords\":[],\"emojis\":[]}"}]}}]}""",
                """{"candidates":[{"content":{"parts":[{"text":"{\"hooks\":[\"Why did five founders lose everything\",\"Five founders rebuilt after losing everything\",\"The 5-founder loss that sparked a comeback\"],\"highlightWords\":[],\"emojis\":[]}"}]}}]}"""
            )
            for (body in responses) {
                server.accept().use { sock ->
                    requestCount.incrementAndGet()
                    val rawIn = sock.getInputStream()
                    val headerBuf = StringBuilder()
                    var prev4 = 0
                    while (true) {
                        val b = rawIn.read()
                        if (b == -1) break
                        headerBuf.append(b.toChar())
                        prev4 = (prev4 shl 8) or (b and 0xFF)
                        if (prev4 == 0x0D0A0D0A) break
                    }
                    val cl = headerBuf.toString().lineSequence()
                        .firstOrNull { it.startsWith("Content-Length:", ignoreCase = true) }
                        ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
                    if (cl > 0) {
                        val remaining = ByteArray(cl)
                        var off = 0
                        while (off < cl) {
                            val r = rawIn.read(remaining, off, cl - off)
                            if (r <= 0) break
                            off += r
                        }
                    }
                    val bytes = body.toByteArray(StandardCharsets.UTF_8)
                    val out = sock.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    out.write(bytes)
                    out.flush()
                }
            }
        }

        try {
            val netAnalyzer = GeminiClipAnalyzer(
                endpointUrl = "http://127.0.0.1:$port/v1beta/models/gemini-3.5-flash:generateContent",
                isOnlineProvider = { true }
            )
            val outcome = netAnalyzer.analyzeClipTranscript(sampleWords, "en", "AIzaTestKey123")
            future.get(5, TimeUnit.SECONDS)
            assertEquals(2, requestCount.get())
            assertTrue(outcome is com.example.domain.caption.GeminiAnalysisOutcome.Success)
            val success = outcome as com.example.domain.caption.GeminiAnalysisOutcome.Success
            assertEquals(3, success.result.hooks.size)
        } finally {
            server.close()
            executor.shutdownNow()
        }
    }
}
