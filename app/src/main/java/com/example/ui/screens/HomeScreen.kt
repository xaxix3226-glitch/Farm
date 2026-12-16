package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.example.data.repository.ExportedVideoItem
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.model.ProjectMode
import com.example.domain.model.stepsForMode
import com.example.export.ExportQueueItem
import com.example.export.QueueItemStatus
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
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val unfinishedJob by viewModel.unfinishedJob.collectAsState()
    val recentProjects by viewModel.recentProjects.collectAsState()
    val storageSummary by viewModel.storageSummary.collectAsState()
    val queueItems by viewModel.queueItems.collectAsState()
    val exportedVideos by viewModel.exportedVideos.collectAsState()
    val homeConfirmationMessage by viewModel.homeConfirmationMessage.collectAsState()
    val notificationPermissionNotice by viewModel.notificationPermissionNotice.collectAsState()
    val showBatteryOptimizationPrompt by viewModel.showBatteryOptimizationPrompt.collectAsState()
    val errorEntries by AppErrorReporter.entries.collectAsState()
    val pendingDelete by viewModel.pendingMediaDelete.collectAsState()
    val findClipsRecord by viewModel.findClipsJobRecord.collectAsState()
    val transcribingProjectIds by viewModel.transcribingProjectIds.collectAsState()
    val developerMode by viewModel.developerMode.collectAsState()

    var projectForRename by remember { mutableStateOf<Job?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var projectForDelete by remember { mutableStateOf<Job?>(null) }
    var alsoDeleteExportsChecked by remember { mutableStateOf(false) }
    var playingExportDialogItem by remember { mutableStateOf<Pair<ExportQueueItem, ExportedVideoItem>?>(null) }
    var showHomeNotificationRationale by remember { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onNotificationPermissionResult(granted)
        viewModel.startAllDeferredExports()
    }

    fun triggerStartAll() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            showHomeNotificationRationale = true
        } else {
            viewModel.startAllDeferredExports()
        }
    }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val ok = result.resultCode == android.app.Activity.RESULT_OK
        viewModel.onMediaDeletePermissionResult(ok)
    }

    LaunchedEffect(pendingDelete) {
        val req = pendingDelete ?: return@LaunchedEffect
        try {
            deletePermissionLauncher.launch(
                IntentSenderRequest.Builder(req.intentSender).build()
            )
        } catch (e: Exception) {
            AppErrorReporter.report(
                source = "HomeScreen",
                throwable = e,
                userMessage = "Could not open system delete confirmation: ${e.localizedMessage}"
            )
            viewModel.onMediaDeletePermissionResult(false)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshMyExportsAndStorage()
    }

    val mbText = String.format(Locale.US, "%.1f", storageSummary.totalBytes / (1024f * 1024f))
    val activeQueueCount = queueItems.count {
        it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("home_screen")
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_lazy_list"),
            contentPadding = PaddingValues(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // TITLE HEADER + SMALL DIAGNOSTICS BUTTON TOP RIGHT
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Clip Farm",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.testTag("home_title")
                        )
                        Text(
                            text = "${storageSummary.fileCount} export${if (storageSummary.fileCount == 1) "" else "s"} · $mbText MB",
                            fontSize = 13.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("home_storage_summary")
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (developerMode) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Surface)
                                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                                    .clickable { viewModel.openSettingsDiagnostics() }
                                    .testTag("home_diagnostics_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = "Diagnostics",
                                    tint = if (errorEntries.isNotEmpty()) ErrorRed else TextSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Surface)
                                .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                                .clickable { viewModel.openSettings() }
                                .testTag("home_settings_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = "Settings",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // PRIMARY CARD: FIND CLIPS WITH AI
            item {
                val isFindingRunning = findClipsRecord.status == com.example.domain.findclips.FindClipsJobStatus.RUNNING
                val isFindingReady = findClipsRecord.status == com.example.domain.findclips.FindClipsJobStatus.COMPLETED &&
                    findClipsRecord.candidates.isNotEmpty()
                val isFindingFailed = findClipsRecord.status == com.example.domain.findclips.FindClipsJobStatus.FAILED
                val exportedMomentsCount = findClipsRecord.candidates.count {
                    it.momentStatus == com.example.domain.findclips.FoundMomentStatus.EXPORTED
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.5.dp, if (isFindingFailed) ErrorRed else Accent, RoundedCornerShape(16.dp))
                        .clickable { viewModel.openFindClipsFromHome() }
                        .padding(16.dp)
                        .testTag("home_find_clips_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isFindingFailed) ErrorRed else Accent)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = when {
                                    isFindingReady -> "READY"
                                    isFindingFailed -> "ERROR"
                                    else -> "NEW"
                                },
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (isFindingFailed) TextPrimary else OnAccent,
                                letterSpacing = 0.6.sp
                            )
                        }
                        when {
                            isFindingRunning -> {
                                Text(
                                    text = "Running · ${findClipsRecord.overallProgressPercent}%",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Accent,
                                    modifier = Modifier.testTag("home_find_clips_running_badge")
                                )
                            }
                            isFindingReady -> {
                                val foundCount = findClipsRecord.candidates.size
                                val badgeText = if (exportedMomentsCount > 0) {
                                    "$foundCount moment${if (foundCount == 1) "" else "s"} · $exportedMomentsCount exported"
                                } else {
                                    "$foundCount moment${if (foundCount == 1) "" else "s"} found"
                                }
                                Text(
                                    text = badgeText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Accent,
                                    modifier = Modifier.testTag("home_find_clips_ready_badge")
                                )
                            }
                            isFindingFailed -> {
                                Text(
                                    text = "Needs attention",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = ErrorRed,
                                    modifier = Modifier.testTag("home_find_clips_error_badge")
                                )
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isFindingReady) {
                                "${findClipsRecord.candidates.size} moment${if (findClipsRecord.candidates.size == 1) "" else "s"} found"
                            } else {
                                "Find Clips with AI"
                            },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = when {
                                isFindingReady -> "${findClipsRecord.videoName.ifBlank { "Selected video" }} · Ready to review or cut"
                                isFindingFailed -> findClipsRecord.errorMessage?.takeIf { it.isNotBlank() }
                                    ?: "Gemini did not answer. Tap to retry."
                                else -> "Drop in a long video. Gemini finds the best moments for you."
                            },
                            fontSize = 13.sp,
                            color = if (isFindingFailed) ErrorRed else TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = { viewModel.openFindClipsFromHome() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("home_find_clips_button")
                    ) {
                        Text(
                            text = when {
                                isFindingRunning -> "View progress"
                                isFindingReady -> "View clips"
                                isFindingFailed -> "Review error"
                                else -> "Find clips"
                            },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // SECONDARY ROW: NEW CLIP (EXISTING FLOW) + PODCAST (7-STEP WIDE FLOW)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 76.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .clickable { viewModel.startNewVideoFromHome() }
                            .padding(12.dp)
                            .testTag("home_new_video_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Raised)
                                .border(1.dp, DividerColor, RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "New clip",
                                tint = TextPrimary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "New clip",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Cut it yourself",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .defaultMinSize(minHeight = 76.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { viewModel.startNewPodcastFromHome() }
                            .padding(12.dp)
                            .testTag("home_podcast_button"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Accent.copy(alpha = 0.14f))
                                .border(1.dp, Accent.copy(alpha = 0.35f), RoundedCornerShape(11.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Mic,
                                contentDescription = "Podcast",
                                tint = Accent,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Podcast",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Wide 7-step edit",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // "CONTINUE" CARD FOR MOST RECENT UNFINISHED PROJECT
            unfinishedJob?.let { job ->
                item {
                    val isExported = job.clips.isNotEmpty() &&
                        job.clips.all { it.status == ClipStatus.DONE && !it.outdated && it.outputs.any { o -> !o.fileDeleted } }
                    val stageLabel = if (isExported) {
                        if (job.mode == ProjectMode.PODCAST) "Podcast · Exported" else "Exported"
                    } else {
                        val stepTitle = stepsForMode(job.mode).find { it.id == job.currentStepId }?.titleForMode(job.mode) ?: "Cut"
                        if (job.mode == ProjectMode.PODCAST) "Podcast · $stepTitle" else stepTitle
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.5.dp, Accent, RoundedCornerShape(16.dp))
                            .clickable { viewModel.continueUnfinishedJobFromHome() }
                            .padding(14.dp)
                            .testTag("home_continue_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        ProjectThumbnailBox(
                            sourceUri = job.sourceUri,
                            timeMs = job.clips.firstOrNull()?.startMs ?: 1000L,
                            getFrameAt = { uri, ms ->
                                viewModel.thumbnailRepository.getFrameAt(uri, ms, 240, 160)
                            }
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "Continue",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Accent
                            )
                            Text(
                                text = job.name.ifBlank { job.sourceName.substringBeforeLast(".") },
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$stageLabel · ${job.clips.size} clip${if (job.clips.size == 1) "" else "s"}",
                                fontSize = 12.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(Accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Resume project",
                                tint = OnAccent,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // TWO SIDE-BY-SIDE CARDS: QUEUE & EXPORTS
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .clickable { viewModel.openQueue() }
                            .padding(14.dp)
                            .testTag("home_queue_card"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.HourglassTop,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Queue",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = if (activeQueueCount > 0) {
                                "$activeQueueCount active render${if (activeQueueCount == 1) "" else "s"}"
                            } else if (queueItems.isNotEmpty()) {
                                "${queueItems.size} queued"
                            } else {
                                "Background renders"
                            },
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .clickable { viewModel.openMyExports() }
                            .padding(14.dp)
                            .testTag("home_my_exports_button"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FolderSpecial,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Exports",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        Text(
                            text = "${storageSummary.fileCount} video${if (storageSummary.fileCount == 1) "" else "s"} · $mbText MB",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // CONFIRMATION BANNER ("Added to exports")
            homeConfirmationMessage?.let { msg ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Accent.copy(alpha = 0.14f))
                            .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("home_added_to_exports_banner"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = msg,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                        IconButton(
                            onClick = { viewModel.dismissHomeConfirmation() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss confirmation",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // NOTIFICATION PERMISSION DENIED IN-APP PROGRESS NOTICE
            notificationPermissionNotice?.let { notice ->
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Amber.copy(alpha = 0.14f))
                            .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("home_notification_denied_notice"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = notice,
                            fontSize = 12.sp,
                            color = Amber,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { viewModel.dismissNotificationPermissionNotice() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss notification notice",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // VISIBLE ERRORS CARD (developer mode only)
            if (developerMode && errorEntries.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(ErrorRed.copy(alpha = 0.12f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .clickable { viewModel.openSettingsDiagnostics() }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                            .testTag("home_errors_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "${errorEntries.size} diagnostic error${if (errorEntries.size == 1) "" else "s"}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = ErrorRed
                            )
                            Text(
                                text = errorEntries.first().message,
                                fontSize = 12.sp,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "Inspect",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = ErrorRed
                        )
                    }
                }
            }

            // INLINE WORKMANAGER EXPORTS LIST
            if (queueItems.isNotEmpty()) {
                val hasDeferred = queueItems.any { it.runLater && it.status == QueueItemStatus.QUEUED }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 2.dp)
                            .testTag("home_exports_list_header"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "EXPORTS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 1.sp
                        )
                        if (hasDeferred) {
                            Button(
                                onClick = { triggerStartAll() },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = OnAccent
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("home_start_all_exports_button")
                            ) {
                                Text(
                                    text = "Start all",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                items(queueItems, key = { "export_${it.id}" }) { qItem ->
                    HomeExportQueueRow(
                        item = qItem,
                        onPlay = {
                            val resolved = resolveExportedItem(qItem, exportedVideos)
                            if (resolved != null) {
                                playingExportDialogItem = qItem to resolved
                            } else {
                                Toast.makeText(context, "Exported file could not be opened", Toast.LENGTH_SHORT).show()
                            }
                        },
                        onShare = {
                            shareExportQueueItem(context, qItem, exportedVideos)
                        },
                        onDelete = {
                            viewModel.deleteExportQueueItem(qItem)
                        },
                        onRetry = {
                            viewModel.retryQueueItem(qItem.id)
                        },
                        onCancel = {
                            viewModel.cancelQueueItem(qItem.id)
                        }
                    )
                }
            }

            // RECENT LIST HEADER
            item {
                Text(
                    text = "RECENT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                )
            }

            if (recentProjects.isEmpty()) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "No projects yet",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Tap \"Find clips\", \"New clip\", or \"Podcast\" above to start.",
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }
            } else {
                itemsIndexed(recentProjects, key = { _, p -> p.id }) { index, project ->
                    RecentProjectRow(
                        project = project,
                        isTranscribing = project.id in transcribingProjectIds,
                        getFrameAt = { uri, ms ->
                            viewModel.thumbnailRepository.getFrameAt(uri, ms, 240, 160)
                        },
                        onResume = { viewModel.resumeProjectFromHome(project.id) },
                        onRename = {
                            projectForRename = project
                            renameInput = project.name.ifBlank { project.sourceName.substringBeforeLast(".") }
                        },
                        onDuplicate = {
                            viewModel.duplicateProject(project.id)
                            Toast.makeText(context, "Duplicated project", Toast.LENGTH_SHORT).show()
                        },
                        onDelete = {
                            alsoDeleteExportsChecked = false
                            projectForDelete = project
                        }
                    )
                    if (index < recentProjects.lastIndex) {
                        HorizontalDivider(color = DividerColor, thickness = 1.dp)
                    }
                }
            }
        }
    }

    // RENAME DIALOG
    projectForRename?.let { target ->
        AlertDialog(
            onDismissRequest = { projectForRename = null },
            title = { Text("Rename project", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    label = { Text("Project name") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Raised
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_project_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.renameProject(target.id, renameInput)
                        projectForRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("rename_project_confirm_button")
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectForRename = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    // DELETE DIALOG
    projectForDelete?.let { target ->
        val hasOutputs = target.clips.any { clip -> clip.outputs.any { !it.fileDeleted } }
        AlertDialog(
            onDismissRequest = { projectForDelete = null },
            title = { Text("Delete project?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Remove \"${target.name.ifBlank { target.sourceName }}\" from Recent?",
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                    if (hasOutputs) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { alsoDeleteExportsChecked = !alsoDeleteExportsChecked }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = alsoDeleteExportsChecked,
                                onCheckedChange = { alsoDeleteExportsChecked = it },
                                colors = CheckboxDefaults.colors(checkedColor = ErrorRed)
                            )
                            Text(
                                text = "Also delete exported video files from device",
                                fontSize = 13.sp,
                                color = TextPrimary
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProject(target.id, alsoDeleteExports = alsoDeleteExportsChecked)
                        projectForDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = TextPrimary),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("delete_project_confirm_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { projectForDelete = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    playingExportDialogItem?.let { (queueEntry, mediaItem) ->
        InAppExportPlayerDialog(
            item = mediaItem,
            onDismiss = { playingExportDialogItem = null },
            onDelete = {
                viewModel.deleteExportQueueItem(queueEntry)
                playingExportDialogItem = null
            }
        )
    }

    if (showHomeNotificationRationale) {
        AlertDialog(
            onDismissRequest = {
                showHomeNotificationRationale = false
                viewModel.onNotificationPermissionResult(false)
                viewModel.startAllDeferredExports()
            },
            title = { Text("Allow export notifications?", color = TextPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    text = "Allow notifications so Clip Farm can display live progress and a Cancel button while processing your queue. If skipped, progress stays visible here in the app.",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showHomeNotificationRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.startAllDeferredExports()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("home_notification_allow_button")
                ) {
                    Text("Allow notifications", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showHomeNotificationRationale = false
                        viewModel.onNotificationPermissionResult(false)
                        viewModel.startAllDeferredExports()
                    },
                    modifier = Modifier.testTag("home_notification_skip_button")
                ) {
                    Text("Continue in app", color = TextSecondary)
                }
            },
            containerColor = Surface,
            modifier = Modifier.testTag("home_notification_rationale_dialog")
        )
    }

    if (showBatteryOptimizationPrompt) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissBatteryOptimizationPrompt() },
            title = {
                Text(
                    text = "Keep exports running reliably",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Android battery optimization can stop long video exports when you leave the app. Exempt Clip Farm to keep background renders running.",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.dismissBatteryOptimizationPrompt()
                        runCatching {
                            context.startActivity(com.example.export.BatteryOptimizationHelper.buildRequestExemptionIntent(context))
                        }.onFailure {
                            runCatching {
                                context.startActivity(com.example.export.BatteryOptimizationHelper.buildFallbackSettingsIntent())
                            }.onFailure { e ->
                                AppErrorReporter.report(
                                    source = "HomeScreen.BatteryOptimization",
                                    throwable = e,
                                    userMessage = "Could not open battery optimization settings: ${e.localizedMessage}"
                                )
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("home_battery_opt_allow_button")
                ) {
                    Text("Allow unrestricted", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { viewModel.dismissBatteryOptimizationPrompt() },
                    modifier = Modifier.testTag("home_battery_opt_dismiss_button")
                ) {
                    Text("Not now", color = TextSecondary)
                }
            },
            containerColor = Surface,
            modifier = Modifier.testTag("home_battery_optimization_dialog")
        )
    }
}

@Composable
private fun HomeExportQueueRow(
    item: ExportQueueItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit
) {
    val (stateLabel, stateColor) = when (item.status) {
        QueueItemStatus.QUEUED -> (if (item.runLater) "Waiting (Run later)" else "Waiting") to Amber
        QueueItemStatus.RUNNING -> "Processing ${item.progressPercent}%" to Accent
        QueueItemStatus.DONE -> "Done" to Accent
        QueueItemStatus.FAILED -> "Failed" to ErrorRed
        QueueItemStatus.INTERRUPTED -> "Interrupted" to Amber
        QueueItemStatus.CANCELLED -> "Cancelled" to TextSecondary
    }
    val clipDuration = (item.endMs - item.startMs).coerceAtLeast(0L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .then(if (item.status == QueueItemStatus.DONE) Modifier.clickable(onClick = onPlay) else Modifier)
            .padding(14.dp)
            .testTag("home_export_item_${item.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = item.projectName.ifBlank { item.sourceName.substringBeforeLast(".") },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.clipTitle} · ${TimeUtil.formatMs(clipDuration)}",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(stateColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("home_export_status_${item.id}")
            ) {
                Text(
                    text = stateLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = stateColor
                )
            }
        }

        if (item.status == QueueItemStatus.RUNNING || item.status == QueueItemStatus.QUEUED) {
            LinearProgressIndicator(
                progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
                color = if (item.isCoolingDown) Amber else Accent,
                trackColor = Raised,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .testTag("home_export_progress_${item.id}")
            )
            val detailText = when {
                item.status == QueueItemStatus.RUNNING -> item.phaseMessage
                !item.waitingReason.isNullOrBlank() -> item.waitingReason
                else -> item.phaseMessage
            }
            Text(
                text = detailText,
                fontSize = 12.sp,
                color = if (item.isCoolingDown) Amber else TextSecondary,
                modifier = Modifier.testTag("home_export_stage_${item.id}")
            )
        }

        if (item.status == QueueItemStatus.DONE && !item.savedLocation.isNullOrBlank()) {
            Text(
                text = "Saved to ${item.savedLocation}",
                fontSize = 12.sp,
                color = Accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("home_export_location_${item.id}")
            )
        }

        if ((item.status == QueueItemStatus.FAILED || item.status == QueueItemStatus.INTERRUPTED) && !item.errorMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background((if (item.status == QueueItemStatus.INTERRUPTED) Amber else ErrorRed).copy(alpha = 0.12f))
                    .padding(10.dp)
                    .testTag("home_export_error_${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = "Export status detail",
                    tint = if (item.status == QueueItemStatus.INTERRUPTED) Amber else ErrorRed,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = item.errorMessage,
                    fontSize = 12.sp,
                    color = if (item.status == QueueItemStatus.INTERRUPTED) Amber else ErrorRed,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (item.status) {
                QueueItemStatus.QUEUED, QueueItemStatus.RUNNING -> {
                    HomeExportActionChip(
                        icon = Icons.Default.Close,
                        label = "Cancel",
                        tint = TextPrimary,
                        onClick = onCancel,
                        modifier = Modifier.testTag("home_export_cancel_${item.id}")
                    )
                }
                QueueItemStatus.FAILED, QueueItemStatus.INTERRUPTED, QueueItemStatus.CANCELLED -> {
                    HomeExportActionChip(
                        icon = Icons.Default.Refresh,
                        label = "Retry",
                        tint = Accent,
                        onClick = onRetry,
                        modifier = Modifier.testTag("home_export_retry_${item.id}")
                    )
                    Spacer(Modifier.width(8.dp))
                    HomeExportActionChip(
                        icon = Icons.Default.Delete,
                        label = "Delete",
                        tint = ErrorRed,
                        onClick = onDelete,
                        modifier = Modifier.testTag("home_export_delete_${item.id}")
                    )
                }
                QueueItemStatus.DONE -> {
                    HomeExportActionChip(
                        icon = Icons.Default.PlayArrow,
                        label = "Play",
                        tint = Accent,
                        onClick = onPlay,
                        modifier = Modifier.testTag("home_export_play_${item.id}")
                    )
                    Spacer(Modifier.width(8.dp))
                    HomeExportActionChip(
                        icon = Icons.Default.Share,
                        label = "Share",
                        tint = TextPrimary,
                        onClick = onShare,
                        modifier = Modifier.testTag("home_export_share_${item.id}")
                    )
                    Spacer(Modifier.width(8.dp))
                    HomeExportActionChip(
                        icon = Icons.Default.Delete,
                        label = "Delete",
                        tint = ErrorRed,
                        onClick = onDelete,
                        modifier = Modifier.testTag("home_export_delete_${item.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeExportActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}

private fun resolveExportedItem(
    queueItem: ExportQueueItem,
    deviceExports: List<ExportedVideoItem>
): ExportedVideoItem? {
    val uriStr = queueItem.outputUriString?.takeIf { it.isNotBlank() }
        ?: queueItem.outputFilePath?.takeIf { it.isNotBlank() }?.let { Uri.fromFile(File(it)).toString() }
    if (uriStr != null) {
        deviceExports.find { it.uriString == uriStr }?.let { return it }
        return ExportedVideoItem(
            id = queueItem.createdAt,
            uriString = uriStr,
            displayName = queueItem.outputDisplayName ?: "${queueItem.projectName} - ${queueItem.clipTitle}.mp4",
            durationMs = (queueItem.endMs - queueItem.startMs).coerceAtLeast(0L),
            sizeBytes = queueItem.outputFilePath?.let { File(it).takeIf { f -> f.exists() }?.length() } ?: 0L,
            width = 0,
            height = 0,
            dateAddedSec = queueItem.updatedAt / 1000L
        )
    }
    return null
}

private fun shareExportQueueItem(
    context: android.content.Context,
    item: ExportQueueItem,
    deviceExports: List<ExportedVideoItem>
) {
    val resolved = resolveExportedItem(item, deviceExports)
    if (resolved == null) {
        Toast.makeText(context, "Exported video file not found", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val rawUri = Uri.parse(resolved.uriString)
        val shareUri = if (rawUri.scheme == "file" && rawUri.path != null) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                File(rawUri.path!!)
            )
        } else {
            rawUri
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, shareUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(shareIntent, "Share exported video"))
    } catch (e: Exception) {
        AppErrorReporter.report("HomeScreen.share", e, "Could not share exported video: ${e.localizedMessage}")
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentProjectRow(
    project: Job,
    isTranscribing: Boolean,
    getFrameAt: suspend (String, Long) -> Bitmap?,
    onResume: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    val dateStr = remember(project.lastEditedAt) {
        SimpleDateFormat("MMM d", Locale.US).format(Date(project.lastEditedAt))
    }
    val clipLengthMs = remember(project.clips, project.sourceDurationMs) {
        val active = project.clips.find { it.id == project.activeClipId } ?: project.clips.firstOrNull()
        if (active != null) (active.endMs - active.startMs).coerceAtLeast(0L) else project.sourceDurationMs
    }
    val allExported = project.clips.isNotEmpty() &&
        project.clips.all { it.status == ClipStatus.DONE && !it.outdated && it.outputs.any { o -> !o.fileDeleted } }
    val stepChipLabel = if (allExported) {
        if (project.mode == ProjectMode.PODCAST) "Podcast · Exported" else "Exported"
    } else {
        val stepTitle = stepsForMode(project.mode).find { it.id == project.currentStepId }?.titleForMode(project.mode) ?: "Cut"
        if (project.mode == ProjectMode.PODCAST) "Podcast · $stepTitle" else stepTitle
    }
    val chipColor = if (allExported) Accent else TextSecondary

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onResume,
                onLongClick = { menuExpanded = true }
            )
            .padding(vertical = 10.dp)
            .testTag("project_card_${project.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        ProjectThumbnailBox(
            sourceUri = project.sourceUri,
            timeMs = project.clips.firstOrNull()?.startMs ?: 1000L,
            getFrameAt = getFrameAt
        )

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = project.name.ifBlank { project.sourceName.substringBeforeLast(".") },
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$dateStr · ${TimeUtil.formatMs(clipLengthMs)}",
                fontSize = 12.sp,
                color = TextSecondary
            )
            if (isTranscribing) {
                Text(
                    text = "Transcribing\u2026",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Accent,
                    maxLines = 1,
                    modifier = Modifier.testTag("project_transcribing_${project.id}")
                )
            }
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Surface)
                .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                text = stepChipLabel,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = chipColor
            )
        }

        Box {
            IconButton(
                onClick = { menuExpanded = true },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("project_menu_${project.id}")
            ) {
                Icon(
                    imageVector = Icons.Default.MoreVert,
                    contentDescription = "Project menu",
                    tint = TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                modifier = Modifier.background(Raised)
            ) {
                DropdownMenuItem(
                    text = { Text("Rename", color = TextPrimary, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = TextPrimary) },
                    onClick = {
                        menuExpanded = false
                        onRename()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Duplicate", color = TextPrimary, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = TextPrimary) },
                    onClick = {
                        menuExpanded = false
                        onDuplicate()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Delete", color = ErrorRed, fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = ErrorRed) },
                    onClick = {
                        menuExpanded = false
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun ProjectThumbnailBox(
    sourceUri: String,
    timeMs: Long,
    getFrameAt: suspend (String, Long) -> Bitmap?
) {
    val thumb by produceState<Bitmap?>(initialValue = null, sourceUri, timeMs) {
        if (sourceUri.isNotBlank()) {
            value = getFrameAt(sourceUri, timeMs)
        }
    }
    Box(
        modifier = Modifier
            .size(width = 56.dp, height = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Raised)
            .border(1.dp, DividerColor, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = thumb
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Project thumbnail",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(
                imageVector = Icons.Default.Movie,
                contentDescription = null,
                tint = TextSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}
