package com.livetranslate.mobile.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.ui.theme.LiveTranslateRadius
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing
import kotlinx.coroutines.launch

@Composable
fun HistoryDetailScreen(
    sessionId: String,
    onBack: () -> Unit,
    viewModel: HistoryViewModel = hiltViewModel(),
) {
    val sessions by viewModel.sessions.collectAsState()
    val session = remember(sessions, sessionId) { sessions.firstOrNull { it.id == sessionId } }
    val utterances by remember(sessionId) { viewModel.observeUtterances(sessionId) }
        .collectAsState(initial = emptyList())
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showRenameDialog by remember { mutableStateOf(false) }
    var vocabTarget by remember { mutableStateOf<HistoryUtteranceEntity?>(null) }

    Scaffold(
        topBar = {
            HistoryDetailTopBar(
                title = session?.title ?: "Altyazı Kaydı",
                onBack = onBack,
                onRename = { showRenameDialog = true },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(LiveTranslateSpacing.Lg),
            verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Md),
        ) {
            HistoryExportBar(
                onExportSrt = {
                    scope.launch {
                        viewModel.buildExportPayload(sessionId, asSrt = true)?.let { (name, body) ->
                            shareTranscript(context, name, body)
                        }
                    }
                },
                onExportTxt = {
                    scope.launch {
                        viewModel.buildExportPayload(sessionId, asSrt = false)?.let { (name, body) ->
                            shareTranscript(context, name, body)
                        }
                    }
                },
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm),
            ) {
                items(utterances, key = { it.id }) { utt ->
                    UtteranceCard(utterance = utt, onSaveVocab = { vocabTarget = utt })
                }
            }
        }
    }

    if (showRenameDialog && session != null) {
        RenameSessionDialog(
            currentTitle = session.title,
            onConfirm = { newTitle ->
                viewModel.renameSession(sessionId, newTitle)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    vocabTarget?.let { utt ->
        SaveVocabDialog(
            utterance = utt,
            onSave = { term, translation ->
                viewModel.saveUtteranceToVocabulary(
                    term = term,
                    translation = translation,
                    sourceLang = session?.sourceLang ?: "auto",
                    targetLang = session?.targetLang ?: "tr",
                    contextSource = utt.sourceText,
                    contextTranslated = utt.translatedText,
                )
                vocabTarget = null
            },
            onDismiss = { vocabTarget = null },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryDetailTopBar(
    title: String,
    onBack: () -> Unit,
    onRename: () -> Unit,
) {
    TopAppBar(
        title = { Text(title, maxLines = 1) },
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
            }
        },
        actions = {
            IconButton(onClick = onRename) {
                Icon(Icons.Filled.Edit, contentDescription = "Başlığı düzenle")
            }
        },
    )
}

@Composable
private fun HistoryExportBar(
    onExportSrt: () -> Unit,
    onExportTxt: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
        OutlinedButton(onClick = onExportSrt) { Text(".SRT Altyazı Paylaş") }
        OutlinedButton(onClick = onExportTxt) { Text(".TXT Metin Paylaş") }
    }
}

@Composable
private fun UtteranceCard(
    utterance: HistoryUtteranceEntity,
    onSaveVocab: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(LiveTranslateRadius.Md),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier.padding(LiveTranslateSpacing.Md),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(utterance.translatedText, style = MaterialTheme.typography.bodyLarge)
                if (utterance.sourceText.isNotBlank()) {
                    Text(
                        text = utterance.sourceText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            IconButton(onClick = onSaveVocab) {
                Icon(Icons.Filled.BookmarkAdd, contentDescription = "Kelime Defteri'ne kaydet")
            }
        }
    }
}
