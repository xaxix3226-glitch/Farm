package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DarkColorScheme = darkColorScheme(
    primary = Accent,
    onPrimary = OnAccent,
    primaryContainer = Raised,
    onPrimaryContainer = TextPrimary,
    secondary = Accent,
    onSecondary = OnAccent,
    secondaryContainer = Raised,
    onSecondaryContainer = TextPrimary,
    tertiary = Amber,
    onTertiary = OnAccent,
    background = Ground,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = Raised,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = Ground,
    surfaceContainerLow = Surface,
    surfaceContainer = Surface,
    surfaceContainerHigh = Raised,
    surfaceContainerHighest = Raised,
    outline = DividerColor,
    outlineVariant = Raised,
    error = ErrorRed,
    onError = OnError,
    errorContainer = ErrorContainer,
    onErrorContainer = OnErrorContainer,
    inverseSurface = TextPrimary,
    inverseOnSurface = Ground,
    inversePrimary = OnAccent
)

val ClipFarmShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(18.dp)
)

@Composable
fun ClipFarmTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        shapes = ClipFarmShapes,
        content = content
    )
}
