package com.example.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.annotation.VisibleForTesting

/**
 * Tracks whether the app is exempted from Android battery optimizations and controls
 * showing a one-time explanatory prompt to the user so background exports aren't killed.
 */
object BatteryOptimizationHelper {

    private const val PREFS_NAME = "clip_farm_export_prefs"
    private const val KEY_BATTERY_PROMPT_SHOWN = "battery_opt_prompt_shown"

    @Volatile
    var isIgnoringOverrideForTest: Boolean? = null

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        isIgnoringOverrideForTest?.let { return it }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return true
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }
            .onFailure { t ->
                com.example.util.AppErrorReporter.report(
                    source = "BatteryOptimizationHelper",
                    throwable = t,
                    severity = com.example.util.AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            .getOrDefault(true)
    }

    fun shouldShowOneTimePrompt(context: Context): Boolean {
        if (isIgnoringBatteryOptimizations(context)) return false
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return !prefs.getBoolean(KEY_BATTERY_PROMPT_SHOWN, false)
    }

    fun markPromptShown(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_BATTERY_PROMPT_SHOWN, true).apply()
    }

    fun buildRequestExemptionIntent(context: Context): Intent {
        return Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildFallbackSettingsIntent(): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @VisibleForTesting
    fun resetForTests(context: Context) {
        isIgnoringOverrideForTest = null
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
    }
}
