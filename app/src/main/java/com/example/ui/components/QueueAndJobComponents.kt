package com.example.ui.components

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Publish
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.DeviceVideo
import com.example.domain.job.JobDependencyMap
import com.example.domain.job.JobRedoSummary
import com.example.domain.model.JobStepType
import com.example.domain.model.QueuedJob
import com.example.domain.model.Recipe
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.domain.model.StepVisualState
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
import com.example.util.TimeUtil

fun iconForJobStep(step: JobStepType): ImageVector = when (step) {
    JobStepType.SOURCE -> Icons.Default.VideoFile
    JobStepType.CLIPS -> Icons.Default.ContentCut
    JobStepType.CAPTIONS -> Icons.Default.ClosedCaption
    JobStepType.LAYOUT -> Icons.Default.Crop
    JobStepType.ZOOM -> Icons.Default.AutoFixHigh
    JobStepType.OUTPUT -> Icons.Default.Publish
}

@Composable
fun StepVisualStateIndicator(
    state: StepVisualState,
    modifier: Modifier = Modifier
) {
    when (state) {
        StepVisualState.DONE -> {
            Box(
                modifier = modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Done",
                    tint = Accent,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
        StepVisualState.RUNNING -> {
            Box(
                modifier = modifier.size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = Accent,
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        StepVisualState.OUTDATED -> {
            Box(
                modifier = modifier.size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Amber)
                )
            }
        }
        StepVisualState.WAITING -> {
            Box(
                modifier = modifier.size(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(TextSecondary.copy(alpha = 0.5f))
                )
            }
        }
    }
}

/**
 * Row of 6 small step icons (Source, Clips, Captions, Layout, Zoom, Output) with state badge:
 * done (check), running (spinner), waiting (dot), outdated (amber dot).
 */
@Composable
fun JobStepIconsStrip(
    stepStates: Map<JobStepType, StepVisualState>,
    jobId: String,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Ground)
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag("job_step_icons_strip_$jobId"),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        JobStepType.entries.forEach { step ->
            val state = stepStates[step] ?: StepVisualState.WAITING
            val tintColor = when (state) {
                StepVisualState.DONE -> Accent
                StepVisualState.RUNNING -> Accent
                StepVisualState.OUTDATED -> Amber
                StepVisualState.WAITING -> TextSecondary
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier
                    .weight(1f)
                    .testTag("step_chip_${jobId}_${step.name}_${state.name}")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = iconForJobStep(step),
                        contentDescription = "${step.label}: ${state.name.lowercase()}",
                        tint = tintColor,
                        modifier = Modifier.size(13.dp)
                    )
                    StepVisualStateIndicator(state = state)
                }
                Text(
                    text = step.label,
                    fontSize = 9.sp,
                    fontWeight = if (state == StepVisualState.RUNNING || state == StepVisualState.OUTDATED) FontWeight.Bold else FontWeight.Medium,
                    color = tintColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun RenameJobDialog(
    initialName: String,
    title: String = "Rename Job",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = nameInput,
                onValueChange = { nameInput = it },
                singleLine = true,
                label = { Text("Name") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = DividerColor,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedLabelColor = Accent,
                    unfocusedLabelColor = TextSecondary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("rename_job_input")
            )
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(nameInput.trim().ifBlank { initialName }) },
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_rename_job_button")
            ) {
                Text("Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        },
        containerColor = Surface
    )
}

@Composable
fun SaveRecipeDialog(
    initialName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var nameInput by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Settings as Recipe", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saves layout, captions, zoom, sharpening, audio, and encoding settings for reuse across jobs.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("Recipe Name") },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = DividerColor,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedLabelColor = Accent,
                        unfocusedLabelColor = TextSecondary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("save_recipe_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(nameInput.trim().ifBlank { initialName }) },
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_save_recipe_button")
            ) {
                Text("Save Recipe", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        },
        containerColor = Surface
    )
}

@Composable
fun RedoSummaryConfirmDialog(
    summary: JobRedoSummary,
    title: String = "Apply Changes?",
    confirmLabel: String = "Save Changes",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Default.WarningAmber, contentDescription = null, tint = Amber, modifier = Modifier.size(28.dp))
        },
        title = { Text(title, color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = summary.summaryText,
                    fontSize = 14.sp,
                    color = TextPrimary,
                    modifier = Modifier.testTag("redo_summary_dialog_text")
                )
                Text(
                    text = "Affected clips will be marked Out of date until you tap Re-render outdated.",
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_redo_save_button")
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        },
        containerColor = Surface
    )
}

