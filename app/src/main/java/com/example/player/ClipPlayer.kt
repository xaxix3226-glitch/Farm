package com.example.player

import android.content.Context
import android.net.Uri
import android.view.Choreographer
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@OptIn(UnstableApi::class)
class ClipPlayer(private val context: Context) {

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context).build()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _videoSize = MutableStateFlow(Pair(1920, 1080))
    val videoSize: StateFlow<Pair<Int, Int>> = _videoSize.asStateFlow()

    // Drag / gesture tracking so player updates never override active user scrubbing
    @Volatile
    var isUserScrubbing = false
        private set

    // Clip playback boundary (for previewing only the clip's range)
    private var clipBounds: Pair<Long, Long>? = null
    private var isLoopingClip = false

    // Edge check state: 1 = start edge, 2 = end edge, 0 = none
    private var edgeCheckPhase = 0
    private var edgeCheckClip: Pair<Long, Long>? = null

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (exoPlayer.isPlaying && !isUserScrubbing) {
                val pos = exoPlayer.currentPosition
                _currentPositionMs.value = pos
                handlePlaybackBounds(pos)
            }
            if (exoPlayer.isPlaying) {
                Choreographer.getInstance().postFrameCallback(this)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            _isPlaying.value = playing
            if (playing) {
                Choreographer.getInstance().postFrameCallback(frameCallback)
            } else {
                Choreographer.getInstance().removeFrameCallback(frameCallback)
                if (!isUserScrubbing) {
                    _currentPositionMs.value = exoPlayer.currentPosition
                }
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                if (dur > 0) {
                    _durationMs.value = dur
                }
                val format = exoPlayer.videoFormat
                if (format != null && format.width > 0 && format.height > 0) {
                    _videoSize.value = Pair(format.width, format.height)
                }
            }
        }

        override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                _videoSize.value = Pair(videoSize.width, videoSize.height)
            }
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        exoPlayer.repeatMode = Player.REPEAT_MODE_OFF

        val am = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val isLowRam = am?.isLowRamDevice == true
        if (isLowRam) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setMaxVideoSize(1280, 720)
                .build()
        }
    }

    fun setSource(uriString: String) {
        val uri = Uri.parse(uriString)
        val mediaItem = MediaItem.fromUri(uri)
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = false
    }

    fun play() {
        exoPlayer.play()
    }

    fun pause() {
        exoPlayer.pause()
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            pause()
        } else {
            // If at clip end, restart from clip start
            clipBounds?.let { (start, end) ->
                if (exoPlayer.currentPosition >= end || exoPlayer.currentPosition < start) {
                    seekTo(start)
                }
            }
            play()
        }
    }

    fun onScrubStart() {
        isUserScrubbing = true
    }

    fun onScrubProgress(targetMs: Long) {
        _currentPositionMs.value = targetMs
        exoPlayer.seekTo(targetMs)
    }

    fun onScrubEnd(exactMs: Long) {
        _currentPositionMs.value = exactMs
        exoPlayer.seekTo(exactMs)
        isUserScrubbing = false
    }

    fun seekTo(timeMs: Long) {
        val clamped = timeMs.coerceIn(0L, _durationMs.value.coerceAtLeast(timeMs))
        _currentPositionMs.value = clamped
        exoPlayer.seekTo(clamped)
    }

    fun jumpBy(deltaMs: Long) {
        val target = (_currentPositionMs.value + deltaMs).coerceIn(0L, _durationMs.value)
        seekTo(target)
    }

    fun nudge(deltaMs: Long) {
        jumpBy(deltaMs)
    }

    fun nudgeFrame(forward: Boolean) {
        // ~30 fps is ~33ms per frame
        val delta = if (forward) 33L else -33L
        nudge(delta)
    }

    fun setClipBounds(startMs: Long, endMs: Long, loop: Boolean = false) {
        clipBounds = Pair(startMs, endMs)
        isLoopingClip = loop
    }

    fun setVideoEffects(effects: List<androidx.media3.common.Effect>) {
        try {
            exoPlayer.setVideoEffects(effects)
        } catch (e: Exception) {
            // Ignore if video effects fail on specific emulator hardware
        }
    }

    fun clearVideoEffects() {
        try {
            exoPlayer.setVideoEffects(emptyList())
        } catch (e: Exception) {
        }
    }

    fun setAudioPreview(volumePct: Float, muted: Boolean) {
        exoPlayer.volume = if (muted) 0f else (volumePct / 100f).coerceIn(0f, 1.5f)
    }

    fun clearClipBounds() {
        clipBounds = null
        isLoopingClip = false
        edgeCheckPhase = 0
        edgeCheckClip = null
    }

    fun startEdgeCheck(startMs: Long, endMs: Long) {
        edgeCheckClip = Pair(startMs, endMs)
        edgeCheckPhase = 1 // Start edge check
        val seekTarget = (startMs - 1500L).coerceAtLeast(0L)
        seekTo(seekTarget)
        play()
    }

    private fun handlePlaybackBounds(currentPos: Long) {
        // Check "Check edges" mode: 3 seconds around start, then 3 seconds around end
        edgeCheckClip?.let { (clipStart, clipEnd) ->
            if (edgeCheckPhase == 1) {
                // Phase 1: 3s around start (clipStart - 1.5s to clipStart + 1.5s)
                if (currentPos >= clipStart + 1500L) {
                    edgeCheckPhase = 2
                    val endSeek = (clipEnd - 1500L).coerceAtLeast(0L)
                    seekTo(endSeek)
                }
                return
            } else if (edgeCheckPhase == 2) {
                // Phase 2: 3s around end (clipEnd - 1.5s to clipEnd + 1.5s)
                val maxEnd = (clipEnd + 1500L).coerceAtMost(_durationMs.value)
                if (currentPos >= maxEnd) {
                    edgeCheckPhase = 0
                    edgeCheckClip = null
                    pause()
                    seekTo(clipEnd)
                }
                return
            }
        }

        // Normal clip bounds enforcement
        clipBounds?.let { (start, end) ->
            if (currentPos >= end) {
                if (isLoopingClip) {
                    seekTo(start)
                } else {
                    pause()
                    seekTo(end)
                }
            }
        }
    }

    fun release() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
    }
}
