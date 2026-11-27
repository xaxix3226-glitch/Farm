package com.example.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.export.ExportQueueItem
import com.example.export.QueueItemStatus
import com.example.ui.MainViewModel
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.Ground
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.TimeUtil

@Composable
fun QueueScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val queueItems by viewModel.queueItems.collectAsState()
    val hasDeferred = queueItems.any { it.runLater && it.status == QueueItemStatus.QUEUED }
    val hasFinished = queueItems.any {
        it.status == QueueItemStatus.DONE ||
            it.status == QueueItemStatus.FAILED ||
            it.status == QueueItemStatus.CANCELLED
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .testTag("queue_screen")
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Surface)
                        .clickable { viewModel.closeQueue() }
                        .testTag("queue_back_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back to Home",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column {
                    Text(
                        text = "Queue",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "${queueItems.size} item${if (queueItems.size == 1) "" else "s"}",
                        fontSize = 12.sp,
                        color = TextSecondary
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (hasDeferred) {
                    TextButton(
                        onClick = { viewModel.startAllDeferredExports() },
                        modifier = Modifier.testTag("queue_start_all_button")
                    ) {
                        Text(
                            text = "Start all",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Accent
                        )
                    }
                }
                if (hasFinished) {
                    TextButton(
                        onClick = { viewModel.clearFinishedQueueItems() },
                        modifier = Modifier.testTag("queue_clear_finished_button")
                    ) {
                        Text(
                            text = "Clear done",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Accent
                        )
                    }
                }
            }
        }

        if (queueItems.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp)
                    .testTag("queue_empty_state"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.HourglassTop,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "No queued renders",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Tap \"Export\" or \"Run later\" on Export to queue clips in the background.",
                        fontSize = 13.sp,
                        color = TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(queueItems, key = { it.id }) { item ->
                    QueueItemCard(
                        item = item,
                        onCancel = { viewModel.cancelQueueItem(item.id) },
                        onRetry = { viewModel.retryQueueItem(item.id) },
                        onRemove = { viewModel.removeQueueItem(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueItemCard(
    item: ExportQueueItem,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onRemove: () -> Unit
) {
    val (statusLabel, statusColor) = when (item.status) {
        QueueItemStatus.QUEUED -> (if (item.runLater) "Run later" else "Waiting") to Amber
        QueueItemStatus.RUNNING -> "Processing ${item.progressPercent}%" to Accent
        QueueItemStatus.DONE -> "Done" to Accent
        QueueItemStatus.FAILED -> "Failed" to ErrorRed
        QueueItemStatus.INTERRUPTED -> "Interrupted" to Amber
        QueueItemStatus.CANCELLED -> "Cancelled" to TextSecondary
    }
    val clipDuration = (item.endMs - item.startMs).coerceAtLeast(0L)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
            .padding(14.dp)
            .testTag("queue_item_${item.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.projectName.ifBlank { item.sourceName.substringBeforeLast(".") },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.clipTitle} · ${TimeUtil.formatMs(clipDuration)}",
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(statusColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = statusLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = statusColor
                )
            }
        }

        if (item.status == QueueItemStatus.RUNNING || item.status == QueueItemStatus.QUEUED) {
            LinearProgressIndicator(
                progress = { (item.progressPercent / 100f).coerceIn(0f, 1f) },
                color = if (item.isCoolingDown) Amber else Accent,
                trackColor = Raised,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
            Text(
                text = if (item.status == QueueItemStatus.QUEUED && !item.waitingReason.isNullOrBlank()) {
                    item.waitingReason
                } else {
                    item.phaseMessage
                },
                fontSize = 12.sp,
                color = if (item.isCoolingDown) Amber else TextSecondary
            )
        }

        if ((item.status == QueueItemStatus.FAILED || item.status == QueueItemStatus.INTERRUPTED) && !item.errorMessage.isNullOrBlank()) {
            val tint = if (item.status == QueueItemStatus.INTERRUPTED) Amber else ErrorRed
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(alpha = 0.12f))
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = item.errorMessage,
                    fontSize = 12.sp,
                    color = tint,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (item.status == QueueItemStatus.DONE) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = item.savedLocation?.let { "Saved to $it" } ?: item.phaseMessage,
                    fontSize = 12.sp,
                    color = Accent
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (item.status) {
                QueueItemStatus.QUEUED, QueueItemStatus.RUNNING -> {
                    QueueActionChip(
                        icon = Icons.Default.Close,
                        label = "Cancel",
                        tint = TextPrimary,
                        onClick = onCancel,
                        modifier = Modifier.testTag("queue_cancel_${item.id}")
                    )
                }
                QueueItemStatus.FAILED, QueueItemStatus.INTERRUPTED, QueueItemStatus.CANCELLED -> {
                    QueueActionChip(
                        icon = Icons.Default.Refresh,
                        label = "Retry",
                        tint = Accent,
                        onClick = onRetry,
                        modifier = Modifier.testTag("queue_retry_${item.id}")
                    )
                    Spacer(Modifier.width(8.dp))
                    QueueActionChip(
                        icon = Icons.Default.Delete,
                        label = "Remove",
                        tint = TextSecondary,
                        onClick = onRemove,
                        modifier = Modifier.testTag("queue_remove_${item.id}")
                    )
                }
                QueueItemStatus.DONE -> {
                    QueueActionChip(
                        icon = Icons.Default.Delete,
                        label = "Remove",
                        tint = TextSecondary,
                        onClick = onRemove,
                        modifier = Modifier.testTag("queue_remove_${item.id}")
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Raised)
            .border(1.dp, DividerColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
    }
}
