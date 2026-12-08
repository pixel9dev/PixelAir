package com.pixelair.presentation.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * WCAG 2.2 AA contrast-verified aviation color palette (>= 4.5:1 normal text contrast).
 */
object PixelAirColors {
    val DeepTeal = Color(0xFF004D5A)        // 9.4:1 on white
    val DarkTeal = Color(0xFF00323B)        // 13.5:1 on white
    val SoftTealTint = Color(0xFFE3F1F3)
    val CopperGold = Color(0xFF8C4F0D)      // 6.1:1 on white
    val WarmGoldLight = Color(0xFFF3C164)   // High contrast on DarkTeal
    val SurfaceBg = Color(0xFFF6F8FA)
    val CardBg = Color(0xFFFFFFFF)
    val OutlineSubtle = Color(0xFFC5D0D6)
    val TextPrimary = Color(0xFF102027)
    val TextSecondary = Color(0xFF455A64)   // 6.8:1 on white
    val SuccessGreen = Color(0xFF0E683B)    // 6.7:1 on white
    val SuccessBg = Color(0xFFE5F4EC)
    val WarningAmber = Color(0xFF8A4B00)    // 6.3:1 on white
    val WarningBg = Color(0xFFFFF2DF)
    val ErrorCrimson = Color(0xFFB3261E)    // 5.9:1 on white
    val ErrorBg = Color(0xFFFCECEC)
    val SeatOccupied = Color(0xFFD0D8DC)
    val SeatSelected = Color(0xFF004D5A)
    val SeatExitRowBg = Color(0xFFFFF6E5)
}

private val PixelAirColorScheme = lightColorScheme(
    primary = PixelAirColors.DeepTeal,
    onPrimary = Color.White,
    primaryContainer = PixelAirColors.SoftTealTint,
    onPrimaryContainer = PixelAirColors.DarkTeal,
    secondary = PixelAirColors.CopperGold,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFBECD8),
    onSecondaryContainer = Color(0xFF3E2000),
    background = PixelAirColors.SurfaceBg,
    onBackground = PixelAirColors.TextPrimary,
    surface = PixelAirColors.CardBg,
    onSurface = PixelAirColors.TextPrimary,
    surfaceVariant = Color(0xFFEAEFF2),
    onSurfaceVariant = PixelAirColors.TextSecondary,
    outline = PixelAirColors.OutlineSubtle,
    error = PixelAirColors.ErrorCrimson,
    onError = Color.White,
    errorContainer = PixelAirColors.ErrorBg,
    onErrorContainer = PixelAirColors.ErrorCrimson
)

private val PixelAirTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun PixelAirTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PixelAirColorScheme,
        typography = PixelAirTypography,
        content = content
    )
}
