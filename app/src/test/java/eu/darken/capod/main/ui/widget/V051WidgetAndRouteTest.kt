package eu.darken.capod.main.ui.widget

import android.bluetooth.BluetoothDevice
import eu.darken.capod.R
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class V051WidgetAndRouteTest : BaseTest() {

    @Test
    fun `Apple battery ring uses red for critical, amber for low, and green for healthy or charging`() {
        val whiteBg = 0xFFFFFFFF.toInt()
        val red = AppleBatteryRingRenderer.ringArcColor(0.07f, charging = false, bgColor = whiteBg)
        val amber = AppleBatteryRingRenderer.ringArcColor(0.18f, charging = false, bgColor = whiteBg)
        val green = AppleBatteryRingRenderer.ringArcColor(0.84f, charging = false, bgColor = whiteBg)
        val chargingLow = AppleBatteryRingRenderer.ringArcColor(0.07f, charging = true, bgColor = whiteBg)

        red shouldBe 0xFFFF3B30.toInt()
        amber shouldBe 0xFFFF9500.toInt()
        green shouldBe 0xFF34C759.toInt()
        chargingLow shouldBe 0xFF34C759.toInt()
    }

    @Test
    fun `photo artwork detection distinguishes pro photos from monochrome vectors`() {
        AppleBatteryRingRenderer.isPhotoArtwork(R.drawable.popup_pro_earbud) shouldBe true
        AppleBatteryRingRenderer.isPhotoArtwork(R.drawable.popup_pro_case) shouldBe true
        AppleBatteryRingRenderer.isPhotoArtwork(R.drawable.ic_widget_phone_24) shouldBe false
    }

    @Test
    fun `L2capSocketFactory promotes remembered successful route to first priority per device address`() {
        val factory = L2capSocketFactory()
        val device = mockk<BluetoothDevice> {
            every { address } returns "aa:bb:cc:dd:ee:ff"
        }
        val initialFirst = factory.candidateRoutes(device, 0x1001).first().name
        initialFirst shouldBe L2capSocketFactory.ROUTE_CTOR6_TYPE_FIRST

        factory.rememberSuccessfulRoute("AA:BB:CC:DD:EE:FF", L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE)

        val promoted = factory.candidateRoutes(device, 0x1001)
        promoted.first().name shouldBe L2capSocketFactory.ROUTE_CREATE_L2CAP_INSECURE
        promoted.map { it.name }.distinct().size shouldBe promoted.size
    }
}
