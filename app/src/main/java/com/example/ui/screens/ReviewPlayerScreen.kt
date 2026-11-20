package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.domain.model.ExportDetails
import com.example.domain.model.ExportDiagnosticSample
import com.example.export.EncodingConfigHelper
import com.example.ui.MainViewModel
import com.example.ui.components.ZoomStrip
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.AppErrorReporter
import com.example.util.TimeUtil
import kotlinx.coroutines.delay
import java.util.Locale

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

    val pendingMediaDelete by viewModel.pendingMediaDelete.collectAsState()
    var showDeleteVideoDialog by remember { mutableStateOf(false) }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        viewModel.onMediaDeletePermissionResult(result.resultCode == Activity.RESULT_OK)
    }

    LaunchedEffect(pendingMediaDelete) {
        val pending = pendingMediaDelete ?: return@LaunchedEffect
        try {
            deletePermissionLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
        } catch (e: Exception) {
            AppErrorReporter.report("ReviewPlayerScreen", e, userMessage = "Could not launch delete confirmation")
            viewModel.onMediaDeletePermissionResult(false)
        }
    }

    // Set media item when output changes
    LaunchedEffect(selectedOutput?.uriString, selectedOutput?.fileDeleted) {
        if (selectedOutput == null || selectedOutput.fileDeleted) {
            exoPlayer.stop()
            exoPlayer.clearMediaItems()
            return@LaunchedEffect
        }
        try {
            val mediaItem = MediaItem.fromUri(Uri.parse(selectedOutput.uriString))
            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        } catch (e: Exception) {
            AppErrorReporter.report("ReviewPlayerScreen", e, userMessage = "Could not load exported video")
        }
    }

    BackHandler {
        exoPlayer.pause()
        viewModel.closeReviewPlayer()
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
    ) {
        val previewHeight = (maxHeight * 0.44f).coerceIn(220.dp, 420.dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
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
                    text = "Result",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.testTag("result_screen_title")
                )
                Text(
                    text = "${clip.title} • ${selectedOutput?.label ?: "Main"}",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    maxLines = 1
                )
            }

            // FIX & DONE BUTTONS
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.height(48.dp).testTag("fix_clip_button")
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

                Button(
                    onClick = {
                        exoPlayer.pause()
                        viewModel.doneToHome()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = OnAccent
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.height(48.dp).testTag("result_done_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Done", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (selectedOutput?.fileDeleted == true || clip.outdated) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selectedOutput?.fileDeleted == true) ErrorRed.copy(alpha = 0.14f) else Amber.copy(alpha = 0.14f))
                    .border(
                        1.dp,
                        if (selectedOutput?.fileDeleted == true) ErrorRed.copy(alpha = 0.55f) else Amber.copy(alpha = 0.55f),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("result_file_deleted_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = if (selectedOutput?.fileDeleted == true) ErrorRed else Amber,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = if (selectedOutput?.fileDeleted == true) {
                        "File deleted • Out of date — tap Update video to re-export."
                    } else {
                        "Out of date — tap Update video to re-export with latest changes."
                    },
                    fontSize = 12.sp,
                    color = TextPrimary,
                    fontWeight = FontWeight.Medium
                )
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
                .height(previewHeight)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Surface)
                .aspectRatio(job?.settings?.aspect?.ratio ?: (9f / 16f), matchHeightConstraintsFirst = true)
                .testTag("review_player_container"),
            contentAlignment = Alignment.Center
        ) {
            if (selectedOutput != null && !selectedOutput.fileDeleted) {
                AndroidView(
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (selectedOutput?.fileDeleted == true) {
                Text("File deleted", color = ErrorRed, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
                                AppErrorReporter.report("ReviewPlayerScreen", e, userMessage = "Could not share clip", showBanner = true)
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
                                AppErrorReporter.report("ReviewPlayerScreen", e, userMessage = "Could not open video in gallery", showBanner = true)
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

            if (selectedOutput != null && !selectedOutput.fileDeleted) {
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { showDeleteVideoDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorRed),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("result_delete_video_button")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete this video", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = ErrorRed)
                }
            }
        }

        selectedOutput?.exportDetails?.let { details ->
            Spacer(modifier = Modifier.height(12.dp))
            ExportDetailsSection(
                details = details,
                onCopyDetails = {
                    val text = formatExportDetailsText(details)
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    clipboard?.setPrimaryClip(ClipData.newPlainText("Export details", text))
                    Toast.makeText(context, "Export details copied", Toast.LENGTH_SHORT).show()
                }
            )
        }
        }

        if (showDeleteVideoDialog && selectedOutput != null) {
            AlertDialog(
                onDismissRequest = { showDeleteVideoDialog = false },
                containerColor = Surface,
                title = {
                    Text(
                        text = "Delete this video?",
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Text(
                        text = "This removes the exported MP4 from your device gallery and marks this clip as out of date.",
                        color = TextSecondary,
                        fontSize = 14.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showDeleteVideoDialog = false
                            exoPlayer.pause()
                            exoPlayer.stop()
                            viewModel.deleteSingleExportedUri(selectedOutput.uriString)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnAccent),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("result_confirm_delete_video_button")
                    ) {
                        Text("Delete", fontWeight = FontWeight.Bold)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showDeleteVideoDialog = false }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
            )
        }
    }
}

@Composable
private fun ExportDetailsSection(
    details: ExportDetails,
    onCopyDetails: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .padding(14.dp)
            .testTag("export_details_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Export details",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                modifier = Modifier.testTag("export_details_title")
            )
            OutlinedButton(
                onClick = onCopyDetails,
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("copy_export_details_button")
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Copy details",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }

        if (!details.fallbackNotice.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, AccentYellow.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("export_details_fallback_notice"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = AccentYellow,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = details.fallbackNotice,
                    fontSize = 12.sp,
                    color = AccentYellow
                )
            }
        }

        if (details.effectiveUpscaleFactor > 1.5f) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, AccentYellow.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("export_details_low_res_tip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = AccentYellow,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Your source is low resolution. A 1080p or 4K source will look sharper.",
                    fontSize = 12.sp,
                    color = AccentYellow
                )
            }
        }

        HorizontalDivider(color = DividerColor)

        val pictureAreaText = if (details.blackBarsDetected) {
            "${details.pictureWidth}×${details.pictureHeight} (black bars excluded)"
        } else {
            "${details.pictureWidth}×${details.pictureHeight} (no black bars)"
        }
        val sharpenText = buildSharpeningSummary(details)
        val fpsText = formatFrameRateText(details.frameRate)

        ExportDetailRow("Render path", details.renderPath)
        ExportDetailRow("Source resolution", "${details.sourceWidth}×${details.sourceHeight}")
        ExportDetailRow("Detected picture area", pictureAreaText)
        ExportDetailRow("Output resolution", "${details.outputWidth}×${details.outputHeight}")
        ExportDetailRow("Layout mode", details.layoutMode)
        ExportDetailRow("Maximum zoom used", String.format(Locale.US, "%.2fx", details.maxZoomUsed))
        ExportDetailRow("Effective upscale factor", String.format(Locale.US, "%.2fx", details.effectiveUpscaleFactor))
        ExportDetailRow("Scaler used", details.scalerUsed)
        ExportDetailRow("Sharpening strength", sharpenText)
        ExportDetailRow("Encoder name", details.encoderName)
        ExportDetailRow("MIME type", details.mimeType)
        ExportDetailRow("Target bitrate", EncodingConfigHelper.formatBitrateMbps(details.targetBitrateBps))
        ExportDetailRow("Frame rate", fpsText)

        val recentSamples = details.diagnosticSamples.takeLast(5)
        if (recentSamples.isNotEmpty()) {
            HorizontalDivider(color = DividerColor)
            Text(
                text = "Frame diagnostics (last ${recentSamples.size})",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.testTag("export_diagnostics_heading")
            )
            recentSamples.forEach { sample ->
                DiagnosticSampleCard(sample = sample)
            }
        }
    }
}

