package com.example.domain.zoom

import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomState
import kotlin.math.pow

/**
 * Pure shared math functions for Zoom in Clip Farm.
 * Used identically by the live preview, the Review strip, and the hardware export.
 * Every zoom move uses ease-in-out S-curve with log-space scale interpolation.
 * Continuous speed with no visible jerks at boundaries.
 */
object ZoomMath {

    /**
     * Smooth ease-in-out S-curve with zero speed at the start and end of each move (easeInOutCubic).
     * No linear motion, SNAP, or hard overshoots anywhere.
     */
    fun easeInOut(t: Float): Float {
        val clampedT = t.coerceIn(0f, 1f)
        return if (clampedT < 0.5f) {
            4f * clampedT * clampedT * clampedT
        } else {
            1f - (-2f * clampedT + 2f).pow(3) / 2f
        }
    }

    /**
     * Scale interpolation in log space:
     * scale = fromScale * (toScale / fromScale) ^ easedT
     * Ensures constant perceptual zoom speed.
     */
    fun interpolateScale(fromScale: Float, toScale: Float, easedT: Float): Float {
        val start = fromScale.coerceAtLeast(0.1f)
        val end = toScale.coerceAtLeast(0.1f)
        if (start == end) return start
        val ratio = (end / start).toDouble()
        return (start.toDouble() * ratio.pow(easedT.toDouble())).toFloat()
    }

    /**
     * Clamps focus coordinates so that the visible viewport [focus - 0.5/scale, focus + 0.5/scale]
     * always stays inside the frame [0.0 .. 1.0]. Zero black edges.
     */
    fun clampFocus(focusX: Float, focusY: Float, scale: Float): Pair<Float, Float> {
        if (scale <= 1.0f) {
            return Pair(0.5f, 0.5f)
        }
        val halfW = 0.5f / scale
        val halfH = 0.5f / scale

        val clampedX = focusX.coerceIn(halfW, (1.0f - halfW).coerceAtLeast(halfW))
        val clampedY = focusY.coerceIn(halfH, (1.0f - halfH).coerceAtLeast(halfH))

        return Pair(clampedX, clampedY)
    }

    /**
     * Recomputes neighbors so that moments never overlap, and the scale at the start of a moment
     * always equals the scale at the end of the previous one, ensuring continuous motion everywhere.
     */
    fun relinkMoments(moments: List<ZoomMoment>): List<ZoomMoment> {
        if (moments.isEmpty()) return emptyList()

        val sorted = moments.sortedBy { it.startMs }
        val relinked = mutableListOf<ZoomMoment>()

        var currentScale = 1.0f
        var prevEndMs = 0L

        for (moment in sorted) {
            // Push forward if overlapping with previous moment
            val safeStartMs = if (moment.startMs < prevEndMs) prevEndMs else moment.startMs
            val isZoomOutType = moment.type == com.example.domain.model.ZoomType.ZOOM_OUT ||
                moment.type == com.example.domain.model.ZoomType.PULL_BACK
            val fromScale = if (isZoomOutType && currentScale <= 1.01f && moment.fromScale > 1.01f) {
                moment.fromScale.coerceAtLeast(1.12f)
            } else {
                currentScale
            }
            val toScale = moment.toScale

            // End scale of this moment: if returnToStart, returns back to fromScale; otherwise stays at toScale
            val endScale = if (moment.returnToStart) fromScale else toScale

            val updatedMoment = moment.copy(
                startMs = safeStartMs,
                fromScale = fromScale,
                toScale = toScale
            )
            relinked.add(updatedMoment)

            currentScale = endScale
            prevEndMs = updatedMoment.endMs
        }

        return relinked
    }

    /**
     * ONE pure function that calculates the ZoomState at a given timestamp relative to clip start.
     * Evaluated identically by preview, Review strip, and export renderer.
     */
    fun zoomStateAt(
        moments: List<ZoomMoment>,
        timeMs: Long
    ): ZoomState {
        val enabledMoments = moments.filter { it.enabled }.sortedBy { it.startMs }
        if (enabledMoments.isEmpty()) {
            return ZoomState(scale = 1.0f, focusX = 0.5f, focusY = 0.5f)
        }

        // Check if time is before the first moment
        if (timeMs < enabledMoments.first().startMs) {
            return ZoomState(scale = 1.0f, focusX = 0.5f, focusY = 0.5f)
        }

        // Check if time falls inside an active moment
        val activeMoment = enabledMoments.firstOrNull { timeMs >= it.startMs && timeMs <= it.endMs }
        if (activeMoment != null) {
            val t = (timeMs - activeMoment.startMs).coerceAtLeast(0L)
            val moveDuration = activeMoment.durationMs.coerceAtLeast(1L)
            val holdDuration = activeMoment.holdMs.coerceAtLeast(0L)

            val rawScale = when {
                // Phase 1: Ease in/out move from fromScale to toScale
                t < moveDuration -> {
                    val progress = t.toFloat() / moveDuration.toFloat()
                    val easedT = easeInOut(progress)
                    interpolateScale(activeMoment.fromScale, activeMoment.toScale, easedT)
                }

                // Phase 2: Hold at toScale
                t < (moveDuration + holdDuration) -> {
                    activeMoment.toScale
                }

                // Phase 3: Ease back to fromScale if returnToStart
                activeMoment.returnToStart -> {
                    val returnDuration = activeMoment.returnDurationMs.coerceAtLeast(1L)
                    val outElapsed = (t - (moveDuration + holdDuration)).coerceAtLeast(0L)
                    val progress = (outElapsed.toFloat() / returnDuration.toFloat()).coerceIn(0f, 1f)
                    val easedT = easeInOut(progress)
                    interpolateScale(activeMoment.toScale, activeMoment.fromScale, easedT)
                }

                // Otherwise remain at toScale
                else -> {
                    activeMoment.toScale
                }
            }

            val clampedScale = rawScale.coerceIn(1.0f, 4.0f)
            val (safeX, safeY) = clampFocus(activeMoment.focusX, activeMoment.focusY, clampedScale)
            return ZoomState(scale = clampedScale, focusX = safeX, focusY = safeY)
        }

        // Time is between moments or after the last moment: find the most recent preceding moment
        val prevMoment = enabledMoments.lastOrNull { it.endMs <= timeMs }
        if (prevMoment != null) {
            val scale = if (prevMoment.returnToStart) prevMoment.fromScale else prevMoment.toScale
            val clampedScale = scale.coerceIn(1.0f, 4.0f)
            val (safeX, safeY) = clampFocus(prevMoment.focusX, prevMoment.focusY, clampedScale)
            return ZoomState(scale = clampedScale, focusX = safeX, focusY = safeY)
        }

        return ZoomState(scale = 1.0f, focusX = 0.5f, focusY = 0.5f)
    }
}
