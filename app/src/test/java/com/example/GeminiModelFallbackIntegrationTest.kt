package com.example

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.example.domain.GeminiModels
import com.example.domain.caption.ApiKeyTestResult
import com.example.domain.caption.GeminiAnalysisOutcome
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.caption.GeminiQuotaException
import com.example.domain.caption.InvalidGeminiKeyException
import com.example.domain.findclips.ClipCountOption
import com.example.domain.findclips.ClipLengthOption
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.model.Word
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.InvalidTranscriptionKeyException
import com.example.util.AppErrorReporter
import com.example.util.NetworkMonitor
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GeminiModelFallbackIntegrationTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        AppErrorReporter.init(app)
        AppErrorReporter.clearAll()
        GeminiModels.resetLastSucceededModel()

        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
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

    @After
    fun tearDown() {
        GeminiModels.resetLastSucceededModel()
    }

    private fun fakeClient(
        handler: (url: String) -> Pair<Int, String>
    ): Pair<OkHttpClient, MutableList<String>> {
        val requestedUrls = mutableListOf<String>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val url = req.url.toString()
                requestedUrls.add(url)
                val (code, bodyJson) = handler(url)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code in 200..299) "OK" else "HTTP $code")
                    .body(bodyJson.toResponseBody("application/json; charset=utf-8".toMediaType()))
                    .build()
            })
            .build()
        return client to requestedUrls
    }

    private fun sampleWords(): List<Word> = listOf(
        Word("Stop", 0L, 200L),
        Word("scrolling", 250L, 500L),
        Word("and", 550L, 700L),
        Word("watch", 750L, 1000L),
        Word("this", 1050L, 1300L),
        Word("tip", 1350L, 4500L)
    )

    private fun geminiSuccessBody(textJson: String): String {
        val escaped = JSONObject.quote(textJson)
        return """{"candidates":[{"content":{"parts":[{"text":$escaped}]}}]}"""
    }

    @Test
    fun geminiClipAnalyzer_fallsBackOnAllSpecifiedCodesAndRemembersWorkingModel() = runBlocking {
        for (code in listOf(404, 429, 500, 502, 503, 504)) {
            GeminiModels.resetLastSucceededModel()
            val (client, urls) = fakeClient { url ->
                if (url == GeminiModels.endpointFor("gemini-3.5-flash")) {
                    code to """{"error":{"code":$code,"message":"Unavailable $code"}}"""
                } else {
                    200 to geminiSuccessBody("OK")
                }
            }
            val analyzer = GeminiClipAnalyzer(httpClient = client)
            assertTrue(analyzer.isDefaultRemoteEndpoint())

            val result = analyzer.testApiKey("AIzaSyTestKey123456")
            assertEquals("Expected success after fallback on HTTP $code", ApiKeyTestResult.Success, result)
            assertEquals(
                listOf(
                    GeminiModels.endpointFor("gemini-3.5-flash"),
                    GeminiModels.endpointFor("gemini-3.5-flash-lite")
                ),
                urls
            )
            assertEquals("gemini-3.5-flash-lite", GeminiModels.lastSucceededModel)
        }

        val (client2, urls2) = fakeClient { _ -> 200 to geminiSuccessBody("OK") }
        val analyzer2 = GeminiClipAnalyzer(httpClient = client2)
        assertEquals(ApiKeyTestResult.Success, analyzer2.testApiKey("AIzaSyTestKey123456"))
        assertEquals(listOf(GeminiModels.endpointFor("gemini-3.5-flash-lite")), urls2)
    }

    @Test
    fun geminiClipAnalyzer_doesNotFallBackOn400_401_403_andReturnsLastErrorWhenAllFail() = runBlocking {
        for (code in listOf(400, 401, 403)) {
            GeminiModels.resetLastSucceededModel()
            val (client, urls) = fakeClient { _ ->
                code to """{"error":{"code":$code,"message":"Auth failure $code"}}"""
            }
            val analyzer = GeminiClipAnalyzer(httpClient = client)
            val result = analyzer.testApiKey("AIzaSyBadKey123456") as ApiKeyTestResult.Failure
            assertTrue(result.errorMessage.contains("Invalid key (HTTP $code)"))
            assertEquals(listOf(GeminiModels.endpointFor("gemini-3.5-flash")), urls)
            assertNull(GeminiModels.lastSucceededModel)
        }

        val (clientAllFail, urlsAllFail) = fakeClient { url ->
            when (url) {
                GeminiModels.endpointFor("gemini-3.5-flash") ->
                    500 to """{"error":{"code":500,"message":"First failed"}}"""
                GeminiModels.endpointFor("gemini-3.5-flash-lite") ->
                    503 to """{"error":{"code":503,"message":"Second failed"}}"""
                else ->
                    429 to """{"error":{"code":429,"message":"Final model quota reached"}}"""
            }
        }
        val analyzerAllFail = GeminiClipAnalyzer(httpClient = clientAllFail)
        val outcome = analyzerAllFail.analyzeClipTranscript(sampleWords(), "en", "AIzaSyTestKey123456")
        val err = outcome as GeminiAnalysisOutcome.Error
        assertTrue(err.isQuotaExceeded)
        assertTrue(err.message.contains("Final model quota reached"))
        assertEquals(
            listOf(
                GeminiModels.endpointFor("gemini-3.5-flash"),
                GeminiModels.endpointFor("gemini-3.5-flash-lite"),
                GeminiModels.endpointFor("gemini-3-flash-preview")
            ),
            urlsAllFail
        )
    }

    @Test
    fun geminiClipAnalyzer_customEndpointDoesNotFallBack() = runBlocking {
        val customUrl = "http://127.0.0.1:9999/v1beta/models/custom:generateContent"
        val (client, urls) = fakeClient { _ ->
            503 to """{"error":{"code":503,"message":"Custom server error"}}"""
        }
        val analyzer = GeminiClipAnalyzer(httpClient = client, endpointUrl = customUrl)
        assertFalse(analyzer.isDefaultRemoteEndpoint())

        val result = analyzer.testApiKey("AIzaSyTestKey123456") as ApiKeyTestResult.Failure
        assertTrue(result.errorMessage.contains("Custom server error"))
        assertEquals(listOf(customUrl), urls)
    }

    @Test
    fun findClipsMomentAnalyzer_fallsBackAndRespectsCustomEndpointAnd401() = runBlocking {
        val validJson = """
            {"clips":[{"startMs":0,"endMs":4500,"score":90,"hookIdeas":["Stop scrolling now","Watch this tip","Try this today"],"reason":"Strong opening"}]}
        """.trimIndent()

        val (client1, urls1) = fakeClient { url ->
            when (url) {
                GeminiModels.endpointFor("gemini-3.5-flash") ->
                    404 to """{"error":{"code":404,"message":"Not found"}}"""
                GeminiModels.endpointFor("gemini-3.5-flash-lite") ->
                    502 to """{"error":{"code":502,"message":"Bad gateway"}}"""
                else ->
                    200 to geminiSuccessBody(validJson)
            }
        }
        val analyzer1 = FindClipsMomentAnalyzer(httpClient = client1)
        assertTrue(analyzer1.isDefaultRemoteEndpoint())

        val picks = analyzer1.findMoments(
            words = sampleWords(),
            videoUri = "content://video/1",
            totalDurationMs = 5_000L,
            clipCount = ClipCountOption.AUTO,
            clipLength = ClipLengthOption.SHORT_15_30,
            apiKey = "AIzaSyTestKey123456"
        )
        assertEquals(1, picks.size)
        assertEquals(
            listOf(
                GeminiModels.endpointFor("gemini-3.5-flash"),
                GeminiModels.endpointFor("gemini-3.5-flash-lite"),
                GeminiModels.endpointFor("gemini-3-flash-preview")
            ),
            urls1
        )
        assertEquals("gemini-3-flash-preview", GeminiModels.lastSucceededModel)

        val (client2, urls2) = fakeClient { _ ->
            401 to """{"error":{"code":401,"message":"Unauthorized"}}"""
        }
        val analyzer2 = FindClipsMomentAnalyzer(httpClient = client2)
        val threwInvalidKey = try {
            analyzer2.findMoments(
                words = sampleWords(),
                videoUri = "content://video/1",
                totalDurationMs = 5_000L,
                clipCount = ClipCountOption.AUTO,
                clipLength = ClipLengthOption.SHORT_15_30,
                apiKey = "AIzaSyBadKey123456"
            )
            false
        } catch (_: InvalidGeminiKeyException) {
            true
        }
        assertTrue(threwInvalidKey)
        assertEquals(listOf(GeminiModels.endpointFor("gemini-3-flash-preview")), urls2)

        val customUrl = "http://127.0.0.1:9999/v1beta/models/fake:generateContent"
        val (client3, urls3) = fakeClient { _ ->
            429 to """{"error":{"code":429,"message":"Custom quota"}}"""
        }
        val analyzer3 = FindClipsMomentAnalyzer(httpClient = client3, endpointUrl = customUrl)
        assertFalse(analyzer3.isDefaultRemoteEndpoint())
        val threwQuota = try {
            analyzer3.findMoments(
                words = sampleWords(),
                videoUri = "content://video/1",
                totalDurationMs = 5_000L,
                clipCount = ClipCountOption.AUTO,
                clipLength = ClipLengthOption.SHORT_15_30,
                apiKey = "AIzaSyTestKey123456"
            )
            false
        } catch (_: GeminiQuotaException) {
            true
        }
        assertTrue(threwQuota)
        assertEquals(listOf(customUrl), urls3)
    }

    @Test
    fun cloudTranscriptionProvider_fallsBackOnMicDictationAndTestKey_andRespectsOverrides() = runBlocking {
        val networkMonitor = NetworkMonitor(app)
        try {
            val (client1, urls1) = fakeClient { url ->
                if (url == GeminiModels.endpointFor("gemini-3.5-flash")) {
                    504 to """{"error":{"code":504,"message":"Gateway timeout"}}"""
                } else {
                    200 to geminiSuccessBody("""{"text":"ClipFarm, Gemini"}""")
                }
            }
            val provider1 = CloudTranscriptionProvider(
                context = app,
                networkMonitor = networkMonitor,
                apiKeyProvider = { "AIzaSyTestKey123456" },
                httpClient = client1
            )
            assertTrue(provider1.isDefaultRemoteEndpoint())

            val dictated = provider1.transcribeMicDictation(
                pcm16kMono = FloatArray(1600) { 0.2f },
                allowMobileData = true
            )
            assertEquals("ClipFarm, Gemini", dictated)
            assertEquals(
                listOf(
                    GeminiModels.endpointFor("gemini-3.5-flash"),
                    GeminiModels.endpointFor("gemini-3.5-flash-lite")
                ),
                urls1
            )
            assertEquals("gemini-3.5-flash-lite", GeminiModels.lastSucceededModel)

            // 403 must NOT fall back
            val (client2, urls2) = fakeClient { _ ->
                403 to """{"error":{"code":403,"message":"Forbidden key"}}"""
            }
            val provider2 = CloudTranscriptionProvider(
                context = app,
                networkMonitor = networkMonitor,
                apiKeyProvider = { "AIzaSyBadKey123456" },
                httpClient = client2
            )
            val threwInvalid = try {
                provider2.transcribeMicDictation(
                    pcm16kMono = FloatArray(1600) { 0.2f },
                    allowMobileData = true
                )
                false
            } catch (_: InvalidTranscriptionKeyException) {
                true
            }
            assertTrue(threwInvalid)
            assertEquals(listOf(GeminiModels.endpointFor("gemini-3.5-flash-lite")), urls2)

            // Custom endpointBaseUrl must NOT fall back
            val customUrl = "http://127.0.0.1:9999/v1beta/models/fake:generateContent"
            val (client3, urls3) = fakeClient { _ ->
                429 to """{"error":{"code":429,"message":"Custom limit"}}"""
            }
            val provider3 = CloudTranscriptionProvider(
                context = app,
                networkMonitor = networkMonitor,
                apiKeyProvider = { "AIzaSyTestKey123456" },
                httpClient = client3,
                endpointBaseUrl = customUrl
            )
            assertFalse(provider3.isDefaultRemoteEndpoint())
            val res3 = provider3.testApiKey("AIzaSyTestKey123456") as ApiKeyTestResult.Failure
            assertTrue(res3.errorMessage.contains("Custom limit"))
            assertEquals(listOf(customUrl), urls3)
        } finally {
            networkMonitor.unregister()
        }
    }
}
