package dev.yorozuya.app.core.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import dev.yorozuya.app.core.data.prefs.UiDensity

@Immutable
data class YorozuyaExtendedColors(
    val isDark: Boolean,
    val brandWarm: Color,
    val highlightSurface: Color,
    val detailCanvas: Color,
    val cardSurface: Color,
    val inputSurface: Color,
    val recessedSurface: Color,
    val hairline: Color,
    val recording: Color,
    val warning: Color,
    val success: Color,
)

@Immutable
data class YorozuyaSpacing(
    val cardPadding: Dp,
    val itemGap: Dp,
    val screenPadding: Dp,
)

private val DarkExtendedColors = YorozuyaExtendedColors(
    isDark = true,
    brandWarm = YoruBrandWarm,
    highlightSurface = YoruHighlight,
    detailCanvas = Color(0xFF161411),
    cardSurface = Color(0xFF1D1A17),
    inputSurface = Color(0xFF1B1815),
    recessedSurface = Color(0xFF13110F),
    hairline = Color(0x12F4EFE6), // rgba(244,239,230,0.07)
    recording = Color(0xFFD96846),
    warning = SemanticWarningDark,
    success = SemanticSuccessDark,
)

private val LightExtendedColors = YorozuyaExtendedColors(
    isDark = false,
    brandWarm = WashiBrandWarm,
    highlightSurface = WashiHighlight,
    detailCanvas = Color(0xFFFAF7F2),
    cardSurface = Color(0xFFFFFFFF),
    inputSurface = Color(0xFFF3EDE3),
    recessedSurface = Color(0xFFECE5D8),
    hairline = WashiHairline,
    recording = SemanticRecordLight,
    warning = SemanticWarningLight,
    success = SemanticSuccessLight,
)

private fun spacingFor(density: UiDensity): YorozuyaSpacing = when (density) {
    UiDensity.COMPACT -> YorozuyaSpacing(cardPadding = 10.dp, itemGap = 8.dp, screenPadding = 12.dp)
    UiDensity.MEDIUM -> YorozuyaSpacing(cardPadding = 14.dp, itemGap = 10.dp, screenPadding = 16.dp)
    UiDensity.COMFORTABLE -> YorozuyaSpacing(cardPadding = 18.dp, itemGap = 14.dp, screenPadding = 20.dp)
}

val LocalYorozuyaColors = staticCompositionLocalOf { DarkExtendedColors }
val LocalYorozuyaSpacing = staticCompositionLocalOf { spacingFor(UiDensity.COMPACT) }

private val YoruDarkScheme = darkColorScheme(
    primary = YoruPrimaryKey,
    onPrimary = YoruOnPrimaryKey,
    primaryContainer = Color(0xFF33291F),
    onPrimaryContainer = YoruTextPrimary,
    secondary = YoruBrandWarm,
    onSecondary = YoruOnPrimaryKey,
    secondaryContainer = Color(0xFF2E251D),
    onSecondaryContainer = YoruBrandWarm,
    tertiary = SemanticSuccessDark,
    background = YoruCanvas,
    onBackground = YoruTextPrimary,
    surface = YoruSurface,
    onSurface = YoruTextPrimary,
    surfaceVariant = YoruSurfaceElevated,
    onSurfaceVariant = YoruTextSecondary,
    surfaceContainerLowest = Color(0xFF100E0C),
    surfaceContainerLow = Color(0xFF191613),
    surfaceContainer = YoruSurface,
    surfaceContainerHigh = Color(0xFF26221D),
    surfaceContainerHighest = Color(0xFF2E2923),
    outline = Color(0xFF4A423A),
    outlineVariant = YoruHairline,
    error = SemanticErrorDark,
    onError = YoruTextPrimary,
)

private val WashiLightScheme = lightColorScheme(
    primary = WashiPrimaryKey,
    onPrimary = WashiOnPrimaryKey,
    primaryContainer = Color(0xFFF0E4D4),
    onPrimaryContainer = WashiTextPrimary,
    secondary = WashiBrandWarm,
    onSecondary = WashiSurface,
    secondaryContainer = Color(0xFFF3E6D6),
    onSecondaryContainer = WashiBrandWarm,
    tertiary = SemanticSuccessLight,
    background = WashiCanvas,
    onBackground = WashiTextPrimary,
    surface = WashiSurface,
    onSurface = WashiTextPrimary,
    surfaceVariant = WashiSurfaceElevated,
    onSurfaceVariant = WashiTextSecondary,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAF7F2),
    surfaceContainer = Color(0xFFF5EFE5),
    surfaceContainerHigh = Color(0xFFEFE7DB),
    surfaceContainerHighest = Color(0xFFE8DFD0),
    outline = Color(0xFFC9BFB2),
    outlineVariant = WashiHairline,
    error = SemanticErrorLight,
    onError = WashiSurface,
)

/**
 * 字号严格守住 >= 11sp 底线，保证高密布局下日语假名与汉字清晰可读。
 */
private val YorozuyaTypography = Typography(
    titleLarge = TextStyle(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun YorozuyaTheme(
    darkTheme: Boolean = true,
    uiDensity: UiDensity = UiDensity.COMPACT,
    fontScaleMultiplier: Float = 1.0f,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) YoruDarkScheme else WashiLightScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors
    val spacing = spacingFor(uiDensity)
    val baseDensity = LocalDensity.current
    val scaledDensity = Density(
        density = baseDensity.density,
        fontScale = (baseDensity.fontScale * fontScaleMultiplier).coerceIn(0.85f, 1.8f),
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !darkTheme
            controller.isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalYorozuyaColors provides extended,
        LocalYorozuyaSpacing provides spacing,
        LocalDensity provides scaledDensity,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = YorozuyaTypography,
            content = content,
        )
    }
}
