package eu.darken.capod.pods.core.apple.ble.protocol

import eu.darken.capod.common.bluetooth.BleScanResult
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import java.time.Instant

class ContinuityProtocolTest : BaseTest() {

    private val decoder = ContinuityProtocol.Decoder()

    private fun scanWith(bytes: ByteArray) = BleScanResult(
        receivedAt = Instant.EPOCH,
        address = "11:22:33:44:55:66",
        rssi = -50,
        generatedAtNanos = 0L,
        manufacturerSpecificData = mapOf(ContinuityProtocol.APPLE_COMPANY_IDENTIFIER to bytes),
    )

    @Test
    fun `decodes multiple Continuity TLVs in order`() {
        val tlv1 = byteArrayOf(0x10, 0x02, 0x01, 0x02) // Nearby Info
        val tlv2 = byteArrayOf(0x07, 0x03, 0x01, 0x36, 0x20) // Proximity Pairing
        val messages = decoder.decode(scanWith(tlv1 + tlv2))

        messages shouldHaveSize 2
        messages[0].type shouldBe 0x10.toUByte()
        messages[1].type shouldBe 0x07.toUByte()
        messages[1].data.map { it.toInt() } shouldBe listOf(0x01, 0x36, 0x20)
    }

    @Test
    fun `truncated trailing TLV stops gracefully without throwing or dropping valid earlier TLV`() {
        val valid = byteArrayOf(0x07, 0x03, 0x01, 0x36, 0x20)
        val truncated = byteArrayOf(0x12, 0x19, 0xAA.toByte(), 0xBB.toByte()) // claims 25 bytes, only 2 left
        val messages = decoder.decode(scanWith(valid + truncated))

        messages shouldHaveSize 1
        messages[0].type shouldBe 0x07.toUByte()
        messages[0].data.map { it.toInt() } shouldBe listOf(0x01, 0x36, 0x20)
    }
}
