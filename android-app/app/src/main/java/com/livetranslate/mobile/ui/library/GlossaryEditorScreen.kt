package com.livetranslate.mobile.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.domain.policy.GlossaryTermDraft
import com.livetranslate.mobile.domain.policy.GlossaryValidator
import com.livetranslate.mobile.ui.components.LanguagePairCard
import com.livetranslate.mobile.ui.components.StatusBanner
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlossaryEditorScreen(
    glossaryId: String?,
    onBack: () -> Unit,
    viewModel: LibraryViewModel = hiltViewModel(),
) {
    val state by viewModel.editorState.collectAsState()

    LaunchedEffect(glossaryId) {
        viewModel.loadGlossaryForEdit(glossaryId)
    }

    LaunchedEffect(state.saved) {
        if (state.saved) onBack()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (glossaryId == null) "Yeni Özel Sözlük" else "Sözlüğü Düzenle") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                },
                actions = {
                    Button(onClick = viewModel::saveEditorGlossary) { Text("Kaydet") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(LiveTranslateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
        ) {
            state.errorMessage?.let { StatusBanner(message = it) }

            OutlinedTextField(
                value = state.name,
                onValueChange = viewModel::updateEditorName,
                label = { Text("Sözlük Adı (ör. Yazılım / Oyun Terimleri)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            LanguagePairCard(
                sourceLang = state.sourceLang,
                targetLang = state.targetLang,
                onSourceSelected = viewModel::updateEditorSourceLang,
                onTargetSelected = viewModel::updateEditorTargetLang,
                onSwap = {
                    if (state.sourceLang != "auto") {
                        val oldSrc = state.sourceLang
                        viewModel.updateEditorSourceLang(state.targetLang)
                        viewModel.updateEditorTargetLang(oldSrc)
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Terim Çiftleri (${state.terms.size} / ${GlossaryValidator.MAX_TERMS_PER_GLOSSARY})",
                    style = MaterialTheme.typography.titleMedium,
                )
                OutlinedButton(onClick = viewModel::addTermRow) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Text(" Terim Ekle")
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm),
            ) {
                itemsIndexed(state.terms) { index, term ->
                    GlossaryTermRow(
                        term = term,
                        onSourceChange = { viewModel.updateTermRow(index, it, term.targetTerm) },
                        onTargetChange = { viewModel.updateTermRow(index, term.sourceTerm, it) },
                        onRemove = { viewModel.removeTermRow(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GlossaryTermRow(
    term: GlossaryTermDraft,
    onSourceChange: (String) -> Unit,
    onTargetChange: (String) -> Unit,
    onRemove: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm),
    ) {
        OutlinedTextField(
            value = term.sourceTerm,
            onValueChange = onSourceChange,
            placeholder = { Text("Kaynak kelime") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = term.targetTerm,
            onValueChange = onTargetChange,
            placeholder = { Text("Hedef karşılığı") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onRemove) {
            Icon(Icons.Filled.Close, contentDescription = "Terimi sil")
        }
    }
}
