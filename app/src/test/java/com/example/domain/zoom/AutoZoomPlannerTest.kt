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

        assertTrue("Expected at least one planned moment", moments.isNotEmpty())
        val first = moments.first()
        // Starts 60ms before the phrase: 950 - 60 = 890
        assertEquals(890L, first.startMs)
        assertEquals(ZoomType.ZOOM_IN, first.type)
        assertTrue(first.toScale > 1.14f)
        assertTrue(first.returnToStart)
    }

    @Test
    fun testFallback_whenNoWordsProvided() {
        val moments = AutoZoomPlanner.plan(
            words = emptyList(),
            clipDurationMs = 12_000L,
            settings = ZoomSettings(mode = ZoomMode.AUTO, intensity = ZoomIntensity.NORMAL)
        )

        assertTrue("Expected fallback evenly-spaced moments", moments.isNotEmpty())
        moments.forEach { moment ->
            assertTrue(moment.startMs >= 400L)
            assertTrue(moment.endMs <= 12_000L - 500L)
        }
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