@Composable
private fun DiagnosticSampleCard(sample: ExportDiagnosticSample) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .testTag("export_diagnostic_sample_${sample.frameIndex}"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = "Frame #${sample.frameIndex} • pts ${sample.presentationTimeUs} us • ${sample.layoutType}/${sample.layoutMode} (uMode=${sample.uMode})",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary
        )
        Text(
            text = "In ${sample.inputW}x${sample.inputH} -> Out ${sample.outputW}x${sample.outputH} • Scaler ${sample.scalerQuality} • Sharpen ${String.format(Locale.US, "%.3f", sample.sharpenStrength)}",
            fontSize = 11.sp,
            color = TextSecondary
        )
        Text(
            text = "Zoom ${String.format(Locale.US, "%.2fx @ (%.2f, %.2f)", sample.zoomScale, sample.zoomFocusX, sample.zoomFocusY)}",
            fontSize = 11.sp,
            color = TextSecondary
        )
        Text(
            text = "uSrc=${sample.uSrcRect} uFgDst=${sample.uFgDstRect} uBgSrc=${sample.uBgSrcRect}",
            fontSize = 10.sp,
            color = TextSecondary
        )
    }
}

@Composable
private fun ExportDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = TextSecondary,
            modifier = Modifier.padding(end = 12.dp)
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
    }
}

