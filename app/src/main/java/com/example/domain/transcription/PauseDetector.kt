package com.example.domain.transcription

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.example.domain.model.HookFlash
import com.example.domain.model.SoundCue
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.domain.model.PauseCutEdit
import com.example.domain.model.TextCard
import com.example.domain.model.Word
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class PauseSensitivity(val label: String, val minPauseMs: Long, val sliderStep: Int) {
    GENTLE("Gentle", 800L, 0),
    BALANCED("Balanced", 500L, 1),
    TIGHT("Tight", 300L, 2);

    companion object {
        fun fromSliderValue(value: Float): PauseSensitivity = when (value.roundToInt().coerceIn(0, 2)) {
            0 -> GENTLE
            1 -> BALANCED
            else -> TIGHT
        }
    }
}

data class DetectedPause(
    val id: String,
    val cutStartMs: Long,
    val cutEndMs: Long,
    val rawQuietStartMs: Long,
    val rawQuietEndMs: Long
) {
    val cutDurationMs: Long get() = (cutEndMs - cutStartMs).coerceAtLeast(0L)
}

data class KeptSegment(
    val sourceStartMs: Long,
    val sourceEndMs: Long,
    val joinFadeInMs: Long = 0L,
    val joinFadeOutMs: Long = 0L
) {
    val durationMs: Long get() = (sourceEndMs - sourceStartMs).coerceAtLeast(0L)
}

data class AudioRmsAnalysis(
    val frameRms: FloatArray,
    val frameDurationMs: Long,
    val clipDurationMs: Long,
    val waveformBars: List<Float>,
    val speechRms: Float,
    val quietThresholdRms: Float,
    val localQuietThresholds: FloatArray = FloatArray(0)
) {
    fun thresholdAtFrame(index: Int): Float =
        if (index in localQuietThresholds.indices) localQuietThresholds[index] else quietThresholdRms
}

object PauseDetector {

    const val ANALYSIS_WINDOW_MS = 25L
    const val EDGE_PADDING_MS = 150L
    const val MIN_MEANINGFUL_CUT_MS = 50L
    const val DEFAULT_WAVEFORM_BINS = 44
    const val JOIN_FADE_MS = 15L
    private const val LOCAL_WINDOW_HALF_MS = 3_000L
    private const val WORD_SILENCE_TRIM_MIN_MS = 100L
    private const val WORD_BOUNDARY_GUARD_MS = 25L
    private const val MIN_CORRECTED_WORD_MS = 60L
    private const val DECODER_TIMEOUT_US = 10_000L

