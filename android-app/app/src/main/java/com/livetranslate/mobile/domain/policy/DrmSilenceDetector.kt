package com.livetranslate.mobile.domain.policy

/**
 * Deterministic DRM silence detector (docs/01_PRD.md Sec. 3 #7 & Sec. 5.4).
 *
 * Flags [DrmDetectionState.BLOCKED] when exactly [thresholdFrames] (150 x 20 ms = 3,000 ms)
 * consecutive all-zero PCM frames are observed while [isMusicActive] is true.
 * Zero heap allocations per frame.
 */
enum class DrmDetectionState {
    CLEAR,
    BLOCKED,
}

class DrmSilenceDetector(
    private val thresholdFrames: Int = DRM_SILENCE_THRESHOLD_FRAMES,
) {
    private var consecutiveZeroFrames: Int = 0
    private var currentState: DrmDetectionState = DrmDetectionState.CLEAR

    init {
        require(thresholdFrames > 0) { "thresholdFrames must be positive" }
    }

    val state: DrmDetectionState
        get() = currentState

    val zeroFrameCount: Int
        get() = consecutiveZeroFrames

    fun onPcmFrame(
        pcmFrame: ShortArray,
        isMusicActive: Boolean,
    ): DrmDetectionState {
        if (!isMusicActive) {
            consecutiveZeroFrames = 0
            currentState = DrmDetectionState.CLEAR
            return currentState
        }

        if (isAllZeroPcm(pcmFrame)) {
            if (consecutiveZeroFrames < thresholdFrames) {
                consecutiveZeroFrames += 1
            }
            if (consecutiveZeroFrames >= thresholdFrames) {
                currentState = DrmDetectionState.BLOCKED
            }
        } else {
            consecutiveZeroFrames = 0
            currentState = DrmDetectionState.CLEAR
        }
        return currentState
    }

    fun reset() {
        consecutiveZeroFrames = 0
        currentState = DrmDetectionState.CLEAR
    }

    private fun isAllZeroPcm(pcmFrame: ShortArray): Boolean {
        for (i in pcmFrame.indices) {
            if (pcmFrame[i] != 0.toShort()) {
                return false
            }
        }
        return true
    }

    companion object {
        const val DRM_SILENCE_THRESHOLD_FRAMES: Int = 150
    }
}
