package com.livetranslate.mobile.domain.fsm

import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.network.SubtitleDiffDto
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OverlaySubtitleReducerTest {
    private fun diff(
        uttId: Int,
        status: SubtitleStatus,
        src: String,
        tr: String,
        polished: Boolean = false,
    ): SubtitleDiffDto =
        SubtitleDiffDto(
            uttId = uttId,
            status = status,
            src = src,
            tr = tr,
            polishedByLlm = polished,
            serverTs = 1_732_750_100_000L,
        )

    @Test
    fun `updates draft smoothly to final and strictly forbids FINAL to DRAFT overwrite`() {
        var state = OverlaySubtitleState()
        state = OverlaySubtitleReducer.reduce(state, diff(1, SubtitleStatus.DRAFT, "Hello", "Merh"))
        assertEquals(1, state.lines.size)
        assertEquals(SubtitleStatus.DRAFT, state.lines[0].status)

        state = OverlaySubtitleReducer.reduce(state, diff(1, SubtitleStatus.FINAL, "Hello!", "Merhaba!"))
        assertEquals(SubtitleStatus.FINAL, state.lines[0].status)
        assertEquals("Merhaba!", state.latestFinalUtterance?.translatedText)
        assertFalse(state.lines[0].polishedByLlm)

        // Forbidden FINAL -> DRAFT overwrite MUST be dropped silently
        val afterStaleDraft =
            OverlaySubtitleReducer.reduce(state, diff(1, SubtitleStatus.DRAFT, "Hel", "Mer"))
        assertEquals(state, afterStaleDraft)

        // Tier 2 LLM polish upgrade FINAL(false) -> FINAL(true) IS allowed
        val polished =
            OverlaySubtitleReducer.reduce(
                state,
                diff(1, SubtitleStatus.FINAL, "Hello!", "Selamlar!", polished = true),
            )
        assertTrue(polished.lines[0].polishedByLlm)
        assertEquals("Selamlar!", polished.lines[0].translatedText)

        // Downgrading polished FINAL back to unpolished FINAL is rejected
        val downgraded =
            OverlaySubtitleReducer.reduce(
                polished,
                diff(1, SubtitleStatus.FINAL, "Hello!", "Merhaba!", polished = false),
            )
        assertEquals(polished, downgraded)
    }

    @Test
    fun `maintains monotonic uttId order and respects configurable maxVisibleLines cap`() {
        var state = OverlaySubtitleState()
        for (id in 1..5) {
            state =
                OverlaySubtitleReducer.reduce(
                    state,
                    diff(id, SubtitleStatus.FINAL, "src $id", "tr $id"),
                    maxVisibleLines = 3,
                )
        }
        assertEquals(listOf(3, 4, 5), state.lines.map { it.uttId })
        assertEquals(5, state.latestFinalUtterance?.uttId)

        // Out-of-order stale draft with lower uttId is ignored
        val stale = OverlaySubtitleReducer.reduce(state, diff(2, SubtitleStatus.DRAFT, "old", "eski"), 3)
        assertEquals(state, stale)
    }
}
