package eu.darken.capod.pods.core.apple.aap.protocol

import eu.darken.capod.reaction.core.headgesture.HeadMotion
import eu.darken.capod.reaction.core.headgesture.HeadTrackingSample

object HeadMotionCodec {
    fun decode(
        raw: ByteArray,
        expectedMotionService: Int? = null,
        expectedRemoteHidDeviceId: Int? = null,
    ): HeadMotion? = BuddySensorCodec.decodeMotion(raw, expectedMotionService, expectedRemoteHidDeviceId)

    fun decodeSample(
        raw: ByteArray,
        receivedAtMs: Long,
        expectedMotionService: Int? = null,
        expectedRemoteHidDeviceId: Int? = null,
    ): HeadTrackingSample? =
        BuddySensorCodec.decodeHead(raw, receivedAtMs, expectedMotionService, expectedRemoteHidDeviceId)
}
