package com.example

import com.example.domain.GeminiModels
import com.example.domain.caption.GeminiClipAnalyzer
import com.example.domain.findclips.FindClipsMomentAnalyzer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class GeminiModelFallbackTest {

    @Before
    fun setUp() {
        GeminiModels.resetLastSucceededModel()
    }

    @After
    fun tearDown() {
        GeminiModels.resetLastSucceededModel()
    }

    @Test
    fun geminiModels_listEndpointsAndLastSucceededOrdering() {
        assertEquals(
            listOf("gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-3-flash-preview"),
            GeminiModels.models
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash:generateContent",
            GeminiModels.endpointFor("gemini-3.5-flash")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            GeminiModels.endpointFor("gemini-3.5-flash-lite")
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3-flash-preview:generateContent",
            GeminiModels.endpointFor("gemini-3-flash-preview")
        )
        assertEquals(
            GeminiModels.endpointFor("gemini-3.5-flash"),
            GeminiModels.defaultEndpointUrl
        )
        assertEquals(
            GeminiModels.defaultEndpointUrl,
            GeminiClipAnalyzer.DEFAULT_ENDPOINT_URL
        )

        assertNull(GeminiModels.lastSucceededModel)
        assertEquals(GeminiModels.models, GeminiModels.orderedModels())

        GeminiModels.recordSuccess("gemini-3.5-flash-lite")
        assertEquals("gemini-3.5-flash-lite", GeminiModels.lastSucceededModel)
        assertEquals(
            listOf("gemini-3.5-flash-lite", "gemini-3.5-flash", "gemini-3-flash-preview"),
            GeminiModels.orderedModels()
        )

        GeminiModels.recordSuccess("gemini-3-flash-preview")
        assertEquals("gemini-3-flash-preview", GeminiModels.lastSucceededModel)
        assertEquals(
            listOf("gemini-3-flash-preview", "gemini-3.5-flash", "gemini-3.5-flash-lite"),
            GeminiModels.orderedModels()
        )

        GeminiModels.recordSuccess("gemini-3.5-flash")
        assertEquals(
            listOf("gemini-3.5-flash", "gemini-3.5-flash-lite", "gemini-3-flash-preview"),
            GeminiModels.orderedModels()
        )
    }

    @Test
    fun geminiModels_fallbackStatusCodesMatchSpecification() {
        for (code in listOf(404, 429, 500, 502, 503, 504)) {
            assertTrue("Expected fallback for HTTP $code", GeminiModels.shouldFallback(code))
        }
        for (code in listOf(400, 401, 403)) {
            assertFalse("Expected NO fallback for HTTP $code", GeminiModels.shouldFallback(code))
        }
    }

    @Test
    fun analyzers_reportIsDefaultRemoteEndpointCorrectly() {
        val defaultClipAnalyzer = GeminiClipAnalyzer()
        assertTrue(defaultClipAnalyzer.isDefaultRemoteEndpoint())
        assertFalse(GeminiClipAnalyzer(endpointUrl = "http://127.0.0.1:8080/fake").isDefaultRemoteEndpoint())

        val defaultFindClipsAnalyzer = FindClipsMomentAnalyzer()
        assertTrue(defaultFindClipsAnalyzer.isDefaultRemoteEndpoint())
        assertFalse(FindClipsMomentAnalyzer(endpointUrl = "http://127.0.0.1:8080/fake").isDefaultRemoteEndpoint())
    }
}
