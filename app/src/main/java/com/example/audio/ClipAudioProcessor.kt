package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.domain.model.AudioSettings
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.tanh

/**
 * Single-pass Media3 AudioProcessor applying:
 * 1. Measured K-weighted loudness normalization gain toward -14 LUFS (if enabled)
 * 2. User volume (0%..200%) and Mute
 * 3. Smooth linear fade-in (0..1s or 0.3s black fade) and fade-out (0..1s or 0.3s black fade)
 * 4. Peak limiter at -1 dBFS (0.89125f) so audio never clips.
 */
@OptIn(UnstableApi::class)
class ClipAudioProcessor(
    private val settings: AudioSettings,
    private val normalizationGainLinear: Float = 1.0f,
    private val clipDurationMs: Long
) : BaseAudioProcessor() {

    private var processedFrames: Long = 0L

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun onReset() {
        processedFrames = 0L
    }

    override fun onFlush() {
        processedFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val remaining = inputBuffer.remaining()
        val outBuffer = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        val totalClipFrames = ((clipDurationMs * sampleRate) / 1000L).coerceAtLeast(1L)

        val effectiveGain = computeEffectiveLinearGain(settings, normalizationGainLinear)
        val fadeInFrames = computeFadeInSeconds(settings).let { (it * sampleRate).toLong() }
        val fadeOutFrames = computeFadeOutSeconds(settings).let { (it * sampleRate).toLong() }

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frameCount = remaining / (2 * channels)
                for (f in 0 until frameCount) {
                    val env = envelopeGain(processedFrames, totalClipFrames, fadeInFrames, fadeOutFrames)
                    val totalGain = effectiveGain * env
                    for (c in 0 until channels) {
                        val rawSample = inputBuffer.short / 32768.0f
                        val limited = applyGainAndLimiter(rawSample, totalGain)
                        val outShort = (limited * 32767.0f).toInt().coerceIn(-32768, 32767).toShort()
                        outBuffer.putShort(outShort)
                    }
                    processedFrames++
                }
                // Copy any trailing partial bytes if present
                while (inputBuffer.hasRemaining()) {
                    outBuffer.put(inputBuffer.get())
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val frameCount = remaining / (4 * channels)
                for (f in 0 until frameCount) {
                    val env = envelopeGain(processedFrames, totalClipFrames, fadeInFrames, fadeOutFrames)
                    val totalGain = effectiveGain * env
                    for (c in 0 until channels) {
                        val rawSample = inputBuffer.float
                        val limited = applyGainAndLimiter(rawSample, totalGain)
                        outBuffer.putFloat(limited)
                    }
                    processedFrames++
                }
            }
        }

        outBuffer.flip()
    }

    companion object {
        private const val VIDEO_BLACK_FADE_SEC = 0.3f

        fun computeEffectiveLinearGain(settings: AudioSettings, normalizationGainLinear: Float): Float {
            if (settings.muted) return 0f
            val normGain = if (settings.normalizeLoudness) normalizationGainLinear else 1.0f
            val volGain = (settings.volumePct / 100.0f).coerceIn(0f, 2.0f)
            return normGain * volGain
        }

        fun computeFadeInSeconds(settings: AudioSettings): Float {
            val userFade = settings.fadeInSec.coerceIn(0f, 1.0f)
            val videoFade = if (settings.videoFadeInBlack) VIDEO_BLACK_FADE_SEC else 0f
            return maxOf(userFade, videoFade)
        }

        fun computeFadeOutSeconds(settings: AudioSettings): Float {
            val userFade = settings.fadeOutSec.coerceIn(0f, 1.0f)
            val videoFade = if (settings.videoFadeOutBlack) VIDEO_BLACK_FADE_SEC else 0f
            return maxOf(userFade, videoFade)
        }

        fun envelopeGain(
            frameIndex: Long,
            totalFrames: Long,
            fadeInFrames: Long,
            fadeOutFrames: Long
        ): Float {
            var gain = 1.0f
            if (fadeInFrames > 0L && frameIndex < fadeInFrames) {
                gain *= (frameIndex.toFloat() / fadeInFrames.toFloat()).coerceIn(0f, 1f)
            }
            if (fadeOutFrames > 0L && totalFrames > 0L) {
                val remaining = (totalFrames - 1L - frameIndex).coerceAtLeast(0L)
                if (remaining < fadeOutFrames) {
                    gain *= (remaining.toFloat() / fadeOutFrames.toFloat()).coerceIn(0f, 1f)
                }
            }
            return gain
        }

        /**
         * Applies linear gain and soft-knee + hard brickwall peak limiter at -1 dBFS (~0.89125f).
         */
        fun applyGainAndLimiter(sample: Float, totalGain: Float): Float {
            val amplified = sample * totalGain
            val ceiling = LoudnessMeter.LIMITER_CEILING_LINEAR
            val knee = ceiling * 0.85f
            val magnitude = abs(amplified)
            if (magnitude <= knee) return amplified

            // Soft knee compression above 85% of ceiling, hard-clamped at ceiling (-1 dBFS)
            val sign = if (amplified >= 0f) 1f else -1f
            val excess = magnitude - knee
            val headroom = ceiling - knee
            val compressed = knee + headroom * tanh((excess / headroom).toDouble()).toFloat()
            return (sign * compressed).coerceIn(-ceiling, ceiling)
        }

        /**
         * Pure PCM processing helper (unit-testable without Media3 pipeline).
         */
        fun processPcmSamples(
            samples: FloatArray,
            sampleRate: Int,
            settings: AudioSettings,
            normalizationGainLinear: Float
        ): FloatArray {
            val out = FloatArray(samples.size)
            val totalFrames = samples.size.toLong().coerceAtLeast(1L)
            val effectiveGain = computeEffectiveLinearGain(settings, normalizationGainLinear)
            val fadeInFrames = (computeFadeInSeconds(settings) * sampleRate).toLong()
            val fadeOutFrames = (computeFadeOutSeconds(settings) * sampleRate).toLong()

            for (i in samples.indices) {
                val env = envelopeGain(i.toLong(), totalFrames, fadeInFrames, fadeOutFrames)
                out[i] = applyGainAndLimiter(samples[i], effectiveGain * env)
            }
            return out
        }
    }
}
