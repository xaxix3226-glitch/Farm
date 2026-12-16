package com.example.domain.caption

import com.example.domain.model.ActiveWordMode
import com.example.domain.model.AnimationSpeed
import com.example.domain.model.CaptionBehaviorSettings
import com.example.domain.model.CaptionGroupMode
import com.example.domain.model.CaptionStyleOverrides
import com.example.domain.model.CaptionTemplate
import com.example.domain.model.DisplayMode
import com.example.domain.model.EntryAnimation
import com.example.domain.model.ExitAnimation
import com.example.domain.model.GroupEntryAnimation
import com.example.domain.model.HighlightTransitionMode
import com.example.domain.model.ManualBreaks
import com.example.domain.model.Word
import com.example.domain.model.WordEntryAnimation
import com.example.domain.model.WordRevealMode
import androidx.core.graphics.ColorUtils
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

data class WordTimelineState(
    val wordIndex: Int,
    val visible: Boolean,
    val alpha: Float,
    val scale: Float,
    val translateY: Float,
    val translateX: Float,
    val wipeFraction: Float,
    val isActive: Boolean,
    val animProgress: Float,
    val effectiveStartMs: Long,
    val effectiveEndMs: Long,
    val visibleCharCount: Int? = null,
    val showTypewriterCursor: Boolean = false,
    val wobbleDeg: Float = 0f,
    val glowAlpha: Float = 0f,
    val gradientAlpha: Float = 0f,
    val karaokeFillFraction: Float = 0f,
    val colorBlendFraction: Float = 1f,
    val blurWidthFraction: Float = 0f,
    val underlineFraction: Float = 0f,
    val multiGlowProgress: Float = 0f,
    val glitchActiveCharIndices: Set<Int> = emptySet(),
    val isDoneTyping: Boolean = false,
    val glitchRgbOffsetFraction: Float = 0f,
    val motionColorArgb: Int? = null
)

data class GroupTimelineState(
    val activeWordIndex: Int,
    val isGroupVisible: Boolean,
    val groupAlpha: Float,
    val groupScale: Float,
    val groupTranslateY: Float,
    val groupWipeFraction: Float,
    val wordStates: List<WordTimelineState>,
    val prevActiveWordIndex: Int = -1,
    val slidingBoxProgress: Float = 1f,
    val haloScale: Float = 1f,
    val haloAlpha: Float = 1f,
    val textBlurWidthFraction: Float = 0f,
    val spotlightOpacity: Float = 0f,
    val slidingBoxTimeSinceActiveMs: Long = 0L
)

data class CaptionTimingViolation(
    val wordText: String,
    val timeMs: Long,
    val rule: String,
    val details: String
)

data class CaptionTimingCheckResult(
    val clipTitle: String,
    val templateId: String,
    val templateName: String,
    val wordCount: Int,
    val groupCount: Int,
    val checkedSampleCount: Int,
    val hasTranscript: Boolean,
    val violations: List<CaptionTimingViolation>
)

/**
 * Pure, stateless, deterministic caption timeline sequencer shared by preview, export, and diagnostics.
 * Holds zero mutable state between frames.
 */
object CaptionTimeline {

    private const val TYPED_KEY_POP_MS = 150L
    private const val POP_ACTIVE_SCALE = 1.15f
    private const val POP_EASE_BACK_MS = 120L
    private const val MAX_TRANSITION_MS = 200L

    private data class MotionEffectDelta(
        val alphaMult: Float = 1f,
        val scaleMult: Float = 1f,
        val dx: Float = 0f,
        val dy: Float = 0f,
        val glitchRgbOffsetFraction: Float = 0f,
        val motionColorArgb: Int? = null
    )

    private fun computeMotionEffectDelta(
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides?,
        timeMs: Long,
        wordIndex: Int,
        behavior: CaptionBehaviorSettings? = null
    ): MotionEffectDelta {
        val motionId = behavior?.motionEffectId ?: overrides?.motionEffectId
        if (motionId.isNullOrBlank() || motionId == "none") return MotionEffectDelta()

        val intensity = (behavior?.motionIntensity ?: overrides?.motionIntensity ?: 70f).coerceIn(0f, 100f)
        val amp = intensity / 70f
        val tSec = timeMs.toFloat() * 0.001f

        return when (motionId) {
            "wave" -> MotionEffectDelta(
                dy = 0.007f * amp * sin(tSec * 5.2f + wordIndex * 0.85f)
            )
            "float_drift" -> MotionEffectDelta(
                dx = 0.005f * amp * sin(tSec * 2.1f + wordIndex * 0.6f),
                dy = 0.0045f * amp * cos(tSec * 1.7f + wordIndex * 0.45f)
            )
            "pulse" -> MotionEffectDelta(
                scaleMult = 1.0f + (0.06f * amp) * sin(tSec * 8f + wordIndex * 0.5f)
            )
            "bounce" -> MotionEffectDelta(
                dy = -abs(sin(tSec * 6.5f + wordIndex * 0.7f)) * (0.011f * amp)
            )
            "flicker" -> {
                val wave = 0.5f + 0.5f * sin(tSec * 22f + wordIndex * 0.9f)
                MotionEffectDelta(
                    alphaMult = (1f - 0.38f * amp * (1f - wave)).coerceIn(0.15f, 1f)
                )
            }
            "jitter" -> MotionEffectDelta(
                dx = (0.0035f * amp) * sin(tSec * 42f + wordIndex * 1.7f),
                dy = (0.0025f * amp) * cos(tSec * 50f + wordIndex * 2.3f)
            )
            "shake" -> MotionEffectDelta(
                dx = (0.006f * amp) * sin(tSec * 34f + wordIndex * 1.3f)
            )
            "glitch_rgb" -> {
                val phase = (timeMs + wordIndex * 90L) % 380L
                val shift = if (phase < 95L) 0.008f * amp else 0f
                MotionEffectDelta(glitchRgbOffsetFraction = shift)
            }
            "strobe" -> {
                val off = ((timeMs / 85L + wordIndex) % 2L) == 1L
                MotionEffectDelta(
                    alphaMult = if (off) (1f - 0.75f * amp).coerceIn(0.10f, 1f) else 1f
                )
            }
            "rainbow" -> {
                val hue = (((timeMs.toFloat() * 0.14f) + wordIndex * 52f) % 360f + 360f) % 360f
                val argb = ColorUtils.HSLToColor(floatArrayOf(hue, 0.95f, 0.62f))
                MotionEffectDelta(motionColorArgb = argb)
            }
            else -> MotionEffectDelta()
        }
    }

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    /** Exact cubic-bezier(0.16, 1, 0.3, 1) specified across all 3 PDFs. */
    fun pdfEaseOut(t: Float): Float = solveCubicBezier(0.16f, 1f, 0.3f, 1f, t)

    /** Exact cubic-bezier(0.65, 0, 0.35, 1) specified across all 3 PDFs. */
    fun pdfEaseInOut(t: Float): Float = solveCubicBezier(0.65f, 0f, 0.35f, 1f, t)

    private fun cubicBezierCoord(u: Float, p1: Float, p2: Float): Float {
        val inv = 1f - u
        return 3f * inv * inv * u * p1 + 3f * inv * u * u * p2 + u * u * u
    }

    private fun solveCubicBezier(x1: Float, y1: Float, x2: Float, y2: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        if (clamped <= 0f) return 0f
        if (clamped >= 1f) return 1f
        var lo = 0f
        var hi = 1f
        for (i in 0 until 18) {
            val mid = (lo + hi) * 0.5f
            val x = cubicBezierCoord(mid, x1, x2)
            if (x < clamped) lo = mid else hi = mid
        }
        return cubicBezierCoord((lo + hi) * 0.5f, y1, y2).coerceIn(0f, 1.5f)
    }

