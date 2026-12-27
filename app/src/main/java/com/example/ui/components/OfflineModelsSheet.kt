package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.transcription.QueuedModelStatus
import com.example.domain.transcription.WhisperModelDownloadQueue
import com.example.domain.transcription.WhisperModelInfo
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.OnAccent
import com.example.ui.theme.OnError
import com.example.ui.theme.Raised
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.Amber
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Reusable ask-once dialog asking whether offline model downloads may use mobile data.
 */
@Composable
fun NetworkPreferenceAskDialog(
    onWifiOnly: () -> Unit,
    onAllowMobileData: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, tint = Accent)
                Text("Download over Wi-Fi only?", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        },
        text = {
            Text(
                "Offline speech models can be large (31 MB to 514 MB). Choose whether downloads should wait for Wi-Fi or also use mobile data. You can change this anytime in Settings or Transcription.",
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onWifiOnly,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                modifier = Modifier.testTag("network_pref_wifi_only_button")
            ) {
                Text("Wi-Fi only", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onAllowMobileData,
                modifier = Modifier.testTag("network_pref_allow_mobile_button")
            ) {
                Text("Allow mobile data", color = TextPrimary, fontWeight = FontWeight.SemiBold)
            }
        }
    )
}

/**
 * Reusable warning dialog shown before starting a download when free disk space is low.
 */
