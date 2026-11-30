package com.livetranslate.mobile.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.domain.policy.GlossaryValidator
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun LibraryScreen(
    onCreateGlossary: () -> Unit,
    onEditGlossary: (String) -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    Column(
        modifier = Modifier.fillMaxSize().padding(LiveTranslateSpacing.Lg),
        verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
    ) {
        Text("Sözlük ve Kelime Defteri", style = MaterialTheme.typography.titleLarge)

        Row(horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
            FilterChip(
                selected = state.selectedTab == LibraryTab.VOCABULARY,
                onClick = { viewModel.selectTab(LibraryTab.VOCABULARY) },
                label = { Text("Kelime Defteri (${state.vocabulary.size})") },
            )
            FilterChip(
                selected = state.selectedTab == LibraryTab.GLOSSARIES,
                onClick = { viewModel.selectTab(LibraryTab.GLOSSARIES) },
                label = { Text("Özel Sözlükler (${state.glossaries.size}/${GlossaryValidator.MAX_GLOSSARIES})") },
            )
        }

        if (state.selectedTab == LibraryTab.VOCABULARY) {
            VocabularyList(entries = state.vocabulary, onDelete = viewModel::deleteVocabulary)
        } else {
            Button(onClick = onCreateGlossary, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Text(" Yeni Özel Sözlük Oluştur")
            }
            GlossaryList(
                glossaries = state.glossaries,
                activeGlossaryId = state.activeGlossaryId,
                onSelectActive = viewModel::setActiveGlossary,
                onEdit = onEditGlossary,
                onDelete = viewModel::deleteGlossary,
            )
        }
    }
}

@Composable
private fun VocabularyList(
    entries: List<VocabularyEntryEntity>,
    onDelete: (String) -> Unit,
) {
    if (entries.isEmpty()) {
        EmptyLibraryMessage("Altyazılardaki yer imi simgesine dokunarak kelimeleri buraya kaydedebilirsiniz.")
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
        items(entries, key = { it.id }) { entry ->
            VocabularyCard(entry = entry, onDelete = { onDelete(entry.id) })
        }
    }
}

@Composable
private fun VocabularyCard(
    entry: VocabularyEntryEntity,
    onDelete: () -> Unit,
) {
    var expanded by remember(entry.id) { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
        shape = RoundedCornerShape(LiveTranslateRadius.Md),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(modifier = Modifier.padding(LiveTranslateSpacing.Md), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(entry.term, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = entry.translation,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Kelimeyi sil")
                }
            }
            if (expanded && !entry.contextSourceSentence.isNullOrBlank()) {
                Text(
                    text = entry.contextSourceSentence,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GlossaryList(
    glossaries: List<CustomGlossaryEntity>,
    activeGlossaryId: String?,
    onSelectActive: (String?) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    if (glossaries.isEmpty()) {
        EmptyLibraryMessage(
            "Özel terimlerin (oyun, yazılım, tıp vb.) istediğiniz gibi çevrilmesi için sözlük ekleyin.",
        )
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
        items(glossaries, key = { it.id }) { glossary ->
            val isActive = glossary.id == activeGlossaryId
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { onEdit(glossary.id) },
                shape = RoundedCornerShape(LiveTranslateRadius.Md),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    modifier = Modifier.padding(LiveTranslateSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    RadioButton(
                        selected = isActive,
                        onClick = { onSelectActive(if (isActive) null else glossary.id) },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(glossary.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "${glossary.sourceLang.uppercase()} -> ${glossary.targetLang.uppercase()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { onDelete(glossary.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Sözlüğü sil")
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyLibraryMessage(text: String) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
