package com.example.domain.transcription

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

object AudioExtractor {

    private const val TARGET_SAMPLE_RATE = 16000
    private const val TIMEOUT_US = 10000L

    /**
     * Decodes ONLY the specified clip range [startMs, endMs] from [sourceUriString]
     * directly into 16 kHz mono float PCM array (-1.0f .. 1.0f).
     *
     * Streaming implementation:
     * - Discards source audio outside [startMs, endMs] immediately.
     * - Never boxes floats into ArrayList<Float>; uses pre-allocated primitive FloatArray.
     * - Resamples on the fly to 16 kHz so high-rate source samples (44.1k/48k) are not buffered.
     * - Catches OutOfMemoryError and falls back gracefully.
     */
    suspend fun extractClipAudioPcm(
        context: Context,
        sourceUriString: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit = {},
        throwOnFailure: Boolean = false
    ): FloatArray = withContext(Dispatchers.IO) {
        val durationMs = (endMs - startMs).coerceAtLeast(100L)
        val startUs = startMs * 1000L
        val endUs = endMs * 1000L

        val extractor = MediaExtractor()
        try {
            val uri = Uri.parse(sourceUriString)
            if (sourceUriString.startsWith("file://")) {
                val f = File(uri.path ?: "")
                extractor.setDataSource(f.absolutePath)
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
                if (throwOnFailure) {
                    throw IllegalStateException("No audio track found in the selected video.")
                }
                val sampleCount = ((durationMs * TARGET_SAMPLE_RATE) / 1000).toInt()
                return@withContext FloatArray(sampleCount)
            }

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: ""
            val decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val sourceSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE, 44100)
            val channelCount = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT, 2)

            // Expected samples at 16 kHz
            val expectedSamples = ((durationMs * TARGET_SAMPLE_RATE) / 1000).toInt() + 16000
            var outputSamples = FloatArray(expectedSamples)
            var outputCount = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var isEos = false

            // Streaming resampler state
            val resampleRatio = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
            var sourceSampleCounter = 0.0
            var nextTargetSampleIdx = 0L

            try {
                while (!isEos) {
                    coroutineContext.ensureActive()

                    // Feed input buffer
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuffer: ByteBuffer? = decoder.getInputBuffer(inIndex)
                        if (inBuffer != null) {
                            val sampleSize = extractor.readSampleData(inBuffer, 0)
                            val sampleTimeUs = extractor.sampleTime

                            if (sampleSize < 0 || sampleTimeUs > endUs) {
                                decoder.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                isEos = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }

                    // Process decoded output buffer
                    var outIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    while (outIndex >= 0) {
                        coroutineContext.ensureActive()
                        val outBuffer = decoder.getOutputBuffer(outIndex)
                        val presentationUs = bufferInfo.presentationTimeUs

                        if (outBuffer != null && bufferInfo.size > 0 && presentationUs >= startUs && presentationUs <= endUs) {
                            outBuffer.position(bufferInfo.offset)
                            outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                            outBuffer.order(ByteOrder.LITTLE_ENDIAN)

                            val shortBuffer = outBuffer.asShortBuffer()
                            while (shortBuffer.hasRemaining()) {
                                var sum = 0f
                                for (ch in 0 until channelCount) {
                                    if (shortBuffer.hasRemaining()) {
                                        val s = shortBuffer.get()
                                        sum += (s / 32768.0f)
                                    }
                                }
                                val monoSample = (sum / channelCount.coerceAtLeast(1)).coerceIn(-1.0f, 1.0f)

                                // Downsample on the fly to 16 kHz
                                if (sourceSampleRate == TARGET_SAMPLE_RATE) {
                                    if (outputCount >= outputSamples.size) {
                                        outputSamples = outputSamples.copyOf(outputSamples.size * 2)
                                    }
                                    outputSamples[outputCount++] = monoSample
                                } else {
                                    val targetIdx = (sourceSampleCounter / resampleRatio).toLong()
                                    if (targetIdx >= nextTargetSampleIdx) {
                                        if (outputCount >= outputSamples.size) {
                                            outputSamples = outputSamples.copyOf(outputSamples.size * 2)
                                        }
                                        outputSamples[outputCount++] = monoSample
                                        nextTargetSampleIdx = targetIdx + 1
                                    }
                                    sourceSampleCounter++
                                }
                            }

                            val progress = ((presentationUs - startUs).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                            onProgress(progress * 0.4f)
                        }

                        decoder.releaseOutputBuffer(outIndex, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            isEos = true
                            break
                        }
                        outIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                    }
                }
            } finally {
                try {
                    decoder.stop()
                    decoder.release()
                } catch (e: Exception) {
                    com.example.util.AppErrorReporter.report("AudioExtractor.releaseDecoder", e, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
                }
            }

            return@withContext if (outputCount == outputSamples.size) {
                outputSamples
            } else {
                outputSamples.copyOf(outputCount)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (oom: OutOfMemoryError) {
            com.example.util.AppErrorReporter.report("AudioExtractor.extractClipAudioPcm", oom, com.example.util.AppErrorSeverity.ERROR, showBanner = false)
            if (throwOnFailure) {
                throw IllegalStateException("Not enough memory to decode audio for this clip.", oom)
            }
            val sampleCount = ((durationMs * TARGET_SAMPLE_RATE) / 1000).toInt()
            return@withContext FloatArray(sampleCount)
        } catch (e: Exception) {
            com.example.util.AppErrorReporter.report("AudioExtractor.extractClipAudioPcm", e, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
            if (throwOnFailure) {
                if (e is IllegalStateException) throw e
                throw IllegalStateException("Unable to read audio track: ${e.localizedMessage ?: "Unsupported or missing media"}", e)
            }
            val sampleCount = ((durationMs * TARGET_SAMPLE_RATE) / 1000).toInt()
            return@withContext FloatArray(sampleCount)
        } finally {
            try {
                extractor.release()
            } catch (e: Exception) {
                com.example.util.AppErrorReporter.report("AudioExtractor.releaseExtractor", e, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
            }
        }
    }
}
