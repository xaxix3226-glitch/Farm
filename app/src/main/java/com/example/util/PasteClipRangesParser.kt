package com.example.util

data class ParsedClipRange(
    val startMs: Long,
    val endMs: Long,
    val label: String? = null
)

data class PasteClipParseResult(
    val ranges: List<ParsedClipRange>,
    val errors: List<String>
)

object PasteClipRangesParser {

    /**
     * Parses lines formatted like:
     * - `0:15-0:45`
     * - `00:15 - 00:45`
     * - `1:02:10–1:03:00`
     * - `0:15-0:45 Intro`
     */
    fun parse(rawText: String, totalDurationMs: Long): PasteClipParseResult {
        if (rawText.isBlank()) {
            return PasteClipParseResult(emptyList(), listOf("Paste one or more mm:ss-mm:ss ranges."))
        }
        val ranges = mutableListOf<ParsedClipRange>()
        val errors = mutableListOf<String>()
        val maxDur = totalDurationMs.coerceAtLeast(1_000L)

        val lines = rawText.lines()
        for ((index, rawLine) in lines.withIndex()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val lineNum = index + 1

            val rangeRegex = Regex("""^(\d+(?::\d{1,2}){1,2})\s*[-–—]\s*(\d+(?::\d{1,2}){1,2})(?:\s+(.*))?$""")
            val match = rangeRegex.matchEntire(trimmed)
            if (match == null) {
                errors.add("Line $lineNum: expected mm:ss-mm:ss (got \"$trimmed\")")
                continue
            }

            val startMs = parseTimestampMs(match.groupValues[1])
            val endMs = parseTimestampMs(match.groupValues[2])
            val label = match.groupValues[3].trim().takeIf { it.isNotBlank() }

            if (startMs == null || endMs == null) {
                errors.add("Line $lineNum: invalid timestamp format.")
                continue
            }
            if (endMs <= startMs) {
                errors.add("Line $lineNum: end must be after start.")
                continue
            }
            if (endMs - startMs < 500L) {
                errors.add("Line $lineNum: clip must be at least 0.5s long.")
                continue
            }
            if (startMs >= maxDur) {
                errors.add("Line $lineNum: starts after video ends.")
                continue
            }

            val clampedEnd = endMs.coerceAtMost(maxDur)
            if (clampedEnd - startMs < 500L) {
                errors.add("Line $lineNum: clip range outside video duration.")
                continue
            }
            ranges.add(ParsedClipRange(startMs = startMs, endMs = clampedEnd, label = label))
        }

        if (ranges.isEmpty() && errors.isEmpty()) {
            errors.add("No timestamp ranges found.")
        }
        return PasteClipParseResult(ranges = ranges, errors = errors)
    }

    fun parseTimestampMs(token: String): Long? {
        val parts = token.trim().split(':')
        if (parts.size !in 2..3) return null
        val nums = parts.map { it.toLongOrNull() ?: return null }
        return when (nums.size) {
            2 -> {
                val mins = nums[0]
                val secs = nums[1]
                if (mins < 0 || secs !in 0..59) return null
                (mins * 60L + secs) * 1000L
            }
            3 -> {
                val hrs = nums[0]
                val mins = nums[1]
                val secs = nums[2]
                if (hrs < 0 || mins !in 0..59 || secs !in 0..59) return null
                (hrs * 3600L + mins * 60L + secs) * 1000L
            }
            else -> null
        }
    }
}
