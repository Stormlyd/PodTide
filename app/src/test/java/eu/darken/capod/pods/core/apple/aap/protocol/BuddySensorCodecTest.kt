package eu.darken.capod.pods.core.apple.aap.protocol

import eu.darken.capod.reaction.core.headgesture.HeadMotion
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Test
import testhelpers.shouldBe

class BuddySensorCodecTest {
    private fun hex(value: String) = value.split(Regex("\\s+")).filter(String::isNotEmpty).map { it.toInt(16).toByte() }.toByteArray()
    private val heart72 = hex("04 00 04 00 17 00 00 00 10 00 1A 00 08 01 3A 16 08 14 1A 12 00 48 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00 00")

    @Test
    fun `heart interval commands match source derived golden frames for both firmware families`() {
        assertArrayEquals(hex("04 00 04 00 17 00 00 00 10 00 0D 00 42 0B 08 13 10 02 1A 05 01 40 42 0F 00"), BuddySensorCodec.configure(19, 1_000_000, 0))
        assertArrayEquals(hex("04 00 04 00 17 00 00 00 10 00 0D 00 42 0B 08 54 10 02 1A 05 01 40 42 0F 00"), BuddySensorCodec.configure(84, 1_000_000, 0))
        assertArrayEquals(hex("04 00 04 00 17 00 00 00 10 00 0F 00 08 01 42 0B 08 13 10 02 1A 05 01 00 00 00 00"), BuddySensorCodec.configure(19, 0, 1))
    }

    @Test
    fun `heart reports cannot be classified as head motion`() {
        BuddySensorCodec.decodeHeartRate(heart72) shouldBe 72
        BuddySensorCodec.decodeMotion(heart72) shouldBe null
        val oldService = heart72.copyOf().apply { this[17] = 19 }
        BuddySensorCodec.decodeHeartRate(oldService) shouldBe 72
    }

    @Test
    fun `invalid status truncated protobuf and request service are not readings`() {
        BuddySensorCodec.decodeHeartRate(heart72.copyOf().apply { this[37] = 1 }) shouldBe null
        BuddySensorCodec.decodeHeartRate(heart72.copyOf(37)) shouldBe null
        BuddySensorCodec.decodeHeartRate(heart72.copyOf().apply { this[17] = 84 }) shouldBe null
        BuddySensorCodec.decodeHeartRate(hex("04 00 04 00 17 00 00 00 10 00 06 00 08 01 4A 02 08 13")) shouldBe null
    }

    @Test
    fun `typed head report decodes signed axes and never produces heart rate`() {
        val raw = hex("04 00 04 00 17 00 00 00 10 00 42 00 08 01 3A 3E 08 0E 1A 3A " + "00 ".repeat(58))
        raw[48] = 0x34; raw[49] = 0x12
        raw[50] = 0xFE.toByte(); raw[51] = 0xFF.toByte()
        BuddySensorCodec.decodeMotion(raw) shouldBe HeadMotion(4660, -2)
        BuddySensorCodec.decodeHeartRate(raw) shouldBe null
    }

    @Test
    fun `unknown protobuf fields do not shift the sensor payload`() {
        val raw = heart72.copyOf(heart72.size + 2)
        raw[10] = 0x1C
        raw[38] = 0x70; raw[39] = 0x01
        BuddySensorCodec.decodeHeartRate(raw) shouldBe 72
    }

    @Test
    fun `a long heart packet never enters the older motion decoder`() {
        val raw = heart72 + byteArrayOf(0x7A, 0x22) + ByteArray(34)
        raw[10] = 0x3E
        HeadMotionCodec.decode(raw) shouldBe null
    }

    @Test
    fun `AllDescriptorsRequest matches wire format`() {
        assertArrayEquals(
            hex("04 00 04 00 17 00 00 00 10 00 02 00 22 00"),
            BuddySensorCodec.encodeAllDescriptorsRequest(),
        )
    }

    @Test
    fun `observeMetadata extracts dynamic devmotion6 service ID and ACKs from SensorDataWX`() {
        // Descriptor 1: service=8, name="accel3"
        val accelName = "accel3".toByteArray(Charsets.US_ASCII)
        val desc1 = byteArrayOf(0x08, 0x08, 0x12, accelName.size.toByte()) + accelName
        // Descriptor 2: service=22 (0x16), name="com.apple.devmotion6" in UTF-16LE
        val motionUtf16Le = "devmotion6".encodeToByteArray().flatMap { listOf(it, 0.toByte()) }.toByteArray()
        val desc2 = byteArrayOf(0x08, 22, 0x12, motionUtf16Le.size.toByte()) + motionUtf16Le
        // Field 9 StartAck for service=22
        val ack = byteArrayOf(0x08, 22)

        val proto = byteArrayOf(0x2A, desc1.size.toByte()) + desc1 +
            byteArrayOf(0x2A, desc2.size.toByte()) + desc2 +
            byteArrayOf(0x4A, ack.size.toByte()) + ack
        val packet = hex("04 00 04 00 17 00 00 00 10 00") +
            byteArrayOf((proto.size and 0xFF).toByte(), ((proto.size ushr 8) and 0xFF).toByte()) +
            proto

        val meta = BuddySensorCodec.observeMetadata(packet)
        meta?.motionServiceId shouldBe 22
        meta?.advertisedServices shouldBe setOf(8, 22)
        meta?.ackServices shouldBe listOf(22)
    }

