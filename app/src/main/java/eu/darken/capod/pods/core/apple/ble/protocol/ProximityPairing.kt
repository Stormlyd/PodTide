package eu.darken.capod.pods.core.apple.ble.protocol

import android.bluetooth.le.ScanFilter
import dagger.Reusable
import eu.darken.capod.common.debug.logging.Logging.Priority.DEBUG
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import javax.inject.Inject


object ProximityPairing {

    @Reusable
    class Decoder @Inject constructor() {
        fun decode(message: ContinuityProtocol.Message): ProximityMessage? {
            if (message.type != CONTINUITY_PROTOCOL_MESSAGE_TYPE_PROXIMITY_PAIRING) {
                log(TAG) { "Not a proximity pairing message: $message" }
                return null
            }

            // Pods also emit type 0x07 frames whose payload does not use the plaintext status
            // format, e.g. prefix 0x07 from the identity address on connect (#603). Their bytes
            // are garbage at the standard offsets and would create a ghost device.
            if (message.data.firstOrNull() != PAIRING_MESSAGE_PREFIX) {
                log(TAG, DEBUG) {
                    val hex = message.data.joinToString(" ") { "%02X".format(it.toInt()) }
                    "Dropping proximity pairing message with unsupported prefix: [$hex]"
                }
                return null
            }

            return ProximityMessage(
                type = message.type,
                length = message.length,
                data = message.data
            )
        }
    }

    fun getBleScanFilter(): Set<ScanFilter> {
        val manufacturerData = byteArrayOf(CONTINUITY_PROTOCOL_MESSAGE_TYPE_PROXIMITY_PAIRING.toByte())
        val manufacturerDataMask = byteArrayOf(0xFF.toByte())
        val builder = ScanFilter.Builder().apply {
            setManufacturerData(
                ContinuityProtocol.APPLE_COMPANY_IDENTIFIER,
                manufacturerData,
                manufacturerDataMask,
            )
        }
        return setOf(builder.build())
    }

    internal val CONTINUITY_PROTOCOL_MESSAGE_TYPE_PROXIMITY_PAIRING = 0x07.toUByte()

    // This is the default message length among official Apple devices, clones may have different length
    internal const val PAIRING_MESSAGE_LENGTH = 25

    // First payload byte of every known plaintext status broadcast, including pairing mode
    internal val PAIRING_MESSAGE_PREFIX = 0x01.toUByte()

    private val TAG = logTag("Pod", "Apple", "ProximityPairing")
}
