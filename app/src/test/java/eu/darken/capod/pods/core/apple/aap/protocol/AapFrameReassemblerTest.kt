package eu.darken.capod.pods.core.apple.aap.protocol

import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class AapFrameReassemblerTest : BaseTest() {

    @Test
    fun `normal single AAP frames pass through unchanged`() {
        val reassembler = AapFrameReassembler()
        val earFrame = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x00, 0x00)
        val out = reassembler.feed(earFrame)
        out shouldHaveSize 1
        out.first().toList() shouldBe earFrame.toList()
    }

    @Test
    fun `split 0x17 RTBuddy frame is reassembled across multiple chunks`() {
        val reassembler = AapFrameReassembler()
        val body = ByteArray(1200) { (it and 0xFF).toByte() }
        val header = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x17, 0x00, 0x00, 0x00,
            0x10, 0x00,
            (body.size and 0xFF).toByte(),
            ((body.size ushr 8) and 0xFF).toByte(),
        )
        val full = header + body

        val part1 = full.copyOfRange(0, 600)
        val part2 = full.copyOfRange(600, full.size)

        reassembler.feed(part1) shouldBe emptyList()
        val assembled = reassembler.feed(part2)
        assembled shouldHaveSize 1
        assembled.first().toList() shouldBe full.toList()
    }

    @Test
    fun `stale partial 0x17 frame recovers cleanly when a new AAP header arrives`() {
        val reassembler = AapFrameReassembler()
        val truncated0x17 = byteArrayOf(
            0x04, 0x00, 0x04, 0x00,
            0x17, 0x00, 0x00, 0x00,
            0x10, 0x00, 0x64, 0x00, // declares 100 bytes, only 4 provided
            0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte(),
        )
        val nextFrame = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x06, 0x00, 0x01, 0x01)

        reassembler.feed(truncated0x17) shouldBe emptyList()
        val recovered = reassembler.feed(nextFrame)
        recovered shouldHaveSize 1
        recovered.first().toList() shouldBe nextFrame.toList()
    }
}
