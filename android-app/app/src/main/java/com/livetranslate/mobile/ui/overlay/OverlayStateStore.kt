package com.livetranslate.mobile.ui.overlay

import com.livetranslate.mobile.domain.fsm.OverlaySubtitleReducer
import com.livetranslate.mobile.domain.fsm.OverlaySubtitleState
import com.livetranslate.mobile.domain.model.OverlayOrientationMode
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.network.SubtitleDiffDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class OverlayStyleConfig(
    val fontSizeSp: Int = DEFAULT_FONT_SIZE_SP,
    val bgOpacityPct: Int = DEFAULT_BG_OPACITY_PCT,
    val maxLines: Int = OverlaySubtitleReducer.DEFAULT_VISIBLE_LINES,
    val showSourceText: Boolean = false,
    val portraitYRatio: Float = DEFAULT_PORTRAIT_Y_RATIO,
    val landscapeYRatio: Float = DEFAULT_LANDSCAPE_Y_RATIO,
) {
    val effectiveAlpha: Float
        get() = bgOpacityPct.coerceIn(0, 90) / 100f

    val clampedFontSizeSp: Int
        get() = fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP)

    companion object {
        const val MIN_FONT_SIZE_SP: Int = 14
        const val MAX_FONT_SIZE_SP: Int = 28
        const val DEFAULT_FONT_SIZE_SP: Int = 18
        const val DEFAULT_BG_OPACITY_PCT: Int = 68
        const val DEFAULT_PORTRAIT_Y_RATIO: Float = 0.70f
        const val DEFAULT_LANDSCAPE_Y_RATIO: Float = 0.84f
    }
}

data class OverlayUiState(
    val sessionState: SessionState = SessionState.IDLE,
    val orientationMode: OverlayOrientationMode = OverlayOrientationMode.PORTRAIT_VERTICAL_VIDEO,
    val subtitleState: OverlaySubtitleState = OverlaySubtitleState(),
    val style: OverlayStyleConfig = OverlayStyleConfig(),
    val clickThroughLocked: Boolean = false,
    val warningBanner: String? = null,
)

data class OverlayPillActions(
    val onTogglePause: () -> Unit,
    val onToggleLock: () -> Unit,
    val onToggleDualLanguage: () -> Unit,
    val onQuickSaveLastUtterance: () -> Unit,
    val onSwapLanguages: () -> Unit,
    val onStopSession: () -> Unit,
)

@Singleton
class OverlayStateStore
    @Inject
    constructor() {
        private val _state = MutableStateFlow(OverlayUiState())
        val state: StateFlow<OverlayUiState> = _state.asStateFlow()

        fun onSessionStateChanged(newState: SessionState) {
            _state.update { it.copy(sessionState = newState) }
        }

        fun onSubtitleDiff(diff: SubtitleDiffDto) {
            _state.update { current ->
                current.copy(
                    subtitleState =
                        OverlaySubtitleReducer.reduce(
                            current = current.subtitleState,
                            diff = diff,
                            maxVisibleLines = current.style.maxLines,
                        ),
                )
            }
        }

        fun updateStyle(transform: (OverlayStyleConfig) -> OverlayStyleConfig) {
            _state.update { it.copy(style = transform(it.style)) }
        }

        fun setOrientation(mode: OverlayOrientationMode) {
            _state.update { it.copy(orientationMode = mode) }
        }

        fun toggleClickThroughLock() {
            _state.update { it.copy(clickThroughLocked = !it.clickThroughLocked) }
        }

        fun toggleShowSourceText() {
            _state.update { it.copy(style = it.style.copy(showSourceText = !it.style.showSourceText)) }
        }

        fun setWarning(message: String?) {
            _state.update { it.copy(warningBanner = message) }
        }

        fun clearSubtitles() {
            _state.update { it.copy(subtitleState = OverlaySubtitleState(), warningBanner = null) }
        }
    }
