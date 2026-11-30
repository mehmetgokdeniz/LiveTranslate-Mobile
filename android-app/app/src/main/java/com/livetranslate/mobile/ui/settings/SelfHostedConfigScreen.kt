package com.livetranslate.mobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.network.FirebaseCloudClient
import com.livetranslate.mobile.ui.components.StatusBanner
import com.livetranslate.mobile.ui.theme.LiveTranslateColors
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun SelfHostedConfigScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val probe by viewModel.probeState.collectAsState()
    var urlInput by remember(prefs.customServerUrl) { mutableStateOf(prefs.customServerUrl) }
    var apiKeyInput by remember { mutableStateOf(viewModel.currentSelfHostedApiKey()) }
    var allowLanWs by remember(prefs.allowPrivateCleartext) { mutableStateOf(true) }

    Column(
        modifier = Modifier.fillMaxSize().padding(LiveTranslateSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Firebase & Sunucu Ayarları", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onBack) { Text("Tamam") }
        }

        Text(
            "Bağlı Firebase Projesi: ${FirebaseCloudClient.DEFAULT_PROJECT_ID} (google-services.json aktif). " +
                "Sunucu adresini boş bırakırsanız uygulama doğrudan Firebase / Gemini AI ve " +
                "cihaz içi canlı ses tanıma ile çalışır.",
            style = MaterialTheme.typography.bodyMedium,
            color = LiveTranslateColors.SemanticSuccessDark,
        )

        OutlinedTextField(
            value = apiKeyInput,
            onValueChange = { apiKeyInput = it },
            label = { Text("İsteğe Bağlı Özel Gemini / Firebase API Anahtarı (AIza...)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("İsteğe Bağlı PC Sunucu Adresi (Boş = Doğrudan Firebase Modu)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Yerel Wi-Fi / LAN ws:// bağlantısına izin ver", modifier = Modifier.weight(1f))
            Switch(checked = allowLanWs, onCheckedChange = { allowLanWs = it })
        }

        probe.errorMessage?.let { StatusBanner(message = it, isDanger = true) }
        probe.probeResult?.let { res ->
            Text(
                text = "Özel Sunucu Bağlı (${res.rttMs} ms) · Motor: ${res.health.asrEngine}",
                color = LiveTranslateColors.SemanticSuccessDark,
                style = MaterialTheme.typography.labelSmall,
            )
        }

        SelfHostedActionButtons(
            urlInput = urlInput,
            testing = probe.testing,
            onSave = {
                if (urlInput.isBlank()) {
                    viewModel.saveGeminiKeyAndUseFirebase(apiKeyInput)
                    onBack()
                } else {
                    viewModel.saveAndTestSelfHosted(urlInput, apiKeyInput, allowLanWs)
                }
            },
            onSwitchToFirebase = {
                urlInput = ""
                viewModel.clearSelfHostedUrl()
            },
        )
    }
}

@Composable
private fun SelfHostedActionButtons(
    urlInput: String,
    testing: Boolean,
    onSave: () -> Unit,
    onSwitchToFirebase: () -> Unit,
) {
    Button(
        onClick = onSave,
        enabled = !testing,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(LiveTranslateRadius.Pill),
    ) {
        val label =
            when {
                urlInput.isBlank() -> "Firebase Modunu Kaydet ve Kullan"
                testing -> "Bağlantı Test Ediliyor…"
                else -> "Özel Sunucuyu Kaydet ve Test Et"
            }
        Text(label)
    }

    OutlinedButton(onClick = onSwitchToFirebase, modifier = Modifier.fillMaxWidth()) {
        Text("Doğrudan Firebase Bulut Moduna Geç (PC Sunucusuz)")
    }
}
