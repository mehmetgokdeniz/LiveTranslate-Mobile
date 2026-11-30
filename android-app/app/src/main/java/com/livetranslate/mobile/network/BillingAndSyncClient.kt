package com.livetranslate.mobile.network

import com.livetranslate.mobile.data.local.TokenStorage
import com.livetranslate.mobile.domain.model.AppError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

class BillingAndSyncClient(
    baseUrl: String,
    private val httpClient: OkHttpClient,
    private val tokenStorage: TokenStorage,
) : BillingAndSyncApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    override suspend fun verifyGooglePurchase(
        productId: String,
        purchaseToken: String,
    ): ApiResult<GoogleVerifyPurchaseResDto> =
        postAuthed("/api/v1/billing/google/verify", GoogleVerifyPurchaseReqDto(productId, purchaseToken))

    override suspend fun pullSync(
        sinceIso: String?,
        limit: Int,
    ): ApiResult<SyncPullResDto> = postAuthed("/api/v1/sync/pull", SyncPullReqDto(sinceIso, limit))

    override suspend fun pushSync(payload: SyncPushReqDto): ApiResult<SyncPushResDto> =
        postAuthed("/api/v1/sync/push", payload)

    private suspend inline fun <reified Req, reified Res> postAuthed(
        path: String,
        payload: Req,
    ): ApiResult<Res> =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(payload).toRequestBody(jsonMedia)
            val builder = Request.Builder().url("$normalizedBase$path").post(body)
            tokenStorage.getAccessToken()?.let { builder.header("Authorization", "Bearer $it") }
            try {
                httpClient.newCall(builder.build()).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.isSuccessful) {
                        ApiResult.Success(json.decodeFromString<Res>(raw))
                    } else {
                        val parsed = runCatching { json.decodeFromString<ApiErrorEnvelopeDto>(raw).error }.getOrNull()
                        val code = parsed?.code ?: "HTTP_${resp.code}"
                        val msg = parsed?.message ?: "Request failed (${resp.code})."
                        ApiResult.Failure(AppError.ServerError(code, msg, recoverable = resp.code >= 500))
                    }
                }
            } catch (_: IOException) {
                ApiResult.Failure(AppError.NetworkUnavailable)
            } catch (_: IllegalArgumentException) {
                ApiResult.Failure(AppError.ServerError("PARSE_ERROR", "Invalid server response.", false))
            }
        }
}
