package com.example.domain.model

import kotlinx.serialization.Serializable

/**
 * Audio loudness, gain, fade, and video fade-from/to-black settings.
 * Used both per-job (and in Recipes) and optionally overridden per-clip.
 */
@Serializable
data class AudioSettings(
    val normalizeLoudness: Boolean = true, // default ON in new recipes (-14 LUFS target, -1 dBFS limiter)
    val volumePct: Float = 100f, // 0f .. 200f
    val muted: Boolean = false,
    val fadeInSec: Float = 0f, // 0f .. 1f
    val fadeOutSec: Float = 0f, // 0f .. 1f
    val videoFadeInBlack: Boolean = false, // 0.3s fade in from black (video + audio)
    val videoFadeOutBlack: Boolean = false // 0.3s fade out to black (video + audio)
) {
    fun resolvedSummary(): String =
        "$normalizeLoudness:$volumePct:$muted:$fadeInSec:$fadeOutSec:$videoFadeInBlack:$videoFadeOutBlack"
}

@Serializable
enum class HookTitleStyle(val label: String) {
    WHITE_ON_BLACK_PILL("White pill"),
    BOLD_OUTLINE("Bold outline"),
    YELLOW_BOX("Yellow box")
}

@Serializable
sealed class HookTitleDuration {
    @Serializable
    data object WholeClip : HookTitleDuration()

    @Serializable
    data class FirstSeconds(val seconds: Int = 5) : HookTitleDuration()
}

/**
 * Top safe-zone (10%..25% frame height) hook title drawn in the shared overlay pass.
 */
@Serializable
data class HookTitle(
    val text: String = "",
    val style: HookTitleStyle = HookTitleStyle.WHITE_ON_BLACK_PILL,
    val enabled: Boolean = false,
    val durationMode: HookTitleDuration = HookTitleDuration.FirstSeconds(5),
    val positionY: Float = 0.16f // Clamped to top safe zone 0.10f .. 0.25f
)
