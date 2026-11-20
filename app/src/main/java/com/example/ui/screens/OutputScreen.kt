package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.domain.job.JobDependencyMap
import com.example.domain.layout.SharpnessMeter
import com.example.domain.layout.SharpnessTipAction
import com.example.domain.model.AspectRatio
import com.example.domain.model.Background
import com.example.domain.model.EncodingQualityPreset
import com.example.domain.model.Layout
import com.example.domain.model.PerformanceMode
import com.example.domain.model.QueueMode
import com.example.domain.model.ScalerQuality
import com.example.domain.model.SharpeningMode
import com.example.domain.model.TranscriptionMode
import com.example.domain.model.VideoWindow
import com.example.domain.model.ZoomMode
import com.example.export.EncodingConfigHelper
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.AspectRatioSelector
import com.example.ui.components.CaptionsStatusBanner
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.PreparingSkeletonCard
import com.example.ui.components.SharpnessBadge
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
import com.example.ui.theme.Accent
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.DevicePerformance
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputScreen(
    viewModel: MainViewModel,
    isEditMode: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPreparing by viewModel.isPreparingQueue.collectAsState()
    val prepProgress by viewModel.prepProgressFraction.collectAsState()
    val prepMessage by viewModel.prepStatusMessage.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val addedToQueueJobId by viewModel.addedToQueueJobId.collectAsState()
    val queueJobs by viewModel.queueJobs.collectAsState()
    val downloadedModelIds by viewModel.whisperModelManager.downloadedModelIds.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()
    val prepState by viewModel.preparationState.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()

    var pendingEnqueueMode by remember { mutableStateOf<QueueMode?>(null) }
    var pendingModelPromptMode by remember { mutableStateOf<QueueMode?>(null) }
    var pendingDirectPreparePrompt by remember { mutableStateOf(false) }
    var promptNoticeOverride by remember { mutableStateOf<String?>(null) }
    val notificationPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        // Proceed cleanly whether granted or denied (background WorkManager job still works)
        pendingEnqueueMode?.let { mode ->
            pendingEnqueueMode = null
            viewModel.enqueueFromOutput(mode)
        }
    }

    fun proceedEnqueue(mode: QueueMode) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingEnqueueMode = mode
            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.enqueueFromOutput(mode)
        }
    }

    val currentJob = job ?: return
    val settings = currentJob.settings

    val allTranscriptsUpToDate = currentJob.clips.all { clip ->
        clip.transcriptHash == JobDependencyMap.computeTranscriptHash(currentJob.sourceUri, clip, settings) &&
            clip.sourceHash == JobDependencyMap.computeSourceHash(currentJob.sourceUri, clip)
    }

    fun triggerDirectPrepare() {
        val needsSpeech = settings.captionSettings.enabled || settings.zoomSettings.mode == ZoomMode.AUTO
        if (!needsSpeech || allTranscriptsUpToDate) {
            viewModel.prepareClipsAndOpenStudio()
            return
        }
        promptNoticeOverride = if (settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD) {
            viewModel.networkMonitor.checkOnlineAllowed(
                allowMobileData = settings.captionSettings.allowMobileData,
                actionLabel = "online transcription"
            )
        } else {
            null
        }
        pendingDirectPreparePrompt = true
    }

    fun triggerEnqueue(mode: QueueMode) {
        val needsSpeech = settings.captionSettings.enabled || settings.zoomSettings.mode == ZoomMode.AUTO
        if (!needsSpeech || allTranscriptsUpToDate) {
            proceedEnqueue(mode)
            return
        }
        promptNoticeOverride = if (settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD) {
            viewModel.networkMonitor.checkOnlineAllowed(
                allowMobileData = settings.captionSettings.allowMobileData,
                actionLabel = "online transcription"
            )
        } else {
            null
        }
        pendingModelPromptMode = mode
    }
    val audio = settings.audioSettings
    val is916 = settings.aspect == AspectRatio.NINE_SIXTEEN
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull()
    val activeLayout = activeClip?.layoutOverride ?: settings.layout
    val outDims = remember(settings.resolution, settings.aspect) {
        SharpnessMeter.outputDimensions(settings.resolution, settings.aspect)
    }
    val sharpness = remember(
        activeLayout,
        activeClip?.zoomMoments,
        currentJob.sourceWidth,
        currentJob.sourceHeight,
        outDims
    ) {
        SharpnessMeter.assess(
            layout = activeLayout,
            zoomMoments = activeClip?.zoomMoments ?: emptyList(),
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

    if (isPreparing) {
        BackHandler(enabled = true) {
            // Disabled while preparing; user can exit only via Cancel
        }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Ground)
                .padding(24.dp)
                .testTag("preparing_full_screen_overlay"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = "Preparing your clip",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("preparing_title")
                )
                PreparingSkeletonCard(
                    statusMessage = prepMessage ?: "Starting clip preparation...",
                    progressFraction = prepProgress
                )
                OutlinedButton(
                    onClick = { viewModel.cancelPreparation() },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Raised,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cancel_preparing_button")
                ) {
                    Text(
                        text = "Cancel",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }
        }
        return
    }

    val prepError = prepState as? MainViewModel.PreparationState.Error
    if (prepError != null) {
        BackHandler(enabled = true) { viewModel.dismissPreparationError() }
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(Ground)
                .padding(24.dp)
                .testTag("preparation_error_overlay"),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Surface)
                    .border(1.dp, ErrorRed.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Error,
                    contentDescription = null,
                    tint = ErrorRed,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = "Transcription failed",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = prepError.message,
                    fontSize = 13.sp,
                    color = TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.testTag("preparation_error_message")
                )
                Button(
                    onClick = { viewModel.retryPreparation() },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("retry_preparation_button")
                ) {
                    Text("Retry", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        viewModel.dismissPreparationError()
                        pendingDirectPreparePrompt = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("switch_engine_preparation_button")
                ) {
                    Text("Choose Online / On-device", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
                TextButton(
                    onClick = { viewModel.dismissPreparationError() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("dismiss_preparation_error_button")
                ) {
                    Text("Cancel", fontSize = 13.sp, color = TextSecondary)
                }
            }
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CaptionsStatusBanner(
            state = clipTranscriptionState,
            onRetry = { viewModel.retryCaptions() },
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp)
        )
        // PREVIEW AREA: >= 40% height, dynamically matches chosen aspect ratio
        AspectRatioPreviewContainer(
            aspect = settings.aspect,
            modifier = Modifier
                .weight(0.42f)
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            frameModifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF000000))
                .border(1.dp, Raised, RoundedCornerShape(16.dp))
                .testTag("output_preview_crop_area")
        ) {
            VideoPlayerView(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                modifier = Modifier.fillMaxSize()
            )
        }

        Spacer(Modifier.height(8.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Column(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SharpnessBadge(
                assessment = sharpness,
                onAction = { action ->
                    val targetLayout = when (action) {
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

            if (showScalerBanner) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .border(
                            width = 1.dp,
                            color = (if (isScalerDowngraded) AccentYellow else Accent).copy(alpha = 0.5f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("output_scaler_notice"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = if (isScalerDowngraded) {
                                "Basic scaling is on: pictures will look softer"
                            } else {
                                "High-quality scaling forced for this job"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isScalerDowngraded) AccentYellow else Accent
                        )
                        Text(
                            text = "Use high-quality scaling anyway",
                            fontSize = 12.sp,
                            color = TextPrimary
                        )
                    }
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

            AspectRatioSelector(
                selectedAspect = settings.aspect,
                onSelectAspect = { chosen -> viewModel.updateAspect(chosen) }
            )

            Text(
                text = "Export Resolution",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val resolutions = listOf("720p", "1080p", "1440p")
                resolutions.forEach { res ->
                    val isSelected = settings.resolution == res
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Raised else Ground)
                            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable { viewModel.updateSettings(settings.copy(resolution = res)) },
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

            // ENCODING QUALITY PRESETS (Standard / High / Max + conditional HEVC)
            Text(
                text = "Quality",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EncodingQualityPreset.entries.forEach { preset ->
                    val isSelected = settings.encodingQuality == preset
                    val bitrateBps = EncodingConfigHelper.computeTargetBitrateBps(
                        preset = preset,
                        outW = outDims.first,
                        outH = outDims.second,
                        frameRate = currentJob.sourceFrameRate,
                        useHevc = settings.useHevc && preset == EncodingQualityPreset.MAX
                    )
                    val mbpsText = EncodingConfigHelper.formatBitrateMbps(bitrateBps)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isSelected) Raised else Ground)
                            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable { viewModel.updateSettings(settings.copy(encodingQuality = preset)) }
                            .padding(vertical = 8.dp, horizontal = 6.dp)
                            .testTag("output_quality_${preset.name.lowercase()}"),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = preset.label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextPrimary
                        )
                        Text(
                            text = mbpsText,
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "HEVC (H.265)",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "H.265 saves space; older apps may not play it",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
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

            // SHARPENING CONTROL (Auto / Off / Custom slider 0..100%)
            Text(
                text = "Sharpening",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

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
                            .then(if (isSelected) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp)) else Modifier)
                            .clickable { viewModel.updateSettings(settings.copy(sharpeningMode = mode)) }
                            .testTag("output_sharpening_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.label,
                            fontSize = 13.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Accent else TextPrimary
                        )
                    }
                }
            }

            if (settings.sharpeningMode == SharpeningMode.CUSTOM) {
                DesignSystemSlider(
                    label = "Sharpening Strength",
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
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Basic framing (safe)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Crop & scale directly without layout shader, zoom, or blur",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = settings.basicFramingSafe,
                    onCheckedChange = { checked ->
                        viewModel.updateSettings(settings.copy(basicFramingSafe = checked))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Ground,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = Ground
                    ),
                    modifier = Modifier.testTag("output_basic_framing_safe_switch")
                )
            }

            // AUDIO SECTION (Single render pass via ClipAudioProcessor)
            Text(
                text = "Audio & Fade Transitions",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Normalize loudness",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "-14 LUFS K-weighted + -1 dBFS limiter",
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
                        uncheckedTrackColor = Ground
                    ),
                    modifier = Modifier.testTag("output_normalize_switch")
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
                        .clip(RoundedCornerShape(8.dp))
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

            DesignSystemSlider(
                label = "Fade in",
                value = audio.fadeInSec,
                onValueChange = { s ->
                    viewModel.updateJobAudioSettings { it.copy(fadeInSec = (s * 10f).roundToInt() / 10f) }
                },
                valueRange = 0f..1f,
                valueText = String.format("%.1fs", audio.fadeInSec)
            )

            DesignSystemSlider(
                label = "Fade out",
                value = audio.fadeOutSec,
                onValueChange = { s ->
                    viewModel.updateJobAudioSettings { it.copy(fadeOutSec = (s * 10f).roundToInt() / 10f) }
                },
                valueRange = 0f..1f,
                valueText = String.format("%.1fs", audio.fadeOutSec)
            )

            // Video fades (0.3s black video + audio envelope)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutputTogglePill(
                    label = "Fade in from black (0.3s)",
                    checked = audio.videoFadeInBlack,
                    onClick = { viewModel.updateJobAudioSettings { it.copy(videoFadeInBlack = !it.videoFadeInBlack) } },
                    modifier = Modifier.weight(1f).testTag("output_video_fade_in_switch")
                )
                OutputTogglePill(
                    label = "Fade out to black (0.3s)",
                    checked = audio.videoFadeOutBlack,
                    onClick = { viewModel.updateJobAudioSettings { it.copy(videoFadeOutBlack = !it.videoFadeOutBlack) } },
                    modifier = Modifier.weight(1f).testTag("output_video_fade_out_switch")
                )
            }

            if (!isEditMode) {
                Spacer(Modifier.height(2.dp))

                // SINGLE-VIDEO DIRECT FLOW & BATCH AUTO-EXPORT QUEUE ACTION
                Button(
                    onClick = { triggerDirectPrepare() },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("work_it_out_and_review_button")
                ) {
                    Icon(Icons.Default.FlashOn, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Work it out and review (${currentJob.clips.size} ${if (currentJob.clips.size == 1) "clip" else "clips"})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = { triggerEnqueue(QueueMode.AUTO_EXPORT) },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Raised,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("add_to_queue_auto_export_button")
                ) {
                    Icon(Icons.Default.PlaylistAddCheck, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Add to queue (auto-export)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }
        }
    }

    // "Added to queue" Modal Bottom Sheet
    if (addedToQueueJobId != null) {
        val addedJob = queueJobs.find { it.id == addedToQueueJobId }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { viewModel.dismissAddedToQueueSheet() },
            sheetState = sheetState,
            containerColor = Surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(28.dp)
                    )
                    Column {
                        Text(
                            text = "Added to queue",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (addedJob?.mode == QueueMode.AUTO_EXPORT) {
                                "Preparing and exporting automatically in the background."
                            } else {
                                "Preparing in the background — we'll notify you when ready for Studio."
                            },
                            fontSize = 13.sp,
                            color = TextSecondary
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Button(
                    onClick = { viewModel.startAnotherVideoFromQueueSheet() },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("added_sheet_start_another_button")
                ) {
                    Icon(Icons.Default.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Start another video", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = { viewModel.viewQueueFromAddedSheet() },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("added_sheet_view_queue_button")
                ) {
                    Icon(Icons.Default.Queue, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("View queue", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                }
            }
        }
    }

    if (pendingModelPromptMode != null || pendingDirectPreparePrompt) {
        val modelPromptSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val modelLabel = settings.captionSettings.quality.replaceFirstChar { it.uppercase() }
        val isModelReady = downloadedModelIds.contains(settings.captionSettings.quality)
        val resolvedNotice = promptNoticeOverride ?: if (settings.captionSettings.mode == TranscriptionMode.ONLINE_CLOUD) {
            "Choose Online (mobile data or Wi-Fi) or On-device Whisper before transcribing."
        } else if (isModelReady) {
            "Ready with On-device Whisper ($modelLabel), or switch to Online mode above."
        } else {
            "Selected Whisper model ($modelLabel) isn't downloaded yet. Download it below or switch to Online mode."
        }
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = {
                pendingModelPromptMode = null
                pendingDirectPreparePrompt = false
                promptNoticeOverride = null
            },
            sheetState = modelPromptSheetState,
            promptNotice = resolvedNotice,
            onContinuePendingAction = {
                val isDirect = pendingDirectPreparePrompt
                val mode = pendingModelPromptMode
                pendingDirectPreparePrompt = false
                pendingModelPromptMode = null
                promptNoticeOverride = null
                if (isDirect) {
                    viewModel.prepareClipsAndOpenStudio()
                } else if (mode != null) {
                    proceedEnqueue(mode)
                }
            },
            transcriptionMode = settings.captionSettings.mode,
            onSelectTranscriptionMode = { chosenMode ->
                viewModel.setTranscriptionMode(chosenMode)
                promptNoticeOverride = null
            },
            allowMobileData = settings.captionSettings.allowMobileData,
            onToggleAllowMobileData = { allowed ->
                viewModel.setAllowMobileData(allowed)
                if (allowed && viewModel.networkMonitor.isOnline()) {
                    promptNoticeOverride = null
                }
            },
            networkStatus = networkStatus,
            micDictationState = micDictationState,
            onStartMicDictation = { viewModel.startMicDictation(appendToCustomWords = true) },
            onStopMicDictation = { viewModel.stopMicDictation() },
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() }
        )
    }
}

@Composable
private fun OutputTogglePill(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (checked) Raised else Ground)
            .then(
                if (checked) Modifier.border(1.5.dp, Accent, RoundedCornerShape(10.dp))
                else Modifier.border(1.dp, DividerColor, RoundedCornerShape(10.dp))
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
            color = if (checked) Accent else TextPrimary,
            maxLines = 1
        )
    }
}
