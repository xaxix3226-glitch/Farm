package com.example.ui.screens.hook

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.ColorUtils
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.model.Clip
import com.example.domain.model.FLASH_COLOR_OPTIONS
import com.example.domain.model.FLASH_DURATION_SEC
import com.example.domain.model.FLASH_MAX_DURATION_SEC
import com.example.domain.model.FLASH_MAX_INTENSITY
import com.example.domain.model.FLASH_MIN_DURATION_SEC
import com.example.domain.model.FLASH_MIN_INTENSITY
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.GeminiClipAnalysis
import com.example.domain.model.HookEntranceAnimation
import com.example.domain.model.HookFlash
import com.example.domain.model.SoundCue
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.domain.model.HookTitleDuration
import com.example.ui.components.HookColorPresets
import com.example.ui.screens.resolveContrastingTextColor
import com.example.ui.theme.Accent
import com.example.ui.theme.Amber
import com.example.ui.theme.DividerColor
import com.example.ui.theme.ErrorRed
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class HookEditorTool(val label: String) {
    TEXT("Text"),
    STYLE("Style"),
    FLASH("Flash"),
    SFX("SFX"),
    POST_TEXT("Post text")
}

enum class HookTextSubTab(val label: String) {
    IDEAS("Ideas"),
    TIMING("Timing"),
    PLACEMENT("Placement")
}

private enum class SlimTimelineDragMode {
    NONE,
    RESIZE_END,
    MOVE_BAR,
    MOVE_FLASH,
    MOVE_CUE,
    SCRUB
}

private const val HOOK_BOX_WHITE = 0xFFFFFFFFL
private const val HOOK_BOX_BLACK = 0xFF0D0E11L

@Composable
fun HookTopBar(
    isBatchClipEdit: Boolean,
    onBack: () -> Unit,
    onNext: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag("hook_top_bar"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Raised)
                .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                .clickable(onClick = onBack)
                .testTag("wizard_back_button"),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = "Back",
                tint = TextPrimary,
                modifier = Modifier.size(20.dp)
            )
        }

        Text(
            text = "Hook",
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = TextPrimary,
            maxLines = 1,
            modifier = Modifier.testTag("hook_screen_title")
        )

        Button(
            onClick = onNext,
            colors = ButtonDefaults.buttonColors(
                containerColor = Accent,
                contentColor = OnAccent
            ),
            shape = RoundedCornerShape(14.dp),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
            modifier = Modifier
                .defaultMinSize(minWidth = 68.dp, minHeight = 48.dp)
                .testTag("hook_next_button")
        ) {
            Text(
                text = if (isBatchClipEdit) "Back to batch" else "Next",
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}

@Composable
fun HookVerticalRail(
    activeTool: HookEditorTool?,
    onSelectTool: (HookEditorTool) -> Unit,
    onResetHookPosition: () -> Unit,
    onSaveAsTemplate: (() -> Unit)?,
    onCloseProject: (() -> Unit)?,
    isBatchClipEdit: Boolean,
    modifier: Modifier = Modifier
) {
    var showOverflowMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .width(68.dp)
            .padding(end = 10.dp)
            .testTag("hook_vertical_rail"),
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        HookEditorTool.entries.forEach { tool ->
            val selected = activeTool == tool
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (selected) Accent else Raised,
                border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onSelectTool(tool) }
                    .testTag("hook_rail_${tool.name.lowercase()}")
            ) {
                Box(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tool.label,
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (selected) OnAccent else TextPrimary,
                        textAlign = TextAlign.Center,
                        maxLines = 2
                    )
                }
            }
        }

        Box {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Raised,
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .fillMaxWidth()
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showOverflowMenu = true }
                    .testTag("editor_overflow_menu_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.MoreVert,
                        contentDescription = "Hook options menu",
                        tint = TextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            DropdownMenu(
                expanded = showOverflowMenu,
                onDismissRequest = { showOverflowMenu = false },
                containerColor = Raised
            ) {
                DropdownMenuItem(
                    text = { Text("Reset hook position", color = TextPrimary) },
                    onClick = {
                        showOverflowMenu = false
                        onResetHookPosition()
                    },
                    modifier = Modifier.testTag("hook_reset_position_menu_item")
                )
                if (onSaveAsTemplate != null) {
                    DropdownMenuItem(
                        text = { Text("Save as template", color = TextPrimary) },
                        onClick = {
                            showOverflowMenu = false
                            onSaveAsTemplate()
                        },
                        modifier = Modifier.testTag("editor_save_as_template_item")
                    )
                }
                if (onCloseProject != null && !isBatchClipEdit) {
                    DropdownMenuItem(
                        text = { Text("Close project", color = ErrorRed) },
                        onClick = {
                            showOverflowMenu = false
                            onCloseProject()
                        },
                        modifier = Modifier.testTag("wizard_close_button")
                    )
                }
            }
        }
    }
}

private fun flashBoundsPx(
    flash: HookFlash,
    clipDurSec: Float,
    trackW: Float,
    minFlashVisualPx: Float
): Pair<Float, Float> {
    val safeDur = clipDurSec.coerceAtLeast(0.1f)
    val ownDur = if (flash.durationSec.isFinite()) {
        flash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
    } else {
        FLASH_DURATION_SEC
    }
    val rawLeft = ((flash.startSec / safeDur) * trackW).coerceIn(0f, trackW)
    val rawRight = (((flash.startSec + ownDur) / safeDur) * trackW).coerceIn(rawLeft, trackW)
    val visualW = maxOf(minFlashVisualPx, rawRight - rawLeft).coerceAtMost(trackW)
    val left = rawLeft.coerceAtMost((trackW - visualW).coerceAtLeast(0f))
    val right = (left + visualW).coerceAtMost(trackW)
    return left to right
}

