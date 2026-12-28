package com.example.domain.layout

import com.example.domain.model.CropMovePoint
import com.example.domain.model.FramingShot
import com.example.domain.model.NormRect
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.ShotCrop
import com.example.domain.model.ShotFramingPlan
import com.example.domain.model.ShotSplitConfig
import com.example.domain.model.ShotSplitMode
import com.example.domain.model.SplitHalfFraming
import com.example.domain.model.SplitSecondSourceMode
import com.example.domain.transcription.PauseDetector
import java.util.UUID
import kotlin.math.abs

/**
 * Pure geometry and timeline interpolation helpers shared between preview and export
 * for manual per-shot 9:16 crop windows, glide move points, and per-shot split layouts.
 */
object ShotFramingMath {

    const val CROP_WINDOW_ASPECT = 9f / 16f
    const val MIN_ZOOM = 1.0f
    const val MAX_ZOOM = 8.0f
    const val MIN_SHOT_DURATION_MS = 250L
    const val MOVE_POINT_SNAP_MS = 250L

    /**
     * Normalized width and height (relative to source frame `0..1`) of a crop window with
     * [targetAspect] at [zoom] (>= 1.0f, where 1.0f is the largest rectangle fitting inside source).
     */
    fun cropWindowNormalizedSize(
        zoom: Float,
        srcW: Int,
        srcH: Int,
        targetAspect: Float = CROP_WINDOW_ASPECT
    ): Pair<Float, Float> {
        val safeSrcW = srcW.coerceAtLeast(1).toFloat()
        val safeSrcH = srcH.coerceAtLeast(1).toFloat()
        val safeTarget = targetAspect.coerceAtLeast(0.05f)
        val safeZoom = if (zoom.isFinite()) zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM
        val srcAspect = safeSrcW / safeSrcH

        val baseNormW: Float
        val baseNormH: Float
        if (srcAspect >= safeTarget) {
            baseNormH = 1.0f
            baseNormW = (safeTarget / srcAspect).coerceIn(0.02f, 1.0f)
        } else {
            baseNormW = 1.0f
            baseNormH = (srcAspect / safeTarget).coerceIn(0.02f, 1.0f)
        }

        val winW = (baseNormW / safeZoom).coerceIn(0.02f, 1.0f)
        val winH = (baseNormH / safeZoom).coerceIn(0.02f, 1.0f)
        return winW to winH
    }

    /**
     * Clamps a crop window center so the entire rectangle stays strictly inside `[0..1, 0..1]`.
     */
    fun clampCropCenter(
        centerX: Float,
        centerY: Float,
        zoom: Float,
        srcW: Int,
        srcH: Int,
        targetAspect: Float = CROP_WINDOW_ASPECT
    ): Pair<Float, Float> {
        val (winW, winH) = cropWindowNormalizedSize(zoom, srcW, srcH, targetAspect)
        val halfW = winW * 0.5f
        val halfH = winH * 0.5f
        val safeX = if (centerX.isFinite()) centerX else 0.5f
        val safeY = if (centerY.isFinite()) centerY else 0.5f
        val clampedX = safeX.coerceIn(halfW, (1f - halfW).coerceAtLeast(halfW))
        val clampedY = safeY.coerceIn(halfH, (1f - halfH).coerceAtLeast(halfH))
        return clampedX to clampedY
    }

    /**
     * Computes the exact normalized source rectangle `(0..1)` for [crop] inside `(srcW, srcH)`.
     */
    fun computeCropWindowRect(
        crop: ShotCrop,
        srcW: Int,
        srcH: Int,
        targetAspect: Float = CROP_WINDOW_ASPECT
    ): NormRect {
        val safeZoom = if (crop.zoom.isFinite()) crop.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM
        val (winW, winH) = cropWindowNormalizedSize(safeZoom, srcW, srcH, targetAspect)
        val (cx, cy) = clampCropCenter(crop.centerX, crop.centerY, safeZoom, srcW, srcH, targetAspect)
        val left = (cx - winW * 0.5f).coerceIn(0f, (1f - winW).coerceAtLeast(0f))
        val top = (cy - winH * 0.5f).coerceIn(0f, (1f - winH).coerceAtLeast(0f))
        return NormRect(
            left = left,
            top = top,
            right = (left + winW).coerceAtMost(1f),
            bottom = (top + winH).coerceAtMost(1f)
        )
    }

