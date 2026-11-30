package com.livetranslate.mobile.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.entity.HistorySessionEntity
import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import com.livetranslate.mobile.data.repository.HistoryRepository
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.policy.SrtExporter
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class HistoryViewModel
    @Inject
    constructor(
        private val historyRepository: HistoryRepository,
        private val libraryRepository: LibraryRepository,
        private val prefsGateway: UserPrefsGateway,
    ) : ViewModel() {
        private val _searchQuery = MutableStateFlow("")
        val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

        val sessions: StateFlow<List<HistorySessionEntity>> =
            _searchQuery
                .flatMapLatest { query -> historyRepository.observeSessions(query) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), emptyList())

        fun onSearchQueryChange(query: String) {
            _searchQuery.value = query
        }

        fun observeUtterances(sessionId: String): Flow<List<HistoryUtteranceEntity>> =
            historyRepository.observeUtterances(sessionId)

        fun renameSession(
            sessionId: String,
            newTitle: String,
        ) {
            if (newTitle.isBlank()) return
            viewModelScope.launch {
                val syncActive = isCloudSyncActive()
                historyRepository.renameSession(sessionId, newTitle, syncActive)
            }
        }

        fun deleteSession(sessionId: String) {
            viewModelScope.launch {
                val syncActive = isCloudSyncActive()
                historyRepository.deleteSession(sessionId, syncActive)
            }
        }

        suspend fun buildExportPayload(
            sessionId: String,
            asSrt: Boolean,
        ): Pair<String, String>? {
            val pair = historyRepository.getSessionAndUtterances(sessionId) ?: return null
            val (session, utterances) = pair
            val content =
                if (asSrt) {
                    SrtExporter.exportSrt(session.startedAtUtcMs, utterances, includeSourceText = true)
                } else {
                    SrtExporter.exportPlainText(utterances, includeSourceText = true)
                }
            val ext = if (asSrt) "srt" else "txt"
            return "${session.title}.$ext" to content
        }

        fun saveUtteranceToVocabulary(
            term: String,
            translation: String,
            sourceLang: String,
            targetLang: String,
            contextSource: String,
            contextTranslated: String,
        ) {
            if (term.isBlank() || translation.isBlank()) return
            viewModelScope.launch {
                val syncActive = isCloudSyncActive()
                libraryRepository.saveVocabulary(
                    term = term,
                    translation = translation,
                    sourceLang = sourceLang,
                    targetLang = targetLang,
                    contextSource = contextSource,
                    contextTranslated = contextTranslated,
                    cloudSyncActive = syncActive,
                )
            }
        }

        private suspend fun isCloudSyncActive(): Boolean {
            val prefs = prefsGateway.prefsFlow.first()
            return prefs.connectionMode == ConnectionMode.CLOUD && prefs.cloudSyncEnabled
        }
    }
