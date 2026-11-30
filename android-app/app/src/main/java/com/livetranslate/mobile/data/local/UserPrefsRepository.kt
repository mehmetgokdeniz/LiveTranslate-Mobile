package com.livetranslate.mobile.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.livetranslate.mobile.domain.fsm.OverlaySubtitleReducer
import com.livetranslate.mobile.domain.model.ConnectionMode
import com.livetranslate.mobile.domain.model.TranslationQuality
import com.livetranslate.mobile.ui.overlay.OverlayStyleConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.userPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "user_prefs")

data class UserPrefsSnapshot(
    val connectionMode: ConnectionMode = ConnectionMode.CLOUD,
    val customServerUrl: String = "",
    val allowPrivateCleartext: Boolean = false,
    val sourceLang: String = "auto",
    val targetLang: String = "tr",
    val preferredQuality: TranslationQuality = TranslationQuality.HYBRID,
    val activeGlossaryId: String? = null,
    val overlayStyle: OverlayStyleConfig = OverlayStyleConfig(),
    val clickThroughLocked: Boolean = false,
    val cloudSyncEnabled: Boolean = false,
    val lastSyncCursorIso: String? = null,
    val onboardingCompleted: Boolean = false,
)

interface UserPrefsGateway {
    val prefsFlow: Flow<UserPrefsSnapshot>

    suspend fun setConnectionMode(mode: ConnectionMode)

    suspend fun setSelfHostedConfig(
        url: String,
        allowPrivateCleartext: Boolean,
    )

    suspend fun setLanguages(
        sourceLang: String,
        targetLang: String,
    )

    suspend fun setPreferredQuality(quality: TranslationQuality)

    suspend fun setActiveGlossaryId(glossaryId: String?)

    suspend fun updateOverlayStyle(style: OverlayStyleConfig)

    suspend fun setClickThroughLocked(locked: Boolean)

    suspend fun setCloudSyncEnabled(enabled: Boolean)

    suspend fun setLastSyncCursorIso(cursorIso: String?)

    suspend fun setOnboardingCompleted(completed: Boolean)
}

