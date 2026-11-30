package com.livetranslate.mobile.service

import com.livetranslate.mobile.audio.PcmChunkResult
import com.livetranslate.mobile.audio.PcmWavAccumulator
import com.livetranslate.mobile.data.local.UserPrefsSnapshot
import com.livetranslate.mobile.data.repository.HistoryRepository
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import com.livetranslate.mobile.domain.fsm.SubtitleLine
import com.livetranslate.mobile.domain.model.SessionState
import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.network.FirebaseCloudClient
import com.livetranslate.mobile.network.GlossaryTermWireDto
import com.livetranslate.mobile.network.SpeechTranscriptRefiner
import com.livetranslate.mobile.network.StreamConnectionConfig
import com.livetranslate.mobile.network.StreamWebSocketClient
import com.livetranslate.mobile.network.SubtitleDiffDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

internal class BridgeRuntimeState {
    val pcmAccumulator = PcmWavAccumulator()
    val liveUttCounter = AtomicInteger(1)
    val inFlightStt = AtomicInteger(0)

    var wsClient: StreamWebSocketClient? = null
    var demoJob: Job? = null
    var activeDraftJob: Job? = null
    var sessionId: String? = null
    var sourceLang: String = "en"
    var targetLang: String = "tr"
    var firebaseDirectMode: Boolean = false
    var danglingSourcePrefix: String = ""
    var danglingTimestampMs: Long = 0L

    fun resetAll() {
        firebaseDirectMode = false
        pcmAccumulator.reset()
        inFlightStt.set(0)
        danglingSourcePrefix = ""
        danglingTimestampMs = 0L
        activeDraftJob?.cancel()
        activeDraftJob = null
        demoJob?.cancel()
        demoJob = null
        wsClient?.disconnect()
        wsClient = null
        sessionId = null
    }
}

internal object DemoSubtitleCatalog {
    val UTTERANCES: List<Pair<String, String>> =
        listOf(
            "Welcome back to the channel, today we are testing real-time video translation." to
                "Kanala tekrar hoş geldiniz, bugün gerçek zamanlı video çevirisini test ediyoruz.",
            "Notice how the floating subtitle box stays smooth, readable, and easy to drag." to
                "Kayan altyazı kutusunun ne kadar akıcı, okunaklı ve kolay sürüklenebilir olduğuna dikkat edin.",
            "You can tap the right edge control button to lock touch, show dual language, or save words." to
                "Dokunma kilidi, çift dil görünümü veya kelime kaydetmek için sağdaki düğmeye dokunun.",
            "Every finalized sentence is automatically saved to History and ready for SRT export." to
                "Kesinleşen her cümle otomatik olarak Geçmiş sekmesine kaydedilir ve SRT olarak paylaşılabilir.",
        )

    fun buildStreamConfig(
        prefs: UserPrefsSnapshot,
        apiKey: String?,
        terms: List<GlossaryTermWireDto>,
    ): StreamConnectionConfig =
        StreamConnectionConfig(
            prefs.customServerUrl,
            prefs.sourceLang,
            prefs.targetLang,
            prefs.preferredQuality,
            apiKey,
            terms,
        )

    fun launchDemoLoop(
        scope: CoroutineScope,
        stateMachine: SessionStateMachine,
        rt: BridgeRuntimeState,
        onDiff: (SubtitleDiffDto) -> Unit,
    ): Job =
        scope.launch {
            var idx = 0
            while (isActive) {
                if (stateMachine.state.value != SessionState.PAUSED_BY_USER) {
                    val uttId = rt.liveUttCounter.getAndIncrement()
                    onDiff(buildDraft(uttId, idx))
                    delay(1_100L)
                    onDiff(buildFinal(uttId, idx))
                    idx += 1
                }
                delay(2_800L)
            }
        }

