package com.livetranslate.mobile.audio

import com.livetranslate.mobile.domain.model.AppError
import java.io.Closeable

/** Audio codec constants strictly matching docs/01_PRD.md Section 5.4. */
object AudioCodecSpec {
    const val SAMPLE_RATE_HZ: Int = 16_000
    const val CHANNELS: Int = 1
    const val FRAME_DURATION_MS: Int = 20
    const val PCM_FRAME_SAMPLES: Int = 320
    const val TARGET_BITRATE_BPS: Int = 20_000
    const val MAX_OPUS_PACKET_BYTES: Int = 512
}

/** Interface for zero-allocation 20 ms Opus encoding (mockable in JVM unit tests). */
interface OpusBridge : Closeable {
    /**
     * Encodes one 320-sample (20 ms) 16 kHz mono PCM frame into pre-allocated [outputBuffer].
     * Returns positive encoded byte length, or negative native error code on failure.
     */
    fun encodeFrame(
        pcmFrame: ShortArray,
        outputBuffer: ByteArray,
    ): Int
}

class NativeOpusException(val error: AppError.CodecFailure) :
    RuntimeException("Native Opus failure code=${error.nativeCode}")

/** JNI bridge backed by liblivetranslate_opus.so (NDK C++). */
class NativeOpusBridge(
    sampleRateHz: Int = AudioCodecSpec.SAMPLE_RATE_HZ,
    channels: Int = AudioCodecSpec.CHANNELS,
    bitrateBps: Int = AudioCodecSpec.TARGET_BITRATE_BPS,
) : OpusBridge {
    private var nativeHandle: Long

    init {
        loadLibraryOnce()
        val handle = nativeCreateEncoder(sampleRateHz, channels, bitrateBps)
        if (handle == 0L) {
            throw NativeOpusException(AppError.CodecFailure(nativeCode = -100))
        }
        nativeHandle = handle
    }

    override fun encodeFrame(
        pcmFrame: ShortArray,
        outputBuffer: ByteArray,
    ): Int {
        val handle = nativeHandle
        if (handle == 0L) {
            return -1
        }
        return nativeEncodeFrame(handle, pcmFrame, outputBuffer)
    }

    override fun close() {
        val handle = nativeHandle
        if (handle != 0L) {
            nativeHandle = 0L
            nativeDestroyEncoder(handle)
        }
    }

    private external fun nativeCreateEncoder(
        sampleRate: Int,
        channels: Int,
        bitrateBps: Int,
    ): Long

    private external fun nativeEncodeFrame(
        handle: Long,
        pcmInput: ShortArray,
        opusOutput: ByteArray,
    ): Int

    private external fun nativeDestroyEncoder(handle: Long)

    companion object {
        @Volatile
        private var loaded: Boolean = false

        private fun loadLibraryOnce() {
            if (!loaded) {
                synchronized(this) {
                    if (!loaded) {
                        System.loadLibrary("livetranslate_opus")
                        loaded = true
                    }
                }
            }
        }
    }
}
