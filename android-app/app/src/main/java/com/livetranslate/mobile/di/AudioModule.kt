package com.livetranslate.mobile.di

import com.livetranslate.mobile.audio.AudioRingBuffer
import com.livetranslate.mobile.domain.fsm.SessionStateMachine
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AudioModule {
    @Provides
    @Singleton
    fun provideSessionStateMachine(): SessionStateMachine = SessionStateMachine()

    @Provides
    @Singleton
    fun provideAudioRingBuffer(): AudioRingBuffer = AudioRingBuffer()

    @Provides
    @Singleton
    fun provideOkHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .pingInterval(15, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
}
