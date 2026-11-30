package com.livetranslate.mobile.audio

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Fixed-capacity circular FIFO buffer holding up to [capacity] encoded 20 ms Opus frames
 * (default 150 frames = 3,000 ms per docs/01_PRD.md Sec. 5.4) for lossless Wi-Fi/5G handover.
 *
 * Pre-allocates slot arrays so pushing frames on the real-time audio thread performs zero
 * heap allocations. When full, the oldest frame is overwritten cleanly.
 */
class AudioRingBuffer(
    val capacity: Int = DEFAULT_CAPACITY_FRAMES,
    private val maxFrameBytes: Int = AudioCodecSpec.MAX_OPUS_PACKET_BYTES,
) {
    private val lock = ReentrantLock()
    private val slots = Array(capacity) { ByteArray(maxFrameBytes) }
    private val lengths = IntArray(capacity)
    private var head: Int = 0
    private var tail: Int = 0
    private var count: Int = 0

    init {
        require(capacity > 0) { "AudioRingBuffer capacity must be positive" }
        require(maxFrameBytes > 0) { "maxFrameBytes must be positive" }
    }

    val size: Int
        get() = lock.withLock { count }

    fun push(
        frameData: ByteArray,
        length: Int,
    ) {
        require(length in 1..maxFrameBytes) { "Frame length $length out of bounds 1..$maxFrameBytes" }
        lock.withLock {
            frameData.copyInto(
                destination = slots[tail],
                destinationOffset = 0,
                startIndex = 0,
                endIndex = length,
            )
            lengths[tail] = length
            if (count == capacity) {
                head = (head + 1) % capacity
            } else {
                count += 1
            }
            tail = (tail + 1) % capacity
        }
    }

    /** Drains all buffered frames in strict FIFO order and resets buffer to empty. */
    fun drainAll(): List<ByteArray> =
        lock.withLock {
            if (count == 0) {
                return emptyList()
            }
            val result = ArrayList<ByteArray>(count)
            repeat(count) {
                val len = lengths[head]
                result.add(slots[head].copyOf(len))
                head = (head + 1) % capacity
            }
            head = 0
            tail = 0
            count = 0
            result
        }

    fun clear() {
        lock.withLock {
            head = 0
            tail = 0
            count = 0
        }
    }

    companion object {
        const val DEFAULT_CAPACITY_FRAMES: Int = 150
    }
}
