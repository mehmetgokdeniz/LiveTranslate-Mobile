package com.livetranslate.mobile.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.NightlightRound
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

/** Single-tap floating control pill opening the quick action toolbar. */
@Composable
fun OverlayControlPill(
    uiState: OverlayUiState,
    actions: OverlayPillActions,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val isIdleSleep = uiState.sessionState == SessionState.IDLE_SLEEP
    val isPaused = uiState.sessionState == SessionState.PAUSED_BY_USER
    val pillAlpha = if (isIdleSleep && !expanded) 0.45f else 1f

    Row(
        modifier = modifier.alpha(pillAlpha),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Xs),
    ) {
        if (expanded) {
            OverlayMiniToolbar(
                isPaused = isPaused,
                clickThroughLocked = uiState.clickThroughLocked,
                showSourceText = uiState.style.showSourceText,
                actions = actions,
                onDismiss = { expanded = false },
            )
        }

        val primaryIcon =
            when {
                isIdleSleep -> Icons.Filled.NightlightRound
                isPaused -> Icons.Filled.PlayArrow
                else -> Icons.Filled.Menu
            }

        Surface(
            modifier =
                Modifier
                    .width(40.dp)
                    .height(56.dp)
                    .semantics {
                        contentDescription = "Altyazı kontrollerini aç"
                        role = Role.Button
                    }
                    .clickable { expanded = !expanded },
            shape = RoundedCornerShape(LiveTranslateRadius.Pill),
            color = LiveTranslateColors.ControlPillBg,
            border = BorderStroke(1.dp, LiveTranslateColors.ControlPillBorder),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = primaryIcon,
                    contentDescription = null,
                    tint =
                        if (isPaused || expanded) {
                            LiveTranslateColors.BrandAccentDark
                        } else {
                            LiveTranslateColors.TextPrimaryDark
                        },
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
