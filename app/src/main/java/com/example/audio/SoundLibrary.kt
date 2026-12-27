package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.example.domain.model.Clip
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class SoundInfo(val id: String, val name: String, val builtIn: Boolean)

/** Built-in (assets/sfx) and user-imported (filesDir/sfx) sound effects, all 16-bit WAV. */
object SoundLibrary {
    const val FLASH_SOUND_ID = "builtin:flash"
    const val MAX_SOUND_MS = 15_000L
    private const val MAX_SOURCE_MS = 60_000L

    private val builtIns = listOf(
        "correct_ding" to "Correct ding",
        "wrong_buzzer" to "Wrong buzzer",
        "fail" to "Fail",
        "flash" to "Flash",
        "shutter" to "Camera shutter",
        "shutter_burst" to "Shutter burst"
    )

    private val cache = ConcurrentHashMap<String, PcmSound>()

    private fun importDir(context: Context) = File(context.filesDir, "sfx").apply { mkdirs() }

    fun list(context: Context): List<SoundInfo> {
        val imported = importDir(context).listFiles { f -> f.name.endsWith(".wav") }
            .orEmpty()
            .sortedBy { it.lastModified() }
            .map { SoundInfo("user:${it.name}", it.name.substringAfter("__").removeSuffix(".wav"), false) }
        return builtIns.map { SoundInfo("builtin:${it.first}", it.second, true) } + imported
    }

    fun nameOf(context: Context, id: String): String =
        list(context).find { it.id == id }?.name ?: "Missing sound"

    /** Returns null (and logs) if the sound was deleted or cannot be read. */
    fun load(context: Context, id: String): PcmSound? = cache[id] ?: try {
        val bytes = if (id.startsWith("builtin:")) {
            context.assets.open("sfx/${id.removePrefix("builtin:")}.wav").use { it.readBytes() }
        } else {
            File(importDir(context), id.removePrefix("user:")).readBytes()
        }
        parseWav(bytes).also { cache[id] = it }
    } catch (e: Exception) {
        AppErrorReporter.report("SoundLibrary.load", e, AppErrorSeverity.WARNING, showBanner = false)
        null
    }

    /** Every sound a clip should play: its own cues plus sounds paired with flashes. */
    fun timedSounds(context: Context, clip: Clip): List<TimedSound> {
        val hits = clip.soundCues.map { Triple(it.soundId, it.startSec, it.volume) } +
            clip.hookFlashes.mapNotNull { f -> f.soundId?.let { Triple(it, f.startSec, f.soundVolume) } }
        return hits.mapNotNull { (id, start, volume) ->
            load(context, id)?.let { TimedSound(start, volume, it) }
        }
    }

    fun delete(context: Context, id: String) {
        if (!id.startsWith("user:")) return
        File(importDir(context), id.removePrefix("user:")).delete()
        cache.remove(id)
    }

    /** Saves the [startMs, endMs] part of [source] as a new library sound. */
    fun saveTrimmed(context: Context, source: PcmSound, startMs: Long, endMs: Long, name: String): SoundInfo {
        val from = (startMs * source.sampleRate / 1000L).toInt().coerceIn(0, source.samples.size)
        val to = (endMs.coerceAtMost(startMs + MAX_SOUND_MS) * source.sampleRate / 1000L).toInt()
            .coerceIn(from, source.samples.size)
        require(to > from) { "Selection is empty" }
        val safeName = name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(40).ifBlank { "My sound" }
        val file = File(importDir(context), "${UUID.randomUUID()}__$safeName.wav")
        file.writeBytes(writeWav(source.samples.copyOfRange(from, to), source.sampleRate))
        return SoundInfo("user:${file.name}", safeName, false)
    }

    fun writeWav(samples: FloatArray, sampleRate: Int): ByteArray {
        val dataSize = samples.size * 2
        val b = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + dataSize).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
        b.putInt(sampleRate).putInt(sampleRate * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(dataSize)
        samples.forEach { b.putShort((it.coerceIn(-1f, 1f) * 32767f).toInt().toShort()) }
        return b.array()
    }

