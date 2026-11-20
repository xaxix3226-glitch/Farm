package com.example.domain.zoom

import com.example.domain.model.Word
import com.example.domain.model.ZoomIntensity
import com.example.domain.model.ZoomMode
import com.example.domain.model.ZoomMoment
import com.example.domain.model.ZoomSettings
import com.example.domain.model.ZoomStrength
import com.example.domain.model.ZoomType
import java.util.UUID
import kotlin.random.Random

/**
 * Offline, rule-based Auto Zoom Planner.
 * Runs after transcription, tracking the current zoom level and deciding zoom direction.
 * Variety: never repeats the same type more than twice in a row; alternates focus offsets.
 * Spacing governed by intensity (Few = 6s, Normal = 3.5s, Lots = 2s).
 * Always returns to 1.0 at least 500ms before clip ends.
 */
object AutoZoomPlanner {

    const val MIN_VISIBLE_ZOOM_SCALE = 1.12f

    private val EMPHASIS_WORDS = setOf(
        "never", "always", "secret", "free", "nobody", "crazy", "best", "worst",
        "everything", "huge", "stop", "must", "truth", "insane", "amazing",
        "finally", "money", "win", "fail", "one", "two", "three", "four",
        "five", "six", "seven", "eight", "nine", "ten", "hundred", "thousand", "million"
    )

    private fun resolveEffectiveCap(softCapScale: Float): Float {
        return maxOf(MIN_VISIBLE_ZOOM_SCALE, softCapScale.coerceIn(1.0f, 2.0f))
    }

    private fun targetScaleForType(
        type: ZoomType,
        strength: ZoomStrength,
        effectiveCap: Float
    ): Float {
        val raw = when (type) {
            ZoomType.SLOW_PUSH -> when (strength) {
                ZoomStrength.SUBTLE -> 1.12f
                ZoomStrength.MEDIUM -> 1.15f
                ZoomStrength.STRONG -> 1.26f
            }
            ZoomType.ZOOM_IN -> when (strength) {
                ZoomStrength.SUBTLE -> 1.15f
                ZoomStrength.MEDIUM -> 1.25f
                ZoomStrength.STRONG -> 1.40f
            }
            ZoomType.PUNCH -> when (strength) {
                ZoomStrength.SUBTLE -> 1.18f
                ZoomStrength.MEDIUM -> 1.30f
                ZoomStrength.STRONG -> 1.45f
            }
            ZoomType.ZOOM_OUT, ZoomType.PULL_BACK -> when (strength) {
                ZoomStrength.SUBTLE -> 1.15f
                ZoomStrength.MEDIUM -> 1.25f
                ZoomStrength.STRONG -> 1.40f
            }
        }
        return raw.coerceIn(MIN_VISIBLE_ZOOM_SCALE, effectiveCap)
    }

    fun plan(
        words: List<Word>,
        clipDurationMs: Long,
        settings: ZoomSettings,
        softCapScale: Float = 1.6f
    ): List<ZoomMoment> {
        if (settings.mode == ZoomMode.OFF) {
            return emptyList()
        }

        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) {
            // Do not generate fallback zooms automatically when clip has no transcript words.
            return emptyList()
        }

        val effectiveCap = resolveEffectiveCap(softCapScale)
        val minIntervalMs = settings.intensity.minIntervalMs
        val safeClipDuration = clipDurationMs.coerceAtLeast(1000L)
        val endCutoffMs = (safeClipDuration - 500L).coerceAtLeast(500L)

