package com.example.export

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.data.repository.JobRepository
import com.example.data.repository.ThumbnailRepository
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.ClipStatus
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ExportQueueWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun doWork(): Result {
        val itemId = inputData.getString(KEY_QUEUE_ITEM_ID) ?: return Result.failure()
        val jobId = inputData.getString(KEY_JOB_ID) ?: return Result.failure()
        val clipId = inputData.getString(KEY_CLIP_ID) ?: return Result.failure()

        val queueRepo = ExportQueueRepository(applicationContext)
        val jobRepo = JobRepository(applicationContext)
        val thumbRepo = ThumbnailRepository(applicationContext)
        val whisperModelManager = WhisperModelManager(applicationContext)
        val whisperProvider = WhisperProvider(applicationContext, whisperModelManager)
        val networkMonitor = NetworkMonitor(applicationContext)
        val cloudProvider = CloudTranscriptionProvider(applicationContext, networkMonitor)
        val renderEngine = ClipRenderEngine(applicationContext, whisperProvider, thumbRepo, cloudProvider)

        return ClipExportService.globalRenderMutex.withLock {
            try {
                val job = jobRepo.recentProjects.value.find { it.id == jobId }
                    ?: jobRepo.currentJob.value?.takeIf { it.id == jobId }
                    ?: run {
                        queueRepo.updateItemProgress(
                            itemId,
                            QueueItemStatus.FAILED,
                            0,
                            "Failed",
                            "Project no longer exists."
                        )
                        return@withLock Result.failure()
                    }

                val clip = job.clips.find { it.id == clipId } ?: run {
                    queueRepo.updateItemProgress(
                        itemId,
                        QueueItemStatus.FAILED,
                        0,
                        "Failed",
                        "Clip not found in project."
                    )
                    return@withLock Result.failure()
                }

                queueRepo.updateItemProgress(
                    itemId = itemId,
                    status = QueueItemStatus.RUNNING,
                    progressPercent = 2,
                    phaseMessage = "Preparing ${clip.title}..."
                )

                whisperModelManager.selectModel(job.settings.captionSettings.quality)
                val preparedClip = renderEngine.prepareClip(
                    sourceUriString = job.sourceUri,
                    sourceDurationMs = job.sourceDurationMs,
                    clip = clip,
                    settings = job.settings,
                    sourceWidth = job.sourceWidth,
                    sourceHeight = job.sourceHeight,
                    onPhase = { phase, pct ->
                        val mapped = (pct * 0.25f).toInt().coerceIn(2, 25)
                        queueRepo.updateItemProgress(
                            itemId = itemId,
                            status = QueueItemStatus.RUNNING,
                            progressPercent = mapped,
                            phaseMessage = "${phase.lowercase().replaceFirstChar { it.uppercase() }} ($pct%)"
                        )
                    }
                )

                val renderedOutputs = renderEngine.renderClipOutputs(
                    sourceUriString = job.sourceUri,
                    sourceName = job.sourceName,
                    clip = preparedClip,
                    settings = job.settings,
                    sourceWidth = job.sourceWidth,
                    sourceHeight = job.sourceHeight,
                    sourceFrameRate = job.sourceFrameRate,
                    onProgress = { _, pct ->
                        val mapped = (25 + pct * 0.75f).toInt().coerceIn(25, 99)
                        queueRepo.updateItemProgress(
                            itemId = itemId,
                            status = QueueItemStatus.RUNNING,
                            progressPercent = mapped,
                            phaseMessage = "Exporting ($pct%)"
                        )
                    }
                )

                val snapshotJson = try {
                    json.encodeToString(preparedClip)
                } catch (e: Exception) {
                    AppErrorReporter.report("ExportQueueWorker.snapshotJson", e, AppErrorSeverity.WARNING, showBanner = true)
                    null
                }
                val doneClip = JobDependencyMap.stampAllCompletedHashes(
                    clip = preparedClip.copy(
                        status = ClipStatus.DONE,
                        failureReason = null,
                        outputs = renderedOutputs,
                        renderedSettingsHash = computeClipSettingsHash(preparedClip, job.settings),
                        lastRenderedSnapshotJson = snapshotJson
                    ),
                    sourceUri = job.sourceUri,
                    settings = job.settings
                )

                val latestJob = jobRepo.recentProjects.value.find { it.id == jobId } ?: job
                val updatedJob = latestJob.copy(
                    clips = latestJob.clips.map { if (it.id == clipId) doneClip else it }
                )
                jobRepo.saveImmediately(updatedJob)

                val primaryOutput = renderedOutputs.firstOrNull()
                queueRepo.updateItemOutput(
                    itemId = itemId,
                    status = QueueItemStatus.DONE,
                    progressPercent = 100,
                    phaseMessage = "Saved",
                    outputUriString = primaryOutput?.uriString,
                    outputFilePath = primaryOutput?.filePath,
                    outputDisplayName = primaryOutput?.label,
                    savedLocation = primaryOutput?.savedLocation
                )
                AppErrorReporter.resolve("ExportQueueWorker")
                Result.success()
            } catch (ce: CancellationException) {
                queueRepo.updateItemProgress(
                    itemId = itemId,
                    status = QueueItemStatus.CANCELLED,
                    progressPercent = 0,
                    phaseMessage = "Cancelled",
                    errorMessage = null
                )
                throw ce
            } catch (t: Throwable) {
                val msg = t.localizedMessage ?: "Export failed"
                AppErrorReporter.report("ExportQueueWorker", t, msg, AppErrorSeverity.ERROR, showBanner = true)
                queueRepo.updateItemProgress(
                    itemId = itemId,
                    status = QueueItemStatus.FAILED,
                    progressPercent = 0,
                    phaseMessage = "Failed",
                    errorMessage = msg
                )
                Result.failure()
            } finally {
                whisperProvider.releaseModelContext()
            }
        }
    }

    companion object {
        const val KEY_QUEUE_ITEM_ID = "queue_item_id"
        const val KEY_JOB_ID = "job_id"
        const val KEY_CLIP_ID = "clip_id"
    }
}
