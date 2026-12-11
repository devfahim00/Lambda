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
    primary = Color(0xFF0F766E), onPrimary = Color.White,
    primaryContainer = Color(0xFFCCF3EC), onPrimaryContainer = Color(0xFF06302C),
    secondary = Color(0xFF0EA5E9), secondaryContainer = Color(0xFFDFF3FF), onSecondaryContainer = Color(0xFF053B57),
    tertiary = Color(0xFF10B981),
    background = Color(0xFFF4F7F8), onBackground = Color(0xFF101D26),
    surface = Color.White, onSurface = Color(0xFF101D26),
    surfaceVariant = Color(0xFFE6EDEF), onSurfaceVariant = Color(0xFF52646D),
    outline = Color(0xFFC2D0D4), outlineVariant = Color(0xFFDEE7E9),
    error = Color(0xFFE5484D),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF5EEAD4), onPrimary = Color(0xFF042F2B),
    primaryContainer = Color(0xFF134E48), onPrimaryContainer = Color(0xFFCCF3EC),
    secondary = Color(0xFF55C2FF), secondaryContainer = Color(0xFF0C3C57), onSecondaryContainer = Color(0xFFDFF3FF),
    tertiary = Color(0xFF34D399),
    background = Color(0xFF0B1418), onBackground = Color(0xFFE5EFF1),
    surface = Color(0xFF132127), onSurface = Color(0xFFE5EFF1),
    surfaceVariant = Color(0xFF1D3038), onSurfaceVariant = Color(0xFFA9BEC6),
    outline = Color(0xFF47606A), outlineVariant = Color(0xFF263B43),
    error = Color(0xFFFF7A80),
)

val Brand = Brush.linearGradient(
    listOf(Color(0xFF102A43), Color(0xFF0F5F66)),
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
            small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(30.dp),
        ),
        content = content,
    )
}