private fun buildSharpeningSummary(details: ExportDetails): String {
    val strengthStr = String.format(Locale.US, "%.2f", details.sharpeningStrength)
    return if (details.sharpeningModeLabel.isNotBlank()) {
        "$strengthStr (${details.sharpeningModeLabel})"
    } else {
        strengthStr
    }
}

private fun formatFrameRateText(fps: Float): String {
    val rounded = kotlin.math.round(fps)
    return if (kotlin.math.abs(fps - rounded) < 0.05f) {
        "${rounded.toInt()} fps"
    } else {
        String.format(Locale.US, "%.2f fps", fps)
    }
}

private fun formatExportDetailsText(details: ExportDetails): String {
    val pictureArea = if (details.blackBarsDetected) {
        "${details.pictureWidth}x${details.pictureHeight} (black bars excluded)"
    } else {
        "${details.pictureWidth}x${details.pictureHeight} (no black bars)"
    }
    return buildString {
        appendLine("Export details")
        if (!details.fallbackNotice.isNullOrBlank()) {
            appendLine("Notice: ${details.fallbackNotice}")
        }
        appendLine("Render path: ${details.renderPath}")
        appendLine("Source resolution: ${details.sourceWidth}x${details.sourceHeight}")
        appendLine("Detected picture area: $pictureArea")
        appendLine("Output resolution: ${details.outputWidth}x${details.outputHeight}")
        appendLine("Layout mode: ${details.layoutMode}")
        appendLine("Maximum zoom used: ${String.format(Locale.US, "%.2fx", details.maxZoomUsed)}")
        appendLine("Effective upscale factor: ${String.format(Locale.US, "%.2fx", details.effectiveUpscaleFactor)}")
        appendLine("Scaler used: ${details.scalerUsed}")
        appendLine("Sharpening strength: ${buildSharpeningSummary(details)}")
        appendLine("Encoder name: ${details.encoderName}")
        appendLine("MIME type: ${details.mimeType}")
        appendLine("Target bitrate: ${EncodingConfigHelper.formatBitrateMbps(details.targetBitrateBps)}")
        appendLine("Frame rate: ${formatFrameRateText(details.frameRate)}")
        val samples = details.diagnosticSamples.takeLast(5)
        if (samples.isNotEmpty()) {
            appendLine("Frame diagnostics (last ${samples.size}):")
            samples.forEach { s ->
                appendLine(
                    "  #${s.frameIndex} pts=${s.presentationTimeUs}us in=${s.inputW}x${s.inputH} out=${s.outputW}x${s.outputH} " +
                        "layout=${s.layoutType}/${s.layoutMode} uMode=${s.uMode} uSrc=${s.uSrcRect} uFgDst=${s.uFgDstRect} uBgSrc=${s.uBgSrcRect} " +
                        "zoom=${String.format(Locale.US, "%.2fx@(%.2f,%.2f)", s.zoomScale, s.zoomFocusX, s.zoomFocusY)} " +
                        "sharpen=${String.format(Locale.US, "%.3f", s.sharpenStrength)} scaler=${s.scalerQuality}"
                )
            }
        }
    }.trim()
}
