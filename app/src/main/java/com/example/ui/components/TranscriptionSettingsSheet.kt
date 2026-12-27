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
import com.example.ui.theme.OnError
import com.example.ui.theme.Raised
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.NetworkStatus

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Surface
import com.example.domain.transcription.QueuedModelStatus
import com.example.domain.transcription.WhisperModelDownloadQueue
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranscriptionSettingsSheet(
    modelManager: WhisperModelManager,
    downloadQueue: WhisperModelDownloadQueue? = null,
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
    val resolvedQueue = remember(context, downloadQueue) {
        downloadQueue ?: WhisperModelDownloadQueue.getInstance(context)
    }
    val selectedModelId by modelManager.selectedModelId.collectAsState()
    val downloadedModelIds by modelManager.downloadedModelIds.collectAsState()
    val downloadStates by modelManager.downloadStates.collectAsState()
    val queueStatuses by resolvedQueue.modelStatuses.collectAsState()
    val waitingForNetwork by resolvedQueue.waitingForNetwork.collectAsState()
    val waitingReason by resolvedQueue.waitingForNetworkReason.collectAsState()

    val selectedModel = modelManager.findModel(selectedModelId)
    val isSelectedDownloaded = downloadedModelIds.contains(selectedModel.id)

    var showCustomWords by remember { mutableStateOf(false) }
    var pendingDownloadModelId by remember { mutableStateOf<String?>(null) }
    var lowStorageMessage by remember { mutableStateOf<String?>(null) }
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

    fun requestDownload(modelId: String) {
        if (downloadQueue != null) {
            val storage = resolvedQueue.checkStorageForModels(listOf(modelId))
            if (!storage.hasEnoughSpace) {
                lowStorageMessage = storage.message ?: "Not enough free storage."
                return
            }
            if (!resolvedQueue.hasAskedNetworkPreference()) {
                pendingDownloadModelId = modelId
                return
            }
        }
        onDownloadModel(modelId)
    }

    if (pendingDownloadModelId != null) {
        val targetId = pendingDownloadModelId!!
        NetworkPreferenceAskDialog(
            onWifiOnly = {
                pendingDownloadModelId = null
                resolvedQueue.setNetworkPreference(false, rescheduleActiveQueue = false)
                onToggleAllowMobileData(false)
                onDownloadModel(targetId)
            },
            onAllowMobileData = {
                pendingDownloadModelId = null
                resolvedQueue.setNetworkPreference(true, rescheduleActiveQueue = false)
                onToggleAllowMobileData(true)
                onDownloadModel(targetId)
            },
            onDismiss = { pendingDownloadModelId = null }
        )
    }

    if (lowStorageMessage != null) {
        LowStorageWarningDialog(
            message = lowStorageMessage.orEmpty(),
            onDismiss = { lowStorageMessage = null }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("transcription_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Header: "Transcription" + ×
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Transcription",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .testTag("transcription_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close transcription settings",
                        tint = TextPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (!promptNotice.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Raised)
                        .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = promptNotice,
                        fontSize = 12.sp,
                        color = TextPrimary,
                        lineHeight = 16.sp
                    )
                }
            }

            // Segmented toggle: Online | On-device
            val isOnlineMode = transcriptionMode == TranscriptionMode.ONLINE_CLOUD
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isOnlineMode) Accent else Raised,
                    border = BorderStroke(1.dp, if (isOnlineMode) Accent else DividerColor),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectTranscriptionMode(TranscriptionMode.ONLINE_CLOUD) }
                        .testTag("mode_online_cloud")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Online",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isOnlineMode) OnAccent else TextPrimary
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (!isOnlineMode) Accent else Raised,
                    border = BorderStroke(1.dp, if (!isOnlineMode) Accent else DividerColor),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelectTranscriptionMode(TranscriptionMode.ON_DEVICE_WHISPER) }
                        .testTag("mode_on_device_whisper")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "On-device",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (!isOnlineMode) OnAccent else TextPrimary
                        )
                    }
                }
            }

            if (waitingForNetwork && !isOnlineMode) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Amber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Amber.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = waitingReason ?: "Waiting for network. Downloads will resume automatically.",
                        fontSize = 12.sp,
                        color = Amber,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // Inline compact model list when On-device is selected (backed by shared Prompt 6 queue)
            if (!isOnlineMode) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("selected_whisper_model_card"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    modelManager.availableModels.forEach { model ->
                        val isSelected = model.id == selectedModel.id
                        val isDownloaded = downloadedModelIds.contains(model.id)
                        val rawQueueStatus = queueStatuses[model.id]
                        val directState = downloadStates[model.id]
                        val queueStatus = when {
                            directState is ModelDownloadState.Downloading &&
                                (rawQueueStatus == null || rawQueueStatus is QueuedModelStatus.NotDownloaded || rawQueueStatus is QueuedModelStatus.Queued) ->
                                QueuedModelStatus.Downloading(
                                    directState.progressFraction,
                                    directState.bytesDownloaded,
                                    directState.totalBytes
                                )
                            directState is ModelDownloadState.Verifying &&
                                (rawQueueStatus == null || rawQueueStatus is QueuedModelStatus.NotDownloaded || rawQueueStatus is QueuedModelStatus.Queued) ->
                                QueuedModelStatus.Verifying
                            isDownloaded -> QueuedModelStatus.Downloaded
                            rawQueueStatus != null -> rawQueueStatus
                            directState is ModelDownloadState.Error -> QueuedModelStatus.Failed(directState.message)
                            else -> QueuedModelStatus.NotDownloaded
                        }
                        val sizeMb = resolvedQueue.formatSizeMb(model.estimatedSizeBytes)
                        val shortNote = when (model.id) {
                            WhisperModelManager.MODEL_ID_TINY -> "fastest"
                            WhisperModelManager.MODEL_ID_BASE -> "basic"
                            WhisperModelManager.MODEL_ID_SMALL -> "recommended"
                            WhisperModelManager.MODEL_ID_MEDIUM -> "slow"
                            else -> model.speedNote
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected && isDownloaded) Accent else Raised,
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) Accent else DividerColor
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (isDownloaded) {
                                        modelManager.clearModelError(model.id)
                                        onSelectModel(model.id)
                                    } else if (queueStatus is QueuedModelStatus.NotDownloaded || queueStatus is QueuedModelStatus.Failed) {
                                        requestDownload(model.id)
                                    }
                                }
                                .testTag("model_card_${model.id}")
                        ) {
                            val onFill = isSelected && isDownloaded
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${model.displayName} - $sizeMb, $shortNote",
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (onFill) OnAccent else TextPrimary
                                        )
                                        val statusText = when (queueStatus) {
                                            is QueuedModelStatus.Downloaded -> "Downloaded"
                                            is QueuedModelStatus.Queued -> "Queued (#${queueStatus.position})"
                                            is QueuedModelStatus.WaitingForNetwork -> "Waiting for network"
                                            is QueuedModelStatus.Downloading -> {
                                                val pct = (queueStatus.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                                                val doneLabel = resolvedQueue.formatSizeMb(queueStatus.bytesDownloaded)
                                                "Downloading $pct% ($doneLabel)"
                                            }
                                            is QueuedModelStatus.Verifying -> "Verifying..."
                                            is QueuedModelStatus.Failed -> queueStatus.errorMessage
                                            is QueuedModelStatus.NotDownloaded -> "Not downloaded"
                                        }
                                        Text(
                                            text = statusText,
                                            fontSize = 11.sp,
                                            color = when {
                                                onFill -> OnAccent.copy(alpha = 0.85f)
                                                queueStatus is QueuedModelStatus.Failed -> ErrorRed
                                                queueStatus is QueuedModelStatus.WaitingForNetwork -> Amber
                                                queueStatus is QueuedModelStatus.Downloaded ||
                                                    queueStatus is QueuedModelStatus.Downloading ||
                                                    queueStatus is QueuedModelStatus.Queued ||
                                                    queueStatus is QueuedModelStatus.Verifying -> Accent
                                                else -> TextSecondary
                                            }
                                        )
                                    }

                                    when (queueStatus) {
                                        is QueuedModelStatus.NotDownloaded -> {
                                            Button(
                                                onClick = { requestDownload(model.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("download_model_${model.id}")
                                            ) {
                                                Text("Download", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        is QueuedModelStatus.Queued -> {
                                            OutlinedButton(
                                                onClick = { onCancelDownload(model.id) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("cancel_download_model_${model.id}")
                                            ) {
                                                Text("Remove", fontSize = 11.sp, color = TextPrimary)
                                            }
                                        }
                                        is QueuedModelStatus.WaitingForNetwork,
                                        is QueuedModelStatus.Downloading,
                                        is QueuedModelStatus.Verifying -> {
                                            OutlinedButton(
                                                onClick = { onCancelDownload(model.id) },
                                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("cancel_download_model_${model.id}")
                                            ) {
                                                Text("Cancel", fontSize = 11.sp, color = ErrorRed, fontWeight = FontWeight.SemiBold)
                                            }
                                        }
                                        is QueuedModelStatus.Failed -> {
                                            Button(
                                                onClick = { requestDownload(model.id) },
                                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                                shape = RoundedCornerShape(8.dp),
                                                modifier = Modifier
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("retry_download_model_${model.id}")
                                            ) {
                                                Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                        }
                                        is QueuedModelStatus.Downloaded -> {
                                            IconButton(
                                                onClick = { onDeleteModel(model.id) },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("delete_model_${model.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Delete,
                                                    contentDescription = "Delete ${model.displayName}",
                                                    tint = if (onFill) OnAccent else ErrorRed,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                if (queueStatus is QueuedModelStatus.Downloading) {
                                    LinearProgressIndicator(
                                        progress = { queueStatus.progressFraction.coerceIn(0f, 1f) },
                                        color = Accent,
                                        trackColor = DividerColor,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                    )
                                } else if (queueStatus is QueuedModelStatus.Verifying) {
                                    LinearProgressIndicator(
                                        color = Accent,
                                        trackColor = DividerColor,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(4.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Use mobile data compact pill button (matching recording)
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (allowMobileData) Accent else Raised,
                border = BorderStroke(1.dp, if (allowMobileData) Accent else DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        val next = !allowMobileData
                        onToggleAllowMobileData(next)
                        resolvedQueue.setNetworkPreference(next, rescheduleActiveQueue = true)
                    }
                    .testTag("allow_mobile_data_switch")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (allowMobileData) "Use mobile data" else "Wi-Fi only (tap to use mobile data)",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (allowMobileData) OnAccent else TextPrimary
                    )
                }
            }

            // Custom words and mic compact expandable button
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Raised,
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { showCustomWords = !showCustomWords }
                    .testTag("sheet_custom_words_toggle")
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Custom words and mic",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                }
            }

            if (showCustomWords) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Raised)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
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
                                .background(if (isListening) ErrorRed else SurfaceDark)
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
                                    tint = OnError,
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
                        is MainViewModel.MicDictationState.Listening -> Text(
                            text = micDictationState.prompt,
                            fontSize = 11.sp,
                            color = Accent,
                            fontWeight = FontWeight.Medium
                        )
                        is MainViewModel.MicDictationState.ProcessingOnline -> Text(
                            text = "Sending mic audio online (${networkStatus.label})...",
                            fontSize = 11.sp,
                            color = Accent
                        )
                        is MainViewModel.MicDictationState.Error -> Row(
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
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Dismiss mic error", tint = TextSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                        is MainViewModel.MicDictationState.Success -> Text(
                            text = "Added from mic: ${micDictationState.text}",
                            fontSize = 11.sp,
                            color = Accent
                        )
                        MainViewModel.MicDictationState.Idle -> Unit
                    }
                }
            }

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
            }

            // Primary action when triggered as pre-transcription chooser
            if (onContinuePendingAction != null) {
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
                    }
                } else {
                    val selectedStatus = queueStatuses[selectedModel.id] ?: QueuedModelStatus.NotDownloaded
                    val isBusy = selectedStatus is QueuedModelStatus.Downloading ||
                        selectedStatus is QueuedModelStatus.Verifying ||
                        selectedStatus is QueuedModelStatus.Queued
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
                            text = if (isBusy) {
                                "Waiting for ${selectedModel.displayName} download to finish, or switch to Online mode."
                            } else {
                                "Download ${selectedModel.displayName} above to transcribe on-device, or switch to Online mode."
                            },
                            fontSize = 12.sp,
                            color = TextPrimary,
                            lineHeight = 16.sp
                        )
                    }
                }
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
            .background(if (isSelected) Raised else SurfaceDark)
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
                                trackColor = SurfaceDark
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
