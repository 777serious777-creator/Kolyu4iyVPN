package com.kolyu4iy.vpn.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kolyu4iy.vpn.R

// "Midnight Quill" palette: deep ink blue with acid lime and aurora teal accents.
val Ink = Color(0xFF070B16)
val InkSoft = Color(0xFF0D1629)
val InkCard = Color(0xFF101A2F)
val Lime = Color(0xFFC8FF4D)
val Teal = Color(0xFF2DE2C4)
val Sky = Color(0xFF6EC8FF)
val Violet = Color(0xFF9B8CFF)
val Rose = Color(0xFFFF6B81)
val Amber = Color(0xFFFFC857)
val TextPrimary = Color(0xFFF4F7FC)
val TextSecondary = Color(0xFFA3B0C8)
val TextMuted = Color(0xFF6C7B96)

val Manrope = FontFamily(
    Font(R.font.manrope_400, FontWeight.Normal),
    Font(R.font.manrope_500, FontWeight.Medium),
    Font(R.font.manrope_600, FontWeight.SemiBold),
    Font(R.font.manrope_700, FontWeight.Bold),
    Font(R.font.manrope_800, FontWeight.ExtraBold),
)

val Unbounded = FontFamily(
    Font(R.font.unbounded_500, FontWeight.Medium),
    Font(R.font.unbounded_600, FontWeight.SemiBold),
    Font(R.font.unbounded_700, FontWeight.Bold),
    Font(R.font.unbounded_800, FontWeight.ExtraBold),
)

val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_500, FontWeight.Medium),
    Font(R.font.jetbrains_mono_700, FontWeight.Bold),
)

private val Kolyu4iyScheme = darkColorScheme(
    primary = Lime,
    onPrimary = Ink,
    primaryContainer = Color(0xFF263B1A),
    onPrimaryContainer = Lime,
    secondary = Teal,
    onSecondary = Ink,
    secondaryContainer = Color(0xFF123A3A),
    onSecondaryContainer = Teal,
    tertiary = Sky,
    onTertiary = Ink,
    background = Ink,
    onBackground = TextPrimary,
    surface = InkSoft,
    onSurface = TextPrimary,
    surfaceVariant = Color(0xFF16223A),
    onSurfaceVariant = TextSecondary,
    outline = Color(0xFF3A4A68),
    outlineVariant = Color(0xFF23314C),
    error = Rose,
    onError = Ink,
    scrim = Color(0xCC03060D),
)

private val Kolyu4iyTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = Unbounded, fontWeight = FontWeight.Bold,
        fontSize = 34.sp, lineHeight = 40.sp, letterSpacing = (-0.6).sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = Unbounded, fontWeight = FontWeight.Bold,
        fontSize = 26.sp, lineHeight = 32.sp, letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = Unbounded, fontWeight = FontWeight.SemiBold,
        fontSize = 21.sp, lineHeight = 28.sp, letterSpacing = (-0.3).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = Unbounded, fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp, lineHeight = 24.sp, letterSpacing = (-0.2).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.ExtraBold,
        fontSize = 20.sp, lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Bold,
        fontSize = 16.sp, lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Bold,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Normal,
        fontSize = 12.sp, lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Bold,
        fontSize = 14.sp, lineHeight = 18.sp, letterSpacing = 0.1.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.Bold,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = Manrope, fontWeight = FontWeight.ExtraBold,
        fontSize = 10.sp, lineHeight = 14.sp, letterSpacing = 1.4.sp,
    ),
)

@Composable
fun Kolyu4iyTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = Kolyu4iyScheme,
        typography = Kolyu4iyTypography,
        content = content,
    )
}
