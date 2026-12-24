package com.zeropc.portpilot.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

val BrandGradient = Brush.linearGradient(
    listOf(Color(0xFF5EEAD4), Color(0xFF60A5FA), Color(0xFFA78BFA))
)

val BrandGradientVertical = Brush.verticalGradient(
    listOf(Color(0xFF5EEAD4), Color(0xFF60A5FA))
)

val SuccessColor = Color(0xFF2DD4A7)
val WarnColor = Color(0xFFFBBF24)
val DangerColor = Color(0xFFFF6B7A)
val VioletColor = Color(0xFFA78BFA)
val BlueColor = Color(0xFF60A5FA)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF042F2E),
    primaryContainer = Color(0xFF0F3D3E),
    onPrimaryContainer = Color(0xFFB8FFF4),
    secondary = Color(0xFF60A5FA),
    onSecondary = Color(0xFF0B1B3A),
    secondaryContainer = Color(0xFF1E3A5F),
    onSecondaryContainer = Color(0xFFD6E8FF),
    tertiary = Color(0xFFA78BFA),
    onTertiary = Color(0xFF1E1240),
    tertiaryContainer = Color(0xFF31215A),
    onTertiaryContainer = Color(0xFFE9DDFF),
    background = Color(0xFF070B14),
    onBackground = Color(0xFFE6EDF7),
    surface = Color(0xFF0D1422),
    onSurface = Color(0xFFE6EDF7),
    surfaceVariant = Color(0xFF141D2F),
    onSurfaceVariant = Color(0xFF9FB0C8),
    outline = Color(0xFF3A4963),
    outlineVariant = Color(0xFF223049),
    error = Color(0xFFFF6B7A),
    onError = Color(0xFF3B0007),
    errorContainer = Color(0xFF4A121A),
    onErrorContainer = Color(0xFFFFD9DD),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF0E7490),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFCFFAFE),
    onPrimaryContainer = Color(0xFF083344),
    secondary = Color(0xFF2563EB),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFDBEAFE),
    onSecondaryContainer = Color(0xFF172554),
    tertiary = Color(0xFF7C3AED),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFEDE9FE),
    onTertiaryContainer = Color(0xFF2E1065),
    background = Color(0xFFF4F7FB),
    onBackground = Color(0xFF0F1B2D),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F1B2D),
    surfaceVariant = Color(0xFFE9EFF7),
    onSurfaceVariant = Color(0xFF52627A),
    outline = Color(0xFFB7C3D5),
    outlineVariant = Color(0xFFD9E2EE),
    error = Color(0xFFDC2626),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

@Composable
fun PortPilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}

@Composable
fun isDarkColors(): Boolean = MaterialTheme.colorScheme.background.luminance() < 0.5f
