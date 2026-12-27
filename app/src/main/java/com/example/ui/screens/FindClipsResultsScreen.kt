package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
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
import androidx.core.content.FileProvider
import com.example.domain.findclips.FindClipsMomentAnalyzer
import com.example.domain.findclips.FoundClipCandidate
import com.example.domain.findclips.FoundMomentStatus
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindClipsResultsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val record by viewModel.findClipsJobRecord.collectAsState()
    val cutOnlyState by viewModel.cutOnlyExportState.collectAsState()
    var cutOnlyCandidate by remember { mutableStateOf<FoundClipCandidate?>(null) }

    BackHandler {
        viewModel.closeFindClipsResultsToHome()
    }

    val candidates = record.candidates
    val count = candidates.size
    val targetCount = record.targetClipCount
    val isShortfall = targetCount > 0 && count < targetCount
    var selectedMomentIds by remember(record.jobId) { mutableStateOf(emptySet<String>()) }
    val validSelectedIds = remember(candidates, selectedMomentIds) {
        val activeIds = candidates
            .filter { it.momentStatus != FoundMomentStatus.DISCARDED }
            .map { it.id }
            .toSet()
        selectedMomentIds.intersect(activeIds)
    }
    val orderedSelectedIds = remember(candidates, validSelectedIds) {
        candidates.filter { it.id in validSelectedIds }.map { it.id }
    }

    fun openExportedMoment(candidate: FoundClipCandidate) {
        try {
            val uri = candidate.exportedUri?.takeIf { it.isNotBlank() }?.let { Uri.parse(it) }
                ?: candidate.exportedFilePath?.takeIf { it.isNotBlank() }?.let { path ->
                    val file = File(path)
                    if (file.exists()) {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    } else null
                }
            if (uri == null) {
                AppErrorReporter.reportNotice(
                    "FindClipsResults.open",
                    "Exported video file could not be located."
                )
                return
            }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            AppErrorReporter.report("FindClipsResults", e, "Could not open video: ${e.localizedMessage}")
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("find_clips_results_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { viewModel.closeFindClipsResultsToHome() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("find_clips_results_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isShortfall) {
                                "Found $count of $targetCount"
                            } else {
                                "$count moment${if (count == 1) "" else "s"} found"
                            },
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.testTag("find_clips_results_title")
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(Raised)
                                .border(1.dp, DividerColor, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "Best first",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        }
                    }
                    val durationText = if (record.videoDurationMs > 0L) {
                        " | ${TimeUtil.formatMs(record.videoDurationMs)}"
                    } else ""
                    Text(
                        text = "${record.videoName.ifBlank { "Video" }}$durationText",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("find_clips_results_subtitle")
                    )
                }
                TextButton(
                    onClick = { viewModel.openFindClipsStartFromResults() },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("find_clips_results_new_scan_button")
                ) {
                    Text("New scan", color = Accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Shortfall summary ("Found X of N" with reasons and follow-up error if any)
            if (isShortfall) {
                val followUpErr = record.followUpError?.takeIf { it.isNotBlank() }
                val generalReasons = record.shortfallReasons.filterNot {
                    followUpErr != null && it.contains(followUpErr)
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                        .padding(12.dp)
                        .testTag("find_clips_shortfall_banner"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Why fewer clips were found",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Amber
                    )
                    generalReasons.forEach { reasonText ->
                        Text(
                            text = "• $reasonText",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    if (followUpErr != null) {
                        Text(
                            text = "• Couldn't fetch more moments: $followUpErr",
                            fontSize = 12.sp,
                            color = ErrorRed,
                            modifier = Modifier.testTag("find_clips_follow_up_error")
                        )
                    }
                }
            }

            // Live Cut-Only Export Progress / Error banner
            when (val cutState = cutOnlyState) {
                is MainViewModel.CutOnlyExportState.Exporting -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Surface)
                            .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                            .testTag("find_clips_cut_only_progress_card"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Exporting ${cutState.title}...",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                            Text(
                                text = "${cutState.progressPercent}%",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Accent
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (cutState.progressPercent / 100f).coerceIn(0f, 1f) },
                            color = Accent,
                            trackColor = Raised,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
                is MainViewModel.CutOnlyExportState.Error -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(ErrorRed.copy(alpha = 0.12f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(12.dp)
                            .testTag("find_clips_cut_only_error_card"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Error",
                            tint = ErrorRed,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = cutState.message,
                            fontSize = 12.sp,
                            color = ErrorRed,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { viewModel.dismissCutOnlyState() }) {
                            Text("Dismiss", fontSize = 12.sp, color = TextPrimary)
                        }
                    }
                }
                else -> Unit
            }

            if (candidates.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No moments available for this video.",
                        fontSize = 14.sp,
                        color = TextSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("find_clips_results_list"),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(candidates, key = { _, item -> item.id }) { idx, candidate ->
                        MomentResultCard(
                            index = idx,
                            candidate = candidate,
                            sourceUri = record.videoUri,
                            cutOnlyExportState = cutOnlyState,
                            isSelected = candidate.id in validSelectedIds,
                            onToggleSelect = {
                                selectedMomentIds = if (candidate.id in validSelectedIds) {
                                    validSelectedIds - candidate.id
                                } else {
                                    validSelectedIds + candidate.id
                                }
                            },
                            loadThumbnail = { uri, ms ->
                                viewModel.thumbnailRepository.getFrameAt(uri, ms, 280, 180)
                            },
                            onOpenPreview = { viewModel.openFindClipsMomentPreview(candidate.id) },
                            onSaveToWorkflow = { viewModel.saveFindClipsCandidateToWorkflow(candidate.id) },
                            onCutOnly = { cutOnlyCandidate = candidate },
                            onDiscard = { viewModel.discardFindClipsCandidate(candidate.id) },
                            onUndoDiscard = { viewModel.undoDiscardFindClipsCandidate(candidate.id) },
                            onOpenExported = { openExportedMoment(candidate) }
                        )
                    }
                }
            }

            if (orderedSelectedIds.isNotEmpty()) {
                HorizontalDivider(color = DividerColor)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("find_clips_multi_select_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${orderedSelectedIds.size} selected",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Button(
                        onClick = { viewModel.editSelectedFindClipsMoments(orderedSelectedIds) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("find_clips_edit_selected_button")
                    ) {
                        Text(
                            text = "Edit selected",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    cutOnlyCandidate?.let { target ->
        CutOnlySheet(
            candidate = target,
            onDismiss = { cutOnlyCandidate = null },
            onExport = { ratio, smallerFile, cleanAudio ->
                cutOnlyCandidate = null
                viewModel.startCutOnlyExport(
                    momentId = target.id,
                    ratio = ratio,
                    smallerFile = smallerFile,
                    cleanAudio = cleanAudio
                )
            }
        )
    }
}

@Composable
private fun MomentResultCard(
    index: Int,
    candidate: FoundClipCandidate,
    sourceUri: String,
    cutOnlyExportState: MainViewModel.CutOnlyExportState,
    isSelected: Boolean,
    onToggleSelect: () -> Unit,
    loadThumbnail: suspend (String, Long) -> Bitmap?,
    onOpenPreview: () -> Unit,
    onSaveToWorkflow: () -> Unit,
    onCutOnly: () -> Unit,
    onDiscard: () -> Unit,
    onUndoDiscard: () -> Unit,
    onOpenExported: () -> Unit
) {
    val isDiscarded = candidate.momentStatus == FoundMomentStatus.DISCARDED
    val isExported = candidate.momentStatus == FoundMomentStatus.EXPORTED
    val isExportingThis = (cutOnlyExportState as? MainViewModel.CutOnlyExportState.Exporting)?.momentId == candidate.id
    val clipDurationMs = (candidate.endMs - candidate.startMs).coerceAtLeast(1000L)

    val thumbBitmap by produceState<Bitmap?>(initialValue = null, sourceUri, candidate.startMs) {
        value = if (sourceUri.isNotBlank()) {
            loadThumbnail(sourceUri, (candidate.startMs + 500L).coerceAtLeast(0L))
        } else null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isDiscarded) 0.55f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(
                width = 1.dp,
                color = when {
                    isSelected -> Accent
                    isExported -> Accent.copy(alpha = 0.6f)
                    isDiscarded -> DividerColor.copy(alpha = 0.6f)
                    else -> DividerColor
                },
                shape = RoundedCornerShape(16.dp)
            )
            .padding(14.dp)
            .testTag("find_clips_result_card_${candidate.id}"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            if (!isDiscarded) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect() },
                    colors = CheckboxDefaults.colors(
                        checkedColor = Accent,
                        uncheckedColor = TextSecondary,
                        checkmarkColor = OnAccent
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("find_clips_result_checkbox_${candidate.id}")
                )
            }
            // Video thumbnail -> opens preview
            Box(
                modifier = Modifier
                    .width(96.dp)
                    .height(124.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .clickable(onClick = onOpenPreview)
                    .testTag("find_clips_result_thumb_${candidate.id}"),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Preview moment ${index + 1}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(Ground.copy(alpha = 0.72f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Preview moment",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Ground.copy(alpha = 0.85f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = TimeUtil.formatMs(clipDurationMs),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
            }

            // Moment summary + Hook + Score
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenPreview),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val isLowerScore = candidate.score < FindClipsMomentAnalyzer.LOWER_SCORE_THRESHOLD
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${TimeUtil.formatMs(candidate.startMs)} – ${TimeUtil.formatMs(candidate.endMs)}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Raised)
                            .border(
                                1.dp,
                                if (isLowerScore) Amber.copy(alpha = 0.65f) else Accent.copy(alpha = 0.5f),
                                RoundedCornerShape(8.dp)
                            )
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "${candidate.score}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isLowerScore) Amber else Accent
                        )
                        Text(
                            text = "score",
                            fontSize = 10.sp,
                            color = TextSecondary
                        )
                    }
                }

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
                            text = "HOOK",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.8.sp
                        )
                    }
                    if (isLowerScore) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Amber.copy(alpha = 0.16f))
                                .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("find_clips_result_lower_score_${candidate.id}")
                        ) {
                            Text(
                                text = "Lower score",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Amber
                            )
                        }
                    }
                }

                Text(
                    text = candidate.chosenHook.ifBlank { candidate.reason.ifBlank { "Tap to preview moment" } },
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (candidate.reason.isNotBlank()) {
                    Text(
                        text = candidate.reason,
                        fontSize = 12.sp,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Returning status or action buttons
        when {
            isExported -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = "Exported",
                            tint = Accent,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Exported",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenExported,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("find_clips_result_open_${candidate.id}")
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

            isDiscarded -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Discarded",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextSecondary
                    )
                    TextButton(
                        onClick = onUndoDiscard,
                        modifier = Modifier
                            .height(44.dp)
                            .testTag("find_clips_result_undo_${candidate.id}")
                    ) {
                        Text(
                            text = "Undo",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                    }
                }
            }

            else -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onSaveToWorkflow,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("find_clips_result_save_${candidate.id}")
                    ) {
                        Text(
                            text = "Save",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = onCutOnly,
                        enabled = !isExportingThis,
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("find_clips_result_cut_only_${candidate.id}")
                    ) {
                        Text(
                            text = if (isExportingThis) "Cutting..." else "Cut only",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                            .clickable(onClick = onDiscard)
                            .testTag("find_clips_result_discard_${candidate.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Discard moment",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CutOnlySheet(
    candidate: FoundClipCandidate,
    onDismiss: () -> Unit,
    onExport: (MainViewModel.CutOnlyRatioOption, Boolean, Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedRatio by remember(candidate.id) { mutableStateOf(MainViewModel.CutOnlyRatioOption.ORIGINAL) }
    var smallerFile by remember(candidate.id) { mutableStateOf(false) }
    var cleanAudio by remember(candidate.id) { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Surface,
        modifier = Modifier.testTag("cut_only_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Cut only",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Just the cut. No captions or layout.",
                    fontSize = 13.sp,
                    color = TextSecondary
                )
            }

            // Ratio selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "RATIO",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 0.8.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MainViewModel.CutOnlyRatioOption.entries.forEach { option ->
                        val selected = selectedRatio == option
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Raised else Ground)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) Accent else DividerColor,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { selectedRatio = option }
                                .testTag("cut_only_ratio_${option.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = option.label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Accent else TextPrimary
                            )
                        }
                    }
                }
            }

            // Quality selector
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "QUALITY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 0.8.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(false to "1080p", true to "Smaller file").forEach { (isSmall, label) ->
                        val selected = smallerFile == isSmall
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (selected) Raised else Ground)
                                .border(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) Accent else DividerColor,
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .clickable { smallerFile = isSmall }
                                .testTag(if (isSmall) "cut_only_quality_small" else "cut_only_quality_1080p"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) Accent else TextPrimary
                            )
                        }
                    }
                }
            }

            // Clean audio switch (OFF by default)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ground)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .clickable { cleanAudio = !cleanAudio }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .testTag("cut_only_clean_audio_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Clean audio",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Reduces background noise",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = cleanAudio,
                    onCheckedChange = { cleanAudio = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("cut_only_clean_audio_switch")
                )
            }

            Button(
                onClick = { onExport(selectedRatio, smallerFile, cleanAudio) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("cut_only_export_button")
            ) {
                Text(
                    text = "Export clip",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.height(6.dp))
        }
    }
}
