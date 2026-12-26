package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.example.data.model.DeviceVideo
import com.example.player.ClipPlayer
import com.example.ui.MainViewModel
import com.example.ui.components.VideoPlayerView
import com.example.ui.components.VideoTemplatePickerSheet
import com.example.ui.components.VideoTemplateRow
import com.example.ui.theme.Accent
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
import com.example.util.AppErrorSeverity
import com.example.util.TimeUtil
import java.util.Locale

private const val LONG_VIDEO_THRESHOLD_MS = 60_000L

@Composable
fun ImportScreen(
    viewModel: MainViewModel,
    isEditMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val videos by viewModel.deviceVideos.collectAsState()
    val isLoading by viewModel.isLoadingVideos.collectAsState()
    val selectedVideo by viewModel.selectedImportVideo.collectAsState()
    val loadedSourceUri by viewModel.clipPlayer.loadedSourceUri.collectAsState()
    val videoTemplates by viewModel.videoTemplates.collectAsState()
    val selectedTemplateId by viewModel.selectedVideoTemplateId.collectAsState()
    val currentJob by viewModel.currentJob.collectAsState()

    var sourceTabIndex by remember { mutableIntStateOf(0) } // 0 = Gallery, 1 = Files
    var showTemplateSheet by remember { mutableStateOf(false) }

    val longVideos = remember(videos) {
        val overOneMin = videos.filter { it.durationMs >= LONG_VIDEO_THRESHOLD_MS }
        if (overOneMin.isNotEmpty()) overOneMin else videos
    }

    LaunchedEffect(selectedVideo?.uri) {
        val targetUri = selectedVideo?.uri
        if (!targetUri.isNullOrBlank() && loadedSourceUri != targetUri) {
            viewModel.loadVideoIntoPlayer(targetUri)
        }
    }

    val galleryVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = e,
                    userMessage = "Gallery picker returned session-only read access: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = t,
                    userMessage = "Could not persist gallery video permission: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            viewModel.pickStorageUri(uri)
        }
    }

    val documentVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (e: SecurityException) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = e,
                    userMessage = "Document picker granted temporary read access: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = t,
                    userMessage = "Could not persist document video permission: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
            }
            viewModel.pickStorageUri(uri)
        }
    }

    fun launchGalleryPicker() {
        sourceTabIndex = 0
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            try {
                galleryVideoLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = e,
                    userMessage = "Photo Picker unavailable, falling back to file browser: ${e.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = true
                )
                documentVideoLauncher.launch(arrayOf("video/*"))
            }
        } else {
            documentVideoLauncher.launch(arrayOf("video/*"))
        }
    }

    fun launchDocumentPicker() {
        sourceTabIndex = 1
        documentVideoLauncher.launch(arrayOf("video/*"))
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp)
            .testTag("import_screen"),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. HERO LOADED VIDEO CARD (large preview left, metadata right)
        item {
            ImportHeroCard(
                video = selectedVideo,
                clipPlayer = viewModel.clipPlayer,
                isLoading = isLoading,
                onPickFromGallery = { launchGalleryPicker() },
                onRetryLoad = { viewModel.retryLoadPreviewVideo() }
            )
        }

        // 2. SOURCE-UNDER-720P WARNING (if loaded video is below 720p)
        selectedVideo?.let { vid ->
            val minDim = minOf(vid.width, vid.height)
            if (minDim in 1 until 720) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Amber.copy(alpha = 0.14f))
                            .border(1.dp, Amber.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("import_low_res_warning"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = Amber,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Source is ${minDim}p. Vertical crops will look soft.",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = Amber
                        )
                    }
                }
            }
        }

        // 3. GALLERY / FILES SEGMENTED SWITCH
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .padding(4.dp)
                    .testTag("import_source_switch"),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sourceTabIndex == 0) Raised else Color.Transparent)
                        .clickable { launchGalleryPicker() }
                        .testTag("import_video_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = null,
                            tint = if (sourceTabIndex == 0) Accent else TextSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Gallery",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sourceTabIndex == 0) TextPrimary else TextSecondary
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sourceTabIndex == 1) Raised else Color.Transparent)
                        .clickable { launchDocumentPicker() }
                        .testTag("browse_files_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = null,
                            tint = if (sourceTabIndex == 1) Accent else TextSecondary,
                            modifier = Modifier.size(17.dp)
                        )
                        Text(
                            text = "Files",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (sourceTabIndex == 1) TextPrimary else TextSecondary
                        )
                    }
                }
            }
        }

        // 3b. SINGLE VIDEO TEMPLATE ROW
        item {
            val selectedName = remember(videoTemplates, selectedTemplateId) {
                selectedTemplateId?.let { id -> videoTemplates.firstOrNull { it.id == id }?.name }
            }
            VideoTemplateRow(
                selectedTemplateName = selectedName,
                onClick = { showTemplateSheet = true }
            )
        }

        // 4. LONG VIDEOS (1 MIN+) LIST HEADER
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "LONG VIDEOS · 1 MIN+",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        color = Accent,
                        strokeWidth = 2.dp
                    )
                }
            }
        }

        // 5. VIDEO ROWS
        if (longVideos.isEmpty() && !isLoading) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VideoFile,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = "No long videos found on device",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Use Gallery or Files above to pick any video.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
        } else {
            itemsIndexed(longVideos, key = { _, v -> "${v.id}_${v.uri}" }) { index, video ->
                val isSelected = selectedVideo?.uri == video.uri
                LongVideoRow(
                    video = video,
                    isSelected = isSelected,
                    onClick = { viewModel.selectVideoForPreview(video) }
                )
                if (index < longVideos.lastIndex) {
                    HorizontalDivider(color = DividerColor, thickness = 1.dp)
                }
            }
        }
    }

    if (showTemplateSheet) {
        VideoTemplatePickerSheet(
            templates = videoTemplates,
            selectedTemplateId = selectedTemplateId,
            hasActiveClip = currentJob != null,
            onSelectTemplate = { viewModel.selectAndApplyVideoTemplate(it, applyToAllClips = true) },
            onRenameTemplate = { id, newName -> viewModel.renameVideoTemplate(id, newName) },
            onDeleteTemplate = { id -> viewModel.deleteVideoTemplate(id) },
            onUpdateTemplateFromClip = { id -> viewModel.updateVideoTemplateFromCurrentClip(id) },
            onToggleGroup = { id, group, enabled -> viewModel.setVideoTemplateGroupEnabled(id, group, enabled) },
            onDismiss = { showTemplateSheet = false }
        )
    }
}

