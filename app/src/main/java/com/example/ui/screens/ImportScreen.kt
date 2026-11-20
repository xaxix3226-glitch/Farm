package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.example.ui.components.ImportGallerySkeletonGrid
import com.example.ui.components.VideoMetadataBottomSheet
import com.example.ui.components.VideoPlayerView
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
import com.example.util.NetworkStatus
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
    val networkStatus by viewModel.networkStatus.collectAsState()
    val showMyExports by viewModel.showMyExportsInImport.collectAsState()

    var showLongOnly by remember { mutableStateOf(false) }

    val displayedVideos = remember(videos, showLongOnly) {
        if (showLongOnly) {
            videos.filter { it.durationMs >= LONG_VIDEO_THRESHOLD_MS }
        } else {
            videos
        }
    }

    // Ensure any restored or pre-selected video is loaded into ExoPlayer
    LaunchedEffect(selectedVideo?.uri) {
        val targetUri = selectedVideo?.uri
        if (!targetUri.isNullOrBlank() && loadedSourceUri != targetUri) {
            viewModel.loadVideoIntoPlayer(targetUri)
        }
    }

    // Zero-permission Android Photo Picker ActivityResultLauncher for device gallery videos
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
                    showBanner = false
                )
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = t,
                    userMessage = "Could not persist gallery video URI permission: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
            viewModel.pickStorageUri(uri)
        }
    }

    // Storage Access Framework ActivityResultLauncher for browsing long videos across device storage & Downloads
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
                    showBanner = false
                )
            } catch (t: Throwable) {
                AppErrorReporter.report(
                    source = "ImportScreen",
                    throwable = t,
                    userMessage = "Could not persist document video URI permission: ${t.localizedMessage}",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
            }
            viewModel.pickStorageUri(uri)
        }
    }

    fun launchGalleryPicker() {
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
                    showBanner = false
                )
                documentVideoLauncher.launch(arrayOf("video/*"))
            }
        } else {
            documentVideoLauncher.launch(arrayOf("video/*"))
        }
    }

    fun launchDocumentPicker() {
        documentVideoLauncher.launch(arrayOf("video/*"))
    }

    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. TOP SECTION: LIVE EXOPLAYER PREVIEW CARD (when file chosen) OR STORAGE FILE PICKER HERO
        item(span = { GridItemSpan(2) }) {
            if (selectedVideo != null) {
                SelectedVideoPlayerCard(
                    video = selectedVideo!!,
                    clipPlayer = viewModel.clipPlayer,
                    showOpenInEditor = !isEditMode,
                    onOpenEditor = { viewModel.openSelectedVideoInEditor() },
                    onChangeFromGallery = { launchGalleryPicker() },
                    onBrowseFiles = { launchDocumentPicker() },
                    onRetryLoad = { viewModel.retryLoadPreviewVideo() },
                    onClear = { viewModel.clearSelectedVideo() }
                )
            } else {
                StoragePickerHeroCard(
                    isLoading = isLoading,
                    onPickFromGallery = { launchGalleryPicker() },
                    onBrowseFiles = { launchDocumentPicker() }
                )
            }
        }

        // 2. DEVICE STORAGE & GALLERY HEADER + LONG VIDEO FILTER
        item(span = { GridItemSpan(2) }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Device Storage & Gallery",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val (statusIcon, statusTint) = when (networkStatus) {
                            NetworkStatus.ONLINE_CELLULAR -> Icons.Default.SignalCellularAlt to Accent
                            NetworkStatus.ONLINE_WIFI -> Icons.Default.Wifi to Accent
                            NetworkStatus.ONLINE_OTHER -> Icons.Default.Cloud to Accent
                            NetworkStatus.OFFLINE -> Icons.Default.CloudOff to Amber
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Surface)
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("import_network_status_pill"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = statusIcon,
                                contentDescription = "Network status: ${networkStatus.label}",
                                tint = statusTint,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = networkStatus.label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = statusTint
                            )
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Raised)
                                .clickable { launchDocumentPicker() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("header_pick_gallery_button"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderOpen,
                                contentDescription = "Pick video file from device storage",
                                tint = Accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Files",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                        }
                    }
                }

                // Filter chips for finding long videos on device
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = !showLongOnly,
                        onClick = { showLongOnly = false },
                        label = {
                            Text(
                                text = "All (${videos.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Accent,
                            selectedLabelColor = OnAccent,
                            containerColor = Surface,
                            labelColor = TextSecondary
                        ),
                        modifier = Modifier.testTag("filter_all_videos_chip")
                    )

                    val longCount = remember(videos) {
                        videos.count { it.durationMs >= LONG_VIDEO_THRESHOLD_MS }
                    }
                    FilterChip(
                        selected = showLongOnly,
                        onClick = { showLongOnly = true },
                        label = {
                            Text(
                                text = "Long 1m+ ($longCount)",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Accent,
                            selectedLabelColor = OnAccent,
                            containerColor = Surface,
                            labelColor = TextSecondary
                        ),
                        modifier = Modifier.testTag("filter_long_videos_chip")
                    )
                }

                // "Show my exports" toggle (off by default to keep Movies/Clip Farm exports separate)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Surface)
                        .clickable { viewModel.setShowMyExportsInImport(!showMyExports) }
                        .padding(horizontal = 12.dp, vertical = 0.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Show my exports",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                    Switch(
                        checked = showMyExports,
                        onCheckedChange = { viewModel.setShowMyExportsInImport(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = OnAccent,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.testTag("show_my_exports_switch")
                    )
                }
            }
        }

        // 3. DEVICE VIDEOS GRID (Skeleton loader instead of blocking spinner)
        if (isLoading && videos.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                ImportGallerySkeletonGrid()
            }
        } else if (displayedVideos.isEmpty()) {
            item(span = { GridItemSpan(2) }) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Default.VideoFile,
                            contentDescription = null,
                            tint = TextSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (showLongOnly) {
                                "No videos 1m+ indexed here — browse device storage to load any long video file."
                            } else {
                                "Browse device storage or gallery to load a video into ExoPlayer."
                            },
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { launchDocumentPicker() },
                            colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("empty_gallery_pick_button")
                        ) {
                            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Browse Device Storage", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        } else {
            items(displayedVideos, key = { it.id }) { video ->
                val isSelected = selectedVideo?.uri == video.uri
                VideoGridItem(
                    video = video,
                    isSelected = isSelected,
                    thumbnailRepo = viewModel.thumbnailRepository,
                    onClick = { viewModel.selectVideoForPreview(video) }
                )
            }
        }
    }
}