    /**
     * Streams decoded audio for [clipStartMs, clipEndMs] in fixed small RMS windows
     * so weak/low-RAM tablets never allocate huge raw PCM buffers.
     * Reports decoding progress in 0f..1f and surfaces real errors via exceptions.
     */
    suspend fun analyzeClipAudio(
        context: Context,
        sourceUriString: String,
        clipStartMs: Long,
        clipEndMs: Long,
        onProgress: (Float) -> Unit = {}
    ): AudioRmsAnalysis = withContext(Dispatchers.IO) {
        if (sourceUriString.isBlank()) {
            throw IllegalStateException("Source video URI is missing.")
        }
        val clipDurationMs = (clipEndMs - clipStartMs).coerceAtLeast(100L)
        val startUs = clipStartMs * 1000L
        val endUs = clipEndMs * 1000L

        val extractor = MediaExtractor()
        try {
            val uri = Uri.parse(sourceUriString)
            if (sourceUriString.startsWith("file://")) {
                val file = File(uri.path ?: "")
                extractor.setDataSource(file.absolutePath)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = format
                    break
                }
            }

            if (audioTrackIndex == -1 || inputFormat == null) {
                throw IllegalStateException("No audio track found in this clip.")
            }

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: ""
            val decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val expectedFrames = ceil(clipDurationMs.toDouble() / ANALYSIS_WINDOW_MS.toDouble())
                .toInt()
                .coerceAtLeast(1)
            val sumSq = DoubleArray(expectedFrames)
            val sampleCounts = IntArray(expectedFrames)
            var currentSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, 44_100).coerceAtLeast(8_000)
            var currentChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)

            val bufferInfo = MediaCodec.BufferInfo()
            var isInputEos = false
            var isOutputEos = false
            var lastReportedPct = -1

            try {
                while (!isOutputEos) {
                    coroutineContext.ensureActive()

                    if (!isInputEos) {
                        val inIndex = decoder.dequeueInputBuffer(DECODER_TIMEOUT_US)
                        if (inIndex >= 0) {
                            val inBuffer = decoder.getInputBuffer(inIndex)
                            if (inBuffer != null) {
                                val sampleSize = extractor.readSampleData(inBuffer, 0)
                                val sampleTimeUs = extractor.sampleTime
                                if (sampleSize < 0 || sampleTimeUs > endUs) {
                                    decoder.queueInputBuffer(
                                        inIndex,
                                        0,
                                        0,
                                        0L,
                                        MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                    )
                                    isInputEos = true
                                } else {
                                    decoder.queueInputBuffer(inIndex, 0, sampleSize, sampleTimeUs, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    var outIndex = decoder.dequeueOutputBuffer(bufferInfo, DECODER_TIMEOUT_US)
                    while (outIndex >= 0 || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        coroutineContext.ensureActive()
                        if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            val outFmt = decoder.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                currentSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                currentChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            outIndex = decoder.dequeueOutputBuffer(bufferInfo, DECODER_TIMEOUT_US)
                            continue
                        }

                        val outBuffer = decoder.getOutputBuffer(outIndex)
                        val presentationUs = bufferInfo.presentationTimeUs
                        if (outBuffer != null && bufferInfo.size > 0 && presentationUs <= endUs) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)
                            val shortBuffer = outBuffer.asShortBuffer()
                            val totalMonoSamples = shortBuffer.remaining() / currentChannels
                            val usPerSample = 1_000_000.0 / currentSampleRate.toDouble()

                            for (sIdx in 0 until totalMonoSamples) {
                                var monoSum = 0f
                                for (ch in 0 until currentChannels) {
                                    if (shortBuffer.hasRemaining()) {
                                        monoSum += shortBuffer.get() / 32768f
                                    }
                                }
                                val sampleUs = presentationUs + (sIdx * usPerSample).toLong()
                                if (sampleUs < startUs || sampleUs > endUs) continue
                                val relMs = (sampleUs - startUs) / 1000L
                                val frameIdx = (relMs / ANALYSIS_WINDOW_MS).toInt()
                                if (frameIdx in sumSq.indices) {
                                    val mono = (monoSum / currentChannels).coerceIn(-1f, 1f).toDouble()
                                    sumSq[frameIdx] += mono * mono
                                    sampleCounts[frameIdx]++
                                }
                            }

                            val progress = ((presentationUs - startUs).toFloat() / clipDurationMs.toFloat() / 1000f)
                                .coerceIn(0f, 1f)
                            val pct = (progress * 100f).roundToInt()
                            if (pct != lastReportedPct) {
                                lastReportedPct = pct
                                onProgress(progress)
                            }
                        }

                        val flags = bufferInfo.flags
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            isOutputEos = true
                            break
                        }
                        outIndex = decoder.dequeueOutputBuffer(bufferInfo, DECODER_TIMEOUT_US)
                    }
                }
            } finally {
                runCatching {
                    decoder.stop()
                    decoder.release()
                }
            }

            onProgress(1f)
            val frameRms = FloatArray(expectedFrames) { idx ->
                val count = sampleCounts[idx]
                if (count > 0) sqrt(sumSq[idx] / count.toDouble()).toFloat() else 0f
            }
            return@withContext buildAnalysisFromFrames(
                frameRms = frameRms,
                frameDurationMs = ANALYSIS_WINDOW_MS,
                clipDurationMs = clipDurationMs
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            throw IllegalStateException("Not enough memory to analyze audio for this clip.", oom)
        } catch (e: Exception) {
            if (e is IllegalStateException) throw e
            throw IllegalStateException(
                "Could not analyze audio: ${e.localizedMessage ?: e.javaClass.simpleName}",
                e
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Computes adaptive global and sliding-window local quietness thresholds from decoded frames.
     * Local thresholds ensure quiet speech sections stay protected while steady background noise is handled.
     */
    fun buildAnalysisFromFrames(
        frameRms: FloatArray,
        frameDurationMs: Long,
        clipDurationMs: Long,
        waveformBinCount: Int = DEFAULT_WAVEFORM_BINS
    ): AudioRmsAnalysis {
        val safeFrameDur = frameDurationMs.coerceAtLeast(1L)
        val positive = frameRms.filter { it > 1e-6f }.sorted()
        val speechRms: Float
        val quietThresholdRms: Float
        val globalFloorRms: Float
        if (positive.isEmpty()) {
            speechRms = 0f
            quietThresholdRms = 0f
            globalFloorRms = 0f
        } else {
            val p80 = percentileSorted(positive, 0.80f)
            val p50 = percentileSorted(positive, 0.50f)
            val p10 = percentileSorted(positive, 0.10f)
            globalFloorRms = p10
            speechRms = max(p80, p50 * 1.35f).coerceAtLeast(1e-5f)
            val speechFraction = speechRms * 0.16f
            val floorMargin = p10 * 1.65f
            quietThresholdRms = max(speechFraction, floorMargin)
                .coerceAtMost(speechRms * 0.45f)
                .coerceAtLeast(1e-6f)
        }

        val localThresholds = if (speechRms <= 0f || frameRms.isEmpty()) {
            FloatArray(frameRms.size)
        } else {
            computeLocalQuietThresholds(
                frameRms = frameRms,
                frameDurationMs = safeFrameDur,
                globalSpeechRms = speechRms,
                globalFloorRms = globalFloorRms,
                globalQuietThresholdRms = quietThresholdRms
            )
        }

        val bars = computeWaveformBins(frameRms, waveformBinCount, speechRms)
        return AudioRmsAnalysis(
            frameRms = frameRms,
            frameDurationMs = safeFrameDur,
            clipDurationMs = clipDurationMs.coerceAtLeast(1L),
            waveformBars = bars,
            speechRms = speechRms,
            quietThresholdRms = quietThresholdRms,
            localQuietThresholds = localThresholds
        )
    }

    private fun computeLocalQuietThresholds(
        frameRms: FloatArray,
        frameDurationMs: Long,
        globalSpeechRms: Float,
        globalFloorRms: Float,
        globalQuietThresholdRms: Float
    ): FloatArray {
        val n = frameRms.size
        val out = FloatArray(n)
        if (n == 0) return out
        val halfWinFrames = (LOCAL_WINDOW_HALF_MS / frameDurationMs).toInt().coerceAtLeast(4)
        val evalStride = if (n <= 400) 1 else 4
        val sampleStep = if (halfWinFrames * 2 > 120) 2 else 1
        val scratch = FloatArray((halfWinFrames * 2) / sampleStep + 4)

        var lastComputed = globalQuietThresholdRms
        for (center in 0 until n step evalStride) {
            val lo = (center - halfWinFrames).coerceAtLeast(0)
            val hi = (center + halfWinFrames).coerceAtMost(n - 1)
            var count = 0
            var idx = lo
            while (idx <= hi) {
                val v = frameRms[idx]
                if (v > 1e-6f && count < scratch.size) {
                    scratch[count++] = v
                }
                idx += sampleStep
            }
            val threshold = if (count == 0) {
                globalQuietThresholdRms
            } else {
                scratch.sort(0, count)
                val localFloor = percentileSortedArray(scratch, count, 0.15f)
                val localSpeech = percentileSortedArray(scratch, count, 0.85f)
                val minActiveSpeech = max(localFloor * 2.2f, globalSpeechRms * 0.04f)
                if (localSpeech >= minActiveSpeech) {
                    max(localSpeech * 0.16f, localFloor * 1.45f)
                        .coerceAtMost(localSpeech * 0.45f)
                        .coerceAtLeast(1e-6f)
                } else {
                    // Window has no speech (e.g. a >6s silence stretch): keep floor-safe global threshold
                    // so long pure silence isn't split into noisy fragments.
                    max(globalQuietThresholdRms, max(globalFloorRms, localFloor) * 1.45f)
                        .coerceAtMost(globalSpeechRms * 0.45f)
                        .coerceAtLeast(1e-6f)
                }
            }
            lastComputed = threshold
            val fillEnd = min(n, center + evalStride)
            for (k in center until fillEnd) {
                out[k] = lastComputed
            }
        }
        return out
    }

    /**
     * Corrects word start/end boundaries when a transcription timestamp over-extends
     * across clear leading or trailing silence (>= [WORD_SILENCE_TRIM_MIN_MS]).
     * Never trims words whose frames do not cross the local speech threshold (protects whispers).
     */
    fun correctWordBoundariesFromAudio(
        analysis: AudioRmsAnalysis,
        words: List<Word>
    ): List<Word> {
        val frames = analysis.frameRms
        if (frames.isEmpty() || words.isEmpty() || analysis.speechRms <= 0f) return words
        val frameDur = analysis.frameDurationMs.coerceAtLeast(1L)
        val clipDur = analysis.clipDurationMs.coerceAtLeast(1L)

        return words.map { w ->
            if (w.outsideClip || w.endMs <= w.startMs) return@map w
            val clampedStart = w.startMs.coerceIn(0L, clipDur)
            val clampedEnd = w.endMs.coerceIn(clampedStart, clipDur)
            if (clampedEnd - clampedStart <= MIN_CORRECTED_WORD_MS) return@map w

            val firstFrame = (clampedStart / frameDur).toInt().coerceIn(0, frames.lastIndex)
            val lastFrame = ((clampedEnd - 1L) / frameDur).toInt().coerceIn(firstFrame, frames.lastIndex)

            var firstActive = -1
            var lastActive = -1
            for (f in firstFrame..lastFrame) {
                val threshold = analysis.thresholdAtFrame(f)
                if (frames[f] > threshold) {
                    if (firstActive < 0) firstActive = f
                    lastActive = f
                }
            }

            // If no frame clearly exceeds threshold (e.g. very soft whisper), preserve word timing untouched
            if (firstActive < 0 || lastActive < 0) return@map w

            val leadingSilenceMs = (firstActive - firstFrame) * frameDur
            val trailingSilenceMs = (lastFrame - lastActive) * frameDur

            var newStart = clampedStart
            var newEnd = clampedEnd
            if (leadingSilenceMs >= WORD_SILENCE_TRIM_MIN_MS) {
                newStart = max(clampedStart, firstActive * frameDur - WORD_BOUNDARY_GUARD_MS)
            }
            if (trailingSilenceMs >= WORD_SILENCE_TRIM_MIN_MS) {
                newEnd = min(clampedEnd, (lastActive + 1L) * frameDur + WORD_BOUNDARY_GUARD_MS)
            }

            val minKeep = min(clampedEnd - clampedStart, MIN_CORRECTED_WORD_MS)
            if (newEnd - newStart < minKeep) {
                w
            } else if (newStart != w.startMs || newEnd != w.endMs) {
                w.copy(startMs = newStart, endMs = newEnd)
            } else {
                w
            }
        }
    }

    /**
     * Finds pause cuts from analyzed frames using:
     * 1) Local nearby speech/noise-floor adaptive quietness threshold.
     * 2) Audio-corrected word boundaries so bloated Whisper word spans don't hide real pauses,
     *    while keeping spoken words completely protected.
     * 3) Contiguous quiet stretches > [minPauseMs] outside active speech and word spans.
     * 4) Safety buffer: keeps [EDGE_PADDING_MS] (~0.15 s) of breathing room on both sides of every cut.
     */
    fun detectPauses(
        analysis: AudioRmsAnalysis,
        words: List<Word>,
        minPauseMs: Long
    ): List<DetectedPause> {
        val frames = analysis.frameRms
        if (frames.isEmpty() || analysis.speechRms <= 0f || analysis.quietThresholdRms <= 0f) {
            return emptyList()
        }

        val frameDur = analysis.frameDurationMs.coerceAtLeast(1L)
        val clipDur = analysis.clipDurationMs.coerceAtLeast(1L)

        // 1. Identify contiguous quiet intervals in ms using local nearby threshold
        val rawQuietRuns = mutableListOf<LongRange>()
        var runStartFrame = -1
        for (i in frames.indices) {
            val isQuiet = frames[i] <= analysis.thresholdAtFrame(i)
            if (isQuiet && runStartFrame < 0) {
                runStartFrame = i
            } else if (!isQuiet && runStartFrame >= 0) {
                val startMs = (runStartFrame * frameDur).coerceIn(0L, clipDur)
                val endMs = (i * frameDur).coerceIn(startMs, clipDur)
                if (endMs > startMs) {
                    rawQuietRuns.add(startMs..endMs)
                }
                runStartFrame = -1
            }
        }
        if (runStartFrame >= 0) {
            val startMs = (runStartFrame * frameDur).coerceIn(0L, clipDur)
            if (clipDur > startMs) {
                rawQuietRuns.add(startMs..clipDur)
            }
        }
        if (rawQuietRuns.isEmpty()) return emptyList()

        // 2. Correct word boundaries over clear silence before protecting spoken words
        val correctedWords = correctWordBoundariesFromAudio(analysis, words)
        val protectedWordSpans = mergeRanges(
            correctedWords.asSequence()
                .filter { !it.outsideClip }
                .map { w ->
                    val s = w.startMs.coerceIn(0L, clipDur)
                    val e = w.endMs.coerceIn(s, clipDur)
                    s..e
                }
                .filter { it.last > it.first }
                .toList()
        )

        // 3. Subtract word spans from each quiet run, enforce > minPauseMs, keep breathing room each side
        val results = mutableListOf<DetectedPause>()
        for (quietRun in rawQuietRuns) {
            val safeQuietPieces = subtractProtectedRanges(quietRun, protectedWordSpans)
            for (piece in safeQuietPieces) {
                val quietLen = piece.last - piece.first
                if (quietLen <= minPauseMs) continue

                val cutStart = piece.first + EDGE_PADDING_MS
                val cutEnd = piece.last - EDGE_PADDING_MS
                if (cutEnd - cutStart < MIN_MEANINGFUL_CUT_MS) continue

                results.add(
                    DetectedPause(
                        id = "pause_${cutStart}_$cutEnd",
                        cutStartMs = cutStart,
                        cutEndMs = cutEnd,
                        rawQuietStartMs = piece.first,
                        rawQuietEndMs = piece.last
                    )
                )
            }
        }
        return results
    }

    /**
     * Convenience wrapper for tests / synchronous callers passing raw RMS frames.
     */
    fun detectPausesFromFrames(
        frameRms: FloatArray,
        frameDurationMs: Long,
        words: List<Word>,
        clipDurationMs: Long,
        minPauseMs: Long,
        waveformBinCount: Int = DEFAULT_WAVEFORM_BINS
    ): Pair<AudioRmsAnalysis, List<DetectedPause>> {
        val analysis = buildAnalysisFromFrames(
            frameRms = frameRms,
            frameDurationMs = frameDurationMs,
            clipDurationMs = clipDurationMs,
            waveformBinCount = waveformBinCount
        )
        return analysis to detectPauses(analysis, words, minPauseMs)
    }

    /**
     * Computes contiguous kept source segments inside [[clipStartMs], [clipEndMs]] after
     * removing clip-relative [cuts], tagging internal cut joins with micro fade durations.
     */
    fun computeKeptSegments(
        clipStartMs: Long,
        clipEndMs: Long,
        cuts: List<PauseCutEdit>,
        joinFadeMs: Long = JOIN_FADE_MS
    ): List<KeptSegment> {
        val safeEnd = max(clipEndMs, clipStartMs + 100L)
        val clipDuration = safeEnd - clipStartMs
        val normalized = normalizeCuts(cuts)
            .mapNotNull { cut ->
                val s = cut.startMs.coerceIn(0L, clipDuration)
                val e = cut.endMs.coerceIn(s, clipDuration)
                if (e > s) PauseCutEdit(cut.id, s, e) else null
            }
        if (normalized.isEmpty()) {
            return listOf(KeptSegment(sourceStartMs = clipStartMs, sourceEndMs = safeEnd))
        }

        val rawSegments = mutableListOf<LongRange>()
        var cursor = 0L
        for (cut in normalized) {
            if (cut.startMs > cursor) {
                rawSegments.add((clipStartMs + cursor)..(clipStartMs + cut.startMs))
            }
            cursor = max(cursor, cut.endMs)
        }
        if (cursor < clipDuration) {
            rawSegments.add((clipStartMs + cursor)..safeEnd)
        }

        val meaningful = rawSegments.filter { it.last - it.first >= 20L }
        if (meaningful.isEmpty()) {
            return listOf(KeptSegment(sourceStartMs = clipStartMs, sourceEndMs = safeEnd))
        }
        if (meaningful.size == 1) {
            val single = meaningful.first()
            return listOf(KeptSegment(sourceStartMs = single.first, sourceEndMs = single.last))
        }

        return meaningful.mapIndexed { idx, range ->
            val maxSafeFade = ((range.last - range.first) / 3L).coerceAtMost(joinFadeMs.coerceAtLeast(0L))
            KeptSegment(
                sourceStartMs = range.first,
                sourceEndMs = range.last,
                joinFadeInMs = if (idx > 0) maxSafeFade else 0L,
                joinFadeOutMs = if (idx < meaningful.lastIndex) maxSafeFade else 0L
            )
        }
    }

    /**
     * Shifts caption word timings left to account for removed [cuts] while keeping
     * all original fields intact. Cuts must be in clip-relative milliseconds.
     */
    fun shiftWordsForPauseCuts(
        words: List<Word>,
        cuts: List<PauseCutEdit>
    ): List<Word> {
        if (cuts.isEmpty() || words.isEmpty()) return words
        val normalizedCuts = normalizeCuts(cuts)
        if (normalizedCuts.isEmpty()) return words

        return words.map { w ->
            if (w.outsideClip) {
                w
            } else {
                val newStart = sourceRelToEditedMs(w.startMs, normalizedCuts)
                val rawNewEnd = sourceRelToEditedMs(w.endMs, normalizedCuts)
                val minEnd = if (w.endMs > w.startMs) newStart + 40L else newStart
                w.copy(
                    startMs = newStart,
                    endMs = max(rawNewEnd, minEnd)
                )
            }
        }
    }

    /**
     * Inverse of [shiftWordsForPauseCuts]: restores words currently in edited timeline back to
     * clip-relative source timestamps, preserving every manual text, style, key, and emoji edit.
     */
    fun unshiftWordsFromPauseCuts(
        words: List<Word>,
        cuts: List<PauseCutEdit>
    ): List<Word> {
        if (cuts.isEmpty() || words.isEmpty()) return words
        val normalizedCuts = normalizeCuts(cuts)
        if (normalizedCuts.isEmpty()) return words

        return words.map { w ->
            if (w.outsideClip) {
                w
            } else {
                val origStart = editedRelToSourceMs(w.startMs, normalizedCuts)
                val rawOrigEnd = editedWordEndToSourceMs(w.endMs, origStart, normalizedCuts)
                val minEnd = if (w.endMs > w.startMs) origStart + 40L else origStart
                w.copy(
                    startMs = origStart,
                    endMs = max(rawOrigEnd, minEnd)
                )
            }
        }
    }

    fun remapEditedTimestamp(
        editedMs: Long,
        oldCuts: List<PauseCutEdit>,
        newCuts: List<PauseCutEdit>
    ): Long {
        val oldNorm = normalizeCuts(oldCuts)
        val newNorm = normalizeCuts(newCuts)
        if (oldNorm.isEmpty() && newNorm.isEmpty()) return editedMs.coerceAtLeast(0L)
        val sourceMs = if (oldNorm.isEmpty()) editedMs.coerceAtLeast(0L) else editedRelToSourceMs(editedMs, oldNorm)
        return if (newNorm.isEmpty()) sourceMs else sourceRelToEditedMs(sourceMs, newNorm)
    }

    fun shiftFlashesForPauseCuts(
        flashes: List<HookFlash>,
        oldCuts: List<PauseCutEdit>,
        newCuts: List<PauseCutEdit>,
        editedDurationSec: Float
    ): List<HookFlash> {
        if (flashes.isEmpty()) return flashes
        val safeMaxSec = editedDurationSec.coerceAtLeast(0.2f)
        return flashes.map { flash ->
            val oldStartMs = (flash.startSec * 1000f).toLong().coerceAtLeast(0L)
            val newStartMs = remapEditedTimestamp(oldStartMs, oldCuts, newCuts)
            val maxStart = (safeMaxSec - flash.durationSec).coerceAtLeast(0f)
            flash.copy(startSec = (newStartMs / 1000f).coerceIn(0f, maxStart))
        }
    }

    fun shiftSoundsForPauseCuts(
        cues: List<SoundCue>,
        oldCuts: List<PauseCutEdit>,
        newCuts: List<PauseCutEdit>,
        editedDurationSec: Float
    ): List<SoundCue> = cues.map { cue ->
        val oldStartMs = (cue.startSec * 1000f).toLong().coerceAtLeast(0L)
        val newStartSec = remapEditedTimestamp(oldStartMs, oldCuts, newCuts) / 1000f
        cue.copy(startSec = newStartSec.coerceIn(0f, editedDurationSec.coerceAtLeast(0f)))
    }

    fun shiftHookTitleForPauseCuts(
        hookTitle: HookTitle,
        oldCuts: List<PauseCutEdit>,
        newCuts: List<PauseCutEdit>,
        editedDurationSec: Float
    ): HookTitle {
        val safeMaxSec = editedDurationSec.coerceAtLeast(0.2f)
        val oldStartMs = (hookTitle.startSec * 1000f).toLong().coerceAtLeast(0L)
        val newStartSec = (remapEditedTimestamp(oldStartMs, oldCuts, newCuts) / 1000f)
            .coerceIn(0f, (safeMaxSec - 0.5f).coerceAtLeast(0f))
        if (hookTitle.durationMode is HookTitleDuration.WholeClip && hookTitle.durationSec == null) {
            return hookTitle.copy(startSec = newStartSec)
        }
        val oldDurSec = hookTitle.durationSec
            ?: (hookTitle.durationMode as? HookTitleDuration.FirstSeconds)?.seconds?.toFloat()
            ?: return hookTitle.copy(startSec = newStartSec)
        val oldEndMs = ((hookTitle.startSec + oldDurSec) * 1000f).toLong().coerceAtLeast(oldStartMs)
        val newEndMs = remapEditedTimestamp(oldEndMs, oldCuts, newCuts)
        val newStartMs = (newStartSec * 1000f).toLong()
        val newDurSec = ((newEndMs - newStartMs).coerceAtLeast(500L) / 1000f)
            .coerceAtMost((safeMaxSec - newStartSec).coerceAtLeast(0.5f))
        return if (hookTitle.durationSec != null) {
            hookTitle.copy(startSec = newStartSec, durationSec = newDurSec)
        } else {
            hookTitle.copy(
                startSec = newStartSec,
                durationMode = HookTitleDuration.FirstSeconds(seconds = newDurSec.roundToInt().coerceAtLeast(1))
            )
        }
    }

    fun shiftTextCardsForPauseCuts(
        cards: List<TextCard>,
        oldCuts: List<PauseCutEdit>,
        newCuts: List<PauseCutEdit>,
        editedDurationMs: Long
    ): List<TextCard> {
        if (cards.isEmpty()) return cards
        val safeMaxMs = editedDurationMs.coerceAtLeast(200L)
        return cards.map { card ->
            val newStart = remapEditedTimestamp(card.startMs, oldCuts, newCuts)
                .coerceIn(0L, (safeMaxMs - 200L).coerceAtLeast(0L))
            val newEnd = remapEditedTimestamp(card.startMs + card.durationMs, oldCuts, newCuts)
                .coerceIn(newStart + 200L, safeMaxMs)
            card.copy(startMs = newStart, durationMs = (newEnd - newStart).coerceAtLeast(200L))
        }
    }

    /**
     * Maps a clip-relative source timestamp (0..clipDuration) into the tightened timeline
     * after removing [cuts].
     */
    fun sourceRelToEditedMs(sourceRelMs: Long, cuts: List<PauseCutEdit>): Long {
        if (cuts.isEmpty()) return sourceRelMs.coerceAtLeast(0L)
        var removedBefore = 0L
        for (cut in cuts) {
            if (sourceRelMs >= cut.endMs) {
                removedBefore += (cut.endMs - cut.startMs).coerceAtLeast(0L)
            } else if (sourceRelMs > cut.startMs) {
                removedBefore += (sourceRelMs - cut.startMs).coerceAtLeast(0L)
                break
            } else {
                break
            }
        }
        return (sourceRelMs - removedBefore).coerceAtLeast(0L)
    }

    /**
     * Inverse of [sourceRelToEditedMs]: maps an edited clip-relative timestamp back
     * into clip-relative source time accounting for [cuts].
     */
    fun editedRelToSourceMs(editedRelMs: Long, cuts: List<PauseCutEdit>): Long {
        if (cuts.isEmpty()) return editedRelMs.coerceAtLeast(0L)
        val sorted = normalizeCuts(cuts)
        var src = editedRelMs.coerceAtLeast(0L)
        for (cut in sorted) {
            if (src >= cut.startMs) {
                src += cut.durationMs
            } else {
                break
            }
        }
        return src
    }

    private fun editedWordEndToSourceMs(
        editedEndMs: Long,
        origStartMs: Long,
        sortedCuts: List<PauseCutEdit>
    ): Long {
        var src = editedEndMs.coerceAtLeast(0L)
        for (cut in sortedCuts) {
            if (src > cut.startMs || (src == cut.startMs && origStartMs >= cut.startMs)) {
                src += cut.durationMs
            } else {
                break
            }
        }
        return src
    }

    fun normalizeCuts(cuts: List<PauseCutEdit>): List<PauseCutEdit> {
        if (cuts.isEmpty()) return emptyList()
        val sorted = cuts.filter { it.endMs > it.startMs }.sortedBy { it.startMs }
        if (sorted.isEmpty()) return emptyList()
        val merged = mutableListOf<PauseCutEdit>()
        for (c in sorted) {
            val last = merged.lastOrNull()
            if (last != null && c.startMs <= last.endMs) {
                merged[merged.lastIndex] = last.copy(endMs = max(last.endMs, c.endMs))
            } else {
                merged.add(c)
            }
        }
        return merged
    }

    private fun mergeRanges(ranges: List<LongRange>): List<LongRange> {
        if (ranges.isEmpty()) return emptyList()
        val sorted = ranges.sortedBy { it.first }
        val merged = mutableListOf<LongRange>()
        for (r in sorted) {
            val last = merged.lastOrNull()
            if (last != null && r.first <= last.last) {
                merged[merged.lastIndex] = last.first..max(last.last, r.last)
            } else {
                merged.add(r)
            }
        }
        return merged
    }

    private fun subtractProtectedRanges(
        target: LongRange,
        protectedMerged: List<LongRange>
    ): List<LongRange> {
        if (protectedMerged.isEmpty()) return listOf(target)
        val pieces = mutableListOf<LongRange>()
        var cursor = target.first
        for (p in protectedMerged) {
            if (p.last <= cursor) continue
            if (p.first >= target.last) break
            if (p.first > cursor) {
                pieces.add(cursor..min(p.first, target.last))
            }
            cursor = max(cursor, p.last)
            if (cursor >= target.last) break
        }
        if (cursor < target.last) {
            pieces.add(cursor..target.last)
        }
        return pieces.filter { it.last > it.first }
    }

    private fun percentileSorted(sorted: List<Float>, fraction: Float): Float {
        if (sorted.isEmpty()) return 0f
        if (sorted.size == 1) return sorted[0]
        val clamped = fraction.coerceIn(0f, 1f)
        val pos = clamped * (sorted.size - 1)
        val lo = pos.toInt().coerceIn(0, sorted.lastIndex)
        val hi = (lo + 1).coerceIn(0, sorted.lastIndex)
        val t = pos - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * t
    }

    private fun percentileSortedArray(sorted: FloatArray, count: Int, fraction: Float): Float {
        if (count <= 0) return 0f
        if (count == 1) return sorted[0]
        val clamped = fraction.coerceIn(0f, 1f)
        val pos = clamped * (count - 1)
        val lo = pos.toInt().coerceIn(0, count - 1)
        val hi = (lo + 1).coerceIn(0, count - 1)
        val t = pos - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * t
    }

    private fun computeWaveformBins(
        frameRms: FloatArray,
        binCount: Int,
        speechRms: Float
    ): List<Float> {
        if (binCount <= 0) return emptyList()
        if (frameRms.isEmpty() || speechRms <= 0f) return List(binCount) { 0.08f }
        val denom = (speechRms * 1.25f).coerceAtLeast(1e-5f)
        return List(binCount) { bin ->
            val start = (bin * frameRms.size) / binCount
            val end = (((bin + 1) * frameRms.size) / binCount).coerceAtLeast(start + 1).coerceAtMost(frameRms.size)
            var peak = 0f
            for (i in start until end) {
                if (frameRms[i] > peak) peak = frameRms[i]
            }
            (peak / denom).coerceIn(0.05f, 1f)
        }
    }
}
