package com.livetranslate.mobile.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * Production ONNX Runtime Android inference engine for Silero VAD Lite v5
 * (`assets/models/silero_vad_v5.onnx`, 16 kHz mono, 512-sample window).
 */
class OnnxSileroInferenceEngine(
    modelBytes: ByteArray,
) : SileroInferenceEngine {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private val stateBuffer = FloatArray(STATE_ELEMENT_COUNT)
    private val sampleRateArray = longArrayOf(AudioCodecSpec.SAMPLE_RATE_HZ.toLong())

    init {
        val opts =
            OrtSession.SessionOptions().apply {
                setIntraOpNumThreads(1)
                setInterOpNumThreads(1)
            }
        session = env.createSession(modelBytes, opts)
    }

    override fun inferSpeechProbability(window512: FloatArray): Float {
        val inputTensor =
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(window512),
                longArrayOf(1L, SileroVadProcessor.SILERO_WINDOW_SAMPLES.toLong()),
            )
        val stateTensor =
            OnnxTensor.createTensor(
                env,
                FloatBuffer.wrap(stateBuffer),
                longArrayOf(2L, 1L, 128L),
            )
        val srTensor =
            OnnxTensor.createTensor(
                env,
                LongBuffer.wrap(sampleRateArray),
                longArrayOf(1L),
            )
        try {
            val inputs = mapOf("input" to inputTensor, "state" to stateTensor, "sr" to srTensor)
            return session.run(inputs).use { results ->
                val probTensor = results.get(0) as OnnxTensor
                val nextState = results.get(1) as OnnxTensor
                nextState.floatBuffer.get(stateBuffer, 0, STATE_ELEMENT_COUNT)
                probTensor.floatBuffer.get(0)
            }
        } finally {
            inputTensor.close()
            stateTensor.close()
            srTensor.close()
        }
    }

    override fun resetState() {
        stateBuffer.fill(0f)
    }

    override fun close() {
        session.close()
    }

    companion object {
        private const val STATE_ELEMENT_COUNT: Int = 2 * 1 * 128
    }
}

/** Lightweight RMS fallback used only when silero_vad_v5.onnx asset is absent in dev builds. */
class EnergyFallbackVadEngine : SileroInferenceEngine {
    override fun inferSpeechProbability(window512: FloatArray): Float {
        var sumSq = 0f
        for (sample in window512) {
            sumSq += sample * sample
        }
        val rms = kotlin.math.sqrt(sumSq / window512.size)
        return (rms * 10f).coerceIn(0f, 1f)
    }

    override fun resetState() = Unit

    override fun close() = Unit
}
