package com.livetranslate.mobile.ui.settings

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.network.FirebaseCloudClient
import com.livetranslate.mobile.service.AudioCaptureService
import com.livetranslate.mobile.service.FloatingSubtitleService
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun SettingsScreen(
    onOpenSelfHosted: () -> Unit,
    onOpenOverlayStyle: () -> Unit,
    onOpenPermissionWizard: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val context = LocalContext.current

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(LiveTranslateSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
    ) {
        Text("Ayarlar", style = MaterialTheme.typography.titleLarge)

        SettingsItemCard(
            title = "Altyazı Görünümü, Boyutu ve Önizleme",
            subtitle =
                "Yazı boyutu: ${prefs.overlayStyle.clampedFontSizeSp} sp · " +
                    "Saydamlık: %${prefs.overlayStyle.bgOpacityPct}",
            onClick = onOpenOverlayStyle,
        )
        SettingsItemCard(
            title = "Firebase (${FirebaseCloudClient.DEFAULT_PROJECT_ID}) & Sunucu Ayarları",
            subtitle =
                prefs.customServerUrl.ifBlank {
                    "Firebase Bulut & Canlı Ses Çevirisi Aktif (İsteğe bağlı Gemini anahtarı veya PC sunucusu)"
                },
            onClick = onOpenSelfHosted,
        )
        SettingsItemCard(
            title = "Uygulama İzinleri (Ekran Üstü ve Bildirim)",
            subtitle = "Altyazı penceresi ve bildirim izinlerinin durumunu kontrol edin",
            onClick = onOpenPermissionWizard,
        )
        SettingsItemCard(
            title = "Ekranda Canlı Altyazı Testini Başlat (Demo)",
            subtitle = "Sunucu olmadan kayan altyazı kutusunu ve sağ kontrol düğmesini ekranda açar",
            onClick = {
                if (!Settings.canDrawOverlays(context)) {
                    onOpenPermissionWizard()
                } else {
                    val intent =
                        Intent(context, FloatingSubtitleService::class.java)
                            .setAction(FloatingSubtitleService.ACTION_START_DEMO)
                    context.startService(intent)
                }
            },
        )
        SettingsItemCard(
            title = "Açık Altyazı Penceresini Kapat",
            subtitle = "Ekranda açık olan kayan altyazıyı ve ses yakalamayı durdurur",
            onClick = {
                runCatching { context.stopService(Intent(context, AudioCaptureService::class.java)) }
                runCatching { context.stopService(Intent(context, FloatingSubtitleService::class.java)) }
            },
        )
    }
}

@Composable
private fun SettingsItemCard(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(LiveTranslateRadius.Md),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(LiveTranslateSpacing.Lg),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
