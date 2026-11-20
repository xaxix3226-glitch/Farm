package com.example.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.Choreographer
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import com.example.ui.components.ClipPrecisionMath
import com.example.ui.components.CutPreviewLoopMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class ClipPlayer(private val context: Context) {

    private val isLowRamDevice: Boolean =
        (context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager)
            ?.isLowRamDevice == true

    val exoPlayer: ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                context,
                DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
            )
        )
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    if (isLowRamDevice) 8_000 else 15_000,
                    if (isLowRamDevice) 20_000 else 50_000,
                    1_500,
                    3_000
                )
                .build()
        )
        .build()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _videoSize = MutableStateFlow(Pair(1920, 1080))
    val videoSize: StateFlow<Pair<Int, Int>> = _videoSize.asStateFlow()

    private val _loadedSourceUri = MutableStateFlow<String?>(null)
    val loadedSourceUri: StateFlow<String?> = _loadedSourceUri.asStateFlow()

    private val _playbackState = MutableStateFlow(Player.STATE_IDLE)
    val playbackState: StateFlow<Int> = _playbackState.asStateFlow()

    private val _playerError = MutableStateFlow<String?>(null)
    val playerError: StateFlow<String?> = _playerError.asStateFlow()

    private val _isHoldToPlayActive = MutableStateFlow(false)
    val isHoldToPlayActive: StateFlow<Boolean> = _isHoldToPlayActive.asStateFlow()

    private val _cutPreviewLoopMode = MutableStateFlow(CutPreviewLoopMode.NONE)
    val cutPreviewLoopMode: StateFlow<CutPreviewLoopMode> = _cutPreviewLoopMode.asStateFlow()

    private val _audioScrubEnabled = MutableStateFlow(true)
    val audioScrubEnabled: StateFlow<Boolean> = _audioScrubEnabled.asStateFlow()

    private val _activeSeekParameters = MutableStateFlow(SeekParameters.EXACT)
    val activeSeekParameters: StateFlow<SeekParameters> = _activeSeekParameters.asStateFlow()

    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var audioSnippetJob: Job? = null
    @Volatile
    private var audioScrubBurstActive = false
    private var lastAudioScrubSnippetWallMs = 0L
    private var savedUserVolume = 1.0f

    // Drag / gesture tracking so player updates never override active user scrubbing
    @Volatile
    var isUserScrubbing = false
        private set

    // Clip playback boundary (for previewing only the clip's range)
    private var clipBounds: Pair<Long, Long>? = null
    private var isLoopingClip = false
    private var cutLoopBounds: Pair<Long, Long>? = null
    private var momentLoopBounds: Pair<Long, Long>? = null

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
            _playbackState.value = playbackState
            if (playbackState == Player.STATE_READY) {
                _playerError.value = null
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

        override fun onPlayerError(error: PlaybackException) {
            _playerError.value = error.localizedMessage ?: "Unable to play video (${error.errorCodeName})"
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

        if (isLowRamDevice) {
            exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters
                .buildUpon()
                .setMaxVideoSize(1280, 720)
                .build()
        }
    }

    fun setSource(uriString: String, forceReload: Boolean = false) {
        if (!forceReload &&
            _loadedSourceUri.value == uriString &&
            _playerError.value == null &&
            exoPlayer.currentMediaItem != null
        ) {
            return
        }
        val uri = Uri.parse(uriString)
        val mediaItem = MediaItem.fromUri(uri)
        _playerError.value = null
        _loadedSourceUri.value = uriString
        _durationMs.value = 0L
        _currentPositionMs.value = 0L
        exoPlayer.setMediaItem(mediaItem)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = false
    }

    fun stopAndClear() {
        cancelAudioScrub()
        stopCutPreviewLoop()
        _isHoldToPlayActive.value = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        clearClipBounds()
        clearMomentLoopBounds()
        clearVideoEffects()
        setSeekParametersInternal(SeekParameters.EXACT)
        _loadedSourceUri.value = null
        _playerError.value = null
        _playbackState.value = Player.STATE_IDLE
        _isPlaying.value = false
        _currentPositionMs.value = 0L
        _durationMs.value = 0L
    }

    private fun setSeekParametersInternal(params: SeekParameters) {
        if (_activeSeekParameters.value != params) {
            _activeSeekParameters.value = params
        }
        exoPlayer.setSeekParameters(params)
    }

    fun setAudioScrubEnabled(enabled: Boolean) {
        _audioScrubEnabled.value = enabled
        if (!enabled) {
            cancelAudioScrub()
        }
    }

    fun play() {
        exoPlayer.play()
    }

    fun pause() {
        cancelAudioScrub()
        stopCutPreviewLoop()
        _isHoldToPlayActive.value = false
        exoPlayer.volume = savedUserVolume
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
        cancelAudioScrub()
        stopCutPreviewLoop()
        _isHoldToPlayActive.value = false
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
        isUserScrubbing = true
        setSeekParametersInternal(SeekParameters.CLOSEST_SYNC)
        lastAudioScrubSnippetWallMs = 0L
    }

    fun onScrubProgress(targetMs: Long) {
        onScrubProgress(targetMs, deltaMediaMs = 0L, deltaWallMs = 0L)
    }

    fun onScrubProgress(targetMs: Long, deltaMediaMs: Long, deltaWallMs: Long) {
        val clamped = targetMs.coerceAtLeast(0L)
        if (_activeSeekParameters.value != SeekParameters.CLOSEST_SYNC) {
            setSeekParametersInternal(SeekParameters.CLOSEST_SYNC)
        }
        _currentPositionMs.value = clamped
        if (!audioScrubBurstActive) {
            exoPlayer.seekTo(clamped)
        }
        maybeTriggerAudioScrub(clamped, deltaMediaMs, deltaWallMs)
    }

    fun onScrubEnd(exactMs: Long) {
        cancelAudioScrub()
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
        exoPlayer.volume = savedUserVolume
        val clamped = exactMs.coerceAtLeast(0L)
        setSeekParametersInternal(SeekParameters.EXACT)
        _currentPositionMs.value = clamped
        exoPlayer.seekTo(clamped)
        isUserScrubbing = false
    }

    private fun maybeTriggerAudioScrub(targetMs: Long, deltaMediaMs: Long, deltaWallMs: Long) {
        if (!_audioScrubEnabled.value || _isHoldToPlayActive.value || !isUserScrubbing) return
        val nowMs = SystemClock.elapsedRealtime()
        val elapsedSinceLast = if (lastAudioScrubSnippetWallMs == 0L) {
            ClipPrecisionMath.AUDIO_SCRUB_COOLDOWN_MS
        } else {
            nowMs - lastAudioScrubSnippetWallMs
        }
        if (!ClipPrecisionMath.shouldTriggerAudioScrub(
                enabled = _audioScrubEnabled.value,
                deltaMediaMs = deltaMediaMs,
                deltaWallMs = deltaWallMs,
                timeSinceLastSnippetMs = elapsedSinceLast
            )
        ) {
            return
        }
        lastAudioScrubSnippetWallMs = nowMs
        audioSnippetJob?.cancel()
        audioScrubBurstActive = true
        exoPlayer.volume = savedUserVolume.coerceAtLeast(0.85f)
        exoPlayer.seekTo(targetMs)
        exoPlayer.play()
        audioSnippetJob = playerScope.launch {
            delay(ClipPrecisionMath.AUDIO_SCRUB_SNIPPET_MS)
            if (isUserScrubbing && !_isHoldToPlayActive.value) {
                exoPlayer.pause()
                exoPlayer.volume = savedUserVolume
            }
            audioScrubBurstActive = false
        }
    }

    private fun cancelAudioScrub() {
        audioSnippetJob?.cancel()
        audioSnippetJob = null
        if (audioScrubBurstActive) {
            audioScrubBurstActive = false
            exoPlayer.pause()
            exoPlayer.volume = savedUserVolume
        }
    }

    fun startHoldToPlay(fromMs: Long) {
        cancelAudioScrub()
        stopCutPreviewLoop()
        edgeCheckPhase = 0
        edgeCheckClip = null
        isUserScrubbing = false
        _isHoldToPlayActive.value = true
        val clamped = fromMs.coerceAtLeast(0L)
        setSeekParametersInternal(SeekParameters.EXACT)
        exoPlayer.volume = savedUserVolume.coerceAtLeast(0.85f)
        _currentPositionMs.value = clamped
        exoPlayer.seekTo(clamped)
        exoPlayer.play()
    }

    fun stopHoldToPlay() {
        if (!_isHoldToPlayActive.value) return
        exoPlayer.pause()
        exoPlayer.volume = savedUserVolume
        val stoppedPos = exoPlayer.currentPosition.coerceAtLeast(0L)
        _isHoldToPlayActive.value = false
        isUserScrubbing = false
        setSeekParametersInternal(SeekParameters.EXACT)
        _currentPositionMs.value = stoppedPos
        exoPlayer.seekTo(stoppedPos)
    }

    fun togglePlayAroundStart(startMs: Long, totalDurationMs: Long) {
        if (_cutPreviewLoopMode.value == CutPreviewLoopMode.PLAY_START) {
            stopCutPreviewLoop()
            exoPlayer.pause()
            return
        }
        cancelAudioScrub()
        _isHoldToPlayActive.value = false
        isUserScrubbing = false
        edgeCheckPhase = 0
        edgeCheckClip = null
        val bounds = ClipPrecisionMath.playAroundStartBounds(startMs, totalDurationMs)
        cutLoopBounds = bounds
        _cutPreviewLoopMode.value = CutPreviewLoopMode.PLAY_START
        setSeekParametersInternal(SeekParameters.EXACT)
        exoPlayer.volume = savedUserVolume.coerceAtLeast(0.85f)
        _currentPositionMs.value = bounds.first
        exoPlayer.seekTo(bounds.first)
        exoPlayer.play()
    }

    fun togglePlayAroundEnd(endMs: Long, totalDurationMs: Long) {
        if (_cutPreviewLoopMode.value == CutPreviewLoopMode.PLAY_END) {
            stopCutPreviewLoop()
            exoPlayer.pause()
            return
        }
        cancelAudioScrub()
        _isHoldToPlayActive.value = false
        isUserScrubbing = false
        edgeCheckPhase = 0
        edgeCheckClip = null
        val bounds = ClipPrecisionMath.playAroundEndBounds(endMs, totalDurationMs)
        cutLoopBounds = bounds
        _cutPreviewLoopMode.value = CutPreviewLoopMode.PLAY_END
        setSeekParametersInternal(SeekParameters.EXACT)
        exoPlayer.volume = savedUserVolume.coerceAtLeast(0.85f)
        _currentPositionMs.value = bounds.first
        exoPlayer.seekTo(bounds.first)
        exoPlayer.play()
    }

    fun updateCutPreviewLoopIfActive(startMs: Long, endMs: Long, totalDurationMs: Long) {
        when (_cutPreviewLoopMode.value) {
            CutPreviewLoopMode.PLAY_START -> {
                cutLoopBounds = ClipPrecisionMath.playAroundStartBounds(startMs, totalDurationMs)
            }
            CutPreviewLoopMode.PLAY_END -> {
                cutLoopBounds = ClipPrecisionMath.playAroundEndBounds(endMs, totalDurationMs)
            }
            CutPreviewLoopMode.NONE -> Unit
        }
    }

    fun stopCutPreviewLoop() {
        cutLoopBounds = null
        if (_cutPreviewLoopMode.value != CutPreviewLoopMode.NONE) {
            _cutPreviewLoopMode.value = CutPreviewLoopMode.NONE
        }
    }

    fun seekTo(timeMs: Long) {
        setSeekParametersInternal(SeekParameters.EXACT)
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
            if (!exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                exoPlayer.seekTo(exoPlayer.currentPosition)
            }
        } catch (e: Exception) {
            com.example.util.AppErrorReporter.report("ClipPlayer.setVideoEffects", e, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    fun clearVideoEffects() {
        try {
            exoPlayer.setVideoEffects(emptyList())
        } catch (e: Exception) {
            com.example.util.AppErrorReporter.report("ClipPlayer.clearVideoEffects", e, com.example.util.AppErrorSeverity.WARNING, showBanner = false)
        }
    }

    fun setMomentLoopBounds(startMs: Long, endMs: Long) {
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 250L)
        momentLoopBounds = safeStart to safeEnd
    }

    fun clearMomentLoopBounds() {
        momentLoopBounds = null
    }

    fun setAudioPreview(volumePct: Float, muted: Boolean) {
        savedUserVolume = if (muted) 0f else (volumePct / 100f).coerceIn(0f, 1.5f)
        exoPlayer.volume = savedUserVolume
    }

    fun clearClipBounds() {
        clipBounds = null
        isLoopingClip = false
        stopCutPreviewLoop()
        clearMomentLoopBounds()
        edgeCheckPhase = 0
        edgeCheckClip = null
    }

    fun startEdgeCheck(startMs: Long, endMs: Long) {
        stopCutPreviewLoop()
        _isHoldToPlayActive.value = false
        edgeCheckClip = Pair(startMs, endMs)
        edgeCheckPhase = 1 // Start edge check
        val seekTarget = (startMs - 1500L).coerceAtLeast(0L)
        seekTo(seekTarget)
        play()
    }

    private fun handlePlaybackBounds(currentPos: Long) {
        // Hold-to-Play plays freely with sound until released
        if (_isHoldToPlayActive.value) return

        // Looping "Play start" / "Play end" around cut mode
        cutLoopBounds?.let { (loopStart, loopEnd) ->
            if (currentPos >= loopEnd) {
                seekTo(loopStart)
            }
            return
        }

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

        // Loop selected zoom moment when "Loop this moment" is active
        momentLoopBounds?.let { (loopStart, loopEnd) ->
            if (currentPos >= loopEnd) {
                seekTo(loopStart)
            }
            return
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
        cancelAudioScrub()
        playerScope.cancel()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
    }
}
