package com.livetranslate.mobile.ui.history

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.ui.theme.LiveTranslateSpacing

@Composable
fun RenameSessionDialog(
    currentTitle: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(currentTitle) { mutableStateOf(currentTitle) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Oturum Başlığını Değiştir") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Yeni Başlık") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title) }) { Text("Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        },
    )
}

@Composable
fun SaveVocabDialog(
    utterance: HistoryUtteranceEntity,
    onSave: (term: String, translation: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var term by remember(utterance.id) { mutableStateOf(utterance.sourceText.take(120)) }
    var translation by remember(utterance.id) { mutableStateOf(utterance.translatedText.take(200)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Kelime Defteri'ne Kaydet") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(LiveTranslateSpacing.Sm)) {
                OutlinedTextField(
                    value = term,
                    onValueChange = { term = it },
                    label = { Text("Kaynak Kelime / İfade") },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = translation,
                    onValueChange = { translation = it },
                    label = { Text("Türkçe / Hedef Çeviri") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(term, translation) }) { Text("Kaydet") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("İptal") }
        },
    )
}

internal fun shareTranscript(
    context: Context,
    subject: String,
    body: String,
) {
    val intent =
        Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, body)
        }
    context.startActivity(Intent.createChooser(intent, "Altyazı Kaydını Paylaş"))
}
