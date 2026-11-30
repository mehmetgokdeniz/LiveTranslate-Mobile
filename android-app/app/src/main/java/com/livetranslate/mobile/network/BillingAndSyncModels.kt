package com.livetranslate.mobile.network

import com.livetranslate.mobile.domain.model.SubscriptionTier
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class GoogleVerifyPurchaseReqDto(
    @SerialName("product_id") val productId: String,
    @SerialName("purchase_token") val purchaseToken: String,
    @SerialName("package_name") val packageName: String = "com.livetranslate.mobile",
)

@Serializable
data class GoogleVerifyPurchaseResDto(
    @SerialName("subscription_tier") val subscriptionTier: SubscriptionTier,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("remaining_seconds") val remainingSeconds: Long,
    @SerialName("upgrade_bonus_seconds") val upgradeBonusSeconds: Long,
)

@Serializable
data class HistoryUtteranceSyncWireDto(
    @SerialName("id") val id: String,
    @SerialName("utt_id") val uttId: Int,
    @SerialName("source_text") val sourceText: String,
    @SerialName("translated_text") val translatedText: String,
    @SerialName("speaker") val speaker: String? = null,
    @SerialName("polished_by_llm") val polishedByLlm: Boolean = false,
    @SerialName("spoken_at") val spokenAt: String,
)

@Serializable
data class HistorySessionSyncWireDto(
    @SerialName("id") val id: String,
    @SerialName("title") val title: String,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    @SerialName("utterance_count") val utteranceCount: Int = 0,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("started_at") val startedAt: String,
    @SerialName("ended_at") val endedAt: String? = null,
    @SerialName("updated_at") val updatedAt: String,
    @SerialName("utterances") val utterances: List<HistoryUtteranceSyncWireDto> = emptyList(),
)

@Serializable
data class VocabularyEntrySyncWireDto(
    @SerialName("id") val id: String,
    @SerialName("term") val term: String,
    @SerialName("translation") val translation: String,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    @SerialName("context_source_sentence") val contextSourceSentence: String? = null,
    @SerialName("context_translated_sentence") val contextTranslatedSentence: String? = null,
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("created_at") val createdAt: String,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class CustomGlossarySyncWireDto(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("source_lang") val sourceLang: String,
    @SerialName("target_lang") val targetLang: String,
    @SerialName("terms") val terms: List<GlossaryTermWireDto> = emptyList(),
    @SerialName("is_deleted") val isDeleted: Boolean = false,
    @SerialName("updated_at") val updatedAt: String,
)

@Serializable
data class SyncPullReqDto(
    @SerialName("since") val since: String? = null,
    @SerialName("limit") val limit: Int = 100,
)

@Serializable
data class SyncPullResDto(
    @SerialName("server_ts") val serverTs: String,
    @SerialName("sessions") val sessions: List<HistorySessionSyncWireDto> = emptyList(),
    @SerialName("vocabulary") val vocabulary: List<VocabularyEntrySyncWireDto> = emptyList(),
    @SerialName("glossaries") val glossaries: List<CustomGlossarySyncWireDto> = emptyList(),
    @SerialName("has_more") val hasMore: Boolean = false,
)

@Serializable
data class SyncPushReqDto(
    @SerialName("sessions") val sessions: List<HistorySessionSyncWireDto> = emptyList(),
    @SerialName("vocabulary") val vocabulary: List<VocabularyEntrySyncWireDto> = emptyList(),
    @SerialName("glossaries") val glossaries: List<CustomGlossarySyncWireDto> = emptyList(),
)

@Serializable
data class ConflictWireDto(
    @SerialName("entity_type") val entityType: String,
    @SerialName("entity_id") val entityId: String,
    @SerialName("server_updated_at") val serverUpdatedAt: String,
)

@Serializable
data class SyncPushResDto(
    @SerialName("server_ts") val serverTs: String,
    @SerialName("accepted_ids") val acceptedIds: List<String> = emptyList(),
    @SerialName("conflicts") val conflicts: List<ConflictWireDto> = emptyList(),
)

interface BillingAndSyncApi {
    suspend fun verifyGooglePurchase(
        productId: String,
        purchaseToken: String,
    ): ApiResult<GoogleVerifyPurchaseResDto>

    suspend fun pullSync(
        sinceIso: String?,
        limit: Int = 100,
    ): ApiResult<SyncPullResDto>

    suspend fun pushSync(payload: SyncPushReqDto): ApiResult<SyncPushResDto>
}
