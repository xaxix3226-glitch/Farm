package com.example

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import androidx.work.impl.WorkManagerImpl

/**
 * Robolectric gives each @Test method a fresh Application instance with its own filesDir,
 * whereas WorkManagerImpl caches a process-wide singleton bound to the first test's Application.
 * Resetting WorkManagerImpl per test ensures Workers resolve filesDir and WorkDatabase from
 * the active test's Application context.
 */
object TestWorkManagerHelper {
    @Suppress("RestrictedApi")
    fun reinitializeForTest(app: Application) {
        val existing = runCatching { WorkManagerImpl.getInstance(app) }.getOrNull()
        if (existing != null) {
            runCatching { existing.cancelAllWork().result.get() }
            runCatching { existing.workDatabase.close() }
        }
        runCatching {
            val sDelegated = WorkManagerImpl::class.java.getDeclaredField("sDelegatedInstance")
            sDelegated.isAccessible = true
            sDelegated.set(null, null)
        }
        runCatching {
            val sDefault = WorkManagerImpl::class.java.getDeclaredField("sDefaultInstance")
            sDefault.isAccessible = true
            sDefault.set(null, null)
        }
        runCatching { WorkManagerImpl.setDelegate(null) }

        try {
            WorkManager.initialize(
                app,
                Configuration.Builder().setMinimumLoggingLevel(Log.DEBUG).build()
            )
        } catch (_: IllegalStateException) {
            WorkManager.getInstance(app).cancelAllWork()
        }
        WorkManager.getInstance(app).cancelAllWork()
    }
}
