package eu.darken.capod.xposed

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class PodTideXaplSanitizerTest : BaseTest() {

    @Test
    fun `clears battery and dock reporting bits from +XAPL=iPhone responses`() {
        PodTideXaplSanitizer.sanitizeAtResponse("+XAPL=iPhone,2") shouldBe "+XAPL=iPhone,0"
        PodTideXaplSanitizer.sanitizeAtResponse("+XAPL=iPhone,6") shouldBe "+XAPL=iPhone,0"
        PodTideXaplSanitizer.sanitizeAtResponse("+XAPL=iPhone,10") shouldBe "+XAPL=iPhone,8"
        PodTideXaplSanitizer.sanitizeAtResponse("\r\n+XAPL=iPhone,2\r\n") shouldBe "\r\n+XAPL=iPhone,0\r\n"
    }

    @Test
    fun `is idempotent and leaves unrelated AT responses untouched`() {
        PodTideXaplSanitizer.sanitizeAtResponse("+XAPL=iPhone,0") shouldBe "+XAPL=iPhone,0"
        PodTideXaplSanitizer.sanitizeAtResponse("OK") shouldBe "OK"
        PodTideXaplSanitizer.sanitizeAtResponse("+CIND: 1,0,0,0,0,5,0") shouldBe "+CIND: 1,0,0,0,0,5,0"
        PodTideXaplSanitizer.sanitizeAtResponse("ERROR") shouldBe "ERROR"
    }

    @Test
    fun `XposedBridgeState snapshot computes Bluetooth hook readiness from scope`() {
        val inactive = XposedBridgeState(registerOnStartup = false).state.value
        inactive.isModuleActive shouldBe false
        inactive.isBluetoothInScope shouldBe false
        inactive.isBluetoothHookReady shouldBe false

        val missingScope = XposedBridgeState.Snapshot(
            isModuleActive = true,
            frameworkName = "LSPosed",
            apiVersion = 101,
            scopePackages = setOf("com.android.settings"),
        )
        missingScope.isBluetoothInScope shouldBe false
        missingScope.isBluetoothHookReady shouldBe false

        val qtiAospReady = missingScope.copy(scopePackages = setOf("com.android.bluetooth"))
        qtiAospReady.isBluetoothInScope shouldBe true
        qtiAospReady.isBluetoothHookReady shouldBe true

        val apexReady = missingScope.copy(scopePackages = setOf("com.google.android.bluetooth"))
        apexReady.isBluetoothInScope shouldBe true
        apexReady.isBluetoothHookReady shouldBe true
    }
}
