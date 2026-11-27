package com.example.data.repository

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.example.ui.components.ClipWaveformMath
import com.example.ui.components.WaveformUiState
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/**
 * Extracts a lightweight normalized RMS audio waveform ([binCount] bars) for any local/SAF video
 * without allocating large PCM arrays, keeping memory bounded even on 2-hour recordings.
 */
object WaveformExtractor {

    private const val TIMEOUT_US = 8_000L
    private const val FULL_DECODE_THRESHOLD_MS = 180_000L // Stream sequentially under 3m; sparse-seek above 3m

    suspend fun extractWaveform(
        context: Context,
        sourceUriString: String,
        fallbackDurationMs: Long,
        binCount: Int = ClipWaveformMath.DEFAULT_BIN_COUNT
    ): WaveformUiState.Ready = withContext(Dispatchers.IO) {
        val safeBins = binCount.coerceIn(24, 480)
        val extractor = MediaExtractor()
        try {
            val uri = Uri.parse(sourceUriString)
            if (sourceUriString.startsWith("file://")) {
                val f = File(uri.path ?: "")
                if (!f.exists() || !f.canRead()) {
                    return@withContext WaveformUiState.Ready(List(safeBins) { 0f }, hasAudioTrack = false)
                }
                extractor.setDataSource(f.absolutePath)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }

            if (audioTrackIndex == -1 || inputFormat == null) {
                return@withContext WaveformUiState.Ready(List(safeBins) { 0f }, hasAudioTrack = false)
            }

            val formatDurUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val durationUs = formatDurUs.coerceAtLeast(fallbackDurationMs * 1000L).coerceAtLeast(100_000L)
            val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 1).coerceAtLeast(1)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: return@withContext WaveformUiState.Ready(
                List(safeBins) { 0f },
                hasAudioTrack = false
            )

            extractor.selectTrack(audioTrackIndex)
            val decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val binSumSq = DoubleArray(safeBins)
            val binCountSamples = IntArray(safeBins)
            val bufferInfo = MediaCodec.BufferInfo()

            try {
                if (durationUs <= FULL_DECODE_THRESHOLD_MS * 1000L) {
                    decodeStreamingBins(
                        extractor = extractor,
                        decoder = decoder,
                        bufferInfo = bufferInfo,
                        durationUs = durationUs,
                        channelCount = channelCount,
                        binCount = safeBins,
                        binSumSq = binSumSq,
                        binCountSamples = binCountSamples
                    )
                } else {
                    decodeSparseBucketBins(
                        extractor = extractor,
                        decoder = decoder,
                        bufferInfo = bufferInfo,
                        durationUs = durationUs,
                        channelCount = channelCount,
                        binCount = safeBins,
                        binSumSq = binSumSq,
                        binCountSamples = binCountSamples
                    )
                }
            } finally {
                try {
                    decoder.stop()
                    decoder.release()
                } catch (e: Exception) {
                    AppErrorReporter.report("WaveformExtractor", e, "Failed releasing audio decoder", severity = AppErrorSeverity.WARNING, showBanner = false)
                }
            }

            val rawRms = FloatArray(safeBins) { i ->
                val cnt = binCountSamples[i]
                if (cnt > 0) sqrt(binSumSq[i] / cnt).toFloat() else 0f
            }
            WaveformUiState.Ready(
                bins = ClipWaveformMath.normalizeBins(rawRms),
                hasAudioTrack = true
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            AppErrorReporter.report("WaveformExtractor", oom, "Out of memory extracting waveform", severity = AppErrorSeverity.WARNING, showBanner = false)
            WaveformUiState.Ready(List(safeBins) { 0f }, hasAudioTrack = false)
        } catch (e: Exception) {
            AppErrorReporter.report("WaveformExtractor", e, "Failed extracting audio waveform: ${e.localizedMessage}", severity = AppErrorSeverity.WARNING, showBanner = false)
            WaveformUiState.Ready(List(safeBins) { 0f }, hasAudioTrack = false)
        } finally {
            try {
                extractor.release()
            } catch (e: Exception) {
                AppErrorReporter.report("WaveformExtractor", e, "Failed releasing MediaExtractor", severity = AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }

    private suspend fun decodeStreamingBins(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        durationUs: Long,
        channelCount: Int,
        binCount: Int,
        binSumSq: DoubleArray,
        binCountSamples: IntArray
    ) {
        extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        var isEos = false
        while (!isEos) {
            coroutineContext.ensureActive()
            val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIdx >= 0) {
                val inBuf = decoder.getInputBuffer(inIdx)
                if (inBuf != null) {
                    val sampleSize = extractor.readSampleData(inBuf, 0)
                    val ptsUs = extractor.sampleTime
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        isEos = true
                    } else {
                        decoder.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                        extractor.advance()
                    }
                }
            }

            var outIdx = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            while (outIdx >= 0) {
                coroutineContext.ensureActive()
                val outBuf = decoder.getOutputBuffer(outIdx)
                if (outBuf != null && bufferInfo.size > 0) {
                    val bucket = ((bufferInfo.presentationTimeUs.coerceAtLeast(0L) * binCount) / durationUs)
                        .toInt()
                        .coerceIn(0, binCount - 1)
                    outBuf.position(bufferInfo.offset)
                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                    outBuf.order(ByteOrder.LITTLE_ENDIAN)
                    val shorts = outBuf.asShortBuffer()
                    var localSumSq = 0.0
                    var localCount = 0
                    while (shorts.hasRemaining()) {
                        var sum = 0f
                        for (ch in 0 until channelCount) {
                            if (shorts.hasRemaining()) {
                                sum += shorts.get() / 32768.0f
                            }
                        }
                        val mono = (sum / channelCount).toDouble()
                        localSumSq += mono * mono
                        localCount++
                    }
                    binSumSq[bucket] += localSumSq
                    binCountSamples[bucket] += localCount
                }
                decoder.releaseOutputBuffer(outIdx, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    isEos = true
                    break
                }
                outIdx = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
            }
        }
    }

    private suspend fun decodeSparseBucketBins(
        extractor: MediaExtractor,
        decoder: MediaCodec,
        bufferInfo: MediaCodec.BufferInfo,
        durationUs: Long,
        channelCount: Int,
        binCount: Int,
        binSumSq: DoubleArray,
        binCountSamples: IntArray
    ) {
        // Sample 2–3 packets at each evenly-spaced bucket timestamp across multi-hour sources
        for (b in 0 until binCount) {
            coroutineContext.ensureActive()
            val targetUs = ((b.toDouble() + 0.5) * durationUs.toDouble() / binCount.toDouble()).toLong()
                .coerceIn(0L, durationUs)
            extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            decoder.flush()

            var packetsQueued = 0
            var decodedFrames = 0
            var tries = 0
            while (decodedFrames < 2 && tries < 8) {
                coroutineContext.ensureActive()
                tries++
                if (packetsQueued < 3) {
                    val inIdx = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIdx >= 0) {
                        val inBuf = decoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            val pts = extractor.sampleTime
                            if (size >= 0) {
                                decoder.queueInputBuffer(inIdx, 0, size, pts, 0)
                                extractor.advance()
                                packetsQueued++
                            } else {
                                decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                packetsQueued = 3
                            }
                        }
                    }
                }

                var outIdx = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                while (outIdx >= 0) {
                    val outBuf = decoder.getOutputBuffer(outIdx)
                    if (outBuf != null && bufferInfo.size > 0) {
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN)
                        val shorts = outBuf.asShortBuffer()
                        var localSumSq = 0.0
                        var localCount = 0
                        while (shorts.hasRemaining()) {
                            var sum = 0f
                            for (ch in 0 until channelCount) {
                                if (shorts.hasRemaining()) {
                                    sum += shorts.get() / 32768.0f
                                }
                            }
                            val mono = (sum / channelCount).toDouble()
                            localSumSq += mono * mono
                            localCount++
                        }
                        binSumSq[b] += localSumSq
                        binCountSamples[b] += localCount
                        decodedFrames++
                    }
                    decoder.releaseOutputBuffer(outIdx, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    outIdx = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                }
            }
        }
    }
}
