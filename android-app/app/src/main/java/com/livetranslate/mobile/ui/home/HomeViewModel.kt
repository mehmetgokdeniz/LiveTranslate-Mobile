package com.livetranslate.mobile.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.UserPrefsSnapshot
import com.livetranslate.mobile.data.local.entity.CustomGlossaryEntity
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.domain.model.TranslationQuality
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val prefs: UserPrefsSnapshot = UserPrefsSnapshot(),
    val sessionState: SessionState = SessionState.IDLE,
    val glossaries: List<CustomGlossaryEntity> = emptyList(),
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val remainingSeconds: Long = 1_800L,
    val allowanceSeconds: Long = 1_800L,
    val selfHostedHealthy: Boolean? = null,
    val selfHostedRttMs: Long? = null,
    val noticeBanner: String? = null,
) {
    val canSwitchMode: Boolean
        get() = sessionState == SessionState.IDLE || sessionState == SessionState.ERROR
}

@HiltViewModel
class HomeViewModel
    @Inject
    constructor(
        private val prefsGateway: UserPrefsGateway,
        private val stateMachine: SessionStateMachine,
        libraryRepository: LibraryRepository,
    ) : ViewModel() {
        private val runtimeOverlay = MutableStateFlow(HomeRuntimeStatus())

        val uiState: StateFlow<HomeUiState> =
            combine(
                prefsGateway.prefsFlow,
                stateMachine.state,
                libraryRepository.observeGlossaries(),
                runtimeOverlay,
            ) { prefs, session, glossaries, rt ->
                HomeUiState(
                    prefs = prefs,
                    sessionState = session,
                    glossaries = glossaries,
                    tier = rt.tier,
                    remainingSeconds = rt.remainingSeconds,
                    allowanceSeconds = rt.allowanceSeconds,
                    selfHostedHealthy = rt.selfHostedHealthy,
                    selfHostedRttMs = rt.selfHostedRttMs,
                    noticeBanner = rt.noticeBanner,
                )
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000L), HomeUiState())

        fun selectConnectionMode(mode: ConnectionMode) {
            if (!uiState.value.canSwitchMode) {
                runtimeOverlay.update {
                    it.copy(noticeBanner = "Mod değiştirmeden önce aktif çeviri oturumunu durdurun.")
                }
                return
            }
            runtimeOverlay.update { it.copy(noticeBanner = null) }
            viewModelScope.launch { prefsGateway.setConnectionMode(mode) }
        }

        fun setSourceLanguage(code: String) {
            val target = uiState.value.prefs.targetLang
            viewModelScope.launch { prefsGateway.setLanguages(code, target) }
        }

        fun setTargetLanguage(code: String) {
            val source = uiState.value.prefs.sourceLang
            viewModelScope.launch { prefsGateway.setLanguages(source, code) }
        }

        fun swapLanguages() {
            val prefs = uiState.value.prefs
            if (prefs.sourceLang == "auto") return
            viewModelScope.launch { prefsGateway.setLanguages(prefs.targetLang, prefs.sourceLang) }
        }

        fun setPreferredQuality(quality: TranslationQuality) {
            viewModelScope.launch { prefsGateway.setPreferredQuality(quality) }
        }

        fun selectActiveGlossary(glossaryId: String?) {
            viewModelScope.launch { prefsGateway.setActiveGlossaryId(glossaryId) }
        }
    }

private data class HomeRuntimeStatus(
    val tier: SubscriptionTier = SubscriptionTier.FREE,
    val remainingSeconds: Long = 1_800L,
    val allowanceSeconds: Long = 1_800L,
    val selfHostedHealthy: Boolean? = null,
    val selfHostedRttMs: Long? = null,
    val noticeBanner: String? = null,
)
