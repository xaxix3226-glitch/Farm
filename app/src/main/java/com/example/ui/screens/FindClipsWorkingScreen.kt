package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.findclips.FindClipsJobStatus
import com.example.domain.findclips.FindClipsStep
import com.example.domain.findclips.FindClipsStepProgress
import com.example.domain.findclips.FindClipsStepStatus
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

@Composable
fun FindClipsWorkingScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val record by viewModel.findClipsJobRecord.collectAsState()

    BackHandler {
        viewModel.backFromFindClipsWorkingToStart()
    }

    val isRunning = record.status == FindClipsJobStatus.RUNNING
    val isFailed = record.status == FindClipsJobStatus.FAILED
    val isCompleted = record.status == FindClipsJobStatus.COMPLETED
    val isCancelled = record.status == FindClipsJobStatus.CANCELLED

    val ringColor = when (record.status) {
        FindClipsJobStatus.FAILED -> ErrorRed
        FindClipsJobStatus.CANCELLED -> TextSecondary
        else -> Accent
    }
    val ringCenterSubLabel = when (record.status) {
        FindClipsJobStatus.COMPLETED -> "Ready"
        FindClipsJobStatus.FAILED -> "Failed"
        FindClipsJobStatus.CANCELLED -> "Cancelled"
        else -> record.currentStep.label
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .testTag("find_clips_working_screen"),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 600.dp)
                .fillMaxSize()
        ) {
            // Top Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = { viewModel.backFromFindClipsWorkingToStart() },
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("find_clips_working_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = if (isRunning) "Keep working in background" else "Close",
                        tint = TextPrimary
                    )
                }
                Text(
                    text = "Finding clips",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier.testTag("find_clips_working_title")
                )
            }

            // Body
            if (isFailed) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp)
                        .testTag("find_clips_error_card"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Spacer(Modifier.height(12.dp))

                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(ErrorRed.copy(alpha = 0.14f))
                            .border(2.dp, ErrorRed, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Error",
                            tint = ErrorRed,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Text(
                        text = "Couldn't find clips",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("find_clips_error_heading")
                    )

                    Text(
                        text = "Gemini did not answer. Nothing was made up, so no fake clips are shown.",
                        fontSize = 14.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Surface)
                            .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(14.dp)
                            .testTag("find_clips_error_details_box"),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Details",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            letterSpacing = 0.6.sp
                        )
                        Text(
                            text = record.errorMessage?.takeIf { it.isNotBlank() } ?: "Find Clips failed.",
                            fontSize = 13.sp,
                            color = ErrorRed,
                            modifier = Modifier.testTag("find_clips_error_message")
                        )
                    }

                    Spacer(Modifier.weight(1f, fill = false))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Ground)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { viewModel.retryFindClipsJob() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Accent,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("find_clips_retry_button")
                    ) {
                        Text(
                            text = "Try again",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    OutlinedButton(
                        onClick = { viewModel.openSettingsFromFindClipsWorking() },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("find_clips_open_settings_button")
                    ) {
                        Text(
                            text = "Open Settings",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                    }

                    Text(
                        text = "No Gemini key yet? Add it in Settings. The key stays on this phone.",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Real Progress Ring
                    Box(
                        modifier = Modifier
                            .padding(vertical = 8.dp)
                            .size(168.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val progressFraction = (record.overallProgressPercent / 100f).coerceIn(0f, 1f)
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokeWidth = 10.dp.toPx()
                            drawArc(
                                color = Raised,
                                startAngle = -90f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                            )
                            if (progressFraction > 0f) {
                                drawArc(
                                    color = ringColor,
                                    startAngle = -90f,
                                    sweepAngle = progressFraction * 360f,
                                    useCenter = false,
                                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${record.overallProgressPercent}%",
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.testTag("find_clips_progress_percent")
                            )
                            Text(
                                text = ringCenterSubLabel,
                                fontSize = 13.sp,
                                color = TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.testTag("find_clips_progress_label")
                            )
                        }
                    }

                    // 4 Real Steps
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val stepsToShow = record.steps.ifEmpty {
                            com.example.domain.findclips.FindClipsJobRecord.defaultSteps()
                        }
                        stepsToShow.forEach { stepProgress ->
                            FindClipsStepRow(stepProgress = stepProgress)
                        }
                    }

                    // Background notice / Completed Summary
                    when {
                        isRunning -> {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Surface)
                                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                                    .padding(14.dp)
                                    .testTag("find_clips_leave_notice"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Info,
                                    contentDescription = null,
                                    tint = Amber,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "You can leave this screen. We'll notify you when your clips are ready.",
                                    fontSize = 13.sp,
                                    color = TextSecondary
                                )
                            }
                        }

                        isCompleted -> {
                            val count = record.candidates.size
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Accent.copy(alpha = 0.12f))
                                    .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                    .padding(14.dp)
                                    .testTag("find_clips_completed_card"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = "Completed",
                                    tint = Accent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Found $count clip moment${if (count == 1) "" else "s"} in ${record.videoName}.",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }

                        isCancelled -> {
                            Text(
                                text = "Job cancelled.",
                                fontSize = 13.sp,
                                color = TextSecondary,
                                modifier = Modifier.testTag("find_clips_cancelled_notice")
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                }

                // Bottom Actions
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Ground)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isRunning) {
                        Button(
                            onClick = { viewModel.keepFindClipsWorkingInBackground() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Raised,
                                contentColor = TextPrimary
                            ),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                                .testTag("find_clips_background_button")
                        ) {
                            Text(
                                text = "Keep working in background",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        TextButton(
                            onClick = { viewModel.cancelFindClipsJob() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("find_clips_cancel_button")
                        ) {
                            Text(
                                text = "Cancel",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ErrorRed
                            )
                        }
                    } else if (isCompleted && record.candidates.isNotEmpty()) {
                        Button(
                            onClick = { viewModel.openFindClipsResults() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = OnAccent
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("find_clips_view_results_button")
                        ) {
                            Text(
                                text = "View clips",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        TextButton(
                            onClick = { viewModel.keepFindClipsWorkingInBackground() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("find_clips_done_home_button")
                        ) {
                            Text(
                                text = "Back to Home",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )
                        }
                    } else {
                        Button(
                            onClick = { viewModel.keepFindClipsWorkingInBackground() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Accent,
                                contentColor = OnAccent
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("find_clips_done_home_button")
                        ) {
                            Text(
                                text = "Back to Home",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        TextButton(
                            onClick = { viewModel.backFromFindClipsWorkingToStart() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("find_clips_back_to_start_button")
                        ) {
                            Text(
                                text = "Back to Find Clips",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FindClipsStepRow(
    stepProgress: FindClipsStepProgress
) {
    val stepTag = when (stepProgress.step) {
        FindClipsStep.READING_AUDIO -> "find_clips_step_reading_audio"
        FindClipsStep.TRANSCRIBING -> "find_clips_step_transcribing"
        FindClipsStep.ASKING_GEMINI -> "find_clips_step_asking_gemini"
        FindClipsStep.PICKING_MOMENTS -> "find_clips_step_picking_moments"
    }

    val borderColor = when (stepProgress.status) {
        FindClipsStepStatus.DONE -> Accent.copy(alpha = 0.55f)
        FindClipsStepStatus.RUNNING -> Accent
        FindClipsStepStatus.ERROR -> ErrorRed.copy(alpha = 0.65f)
        FindClipsStepStatus.WAITING -> DividerColor
    }

    val statusText = when (stepProgress.status) {
        FindClipsStepStatus.DONE -> "Done"
        FindClipsStepStatus.RUNNING -> "${stepProgress.progressPercent}%"
        FindClipsStepStatus.ERROR -> "Failed"
        FindClipsStepStatus.WAITING -> "Waiting"
    }

    val statusColor = when (stepProgress.status) {
        FindClipsStepStatus.DONE, FindClipsStepStatus.RUNNING -> Accent
        FindClipsStepStatus.ERROR -> ErrorRed
        FindClipsStepStatus.WAITING -> TextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 54.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .testTag(stepTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(22.dp),
            contentAlignment = Alignment.Center
        ) {
            when (stepProgress.status) {
                FindClipsStepStatus.DONE -> {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Done",
                        tint = Accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                FindClipsStepStatus.RUNNING -> {
                    CircularProgressIndicator(
                        color = Accent,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(18.dp)
                    )
                }
                FindClipsStepStatus.ERROR -> {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Failed",
                        tint = ErrorRed,
                        modifier = Modifier.size(20.dp)
                    )
                }
                FindClipsStepStatus.WAITING -> {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .border(1.5.dp, TextSecondary.copy(alpha = 0.45f), CircleShape)
                    )
                }
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stepProgress.step.label,
                fontSize = 15.sp,
                fontWeight = if (stepProgress.status == FindClipsStepStatus.RUNNING ||
                    stepProgress.status == FindClipsStepStatus.DONE
                ) {
                    FontWeight.SemiBold
                } else {
                    FontWeight.Normal
                },
                color = if (stepProgress.status == FindClipsStepStatus.WAITING) TextSecondary else TextPrimary
            )
            if (stepProgress.status == FindClipsStepStatus.RUNNING && !stepProgress.detail.isNullOrBlank()) {
                Text(
                    text = stepProgress.detail,
                    fontSize = 12.sp,
                    color = TextSecondary
                )
            }
        }

        Spacer(Modifier.width(4.dp))

        Text(
            text = statusText,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = statusColor
        )
    }
}
