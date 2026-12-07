package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.Accent
import com.example.ui.theme.DividerColor
import com.example.ui.theme.OnAccent
import com.example.ui.theme.Raised
import com.example.ui.theme.Surface
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

data class HookGradientPreset(
    val id: String,
    val label: String,
    val startColor: Long,
    val endColor: Long?
)

object HookColorPresets {
    val textSolidColors: List<Long> = listOf(
        0xFFFFFFFFL,
        0xFF0D0E11L,
        0xFFFFD400L,
        0xFFB6F26BL,
        0xFF38BDF8L,
        0xFFFB7185L,
        0xFFA78BFAL,
        0xFFF97316L
    )

    val boxGradientPresets: List<HookGradientPreset> = listOf(
        HookGradientPreset("dark_pill", "Noir", 0xE60D0E11L, null),
        HookGradientPreset("gold", "Gold", 0xFFFFD400L, null),
        HookGradientPreset("lime", "Lime", 0xFFB6F26BL, null),
        HookGradientPreset("crimson", "Fire", 0xFFEF4444L, 0xFFF97316L),
        HookGradientPreset("ocean", "Ocean", 0xFF2563EBL, 0xFF06B6D4L),
        HookGradientPreset("violet", "Neon", 0xFF7C3AEDL, 0xFFEC4899L),
        HookGradientPreset("emerald", "Mint", 0xFF059669L, 0xFF84CC16L),
        HookGradientPreset("slate_glass", "Glass", 0xCC181B20L, 0xCC2C333FL)
    )

