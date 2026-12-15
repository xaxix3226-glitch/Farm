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
}
