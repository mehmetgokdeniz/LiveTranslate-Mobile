package com.livetranslate.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * Custom Sunset Plum & Warm Ochre Design Tokens built directly from the user's 5-color palette:
 * #B6315C (Rose Magenta), #5D1142 (Deep Plum), #C27C3A (Golden Ochre),
 * #EE471D (Sunset Orange-Red), #D9323C (Crimson Coral), plus #FAE4E6 / #F6BBBB / #F18988 blush tones.
 */
object LiveTranslateColors {
    // 5 Core Palette Swatches
    val SwatchRoseMagenta = Color(0xFFB6315C)
    val SwatchDeepPlum = Color(0xFF5D1142)
    val SwatchGoldenOchre = Color(0xFFC27C3A)
    val SwatchSunsetOrange = Color(0xFFEE471D)
    val SwatchCrimsonCoral = Color(0xFFD9323C)

    // Dark Theme (Default — Rich Deep Plum & Sunset Palette)
    val BrandPrimaryDark = Color(0xFFEE471D)
    val BrandPrimaryContainerDark = Color(0xFF5D1142)
    val BrandAccentDark = Color(0xFFC27C3A)
    val BgCanvasDark = Color(0xFF180511)
    val BgSurfaceDark = Color(0xFF2D0920)
    val BgSurfaceElevatedDark = Color(0xFF470E32)
    val BorderSubtleDark = Color(0xFFB6315C)
    val TextPrimaryDark = Color(0xFFFAE4E6)
    val TextSecondaryDark = Color(0xFFF6BBBB)
    val TextMutedDark = Color(0xFFF18988)
    val SemanticSuccessDark = Color(0xFFC27C3A)
    val SemanticWarningDark = Color(0xFFEE471D)
    val SemanticDangerDark = Color(0xFFD9323C)

    // Light Blush Theme (Warm Rose Gradient from top of palette image)
    val BrandPrimaryLight = Color(0xFFB6315C)
    val BrandPrimaryContainerLight = Color(0xFFF6BBBB)
    val BrandAccentLight = Color(0xFFC27C3A)
    val BgCanvasLight = Color(0xFFFAE4E6)
    val BgSurfaceLight = Color(0xFFFFF5F6)
    val BgSurfaceElevatedLight = Color(0xFFF6BBBB)
    val BorderSubtleLight = Color(0xFFB6315C)
    val TextPrimaryLight = Color(0xFF5D1142)
    val TextSecondaryLight = Color(0xFFB6315C)
    val TextMutedLight = Color(0xFFC27C3A)
    val SemanticSuccessLight = Color(0xFFC27C3A)
    val SemanticWarningLight = Color(0xFFEE471D)
    val SemanticDangerLight = Color(0xFFD9323C)

    // Floating Overlay Contrast Tokens (Deep Plum Glass + Warm Blush & Golden Subtitles)
    val OverlaySurfaceBase = Color(0xFF240719)
    val OverlayBorderGlass = Color(0x88B6315C)
    val SubtitleFinalText = Color(0xFFFAE4E6)
    val SubtitleDraftText = Color(0xE6F6BBBB)
    val SubtitleSourceText = Color(0xFFE5A467)
    val SubtitleDropShadow = Color(0xDD12030C)
    val ControlPillBg = Color(0xEB5D1142)
    val ControlPillBorder = Color(0x99C27C3A)
}

object LiveTranslateSpacing {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

object LiveTranslateRadius {
    val Sm = 8.dp
    val Md = 14.dp
    val Lg = 20.dp
    val Pill = 999.dp
}
