package com.livetranslate.mobile.domain.fsm

import com.livetranslate.mobile.domain.model.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Events driving the Live Translation Session FSM (docs/03_APPFLOW.md Sec. 2.1). */
sealed interface SessionEvent {
    data object MissingPermissions : SessionEvent

    data object CancelWizard : SessionEvent

    data object StartRequested : SessionEvent

    data object SessionReady : SessionEvent

    data object UserPaused : SessionEvent

    data object UserResumed : SessionEvent

    data object IdleSilenceTimeout : SessionEvent

    data object VadSpeechWake : SessionEvent

    data object DrmDetected : SessionEvent

    data object AudioResumedFromDrm : SessionEvent

    data object NetworkDropped : SessionEvent

    data object ReconnectSucceeded : SessionEvent

    data object ReconnectExhausted : SessionEvent

    data object QuotaExhausted : SessionEvent

    data object FatalError : SessionEvent

    data object StopRequested : SessionEvent

    data object DismissTerminal : SessionEvent
}

sealed interface TransitionResult {
    data class Allowed(val from: SessionState, val to: SessionState) : TransitionResult

    data class Forbidden(val from: SessionState, val event: SessionEvent) : TransitionResult
}

/**
 * Deterministic Live Translation Session FSM backed by an explicit declarative transition table
 * matching every allowed and forbidden transition in docs/03_APPFLOW.md Section 2.1.
 */
class SessionStateMachine(
    initialState: SessionState = SessionState.IDLE,
) {
    private val _state = MutableStateFlow(initialState)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    @Synchronized
    fun dispatch(event: SessionEvent): TransitionResult {
        val current = _state.value
        val next =
            TRANSITION_TABLE[current to event]
                ?: return TransitionResult.Forbidden(current, event)
        _state.value = next
        return TransitionResult.Allowed(current, next)
    }

    companion object {
        private val TRANSITION_TABLE: Map<Pair<SessionState, SessionEvent>, SessionState> =
            mapOf(
                (SessionState.IDLE to SessionEvent.MissingPermissions) to SessionState.PERMISSIONS_REQUIRED,
                (SessionState.IDLE to SessionEvent.StartRequested) to SessionState.CONNECTING,
                (SessionState.PERMISSIONS_REQUIRED to SessionEvent.CancelWizard) to SessionState.IDLE,
                (SessionState.PERMISSIONS_REQUIRED to SessionEvent.StartRequested) to SessionState.CONNECTING,
                (SessionState.CONNECTING to SessionEvent.SessionReady) to SessionState.STREAMING,
                (SessionState.CONNECTING to SessionEvent.QuotaExhausted) to SessionState.QUOTA_EXHAUSTED,
                (SessionState.CONNECTING to SessionEvent.FatalError) to SessionState.ERROR,
                (SessionState.CONNECTING to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.STREAMING to SessionEvent.UserPaused) to SessionState.PAUSED_BY_USER,
                (SessionState.STREAMING to SessionEvent.IdleSilenceTimeout) to SessionState.IDLE_SLEEP,
                (SessionState.STREAMING to SessionEvent.DrmDetected) to SessionState.DRM_BLOCKED,
                (SessionState.STREAMING to SessionEvent.NetworkDropped) to SessionState.RECONNECTING,
                (SessionState.STREAMING to SessionEvent.QuotaExhausted) to SessionState.QUOTA_EXHAUSTED,
                (SessionState.STREAMING to SessionEvent.FatalError) to SessionState.ERROR,
                (SessionState.STREAMING to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.PAUSED_BY_USER to SessionEvent.UserResumed) to SessionState.STREAMING,
                (SessionState.PAUSED_BY_USER to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.IDLE_SLEEP to SessionEvent.VadSpeechWake) to SessionState.CONNECTING,
                (SessionState.IDLE_SLEEP to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.DRM_BLOCKED to SessionEvent.AudioResumedFromDrm) to SessionState.STREAMING,
                (SessionState.DRM_BLOCKED to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.RECONNECTING to SessionEvent.ReconnectSucceeded) to SessionState.STREAMING,
                (SessionState.RECONNECTING to SessionEvent.QuotaExhausted) to SessionState.QUOTA_EXHAUSTED,
                (SessionState.RECONNECTING to SessionEvent.ReconnectExhausted) to SessionState.ERROR,
                (SessionState.RECONNECTING to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.QUOTA_EXHAUSTED to SessionEvent.DismissTerminal) to SessionState.IDLE,
                (SessionState.QUOTA_EXHAUSTED to SessionEvent.StopRequested) to SessionState.IDLE,
                (SessionState.ERROR to SessionEvent.DismissTerminal) to SessionState.IDLE,
                (SessionState.ERROR to SessionEvent.StopRequested) to SessionState.IDLE,
            )
    }
}
