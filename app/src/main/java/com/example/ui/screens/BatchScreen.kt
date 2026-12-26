package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.model.Background
import com.example.domain.model.Clip
import com.example.domain.model.ColorPreset
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.Job
import com.example.domain.model.Layout
import com.example.domain.model.WizardStep
import com.example.export.ExportQueueItem
import com.example.export.QueueItemStatus
import com.example.ui.MainViewModel
import com.example.ui.components.SaveVideoTemplateDialog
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
import com.example.util.TimeUtil
import kotlin.math.roundToInt

private enum class BatchCardPrepState {
    WAITING,
    PREPARING,
    READY
}

private data class BatchStatusBadge(
    val label: String,
    val textColor: Color,
    val borderColor: Color,
    val backgroundColor: Color
)

@Composable
fun BatchScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val job by viewModel.currentJob.collectAsState()
    val clipStatuses by viewModel.clipTranscriptionStatuses.collectAsState()
    val queueItems by viewModel.queueItems.collectAsState()
    val videoTemplates by viewModel.videoTemplates.collectAsState()
    val selectedTemplateId by viewModel.selectedVideoTemplateId.collectAsState()
    val currentJob = job ?: return
    var showTemplateSheet by remember { mutableStateOf(false) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(currentJob.id) {
        viewModel.autoGenerateCaptionsIfNeeded()
    }

    BackHandler {
        viewModel.autosaveAndReturnHome()
    }

    val clips = currentJob.clips
    var selectedClipIds by remember(currentJob.id) {
        mutableStateOf(emptySet<String>())
    }
    val validSelectedIds = remember(clips, selectedClipIds) {
        val allIds = clips.map { it.id }.toSet()
        selectedClipIds.intersect(allIds)
    }
    val orderedSelectedIds = remember(clips, validSelectedIds) {
        clips.filter { it.id in validSelectedIds }.map { it.id }
    }
    val allSelected = clips.isNotEmpty() && validSelectedIds.size == clips.size

    fun prepStateFor(clip: Clip): BatchCardPrepState {
        val tx = clipStatuses[clip.id]
        val isAnalyzing = clip.geminiAnalysis.status == GeminiAnalysisStatus.ANALYZING
        return when {
            tx == MainViewModel.ClipTranscriptionStatus.TRANSCRIBING || isAnalyzing -> BatchCardPrepState.PREPARING
            tx == MainViewModel.ClipTranscriptionStatus.WAITING -> BatchCardPrepState.WAITING
            tx == MainViewModel.ClipTranscriptionStatus.READY -> BatchCardPrepState.READY
            clip.transcriptHash != null || clip.hasManualTranscriptEdits -> BatchCardPrepState.READY
            else -> BatchCardPrepState.WAITING
        }
    }

    val readyCount = clips.count { prepStateFor(it) == BatchCardPrepState.READY }
    val totalCount = clips.size
    val prepFraction = if (totalCount > 0) readyCount.toFloat() / totalCount.toFloat() else 0f

    val latestQueueByClip = remember(queueItems, currentJob.id) {
        queueItems
            .filter { it.jobId == currentJob.id }
            .groupBy { it.clipId }
            .mapValues { (_, items) -> items.maxByOrNull { it.orderIndex } }
    }

    val sourceBase = currentJob.sourceName.substringBeforeLast(".").ifBlank { "Video" }
    val durationLabel = if (currentJob.sourceDurationMs > 0L) {
        " · ${TimeUtil.formatMs(currentJob.sourceDurationMs)}"
    } else {
        ""
    }
    val lookSummary = remember(currentJob) { buildClip1LookSummary(currentJob) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("batch_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                IconButton(
                    onClick = { viewModel.autosaveAndReturnHome() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("batch_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to home",
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "AI clips · $totalCount",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        modifier = Modifier.testTag("batch_title")
                    )
                    Text(
                        text = "$sourceBase$durationLabel",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("batch_subtitle")
                    )
                }
                Box {
                    IconButton(
                        onClick = { showHeaderMenu = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("batch_overflow_menu_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Batch menu",
                            tint = TextPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showHeaderMenu,
                        onDismissRequest = { showHeaderMenu = false },
                        containerColor = Raised
                    ) {
                        DropdownMenuItem(
                            text = { Text("Save as template", color = TextPrimary) },
                            onClick = {
                                showHeaderMenu = false
                                showSaveTemplateDialog = true
                            },
                            modifier = Modifier.testTag("batch_save_as_template_item")
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("batch_clips_list"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "batch_video_template_row") {
                    val selectedName = remember(videoTemplates, selectedTemplateId) {
                        selectedTemplateId?.let { id -> videoTemplates.firstOrNull { it.id == id }?.name }
                    }
                    VideoTemplateRow(
                        selectedTemplateName = selectedName,
                        onClick = { showTemplateSheet = true }
                    )
                }

                item(key = "batch_look_card") {
                    // "Look for all clips" card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("batch_look_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Look for all clips",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = lookSummary,
                            fontSize = 12.sp,
                            color = TextSecondary,
                            lineHeight = 16.sp,
                            modifier = Modifier.testTag("batch_look_summary")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clips.firstOrNull()?.let { c1 ->
                                        viewModel.openBatchClipInEditor(c1.id, WizardStep.CAPTIONS)
                                    }
                                },
                                enabled = clips.isNotEmpty(),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Accent.copy(alpha = 0.65f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("batch_edit_clip_1_button")
                            ) {
                                Text(
                                    text = "Edit Clip 1",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Accent,
                                    maxLines = 1
                                )
                            }

                            Button(
                                onClick = { viewModel.applyBatchLookFromClip1ToAllClips() },
                                enabled = clips.size > 1,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Accent,
                                    contentColor = OnAccent,
                                    disabledContainerColor = Raised,
                                    disabledContentColor = TextSecondary
                                ),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("batch_apply_all_button")
                            ) {
                                Text(
                                    text = "Apply to all clips",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                item(key = "batch_prep_progress") {
                    // Preparation progress row + bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_prep_progress_section"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Preparing captions",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "$readyCount of $totalCount",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary,
                                modifier = Modifier.testTag("batch_prep_progress_text")
                            )
                        }
                        LinearProgressIndicator(
                            progress = { prepFraction },
                            color = Accent,
                            trackColor = Raised,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .testTag("batch_prep_progress_bar")
                        )
                    }
                }

                itemsIndexed(clips, key = { _, clip -> clip.id }) { _, clip ->
                    val isSelected = clip.id in validSelectedIds
                    val prepState = prepStateFor(clip)
                    val queueItem = latestQueueByClip[clip.id]
                    BatchClipCard(
                        clip = clip,
                        sourceUri = currentJob.sourceUri,
                        isSelected = isSelected,
                        badge = resolveBatchBadge(prepState = prepState, queueItem = queueItem),
                        loadThumbnail = { uri, ms ->
                            viewModel.thumbnailRepository.getFrameAt(uri, ms, 180, 260)
                        },
                        onToggleSelected = {
                            selectedClipIds = if (isSelected) {
                                validSelectedIds - clip.id
                            } else {
                                validSelectedIds + clip.id
                            }
                        },
                        onOpenClip = {
                            viewModel.openBatchClipInEditor(clip.id, WizardStep.CAPTIONS)
                        }
                    )
                }
            }

            // Bottom bar
            HorizontalDivider(color = DividerColor)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Ground)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .testTag("batch_bottom_bar"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = clips.isNotEmpty()) {
                                selectedClipIds = if (allSelected) {
                                    emptySet()
                                } else {
                                    clips.map { it.id }.toSet()
                                }
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp)
                            .testTag("batch_select_all_button"),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Text(
                            text = "Select all",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }

                    Text(
                        text = "${orderedSelectedIds.size} selected",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary,
                        modifier = Modifier.testTag("batch_selected_count_text")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            viewModel.exportBatchClips(clips.map { it.id })
                        },
                        enabled = clips.isNotEmpty(),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.65f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("batch_export_all_button")
                    ) {
                        Text(
                            text = "Export all ($totalCount)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent,
                            maxLines = 1
                        )
                    }

                    Button(
                        onClick = {
                            viewModel.exportBatchClips(orderedSelectedIds)
                        },
                        enabled = orderedSelectedIds.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent,
                            disabledContainerColor = Raised,
                            disabledContentColor = TextSecondary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("batch_export_selected_button")
                    ) {
                        Text(
                            text = "Export selected (${orderedSelectedIds.size})",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }

    if (showTemplateSheet) {
        VideoTemplatePickerSheet(
            templates = videoTemplates,
            selectedTemplateId = selectedTemplateId,
            hasActiveClip = clips.isNotEmpty(),
            onSelectTemplate = { viewModel.selectAndApplyVideoTemplate(it, applyToAllClips = true) },
            onRenameTemplate = { id, newName -> viewModel.renameVideoTemplate(id, newName) },
            onDeleteTemplate = { id -> viewModel.deleteVideoTemplate(id) },
            onUpdateTemplateFromClip = { id -> viewModel.updateVideoTemplateFromCurrentClip(id) },
            onToggleGroup = { id, group, enabled -> viewModel.setVideoTemplateGroupEnabled(id, group, enabled) },
            onDismiss = { showTemplateSheet = false }
        )
    }

    if (showSaveTemplateDialog) {
        SaveVideoTemplateDialog(
            defaultName = "Template ${videoTemplates.size + 1}",
            onDismiss = { showSaveTemplateDialog = false },
            onSave = { name ->
                showSaveTemplateDialog = false
                viewModel.saveCurrentClipAsVideoTemplate(name)
            }
        )
    }
}

@Composable
private fun BatchClipCard(
    clip: Clip,
    sourceUri: String,
    isSelected: Boolean,
    badge: BatchStatusBadge,
    loadThumbnail: suspend (String, Long) -> Bitmap?,
    onToggleSelected: () -> Unit,
    onOpenClip: () -> Unit
) {
    val durMs = (clip.endMs - clip.startMs).coerceAtLeast(0L)
    val thumbBitmap by produceState<Bitmap?>(initialValue = null, sourceUri, clip.startMs) {
        value = if (sourceUri.isNotBlank()) {
            loadThumbnail(sourceUri, (clip.startMs + 500L).coerceAtLeast(0L))
        } else null
    }
    val hookPreview = clip.hookTitle.text.ifBlank {
        clip.words.filter { !it.outsideClip }.take(8).joinToString(" ") { it.text }
            .ifBlank { "Tap Open to customize" }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(
                width = 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = RoundedCornerShape(16.dp)
            )
            .padding(horizontal = 10.dp, vertical = 12.dp)
            .testTag("batch_clip_card_${clip.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Checkbox(
            checked = isSelected,
            onCheckedChange = { onToggleSelected() },
            colors = CheckboxDefaults.colors(
                checkedColor = Accent,
                uncheckedColor = TextSecondary,
                checkmarkColor = OnAccent
            ),
            modifier = Modifier
                .size(48.dp)
                .testTag("batch_clip_checkbox_${clip.id}")
        )

        Box(
            modifier = Modifier
                .width(52.dp)
                .height(74.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Raised)
                .border(1.dp, DividerColor, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumbBitmap
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "${clip.title} thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Movie,
                    contentDescription = null,
                    tint = TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "${clip.title} · ${TimeUtil.formatMs(durMs)}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hookPreview,
                fontSize = 12.sp,
                color = TextSecondary,
                lineHeight = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(badge.backgroundColor)
                    .border(1.dp, badge.borderColor, RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
                    .testTag("batch_clip_status_${clip.id}")
            ) {
                Text(
                    text = badge.label,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = badge.textColor
                )
            }
        }

        OutlinedButton(
            onClick = onOpenClip,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, DividerColor),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier
                .defaultMinSize(minHeight = 48.dp)
                .testTag("batch_clip_open_${clip.id}")
        ) {
            Text(
                text = "Open",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
        }
    }
}

private fun resolveBatchBadge(
    prepState: BatchCardPrepState,
    queueItem: ExportQueueItem?
): BatchStatusBadge {
    if (queueItem != null) {
        return when (queueItem.status) {
            QueueItemStatus.QUEUED -> BatchStatusBadge(
                label = "Queued",
                textColor = Amber,
                borderColor = Amber.copy(alpha = 0.6f),
                backgroundColor = Raised
            )
            QueueItemStatus.RUNNING -> BatchStatusBadge(
                label = "Exporting ${queueItem.progressPercent}%",
                textColor = Accent,
                borderColor = Accent,
                backgroundColor = Raised
            )
            QueueItemStatus.DONE -> BatchStatusBadge(
                label = "Exported",
                textColor = Accent,
                borderColor = Accent.copy(alpha = 0.7f),
                backgroundColor = Accent.copy(alpha = 0.14f)
            )
            QueueItemStatus.FAILED -> BatchStatusBadge(
                label = "Failed",
                textColor = ErrorRed,
                borderColor = ErrorRed.copy(alpha = 0.7f),
                backgroundColor = ErrorRed.copy(alpha = 0.12f)
            )
            QueueItemStatus.CANCELLED -> BatchStatusBadge(
                label = "Cancelled",
                textColor = TextSecondary,
                borderColor = DividerColor,
                backgroundColor = Raised
            )
            QueueItemStatus.INTERRUPTED -> BatchStatusBadge(
                label = "Interrupted",
                textColor = Amber,
                borderColor = Amber.copy(alpha = 0.6f),
                backgroundColor = Raised
            )
        }
    }

    return when (prepState) {
        BatchCardPrepState.READY -> BatchStatusBadge(
            label = "Ready",
            textColor = Accent,
            borderColor = Accent.copy(alpha = 0.65f),
            backgroundColor = Raised
        )
        BatchCardPrepState.PREPARING -> BatchStatusBadge(
            label = "Preparing...",
            textColor = TextPrimary,
            borderColor = DividerColor,
            backgroundColor = Raised
        )
        BatchCardPrepState.WAITING -> BatchStatusBadge(
            label = "Waiting",
            textColor = TextSecondary,
            borderColor = DividerColor,
            backgroundColor = Raised
        )
    }
}

private fun buildClip1LookSummary(job: Job): String {
    val clip1 = job.clips.firstOrNull()
    val templateId = clip1?.captionStyleOverrides?.templateId ?: job.settings.captionSettings.templateId
    val templateName = BuiltInTemplates.getById(templateId).name
    val activeLayout = clip1?.layoutOverride ?: job.settings.layout
    val layoutLabel = when (activeLayout) {
        is Layout.Fill -> "Fill"
        is Layout.Fit -> "Fitted"
        is Layout.Split -> "Split"
        is Layout.Canvas -> {
            if (activeLayout.background is Background.None && activeLayout.window.scale > 1.5f) {
                "Fill"
            } else {
                "Fitted"
            }
        }
    }
    val activeColor = clip1?.colorOverride ?: job.settings.colorAdjustments
    val colorLabel = if (activeColor.isDefault) {
        "none"
    } else {
        val b = (activeColor.brightness * 100f).roundToInt()
        val c = (activeColor.contrast * 100f).roundToInt()
        val s = (activeColor.saturation * 100f).roundToInt()
        val w = (activeColor.warmth * 100f).roundToInt()
        ColorPreset.entries.firstOrNull { preset ->
            b == (preset.adjustments.brightness * 100f).roundToInt() &&
                c == (preset.adjustments.contrast * 100f).roundToInt() &&
                s == (preset.adjustments.saturation * 100f).roundToInt() &&
                w == (preset.adjustments.warmth * 100f).roundToInt()
        }?.label ?: "custom"
    }
    return "Taken from Clip 1 · $templateName captions · $layoutLabel layout · Color: $colorLabel"
}
