package com.livetranslate.mobile.domain.policy

import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SrtExporterTest {
    @Test
    fun `formats exact SubRip timestamps including hours minutes seconds and millis`() {
        assertEquals("00:00:00,000", SrtExporter.formatTimestamp(0L))
        assertEquals("00:00:00,000", SrtExporter.formatTimestamp(-500L))
        assertEquals("00:01:05,250", SrtExporter.formatTimestamp(65_250L))
        assertEquals("02:03:04,009", SrtExporter.formatTimestamp(7_384_009L))
    }

    @Test
    fun `exports non-overlapping cues sorted by uttId with optional source line`() {
        val base = 1_700_000_000_000L
        val utterances =
            listOf(
                HistoryUtteranceEntity(
                    id = "u2",
                    historySessionId = "s1",
                    uttId = 2,
                    sourceText = "Second sentence",
                    translatedText = "Ikinci cumle",
                    spokenAtUtcMs = base + 1_500L,
                ),
                HistoryUtteranceEntity(
                    id = "u1",
                    historySessionId = "s1",
                    uttId = 1,
                    sourceText = "First sentence",
                    translatedText = "Ilk cumle",
                    spokenAtUtcMs = base + 500L,
                ),
            )

        val srt = SrtExporter.exportSrt(base, utterances, includeSourceText = true)
        assertTrue(srt.contains("1\n00:00:00,500 --> 00:00:01,500\nFirst sentence\nIlk cumle"))
        assertTrue(srt.contains("2\n00:00:01,500 --> 00:00:04,500\nSecond sentence\nIkinci cumle"))
    }

    @Test
    fun `returns empty string for empty utterance list and exports clean plain text`() {
        assertEquals("", SrtExporter.exportSrt(1_000L, emptyList()))
        val utt =
            HistoryUtteranceEntity(
                id = "u1",
                historySessionId = "s1",
                uttId = 1,
                sourceText = "Hello world",
                translatedText = "Merhaba dunya",
                spokenAtUtcMs = 2_000L,
            )
        assertEquals("Hello world\nMerhaba dunya", SrtExporter.exportPlainText(listOf(utt), includeSourceText = true))
        assertEquals("Merhaba dunya", SrtExporter.exportPlainText(listOf(utt), includeSourceText = false))
    }
}
