package eu.darken.capod.pods.core.apple.aap

import android.os.Build
import eu.darken.capod.common.bluetooth.BluetoothAddress
import java.io.IOException
import java.time.Instant

/**
 * Runtime failure classification for the AAP BR/EDR L2CAP (PSM 0x1001) control channel.
 *
 * Separating phone-stack limitations from OEM channel contention and transient timeouts lets
 * [eu.darken.capod.monitor.core.aap.AapAutoConnect] apply bounded backoff / circuit-breaking
 * and lets the UI explain the exact layer blocking advanced controls without hardcoding target OS
 * or firmware version numbers.
 */
enum class AapFailureReason {
    NONE,
    PERMISSION_DENIED,
    REFLECTION_BLOCKED,
    PSM_REJECTED,
    STACK_ERTM_UNSUPPORTED,
    CHANNEL_CONTENTION,
    HANDSHAKE_TIMEOUT,
    PEER_REJECTED,
    IO_ERROR,
    ;

    val isPhoneStackUnsupported: Boolean
        get() = this == STACK_ERTM_UNSUPPORTED || this == REFLECTION_BLOCKED || this == PSM_REJECTED

    val isChannelContention: Boolean
        get() = this == CHANNEL_CONTENTION || this == PEER_REJECTED

    /** True when repeating background retries in the current BT session cannot succeed. */
    val shouldCircuitBreak: Boolean
        get() = isPhoneStackUnsupported || this == PERMISSION_DENIED
}

data class AapRouteAttempt(
    val routeName: String,
    val secure: Boolean,
    val outcome: String,
    val detail: String? = null,
)

data class AapDiagnosticSnapshot(
    val address: BluetoothAddress,
    val failureReason: AapFailureReason = AapFailureReason.NONE,
    val lastRouteName: String? = null,
    val routeAttempts: List<AapRouteAttempt> = emptyList(),
    val socketConstructors: List<String> = emptyList(),
    val consecutiveFailures: Int = 0,
    val circuitBroken: Boolean = false,
    val updatedAt: Instant? = null,
    val sessionId: Long = 0L,
    val sessionTaken: Boolean = false,
    val lastProbeOutcome: String? = null,
    val autoRebuildCount: Int = 0,
)

internal object AapFailureClassifier {

    /**
     * Whether the current Android ROM is known to carry the AOSP L2CAP Basic-Mode fix for
     * PSM 0x1001 (Android 17+, ColorOS 16 / SDK 36 on OPPO/OnePlus/realme, Pixel A16 QPR3+, or
     * when PodTide's embedded LSPosed Bluetooth hook is active).
     */
    fun isStackExpectedL2capCapable(
        sdkInt: Int = Build.VERSION.SDK_INT,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        displayId: String = Build.DISPLAY.orEmpty(),
        xposedBluetoothHookActive: Boolean = false,
    ): Boolean {
        if (xposedBluetoothHookActive) return true
        if (sdkInt >= 37) return true
        if (sdkInt == 36) {
            val m = manufacturer.lowercase()
            if (m.contains("oppo") || m.contains("oneplus") || m.contains("realme")) return true
            val d = displayId.uppercase()
            if (m.contains("google") && (d.startsWith("CP") || d.startsWith("BP4A"))) return true
        }
        return false
    }

    fun isOemContentionLikely(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
    ): Boolean {
        val m = manufacturer.lowercase()
        return m.contains("oppo") ||
            m.contains("oneplus") ||
            m.contains("realme") ||
            m.contains("xiaomi") ||
            m.contains("redmi") ||
            m.contains("poco")
    }

    fun classify(
        error: Throwable?,
        attempts: List<AapRouteAttempt>,
        peerRejected: Boolean = false,
        handshakeTimedOut: Boolean = false,
        sessionTaken: Boolean = false,
        sdkInt: Int = Build.VERSION.SDK_INT,
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        displayId: String = Build.DISPLAY.orEmpty(),
        xposedBluetoothHookActive: Boolean = false,
    ): AapFailureReason {
        if (sessionTaken) return AapFailureReason.CHANNEL_CONTENTION
        if (peerRejected) return AapFailureReason.PEER_REJECTED
        if (handshakeTimedOut) {
            return if (!isStackExpectedL2capCapable(sdkInt, manufacturer, displayId, xposedBluetoothHookActive)) {
                AapFailureReason.STACK_ERTM_UNSUPPORTED
            } else {
                AapFailureReason.HANDSHAKE_TIMEOUT
            }
        }
        if (error is SecurityException) return AapFailureReason.PERMISSION_DENIED

        val outcomes = attempts.map { it.outcome }
        if (attempts.isNotEmpty() && outcomes.all { it == "reflection_blocked" || it == "no_such_method" }) {
            return AapFailureReason.REFLECTION_BLOCKED
        }
        if (attempts.isNotEmpty() && outcomes.all { it == "psm_rejected" || it == "reflection_blocked" || it == "no_such_method" } &&
            outcomes.any { it == "psm_rejected" }
        ) {
            return AapFailureReason.PSM_REJECTED
        }

        val detailText = buildString {
            error?.message?.let { append(it.lowercase()).append(' ') }
            attempts.forEach { it.detail?.let { d -> append(d.lowercase()).append(' ') } }
        }
        if (detailText.contains("psm") && (detailText.contains("range") || detailText.contains("invalid") || detailText.contains("255"))) {
            return AapFailureReason.PSM_REJECTED
        }
        if (error is ReflectiveOperationException || error is NoSuchMethodException) {
            return AapFailureReason.REFLECTION_BLOCKED
        }

        val stackCapable = isStackExpectedL2capCapable(sdkInt, manufacturer, displayId, xposedBluetoothHookActive)
        val sawEof = outcomes.any { it == "eof_on_first_read" }
        val sawConnectIo = outcomes.any { it == "connect_io_error" } || error is IOException

        if (detailText.contains("busy") || detailText.contains("already connected") || detailText.contains("in use")) {
            return AapFailureReason.CHANNEL_CONTENTION
        }

        if (!stackCapable && (sawEof || sawConnectIo)) {
            return AapFailureReason.STACK_ERTM_UNSUPPORTED
        }

        if (stackCapable && (sawEof || (sawConnectIo && isOemContentionLikely(manufacturer)))) {
            return AapFailureReason.CHANNEL_CONTENTION
        }

        return if (sawConnectIo || error is IOException) {
            AapFailureReason.IO_ERROR
        } else {
            AapFailureReason.HANDSHAKE_TIMEOUT
        }
    }
}