    /**
     * Computes the normalized source rectangle `(0..1)` for one split half (`halfDstAspect = halfW/halfH`).
     */
    fun computeSplitHalfSourceRect(
        framing: SplitHalfFraming,
        srcW: Int,
        srcH: Int,
        halfDstAspect: Float
    ): NormRect {
        return computeCropWindowRect(
            crop = ShotCrop(framing.centerX, framing.centerY, framing.zoom),
            srcW = srcW,
            srcH = srcH,
            targetAspect = halfDstAspect
        )
    }

    /**
     * Destination normalized rects `(0..1)` for slot 1 (top/left), slot 2 (bottom/right), and divider.
     */
    fun computeSplitDstRects(
        mode: ShotSplitMode,
        dstW: Int,
        dstH: Int,
        dividerPx: Int = 2
    ): Triple<NormRect, NormRect, NormRect?> {
        val safeW = dstW.coerceAtLeast(1).toFloat()
        val safeH = dstH.coerceAtLeast(1).toFloat()
        val div = dividerPx.coerceIn(0, 12).toFloat()
        return when (mode) {
            ShotSplitMode.SIDE_BY_SIDE -> {
                val divNormW = (div / safeW).coerceIn(0f, 0.05f)
                val halfW = ((1f - divNormW) * 0.5f).coerceAtLeast(0.05f)
                val slot1 = NormRect(0f, 0f, halfW, 1f)
                val divider = if (div > 0f) NormRect(halfW, 0f, halfW + divNormW, 1f) else null
                val slot2 = NormRect(halfW + divNormW, 0f, 1f, 1f)
                Triple(slot1, slot2, divider)
            }
            ShotSplitMode.TOP_BOTTOM, ShotSplitMode.OFF -> {
                val divNormH = (div / safeH).coerceIn(0f, 0.05f)
                val halfH = ((1f - divNormH) * 0.5f).coerceAtLeast(0.05f)
                val slot1 = NormRect(0f, 0f, 1f, halfH)
                val divider = if (div > 0f) NormRect(0f, halfH, 1f, halfH + divNormH) else null
                val slot2 = NormRect(0f, halfH + divNormH, 1f, 1f)
                Triple(slot1, slot2, divider)
            }
        }
    }

    /**
     * Ensures shot framing stays clean and clamped to `[0, clipDurationMs]`.
     */
    fun resolvePlanForClip(
        plan: ShotFramingPlan?,
        clipDurationMs: Long
    ): List<FramingShot> {
        val safeDur = clipDurationMs.coerceAtLeast(100L)
        val raw = plan?.shots.orEmpty()
            .mapNotNull { shot ->
                val s = shot.startMs.coerceIn(0L, safeDur)
                val e = shot.endMs.coerceIn(s, safeDur)
                if (e - s >= 20L) {
                    val cleanPoints = shot.movePoints
                        .filter { it.timeMs in s..e }
                        .sortedBy { it.timeMs }
                    shot.copy(startMs = s, endMs = e, movePoints = cleanPoints)
                } else {
                    null
                }
            }
            .sortedBy { it.startMs }

        if (raw.isEmpty()) {
            return listOf(FramingShot(id = "shot_0", startMs = 0L, endMs = safeDur))
        }

        // Guarantee contiguous coverage of [0, safeDur]
        val out = mutableListOf<FramingShot>()
        for (idx in raw.indices) {
            val s = if (idx == 0) 0L else out.last().endMs
            val e = if (idx == raw.lastIndex) safeDur else raw[idx].endMs.coerceIn(s, safeDur)
            if (e > s) {
                val cur = raw[idx]
                val cleanPts = cur.movePoints.filter { it.timeMs in s..e }.sortedBy { it.timeMs }
                out.add(cur.copy(startMs = s, endMs = e, movePoints = cleanPts))
            }
        }
        return if (out.isEmpty()) listOf(FramingShot(id = "shot_0", startMs = 0L, endMs = safeDur)) else out
    }

