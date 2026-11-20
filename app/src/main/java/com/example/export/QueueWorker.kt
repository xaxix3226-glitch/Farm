package com.example.export

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.data.repository.QueueRepository
import com.example.data.repository.ThumbnailRepository
import com.example.domain.model.ClipPhase
import com.example.domain.model.ClipStatus
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueuedJob
import com.example.domain.model.computeClipSettingsHash
import com.example.domain.transcription.WhisperModelManager
import com.example.domain.transcription.WhisperProvider
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Long-running WorkManager CoroutineWorker that processes queued jobs FIFO,
 * STRICTLY ONE CLIP AT A TIME across all jobs, using ForegroundInfo(MEDIA_PROCESSING).
 */
class QueueWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private val repo = QueueRepository.getInstance(appContext)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun doWork(): Result {
        createNotificationChannel()
        repo.recoverInterruptedJobs()

        val initialInfo = buildForegroundInfo("Starting Clip Farm queue...", 0)
        setForeground(initialInfo)

        val whisperModelManager = WhisperModelManager(applicationContext)
        val whisperProvider = WhisperProvider(applicationContext, whisperModelManager)
        val networkMonitor = com.example.util.NetworkMonitor(applicationContext)
        val cloudTranscriptionProvider = com.example.domain.transcription.CloudTranscriptionProvider(applicationContext, networkMonitor)
        val thumbnailRepo = ThumbnailRepository(applicationContext)
        val renderEngine = ClipRenderEngine(applicationContext, whisperProvider, thumbnailRepo, cloudTranscriptionProvider)

