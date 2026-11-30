package com.livetranslate.mobile.service

import com.livetranslate.mobile.audio.AudioPipelineListener
import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.audio.PcmChunkResult
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.repository.HistoryRepository
import com.livetranslate.mobile.data.repository.LibraryRepository
import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.network.FirebaseCloudClient
import com.livetranslate.mobile.network.QuotaUpdateDto
import com.livetranslate.mobile.network.SessionReadyDto
import com.livetranslate.mobile.network.StreamClientCallbacks
import com.livetranslate.mobile.network.StreamWebSocketClient
import com.livetranslate.mobile.network.SubtitleDiffDto
import com.livetranslate.mobile.network.WarningDto
import com.livetranslate.mobile.ui.overlay.OverlayStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Bridges internal MediaProjection AudioCaptureService <-> Firebase Cloud / WS
 * <-> OverlayStateStore <-> Room & Cloud Firestore with rolling 0.8s DRAFT -> 1.4s FINAL streaming.
 */
@Singleton
class LiveStreamSessionBridge
    @Inject
    constructor(
        private val okHttpClient: OkHttpClient,
        private val firebaseClient: FirebaseCloudClient,
        private val stateMachine: SessionStateMachine,
        private val ringBuffer: AudioRingBuffer,
        private val overlayStore: OverlayStateStore,
        private val prefsGateway: UserPrefsGateway,
        private val historyRepository: HistoryRepository,
        private val libraryRepository: LibraryRepository,
    ) : AudioPipelineListener,
        StreamClientCallbacks {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val rt = BridgeRuntimeState()

        init {
            scope.launch { stateMachine.state.collect { overlayStore.onSessionStateChanged(it) } }
        }

        fun startSession() {
            rt.firebaseDirectMode = true
            scope.launch {
                val p = prefsGateway.prefsFlow.first()
                rt.sourceLang = p.sourceLang
                rt.targetLang = p.targetLang
                if (p.customServerUrl.isBlank()) return@launch startFirebaseSession()
                rt.firebaseDirectMode = false
                rt.demoJob?.cancel()
                val terms = libraryRepository.getActiveGlossaryWireTerms(p.activeGlossaryId)
                val title = DemoSubtitleCatalog.buildTitle(p.sourceLang, p.targetLang)
                rt.sessionId = historyRepository.startSession(title, p.sourceLang, p.targetLang, true)
                val cfg = DemoSubtitleCatalog.buildStreamConfig(p, firebaseClient.customApiKey(), terms)
                overlayStore.clearSubtitles()
                overlayStore.onSessionStateChanged(SessionState.CONNECTING)
                StreamWebSocketClient(okHttpClient, stateMachine, ringBuffer, scope, this@LiveStreamSessionBridge)
                    .also { rt.wsClient = it }
                    .connect(cfg)
            }
        }

        fun startDemoSession() {
            scope.launch {
                val p = prefsGateway.prefsFlow.first()
                rt.sourceLang = p.sourceLang
                rt.targetLang = p.targetLang
                startFirebaseSession()
                rt.demoJob = DemoSubtitleCatalog.launchDemoLoop(scope, stateMachine, rt, ::onSubtitleDiff)
            }
        }

        fun togglePauseOrDemo() {
            val current = stateMachine.state.value
            if (current == SessionState.PAUSED_BY_USER) stateMachine.dispatch(SessionEvent.UserResumed)
            if (current == SessionState.STREAMING) stateMachine.dispatch(SessionEvent.UserPaused)
        }

        fun stopSession() {
            rt.resetAll()
            stateMachine.dispatch(SessionEvent.StopRequested)
            overlayStore.clearSubtitles()
            overlayStore.onSessionStateChanged(SessionState.IDLE)
        }

        fun onCapturedPcmFrame(pcm320: ShortArray) {
            if (!rt.firebaseDirectMode || stateMachine.state.value == SessionState.PAUSED_BY_USER) return
            ensureStreamingState()
            val chunk = rt.pcmAccumulator.onPcmFrame(pcm320)
            if (rt.pcmAccumulator.isCollectingSpeech()) {
                overlayStore.setWarning(null)
            }
            if (chunk != null) dispatchChunkToFirebase(chunk)
        }

        private fun ensureStreamingState() {
            when (stateMachine.state.value) {
                SessionState.IDLE_SLEEP -> {
                    stateMachine.dispatch(SessionEvent.VadSpeechWake)
                    stateMachine.dispatch(SessionEvent.SessionReady)
                }
                SessionState.CONNECTING -> stateMachine.dispatch(SessionEvent.SessionReady)
                SessionState.DRM_BLOCKED -> stateMachine.dispatch(SessionEvent.AudioResumedFromDrm)
                else -> Unit
            }
        }

        private suspend fun startFirebaseSession() {
            rt.demoJob?.cancel()
            rt.wsClient?.disconnect()
            rt.wsClient = null
            rt.pcmAccumulator.reset()
            rt.liveUttCounter.set(1)
            rt.inFlightStt.set(0)
            rt.firebaseDirectMode = true
            val title = DemoSubtitleCatalog.buildTitle(rt.sourceLang, rt.targetLang, "Firebase Canlı")
            rt.sessionId = historyRepository.startSession(title, rt.sourceLang, rt.targetLang, true)
            overlayStore.clearSubtitles()
            stateMachine.dispatch(SessionEvent.StartRequested)
            stateMachine.dispatch(SessionEvent.SessionReady)
            overlayStore.onSessionStateChanged(SessionState.STREAMING)
            val msg = "Firebase (${firebaseClient.projectId}) İç Ses Dinleniyor — Videoyu Oynatın…"
            overlayStore.setWarning(msg)
        }

        private fun dispatchChunkToFirebase(chunk: PcmChunkResult) {
            if (rt.inFlightStt.get() >= 3) return
            rt.activeDraftJob?.cancel()
            val job =
                scope.launch {
                    rt.inFlightStt.incrementAndGet()
                    try {
                        val diff =
                            DemoSubtitleCatalog.translateChunkAndBuildDiff(chunk, rt, firebaseClient)
                                ?: return@launch
                        rt.demoJob?.cancel()
                        overlayStore.setWarning(null)
                        onSubtitleDiff(diff)
                    } finally {
                        rt.inFlightStt.decrementAndGet()
                    }
                }
            if (!chunk.isFinal) rt.activeDraftJob = job
        }

        override fun onEncodedOpusFrame(
            opusBuffer: ByteArray,
            length: Int,
        ) {
            rt.wsClient?.sendOpusFrame(opusBuffer, length)
        }

        override fun onVadPause() {
            rt.wsClient?.sendVadPause()
            if (rt.firebaseDirectMode) rt.pcmAccumulator.flush()?.let(::dispatchChunkToFirebase)
        }

        override fun onIdleSleepTriggered() = rt.wsClient?.closeForIdleSleep() ?: Unit

        override fun onCodecError(nativeCode: Int) = overlayStore.setWarning("Ses kodek uyarısı ($nativeCode)")

        override fun onQuotaUpdate(update: QuotaUpdateDto) = Unit

        override fun onWarning(warning: WarningDto) = overlayStore.setWarning(warning.message)

        override fun onLatencyMeasured(rttMs: Long) = Unit

        override fun onSessionReady(ready: SessionReadyDto) {
            overlayStore.onSessionStateChanged(SessionState.STREAMING)
            overlayStore.setWarning(null)
        }

        override fun onSubtitleDiff(diff: SubtitleDiffDto) {
            overlayStore.onSubtitleDiff(diff)
            if (diff.status == SubtitleStatus.FINAL && diff.uttId >= 1) {
                scope.launch { DemoSubtitleCatalog.persistAndSyncFinal(rt, diff, historyRepository, firebaseClient) }
            }
        }

        override fun onStreamError(
            code: String,
            message: String,
            recoverable: Boolean,
        ) {
            scope.launch { startFirebaseSession() }
        }
    }
