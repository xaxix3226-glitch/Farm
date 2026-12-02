package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.ui.MainViewModel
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
fun FindClipsMomentPreviewScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val record by viewModel.findClipsJobRecord.collectAsState()
    val selectedId by viewModel.selectedFindClipsMomentId.collectAsState()
    val candidates = record.candidates
    val index = candidates.indexOfFirst { it.id == selectedId }.let { if (it >= 0) it else 0 }
    val candidate = candidates.getOrNull(index)

    BackHandler {
        viewModel.closeFindClipsMomentPreview()
    }

    if (candidate == null) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Ground)
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Text("Moment unavailable", color = TextSecondary, fontSize = 14.sp)
        }
        return
    }

    var draftStartMs by remember(candidate.id, candidate.startMs) { mutableLongStateOf(candidate.startMs) }
    var draftEndMs by remember(candidate.id, candidate.endMs) { mutableLongStateOf(candidate.endMs) }
    var showCutOnlySheet by remember { mutableStateOf(false) }

    val totalVideoMs = maxOf(record.videoDurationMs, draftEndMs, 5_000L)

    val previewPlayer = remember(record.videoUri) {
        ExoPlayer.Builder(context).build().apply {
            if (record.videoUri.isNotBlank()) {
                setMediaItem(MediaItem.fromUri(Uri.parse(record.videoUri)))
                prepare()
            }
            repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    var isPlaying by remember { mutableStateOf(false) }
    DisposableEffect(previewPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        previewPlayer.addListener(listener)
        onDispose {
            previewPlayer.removeListener(listener)
            previewPlayer.release()
        }
    }

    LaunchedEffect(candidate.id, draftStartMs, draftEndMs) {
        if (previewPlayer.currentPosition < draftStartMs || previewPlayer.currentPosition > draftEndMs) {
            previewPlayer.seekTo(draftStartMs)
        }
    }

    LaunchedEffect(previewPlayer, isPlaying, draftStartMs, draftEndMs) {
        while (isPlaying) {
            if (previewPlayer.currentPosition >= draftEndMs) {
                previewPlayer.seekTo(draftStartMs)
            }
            delay(80L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("find_clips_moment_preview_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            // Header: Moment X of Y + Score badge
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { viewModel.closeFindClipsMomentPreview() },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("find_clips_preview_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = TextPrimary
                        )
                    }
                    Text(
                        text = "Moment ${index + 1} of ${candidates.size}",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        modifier = Modifier.testTag("find_clips_preview_title")
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Raised)
                        .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "Score ${candidate.score}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent
                    )
                }
            }

            // Scrollable Body
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Video player with chosen hook overlay
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .clickable {
                            if (previewPlayer.isPlaying) {
                                previewPlayer.pause()
                            } else {
                                if (previewPlayer.currentPosition < draftStartMs || previewPlayer.currentPosition >= draftEndMs) {
                                    previewPlayer.seekTo(draftStartMs)
                                }
                                previewPlayer.play()
                            }
                        }
                        .testTag("find_clips_preview_video_box")
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                player = previewPlayer
                            }
                        },
                        update = { pv ->
                            if (pv.player !== previewPlayer) pv.player = previewPlayer
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (candidate.chosenHook.isNotBlank()) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 14.dp, vertical = 12.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Ground.copy(alpha = 0.82f))
                                .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                .testTag("find_clips_preview_hook_overlay")
                        ) {
                            Text(
                                text = candidate.chosenHook,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Ground.copy(alpha = 0.65f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = TextPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Editable clip bounds slider
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Start ${TimeUtil.formatMs(draftStartMs)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = TimeUtil.formatMs((draftEndMs - draftStartMs).coerceAtLeast(1000L)),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                        Text(
                            text = "End ${TimeUtil.formatMs(draftEndMs)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    RangeSlider(
                        value = draftStartMs.toFloat().coerceIn(0f, totalVideoMs.toFloat())..
                            draftEndMs.toFloat().coerceIn(0f, totalVideoMs.toFloat()),
                        onValueChange = { range ->
                            val newStart = range.start.toLong().coerceIn(0L, (totalVideoMs - 3_000L).coerceAtLeast(0L))
                            val newEnd = range.endInclusive.toLong().coerceIn(newStart + 3_000L, totalVideoMs)
                            draftStartMs = newStart
                            draftEndMs = newEnd
                            previewPlayer.seekTo(newStart)
                        },
                        onValueChangeFinished = {
                            viewModel.updateFindClipsCandidateRange(candidate.id, draftStartMs, draftEndMs)
                        },
                        valueRange = 0f..totalVideoMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = Accent,
                            activeTrackColor = Accent,
                            inactiveTrackColor = Raised
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("find_clips_preview_range_slider")
                    )
                }

                // 3 Hook ideas (radio list)
                val hooks = candidate.resolvedHookIdeas()
                if (hooks.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "HOOK IDEAS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.8.sp
                        )
                        hooks.forEachIndexed { hookIdx, idea ->
                            val selected = idea == candidate.chosenHook
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) Raised else Ground)
                                    .border(
                                        width = if (selected) 1.5.dp else 1.dp,
                                        color = if (selected) Accent else DividerColor,
                                        shape = RoundedCornerShape(12.dp)
                                    )
                                    .clickable { viewModel.selectFindClipsCandidateHook(candidate.id, idea) }
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                                    .testTag("find_clips_preview_hook_idea_$hookIdx"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { viewModel.selectFindClipsCandidateHook(candidate.id, idea) },
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = Accent,
                                        unselectedColor = TextSecondary
                                    ),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = idea,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Why Gemini picked it
                if (candidate.reason.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "WHY GEMINI PICKED IT",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.8.sp
                        )
                        Text(
                            text = candidate.reason,
                            fontSize = 13.sp,
                            color = TextPrimary
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
            }

            // Bottom Actions: Save to workflow + Cut only
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { showCutOnlySheet = true },
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("find_clips_preview_cut_only_button")
                ) {
                    Text(
                        text = "Cut only",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }

                Button(
                    onClick = {
                        previewPlayer.pause()
                        viewModel.saveFindClipsCandidateToWorkflow(candidate.id)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = OnAccent
                    ),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(52.dp)
                        .testTag("find_clips_preview_save_button")
                ) {
                    Text(
                        text = "Save to workflow",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }

    if (showCutOnlySheet) {
        CutOnlySheet(
            candidate = candidate,
            onDismiss = { showCutOnlySheet = false },
            onExport = { ratio, smallerFile, cleanAudio ->
                showCutOnlySheet = false
                previewPlayer.pause()
                viewModel.startCutOnlyExport(
                    momentId = candidate.id,
                    ratio = ratio,
                    smallerFile = smallerFile,
                    cleanAudio = cleanAudio
                )
                viewModel.closeFindClipsMomentPreview()
            }
        )
    }
}