    /**
     * Returns true when [plan] has at least one active custom crop, move point, or enabled split.
     */
    fun isShotFramingActive(plan: ShotFramingPlan?): Boolean {
        if (plan == null || plan.shots.isEmpty()) return false
        return plan.shots.any { shot ->
            !shot.crop.isDefault || shot.movePoints.isNotEmpty() || (shot.split?.isEnabled == true)
        }
    }

    /**
     * Returns true when any shot in [plan] has an enabled split layout.
     */
    fun hasAnyEnabledSplit(plan: ShotFramingPlan?): Boolean {
        if (plan == null) return false
        return plan.shots.any { it.split?.isEnabled == true }
    }

    /**
     * Returns the shot covering [sourceRelMs] (clip-relative source ms).
     */
    fun activeShotAt(
        plan: ShotFramingPlan?,
        sourceRelMs: Long,
        clipDurationMs: Long
    ): FramingShot {
        val shots = resolvePlanForClip(plan, clipDurationMs)
        val clamped = sourceRelMs.coerceIn(0L, clipDurationMs.coerceAtLeast(100L))
        return shots.firstOrNull { clamped >= it.startMs && clamped < it.endMs } ?: shots.last()
    }

    /**
     * Smoothly interpolates crop center position across a shot's start position and [movePoints].
     * Zoom is strictly unchanged across the entire shot!
     */
    fun resolveInterpolatedCrop(
        shot: FramingShot,
        sourceRelMs: Long
    ): ShotCrop {
        val zoom = if (shot.crop.zoom.isFinite()) shot.crop.zoom.coerceIn(MIN_ZOOM, MAX_ZOOM) else MIN_ZOOM
        val points = shot.movePoints.sortedBy { it.timeMs }
        if (points.isEmpty()) {
            return shot.crop.copy(zoom = zoom)
        }

        // Build ordered keyframes starting from shot.startMs with shot.crop center
        val keyframes = mutableListOf<Triple<Long, Float, Float>>()
        val hasStartPoint = points.first().timeMs <= shot.startMs + 20L
        if (!hasStartPoint) {
            keyframes.add(Triple(shot.startMs, shot.crop.centerX, shot.crop.centerY))
        }
        for (pt in points) {
            keyframes.add(Triple(pt.timeMs.coerceIn(shot.startMs, shot.endMs), pt.centerX, pt.centerY))
        }

        val tMs = sourceRelMs.coerceIn(shot.startMs, shot.endMs)
        val first = keyframes.first()
        if (tMs <= first.first) {
            return ShotCrop(centerX = first.second, centerY = first.third, zoom = zoom)
        }
        val last = keyframes.last()
        if (tMs >= last.first) {
            return ShotCrop(centerX = last.second, centerY = last.third, zoom = zoom)
        }

        for (i in 0 until keyframes.lastIndex) {
            val a = keyframes[i]
            val b = keyframes[i + 1]
            if (tMs in a.first..b.first) {
                val span = (b.first - a.first).coerceAtLeast(1L).toFloat()
                val rawT = ((tMs - a.first).toFloat() / span).coerceIn(0f, 1f)
                // Smoothstep glide: monotonic, exact midpoint at 0.5, gentle ease in/out
                val smoothT = rawT * rawT * (3f - 2f * rawT)
                return ShotCrop(
                    centerX = a.second + (b.second - a.second) * smoothT,
                    centerY = a.third + (b.third - a.third) * smoothT,
                    zoom = zoom
                )
            }
        }
        return shot.crop.copy(zoom = zoom)
    }

