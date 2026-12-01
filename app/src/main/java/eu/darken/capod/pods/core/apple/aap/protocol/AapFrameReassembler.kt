package eu.darken.capod.pods.core.apple.aap.protocol

import java.io.ByteArrayOutputStream

/**
 * Reassembles split L2CAP frames for large AAP 0x0017 (BUDDY_COMMAND) payloads while passing
 * normal single-read SEQPACKET frames straight through without adding latency.
 *
 * RTBuddy / ServiceInfo 0x17 payloads use a 12-byte header:
 *   `04 00 04 00 17 00 00 00 10 00 <lenLo> <lenHi>`
 * followed by `<len>` bytes (up to 4096B). When a device splits a large descriptor/sensor frame
 * across multiple L2CAP reads, this reassembler accumulates continuation chunks until
 * `12 + len` bytes are collected. If a new valid AAP header arrives mid-accumulation, any stale
 * partial frame is dropped cleanly so the reader never wedges.
 */
internal class AapFrameReassembler {

    private var pendingBuffer: ByteArrayOutputStream? = null
    private var expectedTotalLength: Int = 0

    fun feed(chunk: ByteArray): List<ByteArray> {
        if (chunk.isEmpty()) return emptyList()

        val active = pendingBuffer
        if (active != null) {
            // If a fresh AAP frame header arrives before the previous 0x17 completed, recover cleanly.
            if (looksLikeAapPacketHeader(chunk)) {
                reset()
            } else {
                active.write(chunk)
                val expected = expectedTotalLength
                if (active.size() >= expected) {
                    val complete = active.toByteArray()
                    reset()
                    return if (complete.size == expected) {
                        listOf(complete)
                    } else {
                        val first = complete.copyOfRange(0, expected)
                        val rest = complete.copyOfRange(expected, complete.size)
                        listOf(first) + feed(rest)
                    }
                }
                return emptyList()
            }
        }

        // Check for a split 0x0017 RTBuddy/ServiceInfo frame whose declared length exceeds this chunk.
        if (isBuddyLengthPrefixedHeader(chunk)) {
            val bodyLen = (chunk[10].toInt() and 0xFF) or ((chunk[11].toInt() and 0xFF) shl 8)
            if (bodyLen in 1..MAX_REASSEMBLED_BODY) {
                val totalLen = BUDDY_HEADER_LEN + bodyLen
                if (chunk.size < totalLen) {
                    pendingBuffer = ByteArrayOutputStream(totalLen).apply { write(chunk) }
                    expectedTotalLength = totalLen
                    return emptyList()
                }
            }
        }

        return listOf(chunk)
    }

    fun reset() {
        pendingBuffer = null
        expectedTotalLength = 0
    }

    companion object {
        private const val BUDDY_HEADER_LEN = 12
        private const val MAX_REASSEMBLED_BODY = 8192
        private val BUDDY_LEN_PREFIX = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x17, 0x00,
            0x00, 0x00, 0x10, 0x00,
        )

        private fun isBuddyLengthPrefixedHeader(data: ByteArray): Boolean {
            if (data.size < BUDDY_HEADER_LEN) return false
            for (i in BUDDY_LEN_PREFIX.indices) {
                if (data[i] != BUDDY_LEN_PREFIX[i]) return false
            }
            return true
        }

        private fun looksLikeAapPacketHeader(data: ByteArray): Boolean {
            if (data.size < 4) return false
            val type = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
            val service = (data[2].toInt() and 0xFF) or ((data[3].toInt() and 0xFF) shl 8)
            return service == 0x0004 && type in 0x0000..0x0004
        }
    }
}
