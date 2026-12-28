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
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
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
import kotlin.math.abs

@OptIn(UnstableApi::class)
class ClipPlayer(private val context: Context) {

    companion object {
        const val MIN_SCRUB_SEEK_INTERVAL_MS = 30L
        const val MIN_SCRUB_SEEK_DELTA_MS = 16L
    }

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

    private val _activeSeekParameters = MutableStateFlow(SeekParameters.EXACT)
    val activeSeekParameters: StateFlow<SeekParameters> = _activeSeekParameters.asStateFlow()

    private val playerScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var trailingScrubSeekJob: Job? = null
    private var lastScrubSeekWallMs = 0L
    private var lastScrubSeekTargetMs = -1L
    private var latestPendingScrubTargetMs = 0L
    private var savedUserVolume = 1.0f
    private var _secondaryExoPlayer: ExoPlayer? = null
    private val _secondaryExoPlayerFlow = MutableStateFlow<ExoPlayer?>(null)
    val secondaryExoPlayerFlow: StateFlow<ExoPlayer?> = _secondaryExoPlayerFlow.asStateFlow()
    private var secondaryLoadedUri: String? = null
    private val _secondaryPlayerError = MutableStateFlow<String?>(null)
    val secondaryPlayerError: StateFlow<String?> = _secondaryPlayerError.asStateFlow()

    val secondaryExoPlayerOrNull: ExoPlayer?
        get() = _secondaryExoPlayer

    // Drag / gesture tracking so player updates never override active user scrubbing
    @Volatile
    var isUserScrubbing = false
        private set

