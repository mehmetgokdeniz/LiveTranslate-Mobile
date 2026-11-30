package com.livetranslate.mobile.domain.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DomainEnumsTest {
    private val json = Json { encodeDefaults = true }

    @Test
    fun `subtitle status serializes strictly as lowercase wire literals`() {
        assertEquals("\"draft\"", json.encodeToString(SubtitleStatus.DRAFT))
        assertEquals("\"final\"", json.encodeToString(SubtitleStatus.FINAL))
    }

    @Test
    fun `canonical enums match GLOSSARY wire values`() {
        assertEquals("\"CLOUD\"", json.encodeToString(ConnectionMode.CLOUD))
        assertEquals("\"SELF_HOSTED\"", json.encodeToString(ConnectionMode.SELF_HOSTED))
        assertEquals("\"DRAFT_ONLY\"", json.encodeToString(TranslationQuality.DRAFT_ONLY))
        assertEquals("\"HYBRID\"", json.encodeToString(TranslationQuality.HYBRID))
        assertEquals("\"IDLE_SLEEP\"", json.encodeToString(SessionState.IDLE_SLEEP))
        assertEquals("\"DRM_BLOCKED\"", json.encodeToString(SessionState.DRM_BLOCKED))
        assertEquals("\"QUOTA_EXHAUSTED\"", json.encodeToString(SessionState.QUOTA_EXHAUSTED))
        assertEquals("\"PORTRAIT_VERTICAL_VIDEO\"", json.encodeToString(OverlayOrientationMode.PORTRAIT_VERTICAL_VIDEO))
        assertEquals("\"LANDSCAPE_CINEMA\"", json.encodeToString(OverlayOrientationMode.LANDSCAPE_CINEMA))
    }
}
