package com.aistudio.newtube.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.newtube.R
import com.aistudio.newtube.domain.model.ThemeMode

val SpaceGroteskFamily = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.SemiBold),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val PlusJakartaFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

/**
 * Semantic design tokens derived from the SUII TUBE visual design system.
 */
object NewTubeDesignTokens {
    val HeaderBase = Color(0xFF0F0F0F)
    val FeedBase = Color(0xFF101010)
    val GlowCrimson = Color(0xFF84303A)
    val GlowCrimsonSoft = Color(0xFF281619)
    val PillBorderWhite = Color(0x61FFFFFF)
    val PillBorderRose = Color(0x52C47078)
    val PillBorderFaint = Color(0x29FFFFFF)
    val PillFillStart = Color(0xD14E2B30)
    val PillFillMid = Color(0xE62C2528)
    val PillFillEnd = Color(0xF0222224)
    val CardFooterTop = Color(0xFF202020)
    val CardFooterMid = Color(0xFF242424)
    val CardFooterBottom = Color(0xFF282828)
    val SheetSurface = Color(0xFF222222)
    val ControlPill = Color(0xFF272727)
    val RedAccent = Color(0xFFFF0033)
    val ActionBlue = Color(0xFF3EA6FF)
    val WarmButton = Color(0xFFEFE6DC)
    val SubtleWhiteBorder = Color(0x14FFFFFF)
    val GlassWhiteBorder = Color(0x33FFFFFF)
    val SponsorGreen = Color(0xFF00E676)
}

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF0033),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF47121E),
    onPrimaryContainer = Color(0xFFFFD9DE),
    secondary = Color(0xFF3EA6FF),
    onSecondary = Color(0xFF002533),
    secondaryContainer = Color(0xFF1A2534),
    onSecondaryContainer = Color(0xFFD0ECFF),
    tertiary = Color(0xFF39D98A),
    background = Color(0xFF0F0F0F),
    onBackground = Color(0xFFF3F5F9),
    surface = Color(0xFF101010),
    onSurface = Color(0xFFF1F1F1),
    surfaceVariant = Color(0xFF1F1F1F),
    onSurfaceVariant = Color(0xFFAAAAAA),
    surfaceContainerLow = Color(0xFF181818),
    surfaceContainer = Color(0xFF202020),
    surfaceContainerHigh = Color(0xFF272727),
    outline = Color(0xFF2E2E32),
    error = Color(0xFFFF5C6C),
    onError = Color(0xFF260006)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFE01E3C),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDADF),
    onPrimaryContainer = Color(0xFF40000D),
    secondary = Color(0xFF006494),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4E9F7),
    onSecondaryContainer = Color(0xFF001E30),
    tertiary = Color(0xFF168A53),
    background = Color(0xFFF6F7FA),
    onBackground = Color(0xFF11141B),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF11141B),
    surfaceVariant = Color(0xFFEAEEF5),
    onSurfaceVariant = Color(0xFF545E70),
    surfaceContainerLow = Color(0xFFF8F9FC),
    surfaceContainer = Color(0xFFF0F2F7),
    surfaceContainerHigh = Color(0xFFE6EAF2),
    outline = Color(0xFFD0D7E3),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF)
)

val NewTubeTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = PlusJakartaFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

val NewTubeShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun NewTubeTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (isDark) DarkColorScheme else LightColorScheme,
        typography = NewTubeTypography,
        shapes = NewTubeShapes,
        content = content
    )
}
