package com.example.audio

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.domain.model.AudioSettings
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.tanh

/**
 * Single-pass Media3 AudioProcessor applying:
 * 1. Measured K-weighted loudness normalization gain toward -14 LUFS (if enabled)
 * 2. User volume (0%..200%) and Mute
 * 3. Smooth linear fade-in (0..1s or 0.3s black fade) and fade-out (0..1s or 0.3s black fade)
 * 4. Optional micro-fades at pause-cut joins so audio splices never click or pop
 * 5. Peak limiter at -1 dBFS (0.89125f) so audio never clips.
 */
@OptIn(UnstableApi::class)
class ClipAudioProcessor(
    private val settings: AudioSettings,
    private val normalizationGainLinear: Float = 1.0f,
    private val clipDurationMs: Long,
    private val applyUserFadeIn: Boolean = true,
    private val applyUserFadeOut: Boolean = true,
    private val joinFadeInMs: Long = 0L,
    private val joinFadeOutMs: Long = 0L,
    private val sounds: List<TimedSound> = emptyList(),
    private val timelineOffsetMs: Long = 0L
) : BaseAudioProcessor() {

    private var processedFrames: Long = 0L
    private var cleanAudioFilter: CleanAudioFilter? = null

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT &&
            inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT
        ) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        cleanAudioFilter = if (settings.cleanAudio) {
            CleanAudioFilter(
                sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(8000),
                channels = inputAudioFormat.channelCount.coerceAtLeast(1)
            )
        } else {
            null
        }
        return inputAudioFormat
    }

    override fun onReset() {
        processedFrames = 0L
        cleanAudioFilter?.reset()
    }

    override fun onFlush() {
        processedFrames = 0L
        cleanAudioFilter?.reset()
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return

        val remaining = inputBuffer.remaining()
        val outBuffer = replaceOutputBuffer(remaining)
        val channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val sampleRate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        val totalClipFrames = ((clipDurationMs * sampleRate) / 1000L).coerceAtLeast(1L)

        val effectiveGain = computeEffectiveLinearGain(settings, normalizationGainLinear)
        val fadeInFrames = if (applyUserFadeIn) {
            computeFadeInSeconds(settings).let { (it * sampleRate).toLong() }
        } else 0L
        val fadeOutFrames = if (applyUserFadeOut) {
            computeFadeOutSeconds(settings).let { (it * sampleRate).toLong() }
        } else 0L
        val joinInFrames = ((joinFadeInMs.coerceAtLeast(0L) * sampleRate) / 1000L)
        val joinOutFrames = ((joinFadeOutMs.coerceAtLeast(0L) * sampleRate) / 1000L)
        val denoiser = cleanAudioFilter

        when (inputAudioFormat.encoding) {
            C.ENCODING_PCM_16BIT -> {
                val frameCount = remaining / (2 * channels)
                for (f in 0 until frameCount) {
                    val env = envelopeGain(processedFrames, totalClipFrames, fadeInFrames, fadeOutFrames) *
                        joinEnvelopeGain(processedFrames, totalClipFrames, joinInFrames, joinOutFrames)
                    val totalGain = effectiveGain * env
                    val sfx = SfxMixer.sampleAt(sounds, timelineOffsetMs / 1000.0 + processedFrames.toDouble() / sampleRate)
                    for (c in 0 until channels) {
                        val rawSample = inputBuffer.short / 32768.0f
                        val cleaned = denoiser?.processSample(rawSample, c) ?: rawSample
                        val limited = applyGainAndLimiter(cleaned * totalGain + sfx, 1.0f)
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
                    val env = envelopeGain(processedFrames, totalClipFrames, fadeInFrames, fadeOutFrames) *
                        joinEnvelopeGain(processedFrames, totalClipFrames, joinInFrames, joinOutFrames)
                    val totalGain = effectiveGain * env
                    val sfx = SfxMixer.sampleAt(sounds, timelineOffsetMs / 1000.0 + processedFrames.toDouble() / sampleRate)
                    for (c in 0 until channels) {
                        val rawSample = inputBuffer.float
                        val cleaned = denoiser?.processSample(rawSample, c) ?: rawSample
                        val limited = applyGainAndLimiter(cleaned * totalGain + sfx, 1.0f)
                        outBuffer.putFloat(limited)
                    }
                    processedFrames++
                }
            }
        }

        outBuffer.flip()
    }

    /**
     * Light, natural-sounding speech cleaner:
     * 1) ~95 Hz first-order high-pass filter removes low room rumble, wind, and AC hum.
     * 2) Smooth adaptive noise-floor downward expander suppresses steady background hiss/fan noise
     *    between words without chopping vocal attacks.
     */
    internal class CleanAudioFilter(
        sampleRate: Int,
        channels: Int
    ) {
        private val safeSr = sampleRate.coerceAtLeast(8000).toFloat()
        private val chCount = channels.coerceAtLeast(1)
        private val prevInput = FloatArray(chCount)
        private val prevHighPass = FloatArray(chCount)
        private val hpAlpha: Float = run {
            val rc = 1.0f / (2.0f * kotlin.math.PI.toFloat() * 95.0f)
            val dt = 1.0f / safeSr
            rc / (rc + dt)
        }
        private var speechEnv = 0f
        private var noiseFloor = 0.008f
        private var currentGateGain = 1.0f
        private val attackCoef = 1.0f - kotlin.math.exp(-1.0f / (0.006f * safeSr))
        private val releaseCoef = 1.0f - kotlin.math.exp(-1.0f / (0.095f * safeSr))
        private val gateSmoothCoef = 1.0f - kotlin.math.exp(-1.0f / (0.018f * safeSr))
        private val noiseAdaptUp = 1.0f - kotlin.math.exp(-1.0f / (0.85f * safeSr))
        private val noiseAdaptDown = 1.0f - kotlin.math.exp(-1.0f / (0.06f * safeSr))

        fun reset() {
            prevInput.fill(0f)
            prevHighPass.fill(0f)
            speechEnv = 0f
            noiseFloor = 0.008f
            currentGateGain = 1.0f
        }

        fun processSample(sample: Float, channel: Int): Float {
            val idx = channel.coerceIn(0, chCount - 1)
            val hp = hpAlpha * (prevHighPass[idx] + sample - prevInput[idx])
            prevInput[idx] = sample
            prevHighPass[idx] = hp

            // Update envelope & noise tracker on channel 0 to keep stereo image balanced
            if (idx == 0) {
                val level = abs(hp)
                val envCoef = if (level > speechEnv) attackCoef else releaseCoef
                speechEnv += envCoef * (level - speechEnv)

                if (speechEnv < noiseFloor) {
                    noiseFloor += noiseAdaptDown * (speechEnv - noiseFloor)
                } else if (speechEnv < noiseFloor * 2.2f) {
                    noiseFloor += noiseAdaptUp * (speechEnv - noiseFloor)
                }
                noiseFloor = noiseFloor.coerceIn(0.0015f, 0.045f)

                val threshold = maxOf(noiseFloor * 1.9f, 0.006f)
                val targetGain = if (speechEnv >= threshold) {
                    1.0f
                } else {
                    val ratio = (speechEnv / threshold).coerceIn(0f, 1f)
                    // Soft downward expansion (floor at ~0.18 so room tone fades naturally, never dead silence)
                    0.18f + 0.82f * ratio * ratio
                }
                currentGateGain += gateSmoothCoef * (targetGain - currentGateGain)
            }
            return hp * currentGateGain
        }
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
            val videoFade = settings.effectiveVideoFadeInSec
            return maxOf(userFade, videoFade)
        }

        fun computeFadeOutSeconds(settings: AudioSettings): Float {
            val userFade = settings.fadeOutSec.coerceIn(0f, 1.0f)
            val videoFade = settings.effectiveVideoFadeOutSec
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
         * Smooth raised-cosine micro-fade at pause-cut segment joins to eliminate splice clicks.
         */
        fun joinEnvelopeGain(
            frameIndex: Long,
            totalFrames: Long,
            joinFadeInFrames: Long,
            joinFadeOutFrames: Long
        ): Float {
            var gain = 1.0f
            if (joinFadeInFrames > 0L && frameIndex < joinFadeInFrames) {
                val t = (frameIndex.toFloat() / joinFadeInFrames.toFloat()).coerceIn(0f, 1f)
                gain *= (0.5f * (1f - cos(PI * t).toFloat())).coerceIn(0f, 1f)
            }
            if (joinFadeOutFrames > 0L && totalFrames > 0L) {
                val remaining = (totalFrames - 1L - frameIndex).coerceAtLeast(0L)
                if (remaining < joinFadeOutFrames) {
                    val t = (remaining.toFloat() / joinFadeOutFrames.toFloat()).coerceIn(0f, 1f)
                    gain *= (0.5f * (1f - cos(PI * t).toFloat())).coerceIn(0f, 1f)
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
            normalizationGainLinear: Float,
            applyUserFadeIn: Boolean = true,
            applyUserFadeOut: Boolean = true,
            joinFadeInMs: Long = 0L,
            joinFadeOutMs: Long = 0L
        ): FloatArray {
            val out = FloatArray(samples.size)
            val totalFrames = samples.size.toLong().coerceAtLeast(1L)
            val effectiveGain = computeEffectiveLinearGain(settings, normalizationGainLinear)
            val fadeInFrames = if (applyUserFadeIn) (computeFadeInSeconds(settings) * sampleRate).toLong() else 0L
            val fadeOutFrames = if (applyUserFadeOut) (computeFadeOutSeconds(settings) * sampleRate).toLong() else 0L
            val joinInFrames = (joinFadeInMs.coerceAtLeast(0L) * sampleRate) / 1000L
            val joinOutFrames = (joinFadeOutMs.coerceAtLeast(0L) * sampleRate) / 1000L
            val denoiser = if (settings.cleanAudio) CleanAudioFilter(sampleRate, 1) else null

            for (i in samples.indices) {
                val env = envelopeGain(i.toLong(), totalFrames, fadeInFrames, fadeOutFrames) *
                    joinEnvelopeGain(i.toLong(), totalFrames, joinInFrames, joinOutFrames)
                val cleaned = denoiser?.processSample(samples[i], 0) ?: samples[i]
                out[i] = applyGainAndLimiter(cleaned, effectiveGain * env)
            }
            return out
        }
    }
}
