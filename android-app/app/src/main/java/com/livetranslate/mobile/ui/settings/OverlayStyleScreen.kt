package com.livetranslate.mobile.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.domain.fsm.OverlaySubtitleState
import com.livetranslate.mobile.domain.fsm.SubtitleLine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.ui.overlay.OverlayStyleConfig
import com.livetranslate.mobile.ui.overlay.OverlaySubtitleBox
import com.livetranslate.mobile.ui.overlay.OverlayUiState
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing
import kotlin.math.roundToInt

/** Live interactive overlay appearance customizer in Turkish. */
@Composable
fun OverlayStyleScreen(
    onBack: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val prefs by viewModel.prefs.collectAsState()
    val style = prefs.overlayStyle

    val previewState =
        OverlayUiState(
            sessionState = SessionState.STREAMING,
            style = style,
            clickThroughLocked = true,
            subtitleState =
                OverlaySubtitleState(
                    lines =
                        listOf(
                            SubtitleLine(
                                uttId = 1,
                                sourceText = "If you look closely at the architecture,",
                                translatedText = "Mimariye yakından bakarsanız,",
                                status = SubtitleStatus.FINAL,
                                polishedByLlm = true,
                            ),
                            SubtitleLine(
                                uttId = 2,
                                sourceText = "you will notice how fast it translates.",
                                translatedText = "ne kadar hızlı çevirdiğini fark edeceksiniz…",
                                status = SubtitleStatus.DRAFT,
                            ),
                        ),
                ),
        )

    Column(
        modifier = Modifier.fillMaxSize().padding(LiveTranslateSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Altyazı Görünümü", style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = onBack) { Text("Tamam") }
        }

        OverlaySubtitleBox(uiState = previewState, onVerticalDragPx = {})

        Text("Yazı Boyutu: ${style.clampedFontSizeSp} sp", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = style.clampedFontSizeSp.toFloat(),
            onValueChange = { viewModel.updateOverlayStyle(style.copy(fontSizeSp = it.roundToInt())) },
            valueRange = 14f..28f,
        )

        Text("Arka Plan Koyu Saydamlık: %${style.bgOpacityPct}", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = style.bgOpacityPct.toFloat(),
            onValueChange = { viewModel.updateOverlayStyle(style.copy(bgOpacityPct = it.roundToInt())) },
            valueRange = 0f..90f,
        )

        Text("Ekranda Görünecek Satır Sayısı: ${style.maxLines}", style = MaterialTheme.typography.titleMedium)
        Slider(
            value = style.maxLines.toFloat(),
            onValueChange = { viewModel.updateOverlayStyle(style.copy(maxLines = it.roundToInt())) },
            valueRange = 2f..4f,
            steps = 1,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Orijinal yabancı metni de üstte göster (Çift Dil)")
            Switch(
                checked = style.showSourceText,
                onCheckedChange = { viewModel.updateOverlayStyle(style.copy(showSourceText = it)) },
            )
        }

        TextButton(onClick = { viewModel.updateOverlayStyle(OverlayStyleConfig()) }) {
            Text("Varsayılan Ayarlara Sıfırla")
        }
    }
}
