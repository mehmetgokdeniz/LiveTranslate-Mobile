package com.livetranslate.mobile.network

import com.livetranslate.mobile.domain.model.AppError
import com.livetranslate.mobile.domain.model.QuotaLedgerReason
import com.livetranslate.mobile.domain.model.SubscriptionTier
import com.livetranslate.mobile.domain.model.UserRole
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

sealed interface ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>

    data class Failure(val error: AppError) : ApiResult<Nothing>
}

@Serializable
data class RegisterReqDto(
    @SerialName("email") val email: String,
    @SerialName("password") val password: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class LoginReqDto(
    @SerialName("email") val email: String,
    @SerialName("password") val password: String,
)

@Serializable
data class GoogleAuthReqDto(
    @SerialName("google_id_token") val googleIdToken: String,
)

@Serializable
data class RefreshReqDto(
    @SerialName("refresh_token") val refreshToken: String,
)

@Serializable
data class UpdatePreferencesReqDto(
    @SerialName("display_name") val displayName: String? = null,
    @SerialName("cloud_sync_enabled") val cloudSyncEnabled: Boolean? = null,
)

@Serializable
data class DeleteAccountReqDto(
    @SerialName("confirm_text") val confirmText: String = "DELETE",
)

@Serializable
data class QuotaSummaryDto(
    @SerialName("remaining_seconds") val remainingSeconds: Long,
    @SerialName("cycle_allowance_seconds") val cycleAllowanceSeconds: Long,
    @SerialName("cycle_start_at") val cycleStartAt: String,
    @SerialName("cycle_end_at") val cycleEndAt: String,
)

@Serializable
data class UserProfileDto(
    @SerialName("id") val id: String,
    @SerialName("email") val email: String,
    @SerialName("display_name") val displayName: String,
    @SerialName("role") val role: UserRole,
    @SerialName("subscription_tier") val subscriptionTier: SubscriptionTier,
    @SerialName("cloud_sync_enabled") val cloudSyncEnabled: Boolean,
    @SerialName("quota") val quota: QuotaSummaryDto,
)

@Serializable
data class AuthTokensDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int,
    @SerialName("user") val user: UserProfileDto,
)

@Serializable
data class RefreshTokensDto(
    @SerialName("access_token") val accessToken: String,
    @SerialName("refresh_token") val refreshToken: String,
    @SerialName("expires_in") val expiresIn: Int,
)

@Serializable
data class QuotaLedgerEntryDto(
    @SerialName("id") val id: String,
    @SerialName("session_id") val sessionId: String? = null,
    @SerialName("delta_seconds") val deltaSeconds: Long,
    @SerialName("balance_after_seconds") val balanceAfterSeconds: Long,
    @SerialName("reason") val reason: QuotaLedgerReason,
    @SerialName("note") val note: String? = null,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class QuotaLedgerPageDto(
    @SerialName("items") val items: List<QuotaLedgerEntryDto>,
    @SerialName("next_cursor") val nextCursor: String? = null,
)

@Serializable
data class HealthDto(
    @SerialName("status") val status: String,
    @SerialName("mode") val mode: String,
    @SerialName("version") val version: String,
    @SerialName("asr_engine") val asrEngine: String,
    @SerialName("hybrid_llm_available") val hybridLlmAvailable: Boolean,
)

data class HealthProbeResult(
    val health: HealthDto,
    val rttMs: Long,
)

@Serializable
data class ApiErrorDetailDto(
    @SerialName("code") val code: String,
    @SerialName("message") val message: String,
    @SerialName("request_id") val requestId: String? = null,
)

@Serializable
data class ApiErrorEnvelopeDto(
    @SerialName("error") val error: ApiErrorDetailDto,
)

interface GatewayApi {
    suspend fun probeHealth(healthUrl: String): ApiResult<HealthProbeResult>

    suspend fun register(
        email: String,
        password: String,
        displayName: String,
    ): ApiResult<AuthTokensDto>

    suspend fun login(
        email: String,
        password: String,
    ): ApiResult<AuthTokensDto>

    suspend fun googleSignIn(googleIdToken: String): ApiResult<AuthTokensDto>

    suspend fun getMe(): ApiResult<UserProfileDto>

    suspend fun getQuotaLedger(
        limit: Int = 20,
        cursor: String? = null,
    ): ApiResult<QuotaLedgerPageDto>

    suspend fun updatePreferences(
        displayName: String? = null,
        cloudSyncEnabled: Boolean? = null,
    ): ApiResult<UserProfileDto>

    suspend fun logout(): ApiResult<Unit>

    suspend fun deleteAccount(): ApiResult<Unit>
}
