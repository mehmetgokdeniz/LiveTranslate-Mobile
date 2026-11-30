package com.livetranslate.mobile.network

import android.content.Context
import com.livetranslate.mobile.BuildConfig
import com.livetranslate.mobile.data.local.TokenStorage
import com.livetranslate.mobile.service.DeviceSpeechRecognizerBridge
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Low-latency cloud speech & translation client with 0ms in-memory translation cache,
 * primary beam selection ([SpeechTranscriptRefiner]), and Firebase Cloud Firestore sync.
 */
@Singleton
class FirebaseCloudClient
    @Inject
    constructor(
        @ApplicationContext val appContext: Context,
        okHttpClient: OkHttpClient,
        private val tokenStorage: TokenStorage,
    ) {
        private val json = Json { ignoreUnknownKeys = true }
        private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        private val pcmMediaType = "audio/l16; rate=16000;".toMediaType()
        private val translationCache = ConcurrentHashMap<String, String>(256)
        private val fastClient: OkHttpClient =
            okHttpClient
                .newBuilder()
                .connectTimeout(2_000, TimeUnit.MILLISECONDS)
                .readTimeout(2_800, TimeUnit.MILLISECONDS)
                .writeTimeout(2_500, TimeUnit.MILLISECONDS)
                .callTimeout(3_400, TimeUnit.MILLISECONDS)
                .build()

        val projectId: String by lazy { readGoogleServicesField("project_id") ?: DEFAULT_PROJECT_ID }
        private val firebaseApiKey: String by lazy { readFirebaseApiKey() ?: BuildConfig.FIREBASE_API_KEY }

        fun customApiKey(): String? = tokenStorage.getSelfHostedApiKey()

        fun activeApiKey(): String = customApiKey()?.takeIf { it.isNotBlank() } ?: firebaseApiKey

        suspend fun transcribeWavRaw(
            wavBytes: ByteArray,
            sourceLang: String,
        ): String? =
            withContext(Dispatchers.IO) {
                if (wavBytes.size <= 44) return@withContext null
                val rawPcm = wavBytes.copyOfRange(44, wavBytes.size)
                transcribeRawPcm16(rawPcm, sourceLang)
            }

        private fun transcribeRawPcm16(
            pcm16Bytes: ByteArray,
            sourceLang: String,
        ): String? =
            runCatching {
                val bcp47 = DeviceSpeechRecognizerBridge.toBcp47Locale(sourceLang) ?: "en-US"
                val sttKey = BuildConfig.GOOGLE_SPEECH_API_KEY.ifBlank { activeApiKey() }
                if (sttKey.isBlank()) return@runCatching null
                val url =
                    "https://www.google.com/speech-api/v2/recognize" +
                        "?client=chromium&lang=$bcp47&key=$sttKey&pFilter=0"
                val req = Request.Builder().url(url).post(pcm16Bytes.toRequestBody(pcmMediaType)).build()
                fastClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string().orEmpty().lineSequence().firstNotNullOfOrNull(::extractTranscriptFromSttLine)
                }
            }.getOrNull()

        private fun extractTranscriptFromSttLine(line: String): String? {
            val trimmed = line.trim()
            val alts =
                if (trimmed.startsWith("{")) {
                    json.parseToJsonElement(trimmed).jsonObject["result"]
                        ?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("alternative")?.jsonArray
                } else {
                    null
                }
            return alts?.let(SpeechTranscriptRefiner::selectBestAlternative)
        }

        suspend fun translateText(
            text: String,
            sourceLang: String,
            targetLang: String,
        ): String =
            withContext(Dispatchers.IO) {
                val cleaned = SpeechTranscriptRefiner.refineForTranslation(text, sourceLang)
                val sl = if (sourceLang.isBlank() || sourceLang == "auto") "auto" else sourceLang
                val tl = targetLang.ifBlank { "tr" }
                if (cleaned.isEmpty() || sl == tl) return@withContext cleaned
                val cacheKey = "$sl|$tl|$cleaned"
                translationCache[cacheKey]?.let { return@withContext it }
                val translated = fetchGtxTranslation(cleaned, sl, tl)
                if (translated.isNotBlank()) {
                    if (translationCache.size > 512) translationCache.clear()
                    translationCache[cacheKey] = translated
                }
                translated
            }

        private fun fetchGtxTranslation(
            cleaned: String,
            sl: String,
            tl: String,
        ): String =
            runCatching {
                val encoded = URLEncoder.encode(cleaned, "UTF-8")
                val url =
                    "https://translate.googleapis.com/translate_a/single" +
                        "?client=gtx&sl=$sl&tl=$tl&dt=t&q=$encoded"
                fastClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use cleaned
                    val root = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonArray
                    val segments = root.firstOrNull()?.jsonArray ?: return@use cleaned
                    buildString {
                        for (seg in segments) {
                            val arr = seg as? JsonArray ?: continue
                            append(arr.firstOrNull()?.jsonPrimitive?.content.orEmpty())
                        }
                    }.ifBlank { cleaned }
                }
            }.getOrDefault(cleaned)

        suspend fun syncUtteranceToFirestore(
            sessionId: String,
            uttId: Int,
            sourceLang: String,
            targetLang: String,
            src: String,
            tr: String,
        ) = withContext(Dispatchers.IO) {
            val key = firebaseApiKey.ifBlank { activeApiKey() }
            if (key.isBlank() || tr.isBlank()) return@withContext
            runCatching {
                val cleanSession = sessionId.replace(Regex("[^a-zA-Z0-9_-]"), "").take(20).ifBlank { "live" }
                val docId = "${cleanSession}_${uttId}_${System.currentTimeMillis()}"
                val url =
                    "https://firestore.googleapis.com/v1/projects/$projectId/databases/(default)" +
                        "/documents/livetranslate_subtitles/$docId?key=$key"
                val body =
                    buildJsonObject {
                        putJsonObject("fields") {
                            putJsonObject("sessionId") { put("stringValue", sessionId) }
                            putJsonObject("uttId") { put("integerValue", uttId.toString()) }
                            putJsonObject("sourceLang") { put("stringValue", sourceLang) }
                            putJsonObject("targetLang") { put("stringValue", targetLang) }
                            putJsonObject("sourceText") { put("stringValue", src) }
                            putJsonObject("translatedText") { put("stringValue", tr) }
                            putJsonObject("createdAtMs") { put("integerValue", System.currentTimeMillis().toString()) }
                        }
                    }.toString()
                fastClient.newCall(Request.Builder().url(url).patch(body.toRequestBody(jsonMediaType)).build())
                    .execute().close()
            }
        }

        private fun readGoogleServicesField(key: String): String? =
            runCatching {
                val raw = appContext.assets.open("google-services.json").bufferedReader().use { it.readText() }
                json.parseToJsonElement(raw).jsonObject["project_info"]?.jsonObject?.get(key)?.jsonPrimitive?.content
            }.getOrNull()

        private fun readFirebaseApiKey(): String? =
            runCatching {
                val raw = appContext.assets.open("google-services.json").bufferedReader().use { it.readText() }
                val client = json.parseToJsonElement(raw).jsonObject["client"]?.jsonArray?.firstOrNull() as? JsonObject
                val keyObj = client?.get("api_key")?.jsonArray?.firstOrNull() as? JsonObject
                keyObj?.get("current_key")?.jsonPrimitive?.content
            }.getOrNull()

        companion object {
            val DEFAULT_PROJECT_ID: String = BuildConfig.FIREBASE_PROJECT_ID.ifBlank { "firebase-cloud" }
        }
    }
