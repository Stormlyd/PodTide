package eu.darken.capod.main.ui.quickpanel

import dagger.hilt.android.lifecycle.HiltViewModel
import eu.darken.capod.common.bluetooth.redactedForLogs
import eu.darken.capod.common.coroutine.DispatcherProvider
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.uix.ViewModel4
import eu.darken.capod.monitor.core.DeviceMonitor
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.podDeviceTierComparator
import eu.darken.capod.monitor.core.worker.MonitorControl
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapRenewReason
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import eu.darken.capod.profiles.core.ProfileId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Shared ViewModel backing [QuickControlActivity].
 *
 * Strictly reuses PodTide's existing [DeviceMonitor], [AapConnectionManager], and [MonitorControl]
 * singletons — never spawns a parallel scan, connection, or command queue.
 *
 * Target pinning rules:
 * - An explicit [profileId] (e.g. from a pinned widget or notification) binds strictly to that
 *   profile and never silently falls back to controlling a different pair if disconnected.
 * - An implicit launch (e.g. from a generic QS tile with multiple live devices) prompts the user
 *   to choose instead of guessing by RSSI or arbitrary ordering.
 */
@HiltViewModel
class QuickControlViewModel @Inject constructor(
    dispatcherProvider: DispatcherProvider,
    private val deviceMonitor: DeviceMonitor,
    private val profilesRepo: DeviceProfilesRepo,
    private val aapManager: AapConnectionManager,
    private val monitorControl: MonitorControl,
    private val routeGuard: QuickControlAudioRouteGuard,
) : ViewModel4(dispatcherProvider) {

    data class TargetCandidate(
        val profileId: ProfileId,
        val label: String,
        val model: PodModel,
        val isAudioConnected: Boolean,
        val isAapReady: Boolean,
    )

    sealed interface TargetResolution {
        data object Loading : TargetResolution
        data class Pinned(val device: PodDevice, val profileId: ProfileId?) : TargetResolution
        data class SelectionRequired(val candidates: List<TargetCandidate>) : TargetResolution
        data class TargetUnavailable(
            val requestedProfileId: ProfileId?,
            val label: String?,
            val otherCandidates: List<TargetCandidate>,
        ) : TargetResolution
    }

    data class State(
        val resolution: TargetResolution = TargetResolution.Loading,
        val volumeIndex: Int = 0,
        val maxVolumeIndex: Int = 15,
        val routeSafe: Boolean = false,
        val routeChangedNotice: Boolean = false,
        val isReloading: Boolean = false,
    ) {
        val volumePercent: Int
            get() = if (maxVolumeIndex <= 0) 0 else ((volumeIndex.toFloat() / maxVolumeIndex.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
        val volumeFraction: Float
            get() = if (maxVolumeIndex <= 0) 0f else (volumeIndex.toFloat() / maxVolumeIndex.toFloat()).coerceIn(0f, 1f)
        val pinnedDevice: PodDevice?
            get() = (resolution as? TargetResolution.Pinned)?.device
        val pinnedProfileId: ProfileId?
            get() = when (resolution) {
                is TargetResolution.Pinned -> resolution.profileId
                is TargetResolution.TargetUnavailable -> resolution.requestedProfileId
                else -> null
            }
    }

    internal data class PinRequest(
        val profileId: ProfileId?,
        val explicit: Boolean,
        val generation: Long,
    )

    private val pinRequest = MutableStateFlow(PinRequest(profileId = null, explicit = false, generation = 0L))
    private val _volumeSnapshot = MutableStateFlow(QuickControlAudioRouteGuard.VolumeSnapshot(0, 15, routeSafe = false))
    private val _routeChangedNotice = MutableStateFlow(false)
    private val _isReloading = MutableStateFlow(false)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        launch {
            combine(
                deviceMonitor.devices,
                profilesRepo.profiles,
                pinRequest,
                _volumeSnapshot,
                _routeChangedNotice,
                _isReloading,
            ) { values ->
                @Suppress("UNCHECKED_CAST")
                val devices = values[0] as List<PodDevice>
                @Suppress("UNCHECKED_CAST")
                val profiles = values[1] as List<DeviceProfile>
                val pin = values[2] as PinRequest
                val vol = values[3] as QuickControlAudioRouteGuard.VolumeSnapshot
                val routeNotice = values[4] as Boolean
                val reloading = values[5] as Boolean

                val resolution = resolveTarget(devices, profiles, pin)
                val pinned = (resolution as? TargetResolution.Pinned)?.device
                val effectiveRouteSafe = if (pinned != null) {
                    routeGuard.isMediaRoutedToTarget(pinned.address, pinned.isAudioConnected)
                } else {
                    false
                }

                State(
                    resolution = resolution,
                    volumeIndex = vol.currentIndex,
                    maxVolumeIndex = vol.maxIndex,
                    routeSafe = effectiveRouteSafe,
                    routeChangedNotice = routeNotice && !effectiveRouteSafe,
                    isReloading = reloading,
                )
            }.collect { next ->
                val prevRouteSafe = _state.value.routeSafe
                val prevAddress = _state.value.pinnedDevice?.address
                val nextAddress = next.pinnedDevice?.address
                if (prevRouteSafe && !next.routeSafe && prevAddress != null && prevAddress == nextAddress) {
                    _routeChangedNotice.value = true
                }
                _state.value = next
            }
        }
    }

    fun initialize(requestedProfileId: ProfileId?, source: String) {
        log(TAG, INFO) { "initialize(profileId=${requestedProfileId != null}, source=$source)" }
        // Warm monitor gently on cold start while honoring explicit monitoringEnabled=false.
        launch {
            runCatching { monitorControl.startMonitor(forceStart = false) }
        }
        val cleanId = requestedProfileId?.takeIf { it.isNotBlank() }
        pinRequest.update { prev ->
            PinRequest(
                profileId = cleanId,
                explicit = cleanId != null,
                generation = prev.generation + 1,
            )
        }
        _routeChangedNotice.value = false
        refreshVolume()
    }

    fun selectProfile(profileId: ProfileId) {
        log(TAG, INFO) { "selectProfile($profileId)" }
        pinRequest.update { prev ->
            PinRequest(
                profileId = profileId,
                explicit = true,
                generation = prev.generation + 1,
            )
        }
        _routeChangedNotice.value = false
        refreshVolume()
    }

    fun refreshVolume() {
        val device = _state.value.pinnedDevice
        val snap = routeGuard.readVolume(device?.address, device?.isAudioConnected == true)
        _volumeSnapshot.value = snap
        if (snap.routeSafe) {
            _routeChangedNotice.value = false
        }
    }

    fun setMediaVolumeFraction(fraction: Float) {
        val device = _state.value.pinnedDevice ?: run {
            _routeChangedNotice.value = true
            return
        }
        val current = routeGuard.readVolume(device.address, device.isAudioConnected)
        if (!current.routeSafe) {
            _volumeSnapshot.value = current
            _routeChangedNotice.value = true
            return
        }
        val targetIndex = (fraction.coerceIn(0f, 1f) * current.maxIndex).roundToInt().coerceIn(0, current.maxIndex)
        val ok = routeGuard.writeVolumeIfRouted(
            targetIndex = targetIndex,
            targetAddress = device.address,
            isAudioConnected = device.isAudioConnected,
        )
        if (!ok) {
            _volumeSnapshot.value = current.copy(routeSafe = false)
            _routeChangedNotice.value = true
        } else {
            _volumeSnapshot.value = current.copy(currentIndex = targetIndex, routeSafe = true)
            _routeChangedNotice.value = false
        }
    }

    fun setAncMode(mode: AapSetting.AncMode.Value) {
        val device = _state.value.pinnedDevice ?: return
        val address = device.address ?: return
        if (!device.isAapReady) return
        launch {
            try {
                aapManager.sendCommand(address, AapCommand.SetAncMode(mode))
                log(TAG, INFO) { "Sent SetAncMode($mode) for ${address.redactedForLogs()}" }
            } catch (e: Exception) {
                log(TAG, WARN) { "Failed to send SetAncMode($mode): ${e.message}" }
            }
        }
    }

    fun setAdaptiveNoise(level: Int) {
        val device = _state.value.pinnedDevice ?: return
        val address = device.address ?: return
        if (!device.isAapReady) return
        launch {
            try {
                aapManager.sendCommand(address, AapCommand.SetAdaptiveAudioNoise(level))
                device.profileId?.let { pid ->
                    profilesRepo.updateAppleProfile(pid) { it.copy(learnedAdaptiveNoiseLevel = level) }
                }
            } catch (e: Exception) {
                log(TAG, WARN) { "Failed to send SetAdaptiveAudioNoise($level): ${e.message}" }
            }
        }
    }

    fun reloadStatus() {
        val device = _state.value.pinnedDevice ?: return
        val address = device.address ?: return
        if (_isReloading.value) return
        launch {
            _isReloading.value = true
            try {
                if (device.isAapReady && !device.hasFreshEarbudBattery) {
                    deviceMonitor.requestForegroundBatterySupplement()
                }
                aapManager.probeOrRefresh(address, AapRenewReason.USER)
                refreshVolume()
            } finally {
                _isReloading.value = false
            }
        }
    }

    companion object {
        private val TAG = logTag("QuickPanel", "VM")

        internal fun resolveTarget(
            devices: List<PodDevice>,
            profiles: List<DeviceProfile>,
            pin: PinRequest,
        ): TargetResolution {
            val profileOrder = profiles.mapIndexed { idx, p -> p.id to idx }.toMap()
            val profiledDevices = devices
                .filter { it.profileId != null }
                .sortedWith(podDeviceTierComparator(profileOrder))
            val byProfileId = profiledDevices.associateBy { it.profileId!! }

            fun toCandidates(list: List<DeviceProfile>): List<TargetCandidate> = list.map { p ->
                val d = byProfileId[p.id]
                TargetCandidate(
                    profileId = p.id,
                    label = d?.label ?: p.label,
                    model = d?.model ?: p.model,
                    isAudioConnected = d?.isAudioConnected == true,
                    isAapReady = d?.isAapReady == true,
                )
            }

            if (pin.explicit && pin.profileId != null) {
                val matchedProfile = profiles.firstOrNull { it.id == pin.profileId }
                val matchedDevice = byProfileId[pin.profileId]
                if (matchedDevice != null && matchedProfile != null) {
                    return TargetResolution.Pinned(device = matchedDevice, profileId = pin.profileId)
                }
                val others = toCandidates(profiles.filter { it.id != pin.profileId })
                return TargetResolution.TargetUnavailable(
                    requestedProfileId = pin.profileId,
                    label = matchedProfile?.label,
                    otherCandidates = others,
                )
            }

            // Implicit launch: prefer connected/live profiled devices, but require disambiguation
            // whenever multiple connected/live candidates exist so we never guess or hijack.
            val connectedDevices = profiledDevices.filter { it.isAudioConnected || it.isAapConnected }
            if (connectedDevices.size == 1) {
                val sole = connectedDevices.first()
                return TargetResolution.Pinned(device = sole, profileId = sole.profileId)
            }
            if (connectedDevices.size > 1) {
                val ids = connectedDevices.mapNotNull { it.profileId }.toSet()
                val candidates = toCandidates(profiles.filter { it.id in ids })
                if (candidates.size > 1) return TargetResolution.SelectionRequired(candidates)
                val first = connectedDevices.first()
                return TargetResolution.Pinned(device = first, profileId = first.profileId)
            }

            val liveDevices = profiledDevices.filter { it.isLive }
            if (liveDevices.size == 1) {
                val sole = liveDevices.first()
                return TargetResolution.Pinned(device = sole, profileId = sole.profileId)
            }
            if (liveDevices.size > 1) {
                val ids = liveDevices.mapNotNull { it.profileId }.toSet()
                val candidates = toCandidates(profiles.filter { it.id in ids })
                if (candidates.size > 1) return TargetResolution.SelectionRequired(candidates)
            }

            if (profiles.size == 1) {
                val soleProfile = profiles.first()
                val device = byProfileId[soleProfile.id]
                return if (device != null) {
                    TargetResolution.Pinned(device = device, profileId = soleProfile.id)
                } else {
                    TargetResolution.TargetUnavailable(
                        requestedProfileId = soleProfile.id,
                        label = soleProfile.label,
                        otherCandidates = emptyList(),
                    )
                }
            }

            if (profiles.size > 1) {
                return TargetResolution.SelectionRequired(toCandidates(profiles))
            }

            return TargetResolution.TargetUnavailable(
                requestedProfileId = null,
                label = null,
                otherCandidates = emptyList(),
            )
        }
    }
}
