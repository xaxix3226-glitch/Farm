package com.example.ui.components

import kotlin.math.abs
import kotlin.math.roundToLong

enum class ActiveScrubTarget {
    START_HANDLE,
    END_HANDLE,
    CLIP_WINDOW
}

enum class CutPreviewLoopMode {
    NONE,
    PLAY_START,
    PLAY_END
}

data class MagnifierWindow(
    val windowStartMs: Long,
    val windowEndMs: Long,
    val spanMs: Long
)

/**
 * Pure shared math & timing constants for precision clip trimming, magnifier windowing,
 * audio scrub speed gating, and cut preview loops.
 */
object ClipPrecisionMath {
    const val HOLD_TO_PLAY_DELAY_MS = 300L
    const val AUDIO_SCRUB_SNIPPET_MS = 80L
    const val AUDIO_SCRUB_COOLDOWN_MS = 160L
    const val MAX_AUDIO_SCRUB_SPEED = 4.0f
    const val MAGNIFIER_WINDOW_MS = 10_000L

    const val PLAY_START_PRE_MS = 2_000L
    const val PLAY_START_POST_MS = 3_000L
    const val PLAY_END_PRE_MS = 3_000L
    const val PLAY_END_POST_MS = 2_000L

    /**
     * Computes a zoomed window of ~10 seconds (or full source if shorter) centered around [centerMs],
     * clamped inside [0, totalDurationMs].
     */
    fun computeMagnifierWindow(
        centerMs: Long,
        totalDurationMs: Long,
        targetSpanMs: Long = MAGNIFIER_WINDOW_MS
    ): MagnifierWindow {
        val safeDuration = totalDurationMs.coerceAtLeast(100L)
        val effectiveSpan = targetSpanMs.coerceAtLeast(500L).coerceAtMost(safeDuration)
        val half = effectiveSpan / 2L
        val maxStart = (safeDuration - effectiveSpan).coerceAtLeast(0L)
        val start = (centerMs - half).coerceIn(0L, maxStart)
        val end = (start + effectiveSpan).coerceAtMost(safeDuration)
        return MagnifierWindow(
            windowStartMs = start,
            windowEndMs = end,
            spanMs = (end - start).coerceAtLeast(100L)
        )
    }

    fun magnifierXToMs(xFraction: Float, window: MagnifierWindow): Long {
        val f = xFraction.coerceIn(0f, 1f)
        return (window.windowStartMs + (f * window.spanMs.toDouble()).roundToLong())
            .coerceIn(window.windowStartMs, window.windowEndMs)
    }

    fun msToMagnifierX(ms: Long, window: MagnifierWindow): Float {
        if (window.spanMs <= 0L) return 0f
        return ((ms - window.windowStartMs).toFloat() / window.spanMs.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Shifts [originalStartMs]..[originalEndMs] together by [deltaMs], preserving clip duration.
     */
    fun shiftClipWindow(
        originalStartMs: Long,
        originalEndMs: Long,
        deltaMs: Long,
        totalDurationMs: Long
    ): Pair<Long, Long> {
        val safeDuration = totalDurationMs.coerceAtLeast(100L)
        val clipLength = (originalEndMs - originalStartMs).coerceIn(100L, safeDuration)
        val maxStart = (safeDuration - clipLength).coerceAtLeast(0L)
        val newStart = (originalStartMs + deltaMs).coerceIn(0L, maxStart)
        return newStart to (newStart + clipLength)
    }

    /**
     * Play around start: 2 seconds before and 3 seconds after [startMs].
     */
    fun playAroundStartBounds(startMs: Long, totalDurationMs: Long): Pair<Long, Long> {
        val safeDuration = totalDurationMs.coerceAtLeast(100L)
        val loopStart = (startMs - PLAY_START_PRE_MS).coerceIn(0L, safeDuration)
        val loopEnd = (startMs + PLAY_START_POST_MS).coerceIn((loopStart + 200L).coerceAtMost(safeDuration), safeDuration)
        return loopStart to loopEnd
    }

    /**
     * Play around end: 3 seconds before and 2 seconds after [endMs].
     */
    fun playAroundEndBounds(endMs: Long, totalDurationMs: Long): Pair<Long, Long> {
        val safeDuration = totalDurationMs.coerceAtLeast(100L)
        val loopStart = (endMs - PLAY_END_PRE_MS).coerceIn(0L, safeDuration)
        val loopEnd = (endMs + PLAY_END_POST_MS).coerceIn((loopStart + 200L).coerceAtMost(safeDuration), safeDuration)
        return loopStart to loopEnd
    }

    /**
     * Returns true when dragging slowly enough to play an ~80ms audio scrub snippet.
     */
    fun shouldTriggerAudioScrub(
        enabled: Boolean,
        deltaMediaMs: Long,
        deltaWallMs: Long,
        timeSinceLastSnippetMs: Long
    ): Boolean {
        if (!enabled) return false
        val absMedia = abs(deltaMediaMs)
        if (absMedia <= 0L) return false
        if (timeSinceLastSnippetMs < AUDIO_SCRUB_COOLDOWN_MS) return false
        val wall = deltaWallMs.coerceAtLeast(8L)
        val speed = absMedia.toFloat() / wall.toFloat()
        return speed <= MAX_AUDIO_SCRUB_SPEED
    }
}