@Composable
private fun ImportHeroCard(
    video: DeviceVideo?,
    clipPlayer: ClipPlayer,
    isLoading: Boolean,
    onPickFromGallery: () -> Unit,
    onRetryLoad: () -> Unit
) {
    val isPlaying by clipPlayer.isPlaying.collectAsState()
    val playerError by clipPlayer.playerError.collectAsState()
    val playbackState by clipPlayer.playbackState.collectAsState()
    val currentPos by clipPlayer.currentPositionMs.collectAsState()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
            .padding(12.dp)
            .testTag("import_hero_card"),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left: Large preview box
        Box(
            modifier = Modifier
                .width(116.dp)
                .aspectRatio(9f / 14f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                .clickable {
                    if (video != null) clipPlayer.togglePlayPause() else onPickFromGallery()
                }
                .testTag("selected_video_thumbnail_preview"),
            contentAlignment = Alignment.Center
        ) {
            if (video != null) {
                VideoPlayerView(
                    exoPlayer = clipPlayer.exoPlayer,
                    isPlaying = isPlaying,
                    onTogglePlayPause = { clipPlayer.togglePlayPause() },
                    sourceUri = video.uri,
                    currentPositionMs = currentPos,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("import_exoplayer_view")
                )

                if (playerError != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.78f))
                            .clickable(onClick = onRetryLoad)
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Retry",
                            tint = Accent,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Tap to retry",
                            fontSize = 11.sp,
                            color = TextPrimary
                        )
                    }
                } else if (playbackState == Player.STATE_BUFFERING) {
                    CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(22.dp)
                    )
                } else if (!isPlaying) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Ground.copy(alpha = 0.72f))
                            .testTag("import_player_play_pause_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Play preview",
                            tint = Accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            } else {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(10.dp)
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            color = Accent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = "Pick video",
                            tint = Accent,
                            modifier = Modifier.size(26.dp)
                        )
                        Text(
                            text = "Pick video",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                    }
                }
            }
        }

        // Right: Details column (file name, resolution, length and fps, size)
        if (video != null) {
            val sizeMb = if (video.sizeBytes > 0L) {
                String.format(Locale.US, "%.1f MB", video.sizeBytes / (1024f * 1024f))
            } else {
                "Device file"
            }
            val resLabel = if (video.width > 0 && video.height > 0) {
                "${video.width} × ${video.height}"
            } else {
                "Auto resolution"
            }
            val fpsText = "${video.frameRate.toInt().coerceAtLeast(1)} fps"

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "LOADED",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = video.title,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                DetailRow("Resolution", resLabel)
                DetailRow("Length", "${TimeUtil.formatMs(video.durationMs)} · $fpsText")
                DetailRow("Size", sizeMb)
                playerError?.let { err ->
                    Text(
                        text = err,
                        fontSize = 11.sp,
                        color = ErrorRed,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "SELECT A VIDEO",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = "Import a long video to cut and caption",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
                Text(
                    text = "Pick from Gallery, Files, or choose one below.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            color = TextSecondary
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary
        )
    }
}

@Composable
private fun LongVideoRow(
    video: DeviceVideo,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    val durText = TimeUtil.formatMs(video.durationMs)
    val resText = if (video.width > 0 && video.height > 0) "${video.width}×${video.height}" else ""
    val subLine = listOfNotNull(
        durText,
        resText.takeIf { it.isNotBlank() }
    ).joinToString(" · ")

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) Surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp)
            .testTag("video_item_${video.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isSelected) Accent else Raised)
                .border(1.dp, DividerColor, RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.PlayArrow,
                contentDescription = null,
                tint = if (isSelected) OnAccent else Accent,
                modifier = Modifier.size(20.dp)
            )
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = video.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (isSelected) Accent else TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subLine,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }

        if (isSelected) {
            Text(
                text = "Loaded",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Accent
            )
        }
    }
}