@Composable
fun HookSlimTimeline(
    activeClip: Clip,
    hookTitle: HookTitle,
    flashes: List<HookFlash>,
    selectedFlashId: String?,
    previewTimeMs: Long,
    clipDurationMs: Long,
    onSeekTo: (Long) -> Unit,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onSelectFlash: (String?) -> Unit,
    onMoveFlash: (String, Float, Boolean) -> Unit,
    cues: List<SoundCue> = emptyList(),
    selectedCueId: String? = null,
    onSelectCue: (String) -> Unit = {},
    onMoveCue: (String, Float) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val clipDurSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
    val (windowStartMs, windowEndMs) = HookTitleRenderer.resolvedWindowMs(hookTitle, clipDurationMs)
    val startSec = (windowStartMs / 1000f).coerceIn(0f, clipDurSec)
    val endSec = ((windowEndMs ?: clipDurationMs) / 1000f).coerceIn(startSec, clipDurSec)
    val barDurSec = (endSec - startSec).coerceIn(0f, clipDurSec)

    val latestStartSec by rememberUpdatedState(startSec)
    val latestDurSec by rememberUpdatedState(barDurSec)
    val latestClipDurSec by rememberUpdatedState(clipDurSec)
    val latestClipStartMs by rememberUpdatedState(activeClip.startMs)
    val latestClipDurMs by rememberUpdatedState(clipDurationMs)
    val latestFlashes by rememberUpdatedState(flashes)
    val latestSelectedFlashId by rememberUpdatedState(selectedFlashId)
    val latestCues by rememberUpdatedState(cues)

    val trackHeightDp = 36.dp
    val handleHitPx = with(density) { 28.dp.toPx() }
    val minBarVisualPx = with(density) { 36.dp.toPx() }
    val minFlashVisualPx = with(density) { 20.dp.toPx() }
    val flashHitPadPx = with(density) { 8.dp.toPx() }
    val barTextPaint = remember(density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = OnAccent.toArgb()
            typeface = Typeface.DEFAULT_BOLD
            textSize = with(density) { 11.sp.toPx() }
        }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Surface,
        border = BorderStroke(1.dp, DividerColor),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .testTag("hook_timing_card")
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeightDp)
                .pointerInput(activeClip.id, hookTitle.enabled) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val trackW = size.width.toFloat().coerceAtLeast(1f)
                        var localStart = latestStartSec
                        var localDur = latestDurSec
                        val totalDur = latestClipDurSec

                        val barLeftPx = (localStart / totalDur) * trackW
                        val rawBarRightPx = ((localStart + localDur) / totalDur) * trackW
                        val barRightPx = maxOf(barLeftPx + minBarVisualPx, rawBarRightPx).coerceAtMost(trackW)

                        var dragFlashId: String? = null
                        var dragFlashOriginStart = 0f
                        var dragFlashCurrentStart = 0f
                        var dragFlashMoved = false
                        val downX = down.position.x
                        val touchSlop = viewConfiguration.touchSlop

                        val flashesSnapshot = latestFlashes
                        val hitCandidates = flashesSnapshot.mapNotNull { f ->
                            val (fl, fr) = flashBoundsPx(f, totalDur, trackW, minFlashVisualPx)
                            if (downX in (fl - flashHitPadPx)..(fr + flashHitPadPx)) {
                                val center = (fl + fr) * 0.5f
                                Triple(f, f.id == latestSelectedFlashId, abs(downX - center))
                            } else {
                                null
                            }
                        }
                        val hitFlash = hitCandidates
                            .sortedWith(compareByDescending<Triple<HookFlash, Boolean, Float>> { it.second }.thenBy { it.third })
                            .firstOrNull()?.first

                        // Sound markers live in the lower half of the track.
                        val hitCue = if (down.position.y >= size.height * 0.5f) {
                            latestCues
                                .filter { abs(downX - (it.startSec / totalDur) * trackW) <= 14.dp.toPx() }
                                .minByOrNull { abs(downX - (it.startSec / totalDur) * trackW) }
                        } else {
                            null
                        }
                        if (hitCue != null) onSelectCue(hitCue.id)

                        val mode = if (hitCue != null) {
                            SlimTimelineDragMode.MOVE_CUE
                        } else if (hitFlash != null) {
                            dragFlashId = hitFlash.id
                            dragFlashOriginStart = hitFlash.startSec
                            dragFlashCurrentStart = hitFlash.startSec
                            onSelectFlash(hitFlash.id)
                            SlimTimelineDragMode.MOVE_FLASH
                        } else {
                            val distEnd = abs(downX - barRightPx)
                            val inRightZone = distEnd <= handleHitPx && downX >= barLeftPx
                            when {
                                !hookTitle.enabled -> SlimTimelineDragMode.SCRUB
                                inRightZone -> SlimTimelineDragMode.RESIZE_END
                                downX in (barLeftPx - 12f)..(barRightPx + 12f) -> SlimTimelineDragMode.MOVE_BAR
                                else -> SlimTimelineDragMode.SCRUB
                            }
                        }

                        if (mode == SlimTimelineDragMode.SCRUB) {
                            val frac = (downX / trackW).coerceIn(0f, 1f)
                            onSeekTo(latestClipStartMs + (frac * latestClipDurMs).toLong())
                        }
                        down.consume()

                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) {
                                if (mode == SlimTimelineDragMode.MOVE_FLASH && dragFlashMoved && dragFlashId != null) {
                                    onMoveFlash(dragFlashId, dragFlashCurrentStart, false)
                                }
                                break
                            }
                            val change = pressed[0]
                            val deltaX = change.positionChange().x
                            change.consume()

                            when (mode) {
                                SlimTimelineDragMode.RESIZE_END -> {
                                    if (abs(deltaX) > 0.1f) {
                                        val deltaSec = (deltaX / trackW) * totalDur
                                        val minDur = minOf(1f, (totalDur - localStart).coerceAtLeast(0f))
                                        val maxDur = (totalDur - localStart).coerceAtLeast(0f)
                                        localDur = (localDur + deltaSec).coerceIn(minDur, maxDur)
                                        onUpdateHook {
                                            it.copy(
                                                startSec = localStart,
                                                durationSec = localDur,
                                                durationMode = HookTitleDuration.FirstSeconds(localDur.roundToInt().coerceAtLeast(1)),
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                }
                                SlimTimelineDragMode.MOVE_BAR -> {
                                    if (abs(deltaX) > 0.1f) {
                                        val deltaSec = (deltaX / trackW) * totalDur
                                        val maxStart = (totalDur - localDur).coerceAtLeast(0f)
                                        localStart = (localStart + deltaSec).coerceIn(0f, maxStart)
                                        onUpdateHook {
                                            it.copy(
                                                startSec = localStart,
                                                durationSec = localDur,
                                                durationMode = HookTitleDuration.FirstSeconds(localDur.roundToInt().coerceAtLeast(1)),
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                }
                                SlimTimelineDragMode.MOVE_FLASH -> {
                                    val fid = dragFlashId
                                    if (fid != null) {
                                        val totalMovePx = change.position.x - downX
                                        if (dragFlashMoved || abs(totalMovePx) > touchSlop * 0.4f) {
                                            dragFlashMoved = true
                                            val draggedDur = latestFlashes.find { it.id == fid }?.durationSec
                                                ?.takeIf { it.isFinite() }
                                                ?.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                                                ?: FLASH_DURATION_SEC
                                            val maxFlashStart = (totalDur - draggedDur).coerceAtLeast(0f)
                                            val targetStart = (dragFlashOriginStart + (totalMovePx / trackW) * totalDur)
                                                .coerceIn(0f, maxFlashStart)
                                            if (abs(targetStart - dragFlashCurrentStart) > 0.001f) {
                                                dragFlashCurrentStart = targetStart
                                                onMoveFlash(fid, targetStart, true)
                                            }
                                        }
                                    }
                                }
                                SlimTimelineDragMode.MOVE_CUE -> {
                                    if (hitCue != null && abs(change.position.x - downX) > touchSlop * 0.4f) {
                                        onMoveCue(hitCue.id, (change.position.x / trackW).coerceIn(0f, 1f) * totalDur)
                                    }
                                }
                                SlimTimelineDragMode.SCRUB -> {
                                    val frac = (change.position.x / trackW).coerceIn(0f, 1f)
                                    onSeekTo(latestClipStartMs + (frac * latestClipDurMs).toLong())
                                }
                                SlimTimelineDragMode.NONE -> Unit
                            }
                        }
                    }
                }
                .testTag("hook_timing_track")
        ) {
            val w = size.width
            val h = size.height
            val padY = 4.dp.toPx()
            val barH = (h - padY * 2f).coerceAtLeast(10f)
            val radius = 8.dp.toPx()

            drawRect(color = Color(0xFF1A1C19), topLeft = Offset.Zero, size = Size(w, h))

            val barLeft = ((startSec / clipDurSec) * w).coerceIn(0f, w)
            val rawBarRight = ((endSec / clipDurSec) * w).coerceIn(barLeft, w)
            val barRight = if (hookTitle.enabled) {
                maxOf(barLeft + minBarVisualPx, rawBarRight).coerceAtMost(w)
            } else {
                rawBarRight
            }
            val barW = (barRight - barLeft).coerceAtLeast(0f)

            if (hookTitle.enabled && barW > 2f) {
                drawRoundRect(
                    color = Accent,
                    topLeft = Offset(barLeft, padY),
                    size = Size(barW, barH),
                    cornerRadius = CornerRadius(radius, radius)
                )

                val handleW = 22.dp.toPx().coerceAtMost(barW)
                val labelSpace = (barW - handleW - 10.dp.toPx()).coerceAtLeast(0f)
                if (labelSpace > 12.dp.toPx()) {
                    val label = hookTitle.text.ifBlank { "Hook" }
                    clipRect(
                        left = barLeft + 8.dp.toPx(),
                        top = padY,
                        right = barLeft + 8.dp.toPx() + labelSpace,
                        bottom = padY + barH
                    ) {
                        val baseline = padY + barH * 0.5f - (barTextPaint.descent() + barTextPaint.ascent()) * 0.5f
                        drawContext.canvas.nativeCanvas.drawText(
                            label,
                            barLeft + 8.dp.toPx(),
                            baseline,
                            barTextPaint
                        )
                    }
                }

                val cx = barRight - handleW * 0.48f
                val cy = padY + barH * 0.5f
                val chevHalf = 4.dp.toPx()
                val chevPath = Path().apply {
                    moveTo(cx - chevHalf * 0.45f, cy - chevHalf)
                    lineTo(cx + chevHalf * 0.55f, cy)
                    lineTo(cx - chevHalf * 0.45f, cy + chevHalf)
                }
                drawPath(
                    path = chevPath,
                    color = OnAccent,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            val orderedFlashes = flashes.sortedBy { it.id == selectedFlashId }
            val flashRadius = 6.dp.toPx()
            for (flash in orderedFlashes) {
                val (fLeft, fRight) = flashBoundsPx(flash, clipDurSec, w, minFlashVisualPx)
                val fW = (fRight - fLeft).coerceAtLeast(2f)
                val isSelected = flash.id == selectedFlashId
                val fTop = padY + 2.dp.toPx()
                val fH = (barH - 4.dp.toPx()).coerceAtLeast(6f)
                val flashColor = Color(flash.colorArgb)

                drawRoundRect(
                    color = flashColor.copy(alpha = 0.92f),
                    topLeft = Offset(fLeft, fTop),
                    size = Size(fW, fH),
                    cornerRadius = CornerRadius(flashRadius, flashRadius)
                )
                drawRoundRect(
                    color = if (isSelected) TextPrimary else Color(0xCC0D0E11),
                    topLeft = Offset(fLeft, fTop),
                    size = Size(fW, fH),
                    cornerRadius = CornerRadius(flashRadius, flashRadius),
                    style = Stroke(width = if (isSelected) 2.dp.toPx() else 1.dp.toPx())
                )

                val boltCx = fLeft + fW * 0.5f
                val boltCy = fTop + fH * 0.5f
                val bw = 3.dp.toPx()
                val bh = 5.5.dp.toPx()
                val boltPath = Path().apply {
                    moveTo(boltCx + bw * 0.25f, boltCy - bh)
                    lineTo(boltCx - bw * 0.75f, boltCy + bh * 0.1f)
                    lineTo(boltCx + bw * 0.05f, boltCy + bh * 0.1f)
                    lineTo(boltCx - bw * 0.25f, boltCy + bh)
                    lineTo(boltCx + bw * 0.75f, boltCy - bh * 0.1f)
                    lineTo(boltCx - bw * 0.05f, boltCy - bh * 0.1f)
                    close()
                }
                drawPath(path = boltPath, color = Color(0xEE0D0E11))
            }

            for (flash in flashes) {
                if (flash.soundId != null) {
                    val x = ((flash.startSec / clipDurSec) * w).coerceIn(4.dp.toPx(), w - 4.dp.toPx())
                    drawCircle(color = TextPrimary, radius = 3.dp.toPx(), center = Offset(x, padY + 3.dp.toPx()))
                }
            }
            for (cue in cues) {
                val x = ((cue.startSec / clipDurSec) * w).coerceIn(5.dp.toPx(), w - 5.dp.toPx())
                val center = Offset(x, h - 8.dp.toPx())
                drawCircle(color = Color(0xFF0D0E11), radius = 7.dp.toPx(), center = center)
                drawCircle(color = if (cue.id == selectedCueId) TextPrimary else Color(0xFF00E5FF), radius = 5.dp.toPx(), center = center)
            }

            val playheadFrac = (previewTimeMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
            val playheadX = (playheadFrac * w).coerceIn(1.5.dp.toPx(), (w - 1.5.dp.toPx()).coerceAtLeast(1.5.dp.toPx()))
            drawLine(
                color = TextPrimary,
                start = Offset(playheadX, 0f),
                end = Offset(playheadX, h),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun HookTextTrayContent(
    hookTitle: HookTitle,
    geminiAnalysis: GeminiClipAnalysis,
    hookInstruction: String,
    onInstructionChange: (String) -> Unit,
    clipDurationMs: Long,
    selectedSubTab: HookTextSubTab,
    onSelectSubTab: (HookTextSubTab) -> Unit,
    compactForKeyboard: Boolean,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onDisableHook: () -> Unit,
    onRegenerateHooks: (String) -> Unit,
    onRetryAnalysis: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val clipDurSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
    val (windowStartMs, windowEndMs) = HookTitleRenderer.resolvedWindowMs(hookTitle, clipDurationMs)
    val startSec = (windowStartMs / 1000f).coerceIn(0f, clipDurSec)
    val endSec = ((windowEndMs ?: clipDurationMs) / 1000f).coerceIn(startSec, clipDurSec)
    val readoutText = String.format(Locale.US, "%.1fs - %.1fs of %.1fs", startSec, endSec, clipDurSec)
    val isWholeClip = hookTitle.durationMode is HookTitleDuration.WholeClip &&
        hookTitle.durationSec == null &&
        hookTitle.startSec <= 0.01f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Hook input stays visible even when keyboard is open
        OutlinedTextField(
            value = hookTitle.text,
            onValueChange = { nextText ->
                onUpdateHook {
                    it.copy(
                        text = nextText,
                        enabled = nextText.isNotBlank(),
                        useCustomStyling = true
                    )
                }
            },
            placeholder = { Text("Type a catchy 3-7 word hook...", color = TextSecondary, fontSize = 13.sp) },
            singleLine = true,
            trailingIcon = {
                if (hookTitle.text.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            onUpdateHook { it.copy(text = "", enabled = false) }
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("hook_clear_text_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Clear,
                            contentDescription = "Clear hook text",
                            tint = TextSecondary
                        )
                    }
                }
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Accent,
                unfocusedBorderColor = DividerColor,
                focusedTextColor = TextPrimary,
                unfocusedTextColor = TextPrimary,
                focusedContainerColor = Raised,
                unfocusedContainerColor = Raised
            ),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("hook_text_input")
        )

        if (!compactForKeyboard) {
            val isAnalyzing = geminiAnalysis.status == GeminiAnalysisStatus.ANALYZING
            val hasHooks = geminiAnalysis.hooks.isNotEmpty()
            val ideasActionLabel = when {
                isAnalyzing -> "Generating..."
                hasHooks -> "Regenerate"
                else -> "Generate ideas"
            }

            // Sub-mode pills row: Ideas | Timing | Placement
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                listOf(
                    HookTextSubTab.IDEAS to ideasActionLabel,
                    HookTextSubTab.TIMING to "Timing",
                    HookTextSubTab.PLACEMENT to "Placement"
                ).forEach { (tab, label) ->
                    val selected = selectedSubTab == tab
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) Accent else Raised,
                        border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelectSubTab(tab) }
                            .testTag("hook_text_subtab_${tab.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if (tab == HookTextSubTab.IDEAS) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesome,
                                    contentDescription = null,
                                    tint = if (selected) OnAccent else Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                                color = if (selected) OnAccent else TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            when (selectedSubTab) {
                HookTextSubTab.IDEAS -> {
                    // Instruction box directly above Generate / Regenerate row
                    OutlinedTextField(
                        value = hookInstruction,
                        onValueChange = onInstructionChange,
                        placeholder = {
                            Text(
                                "Tell it what you want (e.g. more dramatic, include the lawyer's name)",
                                color = TextSecondary,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedContainerColor = Raised,
                            unfocusedContainerColor = Raised
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("hook_instruction_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (geminiAnalysis.status) {
                            GeminiAnalysisStatus.ANALYZING -> {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Raised)
                                        .padding(horizontal = 10.dp, vertical = 10.dp)
                                        .testTag("hook_analyzing_indicator"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = Accent,
                                        modifier = Modifier.size(15.dp),
                                        strokeWidth = 2.dp
                                    )
                                    Text(
                                        text = "Generating ideas...",
                                        fontSize = 11.sp,
                                        color = TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                            GeminiAnalysisStatus.MISSING_KEY -> {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Amber.copy(alpha = 0.14f))
                                        .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("hook_missing_key_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Key,
                                        contentDescription = "Gemini API key missing",
                                        tint = Amber,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = geminiAnalysis.errorMessage ?: "Add Gemini key in Settings",
                                        fontSize = 11.sp,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("hook_missing_key_text")
                                    )
                                    Button(
                                        onClick = onOpenSettings,
                                        colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = OnAccent),
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("hook_open_settings_button")
                                    ) {
                                        Text("Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            GeminiAnalysisStatus.ERROR -> {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(ErrorRed.copy(alpha = 0.14f))
                                        .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("hook_error_banner"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = "Hook generation failed",
                                        tint = ErrorRed,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = geminiAnalysis.errorMessage ?: "Hook generation failed.",
                                        fontSize = 11.sp,
                                        color = TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("hook_error_text")
                                    )
                                    OutlinedButton(
                                        onClick = onRetryAnalysis,
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 48.dp)
                                            .testTag("hook_retry_button")
                                    ) {
                                        Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                                    }
                                }
                            }
                            GeminiAnalysisStatus.READY, GeminiAnalysisStatus.IDLE -> {
                                if (geminiAnalysis.hooks.isEmpty()) {
                                    val hooksNote = geminiAnalysis.hooksErrorMessage?.takeIf { it.isNotBlank() }
                                    Text(
                                        text = hooksNote ?: "Tap Generate ideas or type your own above.",
                                        fontSize = 11.sp,
                                        color = if (hooksNote != null) Amber else TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("hook_empty_suggestions_text")
                                    )
                                } else {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Raised,
                            border = BorderStroke(1.dp, DividerColor),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .alpha(if (isAnalyzing) 0.5f else 1f)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !isAnalyzing) { onRegenerateHooks(hookInstruction) }
                                .testTag("hook_regenerate_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = if (hasHooks) "Regenerate ideas" else "Generate ideas",
                                    tint = Accent,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (hasHooks) "Regenerate" else "Generate",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Horizontal strip: "None" + Gemini suggestions
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val isNoneSelected = !hookTitle.enabled
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isNoneSelected) Accent.copy(alpha = 0.18f) else Raised,
                            border = BorderStroke(1.5.dp, if (isNoneSelected) Accent else DividerColor),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onDisableHook() }
                                .testTag("hook_option_none_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Block,
                                    contentDescription = "No hook",
                                    tint = if (isNoneSelected) Accent else TextSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "None",
                                    fontSize = 12.sp,
                                    fontWeight = if (isNoneSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isNoneSelected) Accent else TextPrimary
                                )
                            }
                        }

                        geminiAnalysis.hooks.forEachIndexed { idx, hook ->
                            val isSelected = hookTitle.enabled && hookTitle.text.trim() == hook.trim()
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) Accent.copy(alpha = 0.18f) else Raised,
                                border = BorderStroke(1.5.dp, if (isSelected) Accent else DividerColor),
                                modifier = Modifier
                                    .widthIn(min = 120.dp, max = 210.dp)
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onUpdateHook {
                                            it.copy(
                                                text = hook,
                                                enabled = true,
                                                useCustomStyling = true
                                            )
                                        }
                                    }
                                    .testTag("hook_option_card_$idx")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = hook,
                                        fontSize = 11.sp,
                                        lineHeight = 14.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isSelected) Accent else TextPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Default.Check,
                                            contentDescription = "Selected hook",
                                            tint = Accent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                HookTextSubTab.TIMING -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Hook timing",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = readoutText,
                                fontSize = 12.sp,
                                color = TextSecondary,
                                modifier = Modifier.testTag("hook_timing_readout")
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isWholeClip) Accent.copy(alpha = 0.18f) else Raised,
                            border = BorderStroke(1.dp, if (isWholeClip) Accent else DividerColor),
                            modifier = Modifier
                                .defaultMinSize(minHeight = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = hookTitle.enabled) {
                                    onUpdateHook {
                                        it.copy(
                                            startSec = 0f,
                                            durationSec = null,
                                            durationMode = HookTitleDuration.WholeClip,
                                            useCustomStyling = true
                                        )
                                    }
                                }
                                .testTag("hook_whole_clip_button")
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Whole clip",
                                    fontSize = 12.sp,
                                    fontWeight = if (isWholeClip) FontWeight.Bold else FontWeight.SemiBold,
                                    color = if (isWholeClip) Accent else TextPrimary
                                )
                            }
                        }
                    }

                    Text(
                        text = "Drag the green bar or arrow on the timeline above to adjust timing.",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }

                HookTextSubTab.PLACEMENT -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Drag to move · pinch to resize · twist to rotate",
                                fontSize = 11.sp,
                                color = TextSecondary,
                                modifier = Modifier.testTag("hook_gesture_hint_text")
                            )
                            if (hookTitle.positionPreset == HookPositionPreset.CUSTOM) {
                                Text(
                                    text = "Custom",
                                    fontSize = 11.sp,
                                    color = Accent,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.testTag("hook_pos_custom_badge")
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                HookPositionPreset.TOP,
                                HookPositionPreset.MIDDLE,
                                HookPositionPreset.BOTTOM
                            ).forEach { preset ->
                                val selected = hookTitle.positionPreset == preset
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) Accent else Raised,
                                    border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = hookTitle.enabled) {
                                            onUpdateHook {
                                                it.copy(
                                                    positionPreset = preset,
                                                    positionX = 0.5f,
                                                    positionY = preset.defaultY,
                                                    useCustomStyling = true
                                                )
                                            }
                                        }
                                        .testTag("hook_pos_${preset.name.lowercase()}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = preset.label,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) OnAccent else TextPrimary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HookStyleTrayContent(
    hookTitle: HookTitle,
    currentFontLabel: String,
    onUpdateHook: ((HookTitle) -> HookTitle) -> Unit,
    onOpenFontPicker: () -> Unit,
    onPickCustomTextColor: () -> Unit
) {
    val controlsEnabled = hookTitle.enabled
    val boxLum = ColorUtils.calculateLuminance(hookTitle.boxColor.toInt() or 0xFF000000.toInt())
    val isNoneSelected = !hookTitle.boxEnabled
    val isWhiteSelected = hookTitle.boxEnabled && boxLum > 0.5
    val isBlackSelected = hookTitle.boxEnabled && boxLum <= 0.5

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hook_style_tray"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Horizontal strip 1: Box style (None / White / Black) + Text colors + Custom + Font picker
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StylePillButton(
                label = "None",
                selected = isNoneSelected,
                enabled = controlsEnabled,
                testTag = "hook_box_none_button"
            ) {
                onUpdateHook {
                    it.copy(
                        boxEnabled = false,
                        boxGradientEndColor = null,
                        useCustomStyling = true
                    )
                }
            }
            StylePillButton(
                label = "White",
                selected = isWhiteSelected,
                enabled = controlsEnabled,
                testTag = "hook_box_white_button"
            ) {
                onUpdateHook { cur ->
                    val readableText = resolveContrastingTextColor(
                        textColor = cur.textColor,
                        boxEnabled = true,
                        boxColor = HOOK_BOX_WHITE
                    )
                    cur.copy(
                        boxEnabled = true,
                        boxColor = HOOK_BOX_WHITE,
                        boxGradientEndColor = null,
                        textColor = readableText,
                        useCustomStyling = true
                    )
                }
            }
            StylePillButton(
                label = "Black",
                selected = isBlackSelected,
                enabled = controlsEnabled,
                testTag = "hook_box_black_button"
            ) {
                onUpdateHook { cur ->
                    val readableText = resolveContrastingTextColor(
                        textColor = cur.textColor,
                        boxEnabled = true,
                        boxColor = HOOK_BOX_BLACK
                    )
                    cur.copy(
                        boxEnabled = true,
                        boxColor = HOOK_BOX_BLACK,
                        boxGradientEndColor = null,
                        textColor = readableText,
                        useCustomStyling = true
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(26.dp)
                    .background(DividerColor)
            )

            HookColorPresets.textSolidColors.forEachIndexed { idx, col ->
                val isSelected = (hookTitle.textColor and 0xFFFFFFL) == (col and 0xFFFFFFL)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = controlsEnabled) {
                            onUpdateHook { cur ->
                                val readableText = resolveContrastingTextColor(
                                    textColor = col,
                                    boxEnabled = cur.boxEnabled,
                                    boxColor = cur.boxColor
                                )
                                cur.copy(
                                    textColor = readableText,
                                    textGradientEndColor = null,
                                    useCustomStyling = true
                                )
                            }
                        }
                        .testTag("hook_text_color_swatch_$idx")
                ) {
                    val c1 = Color(col.toInt() or 0xFF000000.toInt())
                    val borderCol = if (isSelected) Accent else TextPrimary.copy(alpha = 0.25f)
                    Box(
                        modifier = Modifier
                            .size(if (isSelected) 28.dp else 24.dp)
                            .clip(CircleShape)
                            .background(c1)
                            .border(if (isSelected) 2.5.dp else 1.dp, borderCol, CircleShape)
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Raised,
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = controlsEnabled, onClick = onPickCustomTextColor)
                    .testTag("hook_text_custom_color_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = "Pick custom text color",
                        tint = Accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Text("Custom", fontSize = 12.sp, color = TextPrimary, fontWeight = FontWeight.Medium)
                }
            }
        }

        // Horizontal strip 2: Font selector + Entrance animation pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Raised,
                border = BorderStroke(1.dp, DividerColor),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = controlsEnabled, onClick = onOpenFontPicker)
                    .testTag("hook_font_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Font", fontSize = 12.sp, color = TextSecondary)
                    Text(
                        text = "$currentFontLabel \u203A",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Accent,
                        maxLines = 1
                    )
                }
            }

            Box(
                modifier = Modifier
                    .width(1.dp)
                    .height(26.dp)
                    .background(DividerColor)
            )

            HookEntranceAnimation.entries.forEach { anim ->
                val selected = hookTitle.entranceAnimation == anim
                StylePillButton(
                    label = anim.label,
                    selected = selected,
                    enabled = controlsEnabled,
                    testTag = "hook_entrance_${anim.name.lowercase()}"
                ) {
                    onUpdateHook { it.copy(entranceAnimation = anim, useCustomStyling = true) }
                }
            }
        }

        // Compact Size slider underneath
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "Size",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary,
                modifier = Modifier.width(40.dp)
            )
            Slider(
                value = hookTitle.sizeScale.coerceIn(0.6f, 1.8f),
                onValueChange = { scale ->
                    onUpdateHook { it.copy(sizeScale = scale.coerceIn(0.6f, 1.8f), useCustomStyling = true) }
                },
                valueRange = 0.6f..1.8f,
                enabled = controlsEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = Accent,
                    activeTrackColor = Accent,
                    inactiveTrackColor = Raised
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("hook_size_slider")
            )
            Text(
                text = String.format(Locale.US, "%.0f%%", hookTitle.sizeScale * 100f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Accent,
                modifier = Modifier.width(42.dp),
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
private fun StylePillButton(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Accent else Raised,
        border = BorderStroke(1.dp, if (selected) Accent else DividerColor),
        modifier = Modifier
            .defaultMinSize(minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.5f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) OnAccent else TextPrimary,
                maxLines = 1
            )
        }
    }
}

