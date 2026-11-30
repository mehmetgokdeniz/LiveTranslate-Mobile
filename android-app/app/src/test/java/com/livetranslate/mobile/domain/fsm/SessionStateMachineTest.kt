package com.livetranslate.mobile.domain.fsm

import com.livetranslate.mobile.domain.model.SessionState
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SessionStateMachineTest {
    @Test
    fun `executes nominal lifecycle including pause, idle sleep, drm, and reconnect`() {
        val fsm = SessionStateMachine()
        assertEquals(SessionState.IDLE, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.MissingPermissions) is TransitionResult.Allowed)
        assertEquals(SessionState.PERMISSIONS_REQUIRED, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.StartRequested) is TransitionResult.Allowed)
        assertEquals(SessionState.CONNECTING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.SessionReady) is TransitionResult.Allowed)
        assertEquals(SessionState.STREAMING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.UserPaused) is TransitionResult.Allowed)
        assertEquals(SessionState.PAUSED_BY_USER, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.UserResumed) is TransitionResult.Allowed)
        assertEquals(SessionState.STREAMING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.DrmDetected) is TransitionResult.Allowed)
        assertEquals(SessionState.DRM_BLOCKED, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.AudioResumedFromDrm) is TransitionResult.Allowed)
        assertEquals(SessionState.STREAMING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.NetworkDropped) is TransitionResult.Allowed)
        assertEquals(SessionState.RECONNECTING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.ReconnectSucceeded) is TransitionResult.Allowed)
        assertEquals(SessionState.STREAMING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.IdleSilenceTimeout) is TransitionResult.Allowed)
        assertEquals(SessionState.IDLE_SLEEP, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.VadSpeechWake) is TransitionResult.Allowed)
        assertEquals(SessionState.CONNECTING, fsm.state.value)

        assertTrue(fsm.dispatch(SessionEvent.StopRequested) is TransitionResult.Allowed)
        assertEquals(SessionState.IDLE, fsm.state.value)
    }

    @Test
    fun `rejects every forbidden transition defined in docs 03_APPFLOW`() {
        // 1. IDLE -> STREAMING directly is strictly forbidden
        val idleFsm = SessionStateMachine(SessionState.IDLE)
        assertTrue(idleFsm.dispatch(SessionEvent.SessionReady) is TransitionResult.Forbidden)
        assertEquals(SessionState.IDLE, idleFsm.state.value)

        // 2. QUOTA_EXHAUSTED -> RECONNECTING is strictly forbidden
        val quotaFsm = SessionStateMachine(SessionState.QUOTA_EXHAUSTED)
        assertTrue(quotaFsm.dispatch(SessionEvent.NetworkDropped) is TransitionResult.Forbidden)
        assertTrue(quotaFsm.dispatch(SessionEvent.ReconnectSucceeded) is TransitionResult.Forbidden)
        assertEquals(SessionState.QUOTA_EXHAUSTED, quotaFsm.state.value)
        assertTrue(quotaFsm.dispatch(SessionEvent.DismissTerminal) is TransitionResult.Allowed)
        assertEquals(SessionState.IDLE, quotaFsm.state.value)

        // 3. DRM_BLOCKED -> RECONNECTING is strictly forbidden
        val drmFsm = SessionStateMachine(SessionState.DRM_BLOCKED)
        assertTrue(drmFsm.dispatch(SessionEvent.NetworkDropped) is TransitionResult.Forbidden)
        assertEquals(SessionState.DRM_BLOCKED, drmFsm.state.value)

        // 4. PAUSED_BY_USER -> STREAMING via VAD wake is strictly forbidden
        val pausedFsm = SessionStateMachine(SessionState.PAUSED_BY_USER)
        assertTrue(pausedFsm.dispatch(SessionEvent.VadSpeechWake) is TransitionResult.Forbidden)
        assertEquals(SessionState.PAUSED_BY_USER, pausedFsm.state.value)
    }
}
