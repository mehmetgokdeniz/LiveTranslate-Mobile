package com.livetranslate.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing
import java.util.Locale

@Composable
fun PrimarySessionButton(
    sessionState: SessionState,
    onStart: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isActive =
        sessionState == SessionState.STREAMING ||
            sessionState == SessionState.PAUSED_BY_USER ||
            sessionState == SessionState.IDLE_SLEEP ||
            sessionState == SessionState.DRM_BLOCKED ||
            sessionState == SessionState.RECONNECTING
    val isConnecting = sessionState == SessionState.CONNECTING
    val containerColor = if (isActive) LiveTranslateColors.SemanticDangerDark else MaterialTheme.colorScheme.primary

    Button(
        onClick = { if (isActive || isConnecting) onStop() else onStart() },
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(LiveTranslateRadius.Pill),
        colors = ButtonDefaults.buttonColors(containerColor = containerColor),
    ) {
        if (isConnecting) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
            Spacer(Modifier.width(LiveTranslateSpacing.Sm))
            Text("Bağlanıyor…", color = Color.White)
        } else if (isActive) {
            Icon(Icons.Filled.Stop, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(LiveTranslateSpacing.Sm))
            Text("Canlı Çeviriyi Durdur", color = Color.White)
        } else {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = Color.White)
            Spacer(Modifier.width(LiveTranslateSpacing.Sm))
            Text("Canlı İç Ses Çevirisini Başlat", color = Color.White)
        }
    }
}

@Composable
fun ConnectionModeSegmentedToggle(
    selectedMode: ConnectionMode,
    enabled: Boolean,
    onModeSelected: (ConnectionMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modes = listOf(ConnectionMode.CLOUD to "Cloud", ConnectionMode.SELF_HOSTED to "Self-Hosted")
    SingleChoiceSegmentedButtonRow(modifier = modifier.fillMaxWidth()) {
        modes.forEachIndexed { idx, (mode, label) ->
            SegmentedButton(
                selected = selectedMode == mode,
                onClick = { onModeSelected(mode) },
                enabled = enabled,
                shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                label = { Text(label) },
            )
        }
    }
}

@Composable
fun QuotaStatusCard(
    tier: SubscriptionTier,
    remainingSeconds: Long,
    allowanceSeconds: Long,
    onViewLedger: () -> Unit,
    onUpgrade: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress =
        if (allowanceSeconds > 0L) {
            (remainingSeconds.toFloat() / allowanceSeconds.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    val minutes = remainingSeconds / 60L
    val seconds = remainingSeconds % 60L
    val formatted = String.format(Locale.US, "%02d:%02d left", minutes, seconds)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(LiveTranslateSpacing.Lg), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Cloud Quota (${tier.name})", style = MaterialTheme.typography.titleMedium)
                Text(
                    formatted,
                    style = MaterialTheme.typography.labelSmall,
                    color = LiveTranslateColors.BrandAccentDark,
                )
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onViewLedger) { Text("Ledger") }
                if (tier == SubscriptionTier.FREE) {
                    TextButton(onClick = onUpgrade) { Text("Upgrade to Pro") }
                }
            }
        }
    }
}