@Composable
fun HookFlashTrayContent(
    flashes: List<HookFlash>,
    selectedFlashId: String?,
    previewTimeMs: Long,
    clipDurationMs: Long,
    lastFlashColorArgb: Long,
    fadeInSec: Float,
    fadeOutSec: Float,
    onAddFlash: (Long, Float) -> Unit,
    onUpdateFlashColor: (String, Long) -> Unit,
    onOpenFlashColorPicker: (String?) -> Unit,
    onUpdateFlashIntensity: (String, Float, Boolean) -> Unit,
    onUpdateFlashDuration: (String, Float, Boolean) -> Unit,
    onDeleteFlash: (String) -> Unit,
    onUpdateFadeIn: (Float) -> Unit,
    onUpdateFadeOut: (Float) -> Unit
) {
    val clipDurSec = (clipDurationMs / 1000f).coerceAtLeast(0.1f)
    val selectedFlash = flashes.find { it.id == selectedFlashId }
    var showAddFlashMenu by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("hook_flash_tray"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Row 1: + Add flash, Delete, selected flash timing readout
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                OutlinedButton(
                    onClick = { showAddFlashMenu = true },
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DividerColor),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Raised,
                        contentColor = TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("add_flash_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(lastFlashColorArgb))
                            .border(0.75.dp, TextPrimary.copy(alpha = 0.45f), CircleShape)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = null,
                        tint = Accent,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Add flash",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }

                DropdownMenu(
                    expanded = showAddFlashMenu,
                    onDismissRequest = { showAddFlashMenu = false },
                    containerColor = Surface
                ) {
                    FLASH_COLOR_OPTIONS.forEach { option ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = option.label,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            },
                            leadingIcon = {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Color(option.argb))
                                        .border(1.dp, DividerColor, CircleShape)
                                )
                            },
                            onClick = {
                                showAddFlashMenu = false
                                val maxStart = (clipDurSec - FLASH_DURATION_SEC).coerceAtLeast(0f)
                                val startAtPlayhead = (previewTimeMs / 1000f).coerceIn(0f, maxStart)
                                onAddFlash(option.argb, startAtPlayhead)
                            },
                            modifier = Modifier.testTag("add_flash_choice_${option.id}")
                        )
                    }
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "Custom...",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Accent
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = null,
                                tint = Accent,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showAddFlashMenu = false
                            onOpenFlashColorPicker(null)
                        },
                        modifier = Modifier.testTag("add_flash_choice_custom")
                    )
                }
            }

            if (selectedFlash != null) {
                val colorLabel = FLASH_COLOR_OPTIONS.find { it.argb == selectedFlash.colorArgb }?.label
                    ?: String.format(Locale.US, "#%06X", selectedFlash.colorArgb and 0xFFFFFFL)
                val ownDur = if (selectedFlash.durationSec.isFinite()) {
                    selectedFlash.durationSec.coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                } else {
                    FLASH_DURATION_SEC
                }
                val flashEndSec = (selectedFlash.startSec + ownDur).coerceAtMost(clipDurSec)
                Text(
                    text = String.format(Locale.US, "%s · %.1fs-%.1fs", colorLabel, selectedFlash.startSec, flashEndSec),
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("selected_flash_info")
                )
            } else {
                Text(
                    text = if (flashes.isEmpty()) "Add a flash or adjust fades." else "Tap a flash on the timeline.",
                    fontSize = 11.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }

            OutlinedButton(
                onClick = { selectedFlash?.let { onDeleteFlash(it.id) } },
                enabled = selectedFlash != null,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(
                    1.dp,
                    if (selectedFlash != null) ErrorRed.copy(alpha = 0.6f) else DividerColor
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (selectedFlash != null) ErrorRed.copy(alpha = 0.12f) else Raised,
                    contentColor = ErrorRed,
                    disabledContainerColor = Raised,
                    disabledContentColor = TextSecondary
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("delete_flash_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Delete selected flash",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Delete", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }

        // Row 2: All 10 preset flash colors + Custom
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FLASH_COLOR_OPTIONS.forEach { option ->
                val isSelectedColor = selectedFlash != null && (selectedFlash.colorArgb or 0xFF000000L) == option.argb
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable {
                            if (selectedFlash != null) {
                                onUpdateFlashColor(selectedFlash.id, option.argb)
                            } else {
                                val maxStart = (clipDurSec - FLASH_DURATION_SEC).coerceAtLeast(0f)
                                val startAtPlayhead = (previewTimeMs / 1000f).coerceIn(0f, maxStart)
                                onAddFlash(option.argb, startAtPlayhead)
                            }
                        }
                        .testTag("flash_color_swatch_${option.id}")
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isSelectedColor) 28.dp else 24.dp)
                            .clip(CircleShape)
                            .background(Color(option.argb))
                            .border(
                                width = if (isSelectedColor) 2.5.dp else 1.dp,
                                color = if (isSelectedColor) Accent else DividerColor,
                                shape = CircleShape
                            )
                    )
                }
            }

            val isCustomSelected = selectedFlash != null &&
                FLASH_COLOR_OPTIONS.none { it.argb == (selectedFlash.colorArgb or 0xFF000000L) }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable { onOpenFlashColorPicker(selectedFlash?.id) }
                    .testTag("flash_color_swatch_custom")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(if (isCustomSelected) 28.dp else 24.dp)
                        .clip(CircleShape)
                        .background(if (isCustomSelected) Color(selectedFlash!!.colorArgb) else Raised)
                        .border(
                            width = if (isCustomSelected) 2.5.dp else 1.dp,
                            color = if (isCustomSelected) Accent else DividerColor,
                            shape = CircleShape
                        )
                ) {
                    Icon(
                        imageVector = Icons.Default.Palette,
                        contentDescription = "Custom flash color",
                        tint = if (isCustomSelected) TextPrimary else Accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // Row 3 & 4: Intensity (renamed from Opacity) & Duration for selected flash
        if (selectedFlash != null) {
            val intensityPct = (selectedFlash.intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY) * 100f).roundToInt()
            CompactSliderRow(
                label = "Intensity",
                valueText = "$intensityPct%",
                value = selectedFlash.intensity.coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY),
                valueRange = FLASH_MIN_INTENSITY..FLASH_MAX_INTENSITY,
                onValueChange = { raw ->
                    val stepped = ((raw * 100f).roundToInt() / 100f).coerceIn(FLASH_MIN_INTENSITY, FLASH_MAX_INTENSITY)
                    onUpdateFlashIntensity(selectedFlash.id, stepped, true)
                },
                onValueChangeFinished = {
                    onUpdateFlashIntensity(selectedFlash.id, selectedFlash.intensity, false)
                },
                testTag = "hook_flash_opacity_slider"
            )

            val currentDurSec = (if (selectedFlash.durationSec.isFinite()) selectedFlash.durationSec else FLASH_DURATION_SEC)
                .coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
            CompactSliderRow(
                label = "Duration",
                valueText = String.format(Locale.US, "%.1fs", currentDurSec),
                value = currentDurSec,
                valueRange = FLASH_MIN_DURATION_SEC..FLASH_MAX_DURATION_SEC,
                onValueChange = { raw ->
                    val stepped = ((raw * 10f).roundToInt() / 10f).coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    onUpdateFlashDuration(selectedFlash.id, stepped, true)
                },
                onValueChangeFinished = {
                    val stepped = ((currentDurSec * 10f).roundToInt() / 10f).coerceIn(FLASH_MIN_DURATION_SEC, FLASH_MAX_DURATION_SEC)
                    onUpdateFlashDuration(selectedFlash.id, stepped, false)
                },
                testTag = "hook_flash_duration_slider"
            )
        }

        // Row 5: Video Fade in & Fade out side-by-side
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CompactFadeSlider(
                label = "Fade in",
                value = fadeInSec,
                onValueChange = { raw ->
                    onUpdateFadeIn(((raw * 10f).roundToInt() / 10f).coerceIn(0f, 2.0f))
                },
                modifier = Modifier.weight(1f),
                testTag = "hook_fade_in_slider"
            )
            CompactFadeSlider(
                label = "Fade out",
                value = fadeOutSec,
                onValueChange = { raw ->
                    onUpdateFadeOut(((raw * 10f).roundToInt() / 10f).coerceIn(0f, 2.0f))
                },
                modifier = Modifier.weight(1f),
                testTag = "hook_fade_out_slider"
            )
        }
    }
}

@Composable
private fun CompactSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: (() -> Unit)? = null,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = TextPrimary,
            modifier = Modifier.width(62.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = Accent,
                activeTrackColor = Accent,
                inactiveTrackColor = Raised
            ),
            modifier = Modifier
                .weight(1f)
                .height(34.dp)
                .testTag(testTag)
        )
        Text(
            text = valueText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = Accent,
            modifier = Modifier.width(42.dp),
            textAlign = TextAlign.End
        )
    }
}

@Composable
private fun CompactFadeSlider(
    label: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(
                text = if (value <= 0.05f) "Off" else String.format(Locale.US, "%.1fs", value),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (value <= 0.05f) TextSecondary else Accent
            )
        }
        Slider(
            value = value.coerceIn(0f, 2.0f),
            onValueChange = onValueChange,
            valueRange = 0f..2.0f,
            steps = 19,
            colors = SliderDefaults.colors(
                thumbColor = Accent,
                activeTrackColor = Accent,
                inactiveTrackColor = Raised
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .testTag(testTag)
        )
    }
}