        return try {
            ClipExportService.globalRenderMutex.withLock {
                var exportedClipTotal = 0

                while (!isStopped) {
                    val nextJob = repo.jobs.value.firstOrNull {
                        it.status == QueueJobStatus.QUEUED ||
                            it.status == QueueJobStatus.PREPARING ||
                            it.status == QueueJobStatus.RENDERING
                    } ?: break

                    // Environment safety guardrails (battery / thermal / storage)
                    val envBlockReason = checkEnvironmentHealth()
                    if (envBlockReason != null) {
                        repo.updateJob(nextJob.copy(status = QueueJobStatus.QUEUED, error = envBlockReason))
                        postAlertNotification("Queue paused", envBlockReason)
                        return@withLock Result.retry()
                    }

                    // Verify source media still exists/readable before running
                    if (!com.example.domain.job.SourceProbeHelper.isSourceReadable(applicationContext, nextJob.sourceUri)) {
                        repo.markSourceMissing(nextJob.id)
                        postAlertNotification("Source missing", "${nextJob.name} needs Relink before processing.")
                        continue
                    }

                    val targetStatus = if (nextJob.mode == QueueMode.REVIEW_FIRST) {
                        QueueJobStatus.PREPARING
                    } else {
                        QueueJobStatus.RENDERING
                    }
                    repo.updateJob(nextJob.copy(status = targetStatus, error = null, sourceMissing = false))

                    val workingClips = nextJob.clips.toMutableList()
                    var jobSuccessCount = 0
                    var jobFailCount = 0

                    for (idx in workingClips.indices) {
                        if (isStopped) break

                        // Check if user paused or cancelled this job mid-run
                        val freshJob = repo.jobs.value.find { it.id == nextJob.id }
                        if (freshJob == null || freshJob.status == QueueJobStatus.PAUSED || freshJob.status == QueueJobStatus.FAILED) {
                            break
                        }

                        val envStepBlock = checkEnvironmentHealth()
                        if (envStepBlock != null) {
                            repo.updateJob(freshJob.copy(status = QueueJobStatus.QUEUED, error = envStepBlock))
                            postAlertNotification("Queue paused", envStepBlock)
                            return@withLock Result.retry()
                        }

                        val clip = workingClips[idx]
                        val existingProg = freshJob.clipProgress.find { it.clipId == clip.id }
                        if (!clip.outdated && existingProg?.phase == ClipPhase.DONE) {
                            jobSuccessCount++
                            continue
                        }

                        val clipNum = idx + 1
                        val totalInJob = workingClips.size
                        val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)

                        try {
                            whisperModelManager.selectModel(nextJob.settings.captionSettings.quality)
                            // STEP 1: PREPARE CLIP (Transcribe ±3s + AutoZoom + TextCards + HookTitle + Thumbnail)
                            val prepStartMs = System.currentTimeMillis()
                            repo.updateClipProgress(nextJob.id, clip.id, ClipPhase.TRANSCRIBING, 5)
                            setForeground(
                                buildForegroundInfo(
                                    text = "${nextJob.name}: Preparing $clipNum of $totalInJob (${clip.title})",
                                    progress = ((idx * 100) / totalInJob)
                                )
                            )

                            val rawPrepared = renderEngine.prepareClip(
                                sourceUriString = nextJob.sourceUri,
                                sourceDurationMs = nextJob.sourceDurationMs,
                                clip = clip,
                                settings = nextJob.settings,
                                sourceWidth = nextJob.sourceWidth,
                                sourceHeight = nextJob.sourceHeight,
                                onPhase = { phaseName, pct ->
                                    val clipPhase = if (phaseName == "TRANSCRIBING") ClipPhase.TRANSCRIBING else ClipPhase.PLANNING
                                    repo.updateClipProgress(nextJob.id, clip.id, clipPhase, pct)
                                    val basePct = if (nextJob.mode == QueueMode.REVIEW_FIRST) pct else (pct / 3)
                                    val overall = ((idx * 100) + basePct) / totalInJob
                                    setForegroundAsync(
                                        buildForegroundInfo(
                                            text = "${nextJob.name}: $phaseName $clipNum/$totalInJob ($pct%)",
                                            progress = overall
                                        )
                                    )
                                }
                            )
                            val preparedClip = com.example.domain.job.JobDependencyMap.stampPreparedHashes(
                                clip = rawPrepared,
                                sourceUri = nextJob.sourceUri,
                                settings = nextJob.settings
                            )
                            repo.recordMeasuredSpeed(clipDurationMs, System.currentTimeMillis() - prepStartMs, isRender = false)
                            workingClips[idx] = preparedClip

                            if (nextJob.mode == QueueMode.REVIEW_FIRST) {
                                val readyClip = preparedClip.copy(outdated = false)
                                workingClips[idx] = readyClip
                                repo.updateClipProgress(
                                    jobId = nextJob.id,
                                    clipId = clip.id,
                                    phase = ClipPhase.DONE,
                                    progressPct = 100,
                                    updatedClip = readyClip
                                )
                                jobSuccessCount++
                            } else {
                                // STEP 2: AUTO-EXPORT RENDERING (Single Media3 Transformer pass + SRT)
                                val renderStartMs = System.currentTimeMillis()
                                repo.updateClipProgress(
                                    jobId = nextJob.id,
                                    clipId = clip.id,
                                    phase = ClipPhase.RENDERING,
                                    progressPct = 0,
                                    updatedClip = preparedClip
                                )

                                // Keep existing MediaStore URIs so DONE re-renders update in-place without duplicates
                                val existingUrisByLabel = preparedClip.outputs.associate { out ->
                                    val parsed = try {
                                        android.net.Uri.parse(out.uriString)
                                    } catch (e: Exception) {
                                        AppErrorReporter.report("QueueWorker.parseOutputUri", e, AppErrorSeverity.WARNING, showBanner = false)
                                        null
                                    }
                                    out.label to parsed
                                }

                                val outputs = renderEngine.renderClipOutputs(
                                    sourceUriString = nextJob.sourceUri,
                                    sourceName = nextJob.name,
                                    clip = preparedClip,
                                    settings = nextJob.settings,
                                    sourceWidth = nextJob.sourceWidth,
                                    sourceHeight = nextJob.sourceHeight,
                                    sourceFrameRate = nextJob.sourceFrameRate,
                                    existingUrisByLabel = existingUrisByLabel,
                                    onProgress = { outputTitle, pct ->
                                        val scaledPct = (33 + (pct * 0.67f).toInt()).coerceIn(33, 99)
                                        repo.updateClipProgress(nextJob.id, clip.id, ClipPhase.RENDERING, scaledPct)
                                        val overall = ((idx * 100) + scaledPct) / totalInJob
                                        setForegroundAsync(
                                            buildForegroundInfo(
                                                text = "Rendering $clipNum/$totalInJob: $outputTitle ($pct%)",
                                                progress = overall
                                            )
                                        )
                                    }
                                )
                                repo.recordMeasuredSpeed(clipDurationMs, System.currentTimeMillis() - renderStartMs, isRender = true)

                                val snapshotJson = try {
                                    json.encodeToString(preparedClip)
                                } catch (e: Exception) {
                                    AppErrorReporter.report("QueueWorker.snapshotJson", e, AppErrorSeverity.WARNING, showBanner = false)
                                    null
                                }
                                val doneClip = com.example.domain.job.JobDependencyMap.stampAllCompletedHashes(
                                    clip = preparedClip.copy(
                                        status = ClipStatus.DONE,
                                        failureReason = null,
                                        outputs = outputs,
                                        lastRenderedSnapshotJson = snapshotJson
                                    ),
                                    sourceUri = nextJob.sourceUri,
                                    settings = nextJob.settings
                                )
                                workingClips[idx] = doneClip
                                repo.updateClipProgress(
                                    jobId = nextJob.id,
                                    clipId = clip.id,
                                    phase = ClipPhase.DONE,
                                    progressPct = 100,
                                    updatedClip = doneClip
                                )
                                jobSuccessCount++
                                exportedClipTotal++
                            }
                        } catch (ce: CancellationException) {
                            repo.cleanPartialTempFiles()
                            repo.updateClipProgress(nextJob.id, clip.id, ClipPhase.WAITING, 0)
                            throw ce
                        } catch (t: Throwable) {
                            // Skip failed clip with clear reason and CONTINUE the queue!
                            AppErrorReporter.report("QueueWorker.processClip", t, AppErrorSeverity.ERROR, showBanner = true)
                            repo.cleanPartialTempFiles()
                            val reason = t.message?.take(120) ?: "Clip failed"
                            val failedClip = workingClips[idx].copy(
                                status = ClipStatus.FAILED,
                                failureReason = reason
                            )
                            workingClips[idx] = failedClip
                            repo.updateClipProgress(
                                jobId = nextJob.id,
                                clipId = clip.id,
                                phase = ClipPhase.FAILED,
                                progressPct = 0,
                                failureReason = reason,
                                updatedClip = failedClip
                            )
                            jobFailCount++
                        }
                    }

                    // Finalize job status if it wasn't paused/cancelled mid-run
                    val latest = repo.jobs.value.find { it.id == nextJob.id }
                    if (latest != null && latest.status != QueueJobStatus.PAUSED && latest.status != QueueJobStatus.FAILED && !isStopped) {
                        val finalStatus = when {
                            jobSuccessCount == 0 && jobFailCount > 0 -> QueueJobStatus.FAILED
                            nextJob.mode == QueueMode.REVIEW_FIRST -> QueueJobStatus.READY_TO_REVIEW
                            else -> QueueJobStatus.DONE
                        }
                        val errSummary = if (jobFailCount > 0) "$jobFailCount clip(s) failed" else null
                        val remainingOutdated = if (finalStatus == QueueJobStatus.READY_TO_REVIEW || finalStatus == QueueJobStatus.DONE) {
                            emptySet<com.example.domain.model.JobStepType>()
                        } else {
                            latest.outdatedSteps
                        }
                        repo.updateJob(
                            latest.copy(
                                status = finalStatus,
                                error = errSummary,
                                outdatedSteps = remainingOutdated
                            )
                        )

                        if (finalStatus == QueueJobStatus.READY_TO_REVIEW) {
                            postAlertNotification(
                                title = "Clip Farm Ready to Review",
                                body = "$jobSuccessCount clip${if (jobSuccessCount == 1) "" else "s"} in ${nextJob.name} ready to review"
                            )
                        } else if (finalStatus == QueueJobStatus.DONE) {
                            postAlertNotification(
                                title = "Clip Farm Export Done",
                                body = "Exported $jobSuccessCount clip${if (jobSuccessCount == 1) "" else "s"} from ${nextJob.name} to Movies/Clip Farm"
                            )
                        }
                    }
                }

                if (exportedClipTotal > 0 && !isStopped) {
                    postAlertNotification(
                        title = "Queue Finished",
                        body = "Exported $exportedClipTotal video clip${if (exportedClipTotal == 1) "" else "s"}."
                    )
                }
            }
            Result.success()
        } catch (ce: CancellationException) {
            repo.cleanPartialTempFiles()
            repo.recoverInterruptedJobs(cleanMediaStore = false)
            Result.retry()
        } catch (t: Throwable) {
            AppErrorReporter.report("QueueWorker.doWork", t, AppErrorSeverity.ERROR, showBanner = true)
            repo.cleanPartialTempFiles()
            repo.recoverInterruptedJobs(cleanMediaStore = false)
            Result.retry()
        } finally {
            whisperProvider.releaseModelContext()
        }
    }

    private fun checkEnvironmentHealth(): String? {
        // 1. Disk space check (>= 150 MB free)
        try {
            val stat = StatFs(applicationContext.filesDir.absolutePath)
            val availMb = stat.availableBytes / (1024L * 1024L)
            if (availMb < 150L) {
                return "Low storage (${availMb} MB free). Free space to continue."
            }
        } catch (t: Throwable) {
            AppErrorReporter.report("QueueWorker.checkEnvironmentHealth.storage", t, AppErrorSeverity.WARNING, showBanner = false)
        }

        // 2. Battery check (< 10% and not charging -> pause)
        try {
            val batteryStatus = applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (batteryStatus != null) {
                val level = batteryStatus.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryStatus.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val plugged = batteryStatus.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                if (level >= 0 && scale > 0) {
                    val pct = (level * 100) / scale
                    if (pct < 10 && plugged == 0) {
                        return "Battery critically low ($pct%). Plug in to resume queue."
                    }
                }
            }
        } catch (t: Throwable) {
            AppErrorReporter.report("QueueWorker.checkEnvironmentHealth.battery", t, AppErrorSeverity.WARNING, showBanner = false)
        }

        // 3. Thermal check (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
                val status = pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
                if (status >= PowerManager.THERMAL_STATUS_SEVERE) {
                    return "Device is warm. Queue paused briefly to cool down."
                }
            } catch (t: Throwable) {
                AppErrorReporter.report("QueueWorker.checkEnvironmentHealth.thermal", t, AppErrorSeverity.WARNING, showBanner = false)
            }
        }
        return null
    }

    private fun buildForegroundInfo(text: String, progress: Int): ForegroundInfo {
        val openAppIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_QUEUE, true)
        }
        val contentIntent = PendingIntent.getActivity(
            applicationContext,
            100,
            openAppIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pauseIntent = PendingIntent.getBroadcast(
            applicationContext,
            101,
            Intent(applicationContext, QueueActionReceiver::class.java).apply { action = QueueActionReceiver.ACTION_PAUSE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val cancelIntent = PendingIntent.getBroadcast(
            applicationContext,
            102,
            Intent(applicationContext, QueueActionReceiver::class.java).apply { action = QueueActionReceiver.ACTION_CANCEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle("Clip Farm Queue")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), false)
            .setContentIntent(contentIntent)
            .addAction(0, "Pause", pauseIntent)
            .addAction(0, "Cancel", cancelIntent)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(PROGRESS_NOTIFICATION_ID, notification)
        }
    }

    private fun postAlertNotification(title: String, body: String) {
        try {
            val openAppIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_OPEN_QUEUE, true)
            }
            val contentIntent = PendingIntent.getActivity(
                applicationContext,
                103,
                openAppIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val notification: Notification = NotificationCompat.Builder(applicationContext, ALERT_CHANNEL_ID)
                .setContentTitle(title)
                .setContentText(body)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.notify((System.currentTimeMillis() % 10_000).toInt() + 3000, notification)
        } catch (t: Throwable) {
            AppErrorReporter.report("QueueWorker.postAlertNotification", t, AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Clip Farm Queue", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Background preparation and export progress"
                }
            )
            nm.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL_ID, "Clip Farm Alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Ready to review and completion alerts"
                }
            )
        }
    }

    companion object {
        const val CHANNEL_ID = "clip_farm_queue_channel"
        const val ALERT_CHANNEL_ID = "clip_farm_queue_alerts"
        const val PROGRESS_NOTIFICATION_ID = 2010
        const val EXTRA_OPEN_QUEUE = "open_queue"
    }
}
