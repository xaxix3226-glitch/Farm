package com.example.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class AppErrorSeverity(val label: String) {
    ERROR("Error"),
    WARNING("Warning"),
    NOTICE("Notice")
}

data class AppErrorEntry(
    val id: String = UUID.randomUUID().toString(),
    val timestampMs: Long = System.currentTimeMillis(),
    val timeFormatted: String,
    val source: String,
    val message: String,
    val stackTrace: String = "",
    val severity: AppErrorSeverity = AppErrorSeverity.ERROR
)

/**
 * Central error, fallback-notice, and diagnostics reporting singleton.
 * Replaces silent catch blocks across the app, writes a rotating diagnostics log (max 500 KB),
 * retains the last 100 entries in memory, and drives the visible [activeBanner].
 */
object AppErrorReporter {

    private const val MAX_ENTRIES = 100
    private const val MAX_BANNERS = 20
    private const val MAX_LOG_BYTES = 500L * 1024L

    @Volatile
    private var appContext: Context? = null
    private val fileLock = Any()
    private val timeFormatter = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val fullTimeFormatter = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    private val _entries = MutableStateFlow<List<AppErrorEntry>>(emptyList())
    val entries: StateFlow<List<AppErrorEntry>> = _entries.asStateFlow()

    private val _activeBanners = MutableStateFlow<List<AppErrorEntry>>(emptyList())
    val activeBanners: StateFlow<List<AppErrorEntry>> = _activeBanners.asStateFlow()

    private val _activeBanner = MutableStateFlow<AppErrorEntry?>(null)
    val activeBanner: StateFlow<AppErrorEntry?> = _activeBanner.asStateFlow()

    fun init(context: Context) {
        appContext = context.applicationContext ?: context
    }

    fun report(
        source: String,
        throwable: Throwable? = null,
        userMessage: String? = null,
        severity: AppErrorSeverity = AppErrorSeverity.ERROR,
        showBanner: Boolean = true
    ) {
        val unsafeMsg = userMessage?.takeIf { it.isNotBlank() }
            ?: throwable?.localizedMessage?.takeIf { it.isNotBlank() }
            ?: throwable?.javaClass?.simpleName
            ?: "Unexpected operation failure"
        val rawMsg = ApiKeyErrorFormatter.redactApiKeys(unsafeMsg)
        val trace = throwable?.let { ApiKeyErrorFormatter.redactApiKeys(safeStackTrace(it)) }.orEmpty()
        val now = System.currentTimeMillis()
        val timeFmt = synchronized(fileLock) { timeFormatter.format(Date(now)) }
        val fullTimeFmt = synchronized(fileLock) { fullTimeFormatter.format(Date(now)) }

        safeLog(severity, source, rawMsg, null)

        val entry = AppErrorEntry(
            timestampMs = now,
            timeFormatted = timeFmt,
            source = source,
            message = rawMsg,
            stackTrace = trace,
            severity = severity
        )

        synchronized(fileLock) {
            val nextList = (listOf(entry) + _entries.value).take(MAX_ENTRIES)
            _entries.value = nextList
            if (showBanner) {
                val deduped = _activeBanners.value.filterNot {
                    it.source == entry.source && it.message == entry.message
                }
                val nextBanners = (listOf(entry) + deduped).take(MAX_BANNERS)
                _activeBanners.value = nextBanners
                _activeBanner.value = nextBanners.firstOrNull()
            }
            appendToLogFileLocked(fullTimeFmt, entry)
        }
    }

    fun report(
        source: String,
        throwable: Throwable?,
        severity: AppErrorSeverity,
        showBanner: Boolean = true
    ) {
        report(
            source = source,
            throwable = throwable,
            userMessage = null,
            severity = severity,
            showBanner = showBanner
        )
    }

    fun reportNotice(
        source: String,
        userMessage: String,
        showBanner: Boolean = true
    ) {
        report(
            source = source,
            throwable = null,
            userMessage = userMessage,
            severity = AppErrorSeverity.NOTICE,
            showBanner = showBanner
        )
    }

