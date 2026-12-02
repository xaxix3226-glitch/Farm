package com.example.export

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Runs on device reboot or app update to restart unfinished exports persisted in Room.
 */
class ExportBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            runCatching {
                ExportQueueRepository(context.applicationContext)
                    .resumeUnfinishedOnStartup(enqueueWithWorkManager = true)
            }.onFailure { t ->
                com.example.util.AppErrorReporter.report(
                    source = "ExportBootReceiver",
                    throwable = t,
                    userMessage = "Failed resuming background exports after reboot: ${t.localizedMessage}",
                    severity = com.example.util.AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
        }
    }
}
