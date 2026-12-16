package com.playbuddy.penbattery.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Immutable
data class EnergyColors(
    val critical: Color,
    val low: Color,
    val fair: Color,
    val good: Color,
    val full: Color,
)

@Immutable
data class PenBatteryPalette(
    val canvas: Color,
    val heroBase: Color,
    val panel: Color,
    val divider: Color,
    val energy: EnergyColors,
    val chart: Color,
    val chartFill: Color,
    val positive: Color,
    val warning: Color,
)

private val LightColors: ColorScheme = lightColorScheme(
    primary = Color(0xFF3F6500),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD8F58B),
    onPrimaryContainer = Color(0xFF1B2B00),
    inversePrimary = Color(0xFFB8E86B),
    secondary = Color(0xFF00696A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB1EFEA),
    onSecondaryContainer = Color(0xFF002020),
    tertiary = Color(0xFF7B5700),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDEA1),
    onTertiaryContainer = Color(0xFF271900),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFF4F5EF),
    onBackground = Color(0xFF1A211B),
    surface = Color(0xFFFCFCF8),
    onSurface = Color(0xFF1A211B),
    surfaceVariant = Color(0xFFDCE2D4),
    onSurfaceVariant = Color(0xFF4B574D),
    surfaceTint = Color(0xFF3F6500),
    inverseSurface = Color(0xFF2D342E),
    inverseOnSurface = Color(0xFFEEF2EB),
    outline = Color(0xFF758078),
    outlineVariant = Color(0xFFC9D0C5),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFCFCF8),
    surfaceContainer = Color(0xFFE5E9DE),
    surfaceContainerHigh = Color(0xFFDCE2D4),
    surfaceContainerHighest = Color(0xFFD1D9CA),
    surfaceContainerLow = Color(0xFFEDF0E7),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceDim = Color(0xFFD5DAD2),
)

private val DarkColors: ColorScheme = darkColorScheme(
    primary = Color(0xFFB8E86B),
    onPrimary = Color(0xFF203400),
    primaryContainer = Color(0xFF364F00),
    onPrimaryContainer = Color(0xFFD8FF9F),
    inversePrimary = Color(0xFF3F6500),
    secondary = Color(0xFF64D8D1),
    onSecondary = Color(0xFF003735),
    secondaryContainer = Color(0xFF004F4E),
    onSecondaryContainer = Color(0xFFA0F2ED),
    tertiary = Color(0xFFF2BD62),
    onTertiary = Color(0xFF422B00),
    tertiaryContainer = Color(0xFF604200),
    onTertiaryContainer = Color(0xFFFFDEA1),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101512),
    onBackground = Color(0xFFE6ECE5),
    surface = Color(0xFF151C18),
    onSurface = Color(0xFFE6ECE5),
    surfaceVariant = Color(0xFF35463B),
    onSurfaceVariant = Color(0xFFB9C8BD),
    surfaceTint = Color(0xFFB8E86B),
    inverseSurface = Color(0xFFE6ECE5),
    inverseOnSurface = Color(0xFF2D342E),
    outline = Color(0xFF89998D),
    outlineVariant = Color(0xFF3A4B40),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF36483D),
    surfaceContainer = Color(0xFF202D26),
    surfaceContainerHigh = Color(0xFF28372F),
    surfaceContainerHighest = Color(0xFF324339),
    surfaceContainerLow = Color(0xFF1B2520),
    surfaceContainerLowest = Color(0xFF0C110E),
    surfaceDim = Color(0xFF101512),
)

private val LightPalette = PenBatteryPalette(
    canvas = Color(0xFFF4F5EF),
    heroBase = Color(0xFFEDF0E7),
    panel = Color(0xFFEDF0E7),
    divider = Color(0xFFD5DCD1),
    energy = EnergyColors(
        critical = Color(0xFFB9382F),
        low = Color(0xFFC76C25),
        fair = Color(0xFFAA8500),
        good = Color(0xFF5E880E),
        full = Color(0xFF4B7200),
    ),
    chart = Color(0xFF00696A),
    chartFill = Color(0x2200696A),
    positive = Color(0xFF00696A),
    warning = Color(0xFF8B5200),
)

private val DarkPalette = PenBatteryPalette(
    canvas = Color(0xFF101512),
    heroBase = Color(0xFF1B2520),
    panel = Color(0xFF1B2520),
    divider = Color(0xFF33443A),
    energy = EnergyColors(
        critical = Color(0xFFFFB4AB),
        low = Color(0xFFFFB68A),
        fair = Color(0xFFF2D06B),
        good = Color(0xFFBFE77A),
        full = Color(0xFF9CE35C),
    ),
    chart = Color(0xFF64D8D1),
    chartFill = Color(0x3364D8D1),
    positive = Color(0xFF64D8D1),
    warning = Color(0xFFF2BD62),
)

val LocalPenBatteryPalette = staticCompositionLocalOf { LightPalette }

private val BaseTypography = Typography()

val PenBatteryTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(
        fontSize = 76.sp,
        lineHeight = 78.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-2).sp,
        fontFeatureSettings = "tnum",
    ),
    displayMedium = BaseTypography.displayMedium.copy(
        fontSize = 54.sp,
        lineHeight = 58.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-1).sp,
        fontFeatureSettings = "tnum",
    ),
    headlineLarge = BaseTypography.headlineLarge.copy(
        fontSize = 36.sp,
        lineHeight = 42.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = BaseTypography.headlineMedium.copy(
        fontSize = 30.sp,
        lineHeight = 36.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleLarge = BaseTypography.titleLarge.copy(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    titleMedium = BaseTypography.titleMedium.copy(
        fontSize = 18.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold,
    ),
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 25.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 15.sp, lineHeight = 22.sp),
    bodySmall = BaseTypography.bodySmall.copy(fontSize = 13.sp, lineHeight = 19.sp),
    labelLarge = BaseTypography.labelLarge.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = BaseTypography.labelMedium.copy(fontSize = 13.sp, fontWeight = FontWeight.Medium),
)

val PenBatteryShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(22.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(38.dp),
)

@Composable
fun PenBatteryTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    androidx.compose.runtime.CompositionLocalProvider(LocalPenBatteryPalette provides palette) {
        MaterialExpressiveTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            motionScheme = MotionScheme.expressive(),
            shapes = PenBatteryShapes,
            typography = PenBatteryTypography,
            content = content,
        )
    }
}