    fun dismissBanner() {
        synchronized(fileLock) {
            val next = _activeBanners.value.drop(1)
            _activeBanners.value = next
            _activeBanner.value = next.firstOrNull()
        }
    }

    fun dismissBanner(id: String) {
        synchronized(fileLock) {
            val next = _activeBanners.value.filterNot { it.id == id }
            _activeBanners.value = next
            _activeBanner.value = next.firstOrNull()
        }
    }

    fun dismissAllBanners() {
        synchronized(fileLock) {
            _activeBanners.value = emptyList()
            _activeBanner.value = null
        }
    }

    fun resolve(source: String) {
        if (source.isBlank()) return
        synchronized(fileLock) {
            val current = _activeBanners.value
            if (current.isEmpty()) return
            val next = current.filterNot { entry ->
                entry.source == source || entry.source.startsWith("$source.")
            }
            if (next.size != current.size) {
                _activeBanners.value = next
                _activeBanner.value = next.firstOrNull()
            }
        }
    }

    fun clearAll() {
        synchronized(fileLock) {
            _entries.value = emptyList()
            _activeBanners.value = emptyList()
            _activeBanner.value = null
            val ctx = appContext ?: return
            val logFile = resolveLogFileLocked(ctx)
            if (logFile.exists()) {
                logFile.writeText("")
            }
        }
    }

    fun formatAllForCopy(): String {
        val current = _entries.value
        if (current.isEmpty()) return "No errors or warnings recorded."
        return current.joinToString("\n\n") { entry ->
            buildString {
                append("[${entry.timeFormatted}] [${entry.severity.label}] [${entry.source}] ${entry.message}")
                if (entry.stackTrace.isNotBlank()) {
                    append('\n').append(entry.stackTrace.trim())
                }
            }
        }
    }

    fun getLogFile(context: Context): File {
        val ctx = context.applicationContext ?: context
        if (appContext == null) appContext = ctx
        return synchronized(fileLock) {
            val file = resolveLogFileLocked(ctx)
            if (!file.exists()) {
                file.parentFile?.mkdirs()
                file.writeText(formatAllForCopy())
            }
            file
        }
    }

    private fun resolveLogFileLocked(ctx: Context): File {
        val dir = File(ctx.filesDir, "diagnostics")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "diagnostics.log")
    }

    private fun appendToLogFileLocked(fullTime: String, entry: AppErrorEntry) {
        val ctx = appContext ?: return
        try {
            val logFile = resolveLogFileLocked(ctx)
            if (logFile.exists() && logFile.length() > MAX_LOG_BYTES) {
                val backup = File(logFile.parentFile, "diagnostics.log.1")
                if (backup.exists()) backup.delete()
                logFile.renameTo(backup)
            }
            val block = buildString {
                append("$fullTime [${entry.severity.label}] [${entry.source}] ${entry.message}\n")
                if (entry.stackTrace.isNotBlank()) {
                    append(entry.stackTrace.trim()).append('\n')
                }
            }
            logFile.appendText(block)
        } catch (t: Throwable) {
            safeLog(AppErrorSeverity.ERROR, "Diagnostics", "Failed to write diagnostics log", t)
        }
    }

    private fun safeStackTrace(t: Throwable): String {
        return try {
            Log.getStackTraceString(t)
        } catch (_: Throwable) {
            t.stackTraceToString()
        }
    }

    private fun safeLog(severity: AppErrorSeverity, source: String, msg: String, throwable: Throwable?) {
        try {
            when (severity) {
                AppErrorSeverity.ERROR -> if (throwable != null) {
                    Log.e("ClipFarm/$source", msg, throwable)
                } else {
                    Log.e("ClipFarm/$source", msg)
                }
                AppErrorSeverity.WARNING -> if (throwable != null) {
                    Log.w("ClipFarm/$source", msg, throwable)
                } else {
                    Log.w("ClipFarm/$source", msg)
                }
                AppErrorSeverity.NOTICE -> Log.i("ClipFarm/$source", msg)
            }
        } catch (_: Throwable) {
            // Plain JVM unit tests without Robolectric mock stubs throw RuntimeException on android.util.Log.
        }
    }
}