    @Test
    fun `decodeHead supports dynamic service IDs shorter 32B plus payloads field 3 stream and +2 declared length`() {
        // 36-byte motion block on dynamic service 6 (AirPods Max 2 / AirPods 5 style), with declaredLength = proto.size + 2
        val motionBlock = ByteArray(36)
        motionBlock[20] = 0x10; motionBlock[21] = 0x01 // o1 = 272
        motionBlock[28] = 0xE8.toByte(); motionBlock[29] = 0x03 // h = 1000
        motionBlock[30] = 0x18; motionBlock[31] = 0xFC.toByte() // v = -1000

        val cmd = byteArrayOf(0x08, 0x06, 0x1A, motionBlock.size.toByte()) + motionBlock
        val proto = byteArrayOf(0x3A, cmd.size.toByte()) + cmd
        val declaredPlusTwo = proto.size + 2
        val raw = hex("04 00 04 00 17 00 00 00 10 00") +
            byteArrayOf((declaredPlusTwo and 0xFF).toByte(), ((declaredPlusTwo ushr 8) and 0xFF).toByte()) +
            proto

        BuddySensorCodec.decodeMotion(raw, expectedMotionService = 6) shouldBe HeadMotion(1000, -1000)
        // Rejects non-matching service when expectedMotionService is known
        BuddySensorCodec.decodeMotion(raw, expectedMotionService = 22) shouldBe null

        // Field 3 (SensorStream) fallback
        val streamProto = byteArrayOf(0x1A, motionBlock.size.toByte()) + motionBlock
        val streamPacket = hex("04 00 04 00 17 00 00 00 10 00") +
            byteArrayOf(streamProto.size.toByte(), 0) +
            streamProto
        BuddySensorCodec.decodeMotion(streamPacket) shouldBe HeadMotion(1000, -1000)
    }

    @Test
    fun `RemoteHID 0x00000800 encodes control frames discovers deviceId and decodes input reports`() {
        val hostConnect = BuddySensorCodec.encodeRemoteHidHostConnect(generation = 1)
        assertArrayEquals(
            hex("04 00 04 00 17 00 00 08 00 00 08 00 00 01 00 00 00 02 00 00"),
            hostConnect,
        )
        val intervalFrame = BuddySensorCodec.encodeRemoteHidInterval(deviceId = 7, intervalMicros = 10_000, generation = 2)
        intervalFrame.copyOfRange(0, 10).toList() shouldBe hex("04 00 04 00 17 00 00 08 00 00").toList()

        // DeviceConnect announcement on deviceId = 9 advertising "devmotion"
        val descText = "apple-devmotion-hid".toByteArray(Charsets.US_ASCII)
        val connectLen = 4 + descText.size
        val connectHdr = (9 and 0x7F) or ((connectLen and 0x3FF) shl 7) or (0 shl 17)
        val connectSub = byteArrayOf(
            (connectHdr and 0xFF).toByte(),
            ((connectHdr ushr 8) and 0xFF).toByte(),
            ((connectHdr ushr 16) and 0xFF).toByte(),
            ((connectHdr ushr 24) and 0xFF).toByte(),
        ) + descText
        val connectBodyLen = 4 + connectSub.size
        val connectPacket = hex("04 00 04 00 17 00 00 08 00 00") +
            byteArrayOf(connectBodyLen.toByte(), 0, 0, 1, 0, 0) +
            connectSub

        val obs = BuddySensorCodec.observeMetadata(connectPacket)
        obs?.isRemoteHidFrame shouldBe true
        obs?.remoteHidMotionDeviceId shouldBe 9

        // InputReport (kind=2) WITH timestamp bit (1 shl 20): 8B timestamp + 1B reportId + 58B motion block
        val motion = ByteArray(58)
        motion[28] = 0xBC.toByte(); motion[29] = 0x02 // h = 700
        motion[30] = 0x44; motion[31] = 0xFD.toByte() // v = -700
        val reportPayload = ByteArray(8) + byteArrayOf(0x01) + motion
        val subLen = 4 + reportPayload.size
        val subHdr = (9 and 0x7F) or ((subLen and 0x3FF) shl 7) or (2 shl 17) or (1 shl 20)
        val reportSub = byteArrayOf(
            (subHdr and 0xFF).toByte(),
            ((subHdr ushr 8) and 0xFF).toByte(),
            ((subHdr ushr 16) and 0xFF).toByte(),
            ((subHdr ushr 24) and 0xFF).toByte(),
        ) + reportPayload
        val reportBodyLen = 4 + reportSub.size
        val reportPacket = hex("04 00 04 00 17 00 00 08 00 00") +
            byteArrayOf(reportBodyLen.toByte(), 0, 0, 2, 0, 0) +
            reportSub

        BuddySensorCodec.decodeMotion(reportPacket, expectedRemoteHidDeviceId = 9) shouldBe HeadMotion(700, -700)
        BuddySensorCodec.decodeMotion(reportPacket, expectedRemoteHidDeviceId = 7) shouldBe null
    }
}
