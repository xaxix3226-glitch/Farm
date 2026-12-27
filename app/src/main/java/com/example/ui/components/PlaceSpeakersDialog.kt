package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.AspectRatio
import com.example.domain.model.Clip
import com.example.domain.model.Layout
import com.example.domain.model.NormRect
import com.example.player.ClipPlayer
import com.example.ui.theme.AccentYellow
import com.example.ui.theme.BackgroundDark
import com.example.ui.theme.DividerColor
import com.example.ui.theme.OnAccent
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceHighlight
import com.example.ui.theme.SurfaceVariantDark
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.TimeUtil

private val CyanA = Color(0xFF06B6D4)
private val YellowB = Color(0xFFFACC15)

@Composable
fun PlaceSpeakersDialog(
    clip: Clip,
    splitLayout: Layout.Split,
    aspect: AspectRatio,
    clipPlayer: ClipPlayer,
    onSave: (regionA: NormRect, regionB: NormRect) -> Unit,
    onDismiss: () -> Unit
) {
    var regionA by remember { mutableStateOf(splitLayout.regionA) }
    var regionB by remember { mutableStateOf(splitLayout.regionB) }

    val currentPositionMs by clipPlayer.currentPositionMs.collectAsState()
    val isPlaying by clipPlayer.isPlaying.collectAsState()
    val videoSize by clipPlayer.videoSize.collectAsState()

    val clipDurationMs = (clip.endMs - clip.startMs).coerceAtLeast(1000L)
    val targetAspect = if (aspect.isVerticalSplit) 1080f / 960f else 960f / 1080f

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .background(BackgroundDark),
            color = BackgroundDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Action Bar
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_speakers_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = TextSecondary
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "Place Speakers",
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            color = TextPrimary
                        )
                        Text(
                            text = "Drag or resize boxes to frame each speaker",
                            fontSize = 11.sp,
                            color = TextSecondary
                        )
                    }

                    Button(
                        onClick = {
                            onSave(regionA, regionB)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentYellow,
                            contentColor = OnAccent
                        ),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.testTag("save_speakers_button")
                    ) {
                        Text("Done", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                // Small reminder note
                Text(
                    text = "Tip: If the camera cuts between people, customize this per clip.",
                    fontSize = 11.sp,
                    color = TextTertiary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )

                // Large interactive source frame area with draggable Speaker A and Speaker B
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val (srcW, srcH) = videoSize
                    val srcAspect = srcW.toFloat() / srcH.toFloat().coerceAtLeast(1f)

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .aspectRatio(srcAspect, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black),
                        contentAlignment = Alignment.Center
                    ) {
                        val containerW = maxWidth.value
                        val containerH = maxHeight.value

                        // Underlying Video Player
                        VideoPlayerView(
                            exoPlayer = clipPlayer.exoPlayer,
                            isPlaying = isPlaying,
                            onTogglePlayPause = { clipPlayer.togglePlayPause() },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Interactive speaker boxes canvas / overlay
                        SpeakerBoxOverlay(
                            regionA = regionA,
                            regionB = regionB,
                            targetAspect = targetAspect,
                            onUpdateRegionA = { regionA = it },
                            onUpdateRegionB = { regionB = it },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Legend badges on top
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(CyanA.copy(alpha = 0.85f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Speaker A", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(YellowB.copy(alpha = 0.85f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text("Speaker B", color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Mini live split preview in bottom-right corner
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(8.dp)
                                .size(if (aspect.isVerticalSplit) 58.dp else 100.dp, if (aspect.isVerticalSplit) 100.dp else 58.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .border(1.dp, DividerColor, RoundedCornerShape(6.dp))
                                .background(Color.Black)
                        ) {
                            MiniSplitPreview(
                                regionA = regionA,
                                regionB = regionB,
                                isVertical = aspect.isVerticalSplit,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // Bottom Scrubber & Jump Thumbnails
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Timecode and Reset row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Frame: ${TimeUtil.formatMs(currentPositionMs - clip.startMs)} / ${TimeUtil.formatMs(clipDurationMs)}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextSecondary
                        )

                        OutlinedButton(
                            onClick = {
                                // Sensible defaults: A on left half, B on right half
                                regionA = NormRect(0.05f, 0.1f, 0.45f, 0.9f)
                                regionB = NormRect(0.55f, 0.1f, 0.95f, 0.9f)
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("reset_speakers_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = "Reset", modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reset", fontSize = 12.sp)
                        }
                    }

                    // Scrubber Slider
                    val relPos = (currentPositionMs - clip.startMs).coerceIn(0L, clipDurationMs).toFloat()
                    Slider(
                        value = relPos,
                        onValueChange = { targetRelMs ->
                            val exactTarget = clip.startMs + targetRelMs.toLong()
                            clipPlayer.onScrubProgress(exactTarget)
                        },
                        valueRange = 0f..clipDurationMs.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = AccentYellow,
                            activeTrackColor = AccentYellow,
                            inactiveTrackColor = SurfaceVariantDark
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    // 4 Jump Buttons across the clip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        val fractions = listOf(0.15f, 0.38f, 0.62f, 0.85f)
                        fractions.forEachIndexed { index, frac ->
                            val jumpMs = clip.startMs + (clipDurationMs * frac).toLong()
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SurfaceDark)
                                    .border(1.dp, SurfaceHighlight, RoundedCornerShape(6.dp))
                                    .clickable {
                                        clipPlayer.seekTo(jumpMs)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Jump ${index + 1} (${TimeUtil.formatMs((clipDurationMs * frac).toLong())})",
                                    fontSize = 11.sp,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeakerBoxOverlay(
    regionA: NormRect,
    regionB: NormRect,
    targetAspect: Float,
    onUpdateRegionA: (NormRect) -> Unit,
    onUpdateRegionB: (NormRect) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeDraggingId by remember { mutableStateOf<String?>(null) } // "A", "B", or null

    BoxWithConstraints(modifier = modifier) {
        val w = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val h = constraints.maxHeight.toFloat().coerceAtLeast(1f)

        // Draw boxes via Canvas
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val normX = offset.x / w
                            val normY = offset.y / h
                            // Hit test box A first
                            if (normX in regionA.left..regionA.right && normY in regionA.top..regionA.bottom) {
                                activeDraggingId = "A"
                            } else if (normX in regionB.left..regionB.right && normY in regionB.top..regionB.bottom) {
                                activeDraggingId = "B"
                            } else {
                                activeDraggingId = null
                            }
                        },
                        onDragEnd = { activeDraggingId = null },
                        onDragCancel = { activeDraggingId = null },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val deltaX = dragAmount.x / w
                            val deltaY = dragAmount.y / h

                            if (activeDraggingId == "A") {
                                val boxW = regionA.width
                                val boxH = regionA.height
                                val newLeft = (regionA.left + deltaX).coerceIn(0f, 1f - boxW)
                                val newTop = (regionA.top + deltaY).coerceIn(0f, 1f - boxH)
                                onUpdateRegionA(NormRect(newLeft, newTop, newLeft + boxW, newTop + boxH))
                            } else if (activeDraggingId == "B") {
                                val boxW = regionB.width
                                val boxH = regionB.height
                                val newLeft = (regionB.left + deltaX).coerceIn(0f, 1f - boxW)
                                val newTop = (regionB.top + deltaY).coerceIn(0f, 1f - boxH)
                                onUpdateRegionB(NormRect(newLeft, newTop, newLeft + boxW, newTop + boxH))
                            }
                        }
                    )
                }
        ) {
            // Box A
            val leftA = regionA.left * size.width
            val topA = regionA.top * size.height
            val widthA = regionA.width * size.width
            val heightA = regionA.height * size.height

            drawRect(
                color = CyanA.copy(alpha = 0.22f),
                topLeft = Offset(leftA, topA),
                size = Size(widthA, heightA)
            )
            drawRect(
                color = CyanA,
                topLeft = Offset(leftA, topA),
                size = Size(widthA, heightA),
                style = Stroke(width = 3.dp.toPx())
            )
            // Handle circles at corners
            drawCircle(CyanA, radius = 6.dp.toPx(), center = Offset(leftA, topA))
            drawCircle(CyanA, radius = 6.dp.toPx(), center = Offset(leftA + widthA, topA + heightA))

            // Box B
            val leftB = regionB.left * size.width
            val topB = regionB.top * size.height
            val widthB = regionB.width * size.width
            val heightB = regionB.height * size.height

            drawRect(
                color = YellowB.copy(alpha = 0.22f),
                topLeft = Offset(leftB, topB),
                size = Size(widthB, heightB)
            )
            drawRect(
                color = YellowB,
                topLeft = Offset(leftB, topB),
                size = Size(widthB, heightB),
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(YellowB, radius = 6.dp.toPx(), center = Offset(leftB, topB))
            drawCircle(YellowB, radius = 6.dp.toPx(), center = Offset(leftB + widthB, topB + heightB))
        }
    }
}

@Composable
private fun MiniSplitPreview(
    regionA: NormRect,
    regionB: NormRect,
    isVertical: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        if (isVertical) {
            val halfH = h * 0.5f
            // Top half: Speaker A
            drawRect(
                color = CyanA.copy(alpha = 0.45f),
                topLeft = Offset(0f, 0f),
                size = Size(w, halfH - 1f)
            )
            // Divider
            drawRect(
                color = Color.White,
                topLeft = Offset(0f, halfH - 1f),
                size = Size(w, 2f)
            )
            // Bottom half: Speaker B
            drawRect(
                color = YellowB.copy(alpha = 0.45f),
                topLeft = Offset(0f, halfH + 1f),
                size = Size(w, halfH - 1f)
            )
        } else {
            val halfW = w * 0.5f
            // Left half: Speaker A
            drawRect(
                color = CyanA.copy(alpha = 0.45f),
                topLeft = Offset(0f, 0f),
                size = Size(halfW - 1f, h)
            )
            // Divider
            drawRect(
                color = Color.White,
                topLeft = Offset(halfW - 1f, 0f),
                size = Size(2f, h)
            )
            // Right half: Speaker B
            drawRect(
                color = YellowB.copy(alpha = 0.45f),
                topLeft = Offset(halfW + 1f, 0f),
                size = Size(halfW - 1f, h)
            )
        }
    }
}