@Singleton
class UserPrefsRepository
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : UserPrefsGateway {
        override val prefsFlow: Flow<UserPrefsSnapshot> =
            context.userPrefsDataStore.data.map { p -> mapPrefs(p) }

        override suspend fun setConnectionMode(mode: ConnectionMode) {
            context.userPrefsDataStore.edit { it[KEY_CONNECTION_MODE] = mode.name }
        }

        override suspend fun setSelfHostedConfig(
            url: String,
            allowPrivateCleartext: Boolean,
        ) {
            context.userPrefsDataStore.edit {
                it[KEY_CUSTOM_SERVER_URL] = url.trim()
                it[KEY_ALLOW_PRIVATE_CLEARTEXT] = allowPrivateCleartext
            }
        }

        override suspend fun setLanguages(
            sourceLang: String,
            targetLang: String,
        ) {
            context.userPrefsDataStore.edit {
                it[KEY_SOURCE_LANG] = sourceLang
                it[KEY_TARGET_LANG] = targetLang
            }
        }

        override suspend fun setPreferredQuality(quality: TranslationQuality) {
            context.userPrefsDataStore.edit { it[KEY_PREFERRED_QUALITY] = quality.name }
        }

        override suspend fun setActiveGlossaryId(glossaryId: String?) {
            context.userPrefsDataStore.edit {
                if (glossaryId == null) it.remove(KEY_ACTIVE_GLOSSARY_ID) else it[KEY_ACTIVE_GLOSSARY_ID] = glossaryId
            }
        }

        override suspend fun updateOverlayStyle(style: OverlayStyleConfig) {
            context.userPrefsDataStore.edit {
                it[KEY_FONT_SIZE_SP] = style.clampedFontSizeSp
                it[KEY_BG_OPACITY_PCT] = style.bgOpacityPct.coerceIn(0, 90)
                it[KEY_MAX_LINES] =
                    style.maxLines.coerceIn(
                        OverlaySubtitleReducer.MIN_VISIBLE_LINES,
                        OverlaySubtitleReducer.MAX_VISIBLE_LINES,
                    )
                it[KEY_SHOW_SOURCE] = style.showSourceText
                it[KEY_PORTRAIT_Y] = style.portraitYRatio.coerceIn(0.15f, 0.85f)
                it[KEY_LANDSCAPE_Y] = style.landscapeYRatio.coerceIn(0.15f, 0.90f)
            }
        }

        override suspend fun setClickThroughLocked(locked: Boolean) {
            context.userPrefsDataStore.edit { it[KEY_CLICK_THROUGH_LOCKED] = locked }
        }

        override suspend fun setCloudSyncEnabled(enabled: Boolean) {
            context.userPrefsDataStore.edit { it[KEY_CLOUD_SYNC_ENABLED] = enabled }
        }

        override suspend fun setLastSyncCursorIso(cursorIso: String?) {
            context.userPrefsDataStore.edit {
                if (cursorIso == null) it.remove(KEY_LAST_SYNC_CURSOR) else it[KEY_LAST_SYNC_CURSOR] = cursorIso
            }
        }

        override suspend fun setOnboardingCompleted(completed: Boolean) {
            context.userPrefsDataStore.edit { it[KEY_ONBOARDING_DONE] = completed }
        }

        private fun mapOverlayStyle(p: Preferences): OverlayStyleConfig =
            OverlayStyleConfig(
                fontSizeSp = p[KEY_FONT_SIZE_SP] ?: OverlayStyleConfig.DEFAULT_FONT_SIZE_SP,
                bgOpacityPct = p[KEY_BG_OPACITY_PCT] ?: OverlayStyleConfig.DEFAULT_BG_OPACITY_PCT,
                maxLines = p[KEY_MAX_LINES] ?: OverlaySubtitleReducer.DEFAULT_VISIBLE_LINES,
                showSourceText = p[KEY_SHOW_SOURCE] ?: false,
                portraitYRatio = p[KEY_PORTRAIT_Y] ?: OverlayStyleConfig.DEFAULT_PORTRAIT_Y_RATIO,
                landscapeYRatio = p[KEY_LANDSCAPE_Y] ?: OverlayStyleConfig.DEFAULT_LANDSCAPE_Y_RATIO,
            )

        private fun mapPrefs(p: Preferences): UserPrefsSnapshot {
            val mode =
                runCatching { ConnectionMode.valueOf(p[KEY_CONNECTION_MODE] ?: ConnectionMode.CLOUD.name) }
                    .getOrDefault(ConnectionMode.CLOUD)
            val quality =
                runCatching { TranslationQuality.valueOf(p[KEY_PREFERRED_QUALITY] ?: TranslationQuality.HYBRID.name) }
                    .getOrDefault(TranslationQuality.HYBRID)
            return UserPrefsSnapshot(
                connectionMode = mode,
                customServerUrl = p[KEY_CUSTOM_SERVER_URL].orEmpty(),
                allowPrivateCleartext = p[KEY_ALLOW_PRIVATE_CLEARTEXT] ?: false,
                sourceLang = p[KEY_SOURCE_LANG] ?: "auto",
                targetLang = p[KEY_TARGET_LANG] ?: "tr",
                preferredQuality = quality,
                activeGlossaryId = p[KEY_ACTIVE_GLOSSARY_ID],
                overlayStyle = mapOverlayStyle(p),
                clickThroughLocked = p[KEY_CLICK_THROUGH_LOCKED] ?: false,
                cloudSyncEnabled = p[KEY_CLOUD_SYNC_ENABLED] ?: false,
                lastSyncCursorIso = p[KEY_LAST_SYNC_CURSOR],
                onboardingCompleted = p[KEY_ONBOARDING_DONE] ?: false,
            )
        }

        companion object {
            private val KEY_CONNECTION_MODE = stringPreferencesKey("connection_mode")
            private val KEY_CUSTOM_SERVER_URL = stringPreferencesKey("custom_server_url")
            private val KEY_ALLOW_PRIVATE_CLEARTEXT = booleanPreferencesKey("allow_private_cleartext")
            private val KEY_SOURCE_LANG = stringPreferencesKey("source_lang")
            private val KEY_TARGET_LANG = stringPreferencesKey("target_lang")
            private val KEY_PREFERRED_QUALITY = stringPreferencesKey("preferred_quality")
            private val KEY_ACTIVE_GLOSSARY_ID = stringPreferencesKey("active_glossary_id")
            private val KEY_FONT_SIZE_SP = intPreferencesKey("overlay_font_size_sp")
            private val KEY_BG_OPACITY_PCT = intPreferencesKey("overlay_bg_opacity_pct")
            private val KEY_MAX_LINES = intPreferencesKey("overlay_max_lines")
            private val KEY_SHOW_SOURCE = booleanPreferencesKey("overlay_show_source_text")
            private val KEY_PORTRAIT_Y = floatPreferencesKey("overlay_portrait_y_ratio")
            private val KEY_LANDSCAPE_Y = floatPreferencesKey("overlay_landscape_y_ratio")
            private val KEY_CLICK_THROUGH_LOCKED = booleanPreferencesKey("overlay_click_through_locked")
            private val KEY_CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
            private val KEY_LAST_SYNC_CURSOR = stringPreferencesKey("last_sync_cursor_iso")
            private val KEY_ONBOARDING_DONE = booleanPreferencesKey("onboarding_completed")
        }
    }
