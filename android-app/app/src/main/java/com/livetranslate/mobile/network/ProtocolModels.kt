package com.livetranslate.mobile.network

import com.livetranslate.mobile.domain.model.SubtitleStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Strict kotlinx.serialization wire DTOs matching docs/02_TRD_TECHNICAL_SPEC.md Section 3.5. */
@Serializable
data class GlossaryTermWireDto(
    @SerialName("source_term") val sourceTerm: String,
    @SerialName("target_term") val targetTerm: String,
)

@Serializable
data class SessionConfigDto(
    @SerialName("type") val type: String = "session_config",
    @SerialName("glossary_terms") val glossaryTerms: List<GlossaryTermWireDto> = emptyList(),
)

@Serializable
data class VadPauseDto(
    @SerialName("type") val type: String = "vad_pause",
    @SerialName("client_ts") val clientTs: Long,
)

@Serializable
data class PingDto(
    @SerialName("type") val type: String = "ping",
    @SerialName("client_ts") val clientTs: Long,
)

sealed interface ServerWsMessage

@Serializable
data class SessionReadyDto(
    @SerialName("type") val type: String = "session_ready",
    @SerialName("session_id") val sessionId: String,
    @SerialName("resume_session_id") val resumeSessionId: String,
    @SerialName("effective_quality") val effectiveQuality: String,
    @SerialName("remaining_seconds") val remainingSeconds: Long? = null,
    @SerialName("resumed") val resumed: Boolean,
    @SerialName("server_ts") val serverTs: Long,
) : ServerWsMessage

@Serializable
data class SubtitleDiffDto(
    @SerialName("type") val type: String = "subtitle_diff",
    @SerialName("utt_id") val uttId: Int,
    @SerialName("status") val status: SubtitleStatus,
    @SerialName("src") val src: String,
    @SerialName("tr") val tr: String,
    @SerialName("speaker") val speaker: String? = null,
    @SerialName("detected_lang") val detectedLang: String? = null,
    @SerialName("polished_by_llm") val polishedByLlm: Boolean = false,
    @SerialName("server_ts") val serverTs: Long,
) : ServerWsMessage

@Serializable
data class QuotaUpdateDto(
    @SerialName("type") val type: String = "quota_update",
    @SerialName("remaining_seconds") val remainingSeconds: Long,
    @SerialName("session_debited_seconds") val sessionDebitedSeconds: Long,
    @SerialName("server_ts") val serverTs: Long,
) : ServerWsMessage

@Serializable
data class WarningDto(
    @SerialName("type") val type: String = "warning",
    @SerialName("code") val code: String,
    @SerialName("message") val message: String,
) : ServerWsMessage

@Serializable
data class WsErrorDto(
    @SerialName("type") val type: String = "error",
    @SerialName("code") val code: String,
    @SerialName("message") val message: String,
    @SerialName("recoverable") val recoverable: Boolean,
    @SerialName("server_ts") val serverTs: Long,
) : ServerWsMessage

@Serializable
data class PongDto(
    @SerialName("type") val type: String = "pong",
    @SerialName("client_ts") val clientTs: Long,
    @SerialName("server_ts") val serverTs: Long,
) : ServerWsMessage

object ProtocolJson {
    val strict: Json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = false
            explicitNulls = false
        }

    fun parseServerMessage(rawJson: String): ServerWsMessage? {
        val root = runCatching { strict.parseToJsonElement(rawJson).jsonObject }.getOrNull()
        val msgType = root?.get("type")?.jsonPrimitive?.content ?: return null
        return runCatching {
            when (msgType) {
                "session_ready" -> strict.decodeFromString<SessionReadyDto>(rawJson)
                "subtitle_diff" -> strict.decodeFromString<SubtitleDiffDto>(rawJson)
                "quota_update" -> strict.decodeFromString<QuotaUpdateDto>(rawJson)
                "warning" -> strict.decodeFromString<WarningDto>(rawJson)
                "error" -> strict.decodeFromString<WsErrorDto>(rawJson)
                "pong" -> strict.decodeFromString<PongDto>(rawJson)
                else -> null
            }
        }.getOrNull()
    }
}
