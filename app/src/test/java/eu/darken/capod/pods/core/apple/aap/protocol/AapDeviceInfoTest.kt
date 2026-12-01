package eu.darken.capod.pods.core.apple.aap.protocol

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class AapDeviceInfoTest : BaseTest() {

    private fun info(firmware: String, marketing: String? = null) = AapDeviceInfo(
        name = "AirPods",
        modelNumber = "A3063",
        manufacturer = "Apple Inc.",
        serialNumber = "SERIAL",
        firmwareVersion = firmware,
        marketingVersion = marketing,
    )

    @Test
    fun `recognizes 9x alphanumeric and dotted internal firmware as Custom EQ supported`() {
        info("9A348").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
        info("9B47").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
        info("10A100").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
        info("91.3100000075000000.1234", "9503000").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
        info("", "9502720").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
    }

    @Test
    fun `recognizes 8x and older alphanumeric and dotted firmware as unsupported old firmware`() {
        info("8A293c").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
        info("7A305").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
        info("81.2675000075000000.6503", "8454768").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
        info("82.1000000075000000.7000", "8519680").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
        info("51.9.6", "3344646").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
        info("", "8454768").customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNSUPPORTED_OLD_FIRMWARE
    }

    @Test
    fun `blank or unparseable firmware returns UNKNOWN`() {
        info("", null).customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNKNOWN
        info("custom-dev-build", null).customEqFirmwareSupport shouldBe AapDeviceInfo.CustomEqFirmwareSupport.UNKNOWN
    }

    @Test
    fun `live 0x63 device report always overrides heuristic as SUPPORTED`() {
        info("8A293c").evaluateCustomEqFirmwareSupport(hasReceivedCustomEqReport = true) shouldBe
            AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
        info("", null).evaluateCustomEqFirmwareSupport(hasReceivedCustomEqReport = true) shouldBe
            AapDeviceInfo.CustomEqFirmwareSupport.SUPPORTED
    }
}
