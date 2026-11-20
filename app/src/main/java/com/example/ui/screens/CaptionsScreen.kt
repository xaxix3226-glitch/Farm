package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.model.TranscriptionMode
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.DesignSystemSlider
import com.example.ui.components.TranscriptionSettingsSheet
import com.example.ui.components.VideoPlayerView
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

/**
 * Captions Step (Wizard Step 3):
 * - Live preview over 40% height
 * - Captions On / Off switch
 * - Online (Mobile Data & Wi-Fi) vs On-Device Whisper mode & quality
 * - Custom words input + online microphone dictation
 * - Default caption sync slider (-300 to +300 ms)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CaptionsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val downloadedModelIds by viewModel.whisperModelManager.downloadedModelIds.collectAsState()
    val networkStatus by viewModel.networkStatus.collectAsState()
    val micDictationState by viewModel.micDictationState.collectAsState()
    val clipTranscriptionState by viewModel.clipTranscriptionState.collectAsState()
    val pendingTranscriptionRequest by viewModel.pendingTranscriptionRequest.collectAsState()

    val currentJob = job ?: return
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId } ?: currentJob.clips.firstOrNull() ?: return
    val settings = currentJob.settings.captionSettings

    var showTranscriptionSheet by remember { mutableStateOf(false) }
    val transcriptionSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var micPermissionError by remember { mutableStateOf<String?>(null) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionError = null
            viewModel.startMicDictation(appendToCustomWords = true)
        } else {
            micPermissionError = "Microphone permission is needed for online voice input."
        }
    }

    fun onMicButtonClick() {
        if (micDictationState is MainViewModel.MicDictationState.Listening) {
            viewModel.stopMicDictation()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            micPermissionError = null
            viewModel.startMicDictation(appendToCustomWords = true)
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    LaunchedEffect(settings.quality) {
        if (viewModel.whisperModelManager.selectedModelId.value != settings.quality) {
            viewModel.whisperModelManager.selectModel(settings.quality)
        }
    }

    val visibleRealWords = remember(activeClip.words) {
        activeClip.words.filter { !it.outsideClip }
    }
    val hasRealWords = visibleRealWords.isNotEmpty()
    val previewTimeMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // PREVIEW AREA (At least 40% of height)
        AspectRatioPreviewContainer(
            aspect = currentJob.settings.aspect,
            modifier = Modifier
                .weight(0.45f)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            frameModifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF000000))
                .border(1.dp, Raised, RoundedCornerShape(16.dp))
        ) {
            VideoPlayerView(
                exoPlayer = viewModel.clipPlayer.exoPlayer,
                isPlaying = isPlaying,
                onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                modifier = Modifier.fillMaxSize()
            )

            // Render real captions only (never sample placeholder text)
            if (settings.enabled && hasRealWords) {
                val template = remember(settings.templateId) {
                    BuiltInTemplates.getById(settings.templateId)
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    CaptionRenderer.drawCaptions(
                        context = context,
                        canvas = drawContext.canvas.nativeCanvas,
                        words = activeClip.words,
                        template = template,
                        settings = settings,
                        timeMs = previewTimeMs,
                        frameW = size.width.toInt(),
                        frameH = size.height.toInt(),
                        overrides = currentJob.settings.captionStyleOverrides
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))

        // ONE ROUNDED SURFACE PANEL BELOW PREVIEW
        Box(
            modifier = Modifier
                .weight(0.55f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Surface)
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ROW 1: Captions On / Off Switch
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Generate Captions",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        val subtitleText = when {
                            !settings.enabled -> "Captions disabled for export"
                            settings.mode == TranscriptionMode.ONLINE_CLOUD && !networkStatus.isOnline ->
                                "Offline — connect mobile data or Wi-Fi"
                            settings.mode == TranscriptionMode.ONLINE_CLOUD && networkStatus.isCellular && !settings.allowMobileData ->
                                "Mobile data off — enable in Network settings"
                            settings.mode == TranscriptionMode.ONLINE_CLOUD ->
                                "Online transcription via ${networkStatus.label}"
                            else -> "On-device Whisper transcription"
                        }
                        Text(
                            text = subtitleText,
                            fontSize = 12.sp,
                            color = if (settings.enabled && settings.mode == TranscriptionMode.ONLINE_CLOUD && !networkStatus.isOnline) Amber else TextSecondary
                        )
                    }

                    Switch(
                        checked = settings.enabled,
                        onCheckedChange = { viewModel.toggleCaptions(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Raised
                        ),
                        modifier = Modifier.testTag("captions_enabled_switch")
                    )
                }

                if (settings.enabled) {
                    // ROW 2: Engine Mode + Status Sheet Trigger
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val isOnlineMode = settings.mode == TranscriptionMode.ONLINE_CLOUD
                        val isSelectedModelDownloaded = downloadedModelIds.contains(settings.quality)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Transcription Engine",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )

                            val pillIcon = when {
                                isOnlineMode -> when (networkStatus) {
                                    NetworkStatus.ONLINE_WIFI -> Icons.Default.Wifi
                                    NetworkStatus.ONLINE_CELLULAR -> Icons.Default.SignalCellularAlt
                                    NetworkStatus.ONLINE_OTHER -> Icons.Default.Cloud
                                    NetworkStatus.OFFLINE -> Icons.Default.CloudOff
                                }
                                isSelectedModelDownloaded -> Icons.Default.CheckCircle
                                else -> Icons.Default.CloudDownload
                            }
                            val pillLabel = when {
                                isOnlineMode -> "Online • ${networkStatus.label}"
                                isSelectedModelDownloaded -> "Ready • Models"
                                else -> "Download model"
                            }
                            val pillTint = when {
                                isOnlineMode && !networkStatus.isOnline -> ErrorRed
                                isOnlineMode && networkStatus.isCellular && !settings.allowMobileData -> Amber
                                else -> Accent
                            }

                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Raised)
                                    .clickable { showTranscriptionSheet = true }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("manage_whisper_models_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = pillIcon,
                                    contentDescription = "Manage transcription network and models",
                                    tint = pillTint,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = pillLabel,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isOnlineMode && !networkStatus.isOnline) ErrorRed else TextPrimary
                                )
                            }
                        }

                        // Mode toggle: Online (Mobile Data) vs On-Device
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Raised)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val modeChoices = listOf(
                                TranscriptionMode.ONLINE_CLOUD to "Online (Mobile Data)",
                                TranscriptionMode.ON_DEVICE_WHISPER to "On-Device Model"
                            )
                            modeChoices.forEach { (mode, label) ->
                                val isSel = settings.mode == mode
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSel) Surface else Color.Transparent)
                                        .clickable {
                                            viewModel.setTranscriptionMode(mode)
                                            if (mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                                !downloadedModelIds.contains(settings.quality)
                                            ) {
                                                showTranscriptionSheet = true
                                            }
                                        }
                                        .testTag("caption_mode_${mode.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSel) Accent else TextSecondary
                                    )
                                }
                            }
                        }

                        // Whisper quality tier selector (for On-Device mode or preset configuration)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Raised)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val qualityOptions = listOf("fast" to "Fast", "accurate" to "Accurate", "best" to "Best")
                            qualityOptions.forEach { (key, label) ->
                                val isSelected = settings.quality == key
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (isSelected) Surface else Color.Transparent)
                                        .clickable {
                                            viewModel.selectWhisperModel(key)
                                            if (settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                                !downloadedModelIds.contains(key)
                                            ) {
                                                showTranscriptionSheet = true
                                            }
                                        }
                                        .testTag("quality_option_$key"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Accent else TextSecondary
                                    )
                                }
                            }
                        }

                        // Real Transcript Preview / Generate / Retry Card
                        when (val txState = clipTranscriptionState) {
                            is MainViewModel.ClipTranscriptionState.Running -> {
                                val pct = (txState.progress * 100f).toInt().coerceIn(0, 100)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Raised)
                                        .padding(12.dp)
                                        .testTag("captions_transcribing_indicator"),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        CircularProgressIndicator(
                                            color = Accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Transcribing $pct% (clip ${txState.clipIndex} of ${txState.totalClips})",
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = TextPrimary
                                            )
                                            Text(
                                                text = txState.modeLabel,
                                                fontSize = 11.sp,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    LinearProgressIndicator(
                                        progress = { txState.progress.coerceIn(0f, 1f) },
                                        color = Accent,
                                        trackColor = Surface,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                    )
                                }
                            }
                            is MainViewModel.ClipTranscriptionState.Error -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Raised)
                                        .border(1.dp, ErrorRed.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                                        .padding(12.dp)
                                        .testTag("captions_transcription_error_card"),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Error,
                                            contentDescription = null,
                                            tint = ErrorRed,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = txState.message,
                                            fontSize = 12.sp,
                                            color = TextPrimary,
                                            lineHeight = 16.sp,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = { viewModel.retryCaptions() },
                                            shape = RoundedCornerShape(10.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("captions_retry_button")
                                        ) {
                                            Text("Retry", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                viewModel.clearClipTranscriptionError()
                                                viewModel.requestTranscriptionChooser(
                                                    MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                                    activeClip.id
                                                )
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(48.dp)
                                                .testTag("captions_switch_engine_button")
                                        ) {
                                            Text("Choose engine", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                        }
                                    }
                                }
                            }
                            else -> {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Raised)
                                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = when {
                                            hasRealWords -> "Captions ready: ${visibleRealWords.size} words"
                                            txState is MainViewModel.ClipTranscriptionState.Success ->
                                                if (txState.totalJobWords > 0) "Captions ready: ${txState.totalJobWords} words"
                                                else "Captions ready: 0 words"
                                            settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                                !downloadedModelIds.contains(settings.quality) ->
                                                "Download selected model to transcribe"
                                            else -> "Captions not generated yet"
                                        },
                                        fontSize = 12.sp,
                                        color = if (hasRealWords || txState is MainViewModel.ClipTranscriptionState.Success) Accent else TextSecondary,
                                        fontWeight = if (hasRealWords || txState is MainViewModel.ClipTranscriptionState.Success) FontWeight.SemiBold else FontWeight.Normal,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp).testTag("captions_status_summary_text")
                                    )
                                    Button(
                                        onClick = {
                                            if (settings.mode == TranscriptionMode.ON_DEVICE_WHISPER &&
                                                !downloadedModelIds.contains(settings.quality)
                                            ) {
                                                viewModel.requestTranscriptionChooser(
                                                    MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP,
                                                    activeClip.id
                                                )
                                            } else {
                                                viewModel.retryCaptions()
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("captions_retry_button")
                                    ) {
                                        Text(
                                            text = "Retry",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ROW 3: Custom Words Input + Online Mic Dictation
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Custom Words (Names, Brands, Slang)",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )
                            Text(
                                text = "Mic goes online",
                                fontSize = 11.sp,
                                color = Accent
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = currentJob.settings.customWords,
                                onValueChange = { viewModel.setCustomWords(it) },
                                placeholder = { Text("e.g. OpenAI, Kubernetes, TikTok", color = TextSecondary, fontSize = 13.sp) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary,
                                    focusedBorderColor = Accent,
                                    unfocusedBorderColor = Raised,
                                    focusedContainerColor = Raised,
                                    unfocusedContainerColor = Raised
                                ),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp)
                                    .testTag("custom_words_input")
                            )

                            val isListening = micDictationState is MainViewModel.MicDictationState.Listening
                            val isProcessingMic = micDictationState is MainViewModel.MicDictationState.ProcessingOnline
                            IconButton(
                                onClick = { onMicButtonClick() },
                                enabled = !isProcessingMic,
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isListening) ErrorRed else Raised)
                                    .testTag("captions_mic_dictate_button")
                            ) {
                                when {
                                    isProcessingMic -> CircularProgressIndicator(
                                        color = Accent,
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp
                                    )
                                    isListening -> Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = "Stop microphone dictation",
                                        tint = OnAccent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    else -> Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Speak custom words via online microphone",
                                        tint = Accent,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }

                        if (micPermissionError != null) {
                            Text(micPermissionError!!, fontSize = 11.sp, color = ErrorRed)
                        }
                        when (val ms = micDictationState) {
                            is MainViewModel.MicDictationState.Listening -> {
                                Text(ms.prompt, fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Medium)
                            }
                            is MainViewModel.MicDictationState.ProcessingOnline -> {
                                Text("Transcribing mic audio online (${networkStatus.label})...", fontSize = 11.sp, color = Accent)
                            }
                            is MainViewModel.MicDictationState.Error -> {
                                Text(
                                    text = ms.message,
                                    fontSize = 11.sp,
                                    color = ErrorRed,
                                    modifier = Modifier.testTag("captions_mic_error_text")
                                )
                            }
                            is MainViewModel.MicDictationState.Success -> {
                                Text("Added from mic: ${ms.text}", fontSize = 11.sp, color = Accent)
                            }
                            MainViewModel.MicDictationState.Idle -> Unit
                        }
                    }

                    // ROW 4: Caption Sync Slider (-300 to +300 ms)
                    DesignSystemSlider(
                        label = "Sync",
                        value = settings.syncMs.toFloat(),
                        onValueChange = { s ->
                            val rounded = ((s.toInt() / 10) * 10).toLong()
                            viewModel.setCaptionSyncMs(rounded)
                        },
                        valueRange = -300f..300f,
                        valueText = "${if (settings.syncMs > 0) "+" else ""}${settings.syncMs} ms"
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
    }

    val isChooserOpen = pendingTranscriptionRequest?.action == MainViewModel.PendingTranscriptionAction.TRANSCRIBE_ACTIVE_CLIP
    if (showTranscriptionSheet || isChooserOpen) {
        val chooserNotice = if (isChooserOpen) {
            "Choose Online (mobile data or Wi-Fi) or On-device Whisper before transcribing."
        } else {
            null
        }
        TranscriptionSettingsSheet(
            modelManager = viewModel.whisperModelManager,
            customWords = currentJob.settings.customWords,
            onCustomWordsChange = { viewModel.setCustomWords(it) },
            onDownloadModel = { viewModel.downloadWhisperModel(it) },
            onDeleteModel = { viewModel.deleteWhisperModel(it) },
            onSelectModel = { viewModel.selectWhisperModel(it) },
            onDismiss = {
                showTranscriptionSheet = false
                if (isChooserOpen) viewModel.dismissPendingTranscription()
            },
            sheetState = transcriptionSheetState,
            promptNotice = chooserNotice,
            onContinuePendingAction = if (isChooserOpen) {
                { viewModel.confirmPendingTranscription() }
            } else {
                null
            },
            transcriptionMode = settings.mode,
            onSelectTranscriptionMode = { viewModel.setTranscriptionMode(it) },
            allowMobileData = settings.allowMobileData,
            onToggleAllowMobileData = { viewModel.setAllowMobileData(it) },
            networkStatus = networkStatus,
            micDictationState = micDictationState,
            onStartMicDictation = { viewModel.startMicDictation(appendToCustomWords = true) },
            onStopMicDictation = { viewModel.stopMicDictation() },
            onDismissMicStatus = { viewModel.dismissMicDictationStatus() }
        )
    }
}
