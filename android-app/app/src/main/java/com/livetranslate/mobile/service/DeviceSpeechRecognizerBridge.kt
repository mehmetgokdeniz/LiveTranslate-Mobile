package com.livetranslate.mobile.service

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat

/**
 * Main-thread continuous Android SpeechRecognizer loop providing zero-server real speech
 * transcription that is immediately translated into Turkish via [com.livetranslate.mobile.network.FirebaseCloudClient].
 */
class DeviceSpeechRecognizerBridge(
    private val context: Context,
    private val onPartialSpeech: (String) -> Unit,
    private val onFinalSpeech: (String) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private var currentSourceLang = "en"

    fun start(sourceLang: String) {
        currentSourceLang = sourceLang
        mainHandler.post {
            val hasMic =
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                    PackageManager.PERMISSION_GRANTED
            if (!hasMic || !SpeechRecognizer.isRecognitionAvailable(context)) return@post
            active = true
            ensureRecognizer()
            startListeningCycle()
        }
    }

    fun stop() {
        mainHandler.post {
            active = false
            runCatching { recognizer?.stopListening() }
            runCatching { recognizer?.cancel() }
            runCatching { recognizer?.destroy() }
            recognizer = null
        }
    }

    private fun ensureRecognizer() {
        if (recognizer != null) return
        recognizer =
            runCatching {
                SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(
                        object : RecognitionListener {
                            override fun onReadyForSpeech(params: Bundle?) = Unit

                            override fun onBeginningOfSpeech() = Unit

                            override fun onRmsChanged(rmsdB: Float) = Unit

                            override fun onBufferReceived(buffer: ByteArray?) = Unit

                            override fun onEndOfSpeech() = Unit

                            override fun onError(error: Int) {
                                scheduleRestart(450L)
                            }

                            override fun onResults(results: Bundle?) {
                                val text =
                                    results
                                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                        ?.firstOrNull()
                                        .orEmpty()
                                        .trim()
                                if (text.isNotEmpty()) onFinalSpeech(text)
                                scheduleRestart(150L)
                            }

                            override fun onPartialResults(partialResults: Bundle?) {
                                val text =
                                    partialResults
                                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                                        ?.firstOrNull()
                                        .orEmpty()
                                        .trim()
                                if (text.isNotEmpty()) onPartialSpeech(text)
                            }

                            override fun onEvent(
                                eventType: Int,
                                params: Bundle?,
                            ) = Unit
                        },
                    )
                }
            }.getOrNull()
    }

    private fun startListeningCycle() {
        if (!active) return
        val rec = recognizer ?: return
        val localeTag = toBcp47Locale(currentSourceLang)
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                if (localeTag != null) {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, localeTag)
                }
            }
        runCatching { rec.startListening(intent) }.onFailure { scheduleRestart(800L) }
    }

    private fun scheduleRestart(delayMs: Long) {
        if (!active) return
        mainHandler.postDelayed({ if (active) startListeningCycle() }, delayMs)
    }

    companion object {
        private val LOCALE_MAP: Map<String, String> =
            mapOf(
                "en" to "en-US",
                "tr" to "tr-TR",
                "de" to "de-DE",
                "fr" to "fr-FR",
                "es" to "es-ES",
                "it" to "it-IT",
                "pt" to "pt-BR",
                "ru" to "ru-RU",
                "ja" to "ja-JP",
                "ko" to "ko-KR",
                "zh" to "zh-CN",
                "ar" to "ar-SA",
            )

        fun toBcp47Locale(code: String): String? {
            val clean = code.lowercase()
            return if (clean.isBlank() || clean == "auto") null else (LOCALE_MAP[clean] ?: code)
        }
    }
}