    fun buildDraft(
        uttId: Int,
        idx: Int,
    ): SubtitleDiffDto {
        val (src, tr) = UTTERANCES[idx % UTTERANCES.size]
        val draftSrc = src.substringBefore(",")
        val draftTr = tr.substringBefore(",") + "…"
        return buildLiveDiff(uttId, SubtitleStatus.DRAFT, draftSrc, draftTr, "en")
    }

    fun buildFinal(
        uttId: Int,
        idx: Int,
    ): SubtitleDiffDto {
        val (src, tr) = UTTERANCES[idx % UTTERANCES.size]
        return buildLiveDiff(uttId, SubtitleStatus.FINAL, src, tr, "en")
    }

    fun buildLiveDiff(
        uttId: Int,
        status: SubtitleStatus,
        src: String,
        tr: String,
        detectedLang: String,
    ): SubtitleDiffDto =
        SubtitleDiffDto(
            uttId = uttId,
            status = status,
            src = src,
            tr = tr,
            detectedLang = detectedLang,
            polishedByLlm = true,
            serverTs = System.currentTimeMillis(),
        )

    fun buildTitle(
        src: String,
        tgt: String,
        prefix: String = "",
    ): String {
        val stamp = SimpleDateFormat("dd MMM HH:mm", Locale.forLanguageTag("tr")).format(Date())
        val base = "${src.uppercase()} -> ${tgt.uppercase()} ($stamp)"
        return if (prefix.isBlank()) base else "$prefix ($base)"
    }

    fun toSubtitleLine(diff: SubtitleDiffDto): SubtitleLine =
        SubtitleLine(diff.uttId, diff.src, diff.tr, diff.status, diff.speaker, diff.detectedLang, diff.polishedByLlm)

    suspend fun persistAndSyncFinal(
        rt: BridgeRuntimeState,
        diff: SubtitleDiffDto,
        historyRepository: HistoryRepository,
        firebaseClient: FirebaseCloudClient,
    ) {
        val sid = rt.sessionId ?: return
        historyRepository.recordFinalUtterance(sid, toSubtitleLine(diff), true)
        firebaseClient.syncUtteranceToFirestore(sid, diff.uttId, rt.sourceLang, rt.targetLang, diff.src, diff.tr)
    }

    suspend fun translateChunkAndBuildDiff(
        chunk: PcmChunkResult,
        rt: BridgeRuntimeState,
        firebaseClient: FirebaseCloudClient,
    ): SubtitleDiffDto? {
        val wavBytes = chunk.toNormalizedWavBytes()
        val rawTranscript = firebaseClient.transcribeWavRaw(wavBytes, rt.sourceLang) ?: return null
        val now = System.currentTimeMillis()
        val combinedRaw =
            if (rt.danglingSourcePrefix.isNotBlank() && now - rt.danglingTimestampMs <= 3_800L) {
                "${rt.danglingSourcePrefix} $rawTranscript".trim()
            } else {
                rawTranscript
            }
        val holdDangling =
            chunk.isFinal &&
                rt.danglingSourcePrefix.isBlank() &&
                SpeechTranscriptRefiner.isDanglingIncomplete(combinedRaw, rt.sourceLang)
        if (holdDangling) {
            rt.danglingSourcePrefix = combinedRaw
            rt.danglingTimestampMs = now
        } else if (chunk.isFinal) {
            rt.danglingSourcePrefix = ""
        }
        val refinedSource = SpeechTranscriptRefiner.refineForTranslation(combinedRaw, rt.sourceLang)
        val translated = firebaseClient.translateText(refinedSource, rt.sourceLang, rt.targetLang)
        val effectiveFinal = chunk.isFinal && !holdDangling
        val uttId = if (effectiveFinal) rt.liveUttCounter.getAndIncrement() else rt.liveUttCounter.get()
        val status = if (effectiveFinal) SubtitleStatus.FINAL else SubtitleStatus.DRAFT
        return if (translated.isBlank()) {
            null
        } else {
            buildLiveDiff(uttId, status, refinedSource, translated, rt.sourceLang)
        }
    }
}
