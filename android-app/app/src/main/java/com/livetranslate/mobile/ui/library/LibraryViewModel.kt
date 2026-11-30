package com.livetranslate.mobile.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.local.entity.VocabularyEntryEntity
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.policy.GlossaryTermDraft
import com.livetranslate.mobile.domain.policy.GlossaryValidationResult
import com.livetranslate.mobile.domain.policy.GlossaryValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class LibraryTab { VOCABULARY, GLOSSARIES }

data class LibraryUiState(
    val selectedTab: LibraryTab = LibraryTab.VOCABULARY,
    val vocabulary: List<VocabularyEntryEntity> = emptyList(),
    val glossaries: List<CustomGlossaryEntity> = emptyList(),
    val activeGlossaryId: String? = null,
)

data class GlossaryEditorUiState(
    val glossaryId: String? = null,
    val name: String = "",
    val sourceLang: String = "en",
    val targetLang: String = "tr",
    val terms: List<GlossaryTermDraft> = listOf(GlossaryTermDraft("", "")),
    val errorMessage: String? = null,
    val saved: Boolean = false,
)

@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        private val libraryRepository: LibraryRepository,
        private val prefsGateway: UserPrefsGateway,
    ) : ViewModel() {
        private val selectedTab = MutableStateFlow(LibraryTab.VOCABULARY)
        private val _editorState = MutableStateFlow(GlossaryEditorUiState())
        val editorState: StateFlow<GlossaryEditorUiState> = _editorState.asStateFlow()

        val uiState: StateFlow<LibraryUiState> =
            combine(
                selectedTab,
                libraryRepository.observeVocabulary(),
                libraryRepository.observeGlossaries(),
                prefsGateway.prefsFlow,
            ) { tab, vocab, glossaries, prefs ->
                LibraryUiState(
                    selectedTab = tab,
                    vocabulary = vocab,
                    glossaries = glossaries,
                    activeGlossaryId = prefs.activeGlossaryId,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), LibraryUiState())

        fun selectTab(tab: LibraryTab) {
            selectedTab.value = tab
        }

        fun setActiveGlossary(glossaryId: String?) {
            viewModelScope.launch { prefsGateway.setActiveGlossaryId(glossaryId) }
        }

        fun deleteVocabulary(entryId: String) {
            viewModelScope.launch { libraryRepository.deleteVocabulary(entryId, isCloudSyncActive()) }
        }

        fun deleteGlossary(glossaryId: String) {
            viewModelScope.launch {
                if (uiState.value.activeGlossaryId == glossaryId) {
                    prefsGateway.setActiveGlossaryId(null)
                }
                libraryRepository.deleteGlossary(glossaryId, isCloudSyncActive())
            }
        }

        fun loadGlossaryForEdit(glossaryId: String?) {
            if (glossaryId == null) {
                _editorState.value = GlossaryEditorUiState()
                return
            }
            viewModelScope.launch {
                val loaded = libraryRepository.getGlossaryWithTerms(glossaryId)
                if (loaded != null) {
                    val (entity, terms) = loaded
                    val drafts =
                        terms.map { GlossaryTermDraft(it.sourceTerm, it.targetTerm) }
                            .ifEmpty { listOf(GlossaryTermDraft("", "")) }
                    _editorState.value =
                        GlossaryEditorUiState(
                            glossaryId = entity.id,
                            name = entity.name,
                            sourceLang = entity.sourceLang,
                            targetLang = entity.targetLang,
                            terms = drafts,
                        )
                }
            }
        }

        fun updateEditorName(name: String) = _editorState.update { it.copy(name = name, errorMessage = null) }

        fun updateEditorSourceLang(code: String) = _editorState.update { it.copy(sourceLang = code) }

        fun updateEditorTargetLang(code: String) = _editorState.update { it.copy(targetLang = code) }

        fun addTermRow() {
            _editorState.update { state ->
                if (state.terms.size >= GlossaryValidator.MAX_TERMS_PER_GLOSSARY) {
                    state.copy(errorMessage = "Max ${GlossaryValidator.MAX_TERMS_PER_GLOSSARY} terms per glossary.")
                } else {
                    state.copy(terms = state.terms + GlossaryTermDraft("", ""), errorMessage = null)
                }
            }
        }

        fun updateTermRow(
            index: Int,
            sourceTerm: String,
            targetTerm: String,
        ) {
            _editorState.update { state ->
                val mutable = state.terms.toMutableList()
                if (index in mutable.indices) {
                    mutable[index] = GlossaryTermDraft(sourceTerm, targetTerm)
                }
                state.copy(terms = mutable, errorMessage = null)
            }
        }

        fun removeTermRow(index: Int) {
            _editorState.update { state ->
                val filtered = state.terms.filterIndexed { i, _ -> i != index }
                state.copy(terms = filtered.ifEmpty { listOf(GlossaryTermDraft("", "")) }, errorMessage = null)
            }
        }

        fun saveEditorGlossary() {
            val snapshot = _editorState.value
            viewModelScope.launch {
                val result =
                    libraryRepository.saveGlossary(
                        glossaryId = snapshot.glossaryId,
                        name = snapshot.name,
                        sourceLang = snapshot.sourceLang,
                        targetLang = snapshot.targetLang,
                        terms = snapshot.terms,
                        cloudSyncActive = isCloudSyncActive(),
                    )
                when (result) {
                    is GlossaryValidationResult.Valid ->
                        _editorState.update {
                            it.copy(
                                saved = true,
                                errorMessage = null,
                            )
                        }
                    is GlossaryValidationResult.Invalid ->
                        _editorState.update {
                            it.copy(
                                errorMessage = result.message,
                            )
                        }
                }
            }
        }

        private suspend fun isCloudSyncActive(): Boolean {
            val prefs = prefsGateway.prefsFlow.first()
            return prefs.connectionMode == ConnectionMode.CLOUD && prefs.cloudSyncEnabled
        }
    }
