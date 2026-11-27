package com.example.domain.transcription

import com.example.domain.model.Word
import kotlin.math.sqrt

/**
 * Audio timing refinement and Voice Activity Detection (VAD) for Clip Farm.
 * - Pre-pass VAD: detects actual speech segments and returns empty on pure silence/music.
 * - Hallucination filter: drops repeated identical segments/sentences and phantom phrases in silence.
 * - Timing refinement: snaps each word's start to the nearest speech onset in audio energy
 *   (10 ms hop, within +/-120 ms), enforcing monotonic, non-overlapping times.
 */
object AudioTimingRefiner {

    val PHANTOM_PHRASES = setOf(
        "thanks for watching",
        "thank you for watching",
        "thank you very much for watching",
        "thanks for listening",
        "thank you for listening",
        "subtitles by",
        "captions by",
        "please subscribe",
        "like and subscribe",
        "subscribe to the channel",
        "hit the bell",
        "see you next time",
        "thank you",
        "you",
        "bye",
        "music",
        "applause",
        "silence"
    )

    private val CLEAN_TOKEN_REGEX = Regex("""[^\p{L}\p{N}]+""")
    private val CLEAN_FULL_REGEX = Regex("""[^\p{L}\p{N} ]+""")

    private fun normalizeToken(text: String): String {
        return text.trim().lowercase().replace(CLEAN_TOKEN_REGEX, "")
    }

    /**
     * Energy-based Voice Activity Detection & Silence Skipping.
     * Computes RMS energy in 20 ms frames (320 samples at 16 kHz).
     * Returns speech segments as list of (startSample, endSample), or emptyList() if pure silence.
     */
    fun detectSpeechSegments(
        samples: FloatArray,
        sampleRate: Int = 16000,
        silenceThresholdRms: Float = 0.012f,
        minSilenceSamples: Int = 16000 * 3 / 2 // 1.5s
    ): List<Pair<Int, Int>> {
        if (samples.isEmpty()) return emptyList()

        val frameSize = (sampleRate / 50).coerceAtLeast(1) // 20 ms = 320 samples at 16 kHz
        val numFrames = samples.size / frameSize
        if (numFrames == 0) {
            var sumSq = 0.0
            for (s in samples) sumSq += s * s
            val rms = sqrt(sumSq / samples.size).toFloat()
            return if (rms >= silenceThresholdRms) listOf(Pair(0, samples.size)) else emptyList()
        }

        val frameIsSpeech = BooleanArray(numFrames)
        var anySpeech = false

        for (f in 0 until numFrames) {
            val start = f * frameSize
            var sumSq = 0.0
            for (i in 0 until frameSize) {
                val s = samples[start + i]
                sumSq += s * s
            }
            val rms = sqrt(sumSq / frameSize).toFloat()
            if (rms >= silenceThresholdRms) {
                frameIsSpeech[f] = true
                anySpeech = true
            }
        }

        if (!anySpeech) return emptyList()

        val segments = mutableListOf<Pair<Int, Int>>()
        var inSpeech = false
        var segStartFrame = 0
        var silenceCount = 0

        for (f in 0 until numFrames) {
            if (frameIsSpeech[f]) {
                if (!inSpeech) {
                    inSpeech = true
                    segStartFrame = maxOf(0, f - 5) // 100ms lead-in
                }
                silenceCount = 0
            } else {
                if (inSpeech) {
                    silenceCount++
                    if (silenceCount * frameSize >= minSilenceSamples || f == numFrames - 1) {
                        inSpeech = false
                        val segEndFrame = minOf(numFrames, f - silenceCount + 5) // 100ms lead-out
                        if (segEndFrame > segStartFrame) {
                            segments.add(Pair(segStartFrame * frameSize, segEndFrame * frameSize))
                        }
                    }
                }
            }
        }
        if (inSpeech) {
            segments.add(Pair(segStartFrame * frameSize, samples.size))
        }

        return segments
    }

    /**
     * Checks whether an audio sub-window `[startSample, endSample)` contains speech above RMS threshold.
     */
    fun hasSpeechEnergy(
        samples: FloatArray,
        startSample: Int = 0,
        endSample: Int = samples.size,
        silenceThresholdRms: Float = 0.010f
    ): Boolean {
        val safeStart = startSample.coerceIn(0, samples.size)
        val safeEnd = endSample.coerceIn(safeStart, samples.size)
        if (safeEnd <= safeStart) return false

        val step = 320 // 20ms at 16kHz
        var pos = safeStart
        while (pos < safeEnd) {
            val winEnd = minOf(pos + step, safeEnd)
            var sumSq = 0.0
            for (i in pos until winEnd) {
                val s = samples[i]
                sumSq += s * s
            }
            val rms = sqrt(sumSq / (winEnd - pos)).toFloat()
            if (rms >= silenceThresholdRms) return true
            pos = winEnd
        }
        return false
    }

    /**
     * Drops words whose audio range has zero speech energy (silent sections).
     */
    fun filterWordsInSilence(
        words: List<Word>,
        pcm: FloatArray,
        sampleRate: Int = 16000,
        silenceThresholdRms: Float = 0.010f
    ): List<Word> {
        if (words.isEmpty() || pcm.isEmpty()) return words
        val marginSamples = (sampleRate * 80) / 1000 // 80ms pad around word timestamp
        return words.filter { w ->
            val s = (((w.startMs * sampleRate) / 1000L).toInt() - marginSamples).coerceIn(0, pcm.size)
            val e = (((w.endMs * sampleRate) / 1000L).toInt() + marginSamples).coerceIn(s, pcm.size)
            hasSpeechEnergy(pcm, s, e, silenceThresholdRms)
        }
    }

