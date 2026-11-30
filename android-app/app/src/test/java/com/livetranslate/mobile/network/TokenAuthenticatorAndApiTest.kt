package com.livetranslate.mobile.network

import com.livetranslate.mobile.data.local.TokenStorage
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private class InMemoryTokenStorage : TokenStorage {
    private var access: String? = null
    private var refresh: String? = null
    private var selfHostedKey: String? = null

    override fun getAccessToken(): String? = access

    override fun getRefreshToken(): String? = refresh

    override fun saveCloudTokens(
        accessToken: String,
        refreshToken: String,
    ) {
        access = accessToken
        refresh = refreshToken
    }

    override fun clearCloudTokens() {
        access = null
        refresh = null
    }

    override fun getSelfHostedApiKey(): String? = selfHostedKey

    override fun saveSelfHostedApiKey(apiKey: String) {
        selfHostedKey = apiKey
    }
}

class TokenAuthenticatorAndApiTest {
    private lateinit var server: MockWebServer

    @BeforeEach
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @AfterEach
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `silently refreshes expired access token on 401 and retries request`() =
        runTest {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val store = InMemoryTokenStorage().apply { saveCloudTokens("expired-access", "valid-refresh") }
            val plainClient = OkHttpClient.Builder().build()
            val authedClient =
                plainClient
                    .newBuilder()
                    .authenticator(TokenAuthenticator(baseUrl, store, plainClient))
                    .build()
            val api = GatewayApiClient(baseUrl, authedClient, store)

            // 1. Original /users/me returns 401
            val unauthBody = """{"error":{"code":"AUTH_UNAUTHORIZED","message":"expired"}}"""
            server.enqueue(MockResponse().setResponseCode(401).setBody(unauthBody))
            // 2. Authenticator hits /api/v1/auth/refresh -> returns rotated tokens
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("""{"access_token":"fresh-access","refresh_token":"fresh-refresh","expires_in":900}"""),
            )
            // 3. Retried /users/me succeeds
            val profileJson =
                """{"id":"u1","email":"a@b.com","display_name":"Deniz","role":"USER_PRO",""" +
                    """"subscription_tier":"PRO","cloud_sync_enabled":true,"quota":{""" +
                    """"remaining_seconds":36000,"cycle_allowance_seconds":36000,""" +
                    """"cycle_start_at":"2026-11-01T00:00:00Z","cycle_end_at":"2026-12-01T00:00:00Z"}}"""
            server.enqueue(MockResponse().setResponseCode(200).setBody(profileJson))

            val res = api.getMe()
            assertTrue(res is ApiResult.Success)
            assertEquals("fresh-access", store.getAccessToken())
            assertEquals("fresh-refresh", store.getRefreshToken())
            assertEquals("Deniz", (res as ApiResult.Success).data.displayName)
        }

    @Test
    fun `clears tokens and invokes expired callback when refresh fails with reuse detection`() =
        runTest {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val store = InMemoryTokenStorage().apply { saveCloudTokens("old-access", "reused-refresh") }
            var expiredCalled = false
            val plainClient = OkHttpClient.Builder().build()
            val authedClient =
                plainClient
                    .newBuilder()
                    .authenticator(TokenAuthenticator(baseUrl, store, plainClient) { expiredCalled = true })
                    .build()
            val api = GatewayApiClient(baseUrl, authedClient, store)

            val unauthBody = """{"error":{"code":"AUTH_UNAUTHORIZED","message":"expired"}}"""
            val reuseBody = """{"error":{"code":"AUTH_TOKEN_REUSE_DETECTED","message":"reused"}}"""
            server.enqueue(MockResponse().setResponseCode(401).setBody(unauthBody))
            server.enqueue(MockResponse().setResponseCode(401).setBody(reuseBody))

            val res = api.getMe()
            assertTrue(res is ApiResult.Failure)
            assertTrue(expiredCalled)
            assertNull(store.getAccessToken())
            assertNull(store.getRefreshToken())
        }

    @Test
    fun `probes self-hosted health endpoint and measures capabilities`() =
        runTest {
            val baseUrl = server.url("/").toString().trimEnd('/')
            val store = InMemoryTokenStorage()
            val api = GatewayApiClient(baseUrl, OkHttpClient(), store)
            val healthJson =
                """{"status":"ok","mode":"self_hosted","version":"0.1.0",""" +
                    """"asr_engine":"simulstreaming","hybrid_llm_available":true}"""
            server.enqueue(MockResponse().setResponseCode(200).setBody(healthJson))

            val probe = api.probeHealth("$baseUrl/health")
            assertTrue(probe is ApiResult.Success)
            val ok = (probe as ApiResult.Success).data
            assertEquals("self_hosted", ok.health.mode)
            assertTrue(ok.health.hybridLlmAvailable)
            assertTrue(ok.rttMs >= 1L)
        }
}
