package com.livetranslate.mobile.network

import kotlin.math.min

/**
 * Exponential backoff policy matching docs/01_PRD.md Section 5.4:
 * delay_k = min(16_000 ms, 500 ms * 2^k) + jitter(0..250 ms) for k in 0..5.
 */
class ReconnectBackoffPolicy(
    private val baseDelayMs: Long = BASE_DELAY_MS,
    private val maxDelayMs: Long = MAX_DELAY_MS,
    private val maxRetries: Int = MAX_RETRIES,
    private val jitterProvider: () -> Long = { (0L..MAX_JITTER_MS).random() },
) {
    fun canRetry(attemptIndex: Int): Boolean = attemptIndex in 0 until maxRetries

    fun nextDelayMs(attemptIndex: Int): Long {
        require(attemptIndex >= 0) { "attemptIndex must be non-negative" }
        val shift = min(attemptIndex, 10)
        val exponential = baseDelayMs * (1L shl shift)
        val capped = min(maxDelayMs, exponential)
        val jitter = jitterProvider().coerceIn(0L, MAX_JITTER_MS)
        return capped + jitter
    }

    companion object {
        const val BASE_DELAY_MS: Long = 500L
        const val MAX_DELAY_MS: Long = 16_000L
        const val MAX_JITTER_MS: Long = 250L
        const val MAX_RETRIES: Int = 6
    }
}
