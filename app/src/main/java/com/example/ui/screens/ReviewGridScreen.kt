package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import com.example.domain.model.AspectRatio
import com.example.domain.model.Clip
import com.example.domain.model.ClipStatus
import com.example.domain.model.isUpToDate
import com.example.ui.MainViewModel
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
import com.example.util.TimeUtil
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReviewGridScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val job by viewModel.currentJob.collectAsState()
    val currentJob = job ?: return

    val clips = currentJob.clips
    val settings = currentJob.settings

    val hasOutdatedClips = clips.any { it.status == ClipStatus.DONE && !it.isUpToDate(settings) }
    val renderedUris = clips.flatMap { it.outputs }.map { it.uriString }.distinct()

    var clipForRename by remember { mutableStateOf<Clip?>(null) }
    var renameText by remember { mutableStateOf("") }
    var clipForDeleteConfirm by remember { mutableStateOf<Clip?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(16.dp)
    ) {
        // TOP ACTION BAR
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                IconButton(
                    onClick = { viewModel.backToWizardSettings() },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .testTag("review_back_to_wizard_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Wizard",
                        tint = TextPrimary
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Review Clips",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .background(Raised, RoundedCornerShape(10.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "${clips.count { it.status == ClipStatus.DONE }}/${clips.size}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        }
                    }
                    Text(
                        text = "Tap to play • Fix returns to Studio",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasOutdatedClips) {
                    OutlinedButton(
                        onClick = { viewModel.reRenderOutdatedClips() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = Accent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.testTag("re_render_outdated_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = Accent
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Re-render", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (renderedUris.isNotEmpty()) {
                    Button(
                        onClick = {
                            try {
                                val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "video/mp4"
                                    val uriList = ArrayList(renderedUris.map { Uri.parse(it) })
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uriList)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(shareIntent, "Share All Clips"))
                            } catch (e: Exception) {
                                AppErrorReporter.report("ReviewGridScreen", e, userMessage = "Could not share all clips", showBanner = true)
                                Toast.makeText(context, "Could not share all: ${e.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("share_all_clips_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = OnAccent
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share All", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                OutlinedButton(
                    onClick = { viewModel.doneToHome() },
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = TextPrimary
                    ),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier.height(48.dp).testTag("review_done_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = Accent
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Done", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // GRID OF CLIPS
        if (clips.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Surface, RoundedCornerShape(16.dp)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No clips available",
                    color = TextSecondary,
                    fontSize = 15.sp
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("review_clips_grid")
            ) {
                items(clips, key = { it.id }) { clip ->
                    ReviewClipCard(
                        clip = clip,
                        settings = settings,
                        onOpenPlayer = { viewModel.openReviewPlayer(clip.id) },
                        onRetry = { viewModel.retryFailedClip(clip.id) },
                        onRename = {
                            clipForRename = clip
                            renameText = clip.title
                        },
                        onExportSrt = { viewModel.exportClipSrt(clip.id) },
                        onCopyTranscript = { viewModel.copyClipTranscript(clip.id) },
                        onDelete = {
                            clipForDeleteConfirm = clip
                        },
                        getFrameAt = { uri, timeMs ->
                            viewModel.thumbnailRepository.getFrameAt(uri, timeMs, 320, 180)
                        }
                    )
                }
            }
        }
    }

    // RENAME DIALOG
    clipForRename?.let { targetClip ->
        AlertDialog(
            onDismissRequest = { clipForRename = null },
            title = { Text("Rename Clip", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = renameText,
                    onValueChange = { renameText = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        cursorColor = Accent
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = renameText.trim()
                        if (trimmed.isNotEmpty()) {
                            viewModel.renameClip(targetClip.id, trimmed)
                        }
                        clipForRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Save", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { clipForRename = null }) {
                    Text("Cancel", color = TextSecondary, fontSize = 13.sp)
                }
            },
            containerColor = Surface
        )
    }

    // DELETE DIALOG
    clipForDeleteConfirm?.let { targetClip ->
        AlertDialog(
            onDismissRequest = { clipForDeleteConfirm = null },
            title = { Text("Delete Clip?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "Are you sure you want to delete \"${targetClip.title}\"? This action cannot be undone.",
                    color = TextSecondary,
                    fontSize = 15.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteClip(targetClip.id)
                        clipForDeleteConfirm = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Delete", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { clipForDeleteConfirm = null }) {
                    Text("Cancel", color = TextSecondary, fontSize = 13.sp)
                }
            },
            containerColor = Surface
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ReviewClipCard(
    clip: Clip,
    settings: com.example.domain.model.JobSettings,
    onOpenPlayer: () -> Unit,
    onRetry: () -> Unit,
    onRename: () -> Unit,
    onExportSrt: () -> Unit,
    onCopyTranscript: () -> Unit,
    onDelete: () -> Unit,
    getFrameAt: suspend (String, Long) -> Bitmap?
) {
    val isDone = clip.status == ClipStatus.DONE && clip.outputs.isNotEmpty()
    val isFailed = clip.status == ClipStatus.FAILED
    val hasDeletedFile = clip.outputs.any { it.fileDeleted }
    val isUpToDate = clip.isUpToDate(settings) && !clip.outdated && !hasDeletedFile

    var thumbnailBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var showMenu by remember { mutableStateOf(false) }

    LaunchedEffect(clip.id, hasDeletedFile) {
        val renderedUri = clip.outputs.firstOrNull { !it.fileDeleted }?.uriString
        if (renderedUri != null) {
            thumbnailBitmap = getFrameAt(
                renderedUri,
                (clip.endMs - clip.startMs) / 2
            )
        } else {
            thumbnailBitmap = null
        }
    }

    val cardAspect = when (settings.aspect) {
        AspectRatio.NINE_SIXTEEN -> 9f / 14f
        AspectRatio.FOUR_FIVE -> 4f / 5f
        AspectRatio.ONE_ONE -> 1f
        AspectRatio.SIXTEEN_NINE -> 16f / 11f
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(cardAspect)
            .testTag("review_clip_card_${clip.id}")
            .border(
                width = if (isFailed || hasDeletedFile || (isDone && !isUpToDate)) 1.5.dp else 1.dp,
                color = when {
                    isFailed || hasDeletedFile -> ErrorRed
                    !isUpToDate && isDone -> Accent
                    else -> DividerColor
                },
                shape = RoundedCornerShape(16.dp)
            )
            .combinedClickable(
                onClick = {
                    if (isDone) {
                        onOpenPlayer()
                    }
                },
                onLongClick = { showMenu = true }
            ),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Surface)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (thumbnailBitmap != null) {
                Image(
                    bitmap = thumbnailBitmap!!.asImageBitmap(),
                    contentDescription = clip.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Raised),
                    contentAlignment = Alignment.Center
                ) {
                    Text(clip.title.take(2).uppercase(), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextSecondary)
                }
            }

            // Dark gradient overlay for readable text
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color(0x990D0E11), Color(0xEE0D0E11)),
                            startY = 100f
                        )
                    )
            )

            // Play icon
            if (isDone) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Raised),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = Accent,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            // Top status badges
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp)
                    .align(Alignment.TopStart),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    isFailed -> {
                        Box(
                            modifier = Modifier
                                .background(ErrorRed, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("FAILED", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = OnAccent)
                        }
                    }
                    hasDeletedFile -> {
                        Box(
                            modifier = Modifier
                                .background(ErrorRed, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("File deleted", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = OnAccent)
                        }
                    }
                    isDone && isUpToDate -> {
                        Box(
                            modifier = Modifier
                                .background(Accent, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text("Ready", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = OnAccent)
                        }
                    }
                    isDone && !isUpToDate -> {
                        Box(
                            modifier = Modifier
                                .background(Raised, RoundedCornerShape(8.dp))
                                .border(1.5.dp, Amber, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = if (clip.outdated) "Out of date" else "Modified",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Amber
                            )
                        }
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .background(Raised, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(clip.status.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .background(Raised, RoundedCornerShape(8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = TimeUtil.formatDuration(clip.endMs - clip.startMs),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary
                    )
                }
            }

            // Bottom title and outputs / error details
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp)
                    .align(Alignment.BottomStart)
            ) {
                Text(
                    text = clip.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                when {
                    isFailed && !clip.failureReason.isNullOrBlank() -> {
                        Text(
                            text = clip.failureReason,
                            fontSize = 12.sp,
                            color = ErrorRed,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    hasDeletedFile -> {
                        Text(
                            text = "File deleted • Out of date",
                            fontSize = 12.sp,
                            color = ErrorRed,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    else -> {
                        Text(
                            text = "${clip.outputs.size} output • ${if (isDone) "Rendered" else "Pending"}",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Context Menu
            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                modifier = Modifier.background(Surface)
            ) {
                DropdownMenuItem(
                    text = { Text("Rename", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showMenu = false
                        onRename()
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Edit, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                )
                DropdownMenuItem(
                    text = { Text("Export SRT", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showMenu = false
                        onExportSrt()
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    }
                )
                DropdownMenuItem(
                    text = { Text("Copy transcript", color = TextPrimary, fontSize = 13.sp) },
                    onClick = {
                        showMenu = false
                        onCopyTranscript()
                    },
                    leadingIcon = {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    }
                )
                if (isFailed) {
                    DropdownMenuItem(
                        text = { Text("Retry Render", color = Accent, fontSize = 13.sp) },
                        onClick = {
                            showMenu = false
                            onRetry()
                        },
                        leadingIcon = {
                            Icon(Icons.Default.Refresh, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        }
                    )
                }
                DropdownMenuItem(
                    text = { Text("Delete", color = TextSecondary, fontSize = 13.sp) },
                    onClick = {
                        showMenu = false
                        onDelete()
                    },
                    leadingIcon = {
                        Icon(Icons.Default.Delete, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                    }
                )
            }
        }
    }
}
