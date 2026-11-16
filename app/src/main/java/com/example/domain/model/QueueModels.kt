package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class QueueMode {
    REVIEW_FIRST,
    AUTO_EXPORT
}

@Serializable
enum class QueueJobStatus(val label: String) {
    DRAFT("Draft"),
    QUEUED("Queued"),
    PREPARING("Preparing"),
    READY_TO_REVIEW("Ready to review"),
    RENDERING("Rendering"),
    DONE("Done"),
    FAILED("Failed"),
    PAUSED("Paused")
}

@Serializable
enum class ClipPhase(val label: String) {
    WAITING("Waiting"),
    TRANSCRIBING("Transcribing"),
    PLANNING("Planning"),
    RENDERING("Rendering"),
    DONE("Done"),
    FAILED("Failed")
}

@Serializable
enum class RunConstraint(val label: String) {
    ANYTIME("Anytime"),
    WIFI_ONLY("Wi-Fi only"),
    CHARGING_ONLY("Charging only"),
    WIFI_AND_CHARGING("Wi-Fi & charging")
}

@Serializable
data class QueueSettings(
    val runWhen: RunConstraint = RunConstraint.ANYTIME,
    val scheduleEnabled: Boolean = false,
    val startHour: Int = 2,
    val startMinute: Int = 0
)

@Serializable
data class ClipQueueProgress(
    val clipId: String,
    val title: String,
    val phase: ClipPhase = ClipPhase.WAITING,
    val progressPct: Int = 0, // 0 .. 100
    val failureReason: String? = null
)

@Serializable
enum class JobStepType(val label: String) {
    SOURCE("Source"),
    CLIPS("Clips"),
    CAPTIONS("Captions"),
    LAYOUT("Layout"),
    ZOOM("Zoom"),
    OUTPUT("Output")
}

enum class StepVisualState {
    DONE,
    RUNNING,
    WAITING,
    OUTDATED
}

/**
 * Persisted job item in the background processing queue. Survives app kills.
 */
@Serializable
data class QueuedJob(
    val id: String,
    val name: String,
    val sourceUri: String,
    val sourceDurationMs: Long = 0L,
    val sourceWidth: Int = 1920,
    val sourceHeight: Int = 1080,
    val sourceFrameRate: Float = 30f,
    val sourceBitrateBps: Long = 0L,
    val sourceRotationDeg: Int = 0,
    val clips: List<Clip> = emptyList(),
    val settings: JobSettings = JobSettings(),
    val recipeSnapshot: Recipe? = null,
    val mode: QueueMode = QueueMode.REVIEW_FIRST,
    val status: QueueJobStatus = QueueJobStatus.QUEUED,
    val clipProgress: List<ClipQueueProgress> = emptyList(),
    val userSavedTemplates: List<UserSavedTemplate> = emptyList(),
    val outdatedSteps: Set<JobStepType> = emptySet(),
    val sourceMissing: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val error: String? = null
)
