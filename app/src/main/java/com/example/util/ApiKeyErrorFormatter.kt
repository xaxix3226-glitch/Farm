package com.example.util

import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * Shared sanitization and HTTP error formatting for Gemini and Cloud Transcription API keys.
 * Guarantees:
 * - Never includes an API key (raw, trimmed, or URL-encoded) in any error or log string.
 * - Always surfaces the real API / storage / network error message rather than a generic string.
 */
object ApiKeyErrorFormatter {

    private val AI_STUDIO_KEY_REGEX = Regex("AIza[0-9A-Za-z_\\-]{12,}")
    private val QUERY_KEY_REGEX = Regex("([?&]key=)([^&\\s]+)")

    /**
     * Strips leading/trailing spaces and any pasted CR/LF line breaks before saving or testing a key.
     */
    fun normalizePastedApiKey(rawKey: String): String {
        return rawKey.replace("\r", "").replace("\n", "").trim()
    }

    /**
     * Redacts any known key values and standard Google API key patterns from error/log text.
     */
    fun redactApiKeys(text: String?, vararg sensitiveKeys: String): String {
        if (text.isNullOrEmpty()) return ""
        var sanitized: String = text
        for (raw in sensitiveKeys) {
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) {
                sanitized = sanitized.replace(trimmed, "[REDACTED]")
                runCatching { URLEncoder.encode(trimmed, "UTF-8") }.getOrNull()?.let { encoded ->
                    if (encoded.isNotEmpty()) {
                        sanitized = sanitized.replace(encoded, "[REDACTED]")
                    }
                }
            }
            if (raw.isNotEmpty() && raw != trimmed) {
                sanitized = sanitized.replace(raw, "[REDACTED]")
            }
        }
        sanitized = AI_STUDIO_KEY_REGEX.replace(sanitized, "[REDACTED]")
        sanitized = QUERY_KEY_REGEX.replace(sanitized) { match ->
            "${match.groupValues[1]}[REDACTED]"
        }
        return sanitized
    }

    fun extractGeminiErrorMessage(rawBody: String): String? {
        val trimmed = rawBody.trim()
        if (trimmed.isBlank() || !trimmed.startsWith("{")) return null
        return try {
            JSONObject(trimmed).optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Extracts a human-readable retry delay if the API provided one via:
     * 1. HTTP `Retry-After` header (e.g. `30` -> `30s`, or HTTP date string),
     * 2. Gemini gRPC `error.details[].retryDelay` (from `google.rpc.RetryInfo`), or
     * 3. Inline phrase like `Please retry in 37.5s` inside the error message.
     */
    fun extractRetryDelayDisplay(
        retryAfterHeader: String?,
        rawBody: String,
        serverMsg: String? = null
    ): String? {
        val headerVal = retryAfterHeader?.trim()?.takeIf { it.isNotBlank() }
        if (headerVal != null) {
            val seconds = headerVal.toDoubleOrNull()
            return if (seconds != null) {
                formatSecondsDuration(seconds)
            } else {
                headerVal
            }
        }

        val trimmedBody = rawBody.trim()
        if (trimmedBody.startsWith("{")) {
            try {
                val details = JSONObject(trimmedBody)
                    .optJSONObject("error")
                    ?.optJSONArray("details")
                if (details != null) {
                    for (i in 0 until details.length()) {
                        val obj = details.optJSONObject(i) ?: continue
                        val type = obj.optString("@type", "")
                        val retryDelay = obj.optString("retryDelay", "").trim()
                        if (retryDelay.isNotBlank() && (type.contains("RetryInfo", ignoreCase = true) || retryDelay.endsWith("s"))) {
                            return normalizeRetryDelayString(retryDelay)
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore JSON parse fallback
            }
        }

        val msg = serverMsg ?: extractGeminiErrorMessage(rawBody)
        if (!msg.isNullOrBlank()) {
            val match = Regex(
                "(?:retry|try again)\\s+(?:in|after)\\s+([0-9]+(?:\\.[0-9]+)?\\s*(?:ms|milliseconds?|s|sec|secs|seconds?|m|min|mins|minutes?|h|hr|hrs|hours?))",
                RegexOption.IGNORE_CASE
            ).find(msg)
            if (match != null) {
                return match.groupValues[1].trim()
            }
        }
        return null
    }

    private fun normalizeRetryDelayString(raw: String): String {
        val clean = raw.trim()
        if (clean.endsWith("s", ignoreCase = true)) {
            val numPart = clean.dropLast(1).toDoubleOrNull()
            if (numPart != null) {
                return formatSecondsDuration(numPart)
            }
        }
        return clean
    }

    private fun formatSecondsDuration(seconds: Double): String {
        val clamped = seconds.coerceAtLeast(0.0)
        val whole = clamped.toLong()
        return if (clamped >= 60.0) {
            val mins = whole / 60L
            val remSec = whole % 60L
            if (remSec > 0L) "${mins}m ${remSec}s" else "${mins}m"
        } else if (clamped == whole.toDouble()) {
            "${whole}s"
        } else {
            String.format(Locale.US, "%.1fs", clamped)
        }
    }

    /**
     * Parses the retry delay in milliseconds from Retry-After header, RetryInfo JSON detail,
     * or inline retry text if present. Returns null if the API did not suggest a delay.
     */
    fun parseRetryDelayMs(
        retryAfterHeader: String?,
        rawBody: String,
        serverMsg: String? = null
    ): Long? {
        val headerVal = retryAfterHeader?.trim()?.takeIf { it.isNotBlank() }
        if (headerVal != null) {
            headerVal.toDoubleOrNull()?.let { sec ->
                return (sec.coerceAtLeast(0.0) * 1000.0).toLong()
            }
        }

        val trimmedBody = rawBody.trim()
        if (trimmedBody.startsWith("{")) {
            try {
                val details = JSONObject(trimmedBody)
                    .optJSONObject("error")
                    ?.optJSONArray("details")
                if (details != null) {
                    for (i in 0 until details.length()) {
                        val obj = details.optJSONObject(i) ?: continue
                        val type = obj.optString("@type", "")
                        val retryDelay = obj.optString("retryDelay", "").trim()
                        if (retryDelay.isNotBlank() && (type.contains("RetryInfo", ignoreCase = true) || retryDelay.endsWith("s"))) {
                            parseDurationToMs(retryDelay)?.let { return it }
                        }
                    }
                }
            } catch (_: Exception) {
                // Ignore parse fallback
            }
        }

        val msg = serverMsg ?: extractGeminiErrorMessage(rawBody)
        if (!msg.isNullOrBlank()) {
            val match = Regex(
                "(?:retry|try again)\\s+(?:in|after)\\s+([0-9]+(?:\\.[0-9]+)?\\s*(?:ms|milliseconds?|s|sec|secs|seconds?|m|min|mins|minutes?|h|hr|hrs|hours?))",
                RegexOption.IGNORE_CASE
            ).find(msg)
            if (match != null) {
                parseDurationToMs(match.groupValues[1].trim())?.let { return it }
            }
        }
        return null
    }

    private fun parseDurationToMs(raw: String): Long? {
        val m = Regex("^([0-9]+(?:\\.[0-9]+)?)\\s*(ms|milliseconds?|s|sec|secs|seconds?|m|min|mins|minutes?|h|hr|hrs|hours?)$", RegexOption.IGNORE_CASE)
            .find(raw.trim()) ?: return null
        val value = m.groupValues[1].toDoubleOrNull() ?: return null
        val unit = m.groupValues[2].lowercase(Locale.US)
        val mult = when {
            unit.startsWith("ms") || unit.startsWith("millisecond") -> 1.0
            unit.startsWith("m") -> 60_000.0
            unit.startsWith("h") -> 3_600_000.0
            else -> 1_000.0
        }
        return (value * mult).toLong().coerceAtLeast(0L)
    }

    /**
     * Formats Gemini / Cloud Transcription HTTP errors cleanly with the real API message.
     */
    fun formatGeminiHttpError(
        code: Int,
        httpMessage: String,
        rawBody: String,
        retryAfterHeader: String? = null,
        vararg sensitiveKeys: String
    ): String {
        val serverMsg = extractGeminiErrorMessage(rawBody)
        val realApiMessage = serverMsg
            ?: rawBody.trim().takeIf { it.isNotBlank() }?.take(240)
            ?: httpMessage.trim().takeIf { it.isNotBlank() }
            ?: "HTTP $code"

        val formatted = when (code) {
            400, 401, 403 -> "Invalid key (HTTP $code): $realApiMessage"
            429 -> {
                val retryAfter = extractRetryDelayDisplay(retryAfterHeader, rawBody, serverMsg)
                if (retryAfter != null) {
                    "Quota reached · Retry in $retryAfter: $realApiMessage"
                } else {
                    "Quota reached: $realApiMessage"
                }
            }
            else -> "HTTP $code: $realApiMessage"
        }
        return redactApiKeys(formatted, *sensitiveKeys)
    }
}
