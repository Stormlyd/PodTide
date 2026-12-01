package eu.darken.capod.pods.core.apple.ble.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import testhelpers.TestApplication

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = TestApplication::class)
class ProximityPairingTest {

    @Test
    fun `getBleScanFilter uses 1-byte Continuity 0x07 filter with full 0xFF mask`() {
        val filters = ProximityPairing.getBleScanFilter()
        assertEquals(1, filters.size)

        val filter = filters.first()
        assertEquals(ContinuityProtocol.APPLE_COMPANY_IDENTIFIER, filter.manufacturerId)
        assertArrayEquals(byteArrayOf(0x07), filter.manufacturerData)
        assertArrayEquals(byteArrayOf(0xFF.toByte()), filter.manufacturerDataMask)
    }
}