    /**
     * Exact absolute source timestamp (ms) for the second half of a Split shot at [sourceRelMs].
     * Accounts for trims (`clipStartMs`) and `pauseCuts` identically across preview and export.
     */
    fun computeSecondaryTimestampMs(
        clipStartMs: Long,
        shot: FramingShot,
        split: ShotSplitConfig,
        sourceRelMs: Long,
        pauseCuts: List<PauseCutEdit>,
        sourceDurationMs: Long
    ): Long {
        val safeMax = sourceDurationMs.coerceAtLeast(clipStartMs + shot.endMs).coerceAtLeast(1L)
        return when (split.secondSourceMode) {
            SplitSecondSourceMode.SAME_MOMENT -> (clipStartMs + sourceRelMs).coerceIn(0L, safeMax)
            SplitSecondSourceMode.ANOTHER_MOMENT -> {
                val shotEditedStart = PauseDetector.sourceRelToEditedMs(shot.startMs, pauseCuts)
                val curEdited = PauseDetector.sourceRelToEditedMs(sourceRelMs, pauseCuts)
                val elapsedEdited = (curEdited - shotEditedStart).coerceAtLeast(0L)
                (split.secondStartMs.coerceAtLeast(0L) + elapsedEdited).coerceIn(0L, safeMax)
            }
        }
    }

    /**
     * Splits the active shot at [sourceRelMs], creating a new shot that starts with the previous shot's crop.
     */
    fun splitShotAt(
        existingPlan: ShotFramingPlan?,
        sourceRelMs: Long,
        clipDurationMs: Long
    ): ShotFramingPlan {
        val safeDur = clipDurationMs.coerceAtLeast(MIN_SHOT_DURATION_MS * 2)
        val shots = resolvePlanForClip(existingPlan, safeDur).toMutableList()
        val cutMs = sourceRelMs.coerceIn(0L, safeDur)
        val idx = shots.indexOfFirst { cutMs >= it.startMs && cutMs < it.endMs }.takeIf { it >= 0 } ?: shots.lastIndex
        val target = shots[idx]

        // Avoid creating tiny unusable slices
        if (cutMs - target.startMs < MIN_SHOT_DURATION_MS || target.endMs - cutMs < MIN_SHOT_DURATION_MS) {
            return ShotFramingPlan(
                shots = shots,
                cutDetectionRan = existingPlan?.cutDetectionRan ?: false,
                cutDetectionError = "Move the playhead at least 0.3s away from the shot edge to add a new crop."
            )
        }

        val leftPts = target.movePoints.filter { it.timeMs < cutMs }
        val rightPts = target.movePoints.filter { it.timeMs >= cutMs }
        val inheritedCrop = resolveInterpolatedCrop(target, cutMs)

        val leftShot = target.copy(endMs = cutMs, movePoints = leftPts)
        val rightShot = FramingShot(
            id = "shot_${UUID.randomUUID().toString().take(8)}",
            startMs = cutMs,
            endMs = target.endMs,
            crop = inheritedCrop,
            movePoints = rightPts,
            split = null,
            isManualCut = true
        )
        shots[idx] = leftShot
        shots.add(idx + 1, rightShot)
        return ShotFramingPlan(
            shots = shots,
            cutDetectionRan = existingPlan?.cutDetectionRan ?: false,
            cutDetectionError = null
        )
    }

