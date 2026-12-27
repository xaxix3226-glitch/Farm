package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.data.repository.ExportedVideoItem
import com.example.ui.MainViewModel
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.AppErrorReporter
import com.example.util.TimeUtil
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MyExportsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val exportedVideos by viewModel.exportedVideos.collectAsState()
    val isLoading by viewModel.isLoadingExports.collectAsState()
    val storageSummary by viewModel.storageSummary.collectAsState()
    val pendingDelete by viewModel.pendingMediaDelete.collectAsState()

    var selectedUris by remember { mutableStateOf<Set<String>>(emptySet()) }
    val inMultiSelect = selectedUris.isNotEmpty()
    var activePreviewItem by remember { mutableStateOf<ExportedVideoItem?>(null) }
    var showDeleteSelectedConfirm by remember { mutableStateOf(false) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val ok = result.resultCode == Activity.RESULT_OK
        viewModel.onMediaDeletePermissionResult(ok)
        if (ok) {
            selectedUris = emptySet()
        }
    }

    LaunchedEffect(pendingDelete) {
        val req = pendingDelete ?: return@LaunchedEffect
        try {
            deletePermissionLauncher.launch(
                IntentSenderRequest.Builder(req.intentSender).build()
            )
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "MyExportsScreen",
                throwable = e,
                userMessage = "Could not launch MediaStore delete request: ${e.localizedMessage}"
            )
            viewModel.onMediaDeletePermissionResult(false)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshMyExportsAndStorage()
    }

    BackHandler {
        if (activePreviewItem != null) {
            activePreviewItem = null
        } else if (inMultiSelect) {
            selectedUris = emptySet()
        } else {
            viewModel.closeMyExports()
        }
    }

    val mbText = String.format(Locale.US, "%.1f", storageSummary.totalBytes / (1024f * 1024f))

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("my_exports_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // TOP HEADER
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = {
                        if (inMultiSelect) selectedUris = emptySet() else viewModel.closeMyExports()
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .testTag("my_exports_back_button")
                ) {
                    Icon(
                        imageVector = if (inMultiSelect) Icons.Default.Close else Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = if (inMultiSelect) "Cancel selection" else "Back",
                        tint = TextPrimary
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        text = if (inMultiSelect) "${selectedUris.size} selected" else "My exports",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${storageSummary.fileCount} files, $mbText MB",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            if (exportedVideos.isNotEmpty() && !inMultiSelect) {
                OutlinedButton(
                    onClick = { showDeleteAllConfirm = true },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("my_exports_delete_all_button")
                ) {
                    Icon(Icons.Default.DeleteSweep, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete all", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ErrorRed)
                }
            }
        }

        // MULTI-SELECT TOOLBAR
        if (inMultiSelect) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, Accent.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = {
                        selectedUris = if (selectedUris.size == exportedVideos.size) {
                            emptySet()
                        } else {
                            exportedVideos.map { it.uriString }.toSet()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("my_exports_select_all_button")
                ) {
                    Icon(Icons.Default.SelectAll, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Select all", fontSize = 12.sp, color = TextPrimary)
                }

                OutlinedButton(
                    onClick = {
                        try {
                            val uris = ArrayList(selectedUris.map { Uri.parse(it) })
                            val intent = if (uris.size == 1) {
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "video/mp4"
                                    putExtra(Intent.EXTRA_STREAM, uris.first())
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            } else {
                                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "video/mp4"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                            }
                            context.startActivity(Intent.createChooser(intent, "Share exported videos"))
                        } catch (e: Exception) {
                            AppErrorReporter.report("MyExportsScreen", e, "Could not share selected videos: ${e.localizedMessage}")
                            Toast.makeText(context, "Could not share: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("my_exports_share_selected_button")
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share", fontSize = 12.sp, color = TextPrimary)
                }

                Button(
                    onClick = { showDeleteSelectedConfirm = true },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("my_exports_delete_selected_button")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Delete", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // LIST OF EXPORTS
        when {
            isLoading && exportedVideos.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Accent)
                }
            }
            exportedVideos.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Icon(Icons.Default.Movie, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(36.dp))
                        Text("No saved exports in Movies/Clip Farm", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text("Exported clips will appear here so you can play, share, or free storage.", fontSize = 13.sp, color = TextSecondary)
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(exportedVideos, key = { it.uriString }) { item ->
                        val isSelected = item.uriString in selectedUris
                        ExportedVideoRow(
                            item = item,
                            isSelected = isSelected,
                            getFrameAt = { uri, ms ->
                                viewModel.thumbnailRepository.getFrameAt(uri, ms, 240, 160)
                            },
                            onClick = {
                                if (inMultiSelect) {
                                    selectedUris = if (isSelected) selectedUris - item.uriString else selectedUris + item.uriString
                                } else {
                                    activePreviewItem = item
                                }
                            },
                            onLongClick = {
                                selectedUris = if (isSelected) selectedUris - item.uriString else selectedUris + item.uriString
                            }
                        )
                    }
                }
            }
        }
    }

    // DELETE SELECTED CONFIRMATION
    if (showDeleteSelectedConfirm) {
        val count = selectedUris.size
        AlertDialog(
            onDismissRequest = { showDeleteSelectedConfirm = false },
            title = { Text("Delete $count video${if (count == 1) "" else "s"}?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Selected video files in Movies/Clip Farm will be permanently deleted from your device.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val targets = exportedVideos.filter { it.uriString in selectedUris }
                        showDeleteSelectedConfirm = false
                        viewModel.deleteExportedVideos(targets)
                        selectedUris = emptySet()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteSelectedConfirm = false }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    // DELETE ALL CONFIRMATION
    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            title = { Text("Delete all Clip Farm videos?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This deletes all ${exportedVideos.size} videos ($mbText MB) from Movies/Clip Farm.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllConfirm = false
                        selectedUris = emptySet()
                        viewModel.deleteAllExportedVideos()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp).testTag("confirm_delete_all_exports_button")
                ) {
                    Text("Delete all", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteAllConfirm = false }, modifier = Modifier.height(48.dp)) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    // IN-APP PLAYER DIALOG
    activePreviewItem?.let { item ->
        InAppExportPlayerDialog(
            item = item,
            onDismiss = { activePreviewItem = null },
            onDelete = {
                activePreviewItem = null
                viewModel.deleteExportedVideos(listOf(item))
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExportedVideoRow(
    item: ExportedVideoItem,
    isSelected: Boolean,
    getFrameAt: suspend (String, Long) -> Bitmap?,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val thumb by produceState<Bitmap?>(initialValue = null, key1 = item.uriString) {
        value = getFrameAt(item.uriString, (item.durationMs / 2L).coerceAtLeast(500L))
    }
    val sizeMb = String.format(Locale.US, "%.1f MB", item.sizeBytes / (1024f * 1024f))
    val dateText = remember(item.dateAddedSec) {
        if (item.dateAddedSec > 0L) {
            SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(item.dateAddedSec * 1000L))
        } else ""
    }
    val resText = if (item.width > 0 && item.height > 0) "${item.width}x${item.height}" else "MP4"
    val durText = if (item.durationMs > 0L) TimeUtil.formatMs(item.durationMs) else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = RoundedCornerShape(14.dp)
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp)
            .testTag("export_video_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 76.dp, height = 56.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Raised),
            contentAlignment = Alignment.Center
        ) {
            if (thumb != null) {
                Image(
                    bitmap = thumb!!.asImageBitmap(),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Accent, modifier = Modifier.size(24.dp))
            }
            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Accent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = "Selected", tint = OnAccent, modifier = Modifier.size(14.dp))
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = item.displayName,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val line1 = listOfNotNull(
                durText.takeIf { it.isNotBlank() },
                resText,
                sizeMb
            ).joinToString(" • ")
            Text(
                text = line1,
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (dateText.isNotBlank()) {
                Text(
                    text = dateText,
                    fontSize = 11.sp,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun InAppExportPlayerDialog(
    item: ExportedVideoItem,
    onDismiss: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val player = remember(item.uriString) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            try {
                setMediaItem(MediaItem.fromUri(Uri.parse(item.uriString)))
                prepare()
                playWhenReady = true
            } catch (e: Exception) {
                AppErrorReporter.report("MyExportsScreen", e, "Failed opening exported video: ${e.localizedMessage}")
            }
        }
    }
    var isPlaying by remember { mutableStateOf(true) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Dialog(
        onDismissRequest = {
            player.pause()
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(18.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.displayName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = {
                        player.pause()
                        onDismiss()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close player", tint = TextPrimary)
                }
            }

            val aspect = if (item.width > 0 && item.height > 0) {
                (item.width.toFloat() / item.height.toFloat()).coerceIn(0.45f, 1.9f)
            } else 9f / 16f

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ground)
            ) {
                VideoPlayerView(
                    exoPlayer = player,
                    isPlaying = isPlaying,
                    onTogglePlayPause = {
                        if (player.isPlaying) player.pause() else player.play()
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        try {
                            val rawUri = Uri.parse(item.uriString)
                            val shareUri = if (rawUri.scheme == "file" && rawUri.path != null) {
                                androidx.core.content.FileProvider.getUriForFile(
                                    context,
                                    "${context.packageName}.fileprovider",
                                    java.io.File(rawUri.path!!)
                                )
                            } else {
                                rawUri
                            }
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, shareUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "Share video"))
                        } catch (e: Exception) {
                            AppErrorReporter.report("MyExportsScreen", e, "Could not share video: ${e.localizedMessage}")
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }

                Button(
                    onClick = {
                        player.pause()
                        onDelete()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