    // Clip playback boundary (for previewing only the selected clip's range)
    private var clipBounds: Pair<Long, Long>? = null
    private var isLoopingClip = false
    private var pauseCutSkipRanges: List<LongRange> = emptyList()
    private var lastSkipJumpTargetMs: Long = -1L
    private var lastSkipJumpWallMs: Long = 0L
    private var restoreBoundsAfterOneShot: Triple<Long, Long, Boolean>? = null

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
            val msg = error.localizedMessage ?: "Unable to play video (${error.errorCodeName})"
            _playerError.value = msg
            AppErrorReporter.report("ClipPlayer", error, msg, AppErrorSeverity.ERROR, showBanner = true)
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
        trailingScrubSeekJob?.cancel()
        trailingScrubSeekJob = null
        isUserScrubbing = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        exoPlayer.stop()
        exoPlayer.clearMediaItems()
        clearClipBounds()
        pauseCutSkipRanges = emptyList()
        restoreBoundsAfterOneShot = null
        clearVideoEffects()
        setSeekParametersInternal(SeekParameters.EXACT)
        _loadedSourceUri.value = null
        _playerError.value = null
        _videoEffectsError.value = null
        _playbackState.value = Player.STATE_IDLE
        _isPlaying.value = false
        _currentPositionMs.value = 0L
        _durationMs.value = 0L
        releaseSecondaryPlayer()
    }

    fun ensureSecondaryPlayer(sourceUri: String): ExoPlayer {
        val existing = _secondaryExoPlayer
        if (existing != null && secondaryLoadedUri == sourceUri) {
            existing.volume = 0f
            return existing
        }
        val player = existing ?: ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(
                    context,
                    DefaultExtractorsFactory().setConstantBitrateSeekingEnabled(true)
                )
            )
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(4_000, 15_000, 500, 1_500)
                    .build()
            )
            .build().also { p ->
                p.volume = 0f
                p.repeatMode = Player.REPEAT_MODE_OFF
                p.addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        val msg = "Second half preview failed: ${error.localizedMessage ?: error.errorCodeName}"
                        _secondaryPlayerError.value = msg
                        AppErrorReporter.report("ClipPlayer.secondary", error, msg, AppErrorSeverity.ERROR, showBanner = true)
                    }
                })
                _secondaryExoPlayer = p
                _secondaryExoPlayerFlow.value = p
            }
        if (secondaryLoadedUri != sourceUri && sourceUri.isNotBlank()) {
            try {
                _secondaryPlayerError.value = null
                secondaryLoadedUri = sourceUri
                player.setMediaItem(MediaItem.fromUri(Uri.parse(sourceUri)))
                player.prepare()
                player.volume = 0f
                player.playWhenReady = false
            } catch (e: Throwable) {
                val msg = "Could not load second half video: ${e.localizedMessage ?: e.javaClass.simpleName}"
                _secondaryPlayerError.value = msg
                AppErrorReporter.report("ClipPlayer.secondarySource", e, msg, AppErrorSeverity.ERROR, showBanner = true)
            }
        }
        return player
    }

    fun syncSecondaryPlayback(
        sourceUri: String,
        targetMs: Long,
        shouldPlay: Boolean,
        active: Boolean
    ) {
        if (!active || sourceUri.isBlank()) {
            _secondaryExoPlayer?.let { p ->
                if (p.isPlaying) p.pause()
            }
            return
        }
        val player = ensureSecondaryPlayer(sourceUri)
        player.volume = 0f // Audio comes exclusively from the main clip
        val clamped = targetMs.coerceAtLeast(0L)
        val drift = abs(player.currentPosition - clamped)
        if (!shouldPlay) {
            if (player.isPlaying) player.pause()
            if (drift > 24L) {
                player.setSeekParameters(SeekParameters.EXACT)
                player.seekTo(clamped)
            }
        } else {
            if (drift > 140L) {
                player.setSeekParameters(SeekParameters.CLOSEST_SYNC)
                player.seekTo(clamped)
            }
            if (!player.isPlaying) player.play()
        }
    }

    fun releaseSecondaryPlayer() {
        _secondaryExoPlayer?.let { runCatching { it.release() } }
        _secondaryExoPlayer = null
        _secondaryExoPlayerFlow.value = null
        secondaryLoadedUri = null
        _secondaryPlayerError.value = null
    }

    private fun setSeekParametersInternal(params: SeekParameters) {
        if (_activeSeekParameters.value != params) {
            _activeSeekParameters.value = params
        }
        exoPlayer.setSeekParameters(params)
    }

    fun play() {
        exoPlayer.play()
    }

    fun pause() {
        trailingScrubSeekJob?.cancel()
        exoPlayer.volume = savedUserVolume
        exoPlayer.pause()
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            pause()
        } else {
            clipBounds?.let { (start, end) ->
                val cur = _currentPositionMs.value
                if (cur >= end || cur < start) {
                    seekTo(start)
                }
            }
            play()
        }
    }

    fun onScrubStart() {
        trailingScrubSeekJob?.cancel()
        trailingScrubSeekJob = null
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
        isUserScrubbing = true
        lastScrubSeekWallMs = 0L
        lastScrubSeekTargetMs = -1L
        setSeekParametersInternal(SeekParameters.CLOSEST_SYNC)
    }

    fun onScrubProgress(targetMs: Long) {
        val clamped = targetMs.coerceAtLeast(0L)
        if (_activeSeekParameters.value != SeekParameters.CLOSEST_SYNC) {
            setSeekParametersInternal(SeekParameters.CLOSEST_SYNC)
        }
        _currentPositionMs.value = clamped
        latestPendingScrubTargetMs = clamped

        val now = SystemClock.elapsedRealtime()
        val elapsedSinceLast = now - lastScrubSeekWallMs
        val deltaFromLast = if (lastScrubSeekTargetMs < 0L) Long.MAX_VALUE else abs(clamped - lastScrubSeekTargetMs)

        if (elapsedSinceLast >= MIN_SCRUB_SEEK_INTERVAL_MS && deltaFromLast >= MIN_SCRUB_SEEK_DELTA_MS) {
            trailingScrubSeekJob?.cancel()
            trailingScrubSeekJob = null
            lastScrubSeekWallMs = now
            lastScrubSeekTargetMs = clamped
            exoPlayer.seekTo(clamped)
        } else if (trailingScrubSeekJob?.isActive != true) {
            val waitMs = (MIN_SCRUB_SEEK_INTERVAL_MS - elapsedSinceLast).coerceIn(10L, MIN_SCRUB_SEEK_INTERVAL_MS)
            trailingScrubSeekJob = playerScope.launch {
                delay(waitMs)
                if (isUserScrubbing) {
                    val pending = latestPendingScrubTargetMs
                    if (lastScrubSeekTargetMs < 0L || abs(pending - lastScrubSeekTargetMs) >= MIN_SCRUB_SEEK_DELTA_MS) {
                        lastScrubSeekWallMs = SystemClock.elapsedRealtime()
                        lastScrubSeekTargetMs = pending
                        exoPlayer.seekTo(pending)
                    }
                }
            }
        }
    }

    fun onScrubEnd(exactMs: Long) {
        trailingScrubSeekJob?.cancel()
        trailingScrubSeekJob = null
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        }
        exoPlayer.volume = savedUserVolume
        val clamped = exactMs.coerceAtLeast(0L)
        setSeekParametersInternal(SeekParameters.EXACT)
        _currentPositionMs.value = clamped
        lastScrubSeekTargetMs = clamped
        exoPlayer.seekTo(clamped)
        isUserScrubbing = false
    }

    fun seekTo(timeMs: Long) {
        trailingScrubSeekJob?.cancel()
        trailingScrubSeekJob = null
        setSeekParametersInternal(SeekParameters.EXACT)
        val maxBound = _durationMs.value.coerceAtLeast(timeMs)
        val clamped = timeMs.coerceIn(0L, maxBound)
        _currentPositionMs.value = clamped
        exoPlayer.seekTo(clamped)
    }

    fun jumpBy(deltaMs: Long) {
        val maxBound = _durationMs.value.coerceAtLeast(0L)
        val target = if (maxBound > 0L) {
            (_currentPositionMs.value + deltaMs).coerceIn(0L, maxBound)
        } else {
            (_currentPositionMs.value + deltaMs).coerceAtLeast(0L)
        }
        seekTo(target)
    }

    fun setClipBounds(startMs: Long, endMs: Long, loop: Boolean = false) {
        restoreBoundsAfterOneShot = null
        clipBounds = Pair(startMs, endMs)
        isLoopingClip = loop
    }

    fun setPauseCutSkips(ranges: List<LongRange>) {
        pauseCutSkipRanges = ranges.filter { it.last > it.first }.sortedBy { it.first }
        lastSkipJumpTargetMs = -1L
    }

    /**
     * Plays a temporary [startMs..endMs] preview window (skipping [skipRange] if non-null),
     * then stops cleanly at [endMs] and restores previous clip bounds if desired.
     */
    fun playTemporaryWindow(
        startMs: Long,
        endMs: Long,
        skipRange: LongRange? = null
    ) {
        if (restoreBoundsAfterOneShot == null && clipBounds != null) {
            restoreBoundsAfterOneShot = clipBounds?.let { (s, e) -> Triple(s, e, isLoopingClip) }
        }
        val safeStart = startMs.coerceAtLeast(0L)
        val safeEnd = endMs.coerceAtLeast(safeStart + 50L)
        clipBounds = Pair(safeStart, safeEnd)
        isLoopingClip = false
        pauseCutSkipRanges = if (skipRange != null && skipRange.last > skipRange.first) {
            listOf(skipRange)
        } else {
            emptyList()
        }
        lastSkipJumpTargetMs = -1L
        seekTo(safeStart)
        play()
    }

    fun restorePreviousBoundsIfTemporary() {
        restoreBoundsAfterOneShot?.let { (s, e, loop) ->
            clipBounds = Pair(s, e)
            isLoopingClip = loop
            restoreBoundsAfterOneShot = null
        }
        lastSkipJumpTargetMs = -1L
    }

    private var hasActiveVideoEffects = false
    private val _activeVideoEffects = MutableStateFlow<List<androidx.media3.common.Effect>>(emptyList())
    val activeVideoEffects: StateFlow<List<androidx.media3.common.Effect>> = _activeVideoEffects.asStateFlow()

    private val _videoEffectsError = MutableStateFlow<String?>(null)
    val videoEffectsError: StateFlow<String?> = _videoEffectsError.asStateFlow()

    fun clearVideoEffectsError() {
        _videoEffectsError.value = null
    }

    fun setVideoEffects(effects: List<androidx.media3.common.Effect>) {
        if (effects.isEmpty()) {
            clearVideoEffects()
            return
        }
        try {
            _videoEffectsError.value = null
            hasActiveVideoEffects = true
            _activeVideoEffects.value = effects
            exoPlayer.setVideoEffects(effects)
            if (!exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                exoPlayer.seekTo(exoPlayer.currentPosition)
            }
        } catch (e: Throwable) {
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Unable to apply color preview (${e.javaClass.simpleName})"
            _videoEffectsError.value = msg
            AppErrorReporter.report("ClipPlayer.setVideoEffects", e, msg, AppErrorSeverity.WARNING, showBanner = true)
        }
    }

    fun clearVideoEffects() {
        _activeVideoEffects.value = emptyList()
        _videoEffectsError.value = null
        if (!hasActiveVideoEffects) return
        try {
            hasActiveVideoEffects = false
            exoPlayer.setVideoEffects(emptyList())
            if (!exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                exoPlayer.seekTo(exoPlayer.currentPosition)
            }
        } catch (e: Throwable) {
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Unable to reset color preview (${e.javaClass.simpleName})"
            _videoEffectsError.value = msg
            AppErrorReporter.report("ClipPlayer.clearVideoEffects", e, msg, AppErrorSeverity.WARNING, showBanner = true)
        }
    }

    fun refreshCurrentFrameIfPaused() {
        try {
            if (!exoPlayer.isPlaying && exoPlayer.playbackState == Player.STATE_READY) {
                exoPlayer.seekTo(exoPlayer.currentPosition)
            }
        } catch (e: Throwable) {
            val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Unable to refresh preview frame (${e.javaClass.simpleName})"
            _videoEffectsError.value = msg
            AppErrorReporter.report("ClipPlayer.refreshFrame", e, msg, AppErrorSeverity.WARNING, showBanner = true)
        }
    }

    fun setAudioPreview(volumePct: Float, muted: Boolean) {
        savedUserVolume = if (muted) 0f else (volumePct / 100f).coerceIn(0f, 1.5f)
        exoPlayer.volume = savedUserVolume
    }

    fun clearClipBounds() {
        clipBounds = null
        isLoopingClip = false
        pauseCutSkipRanges = emptyList()
        restoreBoundsAfterOneShot = null
    }

    private fun handlePlaybackBounds(currentPos: Long) {
        if (pauseCutSkipRanges.isNotEmpty()) {
            val nowWall = SystemClock.elapsedRealtime()
            val approachingCut = pauseCutSkipRanges.firstOrNull { currentPos in (it.first - 25L)..it.first }
            val hitCut = pauseCutSkipRanges.firstOrNull { currentPos >= it.first && currentPos < it.last - 15L }
            if (hitCut != null) {
                val endMs = clipBounds?.second
                if (endMs != null && hitCut.last >= endMs) {
                    pause()
                    seekTo(endMs)
                    return
                }
                val alreadyJumpingThere = lastSkipJumpTargetMs == hitCut.last && (nowWall - lastSkipJumpWallMs) < 180L
                if (!alreadyJumpingThere) {
                    lastSkipJumpTargetMs = hitCut.last
                    lastSkipJumpWallMs = nowWall
                    exoPlayer.volume = 0f
                    seekTo(hitCut.last)
                    playerScope.launch {
                        delay(18L)
                        exoPlayer.volume = savedUserVolume
                    }
                    return
                }
            } else if (approachingCut != null) {
                val dist = (approachingCut.first - currentPos).coerceIn(0L, 25L)
                exoPlayer.volume = savedUserVolume * (dist / 25f)
            } else if (abs(exoPlayer.volume - savedUserVolume) > 0.02f &&
                (nowWall - lastSkipJumpWallMs) > 30L
            ) {
                exoPlayer.volume = savedUserVolume
            }
        }

        clipBounds?.let { (start, end) ->
            if (currentPos >= end) {
                exoPlayer.volume = savedUserVolume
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
        trailingScrubSeekJob?.cancel()
        playerScope.cancel()
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        releaseSecondaryPlayer()
        exoPlayer.removeListener(playerListener)
        exoPlayer.release()
    }
}
