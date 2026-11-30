package com.livetranslate.mobile.ui.overlay

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.livetranslate.mobile.domain.fsm.SubtitleLine
import com.livetranslate.mobile.domain.model.OverlayOrientationMode
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

/** Adaptive floating subtitle box implementing docs/05_UI_UX_DESIGN.md Section 3. */
@Composable
fun OverlaySubtitleBox(
    uiState: OverlayUiState,
    onVerticalDragPx: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (uiState.sessionState == SessionState.IDLE) {
        return
    }
    val isLandscape = uiState.orientationMode == OverlayOrientationMode.LANDSCAPE_CINEMA
    val bgAlpha = uiState.style.effectiveAlpha
    val border = if (bgAlpha > 0.15f) BorderStroke(1.dp, LiveTranslateColors.OverlayBorderGlass) else null
    val dragModifier =
        if (!uiState.clickThroughLocked) {
            Modifier.pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onVerticalDragPx(dragAmount.y)
                }
            }
        } else {
            Modifier
        }

    Surface(
        modifier = modifier.fillMaxWidth().then(dragModifier),
        shape = RoundedCornerShape(LiveTranslateRadius.Md),
        color = LiveTranslateColors.OverlaySurfaceBase.copy(alpha = bgAlpha),
        border = border,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = LiveTranslateSpacing.Md, vertical = LiveTranslateSpacing.Sm),
            verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Xs),
            horizontalAlignment = if (isLandscape) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            if (!uiState.clickThroughLocked) {
                Box(
                    modifier =
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(24.dp)
                            .height(3.dp)
                            .background(LiveTranslateColors.OverlayBorderGlass, CircleShape),
                )
            }
            OverlayStateStrip(uiState.sessionState, uiState.warningBanner)
            uiState.subtitleState.lines.forEach { line ->
                SubtitleLineRow(line = line, styleConfig = uiState.style, centered = isLandscape)
            }
        }
    }
}

@Composable
private fun OverlayStateStrip(
    sessionState: SessionState,
    warningBanner: String?,
) {
    val banner =
        when {
            sessionState == SessionState.DRM_BLOCKED ->
                LiveTranslateColors.SemanticWarningDark to "DRM Korumalı Uygulama — İç ses yakalama engellendi."

            sessionState == SessionState.RECONNECTING ->
                LiveTranslateColors.BrandAccentDark to "Yeniden bağlanılıyor (3 sn önbellekte)…"

            sessionState == SessionState.PAUSED_BY_USER ->
                LiveTranslateColors.TextSecondaryDark to "Duraklatıldı (Devam etmek için sağ düğmeye dokunun)"

            !warningBanner.isNullOrBlank() -> LiveTranslateColors.SemanticWarningDark to warningBanner
            else -> null
        } ?: return
    Text(
        text = banner.second,
        color = banner.first,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SubtitleLineRow(
    line: SubtitleLine,
    styleConfig: OverlayStyleConfig,
    centered: Boolean,
) {
    val isDraft = line.status == SubtitleStatus.DRAFT
    val textColor by animateColorAsState(
        targetValue = if (isDraft) LiveTranslateColors.SubtitleDraftText else LiveTranslateColors.SubtitleFinalText,
        animationSpec = tween(durationMillis = 180),
        label = "subtitleStatusColor",
    )
    val fontSizeSp = styleConfig.clampedFontSizeSp
    val align = if (centered) TextAlign.Center else TextAlign.Start
    val shadow = Shadow(color = LiveTranslateColors.SubtitleDropShadow, offset = Offset(1.5f, 1.5f), blurRadius = 3f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start,
    ) {
        if (styleConfig.showSourceText && line.sourceText.isNotBlank()) {
            Text(
                text = line.sourceText,
                style =
                    TextStyle(
                        color = LiveTranslateColors.SubtitleSourceText,
                        fontSize = (fontSizeSp * 0.78f).sp,
                        lineHeight = (fontSizeSp * 1.02f).sp,
                        shadow = shadow,
                    ),
                textAlign = align,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Xs),
        ) {
            Text(
                text = line.translatedText,
                style =
                    TextStyle(
                        color = textColor,
                        fontSize = fontSizeSp.sp,
                        lineHeight = (fontSizeSp * 1.32f).sp,
                        fontWeight = if (isDraft) FontWeight.Normal else FontWeight.Medium,
                        fontStyle = if (isDraft) FontStyle.Italic else FontStyle.Normal,
                        shadow = shadow,
                    ),
                textAlign = align,
            )
            if (line.polishedByLlm && !isDraft) {
                Box(modifier = Modifier.size(6.dp).background(LiveTranslateColors.BrandPrimaryDark, CircleShape))
            }
        }
    }
}
