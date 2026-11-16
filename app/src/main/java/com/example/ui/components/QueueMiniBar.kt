package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Queue
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.ClipPhase
import com.example.domain.model.QueueJobStatus
import com.example.domain.model.QueuedJob
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

/**
 * Slim mini-bar pinned to the bottom of every screen while a background queue job is running or queued.
 * Displays "Processing X of Y: <Phase>" and opens QueueScreen on tap.
 */
@Composable
fun QueueMiniBar(
    queueJobs: List<QueuedJob>,
    onOpenQueue: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeJobs = queueJobs.filter {
        it.status == QueueJobStatus.PREPARING ||
            it.status == QueueJobStatus.RENDERING ||
            it.status == QueueJobStatus.QUEUED
    }
    if (activeJobs.isEmpty()) return

    val activeJob = activeJobs.first()
    val totalClips = queueJobs.filter {
        it.status in setOf(
            QueueJobStatus.QUEUED,
            QueueJobStatus.PREPARING,
            QueueJobStatus.RENDERING,
            QueueJobStatus.READY_TO_REVIEW,
            QueueJobStatus.DONE
        )
    }.sumOf { it.clips.size }.coerceAtLeast(1)

    val completedClips = queueJobs.sumOf { j ->
        j.clipProgress.count { it.phase == ClipPhase.DONE || it.phase == ClipPhase.FAILED }
    }
    val currentClipIdx = (completedClips + 1).coerceAtMost(totalClips)
    val currentClipProg = activeJob.clipProgress.firstOrNull {
        it.phase == ClipPhase.TRANSCRIBING || it.phase == ClipPhase.PLANNING || it.phase == ClipPhase.RENDERING
    } ?: activeJob.clipProgress.firstOrNull { it.phase == ClipPhase.WAITING }

    val phaseText = when {
        activeJob.status == QueueJobStatus.QUEUED && currentClipProg?.phase == ClipPhase.WAITING -> "Waiting to start"
        currentClipProg != null -> "${currentClipProg.phase.label} (${currentClipProg.progressPct}%)"
        else -> activeJob.status.label
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Surface)
            .border(width = 0.5.dp, color = DividerColor)
            .clickable(onClick = onOpenQueue)
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .testTag("queue_mini_bar")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(Accent)
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Default.Queue,
                    contentDescription = null,
                    tint = Accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Processing $currentClipIdx of $totalClips: $phaseText",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = activeJob.name,
                fontSize = 12.sp,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Open Queue",
                tint = TextSecondary,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = {
                val clipFrac = (currentClipProg?.progressPct ?: 0) / 100f
                ((completedClips + clipFrac) / totalClips.toFloat()).coerceIn(0f, 1f)
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(1.5.dp)),
            color = Accent,
            trackColor = Raised
        )
    }
}
