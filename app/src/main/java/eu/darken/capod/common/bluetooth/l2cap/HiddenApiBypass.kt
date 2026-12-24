package eu.darken.capod.common.bluetooth.l2cap

import android.os.Build
import androidx.annotation.VisibleForTesting
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag

/**
 * Exempts Android hidden APIs for non-root BR/EDR L2CAP socket creation and Bluetooth reflection
 * via the maintained official `org.lsposed.hiddenapibypass:hiddenapibypass` library (Apache 2.0).
 *
 * - On Android 8.0–8.1 (API 26–27), hidden API restrictions do not exist, so exemption succeeds as a no-op.
 * - On Android 9+ (API 28+, including Android 16/17 ART), delegates to `HiddenApiBypass.addHiddenApiExemptions`.
 * - Prefixes are cached only after an exemption call actually succeeds, avoiding cache poisoning on failure.
 */
object HiddenApiBypass {

    private val TAG = logTag("HiddenApiBypass")

    private val exemptedPrefixes = mutableSetOf<String>()

    @VisibleForTesting
    internal var sdkIntProvider: () -> Int = { Build.VERSION.SDK_INT }

    @VisibleForTesting
    internal var addExemptionsInvoker: (Array<String>) -> Boolean = { prefixes ->
        org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions(*prefixes)
    }

    /**
     * Convenience entry point for Bluetooth & system helper hidden API exemptions. Never throws;
     * returns [Result.failure] when ART exemption fails so callers can classify it accurately.
     */
    fun ensureBluetoothExempted(): Result<Unit> = runCatching {
        setExemptions("L")
    }.onFailure { e ->
        log(TAG, WARN) { "ensureBluetoothExempted() failed: ${e::class.simpleName}: ${e.message}" }
    }

    @Synchronized
    fun setExemptions(vararg prefixes: String) {
        val newPrefixes = prefixes.filter { it.isNotEmpty() && it !in exemptedPrefixes }
        if (newPrefixes.isEmpty()) return

        val sdkInt = sdkIntProvider()
        // Android 8.0/8.1 (API 26-27) does not enforce hidden API restrictions.
        // Note: on desktop JVM unit tests, Build.VERSION.SDK_INT is 0, so we intentionally
        // let sdkInt == 0 fall through to addExemptionsInvoker rather than faking success.
        if (sdkInt in 1 until Build.VERSION_CODES.P) {
            exemptedPrefixes.addAll(newPrefixes)
            log(TAG, VERBOSE) { "Hidden API exemption not required on API $sdkInt" }
            return
        }

        val ok = addExemptionsInvoker(newPrefixes.toTypedArray())
        if (!ok) {
            throw IllegalStateException(
                "LSPosed HiddenApiBypass.addHiddenApiExemptions returned false for ${newPrefixes.joinToString()}"
            )
        }

        // Record prefixes only after the exemption call succeeded.
        exemptedPrefixes.addAll(newPrefixes)
        log(TAG, VERBOSE) { "addHiddenApiExemptions OK: ${newPrefixes.joinToString()}" }
    }

    @VisibleForTesting
    internal fun resetForTesting() {
        synchronized(this) {
            exemptedPrefixes.clear()
            sdkIntProvider = { Build.VERSION.SDK_INT }
            addExemptionsInvoker = { prefixes ->
                org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions(*prefixes)
            }
        }
    }
}