@Composable
fun PauseToEditDialog(
    clipTitle: String,
    onFinishStepAndPause: () -> Unit,
    onCancelStepAndPause: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Job is Currently Processing", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Text(
                text = "\"$clipTitle\" is running right now. Pause cleanly before editing so partial work stays safe. After editing, only affected clips will re-run.",
                fontSize = 13.sp,
                color = TextSecondary
            )
        },
        confirmButton = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onFinishStepAndPause,
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("pause_finish_step_button")
                ) {
                    Text("Pause After Current Step", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = onCancelStepAndPause,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth().testTag("pause_cancel_step_button")
                ) {
                    Text("Cancel Step & Pause Now", color = ErrorRed, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("Keep Running", color = TextSecondary)
                }
            }
        },
        containerColor = Surface
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecipePickerDialog(
    recipes: List<Recipe>,
    currentJob: QueuedJob,
    onApplyRecipe: (Recipe) -> Unit,
    onDismiss: () -> Unit
) {
    var pendingConfirmRecipe by remember { mutableStateOf<Recipe?>(null) }

    pendingConfirmRecipe?.let { selected ->
        val previewUpdated = JobDependencyMap.applyRecipeToJob(currentJob, selected)
        val redoSummary = JobDependencyMap.evaluateJobRedo(
            originalJob = currentJob,
            newSourceUri = previewUpdated.sourceUri,
            newClips = currentJob.clips,
            newSettings = previewUpdated.settings,
            editedStep = JobStepType.OUTPUT
        )
        AlertDialog(
            onDismissRequest = { pendingConfirmRecipe = null },
            title = { Text("Apply Recipe \"${selected.name}\"?", color = TextPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "This replaces layout, audio, sharpening, quality, caption look, and zoom settings for ${currentJob.name}.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                    if (redoSummary.hasChangesToRedo) {
                        Text(
                            text = redoSummary.summaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Amber
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onApplyRecipe(selected)
                        pendingConfirmRecipe = null
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("confirm_apply_recipe_button")
                ) {
                    Text("Apply Recipe", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmRecipe = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = Surface
        )
        return
    }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Change Recipe", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            if (recipes.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Ground)
                        .padding(16.dp)
                ) {
                    Text(
                        text = "No saved recipes yet. Use \"Save settings as recipe\" from a job menu or check \"Also save as recipe\" when editing a step.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(recipes, key = { it.id }) { recipe ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Ground)
                                .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                                .clickable { pendingConfirmRecipe = recipe }
                                .padding(12.dp)
                                .testTag("recipe_item_${recipe.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Bookmark, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(recipe.name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                                Text(
                                    text = "${recipe.resolution ?: "1080p"} • ${recipe.encodingQuality.label} • Sharp: ${recipe.sharpeningMode.label}",
                                    fontSize = 12.sp,
                                    color = TextSecondary
                                )
                            }
                            Text("Apply", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoSourcePickerSheet(
    title: String,
    subtitle: String,
    videos: List<DeviceVideo>,
    onPickSystemUri: (Uri) -> Unit,
    onSelectDeviceVideo: (DeviceVideo) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Throwable) {
                AppErrorReporter.report("VideoSourcePickerSheet", e, severity = AppErrorSeverity.WARNING, userMessage = "Gallery URI permission is temporary", showBanner = false)
            }
            onPickSystemUri(uri)
        }
    }
    val documentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Throwable) {
                AppErrorReporter.report("VideoSourcePickerSheet", e, severity = AppErrorSeverity.WARNING, userMessage = "Document URI permission is temporary", showBanner = false)
            }
            onPickSystemUri(uri)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text(subtitle, fontSize = 12.sp, color = TextSecondary)
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
                            try {
                                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            } catch (e: Exception) {
                                AppErrorReporter.report("VideoSourcePickerSheet", e, severity = AppErrorSeverity.WARNING, userMessage = "Photo picker failed; opening document picker", showBanner = false)
                                documentLauncher.launch(arrayOf("video/*"))
                            }
                        } else {
                            documentLauncher.launch(arrayOf("video/*"))
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("source_picker_gallery_button")
                ) {
                    Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Gallery", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
                OutlinedButton(
                    onClick = { documentLauncher.launch(arrayOf("video/*")) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("source_picker_files_button")
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Browse Files", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = TextPrimary)
                }
            }

            if (videos.isNotEmpty()) {
                Text("Recent Device Videos", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(videos, key = { it.uri }) { video ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Ground)
                                .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                                .clickable { onSelectDeviceVideo(video) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("source_picker_video_${video.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(Icons.Default.Movie, contentDescription = null, tint = Accent, modifier = Modifier.size(20.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = video.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${TimeUtil.formatMs(video.durationMs)} • ${video.width}×${video.height}",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                            Text("Select", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
