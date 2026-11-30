package com.livetranslate.mobile.audio

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class AudioRingBufferTest {
    @Test
    fun `drains frames in strict FIFO order and empties buffer`() {
        val buffer = AudioRingBuffer(capacity = 4)
        buffer.push(byteArrayOf(1, 2), 2)
        buffer.push(byteArrayOf(3, 4, 5), 3)
        assertEquals(2, buffer.size)

        val drained = buffer.drainAll()
        assertEquals(2, drained.size)
        assertArrayEquals(byteArrayOf(1, 2), drained[0])
        assertArrayEquals(byteArrayOf(3, 4, 5), drained[1])
        assertEquals(0, buffer.size)
        assertTrue(buffer.drainAll().isEmpty())
    }

    @Test
    fun `overwrites oldest frames cleanly beyond 150-frame 3-second capacity`() {
        val buffer = AudioRingBuffer()
        assertEquals(150, buffer.capacity)

        for (i in 0 until 170) {
            val frame = byteArrayOf((i and 0xFF).toByte())
            buffer.push(frame, 1)
        }
        assertEquals(150, buffer.size)

        val drained = buffer.drainAll()
        assertEquals(150, drained.size)
        assertEquals(20.toByte(), drained.first()[0])
        assertEquals(169.toByte(), drained.last()[0])
    }

    @Test
    fun `clear resets state and rejects invalid lengths`() {
        val buffer = AudioRingBuffer(capacity = 2, maxFrameBytes = 10)
        buffer.push(byteArrayOf(7), 1)
        buffer.clear()
        assertEquals(0, buffer.size)
        assertThrows<IllegalArgumentException> { buffer.push(byteArrayOf(1), 0) }
        assertThrows<IllegalArgumentException> { buffer.push(ByteArray(11), 11) }
        assertThrows<IllegalArgumentException> { AudioRingBuffer(capacity = 0) }
    }
}
