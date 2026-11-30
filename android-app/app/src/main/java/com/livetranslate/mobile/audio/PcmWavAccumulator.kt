package com.livetranslate.mobile.audio

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Raw PCM frame batch emitted in <0.05ms on the audio thread; WAV normalization runs on Dispatchers.IO. */
class PcmChunkResult(
    private val rawFrames: List<ShortArray>,
    val isFinal: Boolean,
) {
    fun toNormalizedWavBytes(): ByteArray = PcmWavAccumulator.framesToNormalizedWav(rawFrames)
}

/**
 * Zero-backlog rolling 16 kHz mono PCM speech accumulator for internal MediaProjection audio:
 * - Audio thread only appends 320-short frames (<0.02 ms/frame); heavy WAV normalization runs on IO thread.
 * - Tracks an adaptive background noise floor so 180 ms pauses are detected even over background music.
 * - Emits live DRAFT at 0.60s (30 frames) and 1.16s (58 frames), and FINAL at 180 ms pause or 1.2s..1.9s dip.
 */
class PcmWavAccumulator(
    private val firstDraftFrames: Int = 30,
    private val secondDraftFrames: Int = 58,
    private val minDipFinalFrames: Int = 58,
    private val maxSpeechFrames: Int = 96,
    private val minSpeechFrames: Int = 14,
    private val silenceFlushFrames: Int = 9,
    private val overlapFrames: Int = 12,
    private val lookbackCapacity: Int = 8,
    private val baseRmsThreshold: Double = 22.0,
) {
    private val lookbackRing = ArrayDeque<ShortArray>(lookbackCapacity + 2)
    private val frames = ArrayDeque<ShortArray>(maxSpeechFrames + 20)
    private var speechFrames = 0
    private var trailingSilenceFrames = 0
    private var dipFrames = 0
    private var peakRms = 0.0
    private var noiseFloorRms = baseRmsThreshold

    @Synchronized
    fun onPcmFrame(pcm320: ShortArray): PcmChunkResult? {
        var result: PcmChunkResult? = null
        val rms = computeRms(pcm320)
        updateNoiseFloor(rms)
        val activeThreshold = max(baseRmsThreshold, min(360.0, noiseFloorRms * 1.65))

        if (rms >= activeThreshold) {
            if (speechFrames == 0) {
                while (lookbackRing.isNotEmpty()) frames.addLast(lookbackRing.removeFirst())
            }
            frames.addLast(pcm320.copyOf())
            speechFrames += 1
            trailingSilenceFrames = 0
            peakRms = max(peakRms * 0.982, rms)
            dipFrames = if (rms < max(activeThreshold * 1.15, peakRms * 0.34)) dipFrames + 1 else 0
            result = evaluateActiveSpeechTrigger()
        } else if (speechFrames > 0) {
            frames.addLast(pcm320.copyOf())
            trailingSilenceFrames += 1
            if (trailingSilenceFrames >= silenceFlushFrames && speechFrames >= minSpeechFrames) {
                val raw = snapshotFrames(clearAll = true, keepOverlap = false)
                result = PcmChunkResult(rawFrames = raw, isFinal = true)
            } else if (trailingSilenceFrames >= silenceFlushFrames * 3) {
                reset()
            }
        } else {
            if (lookbackRing.size >= lookbackCapacity) lookbackRing.removeFirst()
            lookbackRing.addLast(pcm320.copyOf())
        }
        return result
    }

    private fun updateNoiseFloor(rms: Double) {
        if (rms <= 2.0) return
        noiseFloorRms =
            if (rms < noiseFloorRms) {
                noiseFloorRms * 0.90 + rms * 0.10
            } else {
                min(320.0, noiseFloorRms * 0.997 + rms * 0.003)
            }
    }

    private fun evaluateActiveSpeechTrigger(): PcmChunkResult? =
        if (speechFrames == firstDraftFrames || speechFrames == secondDraftFrames) {
            PcmChunkResult(rawFrames = snapshotFrames(clearAll = false, keepOverlap = false), isFinal = false)
        } else if ((speechFrames >= minDipFinalFrames && dipFrames >= 5) || speechFrames >= maxSpeechFrames) {
            val keepOverlap = dipFrames < 5
            val raw = snapshotFrames(clearAll = !keepOverlap, keepOverlap = keepOverlap)
            PcmChunkResult(rawFrames = raw, isFinal = true)
        } else {
            null
        }

    @Synchronized
    fun isCollectingSpeech(): Boolean = speechFrames == 2

    @Synchronized
    fun flush(): PcmChunkResult? =
        if (speechFrames >= minSpeechFrames) {
            PcmChunkResult(rawFrames = snapshotFrames(clearAll = true, keepOverlap = false), isFinal = true)
        } else {
            reset()
            null
        }

    @Synchronized
    fun reset() {
        frames.clear()
        lookbackRing.clear()
        speechFrames = 0
        trailingSilenceFrames = 0
        dipFrames = 0
        peakRms = 0.0
    }

    private fun snapshotFrames(
        clearAll: Boolean,
        keepOverlap: Boolean,
    ): List<ShortArray> {
        val copy = frames.toList()
        if (clearAll) {
            reset()
        } else if (keepOverlap) {
            while (frames.size > overlapFrames) frames.removeFirst()
            speechFrames = frames.size
            trailingSilenceFrames = 0
            dipFrames = 0
            peakRms *= 0.55
        }
        return copy
    }

    private fun computeRms(pcm320: ShortArray): Double {
        if (pcm320.isEmpty()) return 0.0
        var sumSq = 0.0
        for (s in pcm320) sumSq += s.toDouble() * s.toDouble()
        return sqrt(sumSq / pcm320.size)
    }

    companion object {
        private const val FADE_SAMPLES: Int = 160
        private const val EOS_SILENCE_BYTES: Int = 2_800 * 2

        fun framesToNormalizedWav(rawFrames: List<ShortArray>): ByteArray {
            var totalSamples = 0
            var maxPeak = 1
            for (frame in rawFrames) {
                totalSamples += frame.size
                for (s in frame) maxPeak = max(maxPeak, abs(s.toInt()))
            }
            val gain = if (maxPeak >= 16_000) 1.0 else min(22.0, 22_000.0 / maxPeak.toDouble())
            val paddedPcm = ByteArray(totalSamples * 2 + EOS_SILENCE_BYTES)
            var sampleIdx = 0
            var byteIdx = 0
            for (frame in rawFrames) {
                for (s in frame) {
                    val rem = totalSamples - sampleIdx
                    val fade = if (rem < FADE_SAMPLES) rem.toDouble() / FADE_SAMPLES.toDouble() else 1.0
                    val boosted = (s.toInt() * gain * fade).toInt().coerceIn(-32_767, 32_767)
                    paddedPcm[byteIdx] = (boosted and 0xFF).toByte()
                    paddedPcm[byteIdx + 1] = ((boosted shr 8) and 0xFF).toByte()
                    sampleIdx += 1
                    byteIdx += 2
                }
            }
            return wrapPcm16MonoAsWav(paddedPcm, AudioCodecSpec.SAMPLE_RATE_HZ)
        }

        fun wrapPcm16MonoAsWav(
            pcmBytes: ByteArray,
            sampleRate: Int,
        ): ByteArray {
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            header.put("RIFF".toByteArray(Charsets.US_ASCII))
            header.putInt(pcmBytes.size + 36)
            header.put("WAVE".toByteArray(Charsets.US_ASCII))
            header.put("fmt ".toByteArray(Charsets.US_ASCII))
            header.putInt(16)
            header.putShort(1)
            header.putShort(1)
            header.putInt(sampleRate)
            header.putInt(sampleRate * 2)
            header.putShort(2)
            header.putShort(16)
            header.put("data".toByteArray(Charsets.US_ASCII))
            header.putInt(pcmBytes.size)
            val out = ByteArray(44 + pcmBytes.size)
            System.arraycopy(header.array(), 0, out, 0, 44)
            System.arraycopy(pcmBytes, 0, out, 44, pcmBytes.size)
            return out
        }
    }
}