    /**
     * Filters hallucinations:
     * - Drops full-clip phantom phrases ("thank you for watching", etc.)
     * - Drops phantom phrases at boundaries, in small clips, or surrounded by >= 1.2s of silence
     * - Collapses repeated identical loops (1..12 tokens, e.g. repeating sentences or phrases)
     */
    fun filterHallucinations(words: List<Word>): List<Word> {
        if (words.isEmpty()) return emptyList()

        val fullText = words.joinToString(" ") {
            it.text.trim().lowercase().replace(CLEAN_FULL_REGEX, "")
        }.trim()

        // 1. Check if the entire transcription is a known phantom phrase
        for (phantom in PHANTOM_PHRASES) {
            if (fullText == phantom) {
                return emptyList()
            }
        }

        // 2. Drop phantom phrases at boundaries, in short clips, or isolated over silence
        val afterPhantom = mutableListOf<Word>()
        var i = 0
        while (i < words.size) {
            var matchedPhantom = false
            for (phantom in PHANTOM_PHRASES) {
                val phantomTokens = phantom.split(" ")
                if (i + phantomTokens.size <= words.size) {
                    val sub = words.subList(i, i + phantomTokens.size).map { normalizeToken(it.text) }
                    if (sub == phantomTokens) {
                        val gapBefore = if (i > 0) words[i].startMs - words[i - 1].endMs else Long.MAX_VALUE
                        val afterIdx = i + phantomTokens.size
                        val gapAfter = if (afterIdx < words.size) words[afterIdx].startMs - words[afterIdx - 1].endMs else Long.MAX_VALUE
                        val isolatedInSilence = gapBefore >= 1200L || gapAfter >= 1200L
                        val multiWordPhantom = phantomTokens.size >= 2
                        if (i == 0 || afterIdx == words.size || words.size <= 6 || (multiWordPhantom && isolatedInSilence)) {
                            i += phantomTokens.size
                            matchedPhantom = true
                            break
                        }
                    }
                }
            }
            if (!matchedPhantom) {
                afterPhantom.add(words[i])
                i++
            }
        }

        // 3. Drop loop repetition hallucinations:
        //    - Short n-grams (1..2 tokens) repeated >= 3 times consecutively
        //    - Longer clauses/sentences (3..12 tokens) repeated >= 2 times consecutively
        val deduplicated = mutableListOf<Word>()
        var j = 0
        while (j < afterPhantom.size) {
            var loopFound = false
            for (n in 12 downTo 1) {
                val minRepeats = if (n >= 3) 2 else 3
                if (j + minRepeats * n <= afterPhantom.size) {
                    val pattern = afterPhantom.subList(j, j + n).map { normalizeToken(it.text) }
                    if (pattern.all { it.isBlank() }) continue
                    var repeats = 1
                    var cursor = j + n
                    while (cursor + n <= afterPhantom.size) {
                        val candidate = afterPhantom.subList(cursor, cursor + n).map { normalizeToken(it.text) }
                        if (candidate == pattern) {
                            repeats++
                            cursor += n
                        } else {
                            break
                        }
                    }
                    if (repeats >= minRepeats) {
                        for (k in 0 until n) {
                            deduplicated.add(afterPhantom[j + k])
                        }
                        j = cursor
                        loopFound = true
                        break
                    }
                }
            }
            if (!loopFound) {
                deduplicated.add(afterPhantom[j])
                j++
            }
        }

        return deduplicated
    }

    /**
     * Snaps each word's start to the nearest speech onset in the audio energy
     * (10 ms hop, within +/-120 ms), then enforces monotonic, non-overlapping times.
     */
    fun refineWordTimings(
        words: List<Word>,
        pcm: FloatArray,
        sampleRate: Int = 16000
    ): List<Word> {
        if (words.isEmpty() || pcm.isEmpty()) return words

        val hopSamples = sampleRate / 100 // 10 ms = 160 samples
        val windowSamples = hopSamples * 2 // 20 ms
        val numHops = pcm.size / hopSamples
        if (numHops <= 1) return words

        // Compute RMS energy per 10 ms hop
        val hopEnergy = FloatArray(numHops)
        for (h in 0 until numHops) {
            val start = h * hopSamples
            val end = minOf(start + windowSamples, pcm.size)
            var sumSq = 0.0
            for (i in start until end) {
                val s = pcm[i]
                sumSq += s * s
            }
            hopEnergy[h] = sqrt(sumSq / (end - start).coerceAtLeast(1)).toFloat()
        }

        // Onset is where energy delta (current - previous) is maximal
        val onsets = FloatArray(numHops)
        for (h in 1 until numHops) {
            onsets[h] = (hopEnergy[h] - hopEnergy[h - 1]).coerceAtLeast(0f)
        }

        val refined = mutableListOf<Word>()
        var prevEndMs = 0L

        for (word in words) {
            val targetHop = (word.startMs / 10L).toInt().coerceIn(0, numHops - 1)
            val searchRadiusHops = 12 // +/- 120 ms
            val minHop = maxOf(0, targetHop - searchRadiusHops)
            val maxHop = minOf(numHops - 1, targetHop + searchRadiusHops)

            var bestHop = targetHop
            var maxOnset = 0f

            for (h in minHop..maxHop) {
                if (onsets[h] > maxOnset && onsets[h] > 0.003f) {
                    maxOnset = onsets[h]
                    bestHop = h
                }
            }

            val snappedStartMs = if (maxOnset > 0.003f) (bestHop * 10L) else word.startMs
            // Ensure monotonic and non-overlapping
            val finalStartMs = maxOf(snappedStartMs, prevEndMs)
            val finalEndMs = maxOf(word.endMs, finalStartMs + 80L)

            prevEndMs = finalEndMs
            refined.add(word.copy(startMs = finalStartMs, endMs = finalEndMs))
        }

        return refined
    }
}
