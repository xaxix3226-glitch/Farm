package com.example.ui.components

import kotlin.math.pow
import kotlin.math.sqrt

sealed interface WaveformUiState {
    data object Idle : WaveformUiState
    data object Loading : WaveformUiState
    data class Ready(
        val bins: List<Float>,
        val hasAudioTrack: Boolean
    ) : WaveformUiState
}

enum class WaveformLevel {
    QUIET,
    MEDIUM,
    LOUD
}

/**
 * Pure math helpers for normalizing RMS audio energy bins and classifying quiet vs loud segments.
 */
object ClipWaveformMath {
    const val DEFAULT_BIN_COUNT = 120
    const val QUIET_THRESHOLD = 0.20f
    const val LOUD_THRESHOLD = 0.68f

    fun classifyAmplitude(normalized: Float): WaveformLevel {
        val clamped = normalized.coerceIn(0f, 1f)
        return when {
            clamped < QUIET_THRESHOLD -> WaveformLevel.QUIET
            clamped >= LOUD_THRESHOLD -> WaveformLevel.LOUD
            else -> WaveformLevel.MEDIUM
        }
    }

    /**
     * Normalizes raw RMS values into perceptual [0f..1f] bar heights so both quiet pauses and
     * loud speech peaks remain visually distinguishable.
     */
    fun normalizeBins(rawRms: FloatArray): List<Float> {
        if (rawRms.isEmpty()) return emptyList()
        var maxRms = 0f
        for (v in rawRms) {
            if (v > maxRms) maxRms = v
        }
        if (maxRms <= 1e-6f) {
            return List(rawRms.size) { 0f }
        }
        return rawRms.map { v ->
            val ratio = (v / maxRms).coerceIn(0f, 1f)
            ratio.pow(0.65f).coerceIn(0f, 1f)
        }
    }

    /**
     * Computes [binCount] normalized RMS bins from mono PCM float samples (-1f..1f).
     */
    fun downsamplePcmToBins(
        pcmSamples: FloatArray,
        binCount: Int = DEFAULT_BIN_COUNT
    ): List<Float> {
        val safeBins = binCount.coerceAtLeast(1)
        if (pcmSamples.isEmpty()) return List(safeBins) { 0f }
        val rawRms = FloatArray(safeBins)
        val total = pcmSamples.size
        for (b in 0 until safeBins) {
            val startIdx = ((b.toLong() * total) / safeBins).toInt()
            val endIdx = (((b + 1L) * total) / safeBins).toInt().coerceAtLeast(startIdx + 1).coerceAtMost(total)
            var sumSq = 0.0
            var count = 0
            for (i in startIdx until endIdx) {
                val s = pcmSamples[i].toDouble()
                sumSq += s * s
                count++
            }
            rawRms[b] = if (count > 0) sqrt(sumSq / count).toFloat() else 0f
        }
        return normalizeBins(rawRms)
    }
}
