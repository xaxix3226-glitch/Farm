package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.ClipPhase
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.QueuedJob
import com.example.ui.MainViewModel
import com.example.ui.components.JobStepIconsStrip
import com.example.ui.components.RenameJobDialog
import com.example.ui.components.RunSettingsSheet
import com.example.ui.components.SaveRecipeDialog
import com.example.ui.components.VideoSourcePickerSheet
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
import com.example.util.NetworkStatus

@Composable
fun QueueScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val jobs by viewModel.queueJobs.collectAsState()
    val queueSettings by viewModel.queueSettings.collectAsState()
    val showRunSettings by viewModel.isRunSettingsSheetOpen.collectAsState()
    val deviceVideos by viewModel.deviceVideos.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()

    var confirmCancelJob by remember { mutableStateOf<QueuedJob?>(null) }
    var renameTargetJob by remember { mutableStateOf<QueuedJob?>(null) }
    var saveRecipeTargetJob by remember { mutableStateOf<QueuedJob?>(null) }
    var duplicateTargetJob by remember { mutableStateOf<QueuedJob?>(null) }
    var relinkTargetJob by remember { mutableStateOf<QueuedJob?>(null) }

    val hasActiveOrQueued = jobs.any {
        it.status == QueueJobStatus.QUEUED || it.status == QueueJobStatus.PREPARING || it.status == QueueJobStatus.RENDERING
    }
    val hasPaused = jobs.any { it.status == QueueJobStatus.PAUSED }
    val etaMs = remember(jobs) { viewModel.queueRepository.estimateRemainingMs(jobs) }

    BackHandler {
        viewModel.closeQueueScreen()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(16.dp)
            .testTag("queue_screen")
    ) {
        // TOP HEADER
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { viewModel.closeQueueScreen() },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Surface)
                        .testTag("queue_back_button")
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Jobs Queue",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        val (netIcon, netTint) = when (networkStatus) {
                            NetworkStatus.ONLINE_CELLULAR -> Icons.Default.SignalCellularAlt to Accent
                            NetworkStatus.ONLINE_WIFI -> Icons.Default.Wifi to Accent
                            NetworkStatus.ONLINE_OTHER -> Icons.Default.Cloud to Accent
                            NetworkStatus.OFFLINE -> Icons.Default.CloudOff to Amber
                        }
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Raised)
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                                .testTag("queue_network_status_pill"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                netIcon,
                                contentDescription = "Network status: ${networkStatus.label}",
                                tint = netTint,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(networkStatus.label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = netTint)
                        }
                    }
                    Text(
                        text = formatQueueEta(etaMs, jobs.size, queueSettings.runWhen.label),
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            IconButton(
                onClick = { viewModel.openRunSettings() },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .testTag("queue_run_settings_button")
            ) {
                Icon(Icons.Default.Tune, contentDescription = "Run settings", tint = Accent)
            }
        }

        Spacer(Modifier.height(12.dp))

        // GLOBAL START / PAUSE ALL + RUN SETTINGS ROW
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = { viewModel.startOrPauseQueue() },
                enabled = hasActiveOrQueued || hasPaused,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (hasActiveOrQueued) Raised else Accent,
                    contentColor = if (hasActiveOrQueued) TextPrimary else OnAccent
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("queue_start_pause_all_button")
            ) {
                Icon(
                    imageVector = if (hasActiveOrQueued) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (hasActiveOrQueued) "Pause All" else "Start Queue",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = { viewModel.openRunSettings() },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text("Run settings", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            }
        }

        Spacer(Modifier.height(12.dp))

        if (jobs.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No jobs in queue", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Text(
                        text = "Pick a video, add clips, and choose Work it out & review or Add to queue on the Output step.",
                        fontSize = 13.sp,
                        color = TextSecondary,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("queue_jobs_list"),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(jobs, key = { _, j -> j.id }) { index, queuedJob ->
                    var dragOffsetY by remember(queuedJob.id) { mutableFloatStateOf(0f) }

                    QueueJobCard(
                        queuedJob = queuedJob,
                        index = index,
                        totalJobs = jobs.size,
                        getThumbnail = { uri, timeMs ->
                            viewModel.thumbnailRepository.getFrameAt(uri, timeMs, 240, 240)
                        },
                        onTapCard = { viewModel.openJobScreen(queuedJob.id) },
                        onMoveUp = { if (index > 0) viewModel.reorderQueueJobs(index, index - 1) },
                        onMoveDown = { if (index < jobs.lastIndex) viewModel.reorderQueueJobs(index, index + 1) },
                        onTogglePause = { viewModel.pauseOrResumeJob(queuedJob.id) },
                        onRenameRequest = { renameTargetJob = queuedJob },
                        onDuplicateRequest = { duplicateTargetJob = queuedJob },
                        onSaveRecipeRequest = { saveRecipeTargetJob = queuedJob },
                        onRelinkRequest = { relinkTargetJob = queuedJob },
                        onCancelRequest = { confirmCancelJob = queuedJob },
                        onRetryFailed = { viewModel.retryFailedQueueJob(queuedJob.id) },
                        onReRenderOutdated = { viewModel.reRenderOutdatedQueuedClips(queuedJob.id) },
                        onRemove = { viewModel.removeQueueJob(queuedJob.id) },
                        onOpenStudioOrReview = { viewModel.openQueuedJobInStudioOrReview(queuedJob) },
                        dragModifier = Modifier.pointerInput(index, jobs.size) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragOffsetY = 0f },
                                onDragEnd = { dragOffsetY = 0f },
                                onDragCancel = { dragOffsetY = 0f },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragOffsetY += dragAmount.y
                                    if (dragOffsetY > 110f && index < jobs.lastIndex) {
                                        viewModel.reorderQueueJobs(index, index + 1)
                                        dragOffsetY = 0f
                                    } else if (dragOffsetY < -110f && index > 0) {
                                        viewModel.reorderQueueJobs(index, index - 1)
                                        dragOffsetY = 0f
                                    }
                                }
                            )
                        }
                    )
                }
            }
        }
    }

    if (showRunSettings) {
        RunSettingsSheet(
            settings = queueSettings,
            onUpdate = { viewModel.updateQueueSettings(it) },
            onDismiss = { viewModel.closeRunSettings() }
        )
    }

    confirmCancelJob?.let { target ->
        AlertDialog(
            onDismissRequest = { confirmCancelJob = null },
            title = { Text("Cancel Job?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Cancel \"${target.name}\"? Partial temporary files will be removed.",
                    color = TextSecondary,
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.cancelQueueJob(target.id)
                        confirmCancelJob = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("confirm_cancel_job_button")
                ) {
                    Text("Cancel Job", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancelJob = null }) {
                    Text("Keep", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
    }

    renameTargetJob?.let { target ->
        RenameJobDialog(
            initialName = target.name,
            onConfirm = { newName ->
                viewModel.renameQueuedJob(target.id, newName)
                renameTargetJob = null
            },
            onDismiss = { renameTargetJob = null }
        )
    }

    saveRecipeTargetJob?.let { target ->
        SaveRecipeDialog(
            initialName = "${target.name} Recipe",
            onConfirm = { recipeName ->
                viewModel.saveQueuedJobAsRecipe(target.id, recipeName)
                saveRecipeTargetJob = null
            },
            onDismiss = { saveRecipeTargetJob = null }
        )
    }

    duplicateTargetJob?.let { target ->
        VideoSourcePickerSheet(
            title = "Duplicate \"${target.name}\"",
            subtitle = "Pick a new source video. All layout, caption, zoom & output settings will be copied.",
            videos = deviceVideos,
            onPickSystemUri = { uri ->
                viewModel.duplicateQueuedJobWithUri(target.id, uri)
                duplicateTargetJob = null
            },
            onSelectDeviceVideo = { video ->
                viewModel.duplicateQueuedJobWithVideo(target.id, video)
                duplicateTargetJob = null
            },
            onDismiss = { duplicateTargetJob = null }
        )
    }

    relinkTargetJob?.let { target ->
        VideoSourcePickerSheet(
            title = "Relink Source Video",
            subtitle = "Pick the moved file for \"${target.name}\". Clip timings & settings stay intact.",
            videos = deviceVideos,
            onPickSystemUri = { uri ->
                viewModel.relinkQueuedJobWithUri(target.id, uri)
                relinkTargetJob = null
            },
            onSelectDeviceVideo = { video ->
                viewModel.relinkQueuedJobWithVideo(target.id, video)
                relinkTargetJob = null
            },
            onDismiss = { relinkTargetJob = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QueueJobCard(
    queuedJob: QueuedJob,
    index: Int,
    totalJobs: Int,
    getThumbnail: suspend (String, Long) -> Bitmap?,
    onTapCard: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onTogglePause: () -> Unit,
    onRenameRequest: () -> Unit,
    onDuplicateRequest: () -> Unit,
    onSaveRecipeRequest: () -> Unit,
    onRelinkRequest: () -> Unit,
    onCancelRequest: () -> Unit,
    onRetryFailed: () -> Unit,
    onReRenderOutdated: () -> Unit,
    onRemove: () -> Unit,
    onOpenStudioOrReview: () -> Unit,
    dragModifier: Modifier
) {
    val thumbBitmap by produceState<Bitmap?>(initialValue = null, key1 = queuedJob.id, key2 = queuedJob.sourceUri) {
        val firstClip = queuedJob.clips.firstOrNull()
        val timeMs = if (firstClip != null) firstClip.startMs + (firstClip.endMs - firstClip.startMs) / 2 else 1000L
        value = getThumbnail(queuedJob.sourceUri, timeMs)
    }

    val stepStates = remember(queuedJob) {
        JobDependencyMap.computeJobStepStates(queuedJob)
    }
    val overallPct = remember(queuedJob) {
        JobDependencyMap.computeOverallJobProgressPercent(queuedJob)
    }
    val hasOutdated = queuedJob.clips.any { it.outdated } || queuedJob.outdatedSteps.isNotEmpty()

    var showContextMenu by remember { mutableStateOf(false) }

    val statusColor = when {
        queuedJob.sourceMissing || queuedJob.status == QueueJobStatus.FAILED -> ErrorRed
        hasOutdated -> Amber
        queuedJob.status == QueueJobStatus.READY_TO_REVIEW || queuedJob.status == QueueJobStatus.DONE -> Accent
        queuedJob.status == QueueJobStatus.PREPARING || queuedJob.status == QueueJobStatus.RENDERING -> Accent
        else -> TextSecondary
    }

    val canOpen = queuedJob.status == QueueJobStatus.READY_TO_REVIEW || queuedJob.status == QueueJobStatus.DONE
    val canPause = queuedJob.status in setOf(QueueJobStatus.QUEUED, QueueJobStatus.PREPARING, QueueJobStatus.RENDERING, QueueJobStatus.PAUSED)
    val canCancel = queuedJob.status != QueueJobStatus.DONE && queuedJob.status != QueueJobStatus.FAILED
    val hasFailedClips = queuedJob.status == QueueJobStatus.FAILED || queuedJob.clipProgress.any { it.phase == ClipPhase.FAILED }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, if (hasOutdated) Amber.copy(alpha = 0.55f) else DividerColor, RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onTapCard,
                onLongClick = { showContextMenu = true }
            )
            .padding(14.dp)
            .testTag("queue_job_card_${queuedJob.id}"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // TOP HEADER: Thumbnail + Name + Status Chip + Menu + Drag Reorder
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised),
                contentAlignment = Alignment.Center
            ) {
                if (thumbBitmap != null) {
                    Image(
                        bitmap = thumbBitmap!!.asImageBitmap(),
                        contentDescription = queuedJob.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = queuedJob.name.take(2).uppercase(),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextSecondary
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = queuedJob.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${queuedJob.clips.size} clip${if (queuedJob.clips.size == 1) "" else "s"} • $overallPct% • ${
                        if (queuedJob.mode == QueueMode.REVIEW_FIRST) "Review first" else "Auto-export"
                    }",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Raised)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = queuedJob.status.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = statusColor
                        )
                    }
                    if (hasOutdated) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Amber.copy(alpha = 0.16f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Out of date",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Amber
                            )
                        }
                    }
                }
            }

            // Reorder + Context Menu
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = "Drag to reorder",
                    tint = TextSecondary,
                    modifier = dragModifier.padding(4.dp).size(20.dp)
                )
                if (totalJobs > 1) {
                    Column {
                        IconButton(onClick = onMoveUp, enabled = index > 0, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Move Up", tint = if (index > 0) TextPrimary else Raised, modifier = Modifier.size(15.dp))
                        }
                        IconButton(onClick = onMoveDown, enabled = index < totalJobs - 1, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.ArrowDownward, contentDescription = "Move Down", tint = if (index < totalJobs - 1) TextPrimary else Raised, modifier = Modifier.size(15.dp))
                        }
                    }
                }
                Box {
                    IconButton(
                        onClick = { showContextMenu = true },
                        modifier = Modifier.size(38.dp).testTag("queue_job_menu_${queuedJob.id}")
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Job actions", tint = TextPrimary)
                    }
                    DropdownMenu(
                        expanded = showContextMenu,
                        onDismissRequest = { showContextMenu = false },
                        modifier = Modifier.background(Raised)
                    ) {
                        DropdownMenuItem(
                            text = { Text("Rename", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = Accent) },
                            onClick = {
                                showContextMenu = false
                                onRenameRequest()
                            },
                            modifier = Modifier.testTag("queue_menu_rename_${queuedJob.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("Duplicate (new source)", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Accent) },
                            onClick = {
                                showContextMenu = false
                                onDuplicateRequest()
                            },
                            modifier = Modifier.testTag("queue_menu_duplicate_${queuedJob.id}")
                        )
                        DropdownMenuItem(
                            text = { Text("Save settings as recipe", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = Accent) },
                            onClick = {
                                showContextMenu = false
                                onSaveRecipeRequest()
                            },
                            modifier = Modifier.testTag("queue_menu_save_recipe_${queuedJob.id}")
                        )
                        if (canCancel) {
                            DropdownMenuItem(
                                text = { Text("Cancel job", color = ErrorRed) },
                                leadingIcon = { Icon(Icons.Default.Cancel, contentDescription = null, tint = ErrorRed) },
                                onClick = {
                                    showContextMenu = false
                                    onCancelRequest()
                                },
                                modifier = Modifier.testTag("queue_menu_cancel_${queuedJob.id}")
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Remove", color = TextSecondary) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = TextSecondary) },
                            onClick = {
                                showContextMenu = false
                                onRemove()
                            },
                            modifier = Modifier.testTag("queue_menu_remove_${queuedJob.id}")
                        )
                    }
                }
            }
        }

        // OVERALL PROGRESS BAR
        if (queuedJob.status == QueueJobStatus.PREPARING || queuedJob.status == QueueJobStatus.RENDERING) {
            LinearProgressIndicator(
                progress = { (overallPct / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp)),
                color = Accent,
                trackColor = Raised
            )
        }

        // ROW OF SIX STEP ICONS (Source, Clips, Captions, Layout, Zoom, Output)
        JobStepIconsStrip(stepStates = stepStates, jobId = queuedJob.id)

        // MISSING SOURCE / THERMAL / STORAGE / ERROR BANNER
        if (queuedJob.sourceMissing) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(ErrorRed.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.LinkOff, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                Text(
                    text = queuedJob.error ?: "Source video missing",
                    fontSize = 12.sp,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = onRelinkRequest,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(34.dp).testTag("queue_relink_${queuedJob.id}")
                ) {
                    Text("Relink", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        } else if (!queuedJob.error.isNullOrBlank()) {
            val isFailed = queuedJob.status == QueueJobStatus.FAILED
            val bannerTint = if (isFailed) ErrorRed else Amber
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(bannerTint.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Default.WarningAmber, contentDescription = null, tint = bannerTint, modifier = Modifier.size(15.dp))
                Text(
                    text = if (isFailed) "FAILED: ${queuedJob.error}" else queuedJob.error,
                    fontSize = 12.sp,
                    color = TextPrimary
                )
            }
        }

        // PER-CLIP PHASE & PROGRESS
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            queuedJob.clipProgress.forEach { cp ->
                val clipObj = queuedJob.clips.find { it.id == cp.clipId }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Ground)
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = cp.title,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val phaseText = when {
                            clipObj?.outdated == true -> "Out of date"
                            cp.phase == ClipPhase.TRANSCRIBING || cp.phase == ClipPhase.PLANNING || cp.phase == ClipPhase.RENDERING ->
                                "${cp.phase.label} ${cp.progressPct}%"
                            else -> cp.phase.label
                        }
                        Text(
                            text = phaseText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = when {
                                clipObj?.outdated == true -> Amber
                                cp.phase == ClipPhase.DONE -> Accent
                                cp.phase == ClipPhase.FAILED -> ErrorRed
                                cp.phase == ClipPhase.TRANSCRIBING || cp.phase == ClipPhase.PLANNING || cp.phase == ClipPhase.RENDERING -> Accent
                                else -> TextSecondary
                            }
                        )
                    }

                    if (cp.phase in setOf(ClipPhase.TRANSCRIBING, ClipPhase.PLANNING, ClipPhase.RENDERING)) {
                        LinearProgressIndicator(
                            progress = { (cp.progressPct / 100f).coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = Accent,
                            trackColor = Raised
                        )
                    }
                    if (!cp.failureReason.isNullOrBlank()) {
                        Text(text = cp.failureReason, fontSize = 11.sp, color = ErrorRed)
                    }
                }
            }
        }

        // ACTION BUTTONS ROW
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasOutdated) {
                Button(
                    onClick = onReRenderOutdated,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("queue_rerender_outdated_${queuedJob.id}")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Re-render outdated", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            } else if (canOpen) {
                Button(
                    onClick = onOpenStudioOrReview,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("queue_open_job_${queuedJob.id}")
                ) {
                    Icon(
                        imageVector = if (queuedJob.status == QueueJobStatus.READY_TO_REVIEW) Icons.Default.OpenInNew else Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (queuedJob.status == QueueJobStatus.READY_TO_REVIEW) "Edit and export" else "View result",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (canPause) {
                OutlinedButton(
                    onClick = onTogglePause,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(
                        imageVector = if (queuedJob.status == QueueJobStatus.PAUSED) Icons.Default.PlayArrow else Icons.Default.Pause,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (queuedJob.status == QueueJobStatus.PAUSED) "Resume" else "Pause",
                        fontSize = 12.sp,
                        color = TextPrimary
                    )
                }

                IconButton(onClick = onCancelRequest, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Cancel, contentDescription = "Cancel", tint = ErrorRed)
                }
            }

            if (hasFailedClips && !queuedJob.sourceMissing) {
                OutlinedButton(
                    onClick = onRetryFailed,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp)
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Retry failed", fontSize = 12.sp, color = Accent)
                }
            }

            if (!canPause || queuedJob.status == QueueJobStatus.PAUSED || queuedJob.status == QueueJobStatus.DONE || queuedJob.status == QueueJobStatus.FAILED || queuedJob.status == QueueJobStatus.READY_TO_REVIEW || queuedJob.status == QueueJobStatus.DRAFT) {
                IconButton(onClick = onRemove, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove", tint = TextSecondary)
                }
            }
        }
    }
}

private fun formatQueueEta(etaMs: Long, totalJobs: Int, constraintLabel: String): String {
    if (totalJobs == 0) return "Rule: $constraintLabel"
    if (etaMs <= 0L) return "$totalJobs job${if (totalJobs == 1) "" else "s"} • Rule: $constraintLabel"
    val totalSec = (etaMs / 1000L).coerceAtLeast(1L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val etaStr = if (mins > 0L) "~${mins}m ${secs}s left" else "~${secs}s left"
    return "$etaStr • $constraintLabel"
}
