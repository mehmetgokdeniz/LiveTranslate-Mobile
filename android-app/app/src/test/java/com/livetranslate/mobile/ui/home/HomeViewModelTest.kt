package com.livetranslate.mobile.ui.home

import app.cash.turbine.test
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.UserPrefsSnapshot
import com.livetranslate.mobile.data.local.dao.GlossaryDao
import com.livetranslate.mobile.data.local.dao.VocabularyDao
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.TranslationQuality
import com.livetranslate.mobile.ui.overlay.OverlayStyleConfig
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class InMemoryUserPrefsGateway : UserPrefsGateway {
    private val state = MutableStateFlow(UserPrefsSnapshot())
    override val prefsFlow: Flow<UserPrefsSnapshot> = state

    override suspend fun setConnectionMode(mode: ConnectionMode) = state.update { it.copy(connectionMode = mode) }

    override suspend fun setSelfHostedConfig(
        url: String,
        allowPrivateCleartext: Boolean,
    ) = state.update { it.copy(customServerUrl = url, allowPrivateCleartext = allowPrivateCleartext) }

    override suspend fun setLanguages(
        sourceLang: String,
        targetLang: String,
    ) = state.update { it.copy(sourceLang = sourceLang, targetLang = targetLang) }

    override suspend fun setPreferredQuality(quality: TranslationQuality) =
        state.update { it.copy(preferredQuality = quality) }

    override suspend fun setActiveGlossaryId(glossaryId: String?) =
        state.update { it.copy(activeGlossaryId = glossaryId) }

    override suspend fun updateOverlayStyle(style: OverlayStyleConfig) = state.update { it.copy(overlayStyle = style) }

    override suspend fun setClickThroughLocked(locked: Boolean) = state.update { it.copy(clickThroughLocked = locked) }

    override suspend fun setCloudSyncEnabled(enabled: Boolean) = state.update { it.copy(cloudSyncEnabled = enabled) }

    override suspend fun setLastSyncCursorIso(cursorIso: String?) =
        state.update { it.copy(lastSyncCursorIso = cursorIso) }

    override suspend fun setOnboardingCompleted(completed: Boolean) =
        state.update { it.copy(onboardingCompleted = completed) }
}

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(dispatcher)
    }

    @AfterEach
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `blocks mode switching while streaming and swaps languages when non-auto`() =
        runTest {
            val prefs = InMemoryUserPrefsGateway()
            val fsm = SessionStateMachine(SessionState.IDLE)
            val vocabDao = mockk<VocabularyDao>(relaxed = true)
            val glossaryDao = mockk<GlossaryDao> { every { observeGlossaries() } returns flowOf(emptyList()) }
            val vm = HomeViewModel(prefs, fsm, LibraryRepository(vocabDao, glossaryDao))

            vm.uiState.test {
                val initial = awaitItem()
                assertEquals(ConnectionMode.CLOUD, initial.prefs.connectionMode)

                vm.selectConnectionMode(ConnectionMode.SELF_HOSTED)
                advanceUntilIdle()
                val afterSwitch = expectMostRecentItem()
                assertEquals(ConnectionMode.SELF_HOSTED, afterSwitch.prefs.connectionMode)

                // Start session -> mode switch MUST be blocked with notice banner
                fsm.dispatch(SessionEvent.StartRequested)
                fsm.dispatch(SessionEvent.SessionReady)
                advanceUntilIdle()
                vm.selectConnectionMode(ConnectionMode.CLOUD)
                advanceUntilIdle()
                val blocked = expectMostRecentItem()
                assertEquals(ConnectionMode.SELF_HOSTED, blocked.prefs.connectionMode)
                assertNotNull(blocked.noticeBanner)

                // Language swap works for explicit source language
                vm.setSourceLanguage("en")
                advanceUntilIdle()
                vm.swapLanguages()
                advanceUntilIdle()
                val swapped = expectMostRecentItem()
                assertEquals("tr", swapped.prefs.sourceLang)
                assertEquals("en", swapped.prefs.targetLang)

                vm.selectActiveGlossary("gloss-1")
                advanceUntilIdle()
                assertEquals("gloss-1", expectMostRecentItem().prefs.activeGlossaryId)
            }
        }
}
