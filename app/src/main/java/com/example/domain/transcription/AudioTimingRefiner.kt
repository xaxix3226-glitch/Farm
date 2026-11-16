package com.example.domain.transcription

import com.example.domain.model.Word
import kotlin.math.sqrt

/**
 * Audio timing refinement and Voice Activity Detection (VAD) for Clip Farm.
 * - Pre-pass VAD: skips long silences and re-adds time offsets.
 * - Hallucination filter: drops repeated identical segments and phantom phrases in silence.
 * - Timing refinement: snaps each word's start to the nearest speech onset in audio energy
 *   (10 ms hop, within +/-120 ms), enforcing monotonic, non-overlapping times.
 */
object AudioTimingRefiner {

    val PHANTOM_PHRASES = setOf(
        "thanks for watching",
        "thank you for watching",
        "subtitles by",
        "please subscribe",
        "like and subscribe",
        "see you next time",
        "you",
        "bye",
        "thank you"
    )

    /**
     * Energy-based Voice Activity Detection & Silence Skipping.
     * Computes RMS energy in 20 ms frames (320 samples at 16 kHz).
     * Returns speech segments as list of (startSample, endSample).
     */
    fun detectSpeechSegments(
        samples: FloatArray,
        sampleRate: Int = 16000,
        silenceThresholdRms: Float = 0.012f,
        minSilenceSamples: Int = 16000 * 3 / 2 // 1.5s
    ): List<Pair<Int, Int>> {
        if (samples.isEmpty()) return emptyList()

        val frameSize = sampleRate / 50 // 20 ms = 320 samples
        val numFrames = samples.size / frameSize
        if (numFrames == 0) return listOf(Pair(0, samples.size))

        val frameIsSpeech = BooleanArray(numFrames)

        for (f in 0 until numFrames) {
            val start = f * frameSize
            var sumSq = 0.0
            for (i in 0 until frameSize) {
                val s = samples[start + i]
                sumSq += s * s
            }
            val rms = sqrt(sumSq / frameSize).toFloat()
            frameIsSpeech[f] = rms >= silenceThresholdRms
        }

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
                        segments.add(Pair(segStartFrame * frameSize, segEndFrame * frameSize))
                    }
                }
            }
        }
        if (inSpeech) {
            segments.add(Pair(segStartFrame * frameSize, samples.size))
        }

        return if (segments.isEmpty()) listOf(Pair(0, samples.size)) else segments
    }

    /**
     * Filters hallucinations: drops repeated identical segments and phantom phrases.
     */
    fun filterHallucinations(words: List<Word>): List<Word> {
        if (words.isEmpty()) return emptyList()

        val fullText = words.joinToString(" ") { it.text.trim().lowercase().replace(Regex("[^a-z0-9 ]"), "") }.trim()

        // 1. Check if the entire transcription is a known phantom phrase
        for (phantom in PHANTOM_PHRASES) {
            if (fullText == phantom) {
                return emptyList()
            }
        }

        // 2. Drop phrase phantoms matching PHANTOM_PHRASES at boundaries or in small clips
        val afterPhantom = mutableListOf<Word>()
        var i = 0
        while (i < words.size) {
            var matchedPhantom = false
            for (phantom in PHANTOM_PHRASES) {
                val phantomTokens = phantom.split(" ")
                if (i + phantomTokens.size <= words.size) {
                    val sub = words.subList(i, i + phantomTokens.size)
                        .map { it.text.trim().lowercase().replace(Regex("[^a-z0-9]"), "") }
                    if (sub == phantomTokens) {
                        if (i == 0 || i + phantomTokens.size == words.size || words.size <= 6) {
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

        // 3. Drop loop repetition hallucinations (repeated n-grams 1..4 repeated >= 3 times)
        val deduplicated = mutableListOf<Word>()
        var j = 0
        while (j < afterPhantom.size) {
            var loopFound = false
            for (n in 1..4) {
                if (j + 2 * n <= afterPhantom.size) {
                    val pattern = afterPhantom.subList(j, j + n)
                        .map { it.text.trim().lowercase().replace(Regex("[^a-z0-9]"), "") }
                    val next1 = afterPhantom.subList(j + n, j + 2 * n)
                        .map { it.text.trim().lowercase().replace(Regex("[^a-z0-9]"), "") }
                    if (pattern == next1) {
                        var repeats = 2
                        var cursor = j + 2 * n
                        while (cursor + n <= afterPhantom.size) {
                            val candidate = afterPhantom.subList(cursor, cursor + n)
                                .map { it.text.trim().lowercase().replace(Regex("[^a-z0-9]"), "") }
                            if (candidate == pattern) {
                                repeats++
                                cursor += n
                            } else {
                                break
                            }
                        }
                        if (repeats >= 3) {
                            // Keep only the first occurrence of the pattern
                            for (k in 0 until n) {
                                deduplicated.add(afterPhantom[j + k])
                            }
                            j = cursor
                            loopFound = true
                            break
                        }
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
