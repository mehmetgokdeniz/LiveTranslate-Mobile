package com.livetranslate.mobile.ui.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.TranslationQuality
import com.livetranslate.mobile.service.AudioCaptureService
import com.livetranslate.mobile.service.FloatingSubtitleService
import com.livetranslate.mobile.service.MediaProjectionConsentActivity
import com.livetranslate.mobile.ui.components.PrimarySessionButton
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
internal fun HomeActionButtons(
    sessionState: SessionState,
    context: Context,
    micGranted: Boolean,
    onNeedOverlayPermission: () -> Unit,
    onNeedMicPermission: () -> Unit,
) {
    PrimarySessionButton(
        sessionState = sessionState,
        onStart = {
            if (!Settings.canDrawOverlays(context)) {
                onNeedOverlayPermission()
            } else if (!micGranted) {
                onNeedMicPermission()
            } else {
                context.startService(Intent(context, FloatingSubtitleService::class.java))
                context.startActivity(Intent(context, MediaProjectionConsentActivity::class.java))
            }
        },
        onStop = {
            runCatching { context.stopService(Intent(context, AudioCaptureService::class.java)) }
            runCatching { context.stopService(Intent(context, FloatingSubtitleService::class.java)) }
        },
    )

    OutlinedButton(
        onClick = {
            if (!Settings.canDrawOverlays(context)) {
                onNeedOverlayPermission()
            } else {
                val demoIntent =
                    Intent(context, FloatingSubtitleService::class.java)
                        .setAction(FloatingSubtitleService.ACTION_START_DEMO)
                context.startService(demoIntent)
            }
        },
        modifier = Modifier.fillMaxWidth().height(48.dp),
        shape = RoundedCornerShape(LiveTranslateRadius.Pill),
    ) {
        Text("Kayan Altyazıyı Ekranda Hemen Test Et (Canlı / Demo)")
    }
}

@Composable
internal fun PermissionQuickCard(
    overlayGranted: Boolean,
    micGranted: Boolean,
    onRequestOverlay: () -> Unit,
    onRequestMic: () -> Unit,
    onRequestNotif: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(LiveTranslateSpacing.Md), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PermissionRow(
                title = "1. Ekran Üstü Altyazı İzni",
                subtitle =
                    if (overlayGranted) "Hazır — Ekran üstü altyazı aktif" else "İzin gerekli (Tek seferlik)",
                granted = overlayGranted,
                onAction = if (overlayGranted) onRequestNotif else onRequestOverlay,
            )
            PermissionRow(
                title = "2. Canlı Ses Tanıma İzni",
                subtitle =
                    if (micGranted) "Hazır — Canlı ses çevirisi aktif" else "Ses tanıma için izin verin",
                granted = micGranted,
                onAction = onRequestMic,
            )
        }
    }
}

@Composable
private fun PermissionRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    onAction: () -> Unit,
) {
    val color = if (granted) LiveTranslateColors.SemanticSuccessDark else LiveTranslateColors.SemanticWarningDark
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = color)
        }
        if (!granted) {
            Button(onClick = onAction) { Text("İzin Ver") }
        } else {
            OutlinedButton(onClick = onAction) { Text("Hazır ✓") }
        }
    }
}

@Composable
internal fun QualityAndGlossaryCard(
    selectedQuality: TranslationQuality,
    onSelectQuality: (TranslationQuality) -> Unit,
    glossaries: List<CustomGlossaryEntity>,
    activeGlossaryId: String?,
    onSelectGlossary: (String?) -> Unit,
    onOpenStyle: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(LiveTranslateSpacing.Md), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Çeviri Motoru ve Sözlük", style = MaterialTheme.typography.titleMedium)
                FilterChip(selected = false, onClick = onOpenStyle, label = { Text("Altyazı Boyutu") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
                FilterChip(
                    selected = selectedQuality == TranslationQuality.DRAFT_ONLY,
                    onClick = { onSelectQuality(TranslationQuality.DRAFT_ONLY) },
                    label = { Text("Anlık Hızlı") },
                )
                FilterChip(
                    selected = selectedQuality == TranslationQuality.HYBRID,
                    onClick = { onSelectQuality(TranslationQuality.HYBRID) },
                    label = { Text("Firebase / Gemini AI") },
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm),
            ) {
                FilterChip(
                    selected = activeGlossaryId == null,
                    onClick = { onSelectGlossary(null) },
                    label = { Text("Sözlük: Yok") },
                )
                glossaries.forEach { g ->
                    FilterChip(
                        selected = activeGlossaryId == g.id,
                        onClick = { onSelectGlossary(g.id) },
                        label = { Text(g.name) },
                    )
                }
            }
        }
    }
}

internal fun openOverlayPermissionSettings(context: Context) {
    val uri = Uri.parse("package:${context.packageName}")
    val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
