package com.example.domain.transcription

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Lightweight 16 kHz mono PCM microphone recorder used for online voice dictation
 * once active network connectivity is verified.
 */
class MicAudioRecorder(private val context: Context) {

    private val isRecordingFlag = AtomicBoolean(false)
    private val collectedChunks = mutableListOf<ShortArray>()

    private val _amplitude = MutableStateFlow(0f)
    val amplitude: StateFlow<Float> = _amplitude.asStateFlow()

    fun hasRecordPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun recordUntilStopped(maxDurationMs: Long = 20_000L): FloatArray = withContext(Dispatchers.IO) {
        if (!hasRecordPermission()) {
            throw SecurityException("Microphone permission is required for voice input.")
        }

        val sampleRate = 16000
        val minBufBytes = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(3200)

        var recorder: AudioRecord? = null
        synchronized(collectedChunks) {
            collectedChunks.clear()
        }
        isRecordingFlag.set(true)
        _amplitude.value = 0f

        try {
            recorder = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBufBytes * 2
            )
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("Microphone hardware could not be initialized.")
            }

            recorder.startRecording()
            val readBuf = ShortArray(minBufBytes / 2)
            val startMs = System.currentTimeMillis()

            while (isActive && isRecordingFlag.get()) {
                if (System.currentTimeMillis() - startMs >= maxDurationMs) {
                    break
                }
                val readCount = recorder.read(readBuf, 0, readBuf.size)
                if (readCount > 0) {
                    val copy = readBuf.copyOf(readCount)
                    synchronized(collectedChunks) {
                        collectedChunks.add(copy)
                    }
                    var sumSq = 0.0
                    for (i in 0 until readCount) {
                        val v = copy[i] / 32768.0
                        sumSq += v * v
                    }
                    val rms = sqrt(sumSq / readCount).toFloat()
                    _amplitude.value = (rms * 5f).coerceIn(0f, 1f)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            isRecordingFlag.set(false)
            _amplitude.value = 0f
            try {
                recorder?.stop()
            } catch (t: Throwable) {
                AppErrorReporter.report("MicAudioRecorder.stop", t, AppErrorSeverity.WARNING, showBanner = false)
            }
            try {
                recorder?.release()
            } catch (t: Throwable) {
                AppErrorReporter.report("MicAudioRecorder.release", t, AppErrorSeverity.WARNING, showBanner = false)
            }
        }

        val allShorts = synchronized(collectedChunks) {
            val total = collectedChunks.sumOf { it.size }
            val result = FloatArray(total)
            var offset = 0
            for (chunk in collectedChunks) {
                for (s in chunk) {
                    result[offset++] = (s / 32768.0f).coerceIn(-1f, 1f)
                }
            }
            collectedChunks.clear()
            result
        }
        allShorts
    }

    fun stopRecording() {
        isRecordingFlag.set(false)
    }
}
