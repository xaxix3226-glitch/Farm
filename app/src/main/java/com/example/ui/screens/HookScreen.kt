package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.caption.BuiltInTemplates
import com.example.domain.caption.CaptionRenderer
import com.example.domain.caption.HookTitleRenderer
import com.example.domain.model.GeminiAnalysisStatus
import com.example.domain.model.HookPositionPreset
import com.example.domain.model.HookTitle
import com.example.ui.MainViewModel
import com.example.ui.components.AspectRatioPreviewContainer
import com.example.ui.components.FontPickerBottomSheet
import com.example.ui.components.FullColorPickerDialog
import com.example.ui.components.LayoutPreviewFrame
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
import com.example.util.FontCategory
import com.example.util.FontRepository
import java.util.Locale
import kotlin.math.abs

private enum class HookColorTarget {
    TEXT,
    TEXT_GRADIENT_END,
    BOX,
    BOX_GRADIENT_END
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HookScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val job by viewModel.currentJob.collectAsState()
    val currentPositionMs by viewModel.clipPlayer.currentPositionMs.collectAsState()
    val isPlaying by viewModel.clipPlayer.isPlaying.collectAsState()

    val currentJob = job ?: return
    val settings = currentJob.settings
    val activeClip = currentJob.clips.find { it.id == currentJob.activeClipId }
        ?: currentJob.clips.firstOrNull()
        ?: return

    val hookTitle = activeClip.hookTitle
    val geminiAnalysis = activeClip.geminiAnalysis
    val activeLayout = activeClip.layoutOverride ?: settings.layout
    val activeOverrides = activeClip.captionStyleOverrides ?: settings.captionStyleOverrides
    val resolvedTemplateId = activeOverrides.templateId ?: settings.captionSettings.templateId
    val captionTemplate = remember(resolvedTemplateId) {
        BuiltInTemplates.getById(resolvedTemplateId)
    }
    val previewTimeMs = (currentPositionMs - activeClip.startMs).coerceAtLeast(0L)
    val clipDurationMs = (activeClip.endMs - activeClip.startMs).coerceAtLeast(100L)

