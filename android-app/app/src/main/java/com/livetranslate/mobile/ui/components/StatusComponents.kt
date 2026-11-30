package com.livetranslate.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.network.FirebaseCloudClient
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun ServerHealthBadge(
    serverUrl: String,
    rttMs: Long?,
    healthy: Boolean?,
    onConfigure: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val statusColor =
        when {
            serverUrl.isBlank() -> LiveTranslateColors.SemanticSuccessDark
            healthy == true -> LiveTranslateColors.SemanticSuccessDark
            healthy == false -> LiveTranslateColors.SemanticDangerDark
            else -> LiveTranslateColors.TextSecondaryDark
        }
    val statusText =
        when {
            serverUrl.isBlank() ->
                "Firebase (${FirebaseCloudClient.DEFAULT_PROJECT_ID}) & Canlı Ses Çevirisi Hazır ✓"
            healthy == true -> "Özel Sunucu Bağlı · ${rttMs ?: 0} ms"
            healthy == false -> "Özel sunucuya ulaşılamadı (Firebase moduna geçilir)"
            else -> "Kayıtlı (Test edilmedi)"
        }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(LiveTranslateSpacing.Lg),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Firebase & Çeviri Bağlantısı", style = MaterialTheme.typography.titleMedium)
                Text(
                    text =
                        serverUrl.ifBlank {
                            "Proje: ${FirebaseCloudClient.DEFAULT_PROJECT_ID} (google-services.json bağlı)"
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(statusText, style = MaterialTheme.typography.labelMedium, color = statusColor)
            }
            TextButton(onClick = onConfigure) { Text("Ayarla") }
        }
    }
}

@Composable
fun StatusBanner(
    message: String,
    isDanger: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val accent = if (isDanger) LiveTranslateColors.SemanticDangerDark else LiveTranslateColors.SemanticWarningDark
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Md),
        color = accent.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
    ) {
        Text(
            text = message,
            color = accent,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(LiveTranslateSpacing.Md),
        )
    }
}

@Composable
fun SunsetPaletteAccentStrip() {
    val swatches =
        listOf(
            LiveTranslateColors.SwatchRoseMagenta,
            LiveTranslateColors.SwatchDeepPlum,
            LiveTranslateColors.SwatchGoldenOchre,
            LiveTranslateColors.SwatchSunsetOrange,
            LiveTranslateColors.SwatchCrimsonCoral,
        )
    Text("Canlı Video & Ses Çeviri", style = MaterialTheme.typography.titleLarge)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm),
    ) {
        swatches.forEach { color ->
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .height(8.dp)
                        .clip(RoundedCornerShape(LiveTranslateRadius.Sm))
                        .background(color),
            )
        }
    }
    Text(
        "Firebase bulut bağlantısı ile YouTube, Reels, TikTok veya " +
            "konuşmaları anında Türkçe altyazıyla izleyin.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
