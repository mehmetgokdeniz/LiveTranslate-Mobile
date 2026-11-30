package com.livetranslate.mobile.audio

/**
 * Silero VAD v5 adapter bridging 20 ms (320-sample) Opus PCM frames to 32 ms (512-sample)
 * ONNX windows with zero steady-state heap allocations (ADR-0001 & docs/01_PRD.md Sec. 5.4).
 *
 * Enforces:
 * - 200 ms pre-speech lookback ring (10 frames)
 * - 600 ms hang-over tail (30 frames) before emitting [VadAction.EMIT_VAD_PAUSE]
 * - 45 s continuous silence (2,250 frames) before emitting [VadAction.ENTER_IDLE_SLEEP]
 */
class SileroVadProcessor(
    private val engine: SileroInferenceEngine,
    private val speechThreshold: Float = DEFAULT_SPEECH_THRESHOLD,
    private val lookbackCapacity: Int = LOOKBACK_FRAMES,
    private val hangoverLimit: Int = HANGOVER_FRAMES,
    private val idleSleepLimit: Int = IDLE_SLEEP_SILENCE_FRAMES,
) : VadProcessor {
    private val sampleAccum = FloatArray(SILERO_WINDOW_SAMPLES + AudioCodecSpec.PCM_FRAME_SAMPLES)
    private var accumCount: Int = 0
    private val window512 = FloatArray(SILERO_WINDOW_SAMPLES)

    private val lookbackSlots = Array(lookbackCapacity) { ShortArray(AudioCodecSpec.PCM_FRAME_SAMPLES) }
    private var lookbackHead: Int = 0
    private var lookbackTail: Int = 0
    private var lookbackCount: Int = 0

    private var lastSpeechProb: Float = 0f
    private var inSpeech: Boolean = false
    private var hangoverRemaining: Int = 0
    private var consecutiveSilentFrames: Int = 0
    private var idleSleepEmitted: Boolean = false

    override fun processFrame(pcm320: ShortArray): VadAction {
        require(pcm320.size >= AudioCodecSpec.PCM_FRAME_SAMPLES) {
            "Expected >= ${AudioCodecSpec.PCM_FRAME_SAMPLES} PCM samples"
        }

        val frameDetectedSpeech = runSileroWindows(pcm320)
        return when {
            frameDetectedSpeech -> handleActiveSpeech()
            inSpeech -> handleHangoverOrPause(pcm320)
            else -> handleIdleSilence(pcm320)
        }
    }

    override fun drainLookbackFrames(onFrame: (ShortArray) -> Unit) {
        repeat(lookbackCount) {
            onFrame(lookbackSlots[lookbackHead])
            lookbackHead = (lookbackHead + 1) % lookbackCapacity
        }
        lookbackHead = 0
        lookbackTail = 0
        lookbackCount = 0
    }

    override fun reset() {
        accumCount = 0
        lookbackHead = 0
        lookbackTail = 0
        lookbackCount = 0
        lastSpeechProb = 0f
        inSpeech = false
        hangoverRemaining = 0
        consecutiveSilentFrames = 0
        idleSleepEmitted = false
        engine.resetState()
    }

    override fun close() {
        engine.close()
    }

    private fun runSileroWindows(pcm320: ShortArray): Boolean {
        appendNormalizedSamples(pcm320)
        var detected = lastSpeechProb >= speechThreshold
        while (accumCount >= SILERO_WINDOW_SAMPLES) {
            sampleAccum.copyInto(window512, 0, 0, SILERO_WINDOW_SAMPLES)
            val prob = engine.inferSpeechProbability(window512)
            lastSpeechProb = prob
            if (prob >= speechThreshold) {
                detected = true
            }
            val remaining = accumCount - SILERO_WINDOW_SAMPLES
            if (remaining > 0) {
                sampleAccum.copyInto(sampleAccum, 0, SILERO_WINDOW_SAMPLES, accumCount)
            }
            accumCount = remaining
        }
        return detected
    }

    private fun handleActiveSpeech(): VadAction {
        consecutiveSilentFrames = 0
        idleSleepEmitted = false
        hangoverRemaining = hangoverLimit
        return if (!inSpeech) {
            inSpeech = true
            VadAction.SPEECH_STARTED
        } else {
            VadAction.STREAM_FRAME
        }
    }

    private fun handleHangoverOrPause(pcm320: ShortArray): VadAction =
        if (hangoverRemaining > 0) {
            hangoverRemaining -= 1
            VadAction.STREAM_FRAME
        } else {
            inSpeech = false
            consecutiveSilentFrames = 1
            storeLookback(pcm320)
            VadAction.EMIT_VAD_PAUSE
        }

    private fun handleIdleSilence(pcm320: ShortArray): VadAction {
        storeLookback(pcm320)
        consecutiveSilentFrames += 1
        return if (!idleSleepEmitted && consecutiveSilentFrames >= idleSleepLimit) {
            idleSleepEmitted = true
            VadAction.ENTER_IDLE_SLEEP
        } else {
            VadAction.SUPPRESS
        }
    }

    private fun appendNormalizedSamples(pcm320: ShortArray) {
        for (i in 0 until AudioCodecSpec.PCM_FRAME_SAMPLES) {
            sampleAccum[accumCount + i] = pcm320[i] / PCM16_NORM_DIVISOR
        }
        accumCount += AudioCodecSpec.PCM_FRAME_SAMPLES
    }

    private fun storeLookback(pcm320: ShortArray) {
        if (lookbackCapacity <= 0) return
        pcm320.copyInto(
            destination = lookbackSlots[lookbackTail],
            destinationOffset = 0,
            startIndex = 0,
            endIndex = AudioCodecSpec.PCM_FRAME_SAMPLES,
        )
        if (lookbackCount == lookbackCapacity) {
            lookbackHead = (lookbackHead + 1) % lookbackCapacity
        } else {
            lookbackCount += 1
        }
        lookbackTail = (lookbackTail + 1) % lookbackCapacity
    }

    companion object {
        const val SILERO_WINDOW_SAMPLES: Int = 512
        const val DEFAULT_SPEECH_THRESHOLD: Float = 0.5f
        const val LOOKBACK_FRAMES: Int = 10
        const val HANGOVER_FRAMES: Int = 30
        const val IDLE_SLEEP_SILENCE_FRAMES: Int = 2_250
        private const val PCM16_NORM_DIVISOR: Float = 32_768.0f
    }
}
