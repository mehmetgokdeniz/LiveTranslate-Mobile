package com.livetranslate.mobile.domain.fsm

import com.livetranslate.mobile.domain.model.SubtitleStatus
import com.livetranslate.mobile.network.SubtitleDiffDto

/** Immutable rendered utterance displayed inside the floating overlay. */
data class SubtitleLine(
    val uttId: Int,
    val sourceText: String,
    val translatedText: String,
    val status: SubtitleStatus,
    val speaker: String? = null,
    val detectedLang: String? = null,
    val polishedByLlm: Boolean = false,
)

data class OverlaySubtitleState(
    val lines: List<SubtitleLine> = emptyList(),
    val latestFinalUtterance: SubtitleLine? = null,
)

/**
 * Pure deterministic subtitle diff reducer (docs/01_PRD.md Invariant #8 & docs/03_APPFLOW.md Sec. 2.2).
 * Strictly forbids FINAL -> DRAFT overwrites for the same utt_id.
 */
object OverlaySubtitleReducer {
    const val MIN_VISIBLE_LINES: Int = 2
    const val MAX_VISIBLE_LINES: Int = 4
    const val DEFAULT_VISIBLE_LINES: Int = 3

    fun reduce(
        current: OverlaySubtitleState,
        diff: SubtitleDiffDto,
        maxVisibleLines: Int = DEFAULT_VISIBLE_LINES,
    ): OverlaySubtitleState {
        val incoming =
            if (diff.uttId >= 1) {
                SubtitleLine(
                    uttId = diff.uttId,
                    sourceText = diff.src,
                    translatedText = diff.tr,
                    status = diff.status,
                    speaker = diff.speaker,
                    detectedLang = diff.detectedLang,
                    polishedByLlm = diff.polishedByLlm,
                )
            } else {
                null
            }
        val cap = maxVisibleLines.coerceIn(MIN_VISIBLE_LINES, MAX_VISIBLE_LINES)
        val updatedLines = incoming?.let { applyIncoming(current.lines, it, cap) }
        return if (incoming == null || updatedLines == null) {
            current
        } else {
            val latestFinal =
                if (incoming.status == SubtitleStatus.FINAL) incoming else current.latestFinalUtterance
            OverlaySubtitleState(lines = updatedLines, latestFinalUtterance = latestFinal)
        }
    }

    private fun applyIncoming(
        lines: List<SubtitleLine>,
        incoming: SubtitleLine,
        cap: Int,
    ): List<SubtitleLine>? {
        val existingIdx = lines.indexOfFirst { it.uttId == incoming.uttId }
        return if (existingIdx >= 0) {
            if (canReplace(lines[existingIdx], incoming)) {
                lines.toMutableList().apply { this[existingIdx] = incoming }
            } else {
                null
            }
        } else {
            val maxUttId = lines.maxOfOrNull { it.uttId } ?: 0
            if (incoming.uttId < maxUttId && incoming.status == SubtitleStatus.DRAFT) {
                null
            } else {
                (lines + incoming).sortedBy { it.uttId }.takeLast(cap)
            }
        }
    }

    private fun canReplace(
        existing: SubtitleLine,
        incoming: SubtitleLine,
    ): Boolean =
        when {
            existing.status == SubtitleStatus.FINAL && incoming.status == SubtitleStatus.DRAFT -> false
            existing.status == SubtitleStatus.FINAL &&
                existing.polishedByLlm &&
                !incoming.polishedByLlm -> false

            else -> true
        }
}
