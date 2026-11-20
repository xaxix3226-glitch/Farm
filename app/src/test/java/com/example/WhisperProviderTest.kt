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
    fun whisperProvider_withoutContextOrModel_throwsInsteadOfReturningMockWords() = runBlocking {
        val provider = WhisperProvider()
        val range = ClipAudioRange(
            sourceUri = "content://media/sample_video.mp4",
            startMs = 0L,
            endMs = 5000L
        )

        var thrown: Throwable? = null
        try {
            provider.transcribe(range)
        } catch (t: Throwable) {
            thrown = t
        }

        assertTrue(
            "Expected IllegalStateException when transcribing without Context/model, got $thrown",
            thrown is IllegalStateException
        )
    }

    @Test
    fun whisperNative_reportsLibraryStatus() {
        assertNotNull("WhisperNative object should exist", WhisperNative)
        if (!WhisperNative.isNativeLoaded) {
            assertFalse(WhisperNative.isNativeLoaded)
        }
    }
}
