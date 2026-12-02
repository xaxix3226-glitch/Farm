package com.example.domain.findclips

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class ExtractedAudioFileInfo(
    val pcmFile: File,
    val totalSamples: Long,
    val durationMs: Long
)

/**
 * Streams video audio into a compact 16 kHz mono 16-bit PCM file on disk so
 * long videos (30-120+ minutes) never cause OutOfMemoryError.
 */
object FindClipsAudioHelper {

    const val TARGET_SAMPLE_RATE = 16000
    private const val TIMEOUT_US = 10000L

    suspend fun extractTo16kMonoPcmFile(
        context: Context,
        sourceUriString: String,
        expectedDurationMs: Long,
        outputPcmFile: File,
        onProgressPercent: (Int) -> Unit = {}
    ): ExtractedAudioFileInfo = withContext(Dispatchers.IO) {
        outputPcmFile.parentFile?.mkdirs()
        if (outputPcmFile.exists()) outputPcmFile.delete()

        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        var fos: BufferedOutputStream? = null

        try {
            val uri = Uri.parse(sourceUriString)
            if (sourceUriString.startsWith("file://")) {
                val f = File(uri.path ?: "")
                if (!f.exists() || !f.canRead()) {
                    throw IllegalStateException("Selected video file is missing or unreadable.")
                }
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
                throw IllegalStateException("No audio track found in the selected video.")
            }

            val formatDurationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val totalDurationMs = maxOf(
                expectedDurationMs,
                formatDurationUs / 1000L
            ).coerceAtLeast(100L)
            val totalDurationUs = totalDurationMs * 1000L

            extractor.selectTrack(audioTrackIndex)
            extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Audio track MIME type is missing.")
            decoder = MediaCodec.createDecoderByType(mime).apply {
                configure(inputFormat, null, null, 0)
                start()
            }

            var sourceSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
            } else 44100
            var channelCount = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2

            var resampleRatio = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
            var sourceSampleCounter = 0.0
            var nextTargetSampleIdx = 0L
            var totalTargetSamples = 0L
            var maxPresentationUs = 0L
            var lastReportedPct = -1

            fos = BufferedOutputStream(FileOutputStream(outputPcmFile), 32 * 1024)
            val bufferInfo = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false

            while (!outputEos) {
                coroutineContext.ensureActive()

                if (!inputEos) {
                    val inIndex = decoder.dequeueInputBuffer(TIMEOUT_US)
                    if (inIndex >= 0) {
                        val inBuffer: ByteBuffer? = decoder.getInputBuffer(inIndex)
                        if (inBuffer != null) {
                            val sampleSize = extractor.readSampleData(inBuffer, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0) {
                                decoder.queueInputBuffer(
                                    inIndex,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputEos = true
                            } else {
                                decoder.queueInputBuffer(inIndex, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                var outIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                while (outIndex >= 0 || outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    coroutineContext.ensureActive()
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFormat = decoder.outputFormat
                        if (outFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sourceSampleRate = outFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8000)
                            resampleRatio = sourceSampleRate.toDouble() / TARGET_SAMPLE_RATE.toDouble()
                        }
                        if (outFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        outIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                        continue
                    }

                    val outBuffer = decoder.getOutputBuffer(outIndex)
                    val presentationUs = bufferInfo.presentationTimeUs
                    if (presentationUs > maxPresentationUs) {
                        maxPresentationUs = presentationUs
                    }

                    if (outBuffer != null && bufferInfo.size > 0 && presentationUs >= 0L) {
                        outBuffer.position(bufferInfo.offset)
                        outBuffer.limit(bufferInfo.offset + bufferInfo.size)
                        outBuffer.order(ByteOrder.LITTLE_ENDIAN)

                        val shortBuffer = outBuffer.asShortBuffer()
                        while (shortBuffer.hasRemaining()) {
                            var sum = 0f
                            for (ch in 0 until channelCount) {
                                if (shortBuffer.hasRemaining()) {
                                    sum += (shortBuffer.get() / 32768.0f)
                                }
                            }
                            val monoSample = (sum / channelCount).coerceIn(-1.0f, 1.0f)
                            val writeSample = if (sourceSampleRate == TARGET_SAMPLE_RATE) {
                                true
                            } else {
                                val targetIdx = (sourceSampleCounter / resampleRatio).toLong()
                                sourceSampleCounter++
                                if (targetIdx >= nextTargetSampleIdx) {
                                    nextTargetSampleIdx = targetIdx + 1
                                    true
                                } else {
                                    false
                                }
                            }
                            if (writeSample) {
                                val pcmShort = (monoSample * 32767f).roundToInt().coerceIn(-32768, 32767)
                                fos.write(pcmShort and 0xFF)
                                fos.write((pcmShort shr 8) and 0xFF)
                                totalTargetSamples++
                            }
                        }

                        val pct = ((presentationUs * 100L) / totalDurationUs.coerceAtLeast(1L))
                            .toInt()
                            .coerceIn(0, 100)
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            onProgressPercent(pct)
                        }
                    }

                    decoder.releaseOutputBuffer(outIndex, false)
                    if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputEos = true
                        break
                    }
                    outIndex = decoder.dequeueOutputBuffer(bufferInfo, TIMEOUT_US)
                }
            }

            fos.flush()
            fos.close()
            fos = null

            if (totalTargetSamples <= 0L) {
                throw IllegalStateException("No audio samples could be decoded from this video.")
            }

            onProgressPercent(100)
            val actualDurationMs = maxOf(
                (totalTargetSamples * 1000L) / TARGET_SAMPLE_RATE,
                maxPresentationUs / 1000L
            )
            ExtractedAudioFileInfo(
                pcmFile = outputPcmFile,
                totalSamples = totalTargetSamples,
                durationMs = actualDurationMs
            )
        } catch (ce: CancellationException) {
            outputPcmFile.delete()
            throw ce
        } catch (oom: OutOfMemoryError) {
            outputPcmFile.delete()
            throw IllegalStateException("Not enough memory to decode audio from this video.", oom)
        } catch (e: Exception) {
            outputPcmFile.delete()
            if (e is IllegalStateException) throw e
            throw IllegalStateException(
                "Unable to read audio track: ${e.localizedMessage ?: "Unsupported or unreadable media"}",
                e
            )
        } finally {
            try {
                fos?.close()
            } catch (_: Exception) {
            }
            try {
                decoder?.stop()
                decoder?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Reads [startSample, endSample) from a 16-bit LE mono PCM file as normalized floats (-1..1).
     */
    fun readPcmWindowAsFloats(
        pcmFile: File,
        startSample: Long,
        endSample: Long
    ): FloatArray {
        val count = (endSample - startSample).coerceAtLeast(0L).toInt()
        if (count == 0 || !pcmFile.exists()) return FloatArray(0)
        val byteBuffer = ByteArray(count * 2)
        var bytesReadTotal = 0
        RandomAccessFile(pcmFile, "r").use { raf ->
            raf.seek(startSample * 2L)
            while (bytesReadTotal < byteBuffer.size) {
                val r = raf.read(byteBuffer, bytesReadTotal, byteBuffer.size - bytesReadTotal)
                if (r <= 0) break
                bytesReadTotal += r
            }
        }
        val samplesRead = bytesReadTotal / 2
        val floats = FloatArray(samplesRead)
        for (i in 0 until samplesRead) {
            val lo = byteBuffer[i * 2].toInt() and 0xFF
            val hi = byteBuffer[i * 2 + 1].toInt()
            val sample = (hi shl 8) or lo
            floats[i] = sample / 32768.0f
        }
        return floats
    }
}
