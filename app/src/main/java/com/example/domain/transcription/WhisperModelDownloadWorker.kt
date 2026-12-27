package com.example.domain.transcription

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.MainActivity
import kotlinx.coroutines.CancellationException
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Downloads queued offline Whisper models one at a time in FIFO order as a foreground service.
 *
 * Uses WorkManager network constraints so drops pause cleanly without deleting partial `.part` files
 * and automatically resume when the required connection returns.
 */
class WhisperModelDownloadWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    private val queue = WhisperModelDownloadQueue.getInstance(appContext)
    private val notificationManager =
        appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    override suspend fun doWork(): Result {
        ensureNotificationChannel()
        var currentModelId: String? = null
        var completedCount = 0
        val failedNames = mutableListOf<String>()

        try {
            while (true) {
                if (isStopped) {
                    queue.markWorkerStoppedPreservingQueue(currentModelId)
                    return Result.retry()
                }

                val nextId = queue.peekNextModelId() ?: break
                currentModelId = nextId
                val model = queue.modelManager.findModel(nextId)
                val queueSize = queue.getQueueSnapshot().size
                val allowMobile = queue.allowMobileDataOrDefault()

                queue.markStarted(nextId)
                safeSetForeground(
                    buildProgressForegroundInfo(
                        title = "Downloading ${model.displayName} model",
                        detail = if (queueSize > 1) "1 of $queueSize in queue" else "Starting...",
                        progressPercent = null
                    )
                )

                val outcome = queue.modelManager.downloadModelForQueue(
                    modelId = nextId,
                    allowMobileData = allowMobile,
                    onProgress = { fraction, downloadedBytes, totalBytes ->
                        queue.markProgress(nextId, fraction, downloadedBytes, totalBytes)
                        val percent = (fraction * 100f).roundToInt().coerceIn(0, 100)
                        val doneMb = formatMb(downloadedBytes)
                        val totalLabel = if (totalBytes > 0L) formatMb(totalBytes) else formatMb(model.estimatedSizeBytes)
                        val remaining = queue.getQueueSnapshot().size
                        val queueSuffix = if (remaining > 1) " • $remaining left" else ""
                        safeSetForegroundAsync(
                            buildProgressForegroundInfo(
                                title = "Downloading ${model.displayName} ($percent%)",
                                detail = "$doneMb / $totalLabel$queueSuffix",
                                progressPercent = percent
                            )
                        )
                    },
                    onVerifying = {
                        queue.markVerifying(nextId)
                        safeSetForegroundAsync(
                            buildProgressForegroundInfo(
                                title = "Verifying ${model.displayName}",
                                detail = "Checking downloaded file integrity...",
                                progressPercent = null
                            )
                        )
                    }
                )

                when (outcome) {
                    is ModelDownloadOutcome.Success -> {
                        queue.markSucceeded(nextId)
                        completedCount++
                    }
                    is ModelDownloadOutcome.Cancelled -> {
                        // User cancelled just this model; continue with remaining queued models.
                        if (queue.isStillQueued(nextId)) {
                            queue.cancelOrRemove(nextId)
                        }
                    }
                    is ModelDownloadOutcome.WaitingForNetwork -> {
                        queue.markWaitingForNetwork(nextId, outcome.reason)
                        postStatusNotification(
                            title = "Waiting for network",
                            detail = "${model.displayName} will resume automatically."
                        )
                        return Result.retry()
                    }
                    is ModelDownloadOutcome.Failed -> {
                        queue.markFailedAndPop(nextId, outcome.message)
                        failedNames.add(model.displayName)
                        // Continue with the next model in the queue.
                    }
                }
                currentModelId = null
            }

            if (completedCount > 0 || failedNames.isNotEmpty()) {
                val title = when {
                    failedNames.isEmpty() && completedCount == 1 -> "Offline model ready"
                    failedNames.isEmpty() -> "$completedCount offline models ready"
                    completedCount > 0 -> "Downloaded $completedCount, ${failedNames.size} failed"
                    else -> "Model download failed"
                }
                val detail = if (failedNames.isNotEmpty()) {
                    "Failed: ${failedNames.joinToString(", ")}"
                } else {
                    "Ready for on-device transcription."
                }
                postStatusNotification(title, detail)
            }
            return Result.success()
        } catch (ce: CancellationException) {
            queue.markWorkerStoppedPreservingQueue(currentModelId)
            throw ce
        }
    }

    private fun safeSetForeground(info: ForegroundInfo) {
        runCatching { setForegroundAsync(info) }
    }

    private fun safeSetForegroundAsync(info: ForegroundInfo) {
        runCatching { setForegroundAsync(info) }
    }

    private fun buildProgressForegroundInfo(
        title: String,
        detail: String,
        progressPercent: Int?
    ): ForegroundInfo {
        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1001,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)

        if (progressPercent != null) {
            builder.setProgress(100, progressPercent.coerceIn(0, 100), false)
        } else {
            builder.setProgress(100, 0, true)
        }

        val notification = builder.build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID_PROGRESS,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(NOTIFICATION_ID_PROGRESS, notification)
        }
    }

    private fun postStatusNotification(title: String, detail: String) {
        val manager = notificationManager ?: return
        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            1002,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(detail)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
        runCatching { manager.notify(NOTIFICATION_ID_DONE, notification) }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Model Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for queued offline speech model downloads."
            }
            runCatching { notificationManager?.createNotificationChannel(channel) }
        }
    }

    private fun formatMb(bytes: Long): String {
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return String.format(Locale.US, "%.1f MB", mb)
    }

    companion object {
        private const val CHANNEL_ID = "clipfarm_offline_models"
        private const val NOTIFICATION_ID_PROGRESS = 4201
        private const val NOTIFICATION_ID_DONE = 4202
    }
}
