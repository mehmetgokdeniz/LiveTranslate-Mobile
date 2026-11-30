package com.livetranslate.mobile.network

import com.livetranslate.mobile.data.local.TokenStorage
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Authenticator
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.Route

/**
 * Single-flight OkHttp Authenticator performing silent `/api/v1/auth/refresh` on 401.
 * Clears Keystore tokens and invokes [onSessionExpired] on reuse detection or expiry.
 */
class TokenAuthenticator(
    private val baseUrl: String,
    private val tokenStorage: TokenStorage,
    private val refreshClient: OkHttpClient,
    private val onSessionExpired: () -> Unit = {},
) : Authenticator {
    private val lock = Any()
    private val json = Json { ignoreUnknownKeys = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val refreshEndpoint = "${baseUrl.trimEnd('/')}/api/v1/auth/refresh"

    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? =
        if (responseCount(response) >= MAX_AUTH_RETRIES) {
            null
        } else {
            authenticateSynchronized(response)
        }

    private fun authenticateSynchronized(response: Response): Request? {
        val attemptedBearer = response.request.header("Authorization")?.removePrefix("Bearer ")?.trim()
        return synchronized(lock) {
            val currentAccess = tokenStorage.getAccessToken()
            val nextAccess =
                when {
                    !currentAccess.isNullOrBlank() && currentAccess != attemptedBearer -> currentAccess
                    else -> rotateTokensOrExpire()
                }
            nextAccess?.let { token ->
                response.request.newBuilder().header("Authorization", "Bearer $token").build()
            }
        }
    }

    private fun rotateTokensOrExpire(): String? {
        val refreshToken = tokenStorage.getRefreshToken()
        val rotated = if (refreshToken.isNullOrBlank()) null else performRefresh(refreshToken)
        return if (rotated != null) {
            tokenStorage.saveCloudTokens(rotated.accessToken, rotated.refreshToken)
            rotated.accessToken
        } else {
            tokenStorage.clearCloudTokens()
            onSessionExpired()
            null
        }
    }

    private fun performRefresh(refreshToken: String): RefreshTokensDto? {
        val body = json.encodeToString(RefreshReqDto(refreshToken)).toRequestBody(jsonMedia)
        val req = Request.Builder().url(refreshEndpoint).post(body).build()
        return runCatching {
            refreshClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    null
                } else {
                    json.decodeFromString<RefreshTokensDto>(resp.body?.string().orEmpty())
                }
            }
        }.getOrNull()
    }

    private fun responseCount(response: Response): Int {
        var count = 1
        var prior = response.priorResponse
        while (prior != null) {
            count += 1
            prior = prior.priorResponse
        }
        return count
    }

    companion object {
        private const val MAX_AUTH_RETRIES: Int = 2
    }
}
