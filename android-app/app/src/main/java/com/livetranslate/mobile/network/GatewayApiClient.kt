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

class GatewayApiClient(
    private val baseUrl: String,
    private val httpClient: OkHttpClient,
    private val tokenStorage: TokenStorage,
) : GatewayApi {
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val normalizedBase = baseUrl.trimEnd('/')

    override suspend fun probeHealth(healthUrl: String): ApiResult<HealthProbeResult> =
        withContext(Dispatchers.IO) {
            val start = System.currentTimeMillis()
            val req = Request.Builder().url(healthUrl).get().build()
            when (val res = executeDecode<HealthDto>(req)) {
                is ApiResult.Success ->
                    ApiResult.Success(
                        HealthProbeResult(
                            health = res.data,
                            rttMs = (System.currentTimeMillis() - start).coerceAtLeast(1L),
                        ),
                    )

                is ApiResult.Failure -> res
            }
        }

    override suspend fun register(
        email: String,
        password: String,
        displayName: String,
    ): ApiResult<AuthTokensDto> =
        postJson("/api/v1/auth/register", RegisterReqDto(email, password, displayName), authenticated = false)

    override suspend fun login(
        email: String,
        password: String,
    ): ApiResult<AuthTokensDto> = postJson("/api/v1/auth/login", LoginReqDto(email, password), authenticated = false)

    override suspend fun googleSignIn(googleIdToken: String): ApiResult<AuthTokensDto> =
        postJson("/api/v1/auth/google", GoogleAuthReqDto(googleIdToken), authenticated = false)

    override suspend fun getMe(): ApiResult<UserProfileDto> =
        withContext(Dispatchers.IO) {
            executeDecode(buildAuthedRequest("$normalizedBase/api/v1/users/me").get().build())
        }

    override suspend fun getQuotaLedger(
        limit: Int,
        cursor: String?,
    ): ApiResult<QuotaLedgerPageDto> =
        withContext(Dispatchers.IO) {
            val suffix = if (cursor.isNullOrBlank()) "" else "&cursor=$cursor"
            val req = buildAuthedRequest("$normalizedBase/api/v1/quota/ledger?limit=$limit$suffix").get().build()
            executeDecode(req)
        }

    override suspend fun updatePreferences(
        displayName: String?,
        cloudSyncEnabled: Boolean?,
    ): ApiResult<UserProfileDto> =
        withContext(Dispatchers.IO) {
            val payloadJson = json.encodeToString(UpdatePreferencesReqDto(displayName, cloudSyncEnabled))
            val body = payloadJson.toRequestBody(jsonMedia)
            val req = buildAuthedRequest("$normalizedBase/api/v1/users/me/preferences").patch(body).build()
            executeDecode(req)
        }

    override suspend fun logout(): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val refresh = tokenStorage.getRefreshToken()
            val result =
                if (refresh != null) {
                    val body = json.encodeToString(RefreshReqDto(refresh)).toRequestBody(jsonMedia)
                    executeNoContent(buildAuthedRequest("$normalizedBase/api/v1/auth/logout").post(body).build())
                } else {
                    ApiResult.Success(Unit)
                }
            tokenStorage.clearCloudTokens()
            result
        }

    override suspend fun deleteAccount(): ApiResult<Unit> =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(DeleteAccountReqDto()).toRequestBody(jsonMedia)
            val req = buildAuthedRequest("$normalizedBase/api/v1/users/me").delete(body).build()
            val res = executeNoContent(req)
            if (res is ApiResult.Success) tokenStorage.clearCloudTokens()
            res
        }

    private suspend inline fun <reified Req, reified Res> postJson(
        path: String,
        payload: Req,
        authenticated: Boolean,
    ): ApiResult<Res> =
        withContext(Dispatchers.IO) {
            val body = json.encodeToString(payload).toRequestBody(jsonMedia)
            val builder =
                if (authenticated) {
                    buildAuthedRequest("$normalizedBase$path")
                } else {
                    Request.Builder().url("$normalizedBase$path")
                }
            executeDecode<Res>(builder.post(body).build())
        }

    private fun buildAuthedRequest(url: String): Request.Builder {
        val builder = Request.Builder().url(url)
        tokenStorage.getAccessToken()?.let { builder.header("Authorization", "Bearer $it") }
        return builder
    }

    private inline fun <reified Dto> executeDecode(request: Request): ApiResult<Dto> =
        try {
            httpClient.newCall(request).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.isSuccessful) {
                    ApiResult.Success(json.decodeFromString<Dto>(raw))
                } else {
                    ApiResult.Failure(parseError(resp.code, raw))
                }
            }
        } catch (_: IOException) {
            ApiResult.Failure(AppError.NetworkUnavailable)
        } catch (_: IllegalArgumentException) {
            ApiResult.Failure(AppError.ServerError("PARSE_ERROR", "Invalid server response.", recoverable = false))
        }

    private fun executeNoContent(request: Request): ApiResult<Unit> =
        try {
            httpClient.newCall(request).execute().use { resp ->
                if (resp.isSuccessful) {
                    ApiResult.Success(Unit)
                } else {
                    ApiResult.Failure(parseError(resp.code, resp.body?.string().orEmpty()))
                }
            }
        } catch (_: IOException) {
            ApiResult.Failure(AppError.NetworkUnavailable)
        }

    private fun parseError(
        httpStatus: Int,
        rawBody: String,
    ): AppError {
        val parsed = runCatching { json.decodeFromString<ApiErrorEnvelopeDto>(rawBody).error }.getOrNull()
        val code = parsed?.code ?: "HTTP_$httpStatus"
        val msg = parsed?.message ?: "Request failed ($httpStatus)."
        return when (code) {
            "AUTH_TOKEN_EXPIRED", "AUTH_TOKEN_REVOKED", "AUTH_TOKEN_REUSE_DETECTED" -> AppError.AuthSessionExpired
            "QUOTA_EXHAUSTED" -> AppError.QuotaExhausted(cycleEndAtIso = null)
            else -> AppError.ServerError(code = code, message = msg, recoverable = httpStatus >= 500)
        }
    }
}
