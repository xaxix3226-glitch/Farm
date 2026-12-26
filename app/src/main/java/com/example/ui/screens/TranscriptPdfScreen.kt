package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.transcription.ModelDownloadState
import com.example.domain.transcription.WhisperModelManager
import com.example.ui.MainViewModel
import com.example.ui.components.ModelSelectionCard
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.transcriptpdf.TranscriptPdfStatus
import com.example.util.AppErrorReporter
import com.example.util.AppErrorSeverity
import com.example.util.TranscriptPdfExporter
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptPdfScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val controller = viewModel.transcriptPdfController
    val modelManager = controller.modelManager

    val state by controller.uiState.collectAsState()
    val downloadedModelIds by modelManager.downloadedModelIds.collectAsState()
    val modelDownloadStates by modelManager.downloadStates.collectAsState()
    val activeDownloadIds by modelManager.activeDownloadIds.collectAsState()

    var showAccuracySheet by remember { mutableStateOf(false) }

    val selectedModel = modelManager.findModel(state.selectedModelId)
    val isSelectedModelDownloaded = selectedModel.id in downloadedModelIds
    val isWorking = state.status == TranscriptPdfStatus.WORKING

    // Keep screen awake while transcription is running
    DisposableEffect(isWorking, context) {
        val window = context.findActivity()?.window
        if (isWorking && window != null) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    BackHandler {
        viewModel.closeTranscriptPdf()
    }

    val videoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            controller.pickVideoUri(uri)
        }
    }

    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            controller.pickVideoUri(uri)
        }
    }

    fun launchVideoPicker() {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(context)) {
            try {
                videoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                )
            } catch (e: Exception) {
                AppErrorReporter.report(
                    source = "TranscriptPdfScreen.picker",
                    throwable = e,
                    userMessage = "Photo Picker unavailable, falling back to document browser.",
                    severity = AppErrorSeverity.WARNING,
                    showBanner = false
                )
                documentPickerLauncher.launch(arrayOf("video/*"))
            }
        } else {
            documentPickerLauncher.launch(arrayOf("video/*"))
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("transcript_pdf_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = { viewModel.closeTranscriptPdf() },
                    modifier = Modifier.testTag("transcript_pdf_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Transcript PDF",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
            }

            // Friendly status / error message (no technical details)
            state.friendlyMessage?.let { msg ->
                val bgColor = if (state.isError) ErrorRed.copy(alpha = 0.14f) else Accent.copy(alpha = 0.14f)
                val borderColor = if (state.isError) ErrorRed.copy(alpha = 0.55f) else Accent.copy(alpha = 0.45f)
                val iconTint = if (state.isError) ErrorRed else Accent
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(bgColor)
                        .border(1.dp, borderColor, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("transcript_pdf_message_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (state.isError) Icons.Default.ErrorOutline else Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = msg,
                        fontSize = 13.sp,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { controller.clearMessage() },
                        modifier = Modifier.testTag("transcript_pdf_dismiss_message")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss message",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Step 1: Video picker or chosen video summary
            val selectedVideo = state.selectedVideo
            if (selectedVideo == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Raised)
                            .border(1.dp, DividerColor, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Description,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                    Text(
                        text = "Turn a video into a timestamped PDF",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Button(
                        onClick = { launchVideoPicker() },
                        enabled = !state.isLoadingVideo,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("transcript_pdf_choose_video_button")
                    ) {
                        if (state.isLoadingVideo) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = OnAccent,
                                strokeWidth = 2.dp
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Loading video...", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Icon(
                                imageVector = Icons.Default.VideoLibrary,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Choose video", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else {
                // Chosen video card
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(14.dp)
                        .testTag("transcript_pdf_selected_video_card"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.VideoLibrary,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = selectedVideo.title.ifBlank { "Selected video" },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Length: ${TranscriptPdfExporter.formatTimestamp(selectedVideo.durationMs)}",
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    if (!isWorking) {
                        OutlinedButton(
                            onClick = { launchVideoPicker() },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DividerColor),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("transcript_pdf_change_video_button")
                        ) {
                            Text(
                                text = "Change",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            // Step 2: Single Accuracy row (opens bottom sheet listing Whisper models)
            if (selectedVideo != null && !isWorking && state.status != TranscriptPdfStatus.DONE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                        .clickable { showAccuracySheet = true }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("transcript_pdf_accuracy_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Accuracy: ${selectedModel.displayName}",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (isSelectedModelDownloaded) {
                                "Ready on device"
                            } else {
                                "Not downloaded yet · tap to choose"
                            },
                            fontSize = 12.sp,
                            color = if (isSelectedModelDownloaded) TextSecondary else ErrorRed
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Choose accuracy model",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Step 3: Single Transcribe button
                Button(
                    onClick = {
                        if (isSelectedModelDownloaded) {
                            controller.startTranscription()
                        } else {
                            showAccuracySheet = true
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Accent,
                        contentColor = OnAccent
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("transcript_pdf_transcribe_button")
                ) {
                    Text(
                        text = if (isSelectedModelDownloaded) "Transcribe" else "Download model to transcribe",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Step 4: Working progress + percentage + ETA + Cancel button
            if (isWorking) {
                val pct = (state.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(18.dp)
                        .testTag("transcript_pdf_progress_card"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.stageLabel.ifBlank { "Transcribing..." },
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "$pct%",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent,
                            modifier = Modifier.testTag("transcript_pdf_progress_pct")
                        )
                    }
                    LinearProgressIndicator(
                        progress = { state.progressFraction.coerceIn(0f, 1f) },
                        color = Accent,
                        trackColor = Raised,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("transcript_pdf_progress_bar")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = state.etaText ?: "Calculating time left...",
                            fontSize = 12.sp,
                            color = TextSecondary,
                            modifier = Modifier.testTag("transcript_pdf_eta_text")
                        )
                        Text(
                            text = "Screen stays awake",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    OutlinedButton(
                        onClick = { controller.cancelTranscription() },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ErrorRed
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("transcript_pdf_cancel_button")
                    ) {
                        Text(
                            text = "Cancel",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // Step 5: Done -> preview first 10 lines + Save PDF & Share buttons
            if (state.status == TranscriptPdfStatus.DONE && state.previewLines.isNotEmpty()) {
                val partCount = state.generatedParts.size
                val fileSummary = if (partCount == 1) {
                    val part = state.generatedParts.first()
                    "${part.fileName} · ${part.pageCount} page${if (part.pageCount == 1) "" else "s"}"
                } else {
                    "$partCount PDF parts ready"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(16.dp)
                        .testTag("transcript_pdf_preview_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Preview",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "First ${state.previewLines.size} of ${state.totalPhraseCount} lines",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Text(
                        text = fileSummary,
                        fontSize = 12.sp,
                        color = Accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    HorizontalDivider(color = DividerColor)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        state.previewLines.forEach { line ->
                            Text(
                                text = line,
                                fontSize = 12.5.sp,
                                lineHeight = 17.sp,
                                fontFamily = FontFamily.SansSerif,
                                color = TextPrimary
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            controller.savePdfToDownloads { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        },
                        enabled = !state.isSaving,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Accent.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = TextPrimary),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("transcript_pdf_save_button")
                    ) {
                        if (state.isSaving) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = Accent,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save PDF", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Button(
                        onClick = {
                            controller.sharePdf(context) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("transcript_pdf_share_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    if (showAccuracySheet) {
        AccuracyPickerBottomSheet(
            modelManager = modelManager,
            selectedModelId = state.selectedModelId,
            downloadedModelIds = downloadedModelIds,
            downloadStates = modelDownloadStates,
            isAnyDownloadRunning = activeDownloadIds.isNotEmpty(),
            onSelectModel = { modelId ->
                controller.selectModel(modelId)
                showAccuracySheet = false
            },
            onDownloadModel = { modelId ->
                coroutineScope.launch {
                    modelManager.downloadModel(modelId, allowMobileData = true)
                    if (modelManager.isModelDownloaded(modelId)) {
                        controller.selectModel(modelId)
                    }
                }
            },
            onCancelDownload = { modelId -> modelManager.cancelDownload(modelId) },
            onDeleteModel = { modelId -> modelManager.deleteModel(modelId) },
            onDismiss = { showAccuracySheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccuracyPickerBottomSheet(
    modelManager: WhisperModelManager,
    selectedModelId: String,
    downloadedModelIds: Set<String>,
    downloadStates: Map<String, ModelDownloadState>,
    isAnyDownloadRunning: Boolean,
    onSelectModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onDismiss: () -> Unit
) {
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("transcript_pdf_accuracy_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Transcription accuracy",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("transcript_pdf_accuracy_sheet_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close accuracy picker",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            modelManager.availableModels.forEach { model ->
                val isSelected = model.id == selectedModelId
                val isDownloaded = model.id in downloadedModelIds
                val sizeBytes = modelManager.getModelSizeBytes(model.id)
                val sizeLabel = modelManager.formatModelSizeMb(
                    if (isDownloaded && sizeBytes > 0L) sizeBytes else model.estimatedSizeBytes
                )
                val activeState = downloadStates[model.id] ?: ModelDownloadState.Idle
                ModelSelectionCard(
                    model = model,
                    sizeLabel = sizeLabel,
                    isSelected = isSelected,
                    isDownloaded = isDownloaded,
                    downloadState = activeState,
                    isAnyDownloadRunning = isAnyDownloadRunning,
                    onSelect = {
                        if (isDownloaded) {
                            onSelectModel(model.id)
                        } else if (!isAnyDownloadRunning) {
                            onDownloadModel(model.id)
                        }
                    },
                    onDownload = { onDownloadModel(model.id) },
                    onCancelDownload = { onCancelDownload(model.id) },
                    onDelete = { onDeleteModel(model.id) }
                )
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