    fun parseWav(bytes: ByteArray): PcmSound {
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12
        var rate = 44100
        var channels = 1
        while (pos + 8 <= bytes.size) {
            val tag = String(bytes, pos, 4)
            val size = b.getInt(pos + 4)
            if (tag == "fmt ") {
                channels = b.getShort(pos + 10).toInt().coerceAtLeast(1)
                rate = b.getInt(pos + 12)
            } else if (tag == "data") {
                val frames = minOf(size, bytes.size - pos - 8) / (2 * channels)
                val out = FloatArray(frames) { f ->
                    var sum = 0f
                    for (c in 0 until channels) sum += b.getShort(pos + 8 + (f * channels + c) * 2) / 32768f
                    sum / channels
                }
                return PcmSound(out, rate)
            }
            pos += 8 + size + (size and 1)
        }
        throw IllegalArgumentException("Not a 16-bit WAV file")
    }

    /** Decodes any audio file the phone supports to mono PCM (first 60 s). Call off the main thread. */
    fun decode(context: Context, uri: Uri): PcmSound {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio in this file")
            val format = extractor.getTrackFormat(track)
            extractor.selectTrack(track)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            var out = FloatArray(rate * 4)
            var count = 0
            fun append(value: Float) {
                if (count >= out.size) out = out.copyOf(out.size * 2)
                out[count++] = value
            }

            if (mime == "audio/raw") {
                // Already PCM (e.g. WAV): the extractor hands out samples directly.
                val chunk = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
                while (count < rate * MAX_SOURCE_MS / 1000) {
                    chunk.clear()
                    val n = extractor.readSampleData(chunk, 0)
                    if (n < 0) break
                    for (f in 0 until n / (2 * channels)) {
                        var sum = 0f
                        for (c in 0 until channels) sum += chunk.getShort((f * channels + c) * 2) / 32768f
                        append(sum / channels)
                    }
                    extractor.advance()
                }
            } else {
                val codec = MediaCodec.createDecoderByType(mime)
                decoder = codec
                codec.configure(format, null, null, 0)
                codec.start()
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var idle = 0
                while (idle < 500 && count < rate * MAX_SOURCE_MS / 1000) {
                    if (!inputDone) {
                        val i = codec.dequeueInputBuffer(10_000L)
                        if (i >= 0) {
                            val n = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                            if (n < 0) {
                                codec.queueInputBuffer(i, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(i, 0, n, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val o = codec.dequeueOutputBuffer(info, 10_000L)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    } else if (o >= 0) {
                        idle = 0
                        val buf = codec.getOutputBuffer(o)!!
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        val data = buf.slice().order(ByteOrder.nativeOrder())
                        val width = if (isFloat) 4 else 2
                        repeat(data.remaining() / (width * channels)) {
                            var sum = 0f
                            for (c in 0 until channels) sum += if (isFloat) data.float else data.short / 32768f
                            append(sum / channels)
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                    } else {
                        idle++
                    }
                }
            }
            require(count > 0) { "Could not read any audio from this file" }
            return PcmSound(out.copyOf(count), rate)
        } finally {
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            extractor.release()
        }
    }

    /** Plays a sound on top of whatever is already playing (e.g. the clip's voice). */
    fun play(sound: PcmSound, volume: Float, startMs: Long = 0L, endMs: Long = sound.durationMs) {
        try {
            val from = (startMs * sound.sampleRate / 1000L).toInt().coerceIn(0, sound.samples.size)
            val to = (endMs * sound.sampleRate / 1000L).toInt().coerceIn(from, sound.samples.size)
            if (to <= from) return
            val pcm = ShortArray(to - from) { (sound.samples[from + it].coerceIn(-1f, 1f) * 32767f).toInt().toShort() }
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sound.sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            track.write(pcm, 0, pcm.size)
            track.setVolume(volume.coerceIn(0f, 1f))
            track.play()
            Handler(Looper.getMainLooper()).postDelayed(
                { runCatching { track.release() } },
                pcm.size * 1000L / sound.sampleRate + 300L
            )
        } catch (e: Exception) {
            AppErrorReporter.report("SoundLibrary.play", e, AppErrorSeverity.WARNING, showBanner = false)
        }
    }
}
