package com.livetranslate.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme =
    darkColorScheme(
        primary = LiveTranslateColors.BrandPrimaryDark,
        onPrimary = Color.White,
        primaryContainer = LiveTranslateColors.BrandPrimaryContainerDark,
        onPrimaryContainer = LiveTranslateColors.TextPrimaryDark,
        secondary = LiveTranslateColors.BrandAccentDark,
        onSecondary = Color.White,
        secondaryContainer = LiveTranslateColors.SwatchRoseMagenta,
        onSecondaryContainer = Color.White,
        tertiary = LiveTranslateColors.SwatchRoseMagenta,
        background = LiveTranslateColors.BgCanvasDark,
        surface = LiveTranslateColors.BgSurfaceDark,
        surfaceVariant = LiveTranslateColors.BgSurfaceElevatedDark,
        outline = LiveTranslateColors.BorderSubtleDark,
        onBackground = LiveTranslateColors.TextPrimaryDark,
        onSurface = LiveTranslateColors.TextPrimaryDark,
        onSurfaceVariant = LiveTranslateColors.TextSecondaryDark,
        error = LiveTranslateColors.SemanticDangerDark,
    )

private val LightColorScheme =
    lightColorScheme(
        primary = LiveTranslateColors.BrandPrimaryLight,
        onPrimary = Color.White,
        primaryContainer = LiveTranslateColors.BrandPrimaryContainerLight,
        secondary = LiveTranslateColors.BrandAccentLight,
        tertiary = LiveTranslateColors.SwatchSunsetOrange,
        background = LiveTranslateColors.BgCanvasLight,
        surface = LiveTranslateColors.BgSurfaceLight,
        surfaceVariant = LiveTranslateColors.BgSurfaceElevatedLight,
        outline = LiveTranslateColors.BorderSubtleLight,
        onBackground = LiveTranslateColors.TextPrimaryLight,
        onSurface = LiveTranslateColors.TextPrimaryLight,
        onSurfaceVariant = LiveTranslateColors.TextSecondaryLight,
        error = LiveTranslateColors.SemanticDangerLight,
    )

@Composable
fun LiveTranslateTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = LiveTranslateTypography,
        content = content,
    )
}
