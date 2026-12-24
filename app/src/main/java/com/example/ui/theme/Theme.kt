package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val CockpitDarkColorScheme = darkColorScheme(
    primary = TelemetryCyan,
    onPrimary = HudBackgroundDark,
    primaryContainer = TelemetryCyanContainer,
    onPrimaryContainer = TelemetryCyan,
    secondary = SignalAmber,
    onSecondary = HudBackgroundDark,
    secondaryContainer = SignalAmberContainer,
    onSecondaryContainer = SignalAmberBright,
    tertiary = SignalGreen,
    onTertiary = HudBackgroundDark,
    tertiaryContainer = SignalGreenContainer,
    onTertiaryContainer = SignalGreenBright,
    error = SignalRed,
    onError = Color.White,
    errorContainer = SignalRedContainer,
    onErrorContainer = SignalRedBright,
    background = HudBackgroundDark,
    onBackground = TextPrimaryDark,
    surface = HudSurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = HudSurfaceElevated,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = HudBackgroundDark,
    surfaceContainerLow = HudSurfaceDark,
    surfaceContainer = HudSurfaceElevated,
    surfaceContainerHigh = HudSurfaceHigh,
    surfaceContainerHighest = HudBorderDark,
    outline = HudBorderDark,
    outlineVariant = Color(0xFF1E293B),
)

private val CockpitLightColorScheme = lightColorScheme(
    primary = TelemetryCyanLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCFFAFE),
    onPrimaryContainer = Color(0xFF0E3A46),
    secondary = Color(0xFFB45309),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    tertiary = Color(0xFF047857),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD1FAE5),
    onTertiaryContainer = Color(0xFF064E3B),
    error = Color(0xFFDC2626),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = HudBackgroundLight,
    onBackground = TextPrimaryLight,
    surface = HudSurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = HudSurfaceVariantLight,
    onSurfaceVariant = TextSecondaryLight,
    outline = HudBorderLight,
)

val CockpitShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun MyTrafficLightTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) CockpitDarkColorScheme else CockpitLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = CockpitShapes,
        content = content,
    )
}
