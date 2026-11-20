package com.example.export

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.repository.QueueRepository
import com.example.domain.model.QueueSettings
import com.example.domain.model.RunConstraint
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Schedules and controls the unique FIFO background WorkManager job for Clip Farm's queue.
 */
object QueueScheduler {

    const val UNIQUE_WORK_NAME = "clip_farm_queue_worker"

    fun computeInitialDelayMs(settings: QueueSettings, nowMs: Long = System.currentTimeMillis()): Long {
        if (!settings.scheduleEnabled) return 0L
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, settings.startHour.coerceIn(0, 23))
            set(Calendar.MINUTE, settings.startMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return (cal.timeInMillis - nowMs).coerceAtLeast(0L)
    }

    fun buildConstraints(settings: QueueSettings, requiresOnline: Boolean = false): Constraints {
        val networkType = when (settings.runWhen) {
            RunConstraint.WIFI_ONLY, RunConstraint.WIFI_AND_CHARGING -> NetworkType.UNMETERED
            else -> if (requiresOnline) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED
        }
        val requiresCharging = when (settings.runWhen) {
            RunConstraint.CHARGING_ONLY, RunConstraint.WIFI_AND_CHARGING -> true
            else -> false
        }
        return Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .setRequiresCharging(requiresCharging)
            .setRequiresStorageNotLow(true)
            .build()
    }

    fun enqueueIfNeeded(context: Context, respectScheduleDelay: Boolean = true) {
        val repo = QueueRepository.getInstance(context)
        if (!repo.hasRunnableJobs()) return

        val settings = repo.settings.value
        val needsOnline = repo.jobs.value.any { job ->
            val cs = job.settings.captionSettings
            val needsSpeech = cs.enabled || job.settings.zoomSettings.mode == com.example.domain.model.ZoomMode.AUTO
            needsSpeech && cs.mode == com.example.domain.model.TranscriptionMode.ONLINE_CLOUD &&
                cs.allowMobileData
        }
        val delayMs = if (respectScheduleDelay) computeInitialDelayMs(settings) else 0L

        val requestBuilder = OneTimeWorkRequestBuilder<QueueWorker>()
            .setConstraints(buildConstraints(settings, requiresOnline = needsOnline))
            .addTag(UNIQUE_WORK_NAME)

        if (delayMs > 0L) {
            requestBuilder.setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        }

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            requestBuilder.build()
        )
    }

    fun pauseQueue(context: Context) {
        val repo = QueueRepository.getInstance(context)
        repo.pauseAll()
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }

    fun resumeQueue(context: Context) {
        val repo = QueueRepository.getInstance(context)
        repo.resumeAll()
        enqueueIfNeeded(context, respectScheduleDelay = false)
    }

    fun cancelAllWork(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
