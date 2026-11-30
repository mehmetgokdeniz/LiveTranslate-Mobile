package com.livetranslate.mobile.audio

import java.io.Closeable

/** Output decision emitted by [VadProcessor] for every incoming 20 ms (320-sample) PCM frame. */
enum class VadAction {
    /** Silence active; transmit zero audio bytes. */
    SUPPRESS,

    /** Speech onset detected; flush pre-speech 200 ms lookback frames before current frame. */
    SPEECH_STARTED,

    /** Active speech or 600 ms hang-over tail; encode and stream current frame. */
    STREAM_FRAME,

    /** 600 ms hang-over finished; emit JSON vad_pause and stop binary frames. */
    EMIT_VAD_PAUSE,

    /** 45 s (2,250 frames) continuous silence; release remote GPU WS (IDLE_SLEEP). */
    ENTER_IDLE_SLEEP,
}

/** Low-level neural speech probability engine operating on Silero VAD v5 512-sample windows. */
interface SileroInferenceEngine : Closeable {
    /** Returns speech probability in [0.0f, 1.0f] for a normalized 512-sample (32 ms) window. */
    fun inferSpeechProbability(window512: FloatArray): Float

    fun resetState()
}

/** Modular on-device VAD contract allowing Silero ONNX or WebRTC implementations. */
interface VadProcessor : Closeable {
    /** Processes one 20 ms (320-sample) 16 kHz mono PCM frame with zero steady-state allocations. */
    fun processFrame(pcm320: ShortArray): VadAction

    /**
     * Copies pre-speech lookback frames (up to 10 frames = 200 ms) into [onFrame] in FIFO order.
     * Call immediately when [processFrame] returns [VadAction.SPEECH_STARTED].
     */
    fun drainLookbackFrames(onFrame: (ShortArray) -> Unit)

    fun reset()
}