    fun wordStatesAt(
        group: CaptionGroup,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides? = null,
        timeMs: Long,
        keyWordIndicesInGroup: Set<Int>? = null,
        behavior: CaptionBehaviorSettings? = null
    ): GroupTimelineState {
        if (group.words.isEmpty()) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = emptyList()
            )
        }

        if (template.id == BuiltInTemplates.BUILD_UP_FADE_ID) {
            return evaluateBuildUpFadeWordStatesAt(group, template, overrides, timeMs, behavior)
        }

        if (template.id == BuiltInTemplates.CLEAN_SUBTITLE_ID ||
            template.id == BuiltInTemplates.TIGHT_WORD_ID
        ) {
            return evaluateInstantStaticWordStatesAt(group, overrides, timeMs, behavior)
        }

        if (behavior == null && template.usesPdfTimingSpec) {
            return evaluatePdfWordStatesAt(group, template, overrides, timeMs)
        }

        val wordSyncMs = behavior?.syncMs ?: overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, effectiveStarts[k - 1] + 130L)
            }
            effectiveEnds[k] = maxOf(w.endMs + wordSyncMs, effectiveStarts[k] + 150L)
        }

        // Hard Rule: Nothing animates or is visible outside its group's [startMs, endMs] window
        if (timeMs < groupStart || timeMs > groupEnd) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = group.words.indices.map { k ->
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = effectiveStarts[k],
                        effectiveEndMs = effectiveEnds[k]
                    )
                }
            )
        }

        var activeWordIndex = -1
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }
        val prevActiveWordIndex = if (activeWordIndex > 0) activeWordIndex - 1 else -1

        val speedMultiplier = (behavior?.animationSpeed ?: overrides?.animationSpeed ?: AnimationSpeed.NORMAL).multiplier
        val isSingleWordMode = if (behavior != null) {
            behavior.groupMode == CaptionGroupMode.SINGLE_WORD || behavior.wordsPerCaption == 1
        } else {
            template.groupMode == CaptionGroupMode.SINGLE_WORD || overrides?.maxWordsPerGroup == 1
        }
        val resolvedReveal = when {
            isSingleWordMode -> WordRevealMode.WORD_BY_WORD
            behavior != null -> behavior.wordReveal
            else -> overrides?.wordReveal ?: template.wordReveal
        }
        val resolvedWordEntry = behavior?.wordEntry ?: overrides?.wordEntry ?: template.wordEntry
        val resolvedGroupEntry = behavior?.groupEntry ?: overrides?.entryAnimation ?: template.groupEntry
        val resolvedExitAnim = behavior?.exitAnimation ?: overrides?.exitAnimation ?: template.exitAnimation
        val resolvedActiveWordMode = overrides?.activeWordStyle ?: template.activeWord

        // Level (a): Group container entry & exit animation (always eased, <= 200ms at normal speed)
        val rawEntryMs = behavior?.entryMs ?: template.entryMs
        val groupEntryDurMs = (rawEntryMs * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        val elapsedGroupMs = (timeMs - groupStart).coerceAtLeast(0L)
        val rawEntryFrac = if (groupEntryDurMs > 0L) {
            (elapsedGroupMs.toFloat() / groupEntryDurMs.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val groupEntryFrac = easeOutCubic(rawEntryFrac)

        var groupAlpha = 1.0f
        var groupScale = 1.0f
        var groupTranslateY = 0.0f
        var groupWipeFraction = 1.0f

        when (resolvedGroupEntry) {
            GroupEntryAnimation.FADE -> {
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SOFT_POP -> {
                groupScale = 0.90f + 0.10f * groupEntryFrac
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.SLIDE_UP -> {
                groupTranslateY = (1f - groupEntryFrac) * 0.020f
                groupAlpha = groupEntryFrac
            }
            GroupEntryAnimation.BOUNCE -> {
                groupTranslateY = -sin(groupEntryFrac * PI.toFloat()) * 0.016f
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.WIPE -> {
                groupWipeFraction = groupEntryFrac
                groupAlpha = 1.0f
            }
            GroupEntryAnimation.NONE -> Unit
        }

        val rawExitMs = behavior?.exitMs ?: template.exitMs
        val exitDurMs = (rawExitMs * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        if (exitDurMs > 0L && resolvedExitAnim == ExitAnimation.FADE) {
            val remainingMs = groupEnd - timeMs
            if (remainingMs in 0L..exitDurMs) {
                val rawRem = (remainingMs.toFloat() / exitDurMs.toFloat()).coerceIn(0f, 1f)
                groupAlpha *= easeOutCubic(rawRem)
            }
        }
        groupAlpha = groupAlpha.coerceIn(0f, 1f)

        val resolvedTransition = behavior?.highlightTransition ?: overrides?.highlightTransition

        // Sliding active-word pill interpolation (#3 Boxed Highlight)
        val slidingBoxProgress = when {
            resolvedTransition == HighlightTransitionMode.INSTANT -> 1f
            resolvedTransition == HighlightTransitionMode.SMOOTH -> 1f
            behavior == null && template.slidingActiveBoxMs > 0L && activeWordIndex >= 0 && prevActiveWordIndex >= 0 -> {
                val slideDur = (template.slidingActiveBoxMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                val sinceActive = (timeMs - effectiveStarts[activeWordIndex]).coerceAtLeast(0L)
                easeOutCubic((sinceActive.toFloat() / slideDur.toFloat()).coerceIn(0f, 1f))
            }
            else -> 1f
        }

        val isStackedKeyWord = behavior == null && (template.stackedKeyWord || template.id == "stacked_key_word" || template.id == "typographic")
        val resolvedKeyIndices: Set<Int> = if (isStackedKeyWord) {
            keyWordIndicesInGroup ?: resolveGroupLocalTypographicKeys(group)
        } else {
            emptySet()
        }

        val defaultEntryDur = if (behavior == null && resolvedWordEntry == WordEntryAnimation.SLIDE_UP && template.wordSlideUpPx > 0f) {
            140L
        } else {
            resolvedWordEntry.durationMs
        }
        val wordEntryDurMs = (defaultEntryDur * speedMultiplier).toLong().coerceAtMost(MAX_TRANSITION_MS)
        val popEaseBackDurMs = (POP_EASE_BACK_MS * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
        val isTypewriter = behavior == null && (template.typewriterEffect || template.displayMode == DisplayMode.TYPEWRITER || template.id == "typewriter")
        val typewriterCursorOn = isTypewriter && ((timeMs / 450L) % 2L == 0L)

        // Level (b): Per-word reveal & active word state
        val states = ArrayList<WordTimelineState>(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val wStart = effectiveStarts[k]
            val wEnd = effectiveEnds[k]
            val isWordActive = (k == activeWordIndex)

            val visible = when {
                isSingleWordMode -> isWordActive && timeMs >= wStart
                resolvedReveal == WordRevealMode.WORD_BY_WORD -> timeMs >= wStart
                else -> true
            }

            if (!visible) {
                states.add(
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = wStart,
                        effectiveEndMs = wEnd
                    )
                )
                continue
            }

            var wordAlpha = 1f
            var wordScale = 1f
            var wordTranslateY = 0f
            var wordTranslateX = 0f
            var wordWipe = 1f
            var wordProgress = 0f
            var visibleCharCount: Int? = null
            var showTypewriterCursor = false
            var wordWobbleDeg = 0f

            // 1. Template per-word reveal animation (Typewriter or WORD_BY_WORD / SINGLE_WORD)
            val nonEmojiCount = countNonEmojiGraphemes(w.text)
            if (isTypewriter) {
                if (nonEmojiCount == 0) {
                    visibleCharCount = null
                    wordProgress = 1f
                    showTypewriterCursor = false
                } else {
                    val rawTypeEndMs = if (k < group.words.lastIndex) {
                        maxOf(effectiveStarts[k + 1], wStart + 1L)
                    } else {
                        maxOf(wEnd, wStart + 1L)
                    }
                    val typeEndMs = minOf(rawTypeEndMs, maxOf(groupEnd, wStart + 1L))
                    val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
                    val typeDurMs = (typeEndMs - wStart).coerceAtLeast(1L)
                    val frac = (elapsedWordMs.toFloat() / typeDurMs.toFloat()).coerceIn(0f, 1f)
                    val len = countGraphemes(w.text).coerceAtLeast(1)
                    visibleCharCount = kotlin.math.ceil(frac * len).toInt().coerceIn(1, len)
                    wordProgress = frac
                    val finishedTypingGroup = (k == group.words.lastIndex && timeMs >= typeEndMs)
                    showTypewriterCursor = isWordActive && !finishedTypingGroup && typewriterCursorOn
                }
            } else if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
                wordProgress = if (wordEntryDurMs <= 0L) {
                    1f
                } else {
                    (elapsedWordMs.toFloat() / wordEntryDurMs.toFloat()).coerceIn(0f, 1f)
                }
                val eased = easeOutCubic(wordProgress)

                when (resolvedWordEntry) {
                    WordEntryAnimation.NONE -> Unit
                    WordEntryAnimation.FADE -> {
                        wordAlpha *= eased
                    }
                    WordEntryAnimation.POP -> {
                        if (behavior != null || resolvedActiveWordMode != ActiveWordMode.SCALE) {
                            val startScale = if (behavior == null && template.entryStartScale < 0.99f) template.entryStartScale else 0.80f
                            val peakScale = if (behavior == null && template.entryBounce) 1.04f else 1.06f
                            val popCurve = if (wordProgress < 0.65f) {
                                val t = easeOutCubic(wordProgress / 0.65f)
                                startScale + (peakScale - startScale) * t
                            } else {
                                val t = easeOutCubic((wordProgress - 0.65f) / 0.35f)
                                peakScale - (peakScale - 1.0f) * t
                            }
                            wordScale *= popCurve
                        }
                        wordAlpha *= easeOutCubic((wordProgress * 2.5f).coerceIn(0f, 1f))
                    }
                    WordEntryAnimation.SLIDE_UP -> {
                        val slideOffsetNorm = if (behavior == null && template.wordSlideUpPx > 0f) {
                            template.wordSlideUpPx / 1920f
                        } else {
                            0.008f
                        }
                        wordTranslateY += (1f - eased) * slideOffsetNorm
                        wordAlpha *= eased
                    }
                    WordEntryAnimation.BOUNCE -> {
                        wordTranslateY += -sin(eased * PI.toFloat()) * 0.014f
                        wordAlpha *= easeOutCubic((wordProgress * 3f).coerceIn(0f, 1f))
                    }
                    WordEntryAnimation.WIPE -> {
                        wordWipe = eased
                    }
                }
            }

            // 2. Active-word SCALE boost (Bold Outline 1.12x / Pop Scale 1.30x -> 1.25x -> 1.0x)
            if (behavior == null && resolvedActiveWordMode == ActiveWordMode.SCALE) {
                val restScale = if (template.activePopScale > 1.01f) template.activePopScale else POP_ACTIVE_SCALE
                val peakScale = maxOf(restScale, template.activeOvershootScale)
                val popDur = (template.activePopMs * speedMultiplier).toLong().coerceIn(40L, MAX_TRANSITION_MS)
                if (isWordActive) {
                    val sinceActive = (timeMs - wStart).coerceAtLeast(0L)
                    val pFrac = (sinceActive.toFloat() / popDur.toFloat()).coerceIn(0f, 1f)
                    wordScale *= if (peakScale > restScale + 0.005f) {
                        if (pFrac < 0.60f) {
                            val t = easeOutCubic(pFrac / 0.60f)
                            1.0f + (peakScale - 1.0f) * t
                        } else {
                            val t = easeOutCubic((pFrac - 0.60f) / 0.40f)
                            peakScale - (peakScale - restScale) * t
                        }
                    } else {
                        1.0f + (restScale - 1.0f) * easeOutCubic(pFrac)
                    }
                    wordProgress = maxOf(wordProgress, pFrac)
                } else if (k < activeWordIndex && k < group.words.lastIndex) {
                    val nextStart = effectiveStarts[k + 1]
                    val sinceNext = timeMs - nextStart
                    if (sinceNext in 0L..popEaseBackDurMs) {
                        val backFrac = (sinceNext.toFloat() / popEaseBackDurMs.toFloat()).coerceIn(0f, 1f)
                        val easedBack = easeOutCubic(backFrac)
                        wordScale *= (restScale - (restScale - 1.0f) * easedBack)
                    }
                }
            }

            // 3. Stacked Key Word: key word pops 0.80x -> 1.0x eased over 150ms at its own start; connecting words fade gently
            if (isStackedKeyWord && k in resolvedKeyIndices) {
                val popDurMs = (template.activePopMs.coerceIn(80L, MAX_TRANSITION_MS) * speedMultiplier).toLong().coerceAtLeast(1L)
                val popProg = if (timeMs < wStart) {
                    0f
                } else {
                    easeOutCubic(((timeMs - wStart).toFloat() / popDurMs.toFloat()).coerceIn(0f, 1f))
                }
                val startScale = template.entryStartScale.coerceIn(0.75f, 0.98f)
                wordScale *= (startScale + (1.0f - startScale) * popProg)
                wordProgress = maxOf(wordProgress, popProg)
            }

            // 4. Damped Wobble (#14 Retro Comic +/-3 deg on entry/activation)
            if (behavior == null && template.wobbleDeg > 0f && template.wobbleMs > 0L && timeMs >= wStart) {
                val wobbleDur = (template.wobbleMs * speedMultiplier).toLong().coerceIn(40L, MAX_TRANSITION_MS)
                val elapsed = (timeMs - wStart).coerceAtLeast(0L)
                if (elapsed <= wobbleDur) {
                    val prog = (elapsed.toFloat() / wobbleDur.toFloat()).coerceIn(0f, 1f)
                    wordWobbleDeg = sin(prog * 2f * PI.toFloat()) * (1f - prog) * template.wobbleDeg
                    wordProgress = maxOf(wordProgress, prog)
                }
            }

            // 5. Color crossfade / hard-cut / karaoke sweep / glow / gradient progress
            val colorBlendFraction = if (isWordActive) {
                when {
                    resolvedTransition == HighlightTransitionMode.INSTANT -> 1f
                    resolvedTransition == HighlightTransitionMode.SMOOTH -> {
                        val smoothDur = (120L * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                        pdfEaseOut(((timeMs - wStart).coerceAtLeast(0L).toFloat() / smoothDur.toFloat()).coerceIn(0f, 1f))
                    }
                    behavior == null && template.hardCutMs > 0L -> {
                        val cutDur = (template.hardCutMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                        if ((timeMs - wStart) >= 0L) easeOutCubic(((timeMs - wStart).toFloat() / cutDur.toFloat()).coerceIn(0f, 1f)) else 1f
                    }
                    behavior == null && template.wordFadeBetweenMs > 0L -> {
                        val fadeDur = (template.wordFadeBetweenMs * speedMultiplier).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                        easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f))
                    }
                    else -> {
                        val quickFade = (85L * speedMultiplier).toLong().coerceAtLeast(1L)
                        easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / quickFade.toFloat()).coerceIn(0f, 1f))
                    }
                }
            } else {
                1f
            }

            val karaokeFillFraction = if (template.karaokeSweep) {
                when {
                    timeMs < wStart -> 0f
                    isWordActive -> {
                        val sweepEnd = if (k < group.words.lastIndex) {
                            minOf(effectiveStarts[k + 1], maxOf(wEnd, wStart + 60L))
                        } else {
                            maxOf(wEnd, wStart + 80L)
                        }
                        val dur = (sweepEnd - wStart).coerceAtLeast(1L)
                        ((timeMs - wStart).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    }
                    k < activeWordIndex -> 1f
                    else -> 0f
                }
            } else {
                0f
            }

            val glowAlpha = if (!template.activeGlowOnly) {
                1f
            } else if (isWordActive) {
                val glowFadeIn = (120L * speedMultiplier).toLong().coerceAtLeast(1L)
                easeOutCubic(((timeMs - wStart).coerceAtLeast(0L).toFloat() / glowFadeIn.toFloat()).coerceIn(0f, 1f))
            } else if (k < activeWordIndex && k < group.words.lastIndex) {
                val sinceNext = (timeMs - effectiveStarts[k + 1]).coerceAtLeast(0L)
                val glowFadeOut = (100L * speedMultiplier).toLong().coerceAtLeast(1L)
                (1f - easeOutCubic((sinceNext.toFloat() / glowFadeOut.toFloat()).coerceIn(0f, 1f))).coerceIn(0f, 1f)
            } else {
                0f
            }

            val gradientAlpha = if (template.gradientTopColor != null && template.gradientBottomColor != null && isWordActive) {
                colorBlendFraction
            } else {
                0f
            }

            // 6. Explicit per-word WordStyle.entryAnimation & WordStyle.animationSpeed
            val wsAnim = w.style?.entryAnimation ?: EntryAnimation.NONE
            if (wsAnim != EntryAnimation.NONE) {
                val wsSpeedMult = (w.style?.animationSpeed ?: behavior?.animationSpeed ?: (overrides?.animationSpeed ?: AnimationSpeed.NORMAL)).multiplier
                val baseDur = when (wsAnim) {
                    EntryAnimation.FADE -> 140L
                    EntryAnimation.POP_IN -> 160L
                    EntryAnimation.SLIDE_UP -> 140L
                    EntryAnimation.BOUNCE -> 180L
                    EntryAnimation.SHAKE -> 180L
                    EntryAnimation.ZOOM_IN -> 160L
                    EntryAnimation.NONE -> 0L
                }
                val wsDurMs = (baseDur * wsSpeedMult).toLong().coerceIn(1L, MAX_TRANSITION_MS)
                val wsProg = if (timeMs < wStart) {
                    0f
                } else {
                    ((timeMs - wStart).toFloat() / wsDurMs.toFloat()).coerceIn(0f, 1f)
                }
                if (timeMs >= wStart) {
                    wordProgress = maxOf(wordProgress, wsProg)
                    val easedWs = easeOutCubic(wsProg)
                    when (wsAnim) {
                        EntryAnimation.POP_IN -> {
                            if (behavior != null || resolvedActiveWordMode != ActiveWordMode.SCALE) {
                                wordScale *= if (resolvedReveal == WordRevealMode.WORD_BY_WORD) {
                                    1.0f + 0.14f * sin(easedWs * PI.toFloat())
                                } else {
                                    1.0f + 0.22f * sin(easedWs * PI.toFloat())
                                }
                            }
                        }
                        EntryAnimation.ZOOM_IN -> {
                            if (behavior != null || resolvedActiveWordMode != ActiveWordMode.SCALE) {
                                wordScale *= (1.0f + 0.25f * sin(easedWs * PI.toFloat()))
                            }
                        }
                        EntryAnimation.BOUNCE -> {
                            wordTranslateY += -sin(easedWs * PI.toFloat()) * 0.016f
                        }
                        EntryAnimation.SHAKE -> {
                            wordTranslateX += sin(wsProg * 4f * PI.toFloat()) * (1f - wsProg) * 0.012f
                        }
                        EntryAnimation.FADE -> {
                            wordAlpha *= easedWs
                        }
                        EntryAnimation.SLIDE_UP -> {
                            wordTranslateY += (1f - easedWs) * 0.016f
                            wordAlpha *= (0.25f + 0.75f * easedWs)
                        }
                        EntryAnimation.NONE -> Unit
                    }
                } else if (wsAnim == EntryAnimation.FADE) {
                    wordAlpha = 0f
                }
            }

            var combinedAlpha = (groupAlpha * wordAlpha).coerceIn(0f, 1f)
            val combinedWipe = minOf(groupWipeFraction, wordWipe).coerceIn(0f, 1f)

            // 7. Layer 7 Motion Effect (applied after template animation only when word has started)
            var glitchRgbOffsetFraction = 0f
            var motionColorArgb: Int? = null
            if (timeMs >= wStart) {
                val delta = computeMotionEffectDelta(template, overrides, timeMs, k, behavior)
                combinedAlpha = (combinedAlpha * delta.alphaMult).coerceIn(0f, 1f)
                wordScale *= delta.scaleMult
                wordTranslateX += delta.dx
                wordTranslateY += delta.dy
                glitchRgbOffsetFraction = delta.glitchRgbOffsetFraction
                motionColorArgb = delta.motionColorArgb
            }

            states.add(
                WordTimelineState(
                    wordIndex = k,
                    visible = true,
                    alpha = combinedAlpha,
                    scale = wordScale,
                    translateY = wordTranslateY,
                    translateX = wordTranslateX,
                    wipeFraction = combinedWipe,
                    isActive = isWordActive,
                    animProgress = wordProgress,
                    effectiveStartMs = wStart,
                    effectiveEndMs = wEnd,
                    visibleCharCount = visibleCharCount,
                    showTypewriterCursor = showTypewriterCursor,
                    wobbleDeg = wordWobbleDeg,
                    glowAlpha = glowAlpha,
                    gradientAlpha = gradientAlpha,
                    karaokeFillFraction = karaokeFillFraction,
                    colorBlendFraction = colorBlendFraction,
                    glitchRgbOffsetFraction = glitchRgbOffsetFraction,
                    motionColorArgb = motionColorArgb
                )
            )
        }

        return GroupTimelineState(
            activeWordIndex = activeWordIndex,
            isGroupVisible = true,
            groupAlpha = groupAlpha,
            groupScale = groupScale,
            groupTranslateY = groupTranslateY,
            groupWipeFraction = groupWipeFraction,
            wordStates = states,
            prevActiveWordIndex = prevActiveWordIndex,
            slidingBoxProgress = slidingBoxProgress
        )
    }

    private fun evaluatePdfWordStatesAt(
        group: CaptionGroup,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides?,
        timeMs: Long
    ): GroupTimelineState {
        val wordSyncMs = overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)
        val contentEnd = (group.contentEndMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, effectiveStarts[k - 1] + 1L)
            }
            effectiveEnds[k] = maxOf(w.endMs + wordSyncMs, effectiveStarts[k] + 1L)
        }

        if (timeMs < groupStart || timeMs > groupEnd) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = group.words.indices.map { k ->
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = effectiveStarts[k],
                        effectiveEndMs = effectiveEnds[k]
                    )
                }
            )
        }

        var activeWordIndex = -1
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }
        val prevActiveWordIndex = if (activeWordIndex > 0) activeWordIndex - 1 else -1

        val isSingleWordMode = template.groupMode == CaptionGroupMode.SINGLE_WORD ||
            overrides?.maxWordsPerGroup == 1
        val resolvedReveal = if (isSingleWordMode) {
            WordRevealMode.WORD_BY_WORD
        } else {
            overrides?.wordReveal ?: template.wordReveal
        }

        // Compute exit fade factor if this group has a fade window
        var exitFadeProgress = 0f
        if (group.hasExitFade && group.exitFadeStartMs != null) {
            val fadeStart = group.exitFadeStartMs + extraGroupSyncMs
            val fadeDur = (template.exitFadeMs ?: (groupEnd - fadeStart)).coerceAtLeast(1L)
            if (timeMs > fadeStart) {
                exitFadeProgress = ((timeMs - fadeStart).toFloat() / fadeDur.toFloat()).coerceIn(0f, 1f)
            }
        }
        val exitAlphaMultiplier = (1f - exitFadeProgress).coerceIn(0f, 1f)

        // Halo (#12 Navy on White Halo)
        var haloScale = 1f
        var haloAlpha = 1f
        var textBlurWidthFraction = 0f
        var groupAlpha = exitAlphaMultiplier
        if (template.haloEnabled) {
            val elapsed = (timeMs - groupStart).coerceAtLeast(0L)
            val enterDur = template.haloEnterMs.coerceAtLeast(1L)
            val p = pdfEaseOut((elapsed.toFloat() / enterDur.toFloat()).coerceIn(0f, 1f))
            haloScale = p
            haloAlpha = exitAlphaMultiplier
            groupAlpha = (p * exitAlphaMultiplier).coerceIn(0f, 1f)
            textBlurWidthFraction = (template.haloBlurWidthFraction * (1f - p)).coerceAtLeast(0f)
        }

        val resolvedTransition = overrides?.highlightTransition

        // Sliding box (#4 Green Box Highlight)
        val slidingBoxTimeSinceActiveMs = if (activeWordIndex >= 0 && prevActiveWordIndex >= 0) {
            (timeMs - effectiveStarts[activeWordIndex]).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val slidingBoxProgress = when {
            resolvedTransition == HighlightTransitionMode.INSTANT -> 1f
            resolvedTransition == HighlightTransitionMode.SMOOTH -> 1f
            template.slidingActiveBoxMs > 0L && activeWordIndex >= 0 && prevActiveWordIndex >= 0 -> {
                val raw = (slidingBoxTimeSinceActiveMs.toFloat() / template.slidingActiveBoxMs.toFloat()).coerceIn(0f, 1f)
                if (template.slidingBoxUseEaseInOut) pdfEaseInOut(raw) else pdfEaseOut(raw)
            }
            else -> 1f
        }

        val isTypewriter = template.typewriterEffect && template.typewriterStartWithZeroChars
        val isGlitch = template.glitchRevealMinMsPerChar > 0L
        val blinkHalfCycle = template.typewriterCursorBlinkMs.coerceAtLeast(1L)
        val cursorOn = isTypewriter && (((timeMs - groupStart) / blinkHalfCycle) % 2L == 0L)

        var anyGlitchAppearingOrGlitching = false
        val states = ArrayList<WordTimelineState>(group.words.size)

        for (k in group.words.indices) {
            val w = group.words[k]
            val wStart = effectiveStarts[k]
            val wEnd = effectiveEnds[k]
            val isWordActive = (k == activeWordIndex)

            val visible = when {
                isSingleWordMode -> isWordActive && timeMs >= wStart
                resolvedReveal == WordRevealMode.WORD_BY_WORD -> timeMs >= wStart
                else -> true
            }

            if (!visible) {
                states.add(
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = wStart,
                        effectiveEndMs = wEnd
                    )
                )
                continue
            }

            var wordAlpha = 1f
            var wordScale = 1f
            var wordBlur = textBlurWidthFraction
            var wordProgress = 0f
            var visibleCharCount: Int? = null
            var showTypewriterCursor = false
            var isDoneTyping = false
            var underlineFraction = 0f
            var multiGlowProgress = 0f
            var colorBlendFraction = 1f
            var glitchIndices: Set<Int> = emptySet()

            val elapsedWordMs = (timeMs - wStart).coerceAtLeast(0L)
            val nonEmojiCount = countNonEmojiGraphemes(w.text)

            // 1. Typewriter with Yellow Cursor (#6)
            if (isTypewriter) {
                if (nonEmojiCount == 0) {
                    visibleCharCount = null
                    isDoneTyping = true
                    wordProgress = 1f
                    showTypewriterCursor = false
                } else {
                    val len = countGraphemes(w.text).coerceAtLeast(1)
                    val minCharEnd = wStart + len * template.typewriterMinMsPerChar
                    val rawEnd = maxOf(wEnd, minCharEnd)
                    val typeEndMs = if (k < group.words.lastIndex) {
                        minOf(rawEnd, effectiveStarts[k + 1])
                    } else {
                        minOf(rawEnd, contentEnd)
                    }.coerceAtLeast(wStart + 1L)
                    val typeDur = (typeEndMs - wStart).coerceAtLeast(1L)
                    val frac = (elapsedWordMs.toFloat() / typeDur.toFloat()).coerceIn(0f, 1f)
                    val revealed = kotlin.math.floor(frac * len).toInt().coerceIn(0, len)
                    visibleCharCount = revealed
                    isDoneTyping = revealed >= len || timeMs >= typeEndMs
                    wordProgress = frac
                    showTypewriterCursor = isWordActive && cursorOn
                }
            }

            // 2. Red Glitch Spotlight (#8)
            if (isGlitch && nonEmojiCount > 0) {
                val len = countGraphemes(w.text).coerceAtLeast(1)
                val minCharEnd = wStart + len * template.glitchRevealMinMsPerChar
                val rawEnd = maxOf(wEnd, minCharEnd)
                val revealEndMs = if (k < group.words.lastIndex) {
                    minOf(rawEnd, effectiveStarts[k + 1])
                } else {
                    minOf(rawEnd, contentEnd)
                }.coerceAtLeast(wStart + 1L)
                val revealDur = (revealEndMs - wStart).coerceAtLeast(1L)
                val frac = (elapsedWordMs.toFloat() / revealDur.toFloat()).coerceIn(0f, 1f)
                val revealed = kotlin.math.floor(frac * len).toInt().coerceIn(0, len)
                visibleCharCount = revealed
                wordProgress = frac

                val glitchWindow = template.glitchWindowMs.coerceAtLeast(1L)
                val stepMs = revealDur.toFloat() / len.toFloat()
                val activeGlitch = HashSet<Int>(2)
                for (cIdx in 0 until revealed) {
                    val revealAt = wStart + kotlin.math.ceil((cIdx + 1) * stepMs).toLong().coerceAtMost(revealDur)
                    val sinceReveal = timeMs - revealAt
                    if (sinceReveal in 0L until glitchWindow) {
                        activeGlitch.add(cIdx)
                    }
                }
                glitchIndices = activeGlitch
                if ((revealed in 1 until len) || activeGlitch.isNotEmpty() || (revealed == 0 && timeMs > wStart)) {
                    anyGlitchAppearingOrGlitching = true
                }
            }

            // 3. Multi-layer Neon Glow (#5 Neon Yellow Word)
            if (template.multiGlowRampMs > 0L) {
                val rampFrac = (elapsedWordMs.toFloat() / template.multiGlowRampMs.toFloat()).coerceIn(0f, 1f)
                val enterGlow = pdfEaseOut(rampFrac)
                multiGlowProgress = (enterGlow * exitAlphaMultiplier).coerceIn(0f, 1f)
                colorBlendFraction = enterGlow.coerceIn(0f, 1f)
                wordProgress = rampFrac
            }

            // 4. Two-phase Pop Scale (#2 Rounded Pop Word, #11 Bouncy Black Word)
            if (template.popPhase1Ms > 0L) {
                val p1 = template.popPhase1Ms
                val p2 = template.popPhase2Ms.coerceAtLeast(1L)
                val totalPop = p1 + p2
                if (elapsedWordMs < p1) {
                    val f = pdfEaseOut(elapsedWordMs.toFloat() / p1.toFloat())
                    wordScale = template.popScaleStart + (template.popScalePeak - template.popScaleStart) * f
                } else if (elapsedWordMs < totalPop) {
                    val raw2 = (elapsedWordMs - p1).toFloat() / p2.toFloat()
                    val f = if (template.popPhase2EaseInOut) pdfEaseInOut(raw2) else pdfEaseOut(raw2)
                    wordScale = template.popScalePeak + (1.0f - template.popScalePeak) * f
                } else {
                    wordScale = 1.0f
                }
                wordProgress = (elapsedWordMs.toFloat() / totalPop.toFloat()).coerceIn(0f, 1f)
            }

            // 5. Per-word enter blur/alpha/scale (#7 Chrome Glow Reveal, #9 Blur-In Heavy Word)
            if (template.wordEnterDurMs > 0L) {
                val raw = (elapsedWordMs.toFloat() / template.wordEnterDurMs.toFloat()).coerceIn(0f, 1f)
                val p = pdfEaseOut(raw)
                val enterBlur = template.wordEnterBlurWidthFraction * (1f - p)
                val enterAlpha = template.wordEnterAlphaStart + (1f - template.wordEnterAlphaStart) * p
                val enterScale = template.wordEnterScaleStart + (1f - template.wordEnterScaleStart) * p
                wordBlur = maxOf(wordBlur, enterBlur)
                wordAlpha *= enterAlpha
                wordScale *= enterScale
                wordProgress = maxOf(wordProgress, raw)
            } else if (template.wordFadeInDurMs > 0L) {
                // #10 Handwritten Underline (80ms fade-in per word)
                val raw = (elapsedWordMs.toFloat() / template.wordFadeInDurMs.toFloat()).coerceIn(0f, 1f)
                wordAlpha *= pdfEaseOut(raw)
                wordProgress = maxOf(wordProgress, raw)
            }

            // Exit blur (#9 Blur-In Heavy Word)
            if (exitFadeProgress > 0f && template.wordExitBlurWidthFraction > 0f) {
                wordBlur = maxOf(wordBlur, template.wordExitBlurWidthFraction * exitFadeProgress)
            }

            // 6. Active word linear underline (#10 Handwritten Underline)
            if (template.underlineLinearOverWordDuration && isWordActive) {
                when (resolvedTransition) {
                    HighlightTransitionMode.INSTANT -> {
                        underlineFraction = 1f
                        wordProgress = maxOf(wordProgress, 1f)
                    }
                    HighlightTransitionMode.SMOOTH -> {
                        val f = pdfEaseOut((elapsedWordMs.toFloat() / 120f).coerceIn(0f, 1f))
                        underlineFraction = f
                        wordProgress = maxOf(wordProgress, f)
                    }
                    else -> {
                        val wordDur = (wEnd - wStart).coerceAtLeast(1L)
                        underlineFraction = (elapsedWordMs.toFloat() / wordDur.toFloat()).coerceIn(0f, 1f)
                        wordProgress = maxOf(wordProgress, underlineFraction)
                    }
                }
            }

            if (isWordActive && template.multiGlowRampMs <= 0L) {
                when (resolvedTransition) {
                    HighlightTransitionMode.SMOOTH -> {
                        colorBlendFraction = pdfEaseOut((elapsedWordMs.toFloat() / 120f).coerceIn(0f, 1f))
                    }
                    HighlightTransitionMode.INSTANT -> {
                        colorBlendFraction = 1f
                    }
                    else -> Unit
                }
            }

            var combinedAlpha = (groupAlpha * wordAlpha).coerceIn(0f, 1f)
            var extraTranslateX = 0f
            var extraTranslateY = 0f
            var glitchRgbOffsetFraction = 0f
            var motionColorArgb: Int? = null
            if (timeMs >= wStart) {
                val delta = computeMotionEffectDelta(template, overrides, timeMs, k)
                combinedAlpha = (combinedAlpha * delta.alphaMult).coerceIn(0f, 1f)
                wordScale *= delta.scaleMult
                extraTranslateX += delta.dx
                extraTranslateY += delta.dy
                glitchRgbOffsetFraction = delta.glitchRgbOffsetFraction
                motionColorArgb = delta.motionColorArgb
            }

            states.add(
                WordTimelineState(
                    wordIndex = k,
                    visible = true,
                    alpha = combinedAlpha,
                    scale = wordScale,
                    translateY = extraTranslateY,
                    translateX = extraTranslateX,
                    wipeFraction = 1f,
                    isActive = isWordActive,
                    animProgress = wordProgress,
                    effectiveStartMs = wStart,
                    effectiveEndMs = wEnd,
                    visibleCharCount = visibleCharCount,
                    showTypewriterCursor = showTypewriterCursor,
                    glowAlpha = if (template.multiGlowRampMs > 0L) multiGlowProgress else 1f,
                    gradientAlpha = if (template.gradientOnAllWords) 1f else 0f,
                    colorBlendFraction = colorBlendFraction,
                    blurWidthFraction = wordBlur,
                    underlineFraction = underlineFraction,
                    multiGlowProgress = multiGlowProgress,
                    glitchActiveCharIndices = glitchIndices,
                    isDoneTyping = isDoneTyping,
                    glitchRgbOffsetFraction = glitchRgbOffsetFraction,
                    motionColorArgb = motionColorArgb
                )
            )
        }

        val spotlightOpacity = if (template.spotlightEnabled) {
            val baseOp = if (anyGlitchAppearingOrGlitching) {
                template.spotlightActiveOpacity
            } else {
                template.spotlightIdleOpacity
            }
            (baseOp * exitAlphaMultiplier).coerceIn(0f, 1f)
        } else {
            0f
        }

        return GroupTimelineState(
            activeWordIndex = activeWordIndex,
            isGroupVisible = true,
            groupAlpha = groupAlpha,
            groupScale = 1f,
            groupTranslateY = 0f,
            groupWipeFraction = 1f,
            wordStates = states,
            prevActiveWordIndex = prevActiveWordIndex,
            slidingBoxProgress = slidingBoxProgress,
            haloScale = haloScale,
            haloAlpha = haloAlpha,
            textBlurWidthFraction = textBlurWidthFraction,
            spotlightOpacity = spotlightOpacity,
            slidingBoxTimeSinceActiveMs = slidingBoxTimeSinceActiveMs
        )
    }

    private fun resolveGroupLocalTypographicKeys(group: CaptionGroup): Set<Int> {
        val picked = RuleBasedKeywordPicker.pick(listOf(group), group.words)
        val keys = mutableSetOf<Int>()
        for (k in group.words.indices) {
            val w = group.words[k]
            if (w.style?.isKey == true || (w.style?.isKey != false && k in picked)) {
                keys.add(k)
            }
        }
        return keys
    }

    internal fun countGraphemes(text: String): Int {
        if (text.isEmpty()) return 0
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(text)
        var count = 0
        while (it.next() != java.text.BreakIterator.DONE) {
            count++
        }
        return count
    }

    internal fun countNonEmojiGraphemes(text: String): Int {
        if (text.isEmpty()) return 0
        val it = java.text.BreakIterator.getCharacterInstance()
        it.setText(text)
        var start = it.first()
        var end = it.next()
        var count = 0
        while (end != java.text.BreakIterator.DONE) {
            var isEmoji = false
            var idx = start
            while (idx < end) {
                val cp = Character.codePointAt(text, idx)
                if (cp >= 0x1F000 || cp == 0xFE0F || cp == 0x20E3 || cp in 0x2600..0x27BF || cp in 0x231A..0x23FF) {
                    isEmoji = true
                    break
                }
                idx += Character.charCount(cp)
            }
            if (!isEmoji) count++
            start = end
            end = it.next()
        }
        return count
    }

    private fun evaluateBuildUpFadeWordStatesAt(
        group: CaptionGroup,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides?,
        timeMs: Long,
        behavior: CaptionBehaviorSettings?
    ): GroupTimelineState {
        val wordSyncMs = behavior?.syncMs ?: overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) {
                shiftedStart
            } else {
                maxOf(shiftedStart, effectiveStarts[k - 1] + 1L)
            }
            effectiveEnds[k] = maxOf(w.endMs + wordSyncMs, effectiveStarts[k] + 1L)
        }

        if (timeMs < groupStart || timeMs > groupEnd) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = group.words.indices.map { k ->
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = effectiveStarts[k],
                        effectiveEndMs = effectiveEnds[k]
                    )
                }
            )
        }

        var activeWordIndex = -1
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }

        val speedMultiplier = (behavior?.animationSpeed ?: overrides?.animationSpeed ?: AnimationSpeed.NORMAL).multiplier
        val motionEnabled = behavior?.templateMotionEnabled ?: overrides?.templateMotionEnabled ?: true
        val rawFadeInMs = template.wordFadeInDurMs.takeIf { it > 0L } ?: 100L
        val fadeInDurMs = (rawFadeInMs * speedMultiplier).toLong().coerceAtLeast(16L)
        val startScale = if (motionEnabled) template.entryStartScale.coerceIn(0.5f, 1.0f) else 1.0f

        val defaultFadeOutMs = minOf(template.exitFadeMs ?: 100L, (groupEnd - groupStart).coerceAtLeast(1L))
        val exitFadeStart = (group.exitFadeStartMs?.let { it + extraGroupSyncMs } ?: (groupEnd - defaultFadeOutMs))
            .coerceIn(groupStart, groupEnd)
        val exitAlpha = if (timeMs >= exitFadeStart && groupEnd > exitFadeStart) {
            (1f - ((timeMs - exitFadeStart).toFloat() / (groupEnd - exitFadeStart).toFloat()).coerceIn(0f, 1f))
                .coerceIn(0f, 1f)
        } else {
            1.0f
        }

        val wordStates = group.words.indices.map { k ->
            val wStart = effectiveStarts[k]
            val wEnd = effectiveEnds[k]
            if (timeMs < wStart) {
                WordTimelineState(
                    wordIndex = k,
                    visible = false,
                    alpha = 0f,
                    scale = 1f,
                    translateY = 0f,
                    translateX = 0f,
                    wipeFraction = 1f,
                    isActive = false,
                    animProgress = 0f,
                    effectiveStartMs = wStart,
                    effectiveEndMs = wEnd
                )
            } else {
                val elapsed = (timeMs - wStart).coerceAtLeast(0L)
                val rawProg = (elapsed.toFloat() / fadeInDurMs.toFloat()).coerceIn(0f, 1f)
                val eased = easeOutCubic(rawProg)
                val wordAlpha = eased
                val wordScale = startScale + (1.0f - startScale) * eased
                val motionDelta = computeMotionEffectDelta(template, overrides, timeMs, k, behavior)

                WordTimelineState(
                    wordIndex = k,
                    visible = true,
                    alpha = (wordAlpha * exitAlpha * motionDelta.alphaMult).coerceIn(0f, 1f),
                    scale = (wordScale * motionDelta.scaleMult).coerceAtLeast(0.1f),
                    translateY = motionDelta.dy,
                    translateX = motionDelta.dx,
                    wipeFraction = 1f,
                    isActive = (k == activeWordIndex),
                    animProgress = eased,
                    effectiveStartMs = wStart,
                    effectiveEndMs = wEnd,
                    colorBlendFraction = 1f,
                    glitchRgbOffsetFraction = motionDelta.glitchRgbOffsetFraction,
                    motionColorArgb = motionDelta.motionColorArgb
                )
            }
        }

        return GroupTimelineState(
            activeWordIndex = activeWordIndex,
            isGroupVisible = exitAlpha > 0f || wordStates.any { it.visible },
            groupAlpha = exitAlpha,
            groupScale = 1f,
            groupTranslateY = 0f,
            groupWipeFraction = 1f,
            wordStates = wordStates
        )
    }

    private fun evaluateInstantStaticWordStatesAt(
        group: CaptionGroup,
        overrides: CaptionStyleOverrides?,
        timeMs: Long,
        behavior: CaptionBehaviorSettings?
    ): GroupTimelineState {
        val wordSyncMs = behavior?.syncMs ?: overrides?.syncMs ?: group.syncMs
        val extraGroupSyncMs = wordSyncMs - group.syncMs
        val groupStart = (group.startMs + extraGroupSyncMs).coerceAtLeast(0L)
        val groupEnd = (group.endMs + extraGroupSyncMs).coerceAtLeast(groupStart)

        val effectiveStarts = LongArray(group.words.size)
        val effectiveEnds = LongArray(group.words.size)
        for (k in group.words.indices) {
            val w = group.words[k]
            val shiftedStart = (w.startMs + wordSyncMs).coerceAtLeast(groupStart)
            effectiveStarts[k] = if (k == 0) {
                groupStart
            } else {
                maxOf(shiftedStart, effectiveStarts[k - 1] + 1L)
            }
            effectiveEnds[k] = if (k == group.words.lastIndex) {
                groupEnd
            } else {
                maxOf(w.endMs + wordSyncMs, effectiveStarts[k] + 1L)
            }
        }

        if (timeMs !in groupStart..groupEnd) {
            return GroupTimelineState(
                activeWordIndex = -1,
                isGroupVisible = false,
                groupAlpha = 0f,
                groupScale = 1f,
                groupTranslateY = 0f,
                groupWipeFraction = 0f,
                wordStates = group.words.indices.map { k ->
                    WordTimelineState(
                        wordIndex = k,
                        visible = false,
                        alpha = 0f,
                        scale = 1f,
                        translateY = 0f,
                        translateX = 0f,
                        wipeFraction = 0f,
                        isActive = false,
                        animProgress = 0f,
                        effectiveStartMs = effectiveStarts[k],
                        effectiveEndMs = effectiveEnds[k]
                    )
                }
            )
        }

        var activeWordIndex = 0
        for (k in group.words.indices) {
            if (effectiveStarts[k] <= timeMs) {
                activeWordIndex = k
            } else {
                break
            }
        }

        val wordStates = group.words.indices.map { k ->
            WordTimelineState(
                wordIndex = k,
                visible = true,
                alpha = 1.0f,
                scale = 1.0f,
                translateY = 0f,
                translateX = 0f,
                wipeFraction = 1.0f,
                isActive = (k == activeWordIndex),
                animProgress = 0f,
                effectiveStartMs = effectiveStarts[k],
                effectiveEndMs = effectiveEnds[k],
                colorBlendFraction = 1.0f
            )
        }

        return GroupTimelineState(
            activeWordIndex = activeWordIndex,
            isGroupVisible = true,
            groupAlpha = 1.0f,
            groupScale = 1.0f,
            groupTranslateY = 0f,
            groupWipeFraction = 1.0f,
            wordStates = wordStates
        )
    }
}

