package com.example.ui.screens

import android.graphics.Bitmap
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ClipStatus
import com.example.domain.model.Job
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.wizardSteps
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
    val queueJobs by viewModel.queueJobs.collectAsState()
    val storageSummary by viewModel.storageSummary.collectAsState()
    val errorEntries by AppErrorReporter.entries.collectAsState()
    val pendingDelete by viewModel.pendingMediaDelete.collectAsState()

    var projectForRename by remember { mutableStateOf<Job?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var projectForDelete by remember { mutableStateOf<Job?>(null) }
    var alsoDeleteExportsChecked by remember { mutableStateOf(false) }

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

    val activeQueueCount = queueJobs.count {
        it.status == QueueJobStatus.QUEUED ||
            it.status == QueueJobStatus.PREPARING ||
            it.status == QueueJobStatus.RENDERING ||
            it.status == QueueJobStatus.READY_TO_REVIEW
    }
    val mbText = String.format(Locale.US, "%.1f", storageSummary.totalBytes / (1024f * 1024f))

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .testTag("home_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // TITLE HEADER & STORAGE SUMMARY
        item {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Clip Farm",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("home_title")
                )
                Text(
                    text = "Clip Farm videos: ${storageSummary.fileCount} files, $mbText MB",
                    fontSize = 13.sp,
                    color = TextSecondary,
                    modifier = Modifier.testTag("home_storage_summary")
                )
            }
        }

        // PRIMARY "NEW VIDEO" BUTTON
        item {
            Button(
                onClick = { viewModel.startNewVideoFromHome() },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("home_new_video_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "New video",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // "CONTINUE" CARD FOR MOST RECENT UNFINISHED JOB
        unfinishedJob?.let { job ->
            item {
                val stageLabel = when {
                    job.inReviewStage -> "Result"
                    job.inStudioStage -> "Studio"
                    else -> {
                        val stepTitle = wizardSteps.find { it.id == job.currentStepId }?.title ?: "Editor"
                        "Wizard • $stepTitle"
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.5.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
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
                            text = "$stageLabel • ${job.clips.size} clip${if (job.clips.size == 1) "" else "s"}",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = "Continue project",
                            tint = OnAccent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }

        // NAVIGATION ROWS: QUEUE, MY EXPORTS, SETTINGS AND DIAGNOSTICS
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp)),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                HomeActionRow(
                    icon = Icons.Default.Queue,
                    title = "Queue",
                    subtitle = if (activeQueueCount > 0) "$activeQueueCount active" else "Background renders",
                    badgeCount = activeQueueCount,
                    badgeColor = Accent,
                    onClick = { viewModel.openQueueScreen() },
                    modifier = Modifier.testTag("home_queue_row")
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerColor))
                HomeActionRow(
                    icon = Icons.Default.VideoLibrary,
                    title = "My exports",
                    subtitle = "${storageSummary.fileCount} saved video${if (storageSummary.fileCount == 1) "" else "s"} • $mbText MB",
                    badgeCount = 0,
                    badgeColor = Accent,
                    onClick = { viewModel.openMyExports() },
                    modifier = Modifier.testTag("home_my_exports_row")
                )
                Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(DividerColor))
                val errorCount = errorEntries.size
                HomeActionRow(
                    icon = Icons.Default.BugReport,
                    title = "Settings and Diagnostics",
                    subtitle = if (errorCount > 0) "$errorCount logged event${if (errorCount == 1) "" else "s"}" else "Logs and error history",
                    badgeCount = errorCount,
                    badgeColor = if (errorEntries.any { it.severity == com.example.util.AppErrorSeverity.ERROR }) ErrorRed else Raised,
                    onClick = { viewModel.openSettingsDiagnostics() },
                    modifier = Modifier.testTag("home_settings_diagnostics_row")
                )
            }
        }

        // RECENT PROJECTS HEADER
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent projects",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "${recentProjects.size}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextSecondary
                )
            }
        }

        if (recentProjects.isEmpty()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.FolderSpecial,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(30.dp)
                    )
                    Text(
                        text = "No recent projects yet",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Tap New video above to pick a recording and start clipping.",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }
        } else {
            items(recentProjects, key = { it.id }) { project ->
                RecentProjectRow(
                    project = project,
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
                        projectForDelete = project
                        alsoDeleteExportsChecked = false
                    }
                )
            }
        }
    }

    // RENAME PROJECT DIALOG
    projectForRename?.let { target ->
        AlertDialog(
            onDismissRequest = { projectForRename = null },
            title = {
                Text("Rename project", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        cursorColor = Accent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("rename_project_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (renameInput.isNotBlank()) {
                            viewModel.renameProject(target.id, renameInput)
                        }
                        projectForRename = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Save", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { projectForRename = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    // DELETE PROJECT DIALOG (WITH CHECKBOX "Also delete its exported videos")
    projectForDelete?.let { target ->
        val hasExportedOutputs = target.clips.any { c -> c.outputs.any { !it.fileDeleted } }
        AlertDialog(
            onDismissRequest = { projectForDelete = null },
            title = {
                Text("Delete project?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Remove \"${target.name.ifBlank { target.sourceName }}\" from recent projects?",
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                    if (hasExportedOutputs) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Raised)
                                .clickable { alsoDeleteExportsChecked = !alsoDeleteExportsChecked }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                                .testTag("delete_project_also_exports_row"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = alsoDeleteExportsChecked,
                                onCheckedChange = { alsoDeleteExportsChecked = it },
                                colors = CheckboxDefaults.colors(checkedColor = Accent, checkmarkColor = OnAccent)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Also delete its exported videos",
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
                        viewModel.deleteProject(target.id, alsoDeleteExportsChecked)
                        projectForDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = TextPrimary),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("confirm_delete_project_button")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { projectForDelete = null },
                    modifier = Modifier.height(48.dp)
                ) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }
}

@Composable
private fun HomeActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    badgeCount: Int,
    badgeColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Raised),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = Accent,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = TextSecondary
            )
        }
        if (badgeCount > 0) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(badgeColor)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$badgeCount",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (badgeColor == Accent) OnAccent else TextPrimary
                )
            }
        }
        Icon(
            imageVector = Icons.Default.ChevronRight,
            contentDescription = null,
            tint = TextSecondary,
            modifier = Modifier.size(18.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecentProjectRow(
    project: Job,
    getFrameAt: suspend (String, Long) -> Bitmap?,
    onResume: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    var showMenu by remember { mutableStateOf(false) }

    val (statusLabel, statusTint) = remember(project) {
        when {
            project.clips.any { it.status == ClipStatus.FAILED } -> "Failed" to ErrorRed
            project.inReviewStage -> "Result" to Accent
            project.inStudioStage -> "Studio" to Accent
            project.clips.any { it.outdated } -> "Out of date" to Amber
            else -> {
                val step = wizardSteps.find { it.id == project.currentStepId }?.title ?: "Draft"
                step to TextSecondary
            }
        }
    }
    val dateFormatted = remember(project.lastEditedAt) {
        SimpleDateFormat("MMM d, HH:mm", Locale.US).format(Date(project.lastEditedAt))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onResume,
                onLongClick = { showMenu = true }
            )
            .padding(12.dp)
            .testTag("recent_project_card_${project.id}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ProjectThumbnailBox(
                sourceUri = project.sourceUri,
                timeMs = project.clips.firstOrNull()?.startMs ?: 1000L,
                getFrameAt = getFrameAt
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = project.name.ifBlank { project.sourceName.substringBeforeLast(".") },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Raised)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = statusLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusTint
                        )
                    }
                    Text(
                        text = "${project.clips.size} clip${if (project.clips.size == 1) "" else "s"} • $dateFormatted",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { showMenu = true },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("recent_project_menu_${project.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Project options",
                        tint = TextSecondary
                    )
                }
                DropdownMenu(
                    expanded = showMenu,
                    onDismissRequest = { showMenu = false },
                    modifier = Modifier.background(Raised)
                ) {
                    DropdownMenuItem(
                        text = { Text("Rename", color = TextPrimary, fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Accent) },
                        onClick = {
                            showMenu = false
                            onRename()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Duplicate", color = TextPrimary, fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent) },
                        onClick = {
                            showMenu = false
                            onDuplicate()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete project", color = ErrorRed, fontSize = 13.sp) },
                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = ErrorRed) },
                        onClick = {
                            showMenu = false
                            onDelete()
                        }
                    )
                }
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
    val bmp by produceState<Bitmap?>(initialValue = null, key1 = sourceUri, key2 = timeMs) {
        value = if (sourceUri.isNotBlank()) getFrameAt(sourceUri, timeMs) else null
    }
    Box(
        modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Raised),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = null,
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
