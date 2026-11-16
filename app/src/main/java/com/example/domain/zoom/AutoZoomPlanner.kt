package com.example.domain.zoom

import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomType
import java.util.UUID

/**
 * Offline, rule-based Auto Zoom Planner.
 * Runs after transcription, tracking the current zoom level and deciding zoom direction.
 * Variety: never repeats the same type more than twice in a row; alternates +/-3% focus offsets.
 * Spacing governed by intensity (Few = 6s, Normal = 3.5s, Lots = 2s).
 * Always returns to 1.0 at least 500ms before clip ends.
 */
object AutoZoomPlanner {

    private val EMPHASIS_WORDS = setOf(
        "never", "always", "secret", "free", "nobody", "crazy", "best", "worst",
        "everything", "huge", "stop", "must", "truth", "insane", "amazing",
        "finally", "money", "win", "fail", "one", "two", "three", "four",
        "five", "six", "seven", "eight", "nine", "ten", "hundred", "thousand", "million"
    )

    fun plan(
        words: List<Word>,
        clipDurationMs: Long,
        settings: ZoomSettings,
        softCapScale: Float = 1.6f
    ): List<ZoomMoment> {
        if (settings.mode == ZoomMode.OFF) {
            return emptyList()
        }

        val cappedScaleLimit = softCapScale.coerceIn(1.0f, 2.0f)
        val minIntervalMs = settings.intensity.minIntervalMs
        val safeClipDuration = clipDurationMs.coerceAtLeast(1000L)
        val endCutoffMs = (safeClipDuration - 500L).coerceAtLeast(500L)

        val visibleWords = words.filter { !it.outsideClip }

        // Fallback: when no transcript is available, place evenly-spaced slow pushes and zoom ins
        if (visibleWords.isEmpty()) {
            return planFallbackMoments(safeClipDuration, settings, cappedScaleLimit)
        }

        val planned = mutableListOf<ZoomMoment>()
        var currentScale = 1.0f
        var lastMomentEndMs = 0L
        var lastType: ZoomType? = null
        var sameTypeStreak = 0
        var focusStep = 0

        // Helper to get alternated focus
        fun nextFocusX(): Float {
            val offset = if (focusStep % 2 == 0) 0.03f else -0.03f
            focusStep++
            return (0.50f + offset).coerceIn(0.1f, 0.9f)
        }

        fun ensureVariety(chosenType: ZoomType): ZoomType {
            return if (chosenType == lastType && sameTypeStreak >= 2) {
                when (chosenType) {
                    ZoomType.ZOOM_IN -> ZoomType.PUNCH
                    ZoomType.PUNCH -> ZoomType.ZOOM_IN
                    ZoomType.SLOW_PUSH -> ZoomType.ZOOM_IN
                    ZoomType.ZOOM_OUT -> ZoomType.PULL_BACK
                    ZoomType.PULL_BACK -> ZoomType.ZOOM_OUT
                }
            } else {
                chosenType
            }
        }

        var i = 0
        var prevWordEnd = 0L

        while (i < visibleWords.size) {
            val word = visibleWords[i]
            val wordText = word.text.trim()
            val cleanLower = wordText.lowercase().replace(Regex("[^a-z0-9]"), "")
            val timeMs = word.startMs

            // Rule: Nothing in the first 400 ms
            if (timeMs < 400L) {
                prevWordEnd = word.endMs
                i++
                continue
            }

            // Rule: Spacing by intensity
            if (timeMs - (planned.lastOrNull()?.startMs ?: -minIntervalMs) < minIntervalMs) {
                prevWordEnd = word.endMs
                i++
                continue
            }

            // Rule: No overlap
            if (timeMs < lastMomentEndMs) {
                prevWordEnd = word.endMs
                i++
                continue
            }

            // Rule: Never schedule after the cutoff (must return to 1.0 at least 500ms before clip ends)
            if (timeMs >= endCutoffMs - 800L) {
                break
            }

            // CHECK (c): Topic or energy change (pause >= 700 ms followed by new sentence) while zoomed in
            val isLongPause = (word.startMs - prevWordEnd) >= 700L
            if (isLongPause && currentScale > 1.04f) {
                val candidateType = ensureVariety(ZoomType.PULL_BACK)
                val duration = 1600L.coerceAtMost(endCutoffMs - timeMs).coerceAtLeast(600L)
                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = timeMs,
                    durationMs = duration,
                    type = candidateType,
                    fromScale = currentScale,
                    toScale = 1.0f,
                    holdMs = 0L,
                    returnToStart = false,
                    focusX = 0.5f,
                    focusY = 0.5f,
                    auto = true,
                    enabled = true
                )
                planned.add(moment)
                currentScale = 1.0f
                lastMomentEndMs = moment.endMs
                if (candidateType == lastType) sameTypeStreak++ else { lastType = candidateType; sameTypeStreak = 1 }
                prevWordEnd = word.endMs
                i++
                continue
            }

            // CHECK (a): Emphasis, punchline, or short strong phrase
            val hasDigits = wordText.any { it.isDigit() }
            val hasPunctuation = wordText.endsWith("?") || wordText.endsWith("!")
            val isEmphasisWord = cleanLower in EMPHASIS_WORDS

            if (hasDigits || hasPunctuation || isEmphasisWord) {
                // Phrase starts 60 ms before the phrase
                val startMs = (word.startMs - 60L).coerceAtLeast(400L)
                val phraseDuration = (word.endMs - word.startMs).coerceAtLeast(300L)
                val holdMs = phraseDuration.coerceIn(400L, 1200L)
                val chosenType = ensureVariety(ZoomType.ZOOM_IN)
                val duration = if (chosenType == ZoomType.PUNCH) 220L else 320L
                val rawTargetScale = if (chosenType == ZoomType.PUNCH) 1.25f else 1.22f
                val targetScale = rawTargetScale.coerceAtMost(cappedScaleLimit).coerceAtLeast(1.02f)

                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = startMs,
                    durationMs = duration,
                    type = chosenType,
                    fromScale = currentScale,
                    toScale = targetScale,
                    holdMs = holdMs,
                    returnToStart = true, // Eases out ~350ms after phrase ends
                    focusX = nextFocusX(),
                    focusY = 0.5f,
                    auto = true,
                    enabled = true
                )

                if (moment.endMs <= endCutoffMs) {
                    planned.add(moment)
                    // returnToStart returns to fromScale
                    lastMomentEndMs = moment.endMs
                    if (chosenType == lastType) sameTypeStreak++ else { lastType = chosenType; sameTypeStreak = 1 }
                }

                prevWordEnd = word.endMs
                i++
                continue
            }

