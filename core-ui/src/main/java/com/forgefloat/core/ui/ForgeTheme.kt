package com.forgefloat.core.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object ForgeColors {
    val Bg = Color(0xFF0A0E14)            // Deep IDE obsidian
    val Surface = Color(0xFF111722)       // Card / panel base
    val SurfaceRaised = Color(0xFF171F2E) // Elevated card / header
    val SurfaceAlt = Color(0xFF1E283A)    // Chips / code body
    val Border = Color(0xFF283449)
    val BorderBright = Color(0xFF3A4C6B)

    val TextPrimary = Color(0xFFF2F6FC)
    val TextSecondary = Color(0xFFB5C2D6)
    val TextMuted = Color(0xFF7B8CA6)

    val AccentCyan = Color(0xFF4FB3FF)    // Helium / primary actions / cache
    val AccentIndigo = Color(0xFF818CF8)  // AI / thinking / secondary glow
    val LiveGreen = Color(0xFF34D399)     // Rustudio live / success / saved
    val WarnAmber = Color(0xFFFBBF24)     // Auto-recovery / approval
    val DangerRed = Color(0xFFF87171)     // Error / stop / deny

    // Luau syntax palette
    val SyntaxKeyword = Color(0xFFFF7B72)
    val SyntaxString = Color(0xFFA5D6FF)
    val SyntaxComment = Color(0xFF6E7D96)
    val SyntaxNumber = Color(0xFFF2CC60)
    val SyntaxGlobal = Color(0xFF7EE787)
    val SyntaxFunc = Color(0xFFD2A8FF)
}

private val ForgeColorScheme = darkColorScheme(
    primary = ForgeColors.AccentCyan,
    onPrimary = Color(0xFF041321),
    secondary = ForgeColors.LiveGreen,
    onSecondary = Color(0xFF041F15),
    tertiary = ForgeColors.WarnAmber,
    onTertiary = Color(0xFF221600),
    error = ForgeColors.DangerRed,
    onError = Color(0xFF260505),
    background = ForgeColors.Bg,
    onBackground = ForgeColors.TextPrimary,
    surface = ForgeColors.Surface,
    onSurface = ForgeColors.TextPrimary,
    surfaceVariant = ForgeColors.SurfaceAlt,
    onSurfaceVariant = ForgeColors.TextMuted,
    outline = ForgeColors.Border,
    outlineVariant = ForgeColors.BorderBright
)

private val ForgeShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

private val ForgeTypography = Typography(
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 11.5.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Medium, fontFamily = FontFamily.Monospace)
)

@Composable
fun ForgeFloatTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ForgeColorScheme,
        shapes = ForgeShapes,
        typography = ForgeTypography,
        content = content
    )
}