    var showFontSheet by remember { mutableStateOf(false) }
    var colorPickerTarget by remember { mutableStateOf<HookColorTarget?>(null) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    var sampledLuminance by remember(activeClip.id) { mutableStateOf<Float?>(null) }

    val resolvedAutoContrast = activeOverrides.autoContrast ?: settings.captionSettings.autoContrast
    val resolvedPosX = activeOverrides.positionX ?: settings.captionSettings.positionX
    val resolvedPosY = activeOverrides.positionY ?: captionTemplate.defaultPositionY ?: settings.captionSettings.positionY

    val hookPlacement = remember(
        hookTitle,
        previewSize,
        activeClip.words,
        captionTemplate,
        settings.captionSettings,
        previewTimeMs,
        activeClip.manualBreaks,
        activeOverrides,
        resolvedPosY
    ) {
        if (!hookTitle.enabled || hookTitle.text.isBlank() || previewSize.width <= 0 || previewSize.height <= 0) {
            HookTitleRenderer.HookPlacementResult(null, autoMoved = false, hasCollisionWarning = false)
        } else {
            val captionNorm = if (settings.captionSettings.enabled && activeClip.words.any { !it.outsideClip }) {
                CaptionRenderer.computeCaptionBoundingBoxNorm(
                    context = context,
                    words = activeClip.words,
                    template = captionTemplate,
                    settings = settings.captionSettings,
                    timeMs = previewTimeMs,
                    frameW = previewSize.width,
                    frameH = previewSize.height,
                    manualBreaks = activeClip.manualBreaks,
                    overrides = activeOverrides
                )
            } else null
            val captionAvoidPx = captionNorm?.let {
                var topNorm = it.top
                var botNorm = it.bottom
                if (hookTitle.positionPreset == HookPositionPreset.TOP && resolvedPosY < 0.30f) {
                    val shiftedCenter = (HookTitleRenderer.resolveSafePositionY(hookTitle, resolvedPosY, true) + 0.11f).coerceIn(0.28f, 0.90f)
                    val halfH = (it.bottom - it.top) * 0.5f
                    topNorm = (shiftedCenter - halfH).coerceIn(0f, 1f)
                    botNorm = (shiftedCenter + halfH).coerceIn(0f, 1f)
                }
                android.graphics.RectF(
                    it.left * previewSize.width,
                    topNorm * previewSize.height,
                    it.right * previewSize.width,
                    botNorm * previewSize.height
                )
            }
            HookTitleRenderer.resolveHookPlacement(
                context = context,
                hookTitle = hookTitle,
                frameW = previewSize.width,
                frameH = previewSize.height,
                captionPosY = resolvedPosY,
                captionsEnabled = settings.captionSettings.enabled,
                captionAvoidRectPx = captionAvoidPx
            )
        }
    }

    val updateFontTick by FontRepository.fontsUpdateFlow.collectAsState()
    val currentFontLabel = remember(hookTitle.fontId, updateFontTick) {
        val targetId = hookTitle.fontId?.takeIf { it.isNotBlank() } ?: "inter_bold"
        FontRepository.getFilteredFonts(context, FontCategory.ALL, includeHidden = true)
            .find { it.id == targetId }
            ?.displayName
            ?: "Inter Bold"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Ground)
            .testTag("hook_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. LIVE VIDEO PREVIEW (~42% height) with direct hook drag positioning
        Box(
            modifier = Modifier
                .weight(0.42f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            AspectRatioPreviewContainer(
                aspect = settings.aspect,
                modifier = Modifier.fillMaxSize(),
                frameModifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .border(1.dp, DividerColor, RoundedCornerShape(16.dp))
                    .onSizeChanged { previewSize = it }
                    .testTag("hook_preview_frame")
            ) {

                LayoutPreviewFrame(
                    exoPlayer = viewModel.clipPlayer.exoPlayer,
                    sourceUri = currentJob.sourceUri,
                    thumbnailRepository = viewModel.thumbnailRepository,
                    layout = activeLayout,
                    sourceWidth = currentJob.sourceWidth,
                    sourceHeight = currentJob.sourceHeight,
                    aspect = settings.aspect,
                    isPlaying = isPlaying,
                    currentPositionMs = currentPositionMs,
                    onTogglePlayPause = { viewModel.clipPlayer.togglePlayPause() },
                    sampleAutoContrastLuminance = resolvedAutoContrast,
                    captionPosX = resolvedPosX,
                    captionPosY = resolvedPosY,
                    onSampledLuminance = { sampledLuminance = it },
                    modifier = Modifier.fillMaxSize()
                )

                // Live captions + hook overlay + drag-to-place gesture
                var dragX by remember(activeClip.id, hookTitle.positionX) {
                    mutableFloatStateOf(hookTitle.positionX)
                }
                var dragY by remember(activeClip.id, hookTitle.positionY) {
                    mutableFloatStateOf(hookTitle.positionY)
                }
                var showSnapGuideX by remember { mutableStateOf(false) }
                var showSnapGuideY by remember { mutableStateOf(false) }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(activeClip.id) {
                            detectTapGestures(
                                onTap = { viewModel.clipPlayer.togglePlayPause() }
                            )
                        }
                        .pointerInput(activeClip.id, hookTitle.enabled) {
                            detectDragGestures(
                                onDragStart = {
                                    dragX = hookTitle.positionX
                                    dragY = hookTitle.positionY
                                },
                                onDragEnd = {
                                    showSnapGuideX = false
                                    showSnapGuideY = false
                                },
                                onDragCancel = {
                                    showSnapGuideX = false
                                    showSnapGuideY = false
                                },
                                onDrag = { change, dragAmount ->
                                    if (!hookTitle.enabled || hookTitle.text.isBlank()) return@detectDragGestures
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val h = size.height.toFloat().coerceAtLeast(1f)
                                    dragX = (dragX + dragAmount.x / w).coerceIn(0.10f, 0.90f)
                                    dragY = (dragY + dragAmount.y / h).coerceIn(0.08f, 0.90f)
                                    val nearCenterX = abs(dragX - 0.5f) < 0.025f
                                    val nearCenterY = abs(dragY - 0.5f) < 0.025f
                                    showSnapGuideX = nearCenterX
                                    showSnapGuideY = nearCenterY
                                    val outX = if (nearCenterX) 0.5f else dragX
                                    val outY = if (nearCenterY) 0.5f else dragY
                                    viewModel.updateClipHookTitle(activeClip.id) {
                                        it.copy(
                                            positionX = outX,
                                            positionY = outY,
                                            positionPreset = HookPositionPreset.CUSTOM,
                                            useCustomStyling = true
                                        )
                                    }
                                }
                            )
                        }
                        .testTag("hook_preview_drag_overlay")
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (showSnapGuideX) {
                            drawLine(
                                color = Accent.copy(alpha = 0.75f),
                                start = Offset(size.width * 0.5f, 0f),
                                end = Offset(size.width * 0.5f, size.height),
                                strokeWidth = 2.dp.toPx()
                            )
                        }
                        if (showSnapGuideY) {
                            drawLine(
                                color = Accent.copy(alpha = 0.75f),
                                start = Offset(0f, size.height * 0.5f),
                                end = Offset(size.width, size.height * 0.5f),
                                strokeWidth = 2.dp.toPx()
                            )
                        }
                        val hasVisibleHook = hookTitle.enabled && hookTitle.text.isNotBlank()
                        if (settings.captionSettings.enabled || hasVisibleHook) {
                            CaptionRenderer.drawCaptions(
                                context = context,
                                canvas = drawContext.canvas.nativeCanvas,
                                words = activeClip.words,
                                template = captionTemplate,
                                settings = settings.captionSettings,
                                timeMs = previewTimeMs,
                                frameW = size.width.toInt(),
                                frameH = size.height.toInt(),
                                manualBreaks = activeClip.manualBreaks,
                                overrides = activeOverrides,
                                hookTitle = hookTitle,
                                backgroundLuminance = if (resolvedAutoContrast) sampledLuminance else null,
                                clipDurationMs = clipDurationMs
                            )
                        }
                        if (settings.captionSettings.enabled && hasVisibleHook && hookPlacement.boundsPx != null) {
                            val capNorm = CaptionRenderer.computeCaptionBoundingBoxNorm(
                                context = context,
                                words = activeClip.words,
                                template = captionTemplate,
                                settings = settings.captionSettings,
                                timeMs = previewTimeMs,
                                frameW = size.width.toInt(),
                                frameH = size.height.toInt(),
                                manualBreaks = activeClip.manualBreaks,
                                overrides = activeOverrides
                            )
                            val capPx = capNorm?.let {
                                android.graphics.RectF(
                                    it.left * size.width,
                                    it.top * size.height,
                                    it.right * size.width,
                                    it.bottom * size.height
                                )
                            }
                            val hookPx = hookPlacement.boundsPx
                            if (CaptionRenderer.computeOverlapFraction(capPx, hookPx) > 0.20f) {
                                val orangeOutline = Color(0xFFFF9500)
                                val strokePx = Stroke(width = 2.dp.toPx())
                                capPx?.let { r ->
                                    drawRect(
                                        color = orangeOutline,
                                        topLeft = Offset(r.left, r.top),
                                        size = Size(r.width().coerceAtLeast(1f), r.height().coerceAtLeast(1f)),
                                        style = strokePx
                                    )
                                }
                                drawRect(
                                    color = orangeOutline,
                                    topLeft = Offset(hookPx.left, hookPx.top),
                                    size = Size(hookPx.width().coerceAtLeast(1f), hookPx.height().coerceAtLeast(1f)),
                                    style = strokePx
                                )
                            }
                        }
                    }

                    // Compact Replay-from-0s chip to inspect entrance & 2-6s duration
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Ground.copy(alpha = 0.78f),
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .height(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                viewModel.clipPlayer.seekTo(activeClip.startMs)
                            }
                            .testTag("hook_replay_preview_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Replay,
                                contentDescription = "Replay hook from start",
                                tint = Accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.1fs", previewTimeMs / 1000f),
                                fontSize = 11.sp,
                                color = TextPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        if (hookPlacement.hasCollisionWarning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(horizontal = 16.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Amber.copy(alpha = 0.16f))
                    .border(1.dp, Amber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .testTag("hook_collision_warning_banner"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = "Hook overlaps captions",
                    tint = Amber,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = hookPlacement.warningMessage
                        ?: "Hook and captions overlap — drag the hook or captions, or tap None.",
                    fontSize = 11.sp,
                    color = Amber,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("hook_collision_warning_text")
                )
            }
        }

        // 2. SCROLLABLE HOOK OPTIONS & STYLE CONTROLS (~58% height)
        Column(
            modifier = Modifier
                .weight(0.58f)
                .fillMaxWidth()
                .widthIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Section 1: Gemini Hook Options + Real Error Handling + Manual Input
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Surface)
                    .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = "Hook suggestions",
                            tint = Accent,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Hook Options",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    }

                    val isAnalyzing = geminiAnalysis.status == GeminiAnalysisStatus.ANALYZING
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Raised,
                        border = BorderStroke(1.dp, DividerColor),
                        modifier = Modifier
                            .height(48.dp)
                            .alpha(if (isAnalyzing) 0.5f else 1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !isAnalyzing) {
                                viewModel.regenerateGeminiHooks(activeClip.id)
                            }
                            .testTag("hook_regenerate_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Regenerate hooks",
                                tint = Accent,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Regenerate",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                    }
                }

                // Gemini state banners (Real errors / Missing key / Loading / Empty)
                when (geminiAnalysis.status) {
                    GeminiAnalysisStatus.ANALYZING -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Raised)
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("hook_analyzing_indicator"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                color = Accent,
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = "Generating Gemini hook options...",
                                fontSize = 12.sp,
                                color = TextSecondary
                            )
                        }
                    }
                    GeminiAnalysisStatus.MISSING_KEY -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Amber.copy(alpha = 0.14f))
                                .border(1.dp, Amber.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(10.dp)
                                .testTag("hook_missing_key_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Key,
                                contentDescription = "Gemini API key missing",
                                tint = Amber,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = geminiAnalysis.errorMessage ?: "Add your Gemini API key in Settings",
                                fontSize = 12.sp,
                                color = TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hook_missing_key_text")
                            )
                            Button(
                                onClick = { viewModel.openSettings() },
                                colors = ButtonDefaults.buttonColors(containerColor = Amber, contentColor = OnAccent),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hook_open_settings_button")
                            ) {
                                Text("Settings", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    GeminiAnalysisStatus.ERROR -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(ErrorRed.copy(alpha = 0.14f))
                                .border(1.dp, ErrorRed.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
                                .testTag("hook_error_banner"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ErrorOutline,
                                contentDescription = "Hook generation failed",
                                tint = ErrorRed,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = geminiAnalysis.errorMessage ?: "Gemini hook generation failed.",
                                fontSize = 12.sp,
                                color = TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("hook_error_text")
                            )
                            OutlinedButton(
                                onClick = { viewModel.retryGeminiAnalysis(activeClip.id) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("hook_retry_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = "Retry Gemini analysis",
                                    tint = Accent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Accent)
                            }
                        }
                    }
                    GeminiAnalysisStatus.READY, GeminiAnalysisStatus.IDLE -> {
                        if (geminiAnalysis.hooks.isEmpty()) {
                            val hooksNote = geminiAnalysis.hooksErrorMessage?.takeIf { it.isNotBlank() }
                            Text(
                                text = hooksNote ?: "No Gemini hooks yet. Type your own below or tap Regenerate.",
                                fontSize = 11.sp,
                                fontWeight = if (hooksNote != null) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (hooksNote != null) Amber else TextSecondary,
                                modifier = Modifier.testTag("hook_empty_suggestions_text")
                            )
                        }
                    }
                }

                // Tappable Option Cards: "None" + each Gemini hook option
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isNoneSelected = !hookTitle.enabled
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isNoneSelected) Accent.copy(alpha = 0.18f) else Raised,
                        border = BorderStroke(1.5.dp, if (isNoneSelected) Accent else DividerColor),
                        modifier = Modifier
                            .height(64.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.disableClipHookTitle(activeClip.id) }
                            .testTag("hook_option_none_card")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Block,
                                contentDescription = "No hook",
                                tint = if (isNoneSelected) Accent else TextSecondary,
                                modifier = Modifier.size(16.dp)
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
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) Accent.copy(alpha = 0.18f) else Raised,
                            border = BorderStroke(1.5.dp, if (isSelected) Accent else DividerColor),
                            modifier = Modifier
                                .widthIn(min = 140.dp, max = 230.dp)
                                .height(64.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    viewModel.updateClipHookTitle(activeClip.id) {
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
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = hook,
                                    fontSize = 12.sp,
                                    lineHeight = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) Accent else TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = "Selected hook",
                                        tint = Accent,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Edit selected or type your own hook manually
                OutlinedTextField(
                    value = hookTitle.text,
                    onValueChange = { nextText ->
                        viewModel.updateClipHookTitle(activeClip.id) {
                            it.copy(
                                text = nextText,
                                enabled = nextText.isNotBlank(),
                                useCustomStyling = true
                            )
                        }
                    },
                    label = { Text("Hook text (edit or type your own)", fontSize = 11.sp) },
                    placeholder = { Text("Type a catchy 3–7 word hook...", color = TextSecondary, fontSize = 12.sp) },
                    singleLine = true,
                    trailingIcon = {
                        if (hookTitle.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    viewModel.updateClipHookTitle(activeClip.id) {
                                        it.copy(text = "", enabled = false)
                                    }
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
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("hook_text_input")
                )
            }

            // Section 2-4: Style Controls (Position, Duration, Entrance, Font, Text Color/Gradient, Box)
            HookStyleControlsSection(
                hookTitle = hookTitle,
                currentFontLabel = currentFontLabel,
                onUpdateHook = { transform ->
                    viewModel.updateClipHookTitle(activeClip.id, transform)
                },
                onOpenFontPicker = { showFontSheet = true },
                onPickCustomTextColor = { colorPickerTarget = HookColorTarget.TEXT },
                onPickCustomTextGradientEnd = { colorPickerTarget = HookColorTarget.TEXT_GRADIENT_END },
                onPickCustomBoxColor = { colorPickerTarget = HookColorTarget.BOX },
                onPickCustomBoxGradientEnd = { colorPickerTarget = HookColorTarget.BOX_GRADIENT_END }
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (showFontSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        FontPickerBottomSheet(
            currentFontId = hookTitle.fontId ?: "inter_bold",
            onFontSelected = { fontId ->
                viewModel.updateClipHookTitle(activeClip.id) {
                    it.copy(fontId = fontId, useCustomStyling = true)
                }
            },
            onDismiss = { showFontSheet = false },
            sheetState = sheetState
        )
    }

    colorPickerTarget?.let { target ->
        val (dialogTitle, initialCol, preserveAlpha) = when (target) {
            HookColorTarget.TEXT -> Triple("Hook Text Color", hookTitle.textColor, false)
            HookColorTarget.TEXT_GRADIENT_END -> Triple(
                "Text Gradient End",
                hookTitle.textGradientEndColor ?: hookTitle.textColor,
                false
            )
            HookColorTarget.BOX -> Triple("Background Box Color", hookTitle.boxColor, true)
            HookColorTarget.BOX_GRADIENT_END -> Triple(
                "Box Gradient End",
                hookTitle.boxGradientEndColor ?: hookTitle.boxColor,
                true
            )
        }
        FullColorPickerDialog(
            title = dialogTitle,
            initialColor = initialCol,
            preserveAlpha = preserveAlpha,
            onColorSelected = { picked ->
                viewModel.updateClipHookTitle(activeClip.id) { cur ->
                    when (target) {
                        HookColorTarget.TEXT -> cur.copy(textColor = picked, useCustomStyling = true)
                        HookColorTarget.TEXT_GRADIENT_END -> cur.copy(textGradientEndColor = picked, useCustomStyling = true)
                        HookColorTarget.BOX -> cur.copy(boxColor = picked, boxEnabled = true, useCustomStyling = true)
                        HookColorTarget.BOX_GRADIENT_END -> cur.copy(
                            boxGradientEndColor = picked,
                            boxEnabled = true,
                            useCustomStyling = true
                        )
                    }
                }
                colorPickerTarget = null
            },
            onDismiss = { colorPickerTarget = null }
        )
    }
}