    val textGradientPresets: List<HookGradientPreset> = listOf(
        HookGradientPreset("white", "White", 0xFFFFFFFFL, null),
        HookGradientPreset("sun", "Sunburst", 0xFFFFF066L, 0xFFF97316L),
        HookGradientPreset("cyber", "Cyber", 0xFF38BDF8L, 0xFFA855F7L),
        HookGradientPreset("lime_glow", "Electric", 0xFFE2FFA8L, 0xFF22C55EL),
        HookGradientPreset("berry", "Berry", 0xFFFDA4AFL, 0xFFE11D48L)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FullColorPickerDialog(
    title: String,
    initialColor: Long,
    onColorSelected: (Long) -> Unit,
    onDismiss: () -> Unit,
    preserveAlpha: Boolean = false,
    onSaveToBrandColors: ((Long) -> Boolean)? = null
) {
    val initialAlpha = ((initialColor ushr 24) and 0xFFL).toInt().let { a ->
        if (preserveAlpha) a.coerceIn(0, 255) else 255
    }
    val initialHsv = remember(initialColor) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV((initialColor.toInt() or 0xFF000000.toInt()), hsv)
        hsv
    }
    var hue by remember(initialColor) { mutableFloatStateOf(initialHsv[0].coerceIn(0f, 360f)) }
    var sat by remember(initialColor) { mutableFloatStateOf(initialHsv[1].coerceIn(0f, 1f)) }
    var value by remember(initialColor) { mutableFloatStateOf(initialHsv[2].coerceIn(0f, 1f)) }

    fun currentArgb(): Int {
        val opaque = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
        return (opaque and 0x00FFFFFF) or (initialAlpha shl 24)
    }

    var hexText by remember(initialColor) {
        mutableStateOf(String.format("#%06X", currentArgb() and 0x00FFFFFF))
    }

    var brandSaveStatus by remember { mutableStateOf<String?>(null) }

    fun syncHexFromHsv() {
        hexText = String.format("#%06X", currentArgb() and 0x00FFFFFF)
        brandSaveStatus = null
    }

    val previewColor = Color(currentArgb() or 0xFF000000.toInt())

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Surface,
        modifier = Modifier.testTag("full_color_picker_dialog"),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(previewColor)
                            .border(1.5.dp, TextPrimary.copy(alpha = 0.6f), CircleShape)
                    )
                    Text(
                        text = title,
                        color = TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close color picker",
                        tint = TextSecondary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 2D Saturation / Value plane
                val pureHueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, DividerColor, RoundedCornerShape(12.dp))
                        .testTag("color_picker_sv_box")
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                sat = (offset.x / w).coerceIn(0f, 1f)
                                value = 1f - (offset.y / h).coerceIn(0f, 1f)
                                syncHexFromHsv()
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                sat = (change.position.x / w).coerceIn(0f, 1f)
                                value = 1f - (change.position.y / h).coerceIn(0f, 1f)
                                syncHexFromHsv()
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.White, pureHueColor)
                            )
                        )
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black)
                            )
                        )
                        val cx = sat * size.width
                        val cy = (1f - value) * size.height
                        drawCircle(
                            color = Color.White,
                            radius = 10.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                        drawCircle(
                            color = Color.Black.copy(alpha = 0.55f),
                            radius = 11.5.dp.toPx(),
                            center = Offset(cx, cy),
                            style = Stroke(width = 1.dp.toPx())
                        )
                    }
                }

                // Rainbow Hue bar
                val rainbow = remember {
                    listOf(
                        Color.Red,
                        Color.Yellow,
                        Color.Green,
                        Color.Cyan,
                        Color.Blue,
                        Color.Magenta,
                        Color.Red
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, DividerColor, RoundedCornerShape(14.dp))
                        .testTag("color_picker_hue_bar")
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                hue = ((offset.x / w) * 360f).coerceIn(0f, 360f)
                                syncHexFromHsv()
                            }
                        }
                        .pointerInput(Unit) {
                            detectDragGestures { change, _ ->
                                change.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                hue = ((change.position.x / w) * 360f).coerceIn(0f, 360f)
                                syncHexFromHsv()
                            }
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawRect(brush = Brush.horizontalGradient(rainbow))
                        val hx = (hue / 360f) * size.width
                        drawCircle(
                            color = Color.White,
                            radius = 10.dp.toPx(),
                            center = Offset(hx.coerceIn(10f, size.width - 10f), size.height / 2f),
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                    }
                }

                // Hex input & quick swatches
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = hexText,
                        onValueChange = { raw ->
                            val clean = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(7)
                            val normalized = if (clean.startsWith("#")) clean else "#$clean".take(7)
                            hexText = normalized
                            val digits = normalized.removePrefix("#")
                            if (digits.length == 6) {
                                val rgb = digits.toIntOrNull(16)
                                if (rgb != null) {
                                    val hsv = FloatArray(3)
                                    android.graphics.Color.colorToHSV(rgb or 0xFF000000.toInt(), hsv)
                                    hue = hsv[0]
                                    sat = hsv[1]
                                    value = hsv[2]
                                    brandSaveStatus = null
                                }
                            }
                        },
                        label = { Text("Hex", fontSize = 11.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Accent,
                            unfocusedBorderColor = DividerColor,
                            focusedTextColor = TextPrimary,
                            unfocusedTextColor = TextPrimary,
                            focusedContainerColor = Raised,
                            unfocusedContainerColor = Raised
                        ),
                        modifier = Modifier
                            .width(132.dp)
                            .testTag("color_picker_hex_input")
                    )

                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HookColorPresets.textSolidColors.forEach { swatchLong ->
                            Surface(
                                shape = CircleShape,
                                color = Color(swatchLong.toInt() or 0xFF000000.toInt()),
                                border = BorderStroke(1.dp, TextPrimary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        val hsv = FloatArray(3)
                                        android.graphics.Color.colorToHSV(swatchLong.toInt() or 0xFF000000.toInt(), hsv)
                                        hue = hsv[0]
                                        sat = hsv[1]
                                        value = hsv[2]
                                        syncHexFromHsv()
                                    }
                            ) {}
                        }
                    }
                }

                if (onSaveToBrandColors != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        TextButton(
                            onClick = {
                                val out = currentArgb().toLong() and 0xFFFFFFFFL
                                val added = onSaveToBrandColors.invoke(out)
                                brandSaveStatus = if (added) "Saved to Brand colors" else "Max 12 Brand colors reached"
                            },
                            modifier = Modifier.testTag("color_picker_save_brand_button")
                        ) {
                            Text("+ Save to Brand colors", fontSize = 12.sp, color = Accent, fontWeight = FontWeight.SemiBold)
                        }
                        brandSaveStatus?.let { msg ->
                            Text(msg, fontSize = 11.sp, color = TextSecondary)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val out = currentArgb().toLong() and 0xFFFFFFFFL
                    onColorSelected(out)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = Accent,
                    contentColor = OnAccent
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("color_picker_apply_button")
            ) {
                Text("Apply", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.height(48.dp)
            ) {
                Text("Cancel", color = TextSecondary)
            }
        }
    )
}
