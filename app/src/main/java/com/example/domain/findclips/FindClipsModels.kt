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

@Serializable(with = ClipLengthOptionSerializer::class)
enum class ClipLengthOption(
    val label: String,
    val minSec: Int,
    val maxSec: Int
) {
    SHORT("Short", 10, 20),
    MEDIUM("Medium", 20, 40);

    companion object {
        fun fromSerializedName(raw: String?): ClipLengthOption {
            return when (raw?.trim()?.uppercase()) {
                "SHORT", "SHORT_15_30" -> SHORT
                "MEDIUM", "MEDIUM_30_60", "LONG", "LONG_60_90" -> MEDIUM
                else -> MEDIUM
            }
        }

        fun resolveRangeSeconds(selected: Collection<ClipLengthOption>): Pair<Int, Int> {
            val effective = if (selected.isEmpty()) listOf(MEDIUM) else selected
            return effective.minOf { it.minSec } to effective.maxOf { it.maxSec }
        }
    }
}

object ClipLengthOptionSerializer : kotlinx.serialization.KSerializer<ClipLengthOption> {
    override val descriptor: kotlinx.serialization.descriptors.SerialDescriptor =
        kotlinx.serialization.descriptors.PrimitiveSerialDescriptor(
            "ClipLengthOption",
            kotlinx.serialization.descriptors.PrimitiveKind.STRING
        )

    override fun serialize(encoder: kotlinx.serialization.encoding.Encoder, value: ClipLengthOption) {
        encoder.encodeString(value.name)
    }

    override fun deserialize(decoder: kotlinx.serialization.encoding.Decoder): ClipLengthOption {
        val raw = runCatching { decoder.decodeString() }.getOrNull()
        return ClipLengthOption.fromSerializedName(raw)
    }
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
data class FindClipsChunkReplyDiagnostic(
    val chunkIndex: Int,
    val totalChunks: Int,
    val startMs: Long,
    val endMs: Long,
    val rawReply: String
)

@Serializable
data class FindClipsMomentAdjustment(
    val kind: String,
    val details: String
)

@Serializable
data class FindClipsDiagnostics(
    val jobId: String = "",
    val videoName: String = "",
    val recordedAtMs: Long = 0L,
    val chunkReplies: List<FindClipsChunkReplyDiagnostic> = emptyList(),
    val momentAdjustments: List<FindClipsMomentAdjustment> = emptyList()
)

@Serializable
data class FindClipsJobRecord(
    val jobId: String = "",
    val status: FindClipsJobStatus = FindClipsJobStatus.IDLE,
    val videoUri: String = "",
    val videoName: String = "",
    val videoDurationMs: Long = 0L,
    val clipCount: ClipCountOption = ClipCountOption.AUTO,
    val transcription: FindClipsTranscriptionOption = FindClipsTranscriptionOption.ONLINE,
    val clipLength: ClipLengthOption = ClipLengthOption.MEDIUM,
    val clipLengths: Set<ClipLengthOption> = emptySet(),
    val lookForQuery: String = "",
    val videoDescription: String = "",
    val whisperModelId: String = "fast",
    val overallProgressPercent: Int = 0,
    val currentStep: FindClipsStep = FindClipsStep.READING_AUDIO,
    val steps: List<FindClipsStepProgress> = defaultSteps(),
    val errorMessage: String? = null,
    val isKeyError: Boolean = false,
    val candidates: List<FoundClipCandidate> = emptyList(),
    val targetClipCount: Int = 0,
    val shortfallReasons: List<String> = emptyList(),
    val followUpError: String? = null,
    val startedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    fun resolvedClipLengths(): Set<ClipLengthOption> {
        return if (clipLengths.isNotEmpty()) clipLengths else setOf(clipLength)
    }

    companion object {
        const val MAX_VIDEO_DESCRIPTION_LENGTH = 150

        fun defaultSteps(): List<FindClipsStepProgress> =
            FindClipsStep.entries.map { FindClipsStepProgress(step = it) }
    }
}
