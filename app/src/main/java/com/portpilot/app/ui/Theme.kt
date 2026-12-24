package com.portpilot.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import com.portpilot.app.R

private val DarkColorScheme = ColorScheme(
    primary = Color(0xFF818CF8),
    primaryContainer = Color(0xFF312E81),
    secondary = Color(0xFFF472B6),
    secondaryContainer = Color(0xFF701A75),
    background = Color(0xFF0F172A),
    surface = Color(0xFF1E293B),
    surfaceVariant = Color(0xFF334155),
    onPrimary = Color(0xFF1E1B4B),
    onSecondary = Color(0xFF1E1B4B),
    onPrimaryContainer = Color(0xFFE0E7FF),
    onSecondaryContainer = Color(0xFFFCE7F3),
    onBackground = Color(0xFFF8FAFC),
    onSurface = Color(0xFFF8FAFC),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF475569),
    outlineVariant = Color(0xFF334155),
    inverseSurface = Color(0xFFF8FAFC),
    inverseOnSurface = Color(0xFF1E293B),
    inversePrimary = Color(0xFF6366F1),
    surfaceDisabled = Color(0xFF334155),
    onSurfaceDisabled = Color(0xFF64748B),
    surfaceDim = Color(0xFF0B1120),
    surfaceBright = Color(0xFF1E293B),
)

private val LightColorScheme = ColorScheme(
    primary = Color(0xFF6366F1),
    primaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFEC4899),
    secondaryContainer = Color(0xFFFCE7F3),
    background = Color(0xFFFAFAFA),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF3F4F6),
    onPrimary = Color(0xFFFFFFFF),
    onSecondary = Color(0xFFFFFFFF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    onSecondaryContainer = Color(0xFF701A75),
    onBackground = Color(0xFF111827),
    onSurface = Color(0xFF111827),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFE5E7EB),
    outlineVariant = Color(0xFFE5E7EB),
    inverseSurface = Color(0xFF111827),
    inverseOnSurface = Color(0xFFFAFAFA),
    inversePrimary = Color(0xFF818CF8),
    surfaceDisabled = Color(0xFFF3F4F6),
    onSurfaceDisabled = Color(0xFF9CA3AF),
    surfaceDim = Color(0xFFF3F4F6),
    surfaceBright = Color(0xFFFFFFFF),
)

@Composable
fun PortPilotTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(),
        shapes = Shapes(
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp)
        ),
        content = content
    )
}

fun isSystemInDarkTheme(): Boolean = false // Simplified; can be enhanced with local configuration
