package com.example.domain.zoom

import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoZoomPlannerTest {

    @Test
    fun testModeOff_returnsEmpty() {
        val words = listOf(
            Word("never", 1000L, 1400L),
            Word("stop", 1500L, 1900L)
        )
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 10_000L,
            settings = ZoomSettings(mode = ZoomMode.OFF)
        )
        assertTrue(moments.isEmpty())
    }

    @Test
    fun testNeverZoomInFirst400Ms() {
        val words = listOf(
            Word("never", 100L, 350L), // Emphasis word inside first 400ms
            Word("working", 500L, 900L),
            Word("free!", 1200L, 1500L)
        )
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 10_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS)
        )

        moments.forEach { moment ->
            assertTrue("Moment start ${moment.startMs} should be >= 400ms", moment.startMs >= 400L)
        }
    }

    @Test
    fun testReturnsToStartBeforeClipEnds() {
        val words = listOf(
            Word("This", 500L, 700L),
            Word("is", 750L, 900L),
            Word("crazy!", 950L, 1300L),
            Word("And", 5000L, 5300L),
            Word("never", 5400L, 5800L),
            Word("give", 5900L, 6200L),
            Word("up!", 6300L, 6800L)
        )
        val clipDurationMs = 8_000L
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = clipDurationMs,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL)
        )

        moments.forEach { moment ->
            assertTrue(
                "Moment end ${moment.endMs} should finish at least 500ms before clip ends ($clipDurationMs)",
                moment.endMs <= clipDurationMs - 500L
            )
        }
    }

    @Test
    fun testEmphasisWordTrigger_starts60MsBefore() {
        val words = listOf(
            Word("This", 500L, 700L),
            Word("is", 750L, 900L),
            Word("crazy!", 950L, 1300L) // Emphasis word at 950ms
        )
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 8_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL)
        )

        assertTrue(moments.isNotEmpty())
        val first = moments.first()
        // Starts 60ms before the phrase: 950 - 60 = 890
        assertEquals(890L, first.startMs)
        assertEquals(ZoomType.ZOOM_IN, first.type)
        assertTrue(first.toScale >= 1.25f)
        assertTrue(first.returnToStart)
    }

    @Test
    fun testNoAutomaticFallback_whenNoWordsProvided() {
        val moments = AutoZoomPlanner.plan(
            words = emptyList(),
            clipDurationMs = 12_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL)
        )

        assertTrue("Expected NO automatic zoom moments without transcript words", moments.isEmpty())
    }

    @Test
    fun testExplicitEvenlySpacedFallback_usesClipIdSeedForVariedPatterns() {
        val settings = ZoomSettings(
            mode = ZoomMode.AUTO,
            intensity = ZoomIntensity.LOTS,
            strength = com.example.domain.model.ZoomStrength.MEDIUM
        )
        val momentsClipA = AutoZoomPlanner.planFallbackMoments(
            clipDurationMs = 20_000L,
            settings = settings,
            softCapScale = 1.6f,
            clipId = "clip_alpha_001"
        )
        val momentsClipB = AutoZoomPlanner.planFallbackMoments(
            clipDurationMs = 20_000L,
            settings = settings,
            softCapScale = 1.6f,
            clipId = "clip_beta_999"
        )

        assertTrue("Expected evenly spaced moments for clip A", momentsClipA.isNotEmpty())
        assertTrue("Expected evenly spaced moments for clip B", momentsClipB.isNotEmpty())
        momentsClipA.forEach { moment ->
            assertTrue(moment.startMs >= 400L)
            assertTrue(moment.endMs <= 20_000L - 500L)
        }
        val sigA = momentsClipA.map { Triple(it.type, it.focusX, it.focusY) }
        val sigB = momentsClipB.map { Triple(it.type, it.focusX, it.focusY) }
        assertTrue("Different clip IDs should produce varied fallback patterns", sigA != sigB)
    }

    @Test
    fun testStrengthSettingAndMinimumScales() {
        val words = listOf(
            Word("crazy!", 950L, 1300L),
            Word("stop!", 4500L, 4900L),
            Word("calm", 11_500L, 11_900L)
        )
        val subtle = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 18_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL, strength = com.example.domain.model.ZoomStrength.SUBTLE),
            softCapScale = 1.6f
        )
        val medium = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 18_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL, strength = com.example.domain.model.ZoomStrength.MEDIUM),
            softCapScale = 1.6f
        )
        val strong = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 18_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL, strength = com.example.domain.model.ZoomStrength.STRONG),
            softCapScale = 1.6f
        )

        val medZoomIn = medium.first { it.type == ZoomType.ZOOM_IN }
        assertTrue("ZOOM_IN medium should reach at least 1.25x, got ${medZoomIn.toScale}", medZoomIn.toScale >= 1.25f)

        val medPunch = medium.firstOrNull { it.type == ZoomType.PUNCH }
        if (medPunch != null) {
            assertTrue("PUNCH medium should reach at least 1.30x, got ${medPunch.toScale}", medPunch.toScale >= 1.30f)
            assertTrue("PUNCH should have a visible hold/settle >= 550ms", medPunch.holdMs >= 550L)
        }

        val medSlowPush = medium.firstOrNull { it.type == ZoomType.SLOW_PUSH }
        if (medSlowPush != null) {
            assertTrue("SLOW_PUSH should reach at least 1.12x, got ${medSlowPush.toScale}", medSlowPush.toScale >= 1.12f)
        }

        assertTrue(subtle.maxOf { it.toScale } < medium.maxOf { it.toScale })
        assertTrue(strong.maxOf { it.toScale } > medium.maxOf { it.toScale })
    }

    @Test
    fun testNoSameTypeMoreThanTwiceInRow() {
        val words = (1..15).map { i ->
            Word("number $i secret!", (i * 2000L), (i * 2000L + 600L))
        }
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 35_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.LOTS)
        )

        var streak = 1
        for (i in 1 until moments.size) {
            if (moments[i].type == moments[i - 1].type) {
                streak++
                assertTrue("Streak for ${moments[i].type} was $streak, should not exceed 2", streak <= 2)
            } else {
                streak = 1
            }
        }
    }

    @Test
    fun testAlternatingFocusOffset() {
        val words = (1..6).map { i ->
            Word("crazy $i!", (i * 2500L), (i * 2500L + 500L))
        }
        val moments = AutoZoomPlanner.plan(
            words = words,
            clipDurationMs = 20_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL)
        )

        if (moments.size >= 3) {
            val focuses = moments.map { it.focusX }
            // Should see variety around 0.50 (+/- 0.03)
            assertTrue(focuses.any { it < 0.5f } && focuses.any { it > 0.5f })
        }
    }
}
