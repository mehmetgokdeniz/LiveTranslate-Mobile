package com.livetranslate.mobile.domain.policy

import com.livetranslate.mobile.data.local.entity.HistoryUtteranceEntity
import java.util.Locale

/**
 * Deterministic SubRip (.srt) and plain-text (.txt) exporter for saved subtitle sessions.
 */
object SrtExporter {
    private const val DEFAULT_CUE_DURATION_MS: Long = 3_000L
    private const val MIN_CUE_DURATION_MS: Long = 800L

    fun exportSrt(
        sessionStartUtcMs: Long,
        utterances: List<HistoryUtteranceEntity>,
        includeSourceText: Boolean = false,
    ): String {
        if (utterances.isEmpty()) return ""
        val sorted = utterances.sortedBy { it.uttId }
        return buildString {
            sorted.forEachIndexed { index, utt ->
                val startOffset = (utt.spokenAtUtcMs - sessionStartUtcMs).coerceAtLeast(0L)
                val nextStart =
                    sorted
                        .getOrNull(index + 1)
                        ?.let {
                            (it.spokenAtUtcMs - sessionStartUtcMs).coerceAtLeast(
                                startOffset + MIN_CUE_DURATION_MS,
                            )
                        }
                val endOffset =
                    if (nextStart != null && nextStart < startOffset + DEFAULT_CUE_DURATION_MS) {
                        nextStart
                    } else {
                        startOffset + DEFAULT_CUE_DURATION_MS
                    }

                appendLine(index + 1)
                appendLine("${formatTimestamp(startOffset)} --> ${formatTimestamp(endOffset)}")
                if (includeSourceText && utt.sourceText.isNotBlank()) {
                    appendLine(utt.sourceText.trim())
                }
                appendLine(utt.translatedText.trim())
                if (index < sorted.lastIndex) {
                    appendLine()
                }
            }
        }
    }

    fun exportPlainText(
        utterances: List<HistoryUtteranceEntity>,
        includeSourceText: Boolean = true,
    ): String =
        utterances
            .sortedBy { it.uttId }
            .joinToString(separator = "\n\n") { utt ->
                if (includeSourceText && utt.sourceText.isNotBlank()) {
                    "${utt.sourceText.trim()}\n${utt.translatedText.trim()}"
                } else {
                    utt.translatedText.trim()
                }
            }

    internal fun formatTimestamp(offsetMs: Long): String {
        val safeMs = offsetMs.coerceAtLeast(0L)
        val hours = safeMs / 3_600_000L
        val minutes = (safeMs % 3_600_000L) / 60_000L
        val seconds = (safeMs % 60_000L) / 1_000L
        val millis = safeMs % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }
}
