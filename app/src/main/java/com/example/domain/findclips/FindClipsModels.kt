package com.example.domain.findclips

import com.example.domain.model.Word
import kotlinx.serialization.Serializable

@Serializable
enum class ClipCountOption(
    val label: String,
    val targetCount: Int?
) {
    AUTO("Auto", null),
    FIVE("5", 5),
    TEN("10", 10)
}

@Serializable
enum class FindClipsTranscriptionOption(
    val title: String,
    val subtitle: String
) {
    ON_DEVICE("On this phone", "Private, slower"),
    ONLINE("Online", "Faster, uses mobile data")
}

@Serializable
enum class ClipLengthOption(
    val label: String,
    val minSec: Int,
    val maxSec: Int
) {
    SHORT_15_30("15-30s", 15, 30),
    MEDIUM_30_60("30-60s", 30, 60),
    LONG_60_90("60-90s", 60, 90)
}

@Serializable
enum class FindClipsStep(val label: String) {
    READING_AUDIO("Reading audio"),
    TRANSCRIBING("Transcribing"),
    ASKING_GEMINI("Asking Gemini"),
    PICKING_MOMENTS("Picking moments")
}

@Serializable
enum class FindClipsStepStatus {
    WAITING,
    RUNNING,
    DONE,
    ERROR
}

@Serializable
data class FindClipsStepProgress(
    val step: FindClipsStep,
    val status: FindClipsStepStatus = FindClipsStepStatus.WAITING,
    val progressPercent: Int = 0,
    val detail: String? = null
)

@Serializable
enum class FindClipsJobStatus {
    IDLE,
    RUNNING,
    COMPLETED,
    FAILED,
    CANCELLED
}

@Serializable
enum class FoundMomentStatus {
    OPEN,
    DISCARDED,
    EXPORTED
}

/**
 * Clean handoff contract shared between Find Clips and the existing 5-step flow:
 * video URI, start time, end time, transcript words, hook ideas/chosen hook, score, and returning status.
 */
@Serializable
data class FoundClipCandidate(
    val id: String,
    val videoUri: String,
    val startMs: Long,
    val endMs: Long,
    val words: List<Word>,
    val chosenHook: String,
    val score: Int,
    val reason: String = "",
    val hookIdeas: List<String> = emptyList(),
    val momentStatus: FoundMomentStatus = FoundMomentStatus.OPEN,
    val exportedUri: String? = null,
    val exportedFilePath: String? = null
) {
    fun resolvedHookIdeas(): List<String> {
        val merged = (hookIdeas + listOfNotNull(chosenHook.takeIf { it.isNotBlank() }))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return merged.take(3)
    }
}

@Serializable
data class FindClipsJobRecord(
    val jobId: String = "",
    val status: FindClipsJobStatus = FindClipsJobStatus.IDLE,
    val videoUri: String = "",
    val videoName: String = "",
    val videoDurationMs: Long = 0L,
    val clipCount: ClipCountOption = ClipCountOption.AUTO,
    val transcription: FindClipsTranscriptionOption = FindClipsTranscriptionOption.ONLINE,
    val clipLength: ClipLengthOption = ClipLengthOption.MEDIUM_30_60,
    val whisperModelId: String = "fast",
    val overallProgressPercent: Int = 0,
    val currentStep: FindClipsStep = FindClipsStep.READING_AUDIO,
    val steps: List<FindClipsStepProgress> = defaultSteps(),
    val errorMessage: String? = null,
    val isKeyError: Boolean = false,
    val candidates: List<FoundClipCandidate> = emptyList(),
    val startedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    companion object {
        fun defaultSteps(): List<FindClipsStepProgress> =
            FindClipsStep.entries.map { FindClipsStepProgress(step = it) }
    }
}
