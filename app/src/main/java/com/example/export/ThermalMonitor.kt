package com.example.export

import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.delay

/**
 * Monitors device thermal status and pauses export processing while overheating
 * (>= THERMAL_STATUS_SEVERE on API 29+) so encoders don't throttle or crash.
 */
object ThermalMonitor {

    const val PHASE_COOLING_DOWN = "Cooling down"

    @Volatile
    var thermalStatusOverride: Int? = null

    @Volatile
    var coolingPollIntervalMs: Long = 1000L

    fun currentThermalStatus(context: Context): Int {
        thermalStatusOverride?.let { return it }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return 0
        return runCatching { pm.currentThermalStatus }
            .onFailure { t ->
                com.example.util.AppErrorReporter.report(
                    source = "ThermalMonitor",
                    throwable = t,
                    severity = com.example.util.AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            .getOrDefault(0)
    }

    fun isOverheating(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && thermalStatusOverride == null) return false
        return currentThermalStatus(context) >= PowerManager.THERMAL_STATUS_SEVERE
    }

    /**
     * Pauses the current export job while the device is in severe/critical thermal throttling,
     * notifying [onCoolingStateChanged] on entry and exit.
     */
    suspend fun waitUntilCooledIfNeeded(
        context: Context,
        shouldStop: () -> Boolean,
        onCoolingStateChanged: suspend (isCooling: Boolean) -> Unit
    ) {
        if (!isOverheating(context) || shouldStop()) return
        onCoolingStateChanged(true)
        try {
            while (isOverheating(context) && !shouldStop()) {
                delay(coolingPollIntervalMs.coerceAtLeast(20L))
            }
        } finally {
            onCoolingStateChanged(false)
        }
    }

    @VisibleForTesting
    fun resetForTests() {
        thermalStatusOverride = null
        coolingPollIntervalMs = 1000L
    }
}
