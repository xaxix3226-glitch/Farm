package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.Layout
import com.example.domain.model.PerformanceMode
import com.example.domain.model.ProjectMode
import com.example.domain.model.ScalerQuality
import com.example.domain.model.SharpeningMode
import com.example.domain.model.VideoWindow
import com.example.export.EncodingConfigHelper
import com.example.export.ExportState
import com.example.export.QueueItemStatus
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.AspectRatioSelector
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.ExportDetailsSection
import com.example.ui.components.LayoutPreviewFrame
import com.example.ui.components.SharpnessBadge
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
import com.example.util.DevicePerformance
import com.example.util.ScreenWakeController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Export Step (Step 5 / 5):
 * Compact preview, resolution & quality selectors, loudness toggle, and pinned Add to queue / Export now buttons.
 */
@Composable
fun OutputScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val exportState by viewModel.exportState.collectAsState()
    val queueItems by viewModel.queueItems.collectAsState()
    val pendingDelete by viewModel.pendingMediaDelete.collectAsState()

    val isExporting = exportState is ExportState.Progress
    DisposableEffect(isExporting, context, view) {
        val window = ScreenWakeController.findActivityWindow(context)
        ScreenWakeController.setKeepScreenOn(view, window, isExporting)
        onDispose {
            ScreenWakeController.setKeepScreenOn(view, window, false)
        }
    }

    val scope = rememberCoroutineScope()
    var runLaterEnabled by remember { mutableStateOf(false) }
    var exportCooldownActive by remember { mutableStateOf(false) }
    var showNotificationRationale by remember { mutableStateOf(false) }

    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.onNotificationPermissionResult(granted)
        viewModel.exportCurrentJobWithWorker(runLater = false)
    }

    val deletePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val ok = result.resultCode == Activity.RESULT_OK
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
                source = "OutputScreen",
                throwable = e,
                userMessage = "Could not open delete confirmation: ${e.localizedMessage}"
            )
            viewModel.onMediaDeletePermissionResult(false)
        }
    }

    fun startExportCooldown() {
        exportCooldownActive = true
        scope.launch {
            delay(1000L)
            exportCooldownActive = false
        }
    }

    fun triggerExport(runLater: Boolean) {
        if (exportCooldownActive) return
        startExportCooldown()
        if (runLater) {
            viewModel.exportCurrentJobWithWorker(runLater = true)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            showNotificationRationale = true
        } else {
            viewModel.exportCurrentJobWithWorker(runLater = false)
        }
    }

    val currentJob = job ?: return
    val settings = currentJob.settings
    val audio = settings.audioSettings
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull()
    val activeLayout = activeClip?.layoutOverride ?: settings.layout
    val activeOverrides = activeClip?.captionStyleOverrides ?: currentJob.captionStyleOverrides ?: settings.captionStyleOverrides
    val resolvedTemplateId = activeOverrides.templateId ?: settings.captionSettings.templateId
    val captionTemplate = remember(resolvedTemplateId) {
        BuiltInTemplates.getById(resolvedTemplateId)
    }
    val previewTimeMs = if (activeClip != null) (currentPositionMs - activeClip.startMs).coerceAtLeast(0L) else 0L

    val outDims = remember(settings.resolution, settings.aspect, settings.preserveSourceAspect, currentJob.sourceWidth, currentJob.sourceHeight) {
        if (settings.preserveSourceAspect) {
            SharpnessMeter.outputDimensionsForSource(settings.resolution, currentJob.sourceWidth, currentJob.sourceHeight, settings.aspect)
        } else {
            SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)
        }
    }
    val sharpness = remember(
        activeLayout,
        currentJob.sourceWidth,
        currentJob.sourceHeight,
        outDims
    ) {
        SharpnessMeter.assess(
            layout = activeLayout,
            srcW = currentJob.sourceWidth,
            srcH = currentJob.sourceHeight,
            outW = outDims.first,
            outH = outDims.second
        )
    }
    val scalerResolution = remember(context, settings.performanceMode) {
        DevicePerformance.resolveScalerQuality(context, settings.performanceMode)
    }
    var priorDowngradedMode by remember(currentJob.id) { mutableStateOf<PerformanceMode?>(null) }
    val isScalerDowngraded = scalerResolution.quality == ScalerQuality.STANDARD
    val isForcedHighFromDowngrade = settings.performanceMode == PerformanceMode.HIGH &&
        (priorDowngradedMode != null || DevicePerformance.isWeakDevice(context))
    val showScalerBanner = isScalerDowngraded || isForcedHighFromDowngrade
    val hasHardwareHevc = remember { DevicePerformance.isHardwareHevcEncoderAvailable() }
    var showAdvanced by remember { mutableStateOf(false) }

    val availableOutputs = remember(activeClip?.outputs) {
        activeClip?.outputs?.filter { !it.fileDeleted }.orEmpty()
    }
    val latestOutput = availableOutputs.lastOrNull()
    val hasTranscriptWords = activeClip?.words?.any { !it.outsideClip } == true
    val sourceMinDim = minOf(currentJob.sourceWidth, currentJob.sourceHeight)
    val jobQueueCount = queueItems.count {
        it.jobId == currentJob.id && (it.status == QueueItemStatus.QUEUED || it.status == QueueItemStatus.RUNNING)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .navigationBarsPadding()
            .testTag("output_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CaptionsStatusBanner(
            state = clipTranscriptionState,
            onRetry = { viewModel.retryCaptions() },
            onOpenSettings = { viewModel.openSettings() },
            onUseOnDevice = { viewModel.switchToOnDeviceTranscription() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
        )

        // 1. COMPACT CENTERED PREVIEW (~36% height)
        val outputPreviewAspect = if (currentJob.mode == ProjectMode.PODCAST && currentJob.sourceWidth > 0 && currentJob.sourceHeight > 0) {
            AspectRatio.fromDimensions(currentJob.sourceWidth, currentJob.sourceHeight)
        } else {
            settings.aspect
        }
        AspectRatioPreviewContainer(
            aspect = outputPreviewAspect,
            modifier = Modifier
                .weight(0.36f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            frameModifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.Black)
                .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                .testTag("output_preview_crop_area")
        ) {
            var sampledLuminance by remember(activeClip?.id) { mutableStateOf<Float?>(null) }
            val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.captionSettings.autoContrast
            val resolvedPosX = activeOverrides.positionX ?: settings.captionSettings.positionX
            val resolvedPosY = activeOverrides.positionY ?: captionTemplate.defaultPositionY ?: settings.captionSettings.positionY

            LayoutPreviewFrame(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                sourceUri = currentJob.sourceUri,
                thumbnailRepository = viewModel.thumbnailRepository,
                layout = activeLayout,
                sourceWidth = currentJob.sourceWidth,
                sourceHeight = currentJob.sourceHeight,
                aspect = settings.aspect,
                isPlaying = isPlaying,
                currentPositionMs = currentPositionMs,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                sampleAutoContrastLuminance = resolvedAutoContrast,
                captionPosX = resolvedPosX,
                captionPosY = resolvedPosY,
                onSampledLuminance = { sampledLuminance = it },
                modifier = Modifier.fillMaxSize()
            )

            val hasActiveHook = activeClip?.hookTitle?.enabled == true && activeClip.hookTitle.text.isNotBlank()
            if (activeClip != null && (settings.captionSettings.enabled || hasActiveHook)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    CaptionRenderer.drawCaptions(
                        context = context,
                        canvas = drawContext.canvas.nativeCanvas,
                        words = activeClip.words,
                        template = captionTemplate,
                        settings = settings.captionSettings,
                        timeMs = previewTimeMs,
                        frameW = size.width.toInt(),
                        frameH = size.height.toInt(),
                        manualBreaks = activeClip.manualBreaks,
                        overrides = activeOverrides,
                        hookTitle = activeClip.hookTitle,
                        backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null,
                        clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(100L)
                    )
                }
            }
        }

        // 2. SCROLLABLE EXPORT CONTROLS (~64% height)
        Column(
            modifier = Modifier
                .weight(0.64f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // EXPORT SUMMARY LIST CARD (Jump-back rows)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .padding(12.dp)
                    .testTag("output_summary_card"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "EXPORT SUMMARY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )

                val cutLabel = if (activeClip != null) "${com.example.util.TimeUtil.formatMs(activeClip.startMs)} - ${com.example.util.TimeUtil.formatMs(activeClip.endMs)}" else "Full video"
                val captionsLabel = if (settings.captionSettings.enabled) captionTemplate.name else "Disabled"
                val layoutLabel = "${settings.aspect.label} | ${activeLayout.javaClass.simpleName.replace("Canvas", "Fill").replace("Fit", "Blur")}"
                val cleanAudioLabel = settings.audioSettings.cleanAudioMode.ifBlank { if (settings.audioSettings.cleanAudio) "Light" else "Off" }

                if (currentJob.mode == ProjectMode.PODCAST) {
                    ExportSummaryRow(
                        label = "Cut",
                        value = cutLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CUT) },
                        testTag = "summary_row_cut"
                    )
                    ExportSummaryRow(
                        label = "Transcribe",
                        value = captionsLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CAPTIONS) },
                        testTag = "summary_row_captions"
                    )
                    ExportSummaryRow(
                        label = "Template",
                        value = "Original wide (uncropped)",
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.PODCAST_TEMPLATE) },
                        testTag = "summary_row_layout"
                    )
                    ExportSummaryRow(
                        label = "Clean audio",
                        value = cleanAudioLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CUT) },
                        testTag = "summary_row_clean_audio"
                    )
                } else {
                    ExportSummaryRow(
                        label = "Cut",
                        value = cutLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CUT) },
                        testTag = "summary_row_cut"
                    )
                    ExportSummaryRow(
                        label = "Captions",
                        value = captionsLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CAPTIONS) },
                        testTag = "summary_row_captions"
                    )
                    ExportSummaryRow(
                        label = "Layout",
                        value = layoutLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.LAYOUT) },
                        testTag = "summary_row_layout"
                    )
                    ExportSummaryRow(
                        label = "Clean audio",
                        value = cleanAudioLabel,
                        onClick = { viewModel.goToStep(com.example.domain.model.WizardStep.CUT) },
                        testTag = "summary_row_clean_audio"
                    )
                }
            }
            if (sourceMinDim in 1 until 720 && settings.aspect.height > settings.aspect.width) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Amber.copy(alpha = 0.14f))
                        .border(1.dp, Amber.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("output_low_res_warning"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Amber,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Source is ${sourceMinDim}p. A vertical crop will look soft.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = Amber
                    )
                }
            }

            SharpnessBadge(
                assessment = sharpness,
                onAction = { action ->
                    val targetLayout = when (action) {
                        SharpnessTipAction.ResetToFitted -> (activeLayout as? Layout.Canvas)?.let {
                            it.copy(window = it.window.copy(scale = 1.0f, panX = 0.5f, panY = 0.5f))
                        } ?: Layout.Canvas()
                        SharpnessTipAction.SwitchToFitBlur -> Layout.Fit(
                            window = VideoWindow(heightPct = 56f, positionY = 0.5f, cornerRadiusDp = 16f),
                            background = Background.Blur(0.6f)
                        )
                        SharpnessTipAction.SwitchToSplit -> Layout.Split()
                    }
                    if (activeClip != null) {
                        viewModel.resetClipLayoutToDefault(activeClip.id)
                    }
                    viewModel.updateSettings(settings.copy(layout = targetLayout))
                },
                modifier = Modifier.fillMaxWidth()
            )

            // RESOLUTION
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "RESOLUTION",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("720p", "1080p", "1440p").forEach { res ->
                        val isSelected = settings.resolution == res
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Raised else Color.Transparent)
                                .then(
                                    if (isSelected) Modifier.border(1.dp, Accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                    else Modifier
                                )
                                .clickable { viewModel.updateSettings(settings.copy(resolution = res)) }
                                .testTag("output_resolution_$res"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = res,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Accent else TextPrimary
                            )
                        }
                    }
                }
            }

            // QUALITY
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "QUALITY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextSecondary,
                    letterSpacing = 1.sp
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    EncodingQualityPreset.entries.forEach { preset ->
                        val isSelected = settings.encodingQuality == preset
                        val mbpsTag = when (preset) {
                            EncodingQualityPreset.STANDARD -> "Standard · 8"
                            EncodingQualityPreset.HIGH -> "High · 14"
                            EncodingQualityPreset.MAX -> "Max · 20"
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) Raised else Color.Transparent)
                                .then(
                                    if (isSelected) Modifier.border(1.dp, Accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                                    else Modifier
                                )
                                .clickable { viewModel.updateSettings(settings.copy(encodingQuality = preset)) }
                                .testTag("output_quality_${preset.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mbpsTag,
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) Accent else TextPrimary
                            )
                        }
                    }
                }
            }

            // NORMALIZE LOUDNESS TOGGLE
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .clickable {
                        viewModel.updateJobAudioSettings { it.copy(normalizeLoudness = !it.normalizeLoudness) }
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Normalize loudness",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "-14 LUFS social target + limiter",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = audio.normalizeLoudness,
                    onCheckedChange = { enabled ->
                        viewModel.updateJobAudioSettings { it.copy(normalizeLoudness = enabled) }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("output_normalize_switch")
                )
            }

            // COLLAPSIBLE ADVANCED OPTIONS
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "More options",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Icon(
                        imageVector = if (showAdvanced) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showAdvanced) "Collapse options" else "Expand options",
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showAdvanced) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (currentJob.mode != ProjectMode.PODCAST) {
                            AspectRatioSelector(
                                selectedAspect = settings.aspect,
                                onSelectAspect = { chosen -> viewModel.updateAspect(chosen) }
                            )
                        }

                        if (showScalerBanner) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Raised)
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("output_scaler_notice"),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (isScalerDowngraded) "Force high-quality scaling" else "High-quality scaling active",
                                    fontSize = 12.sp,
                                    color = TextPrimary,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(
                                    checked = !isScalerDowngraded,
                                    onCheckedChange = { forceHigh ->
                                        if (forceHigh) {
                                            priorDowngradedMode = settings.performanceMode
                                            viewModel.updateSettings(settings.copy(performanceMode = PerformanceMode.HIGH))
                                        } else {
                                            val restoreMode = priorDowngradedMode?.takeIf { it != PerformanceMode.HIGH }
                                                ?: PerformanceMode.AUTO
                                            priorDowngradedMode = null
                                            viewModel.updateSettings(settings.copy(performanceMode = restoreMode))
                                        }
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Ground,
                                        checkedTrackColor = Accent,
                                        uncheckedThumbColor = TextSecondary,
                                        uncheckedTrackColor = Ground
                                    ),
                                    modifier = Modifier.testTag("output_force_high_scaler_switch")
                                )
                            }
                        }

                        if (settings.encodingQuality == EncodingQualityPreset.MAX && hasHardwareHevc) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Raised)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("HEVC (H.265)", fontSize = 13.sp, color = TextPrimary)
                                Switch(
                                    checked = settings.useHevc,
                                    onCheckedChange = { checked ->
                                        viewModel.updateSettings(settings.copy(useHevc = checked))
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = Ground,
                                        checkedTrackColor = Accent,
                                        uncheckedThumbColor = TextSecondary,
                                        uncheckedTrackColor = Ground
                                    ),
                                    modifier = Modifier.testTag("output_hevc_switch")
                                )
                            }
                        }

                        Text("Sharpening", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextSecondary)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            SharpeningMode.entries.forEach { mode ->
                                val isSelected = settings.sharpeningMode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(if (isSelected) Raised else Ground)
                                        .then(
                                            if (isSelected) Modifier.border(1.dp, Accent, RoundedCornerShape(10.dp))
                                            else Modifier.border(1.dp, DividerColor, RoundedCornerShape(10.dp))
                                        )
                                        .clickable { viewModel.updateSettings(settings.copy(sharpeningMode = mode)) }
                                        .testTag("output_sharpening_${mode.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = mode.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Accent else TextPrimary
                                    )
                                }
                            }
                        }

                        if (settings.sharpeningMode == SharpeningMode.CUSTOM) {
                            DesignSystemSlider(
                                label = "Strength",
                                value = settings.sharpeningCustomPct,
                                onValueChange = { pct ->
                                    viewModel.updateSettings(
                                        settings.copy(sharpeningCustomPct = (pct / 5f).roundToInt() * 5f)
                                    )
                                },
                                valueRange = 0f..100f,
                                valueText = "${settings.sharpeningCustomPct.roundToInt()}%",
                                modifier = Modifier.testTag("output_sharpening_slider")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .height(40.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (audio.muted) Accent else Raised)
                                    .clickable { viewModel.updateJobAudioSettings { it.copy(muted = !it.muted) } }
                                    .padding(horizontal = 10.dp)
                                    .testTag("output_mute_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(
                                        imageVector = if (audio.muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                        contentDescription = if (audio.muted) "Unmute" else "Mute",
                                        tint = if (audio.muted) OnAccent else TextPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (audio.muted) "Muted" else "Mute",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (audio.muted) OnAccent else TextPrimary
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                DesignSystemSlider(
                                    label = "Volume",
                                    value = audio.volumePct,
                                    onValueChange = { v ->
                                        viewModel.updateJobAudioSettings { it.copy(volumePct = (v / 5f).roundToInt() * 5f, muted = false) }
                                    },
                                    valueRange = 0f..200f,
                                    valueText = "${audio.volumePct.roundToInt()}%"
                                )
                            }
                        }
                    }
                }
            }

            // ACTIVE EXPORT PROGRESS / ERROR / COMPLETED RESULT
            when (val exState = exportState) {
                is ExportState.Progress -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Surface)
                            .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("output_export_progress_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val pct = exState.totalProgressPercent.coerceIn(0, 100)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = exState.statusMessage.ifBlank { "Exporting clip ${exState.currentClipIndex} of ${exState.totalClips}..." },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "$pct%",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = Accent
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (pct / 100f).coerceIn(0f, 1f) },
                            color = Accent,
                            trackColor = Raised,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                        )
                        OutlinedButton(
                            onClick = { viewModel.cancelExport() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("output_cancel_export_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Cancel Export", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                }

                is ExportState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(ErrorRed.copy(alpha = 0.12f))
                            .border(1.dp, ErrorRed.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                            .testTag("output_export_error_card"),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Error, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(20.dp))
                            Text(
                                text = exState.message,
                                fontSize = 13.sp,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Button(
                            onClick = { triggerExport(runLater = false) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("output_retry_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Retry Export", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                else -> Unit
            }

            if (jobQueueCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .clickable { viewModel.openQueue() }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("output_view_queue_banner"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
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
                            text = "$jobQueueCount clip${if (jobQueueCount == 1) "" else "s"} in background Queue",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary
                        )
                    }
                    Text(
                        text = "Open Queue",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent
                    )
                }
            }

            // Exported Result Actions + Details
            val completedUri = latestOutput?.uriString
            val detailsToShow = latestOutput?.exportDetails
            if (completedUri != null || detailsToShow != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Surface)
                        .border(1.dp, Accent.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                        .padding(14.dp)
                        .testTag("output_completed_card"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Saved to Movies/Clip Farm",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    if (completedUri != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    try {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(Uri.parse(completedUri), "video/*")
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(intent)
                                    } catch (e: Exception) {
                                        AppErrorReporter.report("OutputScreen", e, "Could not open exported video: ${e.localizedMessage}")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("output_open_video_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Play", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }

                            OutlinedButton(
                                onClick = {
                                    try {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "video/*"
                                            putExtra(Intent.EXTRA_STREAM, Uri.parse(completedUri))
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Share clip"))
                                    } catch (e: Exception) {
                                        AppErrorReporter.report("OutputScreen", e, "Could not share exported video: ${e.localizedMessage}")
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("output_share_video_button")
                            ) {
                                Icon(Icons.Default.Share, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Share", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }

                            OutlinedButton(
                                onClick = { viewModel.deleteSingleExportedUri(completedUri) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("output_delete_video_button")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete exported video", tint = ErrorRed, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    if (activeClip != null && hasTranscriptWords) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { viewModel.exportClipSrt(activeClip.id) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("output_export_srt_button")
                            ) {
                                Icon(Icons.Default.Subtitles, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Export SRT", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                            OutlinedButton(
                                onClick = { viewModel.copyClipTranscript(activeClip.id) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("output_copy_transcript_button")
                            ) {
                                Text("Copy text", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                        }
                    }

                    if (detailsToShow != null) {
                        ExportDetailsSection(details = detailsToShow)
                    }

                    if (!currentJob.sourceFindClipsJobId.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { viewModel.backToFindClipsResultsFromWorkflow() },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("output_back_to_find_clips_button")
                        ) {
                            Text(
                                text = "Back to Find Clips results",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        }
                    }
                }
            } else if (activeClip != null && hasTranscriptWords) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.exportClipSrt(activeClip.id) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("output_export_srt_button")
                    ) {
                        Icon(Icons.Default.Subtitles, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export SRT", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                    OutlinedButton(
                        onClick = { viewModel.copyClipTranscript(activeClip.id) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("output_copy_transcript_button")
                    ) {
                        Text("Copy text", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
            }
        }

        // 3. BOTTOM PINNED CONTROLS: Run later switch beside Export button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Ground)
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("output_bottom_actions"),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .height(52.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Surface)
                    .border(
                        width = 1.dp,
                        color = if (runLaterEnabled) Accent.copy(alpha = 0.7f) else DividerColor,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { runLaterEnabled = !runLaterEnabled }
                    .padding(horizontal = 12.dp)
                    .testTag("output_run_later_row"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Run later",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (runLaterEnabled) Accent else TextPrimary
                )
                Switch(
                    checked = runLaterEnabled,
                    onCheckedChange = { runLaterEnabled = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Raised
                    ),
                    modifier = Modifier.testTag("output_run_later_switch")
                )
            }

            Button(
                onClick = { triggerExport(runLater = runLaterEnabled) },
                enabled = !isExporting && !exportCooldownActive && currentJob.clips.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent,
                    disabledContainerColor = Raised,
                    disabledContentColor = TextSecondary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(52.dp)
                    .testTag("output_export_button")
            ) {
                Text(
                    text = when {
                        isExporting -> "Exporting..."
                        exportCooldownActive -> "Added..."
                        else -> "Export"
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    if (showNotificationRationale) {
        AlertDialog(
            onDismissRequest = {
                showNotificationRationale = false
                viewModel.onNotificationPermissionResult(false)
                viewModel.exportCurrentJobWithWorker(runLater = false)
            },
            title = {
                Text(
                    text = "Show export progress notification?",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = "Allow notifications so Clip Farm can show live progress and a Cancel button while exporting in the background. If you skip, your export still runs and progress shows inside the app.",
                    fontSize = 14.sp,
                    color = TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNotificationRationale = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.exportCurrentJobWithWorker(runLater = false)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("notification_rationale_allow_button")
                ) {
                    Text("Allow notifications", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showNotificationRationale = false
                        viewModel.onNotificationPermissionResult(false)
                        viewModel.exportCurrentJobWithWorker(runLater = false)
                    },
                    modifier = Modifier.testTag("notification_rationale_skip_button")
                ) {
                    Text("Continue in app", color = TextSecondary)
                }
            },
            containerColor = Surface,
            modifier = Modifier.testTag("notification_rationale_dialog")
        )
    }
}

@Composable
private fun ExportSummaryRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = TextSecondary)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(text = value, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = TextPrimary)
            Icon(imageVector = Icons.Default.PlayArrow, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(14.dp))
        }
    }
}
