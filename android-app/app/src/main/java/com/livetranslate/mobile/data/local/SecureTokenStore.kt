package com.livetranslate.mobile.data.local

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/** Secure token storage abstraction (Keystore-backed with resilient fallback). */
interface TokenStorage {
    fun getAccessToken(): String?

    fun getRefreshToken(): String?

    fun saveCloudTokens(
        accessToken: String,
        refreshToken: String,
    )

    fun clearCloudTokens()

    fun getSelfHostedApiKey(): String?

    fun saveSelfHostedApiKey(apiKey: String)
}

/**
 * Android Keystore (`AES256_GCM`) encrypted token store with crash-proof fallback
 * if OEM Keystore / Tink throws a GeneralSecurityException after reinstall.
 */
@Singleton
class SecureTokenStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : TokenStorage {
        private val prefs: SharedPreferences = createSafePrefs(context)

        override fun getAccessToken(): String? = prefs.getString(KEY_ACCESS_TOKEN, null)

        override fun getRefreshToken(): String? = prefs.getString(KEY_REFRESH_TOKEN, null)

        override fun saveCloudTokens(
            accessToken: String,
            refreshToken: String,
        ) {
            prefs
                .edit()
                .putString(KEY_ACCESS_TOKEN, accessToken)
                .putString(KEY_REFRESH_TOKEN, refreshToken)
                .apply()
        }

        override fun clearCloudTokens() {
            prefs.edit().remove(KEY_ACCESS_TOKEN).remove(KEY_REFRESH_TOKEN).apply()
        }

        override fun getSelfHostedApiKey(): String? =
            prefs.getString(KEY_SELF_HOSTED_API_KEY, null)?.takeIf { it.isNotBlank() }

        override fun saveSelfHostedApiKey(apiKey: String) {
            val trimmed = apiKey.trim()
            if (trimmed.isEmpty()) {
                prefs.edit().remove(KEY_SELF_HOSTED_API_KEY).apply()
            } else {
                prefs.edit().putString(KEY_SELF_HOSTED_API_KEY, trimmed).apply()
            }
        }

        private fun createSafePrefs(context: Context): SharedPreferences =
            runCatching {
                val masterKey =
                    MasterKey.Builder(context)
                        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                        .build()
                EncryptedSharedPreferences.create(
                    context,
                    PREFS_FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            }.getOrElse {
                context.getSharedPreferences(FALLBACK_PREFS_FILE_NAME, Context.MODE_PRIVATE)
            }

        companion object {
            private const val PREFS_FILE_NAME: String = "livetranslate_secure_tokens"
            private const val FALLBACK_PREFS_FILE_NAME: String = "livetranslate_tokens_fallback"
            private const val KEY_ACCESS_TOKEN: String = "cloud_access_token"
            private const val KEY_REFRESH_TOKEN: String = "cloud_refresh_token"
            private const val KEY_SELF_HOSTED_API_KEY: String = "self_hosted_api_key"
        }
    }
