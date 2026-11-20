package com.example.util

import java.util.Locale

object TimeUtil {
    fun formatMs(ms: Long): String {
        val totalSecs = (ms / 1000).coerceAtLeast(0)
        val hours = totalSecs / 3600
        val mins = (totalSecs % 3600) / 60
        val secs = totalSecs % 60

        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun formatDuration(ms: Long): String = formatMs(ms)

    /**
     * Formats milliseconds with tenths of a second: "m:ss.s" under 1 hour, "h:mm:ss.s" at 1h+.
     */
    fun formatMsWithTenths(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalTenths = clamped / 100L
        val tenths = totalTenths % 10L
        val totalSecs = totalTenths / 10L
        val hours = totalSecs / 3600L
        val mins = (totalSecs % 3600L) / 60L
        val secs = totalSecs % 60L

        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d.%d", hours, mins, secs, tenths)
        } else {
            String.format(Locale.US, "%d:%02d.%d", mins, secs, tenths)
        }
    }

    /**
     * Formats digits e.g. "10523" into "1:05:23", or "45" into "0:45"
     */
    fun formatDigitsDisplay(digits: String): String {
        val cleaned = digits.filter { it.isDigit() }.takeLast(6)
        if (cleaned.isEmpty()) return "0:00"
        val padded = cleaned.padStart(6, '0')
        val h = padded.substring(0, 2).toIntOrNull() ?: 0
        val m = padded.substring(2, 4).toIntOrNull() ?: 0
        val s = padded.substring(4, 6).toIntOrNull() ?: 0
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    /**
     * Parses numeric digits (e.g. typing 10523 -> 1:05:23) into milliseconds.
     */
    fun digitsToMs(digits: String): Long {
        val cleaned = digits.filter { it.isDigit() }.takeLast(6)
        if (cleaned.isEmpty()) return 0L
        val padded = cleaned.padStart(6, '0')
        val h = padded.substring(0, 2).toIntOrNull() ?: 0
        val m = padded.substring(2, 4).toIntOrNull() ?: 0
        val s = padded.substring(4, 6).toIntOrNull() ?: 0
        return ((h * 3600L) + (m * 60L) + s) * 1000L
    }

    /**
     * Converts milliseconds into the raw digit string (e.g. 1:05:23 -> "10523").
     */
    fun msToDigits(ms: Long): String {
        val totalSecs = (ms / 1000).coerceAtLeast(0)
        val hours = totalSecs / 3600
        val mins = (totalSecs % 3600) / 60
        val secs = totalSecs % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d%02d%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%d%02d", mins, secs)
        }
    }

    /**
     * Parses standard formatted timestamps ("m:ss", "h:mm:ss", "ss", "-m:ss", "1500ms") into milliseconds.
     */
    fun parseTimeStringToMs(str: String): Long {
        val trimmed = str.trim()
        if (trimmed.isEmpty()) return 0L

        val isNegative = trimmed.startsWith("-")
        val clean = if (isNegative) trimmed.substring(1).trim() else trimmed

        if (clean.endsWith("ms", ignoreCase = true)) {
            val msVal = clean.removeSuffix("ms").removeSuffix("MS").trim().toLongOrNull() ?: 0L
            return if (isNegative) -msVal else msVal
        }

        val parts = clean.split(":")
        val totalMs: Long = when (parts.size) {
            1 -> {
                val num = clean.toDoubleOrNull() ?: 0.0
                (num * 1000.0).toLong()
            }
            2 -> {
                val mins = parts[0].toLongOrNull() ?: 0L
                val secs = parts[1].toDoubleOrNull() ?: 0.0
                (mins * 60_000L) + (secs * 1000.0).toLong()
            }
            3 -> {
                val hours = parts[0].toLongOrNull() ?: 0L
                val mins = parts[1].toLongOrNull() ?: 0L
                val secs = parts[2].toDoubleOrNull() ?: 0.0
                (hours * 3600_000L) + (mins * 60_000L) + (secs * 1000.0).toLong()
            }
            else -> 0L
        }

        return if (isNegative) -totalMs else totalMs
    }
}
