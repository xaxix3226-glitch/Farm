package com.example.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure ITU-R BS.1770 K-weighted integrated loudness (LUFS) meter on decoded PCM.
 * Supports arbitrary sample rates (16 kHz from AudioExtractor, 44.1 kHz, 48 kHz, etc.)
 * via bilinear-transform biquad coefficient calculation.
 */
object LoudnessMeter {

    const val TARGET_LUFS = -14.0f
    const val LIMITER_THRESHOLD_DBFS = -1.0f
    // 10^(-1 / 20) = 0.891250938f
    const val LIMITER_CEILING_LINEAR = 0.89125094f

    private class BiquadFilter(
        private val b0: Double,
        private val b1: Double,
        private val b2: Double,
        private val a1: Double,
        private val a2: Double
    ) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun process(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    /**
     * Stage 1: ITU-R BS.1770 high-frequency shelf (+4 dB above ~1.68 kHz).
     */
    private fun createStage1ShelfFilter(sampleRate: Int): BiquadFilter {
        // Exact 48 kHz coefficients from ITU-R BS.1770-4, or bilinear design for other sample rates
        if (sampleRate == 48000) {
            return BiquadFilter(
                b0 = 1.53512485958697,
                b1 = -2.69169618940638,
                b2 = 1.19839281085285,
                a1 = -1.69065929318241,
                a2 = 0.73248077421585
            )
        }
        val db = 3.999843853973347
        val f0 = 1681.974450955533
        val q = 0.7071752369554196
        val k = tan(PI * f0 / sampleRate.toDouble())
        val vh = 10.0.pow(db / 20.0)
        val vb = vh.pow(0.4996667741545416)
        val a0 = 1.0 + k / q + k * k
        val b0 = (vh + vb * k / q + k * k) / a0
        val b1 = 2.0 * (k * k - vh) / a0
        val b2 = (vh - vb * k / q + k * k) / a0
        val a1 = 2.0 * (k * k - 1.0) / a0
        val a2 = (1.0 - k / q + k * k) / a0
        return BiquadFilter(b0, b1, b2, a1, a2)
    }

    /**
     * Stage 2: RLB high-pass weighting curve (~38 Hz).
     */
    private fun createStage2HighPassFilter(sampleRate: Int): BiquadFilter {
        if (sampleRate == 48000) {
            return BiquadFilter(
                b0 = 1.0,
                b1 = -2.0,
                b2 = 1.0,
                a1 = -1.99004745483398,
                a2 = 0.99007225036621
            )
        }
        val f0 = 38.13547087602444
        val q = 0.5003270373238773
        val k = tan(PI * f0 / sampleRate.toDouble())
        val a0 = 1.0 + k / q + k * k
        val b0 = 1.0 / a0
        val b1 = -2.0 / a0
        val b2 = 1.0 / a0
        val a1 = 2.0 * (k * k - 1.0) / a0
        val a2 = (1.0 - k / q + k * k) / a0
        return BiquadFilter(b0, b1, b2, a1, a2)
    }

    /**
     * Measures K-weighted integrated loudness in LUFS using 400 ms gating blocks (75% overlap / 100 ms hop)
     * with BS.1770 absolute (-70 LUFS) and relative (-10 LU) gates.
     * Returns -70f for digital silence or empty input.
     */
    fun measureIntegratedLufs(samples: FloatArray, sampleRate: Int = 16000): Float {
        if (samples.isEmpty() || sampleRate <= 0) return -70f

        val shelf = createStage1ShelfFilter(sampleRate)
        val highPass = createStage2HighPassFilter(sampleRate)

        val blockSamples = (sampleRate * 0.4).toInt().coerceAtLeast(1)
        val hopSamples = (sampleRate * 0.1).toInt().coerceAtLeast(1)

        // Filter in a single pass, storing squared K-weighted energies in 100 ms hop buckets
        val numHops = ((samples.size + hopSamples - 1) / hopSamples).coerceAtLeast(1)
        val hopSums = DoubleArray(numHops)
        val hopCounts = IntArray(numHops)

        for (i in samples.indices) {
            val s = samples[i].toDouble()
            val y1 = shelf.process(s)
            val y2 = highPass.process(y1)
            val hopIdx = (i / hopSamples).coerceAtMost(numHops - 1)
            hopSums[hopIdx] += y2 * y2
            hopCounts[hopIdx]++
        }

        val hopsPerBlock = (blockSamples / hopSamples).coerceAtLeast(1)
        val blockEnergies = mutableListOf<Double>()

        if (numHops < hopsPerBlock) {
            val totalSum = hopSums.sum()
            val totalCount = hopCounts.sum().coerceAtLeast(1)
            blockEnergies.add(totalSum / totalCount)
        } else {
            for (startHop in 0..(numHops - hopsPerBlock)) {
                var sum = 0.0
                var count = 0
                for (h in startHop until (startHop + hopsPerBlock)) {
                    sum += hopSums[h]
                    count += hopCounts[h]
                }
                if (count > 0) {
                    blockEnergies.add(sum / count)
                }
            }
        }

        // Absolute gate: -70 LUFS => L = -0.691 + 10*log10(z) > -70 => z > 10^((-70 + 0.691)/10)
        val absThresholdEnergy = 10.0.pow((-70.0 + 0.691) / 10.0)
        val aboveAbs = blockEnergies.filter { it > absThresholdEnergy }
        if (aboveAbs.isEmpty()) return -70f

        val meanAbs = aboveAbs.average()
        val ungatedLufs = -0.691 + 10.0 * log10(meanAbs)

        // Relative gate: -10 LU below ungated average
        val relThresholdEnergy = 10.0.pow((ungatedLufs - 10.0 + 0.691) / 10.0)
        val aboveRel = aboveAbs.filter { it > relThresholdEnergy }
        if (aboveRel.isEmpty()) return ungatedLufs.toFloat()

        val meanRel = aboveRel.average()
        val integratedLufs = -0.691 + 10.0 * log10(meanRel)
        return integratedLufs.toFloat().coerceIn(-70f, 0f)
    }

    /**
     * Computes linear gain multiplier needed to reach [targetLufs] (-14 LUFS).
     * Returns 1.0f if input is effectively silent (<= -65 LUFS) to avoid boosting noise floor.
     */
    fun computeNormalizationGainLinear(
        integratedLufs: Float,
        targetLufs: Float = TARGET_LUFS,
        maxGainLinear: Float = 8.0f,
        minGainLinear: Float = 0.125f
    ): Float {
        if (integratedLufs <= -65.0f || integratedLufs.isNaN()) return 1.0f
        val deltaDb = targetLufs - integratedLufs
        val linear = 10.0.pow(deltaDb / 20.0).toFloat()
        return linear.coerceIn(minGainLinear, maxGainLinear)
    }
}
