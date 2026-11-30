package com.livetranslate.mobile.domain.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class DrmSilenceDetectorTest {
    private val zeroFrame = ShortArray(320)
    private val speechFrame = ShortArray(320) { if (it == 10) 1200 else 0 }

    @Test
    fun `blocks on exact 150th consecutive zero frame when music is active`() {
        val detector = DrmSilenceDetector()
        repeat(149) {
            assertEquals(DrmDetectionState.CLEAR, detector.onPcmFrame(zeroFrame, isMusicActive = true))
        }
        assertEquals(149, detector.zeroFrameCount)

        assertEquals(DrmDetectionState.BLOCKED, detector.onPcmFrame(zeroFrame, isMusicActive = true))
        assertEquals(DrmDetectionState.BLOCKED, detector.state)
    }

    @Test
    fun `never blocks when music is inactive such as paused video`() {
        val detector = DrmSilenceDetector()
        repeat(300) {
            assertEquals(DrmDetectionState.CLEAR, detector.onPcmFrame(zeroFrame, isMusicActive = false))
        }
        assertEquals(0, detector.zeroFrameCount)
    }

    @Test
    fun `recovers immediately on first non-zero PCM sample`() {
        val detector = DrmSilenceDetector()
        repeat(150) { detector.onPcmFrame(zeroFrame, isMusicActive = true) }
        assertEquals(DrmDetectionState.BLOCKED, detector.state)

        assertEquals(DrmDetectionState.CLEAR, detector.onPcmFrame(speechFrame, isMusicActive = true))
        assertEquals(0, detector.zeroFrameCount)
    }

    @Test
    fun `reset clears accumulated state and invalid threshold throws`() {
        val detector = DrmSilenceDetector()
        repeat(150) { detector.onPcmFrame(zeroFrame, isMusicActive = true) }
        detector.reset()
        assertEquals(DrmDetectionState.CLEAR, detector.state)
        assertEquals(0, detector.zeroFrameCount)
        assertThrows<IllegalArgumentException> { DrmSilenceDetector(thresholdFrames = 0) }
    }
}
