package com.example.export.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.export.ExportQueueItem
import com.example.export.QueueItemStatus

@Entity(tableName = "export_jobs")
data class ExportJobEntity(
    @PrimaryKey val id: String,
    val jobId: String,
    val projectName: String,
    val clipId: String,
    val clipTitle: String,
    val sourceUri: String,
    val sourceName: String,
    val startMs: Long,
    val endMs: Long,
    val status: String,
    val progressPercent: Int,
    val phaseMessage: String,
    val errorMessage: String?,
    val workRequestId: String?,
    val runLater: Boolean,
    val outputUriString: String?,
    val outputFilePath: String?,
    val outputDisplayName: String?,
    val savedLocation: String?,
    val waitingReason: String?,
    val isCoolingDown: Boolean,
    val orderIndex: Long,
    val createdAt: Long,
    val updatedAt: Long
) {
    fun toDomain(): ExportQueueItem {
        val parsedStatus = runCatching { QueueItemStatus.valueOf(status) }
            .getOrDefault(QueueItemStatus.INTERRUPTED)
        return ExportQueueItem(
            id = id,
            jobId = jobId,
            projectName = projectName,
            clipId = clipId,
            clipTitle = clipTitle,
            sourceUri = sourceUri,
            sourceName = sourceName,
            startMs = startMs,
            endMs = endMs,
            status = parsedStatus,
            progressPercent = progressPercent,
            phaseMessage = phaseMessage,
            errorMessage = errorMessage,
            workRequestId = workRequestId,
            runLater = runLater,
            outputUriString = outputUriString,
            outputFilePath = outputFilePath,
            outputDisplayName = outputDisplayName,
            savedLocation = savedLocation,
            waitingReason = waitingReason,
            isCoolingDown = isCoolingDown,
            orderIndex = orderIndex,
            createdAt = createdAt,
            updatedAt = updatedAt
        )
    }

    companion object {
        fun fromDomain(item: ExportQueueItem): ExportJobEntity {
            return ExportJobEntity(
                id = item.id,
                jobId = item.jobId,
                projectName = item.projectName,
                clipId = item.clipId,
                clipTitle = item.clipTitle,
                sourceUri = item.sourceUri,
                sourceName = item.sourceName,
                startMs = item.startMs,
                endMs = item.endMs,
                status = item.status.name,
                progressPercent = item.progressPercent,
                phaseMessage = item.phaseMessage,
                errorMessage = item.errorMessage,
                workRequestId = item.workRequestId,
                runLater = item.runLater,
                outputUriString = item.outputUriString,
                outputFilePath = item.outputFilePath,
                outputDisplayName = item.outputDisplayName,
                savedLocation = item.savedLocation,
                waitingReason = item.waitingReason,
                isCoolingDown = item.isCoolingDown,
                orderIndex = item.orderIndex,
                createdAt = item.createdAt,
                updatedAt = item.updatedAt
            )
        }
    }
}
