package com.livetranslate.mobile.network

import com.livetranslate.mobile.domain.model.TranslationQuality
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

data class StreamConnectionConfig(
    val streamUrl: String,
    val sourceLang: String,
    val targetLang: String,
    val quality: TranslationQuality,
    val bearerToken: String? = null,
    val glossaryTerms: List<GlossaryTermWireDto> = emptyList(),
)

interface StreamClientCallbacks {
    fun onSessionReady(ready: SessionReadyDto)

    fun onSubtitleDiff(diff: SubtitleDiffDto)

    fun onQuotaUpdate(update: QuotaUpdateDto)

    fun onWarning(warning: WarningDto)

    fun onLatencyMeasured(rttMs: Long)

    fun onStreamError(
        code: String,
        message: String,
        recoverable: Boolean,
    )
}

object StreamUrlBuilder {
    fun build(
        config: StreamConnectionConfig,
        resumeId: String?,
    ): String {
        val httpBase =
            config.streamUrl
                .replaceFirst("wss://", "https://")
                .replaceFirst("ws://", "http://")
        val builder = httpBase.toHttpUrlOrNull()?.newBuilder() ?: return config.streamUrl
        builder
            .setQueryParameter("source_lang", config.sourceLang)
            .setQueryParameter("target_lang", config.targetLang)
            .setQueryParameter("mode", "diff")
            .setQueryParameter("codec", "opus")
            .setQueryParameter("quality", config.quality.name.lowercase())
        if (!resumeId.isNullOrBlank()) {
            builder.setQueryParameter("resume_session_id", resumeId)
        }
        val built = builder.build().toString()
        return if (config.streamUrl.startsWith("wss://")) {
            built.replaceFirst("https://", "wss://")
        } else {
            built.replaceFirst("http://", "ws://")
        }
    }

    fun buildRequest(
        config: StreamConnectionConfig,
        resumeId: String?,
    ): okhttp3.Request {
        val builder = okhttp3.Request.Builder().url(build(config, resumeId))
        if (!config.bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer ${config.bearerToken}")
        }
        return builder.build()
    }
}

object WsCloseCodes {
    const val NORMAL: Int = 1000
    const val INVALID_PARAMS: Int = 4000
    const val UNAUTHORIZED: Int = 4001
    const val QUOTA_EXHAUSTED: Int = 4002
    const val CONCURRENT_LIMIT: Int = 4009
    const val RESUME_EXPIRED: Int = 4010

    fun classify(code: Int?): WsDisconnectAction =
        when (code) {
            QUOTA_EXHAUSTED -> WsDisconnectAction.QUOTA_EXHAUSTED
            INVALID_PARAMS, UNAUTHORIZED, CONCURRENT_LIMIT -> WsDisconnectAction.FATAL
            RESUME_EXPIRED -> WsDisconnectAction.FRESH_RECONNECT
            else -> WsDisconnectAction.BACKOFF_RECONNECT
        }
}

enum class WsDisconnectAction {
    QUOTA_EXHAUSTED,
    FATAL,
    FRESH_RECONNECT,
    BACKOFF_RECONNECT,
}
