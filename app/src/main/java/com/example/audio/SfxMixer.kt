package com.example.audio

/** Mono PCM for one sound effect. */
class PcmSound(val samples: FloatArray, val sampleRate: Int) {
    val durationMs: Long get() = samples.size * 1000L / sampleRate
}

/** A decoded sound placed at [startSec] on the clip's edited timeline. */
class TimedSound(val startSec: Float, val volume: Float, val sound: PcmSound)

object SfxMixer {
    /** Sum of every sound playing at [timeSec], linearly resampled. */
    fun sampleAt(sounds: List<TimedSound>, timeSec: Double): Float {
        var sum = 0f
        for (i in sounds.indices) {
            val s = sounds[i]
            val pos = (timeSec - s.startSec) * s.sound.sampleRate
            if (pos < 0.0 || pos >= s.sound.samples.size) continue
            val idx = pos.toInt()
            val a = s.sound.samples[idx]
            val b = if (idx + 1 < s.sound.samples.size) s.sound.samples[idx + 1] else 0f
            sum += (a + (b - a) * (pos - idx).toFloat()) * s.volume
        }
        return sum
    }
}
