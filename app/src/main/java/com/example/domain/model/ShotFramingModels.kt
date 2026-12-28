package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * Manual 9:16 crop window over the full source frame.
 * [centerX] and [centerY] are normalized to the full source dimensions (0..1).
 * [zoom] >= 1.0f where 1.0f is the largest 9:16 window that fits inside the source frame.
 */
@Serializable
data class ShotCrop(
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val zoom: Float = 1.0f
) {
    val isDefault: Boolean
        get() = kotlin.math.abs(centerX - 0.5f) <= 0.002f &&
            kotlin.math.abs(centerY - 0.5f) <= 0.002f &&
            kotlin.math.abs(zoom - 1.0f) <= 0.002f
}

/**
 * Additional crop window position inside a shot.
 * [timeMs] is clip-relative source milliseconds inside `[shot.startMs, shot.endMs]`.
 * Zoom stays constant across all move points of the shot.
 */
@Serializable
data class CropMovePoint(
    val id: String = java.util.UUID.randomUUID().toString(),
    val timeMs: Long,
    val centerX: Float,
    val centerY: Float
)

@Serializable
enum class ShotSplitMode(val label: String) {
    OFF("Off"),
    TOP_BOTTOM("Top and bottom"),
    SIDE_BY_SIDE("Side by side")
}

@Serializable
enum class SplitSecondSourceMode(val label: String) {
    SAME_MOMENT("Same moment"),
    ANOTHER_MOMENT("Another moment")
}

/**
 * Independent framing for one half of a Split layout shot.
 * [zoom] >= 1.0f relative to cover fit inside that half.
 * [centerX] and [centerY] are normalized source coordinates (0..1).
 */
@Serializable
data class SplitHalfFraming(
    val centerX: Float = 0.5f,
    val centerY: Float = 0.5f,
    val zoom: Float = 1.0f
) {
    val isDefault: Boolean
        get() = kotlin.math.abs(centerX - 0.5f) <= 0.002f &&
            kotlin.math.abs(centerY - 0.5f) <= 0.002f &&
            kotlin.math.abs(zoom - 1.0f) <= 0.002f
}

/**
 * Per-shot Split screen configuration.
 * Audio always comes exclusively from the main clip; the second half plays muted.
 */
@Serializable
data class ShotSplitConfig(
    val mode: ShotSplitMode = ShotSplitMode.OFF,
    val halfA: SplitHalfFraming = SplitHalfFraming(),
    val halfB: SplitHalfFraming = SplitHalfFraming(),
    val swapped: Boolean = false,
    val secondSourceMode: SplitSecondSourceMode = SplitSecondSourceMode.SAME_MOMENT,
    val secondStartMs: Long = 0L,
    val dividerPx: Int = 2
) {
    val isEnabled: Boolean get() = mode != ShotSplitMode.OFF
}

/**
 * A single shot within a clip, defined in clip-relative source milliseconds `[startMs, endMs]`.
 * Storing boundaries in source-relative time ensures trims and pause cuts stay locked to real camera cuts.
 */
@Serializable
data class FramingShot(
    val id: String = java.util.UUID.randomUUID().toString(),
    val startMs: Long,
    val endMs: Long,
    val crop: ShotCrop = ShotCrop(),
    val movePoints: List<CropMovePoint> = emptyList(),
    val split: ShotSplitConfig? = null,
    val isManualCut: Boolean = false
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}

/**
 * Per-clip manual framing plan holding camera-cut / manual shots, crops, move points, and splits.
 */
@Serializable
data class ShotFramingPlan(
    val shots: List<FramingShot> = emptyList(),
    val cutDetectionRan: Boolean = false,
    val cutDetectionError: String? = null
)
