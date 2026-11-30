package com.livetranslate.mobile.service

import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.ui.overlay.OverlayStateStore
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Handles Overlay Quick-Save and language swap actions cleanly outside Android Service UI code. */
@Singleton
class OverlayQuickActionHandler
    @Inject
    constructor(
        private val overlayStore: OverlayStateStore,
        private val prefsGateway: UserPrefsGateway,
        private val libraryRepository: LibraryRepository,
    ) {
        suspend fun quickSaveLastUtterance() {
            val latest = overlayStore.state.value.subtitleState.latestFinalUtterance
            if (latest == null) {
                overlayStore.setWarning("Henüz kaydedilecek kesinleşmiş altyazı yok.")
                return
            }
            val prefs = prefsGateway.prefsFlow.first()
            val syncActive = prefs.connectionMode == ConnectionMode.CLOUD && prefs.cloudSyncEnabled
            libraryRepository.saveVocabulary(
                term = latest.sourceText.take(120),
                translation = latest.translatedText.take(200),
                sourceLang = latest.detectedLang ?: prefs.sourceLang,
                targetLang = prefs.targetLang,
                contextSource = latest.sourceText,
                contextTranslated = latest.translatedText,
                cloudSyncActive = syncActive,
            )
            overlayStore.setWarning("Son cümle Kelime Defteri'ne kaydedildi.")
        }

        suspend fun swapLanguagesIfExplicit() {
            val prefs = prefsGateway.prefsFlow.first()
            if (prefs.sourceLang != "auto") {
                prefsGateway.setLanguages(prefs.targetLang, prefs.sourceLang)
            }
        }
    }
