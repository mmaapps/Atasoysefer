package com.atasoy.sefer.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object C {
    val Bg = Color(0xFF0B0F14)
    val Surface = Color(0xFF141A22)
    val Surface2 = Color(0xFF1C2430)
    val Nav = Color(0xFF10151C)
    val Border = Color(0xFF263142)
    val BorderDashed = Color(0xFF3A475A)
    val Text = Color(0xFFF2F5F8)
    val Muted = Color(0xFF9AA7B8)
    val Amber = Color(0xFFFFB020)
    val AmberSoft = Color(0xFFFFC861)
    val AmberBg = Color(0xFF2A2210)
    val Green = Color(0xFF3DDC97)
    val GreenBg = Color(0xFF13261E)
    val Blue = Color(0xFF4EA8FF)
    val BlueBg = Color(0xFF12233A)
    val Red = Color(0xFFFF5D5D)
    val RedBg = Color(0xFF2E1616)
}

private val scheme = darkColorScheme(
    primary = C.Amber,
    onPrimary = C.Bg,
    secondary = C.Green,
    onSecondary = C.Bg,
    tertiary = C.Blue,
    background = C.Bg,
    onBackground = C.Text,
    surface = C.Surface,
    onSurface = C.Text,
    surfaceVariant = C.Surface2,
    onSurfaceVariant = C.Muted,
    surfaceContainer = C.Surface,
    surfaceContainerHigh = C.Surface2,
    surfaceContainerHighest = C.Surface2,
    outline = C.Border,
    outlineVariant = C.Border,
    error = C.Red,
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    headlineSmall = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp),
)

@Composable
fun AtasoyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
