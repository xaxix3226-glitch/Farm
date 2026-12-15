package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.domain.model.TranscriptionMode
import com.example.domain.transcription.ModelDownloadState
import com.example.domain.transcription.WhisperModelInfo
import com.example.domain.transcription.WhisperModelManager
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
import com.example.ui.theme.TextTertiary
import com.example.util.NetworkStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptionSettingsSheet(
    modelManager: WhisperModelManager,
    customWords: String = "",
    onCustomWordsChange: (String) -> Unit = {},
    onDownloadModel: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onSelectModel: (String) -> Unit,
    onCancelDownload: (String) -> Unit = { modelManager.cancelDownload(it) },
    onDismiss: () -> Unit,
    sheetState: SheetState,
    promptNotice: String? = null,
    onContinuePendingAction: (() -> Unit)? = null,
    transcriptionMode: TranscriptionMode = TranscriptionMode.ONLINE_CLOUD,
    onSelectTranscriptionMode: (TranscriptionMode) -> Unit = {},
    allowMobileData: Boolean = true,
    onToggleAllowMobileData: (Boolean) -> Unit = {},
    networkStatus: NetworkStatus = if (modelManager.isConnectedToWifi()) NetworkStatus.ONLINE_WIFI else if (modelManager.isOnline()) NetworkStatus.ONLINE_CELLULAR else NetworkStatus.OFFLINE,
    micDictationState: MainViewModel.MicDictationState = MainViewModel.MicDictationState.Idle,
    onStartMicDictation: () -> Unit = {},
    onStopMicDictation: () -> Unit = {},
    onDismissMicStatus: () -> Unit = {},
    hasTranscriptionKey: Boolean = true,
    onOpenSettings: () -> Unit = {}
) {
    val context = LocalContext.current
    val selectedModelId by modelManager.selectedModelId.collectAsState()
    val downloadStates by modelManager.downloadStates.collectAsState()
    val activeDownloadIds by modelManager.activeDownloadIds.collectAsState()
    val downloadedModelIds by modelManager.downloadedModelIds.collectAsState()
    val selectedModel = modelManager.findModel(selectedModelId)
    val isSelectedDownloaded = downloadedModelIds.contains(selectedModel.id)
    val isAnyDownloadRunning = activeDownloadIds.isNotEmpty() ||
        downloadStates.values.any { it is ModelDownloadState.Downloading || it is ModelDownloadState.Verifying }

    var showModelPickerSheet by remember { mutableStateOf(false) }
    var lastTouchedModelId by remember { mutableStateOf<String?>(null) }

    var micPermissionError by remember { mutableStateOf<String?>(null) }
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            micPermissionError = null
            onStartMicDictation()
        } else {
            micPermissionError = "Microphone permission denied. Allow mic access to dictate words online."
        }
    }

    fun triggerMicAction() {
        if (micDictationState is MainViewModel.MicDictationState.Listening) {
            onStopMicDictation()
            return
        }
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            micPermissionError = null
            onStartMicDictation()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("transcription_settings_sheet")
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Transcription & Network",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("transcription_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close transcription settings",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (!promptNotice.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Raised)
                        .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = promptNotice,
                        fontSize = 12.sp,
                        color = TextPrimary,
                        lineHeight = 16.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Mode Selector: Online (Mobile data & Wi-Fi) vs On-Device
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Transcription Mode",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isOnlineMode = transcriptionMode == TranscriptionMode.ONLINE_CLOUD
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isOnlineMode) Surface else Ground)
                            .border(
                                width = if (isOnlineMode) 1.5.dp else 1.dp,
                                color = if (isOnlineMode) Accent else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectTranscriptionMode(TranscriptionMode.ONLINE_CLOUD) }
                            .padding(horizontal = 10.dp)
                            .testTag("mode_online_cloud"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Cloud,
                            contentDescription = null,
                            tint = if (isOnlineMode) Accent else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Online",
                            fontSize = 12.sp,
                            fontWeight = if (isOnlineMode) FontWeight.Bold else FontWeight.Medium,
                            color = if (isOnlineMode) Accent else TextPrimary
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (!isOnlineMode) Surface else Ground)
                            .border(
                                width = if (!isOnlineMode) 1.5.dp else 1.dp,
                                color = if (!isOnlineMode) Accent else DividerColor,
                                shape = RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER) }
                            .padding(horizontal = 10.dp)
                            .testTag("mode_on_device_whisper"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhoneAndroid,
                            contentDescription = null,
                            tint = if (!isOnlineMode) Accent else TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "On-device",
                            fontSize = 12.sp,
                            fontWeight = if (!isOnlineMode) FontWeight.Bold else FontWeight.Medium,
                            color = if (!isOnlineMode) Accent else TextPrimary
                        )
                    }
                }

                // Allow Mobile Data Toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "Use mobile data",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Allow cellular data for online transcripts, mic speech & downloads",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = allowMobileData,
                        onCheckedChange = onToggleAllowMobileData,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = Surface
                        ),
                        modifier = Modifier.testTag("allow_mobile_data_switch")
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Live Network Status Banner
            val statusIcon = when (networkStatus) {
                NetworkStatus.ONLINE_WIFI -> Icons.Default.Wifi
                NetworkStatus.ONLINE_CELLULAR -> Icons.Default.SignalCellularAlt
                NetworkStatus.ONLINE_OTHER -> Icons.Default.Cloud
                NetworkStatus.OFFLINE -> Icons.Default.CloudOff
            }
            val statusColor = when {
                !networkStatus.isOnline -> ErrorRed
                networkStatus.isCellular && !allowMobileData -> Amber
                else -> Accent
            }
            val statusMessage = when {
                !networkStatus.isOnline ->
                    "You're offline. Connect to mobile data or Wi-Fi for online transcription, mic voice input, or downloads."
                networkStatus.isCellular && allowMobileData ->
                    "Mobile data connected — online transcripts, mic input & downloads will use cellular data."
                networkStatus.isCellular && !allowMobileData ->
                    "On mobile data (cellular disabled). Enable \"Use mobile data\" above or connect to Wi-Fi."
                else ->
                    "Wi-Fi connected — ready for online transcripts, mic input & model downloads."
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Raised)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("sheet_network_status_banner"),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(statusIcon, contentDescription = null, tint = statusColor, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusMessage,
                    fontSize = 11.sp,
                    color = if (networkStatus.isOnline) TextSecondary else ErrorRed,
                    lineHeight = 15.sp
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Custom Words Box with Online Mic Dictation Button
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Raised)
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Custom Words (Names, Brands, Terms)",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Mic requires online",
                        fontSize = 10.sp,
                        color = TextTertiary
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = customWords,
                        onValueChange = onCustomWordsChange,
                        placeholder = { Text("e.g. Clip Farm, TikTok, Alex", fontSize = 12.sp, color = TextTertiary) },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("sheet_custom_words_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor
                        )
                    )

                    val isListening = micDictationState is MainViewModel.MicDictationState.Listening
                    val isProcessingMic = micDictationState is MainViewModel.MicDictationState.ProcessingOnline
                    IconButton(
                        onClick = { triggerMicAction() },
                        enabled = !isProcessingMic,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (isListening) ErrorRed else Surface)
                            .border(1.dp, if (isListening) ErrorRed else DividerColor, RoundedCornerShape(12.dp))
                            .testTag("sheet_mic_dictate_button")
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
                                contentDescription = "Dictate custom words using online microphone",
                                tint = Accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                if (micPermissionError != null) {
                    Text(micPermissionError!!, fontSize = 11.sp, color = ErrorRed)
                }

                when (micDictationState) {
                    is MainViewModel.MicDictationState.Listening -> {
                        Text(
                            text = micDictationState.prompt,
                            fontSize = 11.sp,
                            color = Accent,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    is MainViewModel.MicDictationState.ProcessingOnline -> {
                        Text(
                            text = "Sending mic audio online (${networkStatus.label})...",
                            fontSize = 11.sp,
                            color = Accent
                        )
                    }
                    is MainViewModel.MicDictationState.Error -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = micDictationState.message,
                                fontSize = 11.sp,
                                color = ErrorRed,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissMicStatus,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss mic error", tint = TextSecondary, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                    is MainViewModel.MicDictationState.Success -> {
                        Text(
                            text = "Added from mic: ${micDictationState.text}",
                            fontSize = 11.sp,
                            color = Accent
                        )
                    }
                    MainViewModel.MicDictationState.Idle -> Unit
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "On-Device Whisper Model",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(6.dp))

            // Compact Selected Model Card
            val selectedDiskBytes = if (isSelectedDownloaded) modelManager.getModelSizeBytes(selectedModel.id) else 0L
            val selectedDisplaySize = modelManager.formatModelSizeMb(
                if (selectedDiskBytes > 0L) selectedDiskBytes else selectedModel.estimatedSizeBytes
            )
            val activeDownloadEntry = downloadStates.entries.firstOrNull { (_, state) ->
                state is ModelDownloadState.Downloading || state is ModelDownloadState.Verifying
            } ?: activeDownloadIds.firstOrNull()?.let { id ->
                id to (downloadStates[id] ?: ModelDownloadState.Downloading(0f, 0L, modelManager.findModel(id).estimatedSizeBytes))
            }?.let { pair ->
                object : Map.Entry<String, ModelDownloadState> {
                    override val key: String = pair.first
                    override val value: ModelDownloadState = pair.second
                }
            }
            val prioritizedErrorId = lastTouchedModelId?.takeIf { downloadStates[it] is ModelDownloadState.Error }
                ?: selectedModel.id.takeIf { downloadStates[it] is ModelDownloadState.Error }
                ?: downloadStates.entries.firstOrNull { it.value is ModelDownloadState.Error }?.key
            val prioritizedErrorState = prioritizedErrorId?.let { downloadStates[it] as? ModelDownloadState.Error }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Raised)
                    .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                    .padding(12.dp)
                    .testTag("selected_whisper_model_card"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = selectedModel.displayName,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.testTag("selected_whisper_model_name")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (isSelectedDownloaded) selectedDisplaySize else "~$selectedDisplaySize",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextSecondary,
                                modifier = Modifier.testTag("selected_whisper_model_size")
                            )
                            if (isSelectedDownloaded) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Downloaded",
                                    tint = Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = if (isSelectedDownloaded) {
                                "${selectedModel.speedNote} • Downloaded"
                            } else {
                                "${selectedModel.speedNote} • Not downloaded"
                            },
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }

                    OutlinedButton(
                        onClick = { showModelPickerSheet = true },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("change_whisper_model_button")
                    ) {
                        Text(
                            text = "Change",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                    }
                }

                if (activeDownloadEntry != null) {
                    val downloadingModel = modelManager.findModel(activeDownloadEntry.key)
                    val dlState = activeDownloadEntry.value
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            when (dlState) {
                                is ModelDownloadState.Downloading -> {
                                    LinearProgressIndicator(
                                        progress = { dlState.progressFraction },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = Accent,
                                        trackColor = Surface
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    val dlMb = dlState.bytesDownloaded / (1024 * 1024)
                                    val totMb = if (dlState.totalBytes > 0L) dlState.totalBytes / (1024 * 1024) else downloadingModel.estimatedSizeBytes / (1024 * 1024)
                                    Text(
                                        text = "Downloading ${downloadingModel.displayName}: ${(dlState.progressFraction * 100).toInt()}% ($dlMb / $totMb MB)",
                                        fontSize = 11.sp,
                                        color = Accent
                                    )
                                }
                                is ModelDownloadState.Verifying -> {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CircularProgressIndicator(color = Accent, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Verifying ${downloadingModel.displayName}...", fontSize = 11.sp, color = Accent)
                                    }
                                }
                                else -> Unit
                            }
                        }

                        OutlinedButton(
                            onClick = { onCancelDownload(downloadingModel.id) },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("selected_card_cancel_download_button")
                        ) {
                            Text("Cancel", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                } else if (prioritizedErrorId != null && prioritizedErrorState != null) {
                    val failedModel = modelManager.findModel(prioritizedErrorId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(Surface)
                            .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Error, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                        Text(
                            text = "${failedModel.displayName}: ${prioritizedErrorState.message}",
                            fontSize = 11.sp,
                            color = ErrorRed,
                            modifier = Modifier.weight(1f)
                        )
                        if (prioritizedErrorState.canRetry) {
                            OutlinedButton(
                                onClick = {
                                    lastTouchedModelId = failedModel.id
                                    if (modelManager.isModelDownloaded(failedModel.id)) {
                                        modelManager.clearModelError(failedModel.id)
                                        onSelectModel(failedModel.id)
                                    } else {
                                        onDownloadModel(failedModel.id)
                                    }
                                },
                                enabled = !isAnyDownloadRunning,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("selected_card_retry_button")
                            ) {
                                Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                            }
                        }
                    }
                } else if (!isSelectedDownloaded && onContinuePendingAction == null) {
                    Button(
                        onClick = {
                            lastTouchedModelId = selectedModel.id
                            onDownloadModel(selectedModel.id)
                        },
                        enabled = !isAnyDownloadRunning,
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("selected_card_download_button")
                    ) {
                        Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Download ${selectedModel.displayName} (~$selectedDisplaySize)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (transcriptionMode == TranscriptionMode.ONLINE_CLOUD && !hasTranscriptionKey) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .border(1.dp, Amber.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                        .padding(12.dp)
                        .testTag("sheet_missing_transcription_key_notice"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Add your Transcription API key in Settings",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Amber
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                onDismiss()
                                onOpenSettings()
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sheet_open_settings_button")
                        ) {
                            Text("Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { onSelectTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("sheet_switch_to_on_device_button")
                        ) {
                            Text("Use On-Device", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Primary action when triggered as pre-transcription / pre-queue chooser
            if (onContinuePendingAction != null) {
                Spacer(modifier = Modifier.height(4.dp))
                val canProceedOnline = transcriptionMode == TranscriptionMode.ONLINE_CLOUD &&
                    hasTranscriptionKey &&
                    networkStatus.isOnline && (!networkStatus.isCellular || allowMobileData)
                if (canProceedOnline) {
                    Button(
                        onClick = onContinuePendingAction,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("continue_online_button")
                    ) {
                        Text("Transcribe online (${networkStatus.label})", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (isSelectedDownloaded && transcriptionMode == TranscriptionMode.ON_DEVICE_WHISPER) {
                    Button(
                        onClick = onContinuePendingAction,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("continue_after_download_button")
                    ) {
                        Text("Transcribe on-device", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (transcriptionMode == TranscriptionMode.ONLINE_CLOUD) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, ErrorRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("require_online_network_notice"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (networkStatus.isCellular && !allowMobileData) {
                                "Cellular data is turned off for online transcripts. Enable \"Use mobile data\" above or switch to On-device."
                            } else {
                                "No internet connection for Online mode. Connect Wi-Fi/mobile data or switch to an On-device Whisper model."
                            },
                            fontSize = 12.sp,
                            color = TextPrimary,
                            lineHeight = 16.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (networkStatus.isCellular && !allowMobileData) {
                                Button(
                                    onClick = { onToggleAllowMobileData(true) },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("enable_mobile_data_button")
                                ) {
                                    Text("Use Mobile Data", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = { onSelectTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("switch_to_on_device_button")
                            ) {
                                Text("Use On-Device", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                        }
                    }
                } else {
                    val selectedDisplayName = selectedModel.displayName
                    val selectedModelState = downloadStates[selectedModel.id] ?: ModelDownloadState.Idle
                    val isDownloadingSelected = selectedModelState is ModelDownloadState.Downloading ||
                        selectedModelState is ModelDownloadState.Verifying
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Raised)
                            .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                            .testTag("require_model_download_notice"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (isDownloadingSelected) {
                                "Downloading $selectedDisplayName... Wait for download to finish or switch to Online mode."
                            } else {
                                "Download $selectedDisplayName above to transcribe on-device, or switch to Online mode."
                            },
                            fontSize = 12.sp,
                            color = TextPrimary,
                            lineHeight = 16.sp
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (!isDownloadingSelected) {
                                Button(
                                    onClick = {
                                        lastTouchedModelId = selectedModel.id
                                        onDownloadModel(selectedModel.id)
                                    },
                                    enabled = !isAnyDownloadRunning,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("quick_download_selected_model_button")
                                ) {
                                    Text("Download Model", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = { onSelectTranscriptionMode(TranscriptionMode.ONLINE_CLOUD) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("quick_switch_online_button")
                            ) {
                                Text("Switch to Online", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            // Engine Note
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Cloud, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (transcriptionMode == TranscriptionMode.ONLINE_CLOUD) {
                        "Online mode transcribes speech over mobile data or Wi-Fi—no local model weights required."
                    } else {
                        "On-device mode downloads Whisper weights once over mobile data or Wi-Fi."
                    },
                    fontSize = 11.sp,
                    color = TextTertiary
                )
            }
        }
    }

    if (showModelPickerSheet) {
        val pickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        WhisperModelPickerBottomSheet(
            modelManager = modelManager,
            selectedModelId = selectedModel.id,
            downloadedModelIds = downloadedModelIds,
            downloadStates = downloadStates,
            isAnyDownloadRunning = isAnyDownloadRunning,
            sheetState = pickerSheetState,
            onSelectDownloadedModel = { modelId ->
                lastTouchedModelId = modelId
                modelManager.clearModelError(modelId)
                onSelectModel(modelId)
                showModelPickerSheet = false
            },
            onDownloadModel = { modelId ->
                lastTouchedModelId = modelId
                onDownloadModel(modelId)
            },
            onCancelDownload = { modelId ->
                onCancelDownload(modelId)
            },
            onDeleteModel = { modelId ->
                onDeleteModel(modelId)
            },
            onDismiss = { showModelPickerSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WhisperModelPickerBottomSheet(
    modelManager: WhisperModelManager,
    selectedModelId: String,
    downloadedModelIds: Set<String>,
    downloadStates: Map<String, ModelDownloadState>,
    isAnyDownloadRunning: Boolean,
    sheetState: SheetState,
    onSelectDownloadedModel: (String) -> Unit,
    onDownloadModel: (String) -> Unit,
    onCancelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onDismiss: () -> Unit
) {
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
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .testTag("whisper_model_picker_sheet")
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Choose Whisper Model",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("whisper_model_picker_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close model chooser",
                        tint = TextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            modelManager.availableModels.forEach { model ->
                val isSelected = model.id == selectedModelId
                val isDownloaded = downloadedModelIds.contains(model.id)
                val modelSizeBytes = modelManager.getModelSizeBytes(model.id)
                val sizeLabel = modelManager.formatModelSizeMb(
                    if (isDownloaded && modelSizeBytes > 0L) modelSizeBytes else model.estimatedSizeBytes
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
                            onSelectDownloadedModel(model.id)
                        } else if (!isAnyDownloadRunning) {
                            onDownloadModel(model.id)
                        }
                    },
                    onDownload = { onDownloadModel(model.id) },
                    onCancelDownload = { onCancelDownload(model.id) },
                    onDelete = { onDeleteModel(model.id) }
                )
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun ModelSelectionCard(
    model: WhisperModelInfo,
    sizeLabel: String = "${(model.estimatedSizeBytes / (1024 * 1024)).coerceAtLeast(1)} MB",
    isSelected: Boolean,
    isDownloaded: Boolean,
    downloadState: ModelDownloadState,
    isAnyDownloadRunning: Boolean = false,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit = {},
    onDelete: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isSelected) Raised else Surface)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) Accent else DividerColor,
                shape = RoundedCornerShape(12.dp)
            )
            .clickable(onClick = onSelect)
            .padding(12.dp)
            .testTag("model_card_${model.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = model.displayName,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) Accent else TextPrimary
                    )
                    if (isDownloaded) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Accent.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .testTag("model_downloaded_badge_${model.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Downloaded",
                                tint = Accent,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "Downloaded",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        }
                    }
                    if (isSelected) {
                        Text(
                            text = "Active",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }
                }

                Text(
                    text = if (isDownloaded) sizeLabel else "~$sizeLabel",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isDownloaded) Accent else TextSecondary
                )
            }

            Text(
                text = model.speedNote,
                fontSize = 12.sp,
                color = TextSecondary
            )

            if (!model.warningNote.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Amber.copy(alpha = 0.12f))
                        .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("model_warning_${model.id}"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Warning,
                        contentDescription = null,
                        tint = Amber,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = model.warningNote,
                        fontSize = 11.sp,
                        color = Amber,
                        lineHeight = 14.sp
                    )
                }
            }

            when (downloadState) {
                is ModelDownloadState.Downloading -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            LinearProgressIndicator(
                                progress = { downloadState.progressFraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp)),
                                color = Accent,
                                trackColor = Surface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            val dlMb = downloadState.bytesDownloaded / (1024 * 1024)
                            val totMb = if (downloadState.totalBytes > 0L) downloadState.totalBytes / (1024 * 1024) else model.estimatedSizeBytes / (1024 * 1024)
                            Text(
                                text = "Downloading: ${(downloadState.progressFraction * 100).toInt()}% ($dlMb / $totMb MB)",
                                fontSize = 11.sp,
                                color = Accent
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cancel_download_model_${model.id}")
                        ) {
                            Text("Cancel", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                }
                is ModelDownloadState.Verifying -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = Accent, modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Verifying model integrity...", fontSize = 11.sp, color = Accent)
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("cancel_download_model_${model.id}")
                        ) {
                            Text("Cancel", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        }
                    }
                }
                is ModelDownloadState.Error -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Error, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(downloadState.message, fontSize = 11.sp, color = ErrorRed)
                        }
                        if (downloadState.canRetry) {
                            Spacer(modifier = Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    if (isDownloaded) {
                                        onSelect()
                                    } else {
                                        onDownload()
                                    }
                                },
                                enabled = !isAnyDownloadRunning,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("retry_download_model_${model.id}")
                            ) {
                                Text(
                                    "Retry",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isAnyDownloadRunning) TextTertiary else Accent
                                )
                            }
                        }
                    }
                }
                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        if (!isDownloaded) {
                            Button(
                                onClick = onDownload,
                                enabled = !isAnyDownloadRunning,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("download_model_${model.id}")
                            ) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Download", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            OutlinedButton(
                                onClick = onDelete,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .defaultMinSize(minHeight = 48.dp)
                                    .testTag("delete_model_${model.id}")
                            ) {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Delete", fontSize = 12.sp, color = ErrorRed)
                            }
                        }
                    }
                }
            }
        }
    }
}
