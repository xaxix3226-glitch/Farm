package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.job.JobDependencyMap
import com.example.domain.model.ClipPhase
import com.example.domain.model.JobStepType
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueueMode
import com.example.domain.model.StepVisualState
import com.example.ui.MainViewModel
import com.example.ui.components.PauseToEditDialog
import com.example.ui.components.RecipePickerDialog
import com.example.ui.components.RenameJobDialog
import com.example.ui.components.StepVisualStateIndicator
import com.example.ui.components.VideoSourcePickerSheet
import com.example.ui.components.iconForJobStep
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

/**
 * Fixed JOB SCREEN displaying per-step summaries, status icons, editing locks/confirmations,
 * per-job Auto-export / Review-first toggle, recipe switching, and Studio/Review actions.
 */
@Composable
fun JobScreen(
    viewModel: MainViewModel,
    jobId: String,
    modifier: Modifier = Modifier
) {
    val queueJobs by viewModel.queueJobs.collectAsState()
    val savedRecipes by viewModel.savedRecipes.collectAsState()
    val deviceVideos by viewModel.deviceVideos.collectAsState()

    val queuedJob = queueJobs.find { it.id == jobId }
    if (queuedJob == null) {
        viewModel.closeJobScreen()
        return
    }

    var showRenameDialog by remember { mutableStateOf(false) }
    var showRecipePicker by remember { mutableStateOf(false) }
    var showPauseDialog by remember { mutableStateOf(false) }
    var showRelinkSheet by remember { mutableStateOf(false) }

    val stepStates = remember(queuedJob) {
        JobDependencyMap.computeJobStepStates(queuedJob)
    }
    val isProcessing = queuedJob.status == QueueJobStatus.PREPARING || queuedJob.status == QueueJobStatus.RENDERING
    val activeClipTitle = queuedJob.clipProgress.firstOrNull {
        it.phase == ClipPhase.TRANSCRIBING || it.phase == ClipPhase.PLANNING || it.phase == ClipPhase.RENDERING
    }?.title ?: queuedJob.clips.firstOrNull()?.title ?: "clip"

    val outdatedClipCount = queuedJob.clips.count { it.outdated }
    val hasOutdated = outdatedClipCount > 0 || queuedJob.outdatedSteps.isNotEmpty()
    val isPrepared = queuedJob.status == QueueJobStatus.READY_TO_REVIEW ||
        queuedJob.status == QueueJobStatus.DONE ||
        queuedJob.clips.any { it.words.isNotEmpty() || it.planHash != null }
    val hasRenderedOutputs = queuedJob.status == QueueJobStatus.DONE ||
        queuedJob.clips.any { it.outputs.isNotEmpty() }

    BackHandler {
        viewModel.closeJobScreen()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(16.dp)
            .testTag("job_screen")
    ) {
        // TOP HEADER
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(
                onClick = { viewModel.closeJobScreen() },
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .testTag("job_back_button")
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to queue", tint = TextPrimary)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { showRenameDialog = true }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = queuedJob.name,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).testTag("job_title_text")
                    )
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Rename job",
                        tint = TextSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                }
                val progressPct = JobDependencyMap.computeOverallJobProgressPercent(queuedJob)
                Text(
                    text = "${queuedJob.status.label} • ${queuedJob.clips.size} clip${if (queuedJob.clips.size == 1) "" else "s"} • $progressPct%",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Surface)
                    .border(
                        1.dp,
                        when {
                            hasOutdated -> Amber
                            queuedJob.status == QueueJobStatus.FAILED -> ErrorRed
                            queuedJob.status == QueueJobStatus.DONE || queuedJob.status == QueueJobStatus.READY_TO_REVIEW -> Accent
                            else -> DividerColor
                        },
                        RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("job_status_chip")
            ) {
                Text(
                    text = if (hasOutdated) "Out of date" else queuedJob.status.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = when {
                        hasOutdated -> Amber
                        queuedJob.status == QueueJobStatus.FAILED -> ErrorRed
                        queuedJob.status == QueueJobStatus.DONE || queuedJob.status == QueueJobStatus.READY_TO_REVIEW -> Accent
                        else -> TextPrimary
                    }
                )
            }
        }

        Spacer(Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // MISSING SOURCE BANNER + RELINK
            if (queuedJob.sourceMissing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(ErrorRed.copy(alpha = 0.14f))
                        .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("job_source_missing_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.LinkOff, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Source video missing", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text(
                            text = queuedJob.error ?: "The original file was moved or deleted.",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Button(
                        onClick = { showRelinkSheet = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(40.dp).testTag("job_relink_button")
                    ) {
                        Text("Relink", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } else if (!queuedJob.error.isNullOrBlank()) {
                val isFailed = queuedJob.status == QueueJobStatus.FAILED
                val bannerAccent = if (isFailed) ErrorRed else Amber
                // THERMAL / LOW STORAGE / FAILURE BANNER
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bannerAccent.copy(alpha = 0.14f))
                        .border(1.dp, bannerAccent.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("job_error_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = bannerAccent, modifier = Modifier.size(20.dp))
                    Text(
                        text = if (isFailed) "FAILED: ${queuedJob.error}" else queuedJob.error,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    if (isFailed || queuedJob.status == QueueJobStatus.PAUSED) {
                        OutlinedButton(
                            onClick = { viewModel.retryFailedQueueJob(queuedJob.id) },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.height(38.dp)
                        ) {
                            Text("Retry", fontSize = 12.sp, color = Accent, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // LOCK BANNER WHEN PROCESSING
            if (isProcessing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent.copy(alpha = 0.12f))
                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("job_processing_lock_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Processing $activeClipTitle",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Active clip settings are locked while running.",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Button(
                        onClick = { showPauseDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = Raised, contentColor = TextPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(40.dp).testTag("job_pause_to_edit_button")
                    ) {
                        Icon(Icons.Default.Pause, contentDescription = null, tint = Accent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Pause to edit", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                    }
                }
            }

            // OUTDATED BANNER + RE-RENDER OUTDATED BUTTON
            if (hasOutdated && !isProcessing) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Amber.copy(alpha = 0.14f))
                        .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("job_outdated_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Amber, modifier = Modifier.size(20.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        val count = outdatedClipCount.coerceAtLeast(1)
                        Text(
                            text = "$count clip${if (count == 1) "" else "s"} out of date",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Settings changed after processing. Only outdated clips will run.",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Button(
                        onClick = { viewModel.reRenderOutdatedQueuedClips(queuedJob.id) },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.height(42.dp).testTag("job_rerender_outdated_button")
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Re-render outdated", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            // PER-JOB AUTO EXPORT / REVIEW FIRST SWITCH
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (queuedJob.mode == QueueMode.AUTO_EXPORT) "Auto export" else "Review first",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = if (queuedJob.mode == QueueMode.AUTO_EXPORT) {
                            "Prepares, renders & saves automatically"
                        } else {
                            "Prepares captions & zoom, then stops in Studio"
                        },
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = queuedJob.mode == QueueMode.AUTO_EXPORT,
                    onCheckedChange = { autoExport ->
                        if (isProcessing) {
                            showPauseDialog = true
                        } else {
                            viewModel.setQueuedJobMode(
                                queuedJob.id,
                                if (autoExport) QueueMode.AUTO_EXPORT else QueueMode.REVIEW_FIRST
                            )
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("job_mode_switch")
                )
            }

            // 6 VERTICAL STEP ROWS
            JobStepType.entries.forEach { step ->
                val state = stepStates[step] ?: StepVisualState.WAITING
                val summary = JobDependencyMap.computeJobStepSummary(queuedJob, step)
                val isStepOutdated = state == StepVisualState.OUTDATED

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(
                            width = 1.dp,
                            color = if (isStepOutdated) Amber.copy(alpha = 0.6f) else DividerColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable {
                            if (isProcessing) {
                                showPauseDialog = true
                            } else {
                                viewModel.openJobStepEditor(queuedJob.id, step)
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("job_step_row_${step.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Ground),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = iconForJobStep(step),
                            contentDescription = step.label,
                            tint = when {
                                isStepOutdated -> Amber
                                state == StepVisualState.DONE || state == StepVisualState.RUNNING -> Accent
                                else -> TextSecondary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = step.label,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            StepVisualStateIndicator(state = state)
                            if (isStepOutdated) {
                                Text(
                                    text = "Out of date",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Amber
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = summary,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("job_step_summary_${step.name}")
                        )
                    }

                    if (isProcessing) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = "Locked", tint = TextSecondary, modifier = Modifier.size(15.dp))
                            Text("Pause", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Edit", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = "Edit ${step.label}",
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // BOTTOM ACTIONS: Start Draft (if Draft/Paused), Change recipe, Open Studio, Open Review
            if (queuedJob.status == QueueJobStatus.DRAFT || queuedJob.status == QueueJobStatus.PAUSED) {
                Button(
                    onClick = {
                        if (queuedJob.status == QueueJobStatus.DRAFT) {
                            viewModel.enqueueDraftQueuedJob(queuedJob.id)
                        } else {
                            viewModel.pauseOrResumeJob(queuedJob.id)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("job_start_queue_button")
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (queuedJob.status == QueueJobStatus.DRAFT) "Add to Queue & Start" else "Resume Job",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    if (isProcessing) showPauseDialog = true else showRecipePicker = true
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("job_change_recipe_button")
            ) {
                Icon(Icons.Default.Bookmark, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Change recipe", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { viewModel.openQueuedJobStudio(queuedJob) },
                    enabled = isPrepared,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (queuedJob.status == QueueJobStatus.READY_TO_REVIEW) Accent else Raised,
                        contentColor = if (queuedJob.status == QueueJobStatus.READY_TO_REVIEW) OnAccent else TextPrimary,
                        disabledContainerColor = Surface,
                        disabledContentColor = TextSecondary.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("job_open_studio_button")
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Edit and export", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = { viewModel.openQueuedJobReview(queuedJob) },
                    enabled = hasRenderedOutputs,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (queuedJob.status == QueueJobStatus.DONE) Accent else Raised,
                        contentColor = if (queuedJob.status == QueueJobStatus.DONE) OnAccent else TextPrimary,
                        disabledContainerColor = Surface,
                        disabledContentColor = TextSecondary.copy(alpha = 0.4f)
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("job_open_review_button")
                ) {
                    Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View result", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showRenameDialog) {
        RenameJobDialog(
            initialName = queuedJob.name,
            onConfirm = { newName ->
                viewModel.renameQueuedJob(queuedJob.id, newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false }
        )
    }

    if (showRecipePicker) {
        RecipePickerDialog(
            recipes = savedRecipes,
            currentJob = queuedJob,
            onApplyRecipe = { recipe ->
                viewModel.applyRecipeToQueuedJob(queuedJob.id, recipe)
            },
            onDismiss = { showRecipePicker = false }
        )
    }

    if (showPauseDialog) {
        PauseToEditDialog(
            clipTitle = activeClipTitle,
            onFinishStepAndPause = {
                viewModel.pauseJobSafely(queuedJob.id)
                showPauseDialog = false
            },
            onCancelStepAndPause = {
                viewModel.cancelStepAndPauseJob(queuedJob.id)
                showPauseDialog = false
            },
            onDismiss = { showPauseDialog = false }
        )
    }

    if (showRelinkSheet) {
        VideoSourcePickerSheet(
            title = "Relink Source Video",
            subtitle = "Pick the moved video file for \"${queuedJob.name}\". All clip timings & settings are kept.",
            videos = deviceVideos,
            onPickSystemUri = { uri ->
                viewModel.relinkQueuedJobWithUri(queuedJob.id, uri)
                showRelinkSheet = false
            },
            onSelectDeviceVideo = { video ->
                viewModel.relinkQueuedJobWithVideo(queuedJob.id, video)
                showRelinkSheet = false
            },
            onDismiss = { showRelinkSheet = false }
        )
    }
}
