package com.livetranslate.mobile.audio

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

private class ScriptedSileroEngine(
    private val probProvider: (Int) -> Float,
) : SileroInferenceEngine {
    var callCount: Int = 0
        private set
    var resetCount: Int = 0
        private set

    override fun inferSpeechProbability(window512: FloatArray): Float {
        require(window512.size == SileroVadProcessor.SILERO_WINDOW_SAMPLES)
        val idx = callCount
        callCount += 1
        return probProvider(idx)
    }

    override fun resetState() {
        resetCount += 1
    }

    override fun close() = Unit
}

class SileroVadAdapterTest {
    @Test
    fun `bridges 320-sample frames into 512-sample windows and preserves 200ms lookback`() {
        // Silence for first 12 frames, then speech onset
        val engine = ScriptedSileroEngine { callIdx -> if (callIdx >= 7) 0.92f else 0.05f }
        val vad = SileroVadProcessor(engine = engine)

        var speechStarted = false
        for (frameIdx in 0 until 15) {
            val frame = ShortArray(320) { frameIdx.toShort() }
            val action = vad.processFrame(frame)
            if (action == VadAction.SPEECH_STARTED) {
                speechStarted = true
                val lookbackTags = mutableListOf<Short>()
                vad.drainLookbackFrames { lookbackTags.add(it[0]) }
                assertEquals(SileroVadProcessor.LOOKBACK_FRAMES, lookbackTags.size)
                // Strictly FIFO ascending tags from the 10 frames preceding speech onset
                for (i in 1 until lookbackTags.size) {
                    assertEquals((lookbackTags[i - 1] + 1).toShort(), lookbackTags[i])
                }
                break
            }
        }
        assertEquals(true, speechStarted)
        assertEquals(true, engine.callCount >= 8)
    }

    @Test
    fun `enforces exact 600ms hangover tail before vad_pause and 45s silence for idle sleep`() {
        // Trigger speech on first two 512-sample windows, then pure silence forever
        val engine = ScriptedSileroEngine { callIdx -> if (callIdx < 2) 0.95f else 0.01f }
        val vad = SileroVadProcessor(engine = engine)
        val silentFrame = ShortArray(320)

        var started = false
        var hangoverStreamCount = 0
        var pausedEmitted = false
        var silenceAfterPause = 0
        var idleSleepEmitted = false

        var step = 0
        while (step < 2_400 && !idleSleepEmitted) {
            step += 1
            when (vad.processFrame(silentFrame)) {
                VadAction.SPEECH_STARTED -> started = true
                VadAction.STREAM_FRAME -> if (started && engine.callCount >= 2) hangoverStreamCount += 1
                VadAction.EMIT_VAD_PAUSE -> {
                    pausedEmitted = true
                    silenceAfterPause = 1
                }

                VadAction.SUPPRESS -> if (pausedEmitted) silenceAfterPause += 1
                VadAction.ENTER_IDLE_SLEEP -> {
                    silenceAfterPause += 1
                    idleSleepEmitted = true
                }
            }
        }

        assertEquals(true, started)
        assertEquals(true, pausedEmitted)
        assertEquals(true, hangoverStreamCount >= SileroVadProcessor.HANGOVER_FRAMES)
        assertEquals(true, idleSleepEmitted)
        assertEquals(SileroVadProcessor.IDLE_SLEEP_SILENCE_FRAMES, silenceAfterPause)

        vad.reset()
        assertEquals(1, engine.resetCount)
    }
}
