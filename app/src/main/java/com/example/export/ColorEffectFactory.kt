package com.example.export

import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import com.example.domain.model.ColorAdjustments
import kotlin.math.abs

@OptIn(UnstableApi::class)
class CombinedColorRgbMatrix(
    private val matrix: FloatArray
) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray = matrix
}

@OptIn(UnstableApi::class)
object ColorEffectFactory {
    private const val EPSILON = 0.001f
    private const val WARMTH_SCALE_DELTA = 0.35f

    fun buildVideoEffects(color: ColorAdjustments): List<Effect> {
        val b = color.brightness.coerceIn(-1f, 1f)
        val c = color.contrast.coerceIn(-1f, 1f)
        val s = color.saturation.coerceIn(-1f, 1f)
        val w = color.warmth.coerceIn(-1f, 1f)

        if (abs(b) < EPSILON && abs(c) < EPSILON && abs(s) < EPSILON && abs(w) < EPSILON) {
            return emptyList()
        }

        return listOf(CombinedColorRgbMatrix(buildRgbMatrix(color)))
    }

    fun buildRgbMatrix(color: ColorAdjustments): FloatArray {
        val b = color.brightness.coerceIn(-1f, 1f)
        val c = color.contrast.coerceIn(-1f, 1f)
        val s = color.saturation.coerceIn(-1f, 1f)
        val w = color.warmth.coerceIn(-1f, 1f)

        var m = identityMatrix()

        if (abs(b) >= EPSILON) {
            val mb = identityMatrix()
            mb[12] = b
            mb[13] = b
            mb[14] = b
            m = multiplyMatrices(mb, m)
        }

        if (abs(c) >= EPSILON) {
            val scale = (1f + c) / (1.0001f - c)
            val offset = 0.5f * (1f - scale)
            val mc = identityMatrix()
            mc[0] = scale
            mc[5] = scale
            mc[10] = scale
            mc[12] = offset
            mc[13] = offset
            mc[14] = offset
            m = multiplyMatrices(mc, m)
        }

        if (abs(s) >= EPSILON) {
            val sat = (1f + s).coerceAtLeast(0f)
            val inv = 1f - sat
            val lr = 0.2126f * inv
            val lg = 0.7152f * inv
            val lb = 0.0722f * inv
            val ms = floatArrayOf(
                lr + sat, lr, lr, 0f,
                lg, lg + sat, lg, 0f,
                lb, lb, lb + sat, 0f,
                0f, 0f, 0f, 1f
            )
            m = multiplyMatrices(ms, m)
        }

        if (abs(w) >= EPSILON) {
            val redScale = (1f + w * WARMTH_SCALE_DELTA).coerceAtLeast(0.1f)
            val blueScale = (1f - w * WARMTH_SCALE_DELTA).coerceAtLeast(0.1f)
            val mw = identityMatrix()
            mw[0] = redScale
            mw[10] = blueScale
            m = multiplyMatrices(mw, m)
        }

        return m
    }

    private fun identityMatrix(): FloatArray = floatArrayOf(
        1f, 0f, 0f, 0f,
        0f, 1f, 0f, 0f,
        0f, 0f, 1f, 0f,
        0f, 0f, 0f, 1f
    )

    private fun multiplyMatrices(lhs: FloatArray, rhs: FloatArray): FloatArray {
        val out = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += lhs[k * 4 + row] * rhs[col * 4 + k]
                }
                out[col * 4 + row] = sum
            }
        }
        return out
    }
}
