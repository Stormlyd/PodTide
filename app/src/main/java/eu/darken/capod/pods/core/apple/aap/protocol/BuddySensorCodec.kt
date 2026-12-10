package eu.darken.capod.pods.core.apple.aap.protocol

import eu.darken.capod.reaction.core.headgesture.HeadMotion
import eu.darken.capod.reaction.core.headgesture.HeadTrackingSample
import java.io.ByteArrayOutputStream

/**
 * RTBuddy SensorDataWX (`0x00100000`) & Apple RemoteHID (`0x00000800`) codec over AAP opcode `0x0017`.
 *
 * Supports:
 * - Dynamic discovery of `devmotion6` RTBuddy service IDs from `FIELD_DESCRIPTOR (5)` (fixing
 *   AirPods 5, AirPods Max 2, and newer firmware where `devmotion6` is not hardcoded to `14/16`).
 * - `AllDescriptorsRequest` (`0x22, 0x00`) when initial metadata burst was missed.
 * - Relaxed motion payload length (`>= 32` bytes) and `field 3` (`SensorStream`) fallback.
 * - Apple RemoteHID (`0x00000800`) host-connect, interval control, device-connect discovery, and
 *   58-byte input-report decoding (compatible with AirPods 3 and RemoteHID sensor firmware).
 */
object BuddySensorCodec {

    const val DEFAULT_REMOTE_HID_MOTION_DEVICE_ID = 7
    val HEART_RATE_SERVICES: Set<Int> = setOf(19, 20, 84)
    val KNOWN_FALLBACK_MOTION_SERVICES: Set<Int> = setOf(6, 14, 15, 16)

    private const val MIN_MOTION_PAYLOAD_SIZE = 32
    private const val STANDARD_MOTION_PAYLOAD_SIZE = 58

    private const val FIELD_SENSOR_STREAM = 3
    private const val FIELD_DESCRIPTOR = 5
    private const val FIELD_COMMAND = 7
    private const val FIELD_START_ACK = 9
    private const val FIELD_COMMAND_ACK = 12

    private const val REMOTE_HID_HEADER_SIZE = 12
    private const val REMOTE_HID_BODY_HEADER_SIZE = 4
    private const val REMOTE_HID_KIND_HOST_CONNECT = 0
    private const val REMOTE_HID_KIND_DEVICE_CONNECT = 0
    private const val REMOTE_HID_KIND_INPUT_REPORT = 2
    private const val REMOTE_HID_KIND_SET_REPORT = 3
    private const val REMOTE_HID_REPORT_TYPE_FEATURE: Byte = 0x02
    private const val REMOTE_HID_FEATURE_REPORT_INTERVAL: Byte = 0x01
    private const val REMOTE_HID_DEVICE_MASK = 0x7F
    private const val REMOTE_HID_LENGTH_MASK = 0x3FF
    private const val REMOTE_HID_TIMESTAMP_BIT = 1 shl 20

