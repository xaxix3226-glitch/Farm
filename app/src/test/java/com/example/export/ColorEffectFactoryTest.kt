package com.example.export

import androidx.media3.effect.RgbMatrix
import com.example.domain.model.ColorAdjustments
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorEffectFactoryTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun transformMidGrey(matrix: FloatArray): Triple<Float, Float, Float> {
        val rIn = 0.5f
        val gIn = 0.5f
        val bIn = 0.5f
        val rOut = matrix[0] * rIn + matrix[4] * gIn + matrix[8] * bIn + matrix[12]
        val gOut = matrix[1] * rIn + matrix[5] * gIn + matrix[9] * bIn + matrix[13]
        val bOut = matrix[2] * rIn + matrix[6] * gIn + matrix[10] * bIn + matrix[14]
        return Triple(rOut, gOut, bOut)
    }

    @Test
    fun defaultColorAdjustments_returnsNoEffects_andIsDefaultTrue() {
        val def = ColorAdjustments()
        assertTrue(def.isDefault)
        assertTrue(ColorEffectFactory.buildVideoEffects(def).isEmpty())
    }

    @Test
    fun temperature_negativeIsCoolerBluer_positiveIsWarmerOrange() {
        val cool = ColorAdjustments(warmth = -0.8f)
        val warm = ColorAdjustments(warmth = 0.8f)

        val coolMatrix = (ColorEffectFactory.buildVideoEffects(cool).single() as RgbMatrix).getMatrix(0L, false)
        val (cr, cg, cb) = transformMidGrey(coolMatrix)
        assertTrue("Expected cooler blue > red, got R=$cr B=$cb", cb > cr && cb > cg)

        val warmMatrix = (ColorEffectFactory.buildVideoEffects(warm).single() as RgbMatrix).getMatrix(0L, false)
        val (wr, wg, wb) = transformMidGrey(warmMatrix)
        assertTrue("Expected warmer orange R > G > B, got R=$wr G=$wg B=$wb", wr > wg && wg > wb)
    }

    @Test
    fun tint_negativeIsGreen_positiveIsMagenta() {
        val greenTint = ColorAdjustments(tint = -0.8f)
        val magentaTint = ColorAdjustments(tint = 0.8f)

        assertFalse(greenTint.isDefault)
        assertFalse(magentaTint.isDefault)

        val greenMatrix = (ColorEffectFactory.buildVideoEffects(greenTint).single() as RgbMatrix).getMatrix(0L, false)
        val (gr, gg, gb) = transformMidGrey(greenMatrix)
        assertTrue("Expected green tint G > R and G > B, got R=$gr G=$gg B=$gb", gg > gr && gg > gb)

        val magentaMatrix = (ColorEffectFactory.buildVideoEffects(magentaTint).single() as RgbMatrix).getMatrix(0L, false)
        val (mr, mg, mb) = transformMidGrey(magentaMatrix)
        assertTrue("Expected magenta tint R > G and B > G, got R=$mr G=$mg B=$mb", mr > mg && mb > mg)
    }

    @Test
    fun nonFiniteValues_sanitizeSafelyWithoutNaN() {
        val bad = ColorAdjustments(
            brightness = Float.NaN,
            contrast = Float.POSITIVE_INFINITY,
            saturation = Float.NEGATIVE_INFINITY,
            warmth = Float.NaN,
            tint = Float.NaN
        )
        assertTrue(ColorEffectFactory.buildVideoEffects(bad).isEmpty())
        val m = ColorEffectFactory.buildRgbMatrix(bad)
        assertTrue(m.all { it.isFinite() })
    }

    @Test
    fun legacyJsonWithoutTint_deserializesWithZeroTint() {
        val raw = """{"brightness":0.15,"contrast":-0.1,"saturation":0.25,"warmth":-0.3}"""
        val decoded = json.decodeFromString<ColorAdjustments>(raw)
        assertEquals(0.15f, decoded.brightness, 0.0001f)
        assertEquals(-0.1f, decoded.contrast, 0.0001f)
        assertEquals(0.25f, decoded.saturation, 0.0001f)
        assertEquals(-0.3f, decoded.warmth, 0.0001f)
        assertEquals(0f, decoded.tint, 0.0001f)
    }

    private fun transformRgb(matrix: FloatArray, rIn: Float, gIn: Float, bIn: Float): Triple<Float, Float, Float> {
        val rOut = (matrix[0] * rIn + matrix[4] * gIn + matrix[8] * bIn + matrix[12]).coerceIn(0f, 1f)
        val gOut = (matrix[1] * rIn + matrix[5] * gIn + matrix[9] * bIn + matrix[13]).coerceIn(0f, 1f)
        val bOut = (matrix[2] * rIn + matrix[6] * gIn + matrix[10] * bIn + matrix[14]).coerceIn(0f, 1f)
        return Triple(rOut, gOut, bOut)
    }

    @Test
    fun allZero_producesExactIdentityMatrix() {
        val m = ColorEffectFactory.buildRgbMatrix(ColorAdjustments())
        val expected = floatArrayOf(
            1f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f,
            0f, 0f, 1f, 0f,
            0f, 0f, 0f, 1f
        )
        for (i in 0 until 16) {
            assertEquals("Mismatch at index $i", expected[i], m[i], 0.0001f)
        }
    }

    @Test
    fun brightness_extremesAndMidpoints() {
        // -100 -> pure black even for pure white input
        val (br0, bg0, bb0) = transformRgb(ColorEffectFactory.buildRgbMatrix(ColorAdjustments(brightness = -1f)), 1f, 1f, 1f)
        assertEquals(0f, br0, 0.0001f)
        assertEquals(0f, bg0, 0.0001f)
        assertEquals(0f, bb0, 0.0001f)

        // -50 -> half dark
        val (brH, bgH, bbH) = transformRgb(ColorEffectFactory.buildRgbMatrix(ColorAdjustments(brightness = -0.5f)), 0.8f, 0.8f, 0.8f)
        assertEquals(0.3f, brH, 0.0001f)
        assertEquals(0.3f, bgH, 0.0001f)
        assertEquals(0.3f, bbH, 0.0001f)

        // +50 -> half toward white
        val (brP, bgP, bbP) = transformRgb(ColorEffectFactory.buildRgbMatrix(ColorAdjustments(brightness = 0.5f)), 0.2f, 0.2f, 0.2f)
        assertEquals(0.7f, brP, 0.0001f)
        assertEquals(0.7f, bgP, 0.0001f)
        assertEquals(0.7f, bbP, 0.0001f)

        // +100 -> pure white even for pure black input
        val (br1, bg1, bb1) = transformRgb(ColorEffectFactory.buildRgbMatrix(ColorAdjustments(brightness = 1f)), 0f, 0f, 0f)
        assertEquals(1f, br1, 0.0001f)
        assertEquals(1f, bg1, 0.0001f)
        assertEquals(1f, bb1, 0.0001f)
    }

    @Test
    fun contrast_extremesAndMidpoints() {
        // -100 -> flat mid-gray regardless of input
        val mMin = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(contrast = -1f))
        val (lr, lg, lb) = transformRgb(mMin, 0.1f, 0.2f, 0.3f)
        val (hr, hg, hb) = transformRgb(mMin, 0.9f, 0.8f, 0.7f)
        assertEquals(0.5f, lr, 0.001f)
        assertEquals(0.5f, lg, 0.001f)
        assertEquals(0.5f, lb, 0.001f)
        assertEquals(lr, hr, 0.001f)
        assertEquals(lg, hg, 0.001f)
        assertEquals(lb, hb, 0.001f)

        // +100 -> extreme near black & white
        val mMax = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(contrast = 1f))
        val (dr, dg, db) = transformRgb(mMax, 0.4f, 0.4f, 0.4f)
        val (wr, wg, wb) = transformRgb(mMax, 0.6f, 0.6f, 0.6f)
        assertEquals(0f, dr, 0.001f)
        assertEquals(0f, dg, 0.001f)
        assertEquals(0f, db, 0.001f)
        assertEquals(1f, wr, 0.001f)
        assertEquals(1f, wg, 0.001f)
        assertEquals(1f, wb, 0.001f)
    }

    @Test
    fun saturation_minus100IsGrayscale_plus100IsNeon() {
        val mGray = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(saturation = -1f))
        val (gr, gg, gb) = transformRgb(mGray, 0.9f, 0.3f, 0.1f)
        assertEquals(gr, gg, 0.0001f)
        assertEquals(gg, gb, 0.0001f)

        val (rr, rg, rb) = transformRgb(mGray, 1f, 0f, 0f)
        assertEquals(rr, rg, 0.0001f)
        assertEquals(rg, rb, 0.0001f)

        val mNeon = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(saturation = 1f))
        val (nr, _, nb) = transformRgb(mNeon, 0.7f, 0.3f, 0.3f)
        assertTrue("Expected boosted red saturation > 0.7, got $nr", nr > 0.7f)
        assertTrue("Expected reduced blue channel < 0.3, got $nb", nb < 0.3f)
    }

    @Test
    fun temperature_usesStrongerDeltas() {
        val mWarm = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(warmth = 1f))
        assertEquals(1.50f, mWarm[0], 0.0001f)
        assertEquals(1.05f, mWarm[5], 0.0001f)
        assertEquals(0.50f, mWarm[10], 0.0001f)

        val mCool = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(warmth = -1f))
        assertEquals(0.50f, mCool[0], 0.0001f)
        assertEquals(0.95f, mCool[5], 0.0001f)
        assertEquals(1.50f, mCool[10], 0.0001f)
    }

    @Test
    fun tint_usesStrongerDeltas() {
        val mMagenta = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(tint = 1f))
        assertEquals(1.15f, mMagenta[0], 0.0001f)
        assertEquals(0.60f, mMagenta[5], 0.0001f)
        assertEquals(1.15f, mMagenta[10], 0.0001f)

        val mGreen = ColorEffectFactory.buildRgbMatrix(ColorAdjustments(tint = -1f))
        assertEquals(0.85f, mGreen[0], 0.0001f)
        assertEquals(1.40f, mGreen[5], 0.0001f)
        assertEquals(0.85f, mGreen[10], 0.0001f)
    }

    @Test
    fun androidColorMatrixTranspose_matchesColumnMajorRgbMatrix() {
        val adj = ColorAdjustments(
            brightness = 0.15f,
            contrast = 0.25f,
            saturation = -0.35f,
            warmth = 0.6f,
            tint = -0.4f
        )
        val m = ColorEffectFactory.buildRgbMatrix(adj)
        val cm20 = floatArrayOf(
            m[0], m[4], m[8],  0f, m[12] * 255f,
            m[1], m[5], m[9],  0f, m[13] * 255f,
            m[2], m[6], m[10], 0f, m[14] * 255f,
            0f,   0f,   0f,    1f, 0f
        )
        val rIn = 0.6f
        val gIn = 0.35f
        val bIn = 0.8f
        val (er, eg, eb) = transformRgb(m, rIn, gIn, bIn)
        val ar = ((cm20[0] * rIn * 255f + cm20[1] * gIn * 255f + cm20[2] * bIn * 255f + cm20[4]) / 255f).coerceIn(0f, 1f)
        val ag = ((cm20[5] * rIn * 255f + cm20[6] * gIn * 255f + cm20[7] * bIn * 255f + cm20[9]) / 255f).coerceIn(0f, 1f)
        val ab = ((cm20[10] * rIn * 255f + cm20[11] * gIn * 255f + cm20[12] * bIn * 255f + cm20[14]) / 255f).coerceIn(0f, 1f)
        assertEquals(er, ar, 0.0001f)
        assertEquals(eg, ag, 0.0001f)
        assertEquals(eb, ab, 0.0001f)
    }
}
