package dev.yorozuya.app.core.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class YorozuyaExtendedColors(
    val brandWarm: Color,
    val highlightSurface: Color,
    val hairline: Color,
    val recording: Color,
    val warning: Color,
    val success: Color,
)

private val DarkExtendedColors = YorozuyaExtendedColors(
    brandWarm = YoruBrandWarm,
    highlightSurface = YoruHighlight,
    hairline = YoruHairline,
    recording = SemanticRecordDark,
    warning = SemanticWarningDark,
    success = SemanticSuccessDark,
)

private val LightExtendedColors = YorozuyaExtendedColors(
    brandWarm = WashiBrandWarm,
    highlightSurface = WashiHighlight,
    hairline = WashiHairline,
    recording = SemanticRecordLight,
    warning = SemanticWarningLight,
    success = SemanticSuccessLight,
)

val LocalYorozuyaColors = staticCompositionLocalOf { DarkExtendedColors }

private val YoruDarkScheme = darkColorScheme(
    primary = YoruPrimaryKey,
    onPrimary = YoruOnPrimaryKey,
    secondary = YoruBrandWarm,
    onSecondary = YoruOnPrimaryKey,
    tertiary = SemanticSuccessDark,
    background = YoruCanvas,
    onBackground = YoruTextPrimary,
    surface = YoruSurface,
    onSurface = YoruTextPrimary,
    surfaceVariant = YoruSurfaceElevated,
    onSurfaceVariant = YoruTextSecondary,
    outlineVariant = YoruHairline,
    error = SemanticErrorDark,
    onError = YoruTextPrimary,
)

private val WashiLightScheme = lightColorScheme(
    primary = WashiPrimaryKey,
    onPrimary = WashiOnPrimaryKey,
    secondary = WashiBrandWarm,
    onSecondary = WashiSurface,
    tertiary = SemanticSuccessLight,
    background = WashiCanvas,
    onBackground = WashiTextPrimary,
    surface = WashiSurface,
    onSurface = WashiTextPrimary,
    surfaceVariant = WashiSurfaceElevated,
    onSurfaceVariant = WashiTextSecondary,
    outlineVariant = WashiHairline,
    error = SemanticErrorLight,
    onError = WashiSurface,
)

@Composable
fun YorozuyaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) YoruDarkScheme else WashiLightScheme
    val extended = if (darkTheme) DarkExtendedColors else LightExtendedColors

    CompositionLocalProvider(LocalYorozuyaColors provides extended) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content,
        )
    }
}
