package com.example.export

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.MainActivity
import com.example.R
import com.example.data.repository.JobRepository
import com.example.data.repository.ThumbnailRepository
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.transcription.CloudTranscriptionProvider
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.NetworkMonitor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * WorkManager [CoroutineWorker] that exports a saved project's clips sequentially in a foreground
 * service. Accepts ONLY [KEY_JOB_ID] in [inputData] and loads all export settings from [JobRepository].
 */
class ExportWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    @Volatile
    private var activeJobId: String? = null

    @Volatile
    private var lastReportedPct: Int = 0

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val jobId = inputData.getString(KEY_JOB_ID).orEmpty()
        return createForegroundInfo(
            jobId = jobId,
            clipTitle = "Clip Farm Export",
            phase = "Preparing export...",
            progressPercent = 0
        )
    }

    override suspend fun doWork(): Result {
        val jobId = inputData.getString(KEY_JOB_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing job ID for export."))
        activeJobId = jobId
        return try {
            executeJobWork(
                appContext = applicationContext,
                jobId = jobId,
                shouldStop = { isStopped },
                onTrackedProgress = { pct -> if (pct > lastReportedPct) lastReportedPct = pct },
                updateFg = { id, title, phase, pct -> updateForegroundNotification(id, title, phase, pct) },
                updateNotif = { id, title, phase, pct -> updateNotificationOnly(id, title, phase, pct) }
            )
        } finally {
            if (isStopped) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    val repo = ExportQueueRepository(applicationContext)
                    if (!repo.isJobExplicitlyCancelled(jobId)) {
                        repo.markJobInterrupted(
                            jobId = jobId,
                            lastProgressPercent = lastReportedPct,
                            reason = "Export interrupted by system — tap Retry"
                        )
                    }
                }
            }
        }
    }

    private suspend fun updateForegroundNotification(
        jobId: String,
        clipTitle: String,
        phase: String,
        progressPercent: Int
    ) {
        try {
            setForeground(createForegroundInfo(jobId, clipTitle, phase, progressPercent))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && t is ForegroundServiceStartNotAllowedException) {
                AppErrorReporter.report(
                    source = "ExportWorker.FGS",
                    throwable = t,
                    userMessage = "Background foreground service blocked by system: ${t.localizedMessage ?: "restricted"}. Progress continues when app is open.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            } else {
                AppErrorReporter.report(
                    source = "ExportWorker.FGS",
                    throwable = t,
                    userMessage = "Notification update error: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
        }
    }

    private fun updateNotificationOnly(
        jobId: String,
        clipTitle: String,
        phase: String,
        progressPercent: Int
    ) {
        try {
            ensureNotificationChannel()
            val mgr = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            mgr?.notify(notificationIdForJob(jobId), buildNotification(clipTitle, phase, progressPercent))
        } catch (t: Throwable) {
            AppErrorReporter.report(
                source = "ExportWorker.notification",
                throwable = t,
                userMessage = "Notification update error: ${t.localizedMessage}",
                severity = AppErrorSeverity.WARNING,
                showBanner = true
            )
        }
    }

    private fun createForegroundInfo(
        jobId: String,
        clipTitle: String,
        phase: String,
        progressPercent: Int
    ): ForegroundInfo {
        ensureNotificationChannel()
        val notifId = notificationIdForJob(jobId)
        val notification = buildNotification(clipTitle, phase, progressPercent)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notifId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, notification)
        }
    }

    private fun buildNotification(
        clipTitle: String,
        phase: String,
        progressPercent: Int
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val cancelIntent = runCatching {
            WorkManager.getInstance(applicationContext).createCancelPendingIntent(id)
        }.getOrNull()

        val clamped = progressPercent.coerceIn(0, 100)
        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(clipTitle.ifBlank { "Clip Farm Export" })
            .setContentText("$phase · $clamped%")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setProgress(100, clamped, false)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)

        if (cancelIntent != null) {
            builder.addAction(0, "Cancel", cancelIntent)
        }
        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Clip Farm Background Exports",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows live progress and cancel control for background video exports"
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun notificationIdForJob(jobId: String): Int {
        return BASE_NOTIFICATION_ID + ((jobId.hashCode() and 0x7FFFFFFF) % 1000)
    }

    companion object {
        const val KEY_JOB_ID = "job_id"
        const val KEY_ERROR = "error"
        const val KEY_JOB_FAILED = "job_failed"
        private const val CHANNEL_ID = "clip_farm_export_worker_channel"
        private const val BASE_NOTIFICATION_ID = 3000

        /** Throttles export frame progress updates to at most once per second (Requirement 6). */
        @Volatile
        var progressThrottleMs: Long = 1000L

        /** Optional test override to exercise ExportWorker behavior without a device GPU/MediaCodec. */
        @VisibleForTesting
        @Volatile
        var customClipExporterForTest: (suspend (
            appContext: Context,
            job: Job,
            item: ExportQueueItem,
            shouldStop: () -> Boolean,
            reportRawProgress: suspend (Int, String) -> Unit
        ) -> Unit)? = null

        internal suspend fun executeJobWork(
            appContext: Context,
            jobId: String,
            shouldStop: () -> Boolean = { false },
            onTrackedProgress: (Int) -> Unit = {},
            updateFg: suspend (String, String, String, Int) -> Unit = { _, _, _, _ -> },
            updateNotif: (String, String, String, Int) -> Unit = { _, _, _, _ -> }
        ): Result {
            val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
            val queueRepo = ExportQueueRepository(appContext)
            val jobRepo = JobRepository(appContext)

            // Wait until this job reaches the head of the active FIFO queue so jobs execute strictly
            // one at a time in the order added without downstream chains dying on an upstream error.
            while (!shouldStop()) {
                currentCoroutineContext().ensureActive()
                if (queueRepo.isJobCancelledOrDeferred(jobId)) {
                    return Result.success()
                }
                if (queueRepo.isHeadOfFifoQueue(jobId)) {
                    break
                }
                delay(150L)
            }
            if (shouldStop()) {
                if (!queueRepo.isJobExplicitlyCancelled(jobId)) {
                    queueRepo.markJobInterrupted(jobId, 0, "Export interrupted before starting — tap Retry")
                }
                return Result.success()
            }

            return ClipExportService.globalRenderMutex.withLock {
                val thumbRepo = ThumbnailRepository(appContext)
                val whisperModelManager = WhisperModelManager(appContext)
                val whisperProvider = WhisperProvider(appContext, whisperModelManager)
                val networkMonitor = NetworkMonitor(appContext)
                val cloudProvider = CloudTranscriptionProvider(appContext, networkMonitor)
                val renderEngine = ClipRenderEngine(appContext, whisperProvider, thumbRepo, cloudProvider)

                try {
                    val job = jobRepo.findJobById(jobId) ?: run {
                        val msg = "Saved project ($jobId) was not found."
                        queueRepo.failAllActiveForJob(jobId, msg)
                        AppErrorReporter.report("ExportWorker", null, msg, AppErrorSeverity.ERROR, showBanner = true)
                        return@withLock failureOrContinueChain(queueRepo, jobId, msg)
                    }

                    val itemsToProcess = queueRepo.ensureActiveItemsForJob(job)
                    if (itemsToProcess.isEmpty()) {
                        return@withLock Result.success()
                    }

                    // Fix #9: Check source video reachability before starting work
                    val sourceCheck = StorageGuard.checkSourceReadable(appContext, job.sourceUri)
                    if (!sourceCheck.isReadable) {
                        val errMsg = sourceCheck.errorMessage
                            ?: "Source video could not be opened (moved, deleted, or permission lost)."
                        queueRepo.failAllActiveForJob(jobId, errMsg)
                        markClipsFailed(jobRepo, job, itemsToProcess.map { it.clipId }.toSet(), errMsg)
                        AppErrorReporter.report("ExportWorker.SourceGuard", null, errMsg, AppErrorSeverity.ERROR, showBanner = true)
                        return@withLock failureOrContinueChain(queueRepo, jobId, errMsg)
                    }

                    // Fix #7: Check free space >= estimatedSize * 1.5
                    val targetClips = itemsToProcess.mapNotNull { item -> job.clips.find { it.id == item.clipId } }
                    val storageCheck = StorageGuard.checkStorageForExport(
                        context = appContext,
                        job = job,
                        clips = if (targetClips.isNotEmpty()) targetClips else job.clips
                    )
                    if (!storageCheck.hasEnoughSpace) {
                        val errMsg = storageCheck.errorMessage ?: "Not enough storage space to export."
                        queueRepo.failAllActiveForJob(jobId, errMsg)
                        markClipsFailed(jobRepo, job, itemsToProcess.map { it.clipId }.toSet(), errMsg)
                        AppErrorReporter.report("ExportWorker.StorageGuard", null, errMsg, AppErrorSeverity.ERROR, showBanner = true)
                        return@withLock failureOrContinueChain(queueRepo, jobId, errMsg)
                    }

                    val firstClipName = itemsToProcess.first().clipTitle.ifBlank { job.name }
                    updateFg(jobId, firstClipName, "Starting export...", 0)

                    var workingJob = job
                    var anyItemFailed = false
                    var lastErrorMessage: String? = null

                    for (item in itemsToProcess) {
                        currentCoroutineContext().ensureActive()
                        if (shouldStop() || queueRepo.getItem(item.id)?.status == QueueItemStatus.CANCELLED) {
                            if (shouldStop() && !queueRepo.isJobExplicitlyCancelled(jobId)) {
                                queueRepo.markJobInterrupted(jobId, item.progressPercent)
                            }
                            break
                        }

                        val clip = workingJob.clips.find { it.id == item.clipId }
                        if (clip == null) {
                            val msg = "Clip \"${item.clipTitle}\" no longer exists in project."
                            queueRepo.updateItemOutput(
                                itemId = item.id,
                                status = QueueItemStatus.FAILED,
                                progressPercent = 0,
                                phaseMessage = "Failed",
                                errorMessage = msg
                            )
                            anyItemFailed = true
                            lastErrorMessage = msg
                            continue
                        }

                        val displayTitle = clip.title.ifBlank { workingJob.name }
                        var highestPct = 0
                        var lastEmitAtMs = 0L

                        // Fix #6: Monotonic progress updated from real encoded frames at most once per second
                        fun reportProgress(pct: Int, phase: String, forceImmediate: Boolean = false) {
                            val clamped = pct.coerceIn(0, 99)
                            val monotonicPct = maxOf(highestPct, clamped)
                            val now = System.currentTimeMillis()
                            val elapsedOk = (now - lastEmitAtMs) >= progressThrottleMs
                            if (!forceImmediate && lastEmitAtMs > 0L && !elapsedOk) {
                                return
                            }
                            if (!forceImmediate && monotonicPct == highestPct && lastEmitAtMs > 0L) {
                                return
                            }
                            highestPct = monotonicPct
                            lastEmitAtMs = now
                            onTrackedProgress(monotonicPct)
                            queueRepo.updateItemProgress(
                                itemId = item.id,
                                status = QueueItemStatus.RUNNING,
                                progressPercent = monotonicPct,
                                phaseMessage = phase
                            )
                            updateNotif(jobId, displayTitle, phase, monotonicPct)
                        }

                        suspend fun checkThermalAndWait() {
                            ThermalMonitor.waitUntilCooledIfNeeded(
                                context = appContext,
                                shouldStop = shouldStop,
                                onCoolingStateChanged = { cooling ->
                                    if (cooling) {
                                        queueRepo.updateItemProgress(
                                            itemId = item.id,
                                            status = QueueItemStatus.RUNNING,
                                            progressPercent = highestPct,
                                            phaseMessage = ThermalMonitor.PHASE_COOLING_DOWN,
                                            isCoolingDown = true
                                        )
                                        updateNotif(jobId, displayTitle, ThermalMonitor.PHASE_COOLING_DOWN, highestPct)
                                    } else if (!shouldStop()) {
                                        queueRepo.updateItemProgress(
                                            itemId = item.id,
                                            status = QueueItemStatus.RUNNING,
                                            progressPercent = highestPct,
                                            phaseMessage = "Resuming export...",
                                            isCoolingDown = false
                                        )
                                    }
                                }
                            )
                        }

                        try {
                            val customHook = customClipExporterForTest
                            if (customHook != null) {
                                reportProgress(0, "Preparing ${clip.title}...", forceImmediate = true)
                                checkThermalAndWait()
                                customHook(
                                    appContext,
                                    workingJob,
                                    item,
                                    shouldStop
                                ) { pct, stage ->
                                    checkThermalAndWait()
                                    reportProgress(pct, stage, forceImmediate = pct == 0)
                                }
                                if (shouldStop()) {
                                    throw CancellationException("Export stopped")
                                }
                                val cleanSource = workingJob.sourceName.substringBeforeLast(".").ifBlank { workingJob.name }
                                val exportName = "$cleanSource - ${clip.title}"
                                queueRepo.updateItemOutput(
                                    itemId = item.id,
                                    status = QueueItemStatus.DONE,
                                    progressPercent = 100,
                                    phaseMessage = "Done",
                                    outputUriString = workingJob.sourceUri,
                                    outputFilePath = null,
                                    outputDisplayName = exportName,
                                    savedLocation = "Movies/Clip Farm/$exportName.mp4",
                                    errorMessage = null
                                )
                                updateNotif(jobId, displayTitle, "Done", 100)
                                AppErrorReporter.resolve("ExportWorker")
                                continue
                            }

                            updateFg(jobId, displayTitle, "Preparing...", 0)
                            reportProgress(0, "Preparing ${clip.title}...", forceImmediate = true)
                            checkThermalAndWait()

                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map {
                                    if (it.id == clip.id) it.copy(status = ClipStatus.PREPARING, failureReason = null) else it
                                }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)

                            whisperModelManager.selectModel(workingJob.settings.captionSettings.quality)
                            val preparedClip = renderEngine.prepareClip(
                                sourceUriString = workingJob.sourceUri,
                                sourceDurationMs = workingJob.sourceDurationMs,
                                clip = clip,
                                settings = workingJob.settings,
                                sourceWidth = workingJob.sourceWidth,
                                sourceHeight = workingJob.sourceHeight,
                                shouldStop = shouldStop,
                                thermalPauseCheck = ::checkThermalAndWait,
                                onPhase = { phase, pct ->
                                    val mapped = when (phase) {
                                        "TRANSCRIBING" -> (pct * 0.18f).toInt().coerceIn(0, 18)
                                        else -> (18 + pct * 0.07f).toInt().coerceIn(18, 25)
                                    }
                                    val label = when (phase) {
                                        "TRANSCRIBING" -> "Transcribing"
                                        else -> "Preparing"
                                    }
                                    reportProgress(mapped, label)
                                }
                            )

                            if (shouldStop()) {
                                throw CancellationException("Export stopped")
                            }

                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map {
                                    if (it.id == preparedClip.id) preparedClip.copy(status = ClipStatus.RENDERING) else it
                                }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)

                            val renderedOutputs = renderEngine.renderClipOutputs(
                                sourceUriString = workingJob.sourceUri,
                                sourceName = workingJob.sourceName,
                                clip = preparedClip,
                                settings = workingJob.settings,
                                sourceWidth = workingJob.sourceWidth,
                                sourceHeight = workingJob.sourceHeight,
                                sourceFrameRate = workingJob.sourceFrameRate,
                                shouldStop = shouldStop,
                                thermalPauseCheck = ::checkThermalAndWait,
                                onProgress = { _, pct ->
                                    val mapped = (25 + pct * 0.74f).toInt().coerceIn(25, 99)
                                    reportProgress(mapped, "Exporting")
                                }
                            )

                            val snapshotJson = try {
                                json.encodeToString(preparedClip)
                            } catch (e: Exception) {
                                AppErrorReporter.report("ExportWorker.snapshotJson", e, AppErrorSeverity.WARNING, showBanner = true)
                                null
                            }
                            val doneClip = JobDependencyMap.stampAllCompletedHashes(
                                clip = preparedClip.copy(
                                    status = ClipStatus.DONE,
                                    failureReason = null,
                                    outputs = renderedOutputs,
                                    lastRenderedSnapshotJson = snapshotJson
                                ),
                                sourceUri = workingJob.sourceUri,
                                settings = workingJob.settings
                            )

                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map { if (it.id == doneClip.id) doneClip else it }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)

                            val mainOutput = renderedOutputs.firstOrNull()
                            val cleanSource = workingJob.sourceName.substringBeforeLast(".").ifBlank { workingJob.name }
                            val exportName = "$cleanSource - ${clip.title}"
                            val savedLoc = mainOutput?.savedLocation ?: "Movies/Clip Farm/$exportName.mp4"
                            queueRepo.updateItemOutput(
                                itemId = item.id,
                                status = QueueItemStatus.DONE,
                                progressPercent = 100,
                                phaseMessage = "Done",
                                outputUriString = mainOutput?.uriString,
                                outputFilePath = mainOutput?.filePath,
                                outputDisplayName = exportName,
                                savedLocation = savedLoc,
                                errorMessage = null
                            )
                            val fcMomentId = workingJob.sourceFindClipsMomentId
                            if (!fcMomentId.isNullOrBlank()) {
                                com.example.data.repository.FindClipsRepository(appContext).markCandidateExported(
                                    jobId = workingJob.sourceFindClipsJobId,
                                    momentId = fcMomentId,
                                    exportedUri = mainOutput?.uriString,
                                    exportedFilePath = mainOutput?.filePath
                                )
                            }
                            updateNotif(jobId, displayTitle, "Done", 100)
                            AppErrorReporter.resolve("ExportWorker")
                            AppErrorReporter.resolve("ClipRenderEngine")
                        } catch (ce: CancellationException) {
                            if (queueRepo.isJobExplicitlyCancelled(jobId)) {
                                queueRepo.updateItemOutput(
                                    itemId = item.id,
                                    status = QueueItemStatus.CANCELLED,
                                    progressPercent = 0,
                                    phaseMessage = "Cancelled",
                                    errorMessage = null
                                )
                            } else {
                                queueRepo.markJobInterrupted(jobId, highestPct)
                            }
                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map {
                                    if (it.id == clip.id) it.copy(status = ClipStatus.DRAFT) else it
                                }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)
                            throw ce
                        } catch (oom: OutOfMemoryError) {
                            // Fix #10: release buffers cleanly and fail only this job
                            System.gc()
                            val realMsg = oom.localizedMessage
                                ?: "Out of memory while exporting ${clip.title}. Try 720p or Standard quality."
                            AppErrorReporter.report("ExportWorker.OOM", oom, realMsg, AppErrorSeverity.ERROR, showBanner = true)
                            anyItemFailed = true
                            lastErrorMessage = realMsg
                            queueRepo.updateItemOutput(
                                itemId = item.id,
                                status = QueueItemStatus.FAILED,
                                progressPercent = 0,
                                phaseMessage = "Failed (Out of memory)",
                                errorMessage = realMsg
                            )
                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map {
                                    if (it.id == clip.id) it.copy(status = ClipStatus.FAILED, failureReason = realMsg) else it
                                }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)
                        } catch (t: Throwable) {
                            val realMsg = t.localizedMessage ?: t.message ?: t.javaClass.simpleName
                            AppErrorReporter.report("ExportWorker", t, realMsg, AppErrorSeverity.ERROR, showBanner = true)
                            anyItemFailed = true
                            lastErrorMessage = realMsg
                            queueRepo.updateItemOutput(
                                itemId = item.id,
                                status = QueueItemStatus.FAILED,
                                progressPercent = 0,
                                phaseMessage = "Failed",
                                errorMessage = realMsg
                            )
                            workingJob = workingJob.copy(
                                clips = workingJob.clips.map {
                                    if (it.id == clip.id) it.copy(status = ClipStatus.FAILED, failureReason = realMsg) else it
                                }
                            )
                            jobRepo.saveBackgroundJobUpdate(workingJob)
                        }
                    }

                    if (anyItemFailed) {
                        failureOrContinueChain(queueRepo, jobId, lastErrorMessage ?: "Export failed")
                    } else {
                        AppErrorReporter.resolve("ExportWorker")
                        AppErrorReporter.resolve("ClipRenderEngine")
                        AppErrorReporter.resolve("LayoutGlEffect")
                        AppErrorReporter.resolve("CaptionBitmapOverlay")
                        AppErrorReporter.resolve("OutputPictureVerifier")
                        AppErrorReporter.resolve("PictureAreaDetector")
                        AppErrorReporter.resolve("ExportQueueRepository")
                        Result.success()
                    }
                } catch (ce: CancellationException) {
                    if (queueRepo.isJobExplicitlyCancelled(jobId)) {
                        queueRepo.cancelActiveForJob(jobId)
                    } else {
                        queueRepo.markJobInterrupted(jobId, 0)
                    }
                    throw ce
                } catch (oom: OutOfMemoryError) {
                    System.gc()
                    val realMsg = oom.localizedMessage ?: "Out of memory while exporting."
                    AppErrorReporter.report("ExportWorker.OOM", oom, realMsg, AppErrorSeverity.ERROR, showBanner = true)
                    queueRepo.failAllActiveForJob(jobId, realMsg)
                    failureOrContinueChain(queueRepo, jobId, realMsg)
                } catch (t: Throwable) {
                    val realMsg = t.localizedMessage ?: t.message ?: t.javaClass.simpleName
                    AppErrorReporter.report("ExportWorker", t, realMsg, AppErrorSeverity.ERROR, showBanner = true)
                    queueRepo.failAllActiveForJob(jobId, realMsg)
                    failureOrContinueChain(queueRepo, jobId, realMsg)
                } finally {
                    whisperProvider.releaseModelContext()
                }
            }
        }

        /**
         * If downstream queued jobs are appended behind [jobId] in WorkManager's unique chain,
         * return [Result.success] carrying [KEY_JOB_FAILED] so WorkManager does not automatically
         * cascade-fail later queued jobs; otherwise return [Result.failure].
         */
        private fun failureOrContinueChain(
            queueRepo: ExportQueueRepository,
            jobId: String,
            errorMsg: String
        ): Result {
            val data = workDataOf(
                KEY_ERROR to errorMsg,
                KEY_JOB_FAILED to true
            )
            return if (queueRepo.hasMoreQueuedWorkAfter(jobId)) {
                Result.success(data)
            } else {
                Result.failure(data)
            }
        }

        private suspend fun markClipsFailed(
            jobRepo: JobRepository,
            job: Job,
            clipIds: Set<String>,
            reason: String
        ) {
            val updated = job.copy(
                clips = job.clips.map { clip ->
                    if (clip.id in clipIds || clipIds.isEmpty()) {
                        clip.copy(status = ClipStatus.FAILED, failureReason = reason)
                    } else clip
                }
            )
            jobRepo.saveBackgroundJobUpdate(updated)
        }
    }
}
