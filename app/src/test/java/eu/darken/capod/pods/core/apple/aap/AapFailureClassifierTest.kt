package eu.darken.capod.pods.core.apple.aap

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import java.io.IOException

class AapFailureClassifierTest : BaseTest() {

    @Test
    fun `classifies pre-17 non-ColorOS IO failure as STACK_ERTM_UNSUPPORTED`() {
        val reason = AapFailureClassifier.classify(
            error = IOException("read failed, socket might closed or timeout"),
            attempts = listOf(AapRouteAttempt("ctor6_type_first", true, "connect_io_error", "socket closed")),
            sdkInt = 36,
            manufacturer = "vivo",
            displayId = "PD2505E_A_16.0.30.14.W10",
        )
        reason shouldBe AapFailureReason.STACK_ERTM_UNSUPPORTED
        reason.isPhoneStackUnsupported shouldBe true
        reason.shouldCircuitBreak shouldBe true
    }

    @Test
    fun `classifies ColorOS 16 EOF or connect IO error as CHANNEL_CONTENTION`() {
        val reason = AapFailureClassifier.classify(
            error = IOException("Immediate EOF"),
            attempts = listOf(AapRouteAttempt("ctor6_type_first", true, "eof_on_first_read")),
            sdkInt = 36,
            manufacturer = "OPPO",
            displayId = "CPH2659_16.0.0",
        )
        reason shouldBe AapFailureReason.CHANNEL_CONTENTION
        reason.isChannelContention shouldBe true
        reason.shouldCircuitBreak shouldBe false
    }

    @Test
    fun `classifies Android 17 capable stack timeout as HANDSHAKE_TIMEOUT`() {
        val reason = AapFailureClassifier.classify(
            error = null,
            attempts = listOf(AapRouteAttempt("ctor7_adapter_device", true, "connected")),
            handshakeTimedOut = true,
            sdkInt = 37,
            manufacturer = "vivo",
            displayId = "PD2505E_A_17.1.9.0",
        )
        reason shouldBe AapFailureReason.HANDSHAKE_TIMEOUT
    }

    @Test
    fun `classifies reflection block, PSM rejection, permission denial, and peer rejection accurately`() {
        AapFailureClassifier.classify(
            error = NoSuchMethodException("hidden"),
            attempts = listOf(AapRouteAttempt("ctor6", true, "reflection_blocked")),
            sdkInt = 37,
        ) shouldBe AapFailureReason.REFLECTION_BLOCKED

        AapFailureClassifier.classify(
            error = IllegalArgumentException("Invalid PSM 4097: must be in range 0..255"),
            attempts = listOf(AapRouteAttempt("BluetoothSocketSettings", true, "psm_rejected", "psm range")),
            sdkInt = 37,
        ) shouldBe AapFailureReason.PSM_REJECTED

        AapFailureClassifier.classify(
            error = SecurityException("BLUETOOTH_CONNECT missing"),
            attempts = emptyList(),
            sdkInt = 37,
        ) shouldBe AapFailureReason.PERMISSION_DENIED

        AapFailureClassifier.classify(
            error = null,
            attempts = emptyList(),
            peerRejected = true,
            sdkInt = 37,
        ) shouldBe AapFailureReason.PEER_REJECTED
    }

    @Test
    fun `treats Snapdragon Android 14-16 stack as L2CAP-capable when LSPosed Bluetooth hook is active`() {
        AapFailureClassifier.isStackExpectedL2capCapable(
            sdkInt = 35,
            manufacturer = "Xiaomi",
            displayId = "OS2.0.100",
            xposedBluetoothHookActive = false,
        ) shouldBe false

        AapFailureClassifier.isStackExpectedL2capCapable(
            sdkInt = 35,
            manufacturer = "Xiaomi",
            displayId = "OS2.0.100",
            xposedBluetoothHookActive = true,
        ) shouldBe true

        // Transient timeout on a hooked Snapdragon phone must NOT trigger permanent STACK_ERTM_UNSUPPORTED circuit-break
        val timeoutReason = AapFailureClassifier.classify(
            error = null,
            attempts = listOf(AapRouteAttempt("ctor6_type_first", true, "connected")),
            handshakeTimedOut = true,
            sdkInt = 35,
            manufacturer = "Xiaomi",
            displayId = "OS2.0.100",
            xposedBluetoothHookActive = true,
        )
        timeoutReason shouldBe AapFailureReason.HANDSHAKE_TIMEOUT
        timeoutReason.shouldCircuitBreak shouldBe false
    }
}
