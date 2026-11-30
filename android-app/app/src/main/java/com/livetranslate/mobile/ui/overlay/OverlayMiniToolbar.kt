package com.livetranslate.mobile.ui.overlay

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
internal fun OverlayMiniToolbar(
    isPaused: Boolean = false,
    clickThroughLocked: Boolean,
    showSourceText: Boolean,
    actions: OverlayPillActions,
    onDismiss: () -> Unit,
) {
    Surface(
        modifier = Modifier.height(48.dp),
        shape = RoundedCornerShape(LiveTranslateRadius.Pill),
        color = LiveTranslateColors.ControlPillBg,
        border = BorderStroke(1.dp, LiveTranslateColors.ControlPillBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = LiveTranslateSpacing.Xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarIconAction(
                icon = if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                description = if (isPaused) "Devam Et" else "Duraklat",
                highlighted = isPaused,
                onClick = {
                    actions.onTogglePause()
                    onDismiss()
                },
            )
            ToolbarIconAction(
                icon = if (clickThroughLocked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                description = if (clickThroughLocked) "Dokunma kilidini aç" else "Dokunmayı kilitle",
                highlighted = clickThroughLocked,
                onClick = {
                    actions.onToggleLock()
                    onDismiss()
                },
            )
            ToolbarIconAction(
                icon = Icons.Filled.Translate,
                description = "Orijinal metni göster/gizle",
                highlighted = showSourceText,
                onClick = {
                    actions.onToggleDualLanguage()
                    onDismiss()
                },
            )
            ToolbarIconAction(
                icon = Icons.Filled.BookmarkBorder,
                description = "Son cümleyi Kelime Defteri'ne kaydet",
                highlighted = false,
                onClick = {
                    actions.onQuickSaveLastUtterance()
                    onDismiss()
                },
            )
            ToolbarIconAction(
                icon = Icons.Filled.SwapHoriz,
                description = "Dilleri değiştir",
                highlighted = false,
                onClick = {
                    actions.onSwapLanguages()
                    onDismiss()
                },
            )
            IconButton(
                onClick = {
                    onDismiss()
                    actions.onStopSession()
                },
                modifier = Modifier.semantics { contentDescription = "Çeviriyi durdur" },
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    tint = LiveTranslateColors.SemanticDangerDark,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ToolbarIconAction(
    icon: ImageVector,
    description: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = description },
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint =
                if (highlighted) {
                    LiveTranslateColors.BrandAccentDark
                } else {
                    LiveTranslateColors.TextPrimaryDark
                },
            modifier = Modifier.size(20.dp),
        )
    }
}
