package com.livetranslate.mobile.di

import com.livetranslate.mobile.data.local.SecureTokenStore
import com.livetranslate.mobile.data.local.TokenStorage
import com.livetranslate.mobile.data.local.UserPrefsGateway
import com.livetranslate.mobile.data.local.UserPrefsRepository
import com.livetranslate.mobile.network.BillingAndSyncApi
import com.livetranslate.mobile.network.BillingAndSyncClient
import com.livetranslate.mobile.network.GatewayApi
import com.livetranslate.mobile.network.GatewayApiClient
import com.livetranslate.mobile.network.TokenAuthenticator
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class StorageBindModule {
    @Binds
    @Singleton
    abstract fun bindUserPrefs(impl: UserPrefsRepository): UserPrefsGateway

    @Binds
    @Singleton
    abstract fun bindTokenStorage(impl: SecureTokenStore): TokenStorage
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    private const val DEFAULT_CLOUD_BASE_URL: String = "https://api.livetranslate.app"

    @Provides
    @Singleton
    fun provideGatewayApi(
        baseOkHttpClient: OkHttpClient,
        tokenStorage: TokenStorage,
    ): GatewayApi {
        val authedClient =
            baseOkHttpClient
                .newBuilder()
                .authenticator(
                    TokenAuthenticator(
                        baseUrl = DEFAULT_CLOUD_BASE_URL,
                        tokenStorage = tokenStorage,
                        refreshClient = baseOkHttpClient,
                    ),
                )
                .build()
        return GatewayApiClient(
            baseUrl = DEFAULT_CLOUD_BASE_URL,
            httpClient = authedClient,
            tokenStorage = tokenStorage,
        )
    }

    @Provides
    @Singleton
    fun provideBillingAndSyncApi(
        baseOkHttpClient: OkHttpClient,
        tokenStorage: TokenStorage,
    ): BillingAndSyncApi {
        val authedClient =
            baseOkHttpClient
                .newBuilder()
                .authenticator(
                    TokenAuthenticator(
                        baseUrl = DEFAULT_CLOUD_BASE_URL,
                        tokenStorage = tokenStorage,
                        refreshClient = baseOkHttpClient,
                    ),
                )
                .build()
        return BillingAndSyncClient(
            baseUrl = DEFAULT_CLOUD_BASE_URL,
            httpClient = authedClient,
            tokenStorage = tokenStorage,
        )
    }
}
