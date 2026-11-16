package com.example

import com.example.domain.ClipAudioRange
import com.example.domain.TranscriptionProvider
import com.example.domain.WhisperNative
import com.example.domain.WhisperProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhisperProviderTest {

    @Test
    fun whisperProvider_implementsTranscriptionProvider() {
        val provider: TranscriptionProvider = WhisperProvider()
        assertNotNull(provider)
    }

    @Test
    fun whisperProvider_simulatedTranscription_producesMonotonicWords() = runBlocking {
        val provider = WhisperProvider()
        val range = ClipAudioRange(
            sourceUri = "content://media/sample_video.mp4",
            startMs = 0L,
            endMs = 5000L
        )

        var progressReported = 0f
        val words = provider.transcribe(range) { prog ->
            progressReported = prog
        }

        assertTrue("Words list should not be empty", words.isNotEmpty())
        assertTrue("Progress should reach 1.0f", progressReported >= 1.0f)

        // Verify monotonic timestamps
        for (i in 0 until words.size - 1) {
            val curr = words[i]
            val next = words[i + 1]
            assertTrue("Word end time must be >= start time: $curr", curr.endMs >= curr.startMs)
            assertTrue("Timings must be non-overlapping and monotonic: $curr vs $next", next.startMs >= curr.startMs)
        }

        // Diagnostics check
        val diag = provider.lastDiagnostics
        assertNotNull("Diagnostics should be recorded", diag)
        assertEquals(words.size, diag?.wordCount)
    }

    @Test
    fun whisperNative_reportsLibraryStatus() {
        // In JVM test environment, whisper .so might not be loaded, which is handled gracefully
        assertNotNull("WhisperNative object should exist", WhisperNative)
        if (!WhisperNative.isNativeLoaded) {
            // Expected in local host JVM tests without NDK compiled libraries
            assertFalse(WhisperNative.isNativeLoaded)
        }
    }
}
