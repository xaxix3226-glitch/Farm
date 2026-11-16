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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.job.JobRedoSummary
import com.example.domain.model.JobStepType
import com.example.ui.MainViewModel
import com.example.ui.components.RedoSummaryConfirmDialog
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Opens the EXISTING wizard step screen in EDIT MODE for a queued job:
 * - Shows a clip switcher when the job has multiple clips
 * - Replaces Back/Next with Cancel and Save (plus optional "Also save as recipe")
 * - Checks the dependency map before committing on READY_TO_REVIEW / DONE jobs
 */
@Composable
fun EditModeWrapper(
    viewModel: MainViewModel,
    step: JobStepType,
    modifier: Modifier = Modifier
) {
    val currentJob by viewModel.currentJob.collectAsState()
    var alsoSaveAsRecipe by remember { mutableStateOf(false) }
    var pendingConfirmSummary by remember { mutableStateOf<JobRedoSummary?>(null) }

    val job = currentJob
    val clips = job?.clips ?: emptyList()
    val activeClipId = job?.activeClipId ?: clips.firstOrNull()?.id.orEmpty()

    BackHandler {
        viewModel.cancelJobStepEditor()
    }

    fun handleSaveTap() {
        val summary = viewModel.previewEditRedoSummary()
        if (summary != null && summary.hasChangesToRedo) {
            pendingConfirmSummary = summary
        } else {
            viewModel.commitJobStepEditor(
                alsoSaveAsRecipe = alsoSaveAsRecipe,
                recipeName = "${job?.sourceName?.substringBeforeLast(".")?.ifBlank { "Custom" }} Recipe"
            )
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .testTag("edit_mode_wrapper_${step.name}"),
        containerColor = Ground,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconButton(
                            onClick = { viewModel.cancelJobStepEditor() },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Surface)
                                .testTag("edit_mode_top_close")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel edit", tint = TextPrimary, modifier = Modifier.size(18.dp))
                        }
                        Column {
                            Text(
                                text = "Edit ${step.label}",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = job?.sourceName?.substringBeforeLast(".").orEmpty(),
                                fontSize = 12.sp,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Raised)
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text("Edit mode", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                    }
                }

                // Clip switcher across clips for step editing
                if (clips.size > 1 && step != JobStepType.SOURCE && step != JobStepType.OUTPUT) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(clips, key = { it.id }) { clip ->
                            val isSel = clip.id == activeClipId
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (isSel) Raised else Surface)
                                    .then(if (isSel) Modifier.border(1.dp, Accent, RoundedCornerShape(8.dp)) else Modifier)
                                    .clickable {
                                        viewModel.setActiveClip(clip.id)
                                        viewModel.selectLayoutClip(clip.id)
                                        viewModel.selectZoomClip(clip.id)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                                    .testTag("edit_mode_clip_chip_${clip.id}")
                            ) {
                                Text(
                                    text = clip.title,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSel) Accent else TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .border(width = 0.5.dp, color = DividerColor)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (step != JobStepType.SOURCE && step != JobStepType.CLIPS) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(Surface)
                            .clickable { alsoSaveAsRecipe = !alsoSaveAsRecipe }
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                            .testTag("edit_mode_save_recipe_toggle"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = alsoSaveAsRecipe,
                            onCheckedChange = { alsoSaveAsRecipe = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = Accent,
                                checkmarkColor = OnAccent,
                                uncheckedColor = TextSecondary
                            ),
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Also save as recipe (changes apply to this job only unless checked)",
                            fontSize = 12.sp,
                            color = TextPrimary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.cancelJobStepEditor() },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("edit_mode_cancel_button")
                    ) {
                        Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }

                    Button(
                        onClick = { handleSaveTap() },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("edit_mode_save_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Ground)
        ) {
            when (step) {
                JobStepType.SOURCE -> ImportScreen(viewModel = viewModel, isEditMode = true)
                JobStepType.CLIPS -> ClipScreen(viewModel = viewModel)
                JobStepType.CAPTIONS -> CaptionsScreen(viewModel = viewModel)
                JobStepType.LAYOUT -> LayoutScreen(viewModel = viewModel)
                JobStepType.ZOOM -> ZoomScreen(viewModel = viewModel)
                JobStepType.OUTPUT -> OutputScreen(viewModel = viewModel, isEditMode = true)
            }
        }
    }

    pendingConfirmSummary?.let { summary ->
        RedoSummaryConfirmDialog(
            summary = summary,
            onConfirm = {
                pendingConfirmSummary = null
                viewModel.commitJobStepEditor(
                    alsoSaveAsRecipe = alsoSaveAsRecipe,
                    recipeName = "${job?.sourceName?.substringBeforeLast(".")?.ifBlank { "Custom" }} Recipe"
                )
            },
            onDismiss = { pendingConfirmSummary = null }
        )
    }
}
