package com.livetranslate.mobile.audio

import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.policy.DrmDetectionState
import com.livetranslate.mobile.domain.policy.DrmSilenceDetector

/** Upstream consumer invoked by [AudioPipelineCoordinator] outside of UI/DB locks. */
interface AudioPipelineListener {
    fun onEncodedOpusFrame(
        opusBuffer: ByteArray,
        length: Int,
    )

    fun onVadPause()

    fun onIdleSleepTriggered()

    fun onCodecError(nativeCode: Int)
}

/**
 * Zero-allocation real-time audio coordinator running on the urgent audio thread:
 * PCM320 -> [DrmSilenceDetector] -> [VadProcessor] -> [OpusBridge] -> listener / [AudioRingBuffer].
 */
class AudioPipelineCoordinator(
    private val drmDetector: DrmSilenceDetector,
    private val vadProcessor: VadProcessor,
    private val opusBridge: OpusBridge,
    private val ringBuffer: AudioRingBuffer,
    private val stateMachine: SessionStateMachine,
    private val listener: AudioPipelineListener,
) {
    private val opusOutBuffer = ByteArray(AudioCodecSpec.MAX_OPUS_PACKET_BYTES)

    fun onPcmFrame(
        pcm320: ShortArray,
        isMusicActive: Boolean,
    ) {
        val currentState = stateMachine.state.value
        if (currentState == SessionState.PAUSED_BY_USER || currentState == SessionState.IDLE) {
            return
        }

        val prevDrm = drmDetector.state
        val nextDrm = drmDetector.onPcmFrame(pcm320, isMusicActive)
        if (nextDrm == DrmDetectionState.BLOCKED) {
            if (prevDrm != DrmDetectionState.BLOCKED) {
                stateMachine.dispatch(SessionEvent.DrmDetected)
                listener.onVadPause()
            }
            return
        }
        if (prevDrm == DrmDetectionState.BLOCKED) {
            stateMachine.dispatch(SessionEvent.AudioResumedFromDrm)
        }

        when (vadProcessor.processFrame(pcm320)) {
            VadAction.SUPPRESS -> Unit
            VadAction.SPEECH_STARTED -> {
                if (stateMachine.state.value == SessionState.IDLE_SLEEP) {
                    stateMachine.dispatch(SessionEvent.VadSpeechWake)
                }
                vadProcessor.drainLookbackFrames { lookbackPcm ->
                    encodeAndDispatch(lookbackPcm)
                }
                encodeAndDispatch(pcm320)
            }

            VadAction.STREAM_FRAME -> encodeAndDispatch(pcm320)
            VadAction.EMIT_VAD_PAUSE -> listener.onVadPause()
            VadAction.ENTER_IDLE_SLEEP -> {
                stateMachine.dispatch(SessionEvent.IdleSilenceTimeout)
                listener.onIdleSleepTriggered()
            }
        }
    }

    fun reset() {
        drmDetector.reset()
        vadProcessor.reset()
        ringBuffer.clear()
    }

    private fun encodeAndDispatch(pcm320: ShortArray) {
        val encodedLen = opusBridge.encodeFrame(pcm320, opusOutBuffer)
        if (encodedLen <= 0) {
            listener.onCodecError(encodedLen)
            return
        }
        when (stateMachine.state.value) {
            SessionState.RECONNECTING, SessionState.CONNECTING ->
                ringBuffer.push(opusOutBuffer, encodedLen)

            SessionState.STREAMING -> listener.onEncodedOpusFrame(opusOutBuffer, encodedLen)
            else -> Unit
        }
    }
}
