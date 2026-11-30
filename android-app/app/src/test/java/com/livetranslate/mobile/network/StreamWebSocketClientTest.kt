package com.livetranslate.mobile.network

import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.domain.fsm.SessionEvent
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.domain.model.TranslationQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class StreamWebSocketClientTest {
    private lateinit var server: MockWebServer
    private lateinit var okHttp: OkHttpClient
    private lateinit var scope: CoroutineScope

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
        okHttp = OkHttpClient.Builder().build()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @AfterEach
    fun tearDown() {
        scope.cancel()
        server.shutdown()
        okHttp.dispatcher.executorService.shutdown()
    }

    @Test
    fun `replays AudioRingBuffer FIFO on reconnect with resume_session_id and halts on 4002`() {
        val receivedBinariesOnReconnect = CopyOnWriteArrayList<ByteArray>()
        val firstReadyLatch = CountDownLatch(1)
        val reconnectDrainLatch = CountDownLatch(2)
        val quotaExhaustedLatch = CountDownLatch(1)
        val diffs = CopyOnWriteArrayList<SubtitleDiffDto>()

        val ready1 =
            """{"type":"session_ready","session_id":"sess-1","resume_session_id":"sess-1",""" +
                """"effective_quality":"hybrid","remaining_seconds":60,"resumed":false,""" +
                """"server_ts":1732750100000}"""
        val draft1 =
            """{"type":"subtitle_diff","utt_id":1,"status":"draft","src":"Hello",""" +
                """"tr":"Merhaba","server_ts":1732750100100}"""
        val ready2 =
            """{"type":"session_ready","session_id":"sess-1","resume_session_id":"sess-1",""" +
                """"effective_quality":"hybrid","remaining_seconds":0,"resumed":true,""" +
                """"server_ts":1732750101000}"""

        // Connection 1: sends session_ready, one draft diff, then drops abruptly (1011)
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(ready1)
                        webSocket.send(draft1)
                        webSocket.close(1011, "worker_lost")
                    }
                },
            ),
        )

        // Connection 2: expects resume_session_id=sess-1, receives 2 buffered Opus frames, then closes 4002
        server.enqueue(
            MockResponse().withWebSocketUpgrade(
                object : WebSocketListener() {
                    override fun onOpen(
                        webSocket: WebSocket,
                        response: Response,
                    ) {
                        webSocket.send(ready2)
                    }

                    override fun onMessage(
                        webSocket: WebSocket,
                        bytes: ByteString,
                    ) {
                        receivedBinariesOnReconnect.add(bytes.toByteArray())
                        reconnectDrainLatch.countDown()
                        if (receivedBinariesOnReconnect.size == 2) {
                            webSocket.close(4002, "QUOTA_EXHAUSTED")
                        }
                    }
                },
            ),
        )

        val fsm = SessionStateMachine(SessionState.IDLE)
        fsm.dispatch(SessionEvent.StartRequested)
        val ring = AudioRingBuffer(capacity = 10)
        val errors = CopyOnWriteArrayList<String>()

        val callbacks =
            object : StreamClientCallbacks {
                override fun onSessionReady(ready: SessionReadyDto) {
                    if (!ready.resumed) {
                        firstReadyLatch.countDown()
                    }
                }

                override fun onSubtitleDiff(diff: SubtitleDiffDto) {
                    diffs.add(diff)
                }

                override fun onQuotaUpdate(update: QuotaUpdateDto) = Unit

                override fun onWarning(warning: WarningDto) = Unit

                override fun onLatencyMeasured(rttMs: Long) = Unit

                override fun onStreamError(
                    code: String,
                    message: String,
                    recoverable: Boolean,
                ) {
                    errors.add(code)
                    if (code == "QUOTA_EXHAUSTED") {
                        quotaExhaustedLatch.countDown()
                    }
                }
            }

        val client =
            StreamWebSocketClient(
                okHttpClient = okHttp,
                stateMachine = fsm,
                ringBuffer = ring,
                scope = scope,
                callbacks = callbacks,
                backoffPolicy = ReconnectBackoffPolicy(baseDelayMs = 40L, maxDelayMs = 80L, jitterProvider = { 0L }),
            )

        // Pre-buffer 2 frames while offline/reconnecting
        ring.push(byteArrayOf(0x01, 0x0A), 2)
        ring.push(byteArrayOf(0x02, 0x0B), 2)

        val wsUrl = server.url("/v1/stream").toString().replaceFirst("http://", "ws://")
        client.connect(
            StreamConnectionConfig(
                streamUrl = wsUrl,
                sourceLang = "auto",
                targetLang = "tr",
                quality = TranslationQuality.HYBRID,
                bearerToken = "test-jwt",
            ),
        )

        assertTrue(firstReadyLatch.await(5, TimeUnit.SECONDS))
        // Buffer 2 more frames while reconnect happens
        ring.push(byteArrayOf(0x11, 0x22), 2)
        ring.push(byteArrayOf(0x33, 0x44), 2)

        assertTrue(reconnectDrainLatch.await(5, TimeUnit.SECONDS))
        assertTrue(quotaExhaustedLatch.await(5, TimeUnit.SECONDS))

        val req1 = server.takeRequest(2, TimeUnit.SECONDS)
        val req2 = server.takeRequest(2, TimeUnit.SECONDS)
        assertTrue(req1?.path?.contains("mode=diff") == true)
        assertTrue(req2?.path?.contains("resume_session_id=sess-1") == true)
        assertEquals(SessionState.QUOTA_EXHAUSTED, fsm.state.value)
        assertTrue(errors.contains("QUOTA_EXHAUSTED"))
        assertEquals(SubtitleStatus.DRAFT, diffs.first().status)
        // Confirm NO 3rd reconnect attempt was issued after 4002
        assertEquals(2, server.requestCount)
    }
}
