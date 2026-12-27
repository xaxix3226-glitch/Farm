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
    val videoFadeOutBlack: Boolean = false, // 0.3s fade out to black (video + audio)
    val cleanAudio: Boolean = false, // OFF by default; high-pass + adaptive background noise suppression
    val cleanAudioMode: String = "Off", // "Off", "Light", "Strong"
    val videoFadeInSec: Float = 0f, // 0f .. 2.0f
    val videoFadeOutSec: Float = 0f // 0f .. 2.0f
) {
    val effectiveVideoFadeInSec: Float
        get() = when {
            videoFadeInSec > 0f -> videoFadeInSec
            videoFadeInBlack -> 0.3f
            else -> 0f
        }

    val effectiveVideoFadeOutSec: Float
        get() = when {
            videoFadeOutSec > 0f -> videoFadeOutSec
            videoFadeOutBlack -> 0.3f
            else -> 0f
        }

    fun resolvedSummary(): String =
        "$normalizeLoudness:$volumePct:$muted:$fadeInSec:$fadeOutSec:$videoFadeInBlack:$videoFadeOutBlack:$cleanAudio:$cleanAudioMode:$effectiveVideoFadeInSec:$effectiveVideoFadeOutSec"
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

@Serializable
enum class HookPositionPreset(val label: String, val defaultY: Float) {
    TOP("Top", 0.16f),
    MIDDLE("Middle", 0.48f),
    BOTTOM("Bottom", 0.78f),
    CUSTOM("Custom", 0.16f)
}

@Serializable
enum class HookEntranceAnimation(val label: String) {
    NONE("None"),
    FADE("Fade"),
    POP("Pop"),
    SLIDE("Slide")
}

@Serializable
enum class GeminiAnalysisStatus {
    IDLE,
    ANALYZING,
    MISSING_KEY,
    READY,
    ERROR
}

@Serializable
data class SuggestedEmoji(
    val wordIndex: Int,
    val emoji: String
)

@Serializable
data class GeminiClipAnalysis(
    val status: GeminiAnalysisStatus = GeminiAnalysisStatus.IDLE,
    val hooks: List<String> = emptyList(),
    val highlightWordIndices: List<Int> = emptyList(),
    val emojis: List<SuggestedEmoji> = emptyList(),
    val errorMessage: String? = null,
    val analyzedTranscriptHash: String? = null,
    val hooksErrorMessage: String? = null,
    val retryAfterEpochMs: Long? = null,
    val postTitle: String? = null,
    val postDescription: String? = null,
    val postHashtags: List<String> = emptyList(),
    val postTextStatus: GeminiAnalysisStatus = GeminiAnalysisStatus.IDLE,
    val postTextErrorMessage: String? = null
)

/**
 * Hook Title overlay drawn in the shared preview & export pass.
 * Defaults preserve top safe-zone placement (10%..25%) when preset is TOP.
 */
@Serializable
data class HookTitle(
    val text: String = "",
    val style: HookTitleStyle = HookTitleStyle.WHITE_ON_BLACK_PILL,
    val enabled: Boolean = false,
    val durationMode: HookTitleDuration = HookTitleDuration.FirstSeconds(5),
    val positionY: Float = 0.16f,
    val positionX: Float = 0.5f,
    val positionPreset: HookPositionPreset = HookPositionPreset.TOP,
    val fontId: String? = null,
    val textColor: Long = 0xFFFFFFFFL,
    val textGradientEndColor: Long? = null,
    val highlightColor: Long = 0xFFFFD400L,
    val sizeScale: Float = 1.0f,
    val opacity: Float = 1.0f,
    val boxEnabled: Boolean = true,
    val boxColor: Long = 0xE60D0E11L,
    val boxGradientEndColor: Long? = null,
    val boxCornerRadiusDp: Float = 14f,
    val durationSec: Float? = null, // 0f..clip length custom duration override when non-null
    val startSec: Float = 0f,
    val entranceAnimation: HookEntranceAnimation = HookEntranceAnimation.FADE,
    val useCustomStyling: Boolean = false,
    val rotationDeg: Float = 0f
)

data class FlashColorOption(
    val id: String,
    val label: String,
    val argb: Long
)

val FLASH_COLOR_OPTIONS: List<FlashColorOption> = listOf(
    FlashColorOption(id = "red", label = "Red", argb = 0xFFFF2020L),
    FlashColorOption(id = "green", label = "Green", argb = 0xFF20FF50L),
    FlashColorOption(id = "white", label = "White", argb = 0xFFFFFFFFL),
    FlashColorOption(id = "black", label = "Black", argb = 0xFF000000L),
    FlashColorOption(id = "gray", label = "Gray", argb = 0xFF808080L),
    FlashColorOption(id = "pink", label = "Pink", argb = 0xFFFF4DA6L),
    FlashColorOption(id = "yellow", label = "Yellow", argb = 0xFFFFE600L),
    FlashColorOption(id = "blue", label = "Blue", argb = 0xFF2070FFL),
    FlashColorOption(id = "cyan", label = "Cyan", argb = 0xFF00E5FFL),
    FlashColorOption(id = "orange", label = "Orange", argb = 0xFFFF7A00L)
)

const val FLASH_DURATION_SEC: Float = 0.6f
const val FLASH_MIN_DURATION_SEC: Float = 0.2f
const val FLASH_MAX_DURATION_SEC: Float = 2.0f
const val FLASH_RISE_RATIO: Float = 0.133f
const val FLASH_HOLD_RATIO: Float = 0.200f
const val FLASH_FALL_RATIO: Float = 0.667f
const val FLASH_RISE_SEC: Float = 0.08f
const val FLASH_HOLD_SEC: Float = 0.12f
const val FLASH_FALL_SEC: Float = 0.40f
const val FLASH_DEFAULT_INTENSITY: Float = 0.80f
const val FLASH_MIN_INTENSITY: Float = 0.00f
const val FLASH_MAX_INTENSITY: Float = 1.00f

@Serializable
data class HookFlash(
    val id: String = java.util.UUID.randomUUID().toString(),
    val startSec: Float = 0f,
    val colorArgb: Long = 0xFFFF2020L,
    val intensity: Float = FLASH_DEFAULT_INTENSITY,
    val durationSec: Float = FLASH_DURATION_SEC,
    val soundId: String? = null,
    val soundVolume: Float = DEFAULT_SFX_VOLUME
)

const val DEFAULT_SFX_VOLUME: Float = 0.4f

/** A sound effect placed on a clip's edited timeline. */
@Serializable
data class SoundCue(
    val id: String = java.util.UUID.randomUUID().toString(),
    val soundId: String,
    val startSec: Float = 0f,
    val volume: Float = DEFAULT_SFX_VOLUME
)

