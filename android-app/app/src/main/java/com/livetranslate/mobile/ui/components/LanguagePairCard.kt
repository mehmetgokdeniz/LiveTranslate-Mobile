package com.livetranslate.mobile.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.livetranslate.mobile.domain.model.SupportedLanguage
import com.livetranslate.mobile.domain.model.SupportedLanguageCatalog
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun LanguagePairCard(
    sourceLang: String,
    targetLang: String,
    onSourceSelected: (String) -> Unit,
    onTargetSelected: (String) -> Unit,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickingSource by remember { mutableStateOf(false) }
    var pickingTarget by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Lg),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(LiveTranslateSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            LanguageChipSlot(
                label = "Video / Ses Dili",
                value = SupportedLanguageCatalog.displayNameFor(sourceLang),
                onClick = { pickingSource = true },
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = onSwap,
                enabled = sourceLang != "auto",
                modifier = Modifier.semantics { contentDescription = "Dilleri değiştir" },
            ) {
                Icon(Icons.Filled.SwapHoriz, contentDescription = null)
            }
            LanguageChipSlot(
                label = "Altyazı Dili",
                value = SupportedLanguageCatalog.displayNameFor(targetLang),
                onClick = { pickingTarget = true },
                modifier = Modifier.weight(1f),
            )
        }
    }

    if (pickingSource) {
        LanguagePickerSheet(
            title = "Video / Kaynak Dili Seçin",
            languages = SupportedLanguageCatalog.sourceLanguages,
            onSelect = {
                onSourceSelected(it.code)
                pickingSource = false
            },
            onDismiss = { pickingSource = false },
        )
    }
    if (pickingTarget) {
        LanguagePickerSheet(
            title = "Çevrilecek Altyazı Dilini Seçin",
            languages = SupportedLanguageCatalog.targetLanguages,
            onSelect = {
                onTargetSelected(it.code)
                pickingTarget = false
            },
            onDismiss = { pickingTarget = false },
        )
    }
}

@Composable
private fun LanguageChipSlot(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier =
            modifier
                .clickable(onClick = onClick)
                .padding(LiveTranslateSpacing.Sm),
    ) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LanguagePickerSheet(
    title: String,
    languages: List<SupportedLanguage>,
    onSelect: (SupportedLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered =
        remember(query, languages) {
            if (query.isBlank()) {
                languages
            } else {
                languages.filter {
                    it.displayName.contains(query, ignoreCase = true) ||
                        it.nativeName.contains(query, ignoreCase = true) ||
                        it.code.contains(query, ignoreCase = true)
                }
            }
        }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(LiveTranslateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Dil ara…") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(filtered, key = { it.code }) { lang ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(lang) }
                                .padding(vertical = LiveTranslateSpacing.Md),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(lang.displayName, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${lang.nativeName} (${lang.code})",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
