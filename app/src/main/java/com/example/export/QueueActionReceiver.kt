package com.example.export

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.repository.QueueRepository

/**
 * Handles Pause / Resume / Cancel action buttons directly from Queue notifications.
 */
class QueueActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val appCtx = context.applicationContext ?: context
        when (action) {
            ACTION_PAUSE -> {
                QueueScheduler.pauseQueue(appCtx)
            }
            ACTION_RESUME -> {
                QueueScheduler.resumeQueue(appCtx)
            }
            ACTION_CANCEL -> {
                val repo = QueueRepository.getInstance(appCtx)
                val active = repo.jobs.value.firstOrNull {
                    it.status.name in setOf("PREPARING", "RENDERING", "QUEUED")
                }
                if (active != null) {
                    repo.cancelJob(active.id)
                } else {
                    repo.pauseAll()
                }
                QueueScheduler.cancelAllWork(appCtx)
                val nm = appCtx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                nm?.cancel(QueueWorker.PROGRESS_NOTIFICATION_ID)
            }
        }
    }

    companion object {
        const val ACTION_PAUSE = "com.example.clipfarm.QUEUE_ACTION_PAUSE"
        const val ACTION_RESUME = "com.example.clipfarm.QUEUE_ACTION_RESUME"
        const val ACTION_CANCEL = "com.example.clipfarm.QUEUE_ACTION_CANCEL"
    }
}
