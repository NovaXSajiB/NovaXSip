package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp

private val SajibDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = DeepMidnight,
    primaryContainer = OceanCard,
    onPrimaryContainer = CyanMuted,
    secondary = NeonEmerald,
    onSecondary = DeepMidnight,
    secondaryContainer = EmeraldDeep,
    onSecondaryContainer = NeonEmerald,
    tertiary = SignalAmber,
    onTertiary = DeepMidnight,
    error = HangupRed,
    onError = TextPrimary,
    errorContainer = HangupRedDark,
    onErrorContainer = TextPrimary,
    background = DeepMidnight,
    onBackground = TextPrimary,
    surface = OceanSurface,
    onSurface = TextPrimary,
    surfaceVariant = OceanSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    outline = OceanBorder,
    outlineVariant = OceanCard
)

private val SajibShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun SajibDroidTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SajibDarkColorScheme,
        typography = Typography,
        shapes = SajibShapes,
        content = content
    )
}
