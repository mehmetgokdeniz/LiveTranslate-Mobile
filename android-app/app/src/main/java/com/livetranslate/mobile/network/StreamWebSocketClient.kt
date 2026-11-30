package com.livetranslate.mobile.network

import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString.Companion.toByteString

/** Resilient OkHttp TLS 1.3 WSS client with 3 s Ring Buffer FIFO replay & 4002 halt. */
class StreamWebSocketClient(
    private val okHttpClient: OkHttpClient,
    private val stateMachine: SessionStateMachine,
    private val ringBuffer: AudioRingBuffer,
    private val scope: CoroutineScope,
    private val callbacks: StreamClientCallbacks,
    private val backoffPolicy: ReconnectBackoffPolicy = ReconnectBackoffPolicy(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    @Volatile private var activeConfig: StreamConnectionConfig? = null

    @Volatile private var activeSocket: WebSocket? = null

    @Volatile private var resumeSessionId: String? = null

    @Volatile private var intentionallyClosed: Boolean = false

    private var retryAttempt: Int = 0
    private var reconnectJob: Job? = null

    fun connect(config: StreamConnectionConfig) {
        intentionallyClosed = false
        retryAttempt = 0
        resumeSessionId = null
        activeConfig = config
        reconnectJob?.cancel()
        openSocket(config, resumeId = null)
    }

    fun sendOpusFrame(
        buffer: ByteArray,
        length: Int,
    ): Boolean {
        val socket = activeSocket
        if (socket == null || stateMachine.state.value != SessionState.STREAMING) {
            ringBuffer.push(buffer, length)
            return false
        }
        return socket.send(buffer.toByteString(0, length))
    }

    fun sendVadPause() {
        activeSocket?.send(ProtocolJson.strict.encodeToString(VadPauseDto(clientTs = nowMs())))
    }

    fun sendPing() {
        activeSocket?.send(ProtocolJson.strict.encodeToString(PingDto(clientTs = nowMs())))
    }

    fun closeForIdleSleep() = closeSocket("idle_sleep", clearResume = false)

    fun wakeFromIdleSleep() {
        val cfg = activeConfig ?: return
        intentionallyClosed = false
        retryAttempt = 0
        openSocket(cfg, resumeId = resumeSessionId)
    }

    fun disconnect() {
        closeSocket("user_stop", clearResume = true)
        ringBuffer.clear()
    }

    private fun closeSocket(
        reason: String,
        clearResume: Boolean,
    ) {
        intentionallyClosed = true
        reconnectJob?.cancel()
        activeSocket?.close(WsCloseCodes.NORMAL, reason)
        activeSocket = null
        if (clearResume) resumeSessionId = null
    }

    private fun openSocket(
        config: StreamConnectionConfig,
        resumeId: String?,
    ) {
        activeSocket = okHttpClient.newWebSocket(StreamUrlBuilder.buildRequest(config, resumeId), SocketListener())
    }

    private fun handleServerText(
        rawText: String,
        socket: WebSocket,
    ) {
        when (val msg = ProtocolJson.parseServerMessage(rawText)) {
            is SessionReadyDto -> onSessionReady(msg, socket)
            is SubtitleDiffDto -> callbacks.onSubtitleDiff(msg)
            is QuotaUpdateDto -> callbacks.onQuotaUpdate(msg)
            is WarningDto -> callbacks.onWarning(msg)
            is PongDto -> callbacks.onLatencyMeasured((nowMs() - msg.clientTs).coerceAtLeast(0L))
            is WsErrorDto -> callbacks.onStreamError(msg.code, msg.message, msg.recoverable)
            null -> Unit
        }
    }

    private fun onSessionReady(
        ready: SessionReadyDto,
        socket: WebSocket,
    ) {
        resumeSessionId = ready.resumeSessionId
        retryAttempt = 0
        val isReconnect = stateMachine.state.value == SessionState.RECONNECTING
        stateMachine.dispatch(if (isReconnect) SessionEvent.ReconnectSucceeded else SessionEvent.SessionReady)
        val terms = activeConfig?.glossaryTerms.orEmpty()
        if (terms.isNotEmpty()) {
            socket.send(ProtocolJson.strict.encodeToString(SessionConfigDto(glossaryTerms = terms)))
        }
        ringBuffer.drainAll().forEach { socket.send(it.toByteString()) }
        callbacks.onSessionReady(ready)
    }

    private fun handleDisconnect(
        closeCode: Int?,
        reason: String,
    ) {
        activeSocket = null
        if (intentionallyClosed) return
        when (WsCloseCodes.classify(closeCode)) {
            WsDisconnectAction.QUOTA_EXHAUSTED -> {
                stateMachine.dispatch(SessionEvent.QuotaExhausted)
                callbacks.onStreamError("QUOTA_EXHAUSTED", reason, recoverable = false)
            }

            WsDisconnectAction.FATAL -> {
                stateMachine.dispatch(SessionEvent.FatalError)
                callbacks.onStreamError(reason.ifBlank { "STREAM_ERROR" }, reason, recoverable = false)
            }

            WsDisconnectAction.FRESH_RECONNECT -> {
                resumeSessionId = null
                scheduleReconnect(immediateFresh = true)
            }

            WsDisconnectAction.BACKOFF_RECONNECT -> scheduleReconnect(immediateFresh = false)
        }
    }

    private fun scheduleReconnect(immediateFresh: Boolean) {
        val cfg = activeConfig ?: return
        if (stateMachine.state.value == SessionState.STREAMING) {
            stateMachine.dispatch(SessionEvent.NetworkDropped)
        }
        if (!backoffPolicy.canRetry(retryAttempt)) {
            stateMachine.dispatch(SessionEvent.ReconnectExhausted)
            callbacks.onStreamError("NETWORK_LOST", "Reconnect attempts exhausted.", recoverable = false)
            return
        }
        val waitMs = if (immediateFresh) 0L else backoffPolicy.nextDelayMs(retryAttempt)
        retryAttempt += 1
        reconnectJob?.cancel()
        reconnectJob =
            scope.launch {
                if (waitMs > 0L) delay(waitMs)
                if (!intentionallyClosed) openSocket(cfg, resumeId = resumeSessionId)
            }
    }

    private inner class SocketListener : WebSocketListener() {
        override fun onMessage(
            webSocket: WebSocket,
            text: String,
        ) = handleServerText(text, webSocket)

        override fun onClosing(
            webSocket: WebSocket,
            code: Int,
            reason: String,
        ) {
            webSocket.close(WsCloseCodes.NORMAL, null)
            handleDisconnect(code, reason)
        }

        override fun onFailure(
            webSocket: WebSocket,
            t: Throwable,
            response: Response?,
        ) = handleDisconnect(closeCode = null, reason = t.message.orEmpty())
    }
}