    /**
     * Rebuilds shot boundaries from detected camera-cut timestamps while preserving any existing
     * manual cuts and carrying crops forward from the previous shot.
     */
    fun applyDetectedCuts(
        existingPlan: ShotFramingPlan?,
        detectedCutsMs: List<Long>,
        clipDurationMs: Long
    ): ShotFramingPlan {
        val safeDur = clipDurationMs.coerceAtLeast(100L)
        val existingShots = resolvePlanForClip(existingPlan, safeDur)
        val manualCuts = existingShots.drop(1).filter { it.isManualCut }.map { it.startMs }

        val merged = (detectedCutsMs + manualCuts)
            .filter { it in MIN_SHOT_DURATION_MS..(safeDur - MIN_SHOT_DURATION_MS) }
            .sorted()
            .fold(mutableListOf<Long>()) { acc, ts ->
                if (acc.isEmpty() || ts - acc.last() >= MIN_SHOT_DURATION_MS) {
                    acc.add(ts)
                }
                acc
            }

        val boundaries = buildList {
            add(0L)
            addAll(merged)
            add(safeDur)
        }

        val shots = mutableListOf<FramingShot>()
        var prevCrop = existingShots.firstOrNull()?.crop ?: ShotCrop()
        for (i in 0 until boundaries.lastIndex) {
            val s = boundaries[i]
            val e = boundaries[i + 1]
            val mid = (s + e) / 2L
            val existingMatch = existingShots.firstOrNull { mid >= it.startMs && mid < it.endMs }
            val isManual = manualCuts.any { abs(it - s) <= 20L }
            val crop = if (existingPlan != null && existingMatch != null && !existingMatch.crop.isDefault) {
                existingMatch.crop
            } else {
                prevCrop
            }
            val split = if (existingPlan != null && existingMatch != null && abs(existingMatch.startMs - s) <= 250L) {
                existingMatch.split
            } else {
                null
            }
            val movePts = if (existingPlan != null && existingMatch != null) {
                existingMatch.movePoints.filter { it.timeMs in s..e }
            } else {
                emptyList()
            }
            shots.add(
                FramingShot(
                    id = existingMatch?.id?.takeIf { abs(existingMatch.startMs - s) <= 250L } ?: "shot_$i",
                    startMs = s,
                    endMs = e,
                    crop = crop,
                    movePoints = movePts,
                    split = split,
                    isManualCut = isManual
                )
            )
            prevCrop = crop
        }
        return ShotFramingPlan(
            shots = shots,
            cutDetectionRan = true,
            cutDetectionError = null
        )
    }

    /**
     * Adds or updates a move point inside [shot] at [timeMs].
     */
    fun addOrUpdateMovePoint(
        shot: FramingShot,
        timeMs: Long,
        centerX: Float,
        centerY: Float,
        srcW: Int,
        srcH: Int
    ): FramingShot {
        val clampedTime = timeMs.coerceIn(shot.startMs, shot.endMs)
        val (cx, cy) = clampCropCenter(centerX, centerY, shot.crop.zoom, srcW, srcH)

        // If right at shot start, update shot base crop position directly
        if (clampedTime - shot.startMs <= MOVE_POINT_SNAP_MS) {
            return shot.copy(crop = shot.crop.copy(centerX = cx, centerY = cy))
        }

        val existingIdx = shot.movePoints.indexOfFirst { abs(it.timeMs - clampedTime) <= MOVE_POINT_SNAP_MS }
        val updatedPoints = if (existingIdx >= 0) {
            shot.movePoints.mapIndexed { idx, pt ->
                if (idx == existingIdx) pt.copy(centerX = cx, centerY = cy) else pt
            }
        } else {
            (shot.movePoints + CropMovePoint(
                id = "mp_${UUID.randomUUID().toString().take(8)}",
                timeMs = clampedTime,
                centerX = cx,
                centerY = cy
            )).sortedBy { it.timeMs }
        }
        return shot.copy(movePoints = updatedPoints)
    }

    /**
     * Returns the move point currently within snap distance of [timeMs], if any.
     */
    fun findNearbyMovePoint(shot: FramingShot, timeMs: Long): CropMovePoint? {
        return shot.movePoints.minByOrNull { abs(it.timeMs - timeMs) }
            ?.takeIf { abs(it.timeMs - timeMs) <= MOVE_POINT_SNAP_MS }
    }

    /**
     * Removes a manual cut boundary by merging shot [shotIndex] back into the previous shot.
     */
    fun removeShotBoundary(
        existingPlan: ShotFramingPlan,
        shotId: String,
        clipDurationMs: Long
    ): ShotFramingPlan {
        val shots = resolvePlanForClip(existingPlan, clipDurationMs).toMutableList()
        val idx = shots.indexOfFirst { it.id == shotId }
        if (idx <= 0) return existingPlan
        val prev = shots[idx - 1]
        val cur = shots[idx]
        shots[idx - 1] = prev.copy(endMs = cur.endMs)
        shots.removeAt(idx)
        return existingPlan.copy(shots = shots, cutDetectionError = null)
    }
}
