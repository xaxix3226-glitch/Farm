package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class ZoomMode {
    OFF,
    AUTO
}

@Serializable
enum class ZoomIntensity(val label: String, val minIntervalMs: Long) {
    FEW("Few", 6000L),
    NORMAL("Normal", 3500L),
    LOTS("Lots", 2000L)
}

@Serializable
enum class ZoomOutputOption(val label: String) {
    ZOOMED("Zoomed"),
    PLAIN("Plain"),
    BOTH("Both")
}

@Serializable
enum class ZoomType(val label: String) {
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    SLOW_PUSH("Slow Push"),
    PUNCH("Punch"),
    PULL_BACK("Pull Back")
}

@Serializable
data class ZoomMoment(
    val id: String,
    val startMs: Long,
    val durationMs: Long,
    val type: ZoomType,
    val fromScale: Float = 1.0f,
    val toScale: Float = 1.25f,
    val holdMs: Long = 0L,
    val returnToStart: Boolean = false,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f,
    val auto: Boolean = true,
    val enabled: Boolean = true
) {
    val isZoomIn: Boolean get() = toScale >= fromScale
    val returnDurationMs: Long get() = if (returnToStart) durationMs.coerceAtMost(500L).coerceAtLeast(200L) else 0L
    val endMs: Long get() = startMs + durationMs + holdMs + returnDurationMs
    val endScale: Float get() = if (returnToStart) fromScale else toScale
}

@Serializable
data class ZoomSettings(
    val mode: ZoomMode = ZoomMode.AUTO,
    val intensity: ZoomIntensity = ZoomIntensity.NORMAL,
    val output: ZoomOutputOption = ZoomOutputOption.ZOOMED,
    val textCardsEnabled: Boolean = false, // Cards ALWAYS default to OFF in wizard
    val textCardsPace: String = "Normal" // "Few", "Normal", "Lots"
)

data class ZoomState(
    val scale: Float = 1.0f,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.5f
)
