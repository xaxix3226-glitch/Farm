package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.ui.MainViewModel
import com.example.ui.components.ZoomStrip
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtil
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
fun ReviewPlayerScreen(
    viewModel: MainViewModel,
    clipId: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val activeOutputIndex by viewModel.reviewPlayerActiveOutputIndex.collectAsState()
    val isUpdatingSingleClip by viewModel.isUpdatingSingleClip.collectAsState()

    val clip = job?.clips?.find { it.id == clipId }

    if (clip == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Ground),
            contentAlignment = Alignment.Center
        ) {
            Text("Clip not found", color = TextSecondary, fontSize = 15.sp)
        }
        return
    }

    val outputs = clip.outputs
    val selectedOutput = outputs.getOrNull(activeOutputIndex) ?: outputs.firstOrNull()

    // Standalone ExoPlayer for actual rendered MP4 file playback
    val exoPlayer = remember {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    var currentPosMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf((clip.endMs - clip.startMs).coerceAtLeast(1000L)) }
    var isUserSeeking by remember { mutableStateOf(false) }
    var seekProgress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    val dur = exoPlayer.duration
                    if (dur > 0) durationMs = dur
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Playhead polling loop
    LaunchedEffect(exoPlayer, isUserSeeking) {
        while (true) {
            if (!isUserSeeking && exoPlayer.playbackState == Player.STATE_READY) {
                currentPosMs = exoPlayer.currentPosition
            }
            delay(50L)
        }
    }

    // Set media item when output changes
    LaunchedEffect(selectedOutput?.uriString) {
        selectedOutput?.uriString?.let { uriStr ->
            try {
                val mediaItem = MediaItem.fromUri(Uri.parse(uriStr))
                exoPlayer.setMediaItem(mediaItem)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    BackHandler {
        exoPlayer.pause()
        viewModel.closeReviewPlayer()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // TOP HEADER BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = {
                    exoPlayer.pause()
                    viewModel.closeReviewPlayer()
                },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .testTag("review_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = TextPrimary
                )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = clip.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = "${selectedOutput?.label ?: "Main"} • Rendered",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }

            // FIX BUTTON (Returns to Studio)
            Button(
                onClick = {
                    exoPlayer.pause()
                    viewModel.returnToStudio(clip.id)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Raised,
                    contentColor = TextPrimary
                ),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.testTag("fix_clip_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Build,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = Accent
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Fix", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // TOGGLE ZOOMED VS PLAIN (if both rendered)
        if (outputs.size >= 2) {
            Row(
                modifier = Modifier
                    .padding(bottom = 8.dp)
                    .background(Surface, RoundedCornerShape(12.dp))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                outputs.forEachIndexed { index, out ->
                    val isSelected = index == activeOutputIndex
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) Accent else Raised)
                            .clickable {
                                viewModel.setReviewPlayerOutputIndex(index)
                            }
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = out.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isSelected) OnAccent else TextSecondary
                        )
                    }
                }
            }
        }

        // RENDERED VIDEO PREVIEW (takes >= 40% height)
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .aspectRatio(job?.settings?.aspect?.ratio ?: (9f / 16f), matchHeightConstraintsFirst = true)
                .testTag("review_player_container"),
            contentAlignment = Alignment.Center
        ) {
            if (selectedOutput != null) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text("No rendered output found", color = TextSecondary, fontSize = 15.sp)
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // CONTROLS PANEL (Single rounded surface panel below preview)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .padding(14.dp)
        ) {
            // ZOOM STRIP
            ZoomStrip(
                moments = clip.zoomMoments,
                clipDurationMs = durationMs,
                playheadMsProvider = { currentPosMs },
                selectedMomentId = null,
                onMomentClick = { moment ->
                    exoPlayer.seekTo(moment.startMs)
                },
                onSeek = { seekMs ->
                    exoPlayer.seekTo(seekMs)
                },
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(8.dp))

            // SLIDER & TIME LABELS
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = TimeUtil.formatDuration(if (isUserSeeking) (seekProgress * durationMs).toLong() else currentPosMs),
                    fontSize = 13.sp,
                    color = Accent,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = TimeUtil.formatDuration(durationMs),
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }

            Slider(
                value = if (isUserSeeking) seekProgress else (currentPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                onValueChange = {
                    isUserSeeking = true
                    seekProgress = it
                },
                onValueChangeFinished = {
                    isUserSeeking = false
                    exoPlayer.seekTo((seekProgress * durationMs).toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("review_seek_slider")
            )

            Spacer(modifier = Modifier.height(8.dp))

            // ACTIONS ROW: Replay, Play/Pause, Update Video, Share, Open Gallery
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        exoPlayer.seekTo(0L)
                        exoPlayer.play()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Replay,
                        contentDescription = "Replay",
                        tint = TextSecondary
                    )
                }

                // Play / Pause Button
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Accent)
                        .clickable {
                            if (isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = OnAccent,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // UPDATE VIDEO (re-renders clip)
                OutlinedButton(
                    onClick = {
                        exoPlayer.pause()
                        viewModel.updateSingleClipVideo(clip.id)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = Accent
                    ),
                    modifier = Modifier.height(40.dp)
                ) {
                    if (isUpdatingSingleClip) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = Accent,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(6.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Accent
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text("Update video", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                // Share
                IconButton(
                    onClick = {
                        selectedOutput?.uriString?.let { uriStr ->
                            try {
                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, Uri.parse(uriStr))
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share Clip"))
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not share: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = "Share",
                        tint = TextSecondary
                    )
                }

                // Open in external gallery
                IconButton(
                    onClick = {
                        selectedOutput?.uriString?.let { uriStr ->
                            try {
                                val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(uriStr), "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(viewIntent)
                            } catch (e: Exception) {
                                Toast.makeText(context, "Could not open in gallery: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "Open in Gallery",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // TRANSCRIPT ACTIONS ROW: Export SRT + Copy transcript
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.exportClipSrt(clip.id) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(40.dp).testTag("review_export_srt_button")
                ) {
                    Icon(Icons.Default.Subtitles, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export SRT", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
                OutlinedButton(
                    onClick = { viewModel.copyClipTranscript(clip.id) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.weight(1f).height(40.dp).testTag("review_copy_transcript_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy transcript", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
            }
        }
    }
}
