package com.livetranslate.mobile.service

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Process
import com.livetranslate.mobile.audio.AudioCodecSpec
import com.livetranslate.mobile.audio.AudioPipelineCoordinator
import com.livetranslate.mobile.audio.AudioPipelineListener
import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.audio.EnergyFallbackVadEngine
import com.livetranslate.mobile.audio.NativeOpusBridge
import com.livetranslate.mobile.audio.OnnxSileroInferenceEngine
import com.livetranslate.mobile.audio.SileroInferenceEngine
import com.livetranslate.mobile.audio.SileroVadProcessor
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.policy.DrmSilenceDetector
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** Owns the urgent-audio-priority AudioRecord -> DRM -> Silero VAD -> JNI Opus capture thread with stall recovery. */
class InternalAudioCaptureRunner(
    private val context: Context,
    projection: MediaProjection,
    stateMachine: SessionStateMachine,
    ringBuffer: AudioRingBuffer,
    listener: AudioPipelineListener,
    private val onRawPcmFrame: ((ShortArray) -> Unit)? = null,
) : Closeable {
    private val running = AtomicBoolean(false)
    private val audioRecord: AudioRecord = createAudioRecord(projection)
    private val opusBridge = NativeOpusBridge()
    private val vadProcessor = SileroVadProcessor(engine = loadSileroEngineOrFallback(context))
    private val coordinator =
        AudioPipelineCoordinator(
            drmDetector = DrmSilenceDetector(),
            vadProcessor = vadProcessor,
            opusBridge = opusBridge,
            ringBuffer = ringBuffer,
            stateMachine = stateMachine,
            listener = listener,
        )
    private var captureThread: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        val audioManager = context.getSystemService(AudioManager::class.java)
        audioRecord.startRecording()
        captureThread =
            Thread(
                {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    runCaptureLoop(audioManager)
                },
                "LiveTranslate-AudioCapture",
            ).apply { start() }
    }

    private fun runCaptureLoop(audioManager: AudioManager?) {
        val pcmFrame = ShortArray(AudioCodecSpec.PCM_FRAME_SAMPLES)
        var offset = 0
        var stalledReads = 0
        var silentMusicFrames = 0
        while (running.get()) {
            val read =
                audioRecord.read(
                    pcmFrame,
                    offset,
                    pcmFrame.size - offset,
                    AudioRecord.READ_BLOCKING,
                )
            if (read > 0) {
                stalledReads = 0
                offset += read
                if (offset >= pcmFrame.size) {
                    offset = 0
                    val active = audioManager?.isMusicActive == true
                    silentMusicFrames = processReadyFrame(pcmFrame, active, silentMusicFrames)
                }
            } else {
                stalledReads += 1
                if (stalledReads >= 25) {
                    stalledReads = 0
                    offset = 0
                    restartAudioRecordStream()
                }
            }
        }
    }

    private fun processReadyFrame(
        pcmFrame: ShortArray,
        musicActive: Boolean,
        silentMusicFrames: Int,
    ): Int {
        val nextSilent =
            if (musicActive && isAllZeroFrame(pcmFrame)) {
                val c = silentMusicFrames + 1
                if (c == 180) restartAudioRecordStream()
                c
            } else {
                0
            }
        if (onRawPcmFrame != null) {
            onRawPcmFrame.invoke(pcmFrame)
        } else {
            coordinator.onPcmFrame(pcmFrame, musicActive)
        }
        return nextSilent
    }

    private fun restartAudioRecordStream() {
        runCatching {
            audioRecord.stop()
            audioRecord.startRecording()
        }
    }

    private fun isAllZeroFrame(frame: ShortArray): Boolean {
        for (s in frame) {
            if (s != 0.toShort()) return false
        }
        return true
    }

    override fun close() {
        running.set(false)
        captureThread?.join(500)
        captureThread = null
        runCatching { audioRecord.stop() }
        audioRecord.release()
        opusBridge.close()
        vadProcessor.close()
    }

    companion object {
        private const val SILERO_MODEL_ASSET: String = "models/silero_vad_v5.onnx"

        @Suppress("MissingPermission")
        fun createAudioRecord(projection: MediaProjection): AudioRecord {
            val captureConfig =
                AudioPlaybackCaptureConfiguration.Builder(projection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_GAME)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()

            val format =
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(AudioCodecSpec.SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build()

            val minBytes =
                AudioRecord.getMinBufferSize(
                    AudioCodecSpec.SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(AudioCodecSpec.PCM_FRAME_SAMPLES * 2 * 4)

            return AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBytes)
                .setAudioPlaybackCaptureConfig(captureConfig)
                .build()
        }

        fun loadSileroEngineOrFallback(context: Context): SileroInferenceEngine =
            runCatching {
                context.assets.open(SILERO_MODEL_ASSET).use { stream ->
                    OnnxSileroInferenceEngine(stream.readBytes())
                }
            }.getOrElse { EnergyFallbackVadEngine() }
    }
}
