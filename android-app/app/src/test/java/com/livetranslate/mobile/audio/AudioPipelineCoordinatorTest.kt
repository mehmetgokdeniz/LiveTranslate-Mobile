package com.livetranslate.mobile.audio

import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.policy.DrmSilenceDetector
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

private class StubOpusBridge : OpusBridge {
    override fun encodeFrame(
        pcmFrame: ShortArray,
        outputBuffer: ByteArray,
    ): Int {
        outputBuffer[0] = 0x78
        outputBuffer[1] = (pcmFrame[0].toInt() and 0xFF).toByte()
        return 2
    }

    override fun close() = Unit
}

class AudioPipelineCoordinatorTest {
    @Test
    fun `suppresses silence, buffers during reconnect, and halts on DRM`() {
        val fsm = SessionStateMachine(SessionState.STREAMING)
        val ring = AudioRingBuffer(capacity = 20)
        val sentFrames = mutableListOf<Int>()
        var vadPauseCount = 0

        val listener =
            object : AudioPipelineListener {
                override fun onEncodedOpusFrame(
                    opusBuffer: ByteArray,
                    length: Int,
                ) {
                    sentFrames.add(length)
                }

                override fun onVadPause() {
                    vadPauseCount += 1
                }

                override fun onIdleSleepTriggered() = Unit

                override fun onCodecError(nativeCode: Int) = Unit
            }

        val engine =
            object : SileroInferenceEngine {
                var speech = false

                override fun inferSpeechProbability(window512: FloatArray): Float = if (speech) 0.9f else 0.05f

                override fun resetState() = Unit

                override fun close() = Unit
            }

        val coordinator =
            AudioPipelineCoordinator(
                drmDetector = DrmSilenceDetector(thresholdFrames = 3),
                vadProcessor = SileroVadProcessor(engine = engine, lookbackCapacity = 2, hangoverLimit = 1),
                opusBridge = StubOpusBridge(),
                ringBuffer = ring,
                stateMachine = fsm,
                listener = listener,
            )

        val nonZero = ShortArray(320) { 100 }
        val allZero = ShortArray(320)

        // Silence transmits zero bytes
        repeat(3) { coordinator.onPcmFrame(nonZero, isMusicActive = false) }
        assertEquals(0, sentFrames.size)

        // Speech starts -> flushes 2 lookback frames + current frame = 3 frames sent
        engine.speech = true
        coordinator.onPcmFrame(nonZero, isMusicActive = true)
        assertEquals(3, sentFrames.size)

        // During RECONNECTING -> encoded frames route into AudioRingBuffer instead of listener
        fsm.dispatch(SessionEvent.NetworkDropped)
        coordinator.onPcmFrame(nonZero, isMusicActive = true)
        assertEquals(3, sentFrames.size)
        assertEquals(1, ring.size)

        // Resume streaming & trigger 3-frame DRM block -> transitions to DRM_BLOCKED + vad_pause
        fsm.dispatch(SessionEvent.ReconnectSucceeded)
        repeat(3) { coordinator.onPcmFrame(allZero, isMusicActive = true) }
        assertEquals(SessionState.DRM_BLOCKED, fsm.state.value)
        assertEquals(1, vadPauseCount)
    }
}