            // CHECK (b): Long stretch (6 to 8 s or more) without emphasis
            val timeSinceLast = timeMs - (planned.lastOrNull()?.endMs ?: 0L)
            if (timeSinceLast >= 6000L && currentScale <= 1.04f) {
                val candidateType = ensureVariety(ZoomType.SLOW_PUSH)
                val duration = 4500L.coerceAtMost(endCutoffMs - timeMs).coerceAtLeast(2000L)
                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = timeMs,
                    durationMs = duration,
                    type = candidateType,
                    fromScale = 1.0f,
                    toScale = 1.08f.coerceAtMost(cappedScaleLimit).coerceAtLeast(1.02f),
                    holdMs = 1000L,
                    returnToStart = true,
                    focusX = nextFocusX(),
                    focusY = 0.5f,
                    auto = true,
                    enabled = true
                )

                if (moment.endMs <= endCutoffMs) {
                    planned.add(moment)
                    lastMomentEndMs = moment.endMs
                    if (candidateType == lastType) sameTypeStreak++ else { lastType = candidateType; sameTypeStreak = 1 }
                }
            }

            prevWordEnd = word.endMs
            i++
        }

        // If no moments were generated (e.g., short or calm clip), provide fallback
        if (planned.isEmpty() && safeClipDuration >= 3000L) {
            return planFallbackMoments(safeClipDuration, settings, cappedScaleLimit)
        }

        return ZoomMath.relinkMoments(planned)
    }

    private fun planFallbackMoments(
        clipDurationMs: Long,
        settings: ZoomSettings,
        cappedScaleLimit: Float = 1.6f
    ): List<ZoomMoment> {
        val intervalMs = settings.intensity.minIntervalMs
        val endCutoffMs = (clipDurationMs - 500L).coerceAtLeast(500L)
        val moments = mutableListOf<ZoomMoment>()
        var cursor = 800L
        var toggle = 0

        while (cursor + 2000L <= endCutoffMs) {
            val isSlow = toggle % 2 == 0
            val type = if (isSlow) ZoomType.SLOW_PUSH else ZoomType.ZOOM_IN
            val duration = if (isSlow) 3500L.coerceAtMost(endCutoffMs - cursor) else 1200L
            val toScale = (if (isSlow) 1.08f else 1.22f).coerceAtMost(cappedScaleLimit).coerceAtLeast(1.02f)
            val focusX = if (toggle % 2 == 0) 0.53f else 0.47f

            val moment = ZoomMoment(
                id = "zoom_${UUID.randomUUID().toString().take(6)}",
                startMs = cursor,
                durationMs = duration,
                type = type,
                fromScale = 1.0f,
                toScale = toScale,
                holdMs = 800L,
                returnToStart = true,
                focusX = focusX,
                focusY = 0.5f,
                auto = true,
                enabled = true
            )

            if (moment.endMs <= endCutoffMs) {
                moments.add(moment)
            }
            cursor += intervalMs
            toggle++
        }

        return ZoomMath.relinkMoments(moments)
    }
}