/**
 * Verifies strict animation & timing invariants across all groups and sample timestamps
 * of a clip's REAL words under a template + overrides.
 */
object CaptionTimingChecker {

    fun checkWords(
        clipTitle: String,
        words: List<Word>,
        template: CaptionTemplate,
        overrides: CaptionStyleOverrides? = null,
        syncMs: Long = 0L,
        manualBreaks: ManualBreaks = ManualBreaks(),
        is916: Boolean = true,
        wordsPerCaption: Int? = null
    ): CaptionTimingCheckResult {
        val visibleWords = words.filter { !it.outsideClip }
        if (visibleWords.isEmpty()) {
            return CaptionTimingCheckResult(
                clipTitle = clipTitle,
                templateId = template.id,
                templateName = template.name,
                wordCount = 0,
                groupCount = 0,
                checkedSampleCount = 0,
                hasTranscript = false,
                violations = emptyList()
            )
        }

        val effectiveSyncMs = overrides?.syncMs ?: syncMs
        val effectiveMaxWords = if (template.groupMode == CaptionGroupMode.SINGLE_WORD) {
            1
        } else if (template.groupMode == CaptionGroupMode.PHRASE) {
            (overrides?.maxWordsPerGroup ?: wordsPerCaption ?: template.maxWords).coerceIn(1, 8)
        } else if (template.usesPdfTimingSpec) {
            (overrides?.maxWordsPerGroup ?: wordsPerCaption ?: template.maxWords).coerceIn(1, 5)
        } else {
            (overrides?.maxWordsPerGroup ?: wordsPerCaption ?: template.maxWords).coerceIn(2, 4)
        }
        val effTemplate = if (effectiveMaxWords != template.maxWords) {
            template.copy(maxWords = effectiveMaxWords)
        } else {
            template
        }

        val groups = CaptionGrouper.group(
            words = visibleWords,
            template = effTemplate,
            manualBreaks = manualBreaks,
            syncMs = effectiveSyncMs,
            is916 = is916,
            wordsPerCaption = wordsPerCaption,
            removePunctuation = overrides?.removePunctuation ?: (overrides?.showPunctuation?.let { !it } ?: true)
        )

        val violations = mutableListOf<CaptionTimingViolation>()

        // Raw transcript sanity checks (still checked against timeline invariants below)
        for (i in visibleWords.indices) {
            val w = visibleWords[i]
            if (w.endMs < w.startMs) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = w.text,
                        timeMs = w.startMs,
                        rule = "Word duration",
                        details = "endMs (${w.endMs}) is before startMs (${w.startMs})"
                    )
                )
            }
            if (i > 0 && w.startMs < visibleWords[i - 1].startMs) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = w.text,
                        timeMs = w.startMs,
                        rule = "Transcript order",
                        details = "starts at ${w.startMs}ms before previous word '${visibleWords[i - 1].text}' (${visibleWords[i - 1].startMs}ms)"
                    )
                )
            }
        }

        val isSingleWordMode = effTemplate.groupMode == CaptionGroupMode.SINGLE_WORD || effTemplate.maxWords == 1
        val resolvedReveal = if (isSingleWordMode) WordRevealMode.WORD_BY_WORD else (overrides?.wordReveal ?: effTemplate.wordReveal)

        // Check group disjointness + 40ms gap & SINGLE_WORD grouping
        for (gIdx in groups.indices) {
            val g = groups[gIdx]
            if (isSingleWordMode && g.words.size != 1) {
                violations.add(
                    CaptionTimingViolation(
                        wordText = g.text,
                        timeMs = g.startMs,
                        rule = "Single-word group size",
                        details = "Expected 1 word in group, found ${g.words.size}"
                    )
                )
            }
            if (gIdx > 0) {
                val gapMs = g.startMs - groups[gIdx - 1].endMs
                if (gapMs < 0L || (gapMs == 0L && effTemplate.groupMode != CaptionGroupMode.PHRASE)) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: g.text,
                            timeMs = g.startMs,
                            rule = "Group overlap",
                            details = "Group starts at ${g.startMs}ms < previous group end ${groups[gIdx - 1].endMs}ms"
                        )
                    )
                } else if (!effTemplate.usesPdfTimingSpec &&
                    effTemplate.id != BuiltInTemplates.BUILD_UP_FADE_ID &&
                    effTemplate.id != BuiltInTemplates.CLEAN_SUBTITLE_ID &&
                    effTemplate.id != BuiltInTemplates.TIGHT_WORD_ID &&
                    effTemplate.groupMode != CaptionGroupMode.PHRASE &&
                    gapMs < CaptionGrouper.MIN_GROUP_GAP_MS
                ) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: g.text,
                            timeMs = g.startMs,
                            rule = "Group gap < 40ms",
                            details = "Gap between groups is ${gapMs}ms (< ${CaptionGrouper.MIN_GROUP_GAP_MS}ms)"
                        )
                    )
                }
            }
        }

        var sampleCount = 0
        for (g in groups) {
            val sampleSet = sortedSetOf<Long>()
            sampleSet.add((g.startMs - 50L).coerceAtLeast(0L))
            sampleSet.add((g.startMs - 1L).coerceAtLeast(0L))
            sampleSet.add(g.startMs)
            sampleSet.add(g.startMs + 20L)
            for (w in g.words) {
                val ws = (w.startMs + effectiveSyncMs).coerceAtLeast(g.startMs)
                val we = maxOf(w.endMs + effectiveSyncMs, ws)
                if (ws > 0L) sampleSet.add(ws - 1L)
                sampleSet.add(ws)
                sampleSet.add(ws + 10L)
                sampleSet.add(ws + 60L)
                sampleSet.add((ws + we) / 2L)
                sampleSet.add(we)
                sampleSet.add(we + 20L)
            }
            if (g.endMs > 0L) sampleSet.add(g.endMs - 1L)
            sampleSet.add(g.endMs)
            sampleSet.add(g.endMs + 1L)
            sampleSet.add(g.endMs + 50L)

            var prevActiveIndex = -1
            for (t in sampleSet) {
                sampleCount++
                val s1 = CaptionTimeline.wordStatesAt(g, effTemplate, overrides, t)
                val s2 = CaptionTimeline.wordStatesAt(g, effTemplate, overrides, t)
                if (s1 != s2) {
                    violations.add(
                        CaptionTimingViolation(
                            wordText = g.words.firstOrNull()?.text ?: "",
                            timeMs = t,
                            rule = "Determinism",
                            details = "Repeated wordStatesAt calls differed at ${t}ms"
                        )
                    )
                }

                val inWindow = t in g.startMs..g.endMs
                if (!inWindow) {
                    val anyVis = s1.isGroupVisible || s1.wordStates.any { it.visible || it.alpha > 0f || it.animProgress > 0f || it.isActive }
                    if (anyVis) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words.firstOrNull()?.text ?: "",
                                timeMs = t,
                                rule = "Outside group window",
                                details = "Visible or active outside [${g.startMs}, ${g.endMs}]"
                            )
                        )
                    }
                    continue
                }

                // Active word monotonicity & spoken order inside window
                if (s1.activeWordIndex < prevActiveIndex) {
                    val wordTxt = g.words.getOrNull(s1.activeWordIndex.coerceAtLeast(0))?.text ?: ""
                    violations.add(
                        CaptionTimingViolation(
                            wordText = wordTxt,
                            timeMs = t,
                            rule = "Active index decreased",
                            details = "Decreased from $prevActiveIndex to ${s1.activeWordIndex}"
                        )
                    )
                }
                prevActiveIndex = maxOf(prevActiveIndex, s1.activeWordIndex)

                if (s1.activeWordIndex >= 0) {
                    val activeState = s1.wordStates[s1.activeWordIndex]
                    if (activeState.effectiveStartMs > t) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words[s1.activeWordIndex].text,
                                timeMs = t,
                                rule = "Active word ahead of spoken order",
                                details = "Active at ${t}ms before word start ${activeState.effectiveStartMs}ms"
                            )
                        )
                    }
                }

                if (isSingleWordMode) {
                    val visCount = s1.wordStates.count { it.visible }
                    val expectedVis = 1
                    if (s1.wordStates.isNotEmpty() && t >= s1.wordStates[0].effectiveStartMs && visCount != expectedVis) {
                        violations.add(
                            CaptionTimingViolation(
                                wordText = g.words.firstOrNull()?.text ?: "",
                                timeMs = t,
                                rule = "Single word count",
                                details = "Expected $expectedVis visible word(s) at ${t}ms, got $visCount"
                            )
                        )
                    }
                } else {
                    for (k in 0 until s1.wordStates.lastIndex) {
                        if (s1.wordStates[k + 1].visible && !s1.wordStates[k].visible) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k + 1].text,
                                    timeMs = t,
                                    rule = "Reveal order",
                                    details = "Word '${g.words[k + 1].text}' became visible before '${g.words[k].text}'"
                                )
                            )
                        }
                    }
                }

                for (k in s1.wordStates.indices) {
                    val ws = s1.wordStates[k]
                    if (t < ws.effectiveStartMs) {
                        if (ws.animProgress > 0f) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k].text,
                                    timeMs = t,
                                    rule = "Pre-start animation",
                                    details = "animProgress=${ws.animProgress} before start ${ws.effectiveStartMs}ms"
                                )
                            )
                        }
                        if (resolvedReveal == WordRevealMode.WORD_BY_WORD && (ws.visible || ws.alpha > 0f)) {
                            violations.add(
                                CaptionTimingViolation(
                                    wordText = g.words[k].text,
                                    timeMs = t,
                                    rule = "Pre-start visibility",
                                    details = "Visible before start ${ws.effectiveStartMs}ms"
                                )
                            )
                        }
                    }
                }
            }
        }

        return CaptionTimingCheckResult(
            clipTitle = clipTitle,
            templateId = effTemplate.id,
            templateName = effTemplate.name,
            wordCount = visibleWords.size,
            groupCount = groups.size,
            checkedSampleCount = sampleCount,
            hasTranscript = true,
            violations = violations
        )
    }

    fun buildPhraseGroups(
        words: List<Word>,
        template: CaptionTemplate,
        manualBreaks: ManualBreaks = ManualBreaks(),
        syncMs: Long = 0L,
        is916: Boolean = true,
        wordsPerCaption: Int? = null,
        removePunctuation: Boolean = true
    ): List<CaptionGroup> {
        return CaptionGrouper.group(
            words = words,
            template = template,
            manualBreaks = manualBreaks,
            syncMs = syncMs,
            is916 = is916,
            groupModeOverride = CaptionGroupMode.PHRASE,
            wordsPerCaption = wordsPerCaption,
            removePunctuation = removePunctuation
        )
    }
}
