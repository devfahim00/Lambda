package com.devfahim00.lambda.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E4FF), onPrimaryContainer = Color(0xFF1B1760),
    secondary = Color(0xFF0EA5E9), secondaryContainer = Color(0xFFDFF3FF), onSecondaryContainer = Color(0xFF053B57),
    tertiary = Color(0xFF10B981),
    background = Color(0xFFF7F8FC), onBackground = Color(0xFF14152A),
    surface = Color.White, onSurface = Color(0xFF14152A),
    surfaceVariant = Color(0xFFECEEF8), onSurfaceVariant = Color(0xFF555874),
    outline = Color(0xFFC9CCE0), outlineVariant = Color(0xFFE2E4F1),
    error = Color(0xFFE5484D),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF9A9BFF), onPrimary = Color(0xFF16134D),
    primaryContainer = Color(0xFF2E2D78), onPrimaryContainer = Color(0xFFE3E4FF),
    secondary = Color(0xFF55C2FF), secondaryContainer = Color(0xFF0C3C57), onSecondaryContainer = Color(0xFFDFF3FF),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF0F1020), onBackground = Color(0xFFE9EAF7),
    surface = Color(0xFF181A2E), onSurface = Color(0xFFE9EAF7),
    surfaceVariant = Color(0xFF242741), onSurfaceVariant = Color(0xFFB3B6D2),
    outline = Color(0xFF4A4D6E), outlineVariant = Color(0xFF2E3150),
    error = Color(0xFFFF7A80),
)

val Brand = Brush.linearGradient(
    listOf(Color(0xFF4F46E5), Color(0xFF7C3AED), Color(0xFF0EA5E9)),
    start = Offset(0f, 0f), end = Offset(900f, 700f),
)

val Good = Color(0xFF16A34A)
val Bad = Color(0xFFE5484D)
val Warn = Color(0xFFF59E0B)

@Composable
fun LambdaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        shapes = Shapes(
            small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(18.dp),
            large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp),
        ),
        content = content,
    )
}
