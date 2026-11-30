package com.livetranslate.mobile.domain.model

data class SupportedLanguage(
    val code: String,
    val displayName: String,
    val nativeName: String,
)

/** Static immutable NLLW/Whisper language catalog localized in Turkish. */
object SupportedLanguageCatalog {
    val autoDetect: SupportedLanguage = SupportedLanguage("auto", "Otomatik Algıla", "Auto")

    val targetLanguages: List<SupportedLanguage> =
        listOf(
            SupportedLanguage("tr", "Türkçe", "Türkçe"),
            SupportedLanguage("en", "İngilizce", "English"),
            SupportedLanguage("ja", "Japonca", "日本語"),
            SupportedLanguage("ko", "Korece", "한국어"),
            SupportedLanguage("de", "Almanca", "Deutsch"),
            SupportedLanguage("fr", "Fransızca", "Français"),
            SupportedLanguage("es", "İspanyolca", "Español"),
            SupportedLanguage("it", "İtalyanca", "Italiano"),
            SupportedLanguage("pt", "Portekizce", "Português"),
            SupportedLanguage("ru", "Rusça", "Русский"),
            SupportedLanguage("zh", "Çince", "中文"),
            SupportedLanguage("ar", "Arapça", "العربية"),
            SupportedLanguage("hi", "Hintçe", "हिन्दी"),
            SupportedLanguage("nl", "Felemenkçe", "Nederlands"),
            SupportedLanguage("pl", "Lehçe", "Polski"),
            SupportedLanguage("sv", "İsveççe", "Svenska"),
            SupportedLanguage("uk", "Ukraynaca", "Українська"),
        )

    val sourceLanguages: List<SupportedLanguage> = listOf(autoDetect) + targetLanguages

    fun displayNameFor(code: String): String =
        sourceLanguages.firstOrNull { it.code.equals(code, ignoreCase = true) }?.displayName
            ?: code.uppercase()
}