        val planned = mutableListOf<ZoomMoment>()
        var currentScale = 1.0f
        var lastMomentEndMs = 0L
        var lastType: ZoomType? = null
        var sameTypeStreak = 0
        var focusStep = 0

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
                val startScale = maxOf(
                    currentScale,
                    targetScaleForType(candidateType, settings.strength, effectiveCap)
                ).coerceAtMost(effectiveCap.coerceAtLeast(currentScale))
                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = timeMs,
                    durationMs = duration,
                    type = candidateType,
                    fromScale = startScale,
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
                val preferredType = if (hasPunctuation && lastType == ZoomType.ZOOM_IN) {
                    ZoomType.PUNCH
                } else {
                    ZoomType.ZOOM_IN
                }
                val chosenType = ensureVariety(preferredType)
                val duration = if (chosenType == ZoomType.PUNCH) 220L else 360L
                val holdMs = if (chosenType == ZoomType.PUNCH) {
                    phraseDuration.coerceIn(550L, 1200L) // Visible hold/settle at peak
                } else {
                    phraseDuration.coerceIn(450L, 1200L)
                }
                val targetScale = targetScaleForType(chosenType, settings.strength, effectiveCap)

                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = startMs,
                    durationMs = duration,
                    type = chosenType,
                    fromScale = currentScale,
                    toScale = targetScale,
                    holdMs = holdMs,
                    returnToStart = true,
                    focusX = nextFocusX(),
                    focusY = 0.5f,
                    auto = true,
                    enabled = true
                )

                if (moment.endMs <= endCutoffMs) {
                    planned.add(moment)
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
                val targetScale = targetScaleForType(candidateType, settings.strength, effectiveCap)
                val moment = ZoomMoment(
                    id = "zoom_${UUID.randomUUID().toString().take(6)}",
                    startMs = timeMs,
                    durationMs = duration,
                    type = candidateType,
                    fromScale = 1.0f,
                    toScale = targetScale,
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

        return ZoomMath.relinkMoments(planned)
    }

    /**
     * Generates evenly-spaced zooms using [clipId] as the random seed so different clips
     * receive varied zoom types and focus points. Invoked explicitly when requested by the user.
     */
    fun planFallbackMoments(
        clipDurationMs: Long,
        settings: ZoomSettings,
        softCapScale: Float = 1.6f,
        clipId: String = "default"
    ): List<ZoomMoment> {
        if (settings.mode == ZoomMode.OFF) return emptyList()

        val effectiveCap = resolveEffectiveCap(softCapScale)
        val intervalMs = settings.intensity.minIntervalMs
        val safeDuration = clipDurationMs.coerceAtLeast(1000L)
        val endCutoffMs = (safeDuration - 500L).coerceAtLeast(500L)
        val rng = Random(clipId.hashCode().toLong())

        val typePool = listOf(
            ZoomType.ZOOM_IN,
            ZoomType.SLOW_PUSH,
            ZoomType.PUNCH,
            ZoomType.ZOOM_OUT,
            ZoomType.PULL_BACK
        )
        val focusPoints = listOf(
            0.38f to 0.42f,
            0.50f to 0.44f,
            0.62f to 0.42f,
            0.42f to 0.54f,
            0.58f to 0.54f,
            0.50f to 0.50f
        )

        val moments = mutableListOf<ZoomMoment>()
        var cursor = (650L + rng.nextInt(450)).coerceAtMost((endCutoffMs - 1800L).coerceAtLeast(450L))
        var lastType: ZoomType? = null
        var streak = 0

        while (cursor + 1800L <= endCutoffMs) {
            val candidates = typePool.filter { !(it == lastType && streak >= 2) }
            val chosenType = candidates[rng.nextInt(candidates.size)]
            val (fx, fy) = focusPoints[rng.nextInt(focusPoints.size)]
            val targetScale = targetScaleForType(chosenType, settings.strength, effectiveCap)

            val moment = when (chosenType) {
                ZoomType.SLOW_PUSH -> {
                    val maxMove = (endCutoffMs - cursor - 900L).coerceAtLeast(1400L)
                    val dur = 3000L.coerceAtMost(maxMove)
                    ZoomMoment(
                        id = "zoom_${UUID.randomUUID().toString().take(6)}",
                        startMs = cursor,
                        durationMs = dur,
                        type = ZoomType.SLOW_PUSH,
                        fromScale = 1.0f,
                        toScale = targetScale,
                        holdMs = 700L,
                        returnToStart = true,
                        focusX = fx,
                        focusY = fy,
                        auto = true,
                        enabled = true
                    )
                }
                ZoomType.PUNCH -> {
                    ZoomMoment(
                        id = "zoom_${UUID.randomUUID().toString().take(6)}",
                        startMs = cursor,
                        durationMs = 220L,
                        type = ZoomType.PUNCH,
                        fromScale = 1.0f,
                        toScale = targetScale,
                        holdMs = 750L,
                        returnToStart = true,
                        focusX = fx,
                        focusY = fy,
                        auto = true,
                        enabled = true
                    )
                }
                ZoomType.ZOOM_IN -> {
                    ZoomMoment(
                        id = "zoom_${UUID.randomUUID().toString().take(6)}",
                        startMs = cursor,
                        durationMs = 450L,
                        type = ZoomType.ZOOM_IN,
                        fromScale = 1.0f,
                        toScale = targetScale,
                        holdMs = 750L,
                        returnToStart = true,
                        focusX = fx,
                        focusY = fy,
                        auto = true,
                        enabled = true
                    )
                }
                ZoomType.ZOOM_OUT -> {
                    val dur = 1400L.coerceAtMost((endCutoffMs - cursor).coerceAtLeast(800L))
                    ZoomMoment(
                        id = "zoom_${UUID.randomUUID().toString().take(6)}",
                        startMs = cursor,
                        durationMs = dur,
                        type = ZoomType.ZOOM_OUT,
                        fromScale = targetScale,
                        toScale = 1.0f,
                        holdMs = 0L,
                        returnToStart = false,
                        focusX = fx,
                        focusY = fy,
                        auto = true,
                        enabled = true
                    )
                }
                ZoomType.PULL_BACK -> {
                    val dur = 1800L.coerceAtMost((endCutoffMs - cursor).coerceAtLeast(900L))
                    ZoomMoment(
                        id = "zoom_${UUID.randomUUID().toString().take(6)}",
                        startMs = cursor,
                        durationMs = dur,
                        type = ZoomType.PULL_BACK,
                        fromScale = targetScale,
                        toScale = 1.0f,
                        holdMs = 0L,
                        returnToStart = false,
                        focusX = fx,
                        focusY = fy,
                        auto = true,
                        enabled = true
                    )
                }
            }

            if (moment.endMs <= endCutoffMs) {
                moments.add(moment)
                cursor = maxOf(cursor + intervalMs, moment.endMs + 250L)
                if (chosenType == lastType) streak++ else { lastType = chosenType; streak = 1 }
            } else {
                cursor += intervalMs
            }
        }

        return ZoomMath.relinkMoments(moments)
    }
}
