package eu.darken.capod.main.ui.quickpanel

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.capod.common.bluetooth.BluetoothAddress
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Verifies whether writing [AudioManager.STREAM_MUSIC] volume is safe for the pinned earbuds,
 * preventing accidental phone speaker / unrelated headset volume changes when routing switches.
 */
@Singleton
class QuickControlAudioRouteGuard @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val audioManager: AudioManager?
        get() = context.getSystemService(AudioManager::class.java)

    data class OutputSnapshot(
        val type: Int,
        val address: String?,
        val productName: String?,
    )

    data class VolumeSnapshot(
        val currentIndex: Int,
        val maxIndex: Int,
        val routeSafe: Boolean,
    ) {
        val percent: Int
            get() = if (maxIndex <= 0) 0 else ((currentIndex.toFloat() / maxIndex.toFloat()) * 100f).toInt().coerceIn(0, 100)
        val fraction: Float
            get() = if (maxIndex <= 0) 0f else (currentIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
    }

    fun isMediaRoutedToTarget(
        targetAddress: BluetoothAddress?,
        isAudioConnected: Boolean,
    ): Boolean {
        val am = audioManager ?: return false
        val outputs = runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { info ->
                OutputSnapshot(
                    type = info.type,
                    address = runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.address else null
                    }.getOrNull(),
                    productName = info.productName?.toString(),
                )
            }
        }.getOrDefault(emptyList())
        return evaluateRouteSafety(
            targetAddress = targetAddress,
            isAudioConnected = isAudioConnected,
            outputs = outputs,
        )
    }

    fun readVolume(
        targetAddress: BluetoothAddress?,
        isAudioConnected: Boolean,
    ): VolumeSnapshot {
        val am = audioManager ?: return VolumeSnapshot(0, 1, routeSafe = false)
        val max = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15).coerceAtLeast(1)
        val current = runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0).coerceIn(0, max)
        val safe = isMediaRoutedToTarget(targetAddress, isAudioConnected)
        return VolumeSnapshot(currentIndex = current, maxIndex = max, routeSafe = safe)
    }

    /**
     * Re-checks audio output routing right before writing [AudioManager.STREAM_MUSIC].
     * Returns true if the write was accepted, or false if audio routing changed away from target.
     */
    fun writeVolumeIfRouted(
        targetIndex: Int,
        targetAddress: BluetoothAddress?,
        isAudioConnected: Boolean,
    ): Boolean {
        if (!isMediaRoutedToTarget(targetAddress, isAudioConnected)) return false
        val am = audioManager ?: return false
        val max = runCatching { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15).coerceAtLeast(1)
        val clamped = targetIndex.coerceIn(0, max)
        return runCatching {
            am.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val PLACEHOLDER_MAC = "00:00:00:00:00:00"

        internal fun isBluetoothMediaOutputType(type: Int): Boolean {
            if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == AudioDeviceInfo.TYPE_HEARING_AID) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER) return true
            }
            return false
        }

        /**
         * Pure testable routing decision:
         * 1. Target earbuds must report system audio connected.
         * 2. At least one Bluetooth media output must currently be present in [outputs].
         * 3. Whenever [targetAddress] is known and any BT media output exposes a real MAC address,
         *    the target's MAC must match one of the active BT media outputs (guards against writing
         *    volume when another Bluetooth headset/speaker holds media output).
         */
        internal fun evaluateRouteSafety(
            targetAddress: BluetoothAddress?,
            isAudioConnected: Boolean,
            outputs: List<OutputSnapshot>,
        ): Boolean {
            if (!isAudioConnected) return false
            val btMediaOutputs = outputs.filter { isBluetoothMediaOutputType(it.type) }
            if (btMediaOutputs.isEmpty()) return false

            val targetNorm = targetAddress?.trim()?.uppercase()?.takeIf { it.isNotEmpty() && it != PLACEHOLDER_MAC }
                ?: return true

            val exposedAddresses = btMediaOutputs
                .mapNotNull { it.address?.trim()?.uppercase() }
                .filter { it.isNotEmpty() && it != PLACEHOLDER_MAC && it.contains(':') }

            if (exposedAddresses.isEmpty()) {
                // Platform redacted AudioDeviceInfo.address — Bluetooth media output + target audio connected holds.
                return true
            }
            return exposedAddresses.any { it == targetNorm }
        }
    }
}
