package eu.darken.capod.pods.core.apple.ble

import eu.darken.capod.pods.core.apple.ble.devices.BaseBlePodsTest
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.pods.core.apple.ble.devices.airpods.AirPodsGen5
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.instanceOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class AppleFactoryTest : BaseBlePodsTest() {

    @Test
    fun `decodes ProximityPairing 0x07 TLV even when preceded by Nearby Info 0x10 TLV`() = runTest {
        // 0x10 Nearby Info (len=3: 05 12 18) followed by 0x07 AirPods Gen 5 Proximity Pairing (len=25, prefix=01, model=36 20)
        val multiTlvHex = "10 03 05 12 18 " +
            "07 19 01 36 20 55 AA 56 31 00 00 6F E4 DF 10 AF 10 60 81 03 3B 76 D9 C7 11 22 88"

        create<DualApplePods>(multiTlvHex) {
            this shouldBe instanceOf<AirPodsGen5>()
        }
    }

    @Test
    fun `decodes ProximityPairing 0x07 TLV even when followed by truncated trailing TLV`() = runTest {
        val withTruncatedTailHex =
            "07 19 01 36 20 55 AA 56 31 00 00 6F E4 DF 10 AF 10 60 81 03 3B 76 D9 C7 11 22 88 " +
            "12 19 AA BB"

        create<DualApplePods>(withTruncatedTailHex) {
            this shouldBe instanceOf<AirPodsGen5>()
        }
    }
}