@Composable
fun LowStorageWarningDialog(
    message: String,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceDark,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Warning, contentDescription = null, tint = Amber)
                Text("Low storage", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
        },
        text = {
            Text(message, fontSize = 14.sp, lineHeight = 20.sp)
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                modifier = Modifier.testTag("low_storage_ok_button")
            ) {
                Text("OK", fontWeight = FontWeight.Bold)
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineModelsSheet(
    queue: WhisperModelDownloadQueue,
    defaultOfflineModelId: String,
    onSetDefaultOfflineModel: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val statuses by queue.modelStatuses.collectAsState()
    val allowMobilePref by queue.allowMobileDataPref.collectAsState()
    val waitingForNetwork by queue.waitingForNetwork.collectAsState()
    val waitingReason by queue.waitingForNetworkReason.collectAsState()
    val models = queue.modelManager.availableModels

    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var lowStorageMessage by remember { mutableStateOf<String?>(null) }
    var deleteConfirmModel by remember { mutableStateOf<WhisperModelInfo?>(null) }

    val undownloadedIds = remember(statuses) {
        models.map { it.id }.filter { statuses[it] !is QueuedModelStatus.Downloaded }
    }
    val notQueuedOrDownloadedIds = remember(statuses) {
        models.map { it.id }.filter {
            val s = statuses[it]
            s is QueuedModelStatus.NotDownloaded || s is QueuedModelStatus.Failed
        }
    }
    val downloadAllTotalBytes = remember(notQueuedOrDownloadedIds, statuses) {
        queue.getUndownloadedModelsTotalBytes(notQueuedOrDownloadedIds)
    }

    fun runWithNetworkAndStorageChecks(targetIds: List<String>, action: () -> Unit) {
        val storage = queue.checkStorageForModels(targetIds)
        if (!storage.hasEnoughSpace) {
            lowStorageMessage = storage.message ?: "Not enough free storage to download."
            return
        }
        if (!queue.hasAskedNetworkPreference()) {
            pendingAction = action
        } else {
            action()
        }
    }

    if (pendingAction != null) {
        NetworkPreferenceAskDialog(
            onWifiOnly = {
                val act = pendingAction
                pendingAction = null
                queue.setNetworkPreference(allowMobileData = false, rescheduleActiveQueue = false)
                act?.invoke()
            },
            onAllowMobileData = {
                val act = pendingAction
                pendingAction = null
                queue.setNetworkPreference(allowMobileData = true, rescheduleActiveQueue = false)
                act?.invoke()
            },
            onDismiss = { pendingAction = null }
        )
    }

    if (lowStorageMessage != null) {
        LowStorageWarningDialog(
            message = lowStorageMessage.orEmpty(),
            onDismiss = { lowStorageMessage = null }
        )
    }

    if (deleteConfirmModel != null) {
        val target = deleteConfirmModel!!
        AlertDialog(
            onDismissRequest = { deleteConfirmModel = null },
            containerColor = SurfaceDark,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("Delete ${target.displayName}?", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Removes ${queue.formatSizeMb(target.estimatedSizeBytes)} from your device. You can download it again anytime."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        queue.deleteModel(target.id)
                        deleteConfirmModel = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = OnError),
                    modifier = Modifier.testTag("offline_models_confirm_delete_${target.id}")
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmModel = null }) {
                    Text("Cancel", color = TextPrimary)
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SurfaceDark,
        contentColor = TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("offline_models_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Offline models",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Downloads run one at a time in the background",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("offline_models_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextPrimary)
                }
            }

            if (waitingForNetwork) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Amber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Amber.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_models_waiting_network_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Wifi, contentDescription = null, tint = Amber, modifier = Modifier.size(18.dp))
                        Text(
                            text = waitingReason ?: "Waiting for network. Downloads will resume automatically.",
                            fontSize = 12.sp,
                            color = TextPrimary
                        )
                    }
                }
            }

            // Mobile data preference row
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Raised,
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Use mobile data",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            text = if (allowMobilePref == true) {
                                "Allowed for model downloads"
                            } else {
                                "Wi-Fi only"
                            },
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = allowMobilePref == true,
                        onCheckedChange = { allow ->
                            queue.setNetworkPreference(allowMobileData = allow, rescheduleActiveQueue = true)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Ground,
                            checkedTrackColor = Accent
                        ),
                        modifier = Modifier.testTag("offline_models_mobile_data_switch")
                    )
                }
            }

            if (notQueuedOrDownloadedIds.isNotEmpty()) {
                Button(
                    onClick = {
                        runWithNetworkAndStorageChecks(notQueuedOrDownloadedIds) {
                            queue.enqueueAllUndownloaded()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("offline_models_download_all_button")
                ) {
                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Download all (${queue.formatSizeMb(downloadAllTotalBytes)})",
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (undownloadedIds.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Accent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, Accent.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "All offline models are downloaded.",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Accent,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            HorizontalDivider(color = DividerColor)

            models.forEach { model ->
                val status = statuses[model.id] ?: QueuedModelStatus.NotDownloaded
                val isDefault = model.id == defaultOfflineModelId
                OfflineModelRowCard(
                    model = model,
                    status = status,
                    sizeLabel = queue.formatSizeMb(model.estimatedSizeBytes),
                    isDefault = isDefault,
                    formatBytes = { queue.formatSizeMb(it) },
                    onDownload = {
                        runWithNetworkAndStorageChecks(listOf(model.id)) {
                            queue.enqueue(model.id)
                        }
                    },
                    onCancelOrRemove = { queue.cancelOrRemove(model.id) },
                    onRetry = {
                        runWithNetworkAndStorageChecks(listOf(model.id)) {
                            queue.retry(model.id)
                        }
                    },
                    onDelete = { deleteConfirmModel = model },
                    onSetDefault = { onSetDefaultOfflineModel(model.id) }
                )
            }
        }
    }
}

@Composable
private fun OfflineModelRowCard(
    model: WhisperModelInfo,
    status: QueuedModelStatus,
    sizeLabel: String,
    isDefault: Boolean,
    formatBytes: (Long) -> String,
    onDownload: () -> Unit,
    onCancelOrRemove: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
    onSetDefault: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Raised,
        border = BorderStroke(
            width = if (isDefault) 1.5.dp else 1.dp,
            color = if (isDefault) Accent else DividerColor
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("offline_model_card_${model.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = model.displayName,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = sizeLabel,
                            fontSize = 12.sp,
                            color = TextSecondary
                        )
                        if (isDefault) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Accent
                            ) {
                                Text(
                                    text = "Default",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = OnAccent,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = model.speedNote,
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                    if (!model.warningNote.isNullOrBlank()) {
                        Text(
                            text = model.warningNote,
                            fontSize = 11.sp,
                            color = Amber
                        )
                    }
                }

                // Status badge
                val (statusLabel, statusColor) = when (status) {
                    is QueuedModelStatus.NotDownloaded -> "Not downloaded" to TextSecondary
                    is QueuedModelStatus.Queued -> "Queued (#${status.position})" to Accent
                    is QueuedModelStatus.WaitingForNetwork -> "Waiting for network" to Amber
                    is QueuedModelStatus.Downloading -> {
                        val pct = (status.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                        "$pct%" to Accent
                    }
                    is QueuedModelStatus.Verifying -> "Verifying..." to Accent
                    is QueuedModelStatus.Downloaded -> "Downloaded" to Accent
                    is QueuedModelStatus.Failed -> "Failed" to ErrorRed
                }
                Text(
                    text = statusLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier.testTag("offline_model_status_${model.id}")
                )
            }

            when (status) {
                is QueuedModelStatus.Downloading -> {
                    val pct = (status.progressFraction * 100f).roundToInt().coerceIn(0, 100)
                    val totalLabel = if (status.totalBytes > 0L) formatBytes(status.totalBytes) else sizeLabel
                    LinearProgressIndicator(
                        progress = { status.progressFraction.coerceIn(0f, 1f) },
                        color = Accent,
                        trackColor = DividerColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "Downloading: %d%% (%s / %s)",
                            pct,
                            formatBytes(status.bytesDownloaded),
                            totalLabel
                        ),
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                is QueuedModelStatus.Verifying -> {
                    LinearProgressIndicator(
                        color = Accent,
                        trackColor = DividerColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
                is QueuedModelStatus.WaitingForNetwork -> {
                    if (!status.reason.isNullOrBlank()) {
                        Text(
                            text = status.reason,
                            fontSize = 11.sp,
                            color = Amber
                        )
                    }
                }
                is QueuedModelStatus.Failed -> {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = ErrorRed.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = status.errorMessage,
                            fontSize = 12.sp,
                            color = ErrorRed,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                else -> Unit
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isDefault) {
                    TextButton(
                        onClick = onSetDefault,
                        modifier = Modifier.testTag("offline_model_set_default_${model.id}")
                    ) {
                        Text("Set default", color = TextPrimary, fontSize = 12.sp)
                    }
                }

                when (status) {
                    is QueuedModelStatus.NotDownloaded -> {
                        Button(
                            onClick = onDownload,
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("offline_model_download_${model.id}")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                    is QueuedModelStatus.Queued -> {
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            border = BorderStroke(1.dp, DividerColor),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("offline_model_remove_${model.id}")
                        ) {
                            Text("Remove from queue", color = TextPrimary, fontSize = 12.sp)
                        }
                    }
                    is QueuedModelStatus.WaitingForNetwork,
                    is QueuedModelStatus.Downloading,
                    is QueuedModelStatus.Verifying -> {
                        OutlinedButton(
                            onClick = onCancelOrRemove,
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.7f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("offline_model_cancel_${model.id}")
                        ) {
                            Text("Cancel", color = ErrorRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    is QueuedModelStatus.Failed -> {
                        Button(
                            onClick = onRetry,
                            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = OnAccent),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("offline_model_retry_${model.id}")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                    is QueuedModelStatus.Downloaded -> {
                        OutlinedButton(
                            onClick = onDelete,
                            border = BorderStroke(1.dp, ErrorRed.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("offline_model_delete_${model.id}")
                        ) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = ErrorRed, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete", color = ErrorRed, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