    private val SENSOR_WX_PREFIX = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0)
    private val REMOTE_HID_PREFIX = byteArrayOf(4, 0, 4, 0, 0x17, 0, 0, 0x08, 0, 0)

    data class SensorMetadataObservation(
        val advertisedServices: Set<Int> = emptySet(),
        val motionServiceId: Int? = null,
        val ackServices: List<Int> = emptyList(),
        val remoteHidMotionDeviceId: Int? = null,
        val isRemoteHidFrame: Boolean = false,
    ) {
        val hasAnyMetadata: Boolean
            get() = advertisedServices.isNotEmpty() ||
                motionServiceId != null ||
                ackServices.isNotEmpty() ||
                remoteHidMotionDeviceId != null ||
                isRemoteHidFrame
    }

    fun configure(service: Int, intervalMicros: Int, sequence: Int): ByteArray {
        require(service in 1..127 && intervalMicros >= 0 && sequence >= 0)
        val configuration = byteArrayOf(1) + ByteArray(4) { (intervalMicros ushr (8 * it)).toByte() }
        val setting = byteArrayOf(8) + varint(service) + byteArrayOf(0x10, 2, 0x1A, 5) + configuration
        val seq = if (sequence == 0) byteArrayOf() else byteArrayOf(8) + varint(sequence)
        val protobuf = seq + byteArrayOf(0x42) + varint(setting.size) + setting
        return SENSOR_WX_PREFIX + byteArrayOf(protobuf.size.toByte(), (protobuf.size ushr 8).toByte()) + protobuf
    }

    /** SensorDataWX `AllDescriptorsRequest` (protobuf field 4 empty message: `0x22, 0x00`). */
    fun encodeAllDescriptorsRequest(): ByteArray = byteArrayOf(
        4, 0, 4, 0, 0x17, 0, 0, 0, 0x10, 0, 2, 0, 0x22, 0,
    )

    fun encodeRemoteHidHostConnect(generation: Int): ByteArray =
        encodeRemoteHidPacket(
            generation = generation,
            subPacket = encodeRemoteHidSubPacket(
                deviceId = 0,
                kind = REMOTE_HID_KIND_HOST_CONNECT,
                payload = ByteArray(0),
            ),
        )

    fun encodeRemoteHidInterval(deviceId: Int, intervalMicros: Int, generation: Int): ByteArray {
        require(deviceId in 0..127 && intervalMicros >= 0)
        val payload = byteArrayOf(
            REMOTE_HID_REPORT_TYPE_FEATURE,
            REMOTE_HID_FEATURE_REPORT_INTERVAL,
            (intervalMicros and 0xFF).toByte(),
            ((intervalMicros ushr 8) and 0xFF).toByte(),
            ((intervalMicros ushr 16) and 0xFF).toByte(),
            ((intervalMicros ushr 24) and 0xFF).toByte(),
        )
        return encodeRemoteHidPacket(
            generation = generation,
            subPacket = encodeRemoteHidSubPacket(
                deviceId = deviceId,
                kind = REMOTE_HID_KIND_SET_REPORT,
                payload = payload,
            ),
        )
    }

    /**
     * Inspects any `0x17` packet for RTBuddy `FIELD_DESCRIPTOR (5)` / ACK metadata or RemoteHID
     * `DeviceConnect` announcements without requiring head tracking to be active.
     */
    fun observeMetadata(raw: ByteArray): SensorMetadataObservation? {
        if (hasPrefix(raw, SENSOR_WX_PREFIX)) {
            val top = sensorWxFields(raw) ?: return null
            val advertised = linkedSetOf<Int>()
            var motionService: Int? = null
            val acks = mutableListOf<Int>()

            for (field in top) {
                val bytes = field.bytes ?: continue
                when (field.number) {
                    FIELD_DESCRIPTOR -> {
                        val nested = fields(bytes) ?: continue
                        val service = nested.lastOrNull { it.number == 1 }?.integer?.toInt() ?: continue
                        val descBytes = nested.lastOrNull { it.number == 2 }?.bytes ?: continue
                        if (service in 1..127) {
                            advertised += service
                            if (isMotionDescriptor(descBytes)) {
                                motionService = service
                            }
                        }
                    }

                    FIELD_START_ACK, FIELD_COMMAND_ACK -> {
                        val nested = fields(bytes) ?: continue
                        val service = nested.lastOrNull { it.number == 1 }?.integer?.toInt() ?: continue
                        if (service in 1..127) {
                            acks += service
                        }
                    }
                }
            }

            val obs = SensorMetadataObservation(
                advertisedServices = advertised,
                motionServiceId = motionService,
                ackServices = acks,
            )
            return obs.takeIf { it.hasAnyMetadata }
        }

        if (hasPrefix(raw, REMOTE_HID_PREFIX)) {
            val bodyEnd = remoteHidBodyEnd(raw) ?: return null
            var discoveredDeviceId: Int? = null
            var index = REMOTE_HID_HEADER_SIZE + REMOTE_HID_BODY_HEADER_SIZE
            while (index + 4 <= bodyEnd) {
                val header = u32Le(raw, index)
                val length = (header ushr 7) and REMOTE_HID_LENGTH_MASK
                if (length < 4 || index + length > bodyEnd) break
                val kind = (header ushr 17) and 0x07
                val deviceId = header and REMOTE_HID_DEVICE_MASK
                if (kind == REMOTE_HID_KIND_DEVICE_CONNECT && length > 4) {
                    val descSlice = raw.copyOfRange(index + 4, index + length)
                    if (isMotionDescriptor(descSlice)) {
                        discoveredDeviceId = deviceId
                    }
                }
                index += length
            }
            return SensorMetadataObservation(
                remoteHidMotionDeviceId = discoveredDeviceId,
                isRemoteHidFrame = true,
            )
        }

        return null
    }

    fun decodeHeartRate(raw: ByteArray): Int? {
        val report = commandReport(raw) ?: return null
        if (report.service !in setOf(19, 20) || report.payload.size != 18 || report.payload[17] != 0.toByte()) return null
        return (report.payload[1].toInt() and 0xFF).takeIf { it != 0 }
    }

    fun decodeMotion(
        raw: ByteArray,
        expectedMotionService: Int? = null,
        expectedRemoteHidDeviceId: Int? = null,
    ): HeadMotion? = decodeHead(raw, 0L, expectedMotionService, expectedRemoteHidDeviceId)?.motion

    fun decodeHead(
        raw: ByteArray,
        receivedAtMs: Long,
        expectedMotionService: Int? = null,
        expectedRemoteHidDeviceId: Int? = null,
    ): HeadTrackingSample? {
        if (hasPrefix(raw, SENSOR_WX_PREFIX)) {
            val top = sensorWxFields(raw) ?: return null
            val validExpected = expectedMotionService?.takeIf { it in 1..127 }

            val cmdBytes = top.lastOrNull { it.number == FIELD_COMMAND }?.bytes
            if (cmdBytes != null) {
                val nested = fields(cmdBytes)
                val service = nested?.lastOrNull { it.number == 1 }?.integer?.toInt()
                val payload = nested?.lastOrNull { it.number == 3 }?.bytes
                if (service != null && payload != null && service in 1..127 && service !in HEART_RATE_SERVICES) {
                    val matches = if (validExpected != null) {
                        service == validExpected && payload.size >= MIN_MOTION_PAYLOAD_SIZE
                    } else {
                        service in KNOWN_FALLBACK_MOTION_SERVICES && payload.size == STANDARD_MOTION_PAYLOAD_SIZE
                    }
                    if (matches) {
                        return sampleFromMotionBlock(payload, 0, receivedAtMs)
                    }
                }
            }

            val streamPayload = top.lastOrNull { it.number == FIELD_SENSOR_STREAM }?.bytes
            if (streamPayload != null && streamPayload.size >= MIN_MOTION_PAYLOAD_SIZE) {
                return sampleFromMotionBlock(streamPayload, 0, receivedAtMs)
            }
            return null
        }

        if (hasPrefix(raw, REMOTE_HID_PREFIX)) {
            return decodeRemoteHidHead(raw, receivedAtMs, expectedRemoteHidDeviceId)
        }

        return null
    }

    private fun decodeRemoteHidHead(
        raw: ByteArray,
        receivedAtMs: Long,
        expectedRemoteHidDeviceId: Int?,
    ): HeadTrackingSample? {
        val bodyEnd = remoteHidBodyEnd(raw) ?: return null
        val targetDevice = expectedRemoteHidDeviceId?.takeIf { it in 0..127 }
        var index = REMOTE_HID_HEADER_SIZE + REMOTE_HID_BODY_HEADER_SIZE
        while (index + 4 <= bodyEnd) {
            val header = u32Le(raw, index)
            val length = (header ushr 7) and REMOTE_HID_LENGTH_MASK
            if (length < 4 || index + length > bodyEnd) return null
            val kind = (header ushr 17) and 0x07
            val deviceId = header and REMOTE_HID_DEVICE_MASK
            if (kind == REMOTE_HID_KIND_INPUT_REPORT && (targetDevice == null || deviceId == targetDevice)) {
                val hasTimestamp = (header and REMOTE_HID_TIMESTAMP_BIT) != 0
                val motionOffset = index + 4 + if (hasTimestamp) 9 else 1
                val subEnd = index + length
                if (subEnd - motionOffset >= MIN_MOTION_PAYLOAD_SIZE) {
                    return sampleFromMotionBlock(raw, motionOffset, receivedAtMs)
                }
            }
            index += length
        }
        return null
    }

    private fun sampleFromMotionBlock(buffer: ByteArray, baseOffset: Int, receivedAtMs: Long): HeadTrackingSample {
        fun i16(rel: Int): Int {
            val off = baseOffset + rel
            return ((buffer[off].toInt() and 0xFF) or (buffer[off + 1].toInt() shl 8)).toShort().toInt()
        }
        return HeadTrackingSample(
            HeadMotion(horizontal = i16(28), vertical = i16(30)),
            i16(20),
            i16(22),
            i16(24),
            receivedAtMs,
        )
    }

    private data class Report(val service: Int, val payload: ByteArray)
    private data class Field(val number: Int, val integer: Long? = null, val bytes: ByteArray? = null)

    private fun commandReport(raw: ByteArray): Report? {
        if (!hasPrefix(raw, SENSOR_WX_PREFIX)) return null
        val top = sensorWxFields(raw) ?: return null
        val command = top.lastOrNull { it.number == FIELD_COMMAND }?.bytes ?: return null
        val nested = fields(command) ?: return null
        val service = nested.lastOrNull { it.number == 1 }?.integer ?: return null
        val payload = nested.lastOrNull { it.number == 3 }?.bytes ?: return null
        if (service !in 1..127) return null
        return Report(service.toInt(), payload)
    }

    /**
     * Parses top-level SensorDataWX protobuf fields starting at byte 12.
     * Supports both `declaredLength == protobuf.size` and `declaredLength == protobuf.size + 2`
     * (firmware variants that include the 2-byte `0x0010` log_type in the u16 length field).
     */
    private fun sensorWxFields(raw: ByteArray): List<Field>? {
        if (raw.size < 12) return null
        val declared = u16Le(raw, 10)
        if (declared <= 0 || declared > 4_098) return null

        val available = raw.size - 12
        if (declared <= 4_096 && declared <= available) {
            fields(raw.copyOfRange(12, 12 + declared))?.let { return it }
        }
        val adjusted = declared - 2
        if (adjusted in 1..4_096 && adjusted <= available) {
            fields(raw.copyOfRange(12, 12 + adjusted))?.let { return it }
        }
        return null
    }

    private fun remoteHidBodyEnd(raw: ByteArray): Int? {
        if (raw.size < REMOTE_HID_HEADER_SIZE + REMOTE_HID_BODY_HEADER_SIZE) return null
        val bodyLength = u16Le(raw, 10)
        if (bodyLength < REMOTE_HID_BODY_HEADER_SIZE || bodyLength > 4_096) return null
        val bodyEnd = REMOTE_HID_HEADER_SIZE + bodyLength
        return if (bodyEnd <= raw.size) bodyEnd else null
    }

    private fun encodeRemoteHidPacket(generation: Int, subPacket: ByteArray): ByteArray {
        val bodySize = 4 + subPacket.size
        val out = ByteArray(12 + bodySize)
        REMOTE_HID_PREFIX.copyInto(out, 0)
        out[10] = (bodySize and 0xFF).toByte()
        out[11] = ((bodySize ushr 8) and 0xFF).toByte()
        out[12] = 0x00 // transport version
        out[13] = (generation and 0xFF).toByte()
        out[14] = 0x00
        out[15] = 0x00 // side flags
        subPacket.copyInto(out, 16)
        return out
    }

    private fun encodeRemoteHidSubPacket(deviceId: Int, kind: Int, payload: ByteArray): ByteArray {
        val length = 4 + payload.size
        val header = (deviceId and REMOTE_HID_DEVICE_MASK) or
            ((length and REMOTE_HID_LENGTH_MASK) shl 7) or
            ((kind and 0x07) shl 17)
        val out = ByteArray(length)
        out[0] = (header and 0xFF).toByte()
        out[1] = ((header ushr 8) and 0xFF).toByte()
        out[2] = ((header ushr 16) and 0xFF).toByte()
        out[3] = ((header ushr 24) and 0xFF).toByte()
        payload.copyInto(out, 4)
        return out
    }

    private fun isMotionDescriptor(descriptor: ByteArray): Boolean {
        if (descriptor.isEmpty()) return false
        val ascii = String(descriptor, Charsets.ISO_8859_1).lowercase()
        if (ascii.contains("devmotion") || ascii.contains("motion6")) return true

        if (descriptor.size >= 14) {
            val utf16Le = buildString(descriptor.size / 2) {
                var i = 0
                while (i + 1 < descriptor.size) {
                    val code = (descriptor[i].toInt() and 0xFF) or ((descriptor[i + 1].toInt() and 0xFF) shl 8)
                    append(code.toChar())
                    i += 2
                }
            }.lowercase()
            if (utf16Le.contains("devmotion") || utf16Le.contains("motion6")) return true

            val utf16Be = buildString(descriptor.size / 2) {
                var i = 0
                while (i + 1 < descriptor.size) {
                    val code = ((descriptor[i].toInt() and 0xFF) shl 8) or (descriptor[i + 1].toInt() and 0xFF)
                    append(code.toChar())
                    i += 2
                }
            }.lowercase()
            if (utf16Be.contains("devmotion") || utf16Be.contains("motion6")) return true
        }
        return false
    }

    private fun hasPrefix(raw: ByteArray, prefix: ByteArray): Boolean {
        if (raw.size < prefix.size) return false
        for (i in prefix.indices) {
            if (raw[i] != prefix[i]) return false
        }
        return true
    }

    private fun u16Le(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or ((data[offset + 1].toInt() and 0xFF) shl 8)

    private fun u32Le(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8) or
            ((data[offset + 2].toInt() and 0xFF) shl 16) or
            ((data[offset + 3].toInt() and 0xFF) shl 24)

    /** Bounded protobuf parser: skip unknown fields without assuming positional offsets. */
    private fun fields(data: ByteArray): List<Field>? {
        var offset = 0
        fun readVarint(): Long? {
            var result = 0L
            for (index in 0..9) {
                if (offset >= data.size) return null
                val b = data[offset++].toInt() and 0xFF
                if (index == 9 && b > 1) return null
                result = result or ((b and 0x7F).toLong() shl (index * 7))
                if (b and 0x80 == 0) return result
            }
            return null
        }
        val result = mutableListOf<Field>()
        while (offset < data.size) {
            val tag = readVarint() ?: return null
            if (tag <= 0 || tag > Int.MAX_VALUE) return null
            val number = (tag ushr 3).toInt()
            if (number == 0) return null
            when ((tag and 7).toInt()) {
                0 -> result += Field(number, integer = readVarint() ?: return null)
                1, 5 -> {
                    val size = if (tag and 7 == 1L) 8 else 4
                    if (size > data.size - offset) return null
                    offset += size
                }
                2 -> {
                    val size = readVarint() ?: return null
                    if (size < 0 || size > data.size - offset) return null
                    result += Field(number, bytes = data.copyOfRange(offset, offset + size.toInt()))
                    offset += size.toInt()
                }
                else -> return null
            }
        }
        return result
    }

    private fun varint(value: Int): ByteArray {
        var remaining = value
        val bytes = ByteArrayOutputStream()
        while (remaining and -128 != 0) {
            bytes.write((remaining and 127) or 128)
            remaining = remaining ushr 7
        }
        bytes.write(remaining)
        return bytes.toByteArray()
    }
}