/**
 * Interactive ExoPlayer Preview Card for the selected long video file from device storage.
 * Displays real-time ExoPlayer playback, +/-30s skip buttons, seek scrubber, status badge,
 * file metadata, and action buttons.
 */
@Composable
private fun SelectedVideoPlayerCard(
    video: DeviceVideo,
    clipPlayer: ClipPlayer,
    showOpenInEditor: Boolean = true,
    onOpenEditor: () -> Unit,
    onChangeFromGallery: () -> Unit,
    onBrowseFiles: () -> Unit,
    onRetryLoad: () -> Unit,
    onClear: () -> Unit
) {
    val isPlaying by clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by clipPlayer.currentPositionMs.collectAsState()
    val playerDurationMs by clipPlayer.durationMs.collectAsState()
    val playbackState by clipPlayer.playbackState.collectAsState()
    val playerError by clipPlayer.playerError.collectAsState()
    val loadedSourceUri by clipPlayer.loadedSourceUri.collectAsState()

    val effectiveDurationMs = remember(playerDurationMs, video.durationMs) {
        if (playerDurationMs > 0L) playerDurationMs else video.durationMs.coerceAtLeast(1L)
    }

    var isDraggingSlider by remember(video.uri) { mutableStateOf(false) }
    var sliderDragFraction by remember(video.uri) { mutableFloatStateOf(0f) }
    var showMetadataSheet by remember(video.uri) { mutableStateOf(false) }

    val sliderFraction = if (isDraggingSlider) {
        sliderDragFraction
    } else {
        (currentPositionMs.toFloat() / effectiveDurationMs.toFloat()).coerceIn(0f, 1f)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surface)
            .border(1.5.dp, if (playerError != null) ErrorRed else Accent, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Live ExoPlayer Container (16:9 ratio; preserves selected_video_thumbnail_preview testTag)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Ground)
                .testTag("selected_video_thumbnail_preview")
        ) {
            VideoPlayerView(
                exoPlayer = clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { clipPlayer.togglePlayPause() },
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("import_exoplayer_view")
            )

            // Top-Left: Live ExoPlayer State Badge
            val statusLabel = when {
                playerError != null -> "Load Error"
                playbackState == Player.STATE_BUFFERING -> "Buffering…"
                playbackState == Player.STATE_READY || loadedSourceUri == video.uri -> "Loaded in ExoPlayer"
                else -> "Preparing…"
            }
            val badgeBg = when {
                playerError != null -> ErrorRed
                playbackState == Player.STATE_BUFFERING -> Amber
                else -> Accent
            }
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(badgeBg)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("import_exoplayer_status_badge")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (playbackState == Player.STATE_BUFFERING && playerError == null) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 2.dp,
                            color = OnAccent
                        )
                    } else {
                        Icon(
                            imageVector = if (playerError != null) Icons.Default.ErrorOutline else Icons.Default.Check,
                            contentDescription = null,
                            tint = OnAccent,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                    Text(
                        text = statusLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = OnAccent
                    )
                }
            }

            // Top-Right: Clear / Unload button (48.dp touch target)
            IconButton(
                onClick = onClear,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .size(48.dp)
                    .testTag("clear_selected_video_button")
            ) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Ground.copy(alpha = 0.8f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Unload video from player",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Bottom-Right: Current Time / Total Duration Pill
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ground.copy(alpha = 0.85f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                val displayedPosMs = if (isDraggingSlider) {
                    (sliderDragFraction * effectiveDurationMs).toLong()
                } else {
                    currentPositionMs
                }
                Text(
                    text = "${TimeUtil.formatMs(displayedPosMs)} / ${TimeUtil.formatMs(effectiveDurationMs)}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        }

        // Error banner with Retry button when ExoPlayer encounters an unreadable or unsupported file
        if (playerError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ErrorRed.copy(alpha = 0.14f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = playerError ?: "Failed to load video",
                    fontSize = 12.sp,
                    color = ErrorRed,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onRetryLoad,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("retry_load_exoplayer_button"),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry", fontSize = 12.sp, color = TextPrimary)
                }
            }
        }

        // Long-Video Seek Slider & Transport Controls
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Slider(
                value = sliderFraction,
                onValueChange = { fraction ->
                    if (!isDraggingSlider) {
                        isDraggingSlider = true
                        clipPlayer.onScrubStart()
                    }
                    sliderDragFraction = fraction
                    clipPlayer.onScrubProgress((fraction * effectiveDurationMs).toLong())
                },
                onValueChangeFinished = {
                    val exactMs = (sliderDragFraction * effectiveDurationMs).toLong()
                    clipPlayer.onScrubEnd(exactMs)
                    isDraggingSlider = false
                },
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = DividerColor
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("import_player_seek_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { clipPlayer.jumpBy(-30_000L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_player_rewind_30_button")
                ) {
                    Icon(Icons.Default.FastRewind, contentDescription = "Rewind 30 seconds", tint = TextPrimary, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("-30s", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }

                Button(
                    onClick = { clipPlayer.togglePlayPause() },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(48.dp)
                        .testTag("import_player_play_pause_button")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause preview" else "Play preview",
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (isPlaying) "Pause" else "Play",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { clipPlayer.jumpBy(30_000L) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("import_player_forward_30_button")
                ) {
                    Text("+30s", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.FastForward, contentDescription = "Forward 30 seconds", tint = TextPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Metadata Header with Details bottom-sheet trigger
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { showMetadataSheet = true }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = video.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${video.width} × ${video.height}",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    if (video.frameRate > 1f) {
                        Text(text = "•", fontSize = 13.sp, color = TextSecondary)
                        Text(
                            text = "${video.frameRate.toInt()} fps",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                    Text(text = "•", fontSize = 13.sp, color = TextSecondary)
                    Text(
                        text = TimeUtil.formatMs(effectiveDurationMs),
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    if (video.sizeBytes > 0) {
                        Text(text = "•", fontSize = 13.sp, color = TextSecondary)
                        Text(
                            text = formatFileSize(video.sizeBytes),
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                    .clickable { showMetadataSheet = true }
                    .padding(horizontal = 10.dp)
                    .testTag("selected_video_metadata_button"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Info,
                    contentDescription = "View video file metadata",
                    tint = Accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Details",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary
                )
            }
        }

        if (showMetadataSheet) {
            VideoMetadataBottomSheet(
                video = video,
                effectiveDurationMs = effectiveDurationMs,
                onDismiss = { showMetadataSheet = false }
            )
        }

        if (showOpenInEditor) {
            // Primary Action: Open in Editor
            Button(
                onClick = onOpenEditor,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("open_in_editor_button")
            ) {
                Text(
                    text = "Open in Editor",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        } else {
            Text(
                text = "Selected as source video — tap Save below to apply.",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = Accent
            )
        }

        // Secondary Actions: Pick Another File from Device Storage / Gallery
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onBrowseFiles,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("choose_different_file_button")
            ) {
                Icon(
                    imageVector = Icons.Default.FolderOpen,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Browse Files",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary
                )
            }

            Button(
                onClick = onChangeFromGallery,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("choose_different_video_button")
            ) {
                Icon(
                    imageVector = Icons.Default.VideoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Gallery",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

/**
 * Storage & gallery file picker hero card when no video is loaded into ExoPlayer yet.
 */
@Composable
private fun StoragePickerHeroCard(
    isLoading: Boolean,
    onPickFromGallery: () -> Unit,
    onBrowseFiles: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Surface)
            .padding(14.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                imageVector = Icons.Default.VideoFile,
                contentDescription = null,
                tint = Accent,
                modifier = Modifier.size(32.dp)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "Load a Long Video into Player",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = "Pick any MP4, MOV, or MKV file from device storage or gallery",
                fontSize = 12.sp,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(10.dp))

            Button(
                onClick = onBrowseFiles,
                enabled = !isLoading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("browse_files_button")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Browse Device Storage", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(8.dp))

            Button(
                onClick = onPickFromGallery,
                enabled = !isLoading,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("import_video_button")
            ) {
                Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Gallery", fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * Individual video card item in the device gallery grid.
 */
@Composable
private fun VideoGridItem(
    video: DeviceVideo,
    isSelected: Boolean,
    thumbnailRepo: com.example.data.repository.ThumbnailRepository,
    onClick: () -> Unit
) {
    val thumbnailBitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = video.uri) {
        value = thumbnailRepo.getFrameAt(video.uri, 1000L, 320, 180)
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 10f)
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .border(
                width = if (isSelected) 1.5.dp else 0.dp,
                color = if (isSelected) Accent else Color.Transparent,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onClick)
            .testTag("video_item_${video.id}")
    ) {
        if (thumbnailBitmap != null) {
            Image(
                bitmap = thumbnailBitmap!!.asImageBitmap(),
                contentDescription = video.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Raised),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(28.dp)
                )
            }
        }

        // Top-Left: "Long" badge for videos >= 1m
        if (video.durationMs >= LONG_VIDEO_THRESHOLD_MS) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Ground.copy(alpha = 0.85f))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    text = "Long",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Accent
                )
            }
        }

        // If selected: checkmark icon in top-right
        if (isSelected) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Selected",
                    tint = OnAccent,
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // Duration Pill (bottom right)
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Ground.copy(alpha = 0.85f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                text = TimeUtil.formatMs(video.durationMs),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }

        // Title text
        Text(
            text = video.title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 6.dp, end = 55.dp)
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    val mb = bytes / (1024f * 1024f)
    return if (mb >= 1024f) {
        String.format(Locale.US, "%.2f GB", mb / 1024f)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}
