package eu.darken.capod.reaction.core.autoconnect

import eu.darken.capod.common.SystemTimeSource
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BluetoothManager2
import eu.darken.capod.common.bluetooth.NudgeAvailability
import eu.darken.capod.common.bluetooth.NudgeCapabilityStore
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.flow.setupCommonEventHandlers
import eu.darken.capod.monitor.core.DeviceMonitor
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.devicesWithProfiles
import eu.darken.capod.pods.core.apple.ble.devices.ApplePods
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.pods.core.apple.ble.devices.airpods.HasStateDetectionAirPods
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutoConnect @Inject constructor(
    private val bluetoothManager: BluetoothManager2,
    private val deviceMonitor: DeviceMonitor,
    private val nudgeCapabilityStore: NudgeCapabilityStore,
    private val timeSource: TimeSource = SystemTimeSource,
) {
    private val attempts = ReconnectAttemptLimiter()
    private val headsetAttempts = ReconnectAttemptLimiter()
    private fun reconnectTicker() = flow { while (true) { emit(Unit); delay(1_000) } }

    fun monitor(): Flow<Unit> = flow {
        coroutineScope {
            // Keep collecting while profile acquisition suspends. Guards read current
            // settings, BLE identity/state and selected target, rather than queued frames.
            val latestDevices = deviceMonitor.devicesWithProfiles().stateIn(this, SharingStarted.Eagerly, emptyList())
            val latestAudio = bluetoothManager.audioConnectedAddresses.stateIn(this, SharingStarted.Eagerly, null)
            val latestHeadset = bluetoothManager.headsetConnectedAddresses.stateIn(this, SharingStarted.Eagerly, null)
            combine(latestDevices, latestAudio, latestHeadset, reconnectTicker()) { _, _, _, _ -> Unit }
                .conflate()
                .collect {
                    val candidates = latestDevices.value
                    if (candidates.isEmpty()) return@collect

                    val connectedAudio = latestAudio.value
                    val connectedHeadset = latestHeadset.value
                    val seenAddresses = mutableSetOf<String>()

                    // Prioritize devices with the freshest live BLE broadcast first so a newly
                    // opened pod is never delayed behind a stale/unreachable secondary profile.
                    val prioritized = candidates.sortedBy { candidate ->
                        (candidate.ble as? ApplePods)?.scanResult?.observationAgeMillis(timeSource) ?: Long.MAX_VALUE
                    }

                    for (device in prioritized) {
                        // address prefers BLE metadata; profileAddress reflects the latest selected
                        // paired device, including changes to a stale BLE profile's address.
                        val address = device.profileAddress ?: continue
                        val profileId = device.profileId ?: continue
                        if (!seenAddresses.add(address)) continue

                        if (connectedAudio?.contains(address) == true) {
                            attempts.reset(address)
                        }
                        if (connectedHeadset?.contains(address) == true) {
                            headsetAttempts.reset(address)
                        }
                        val canConnect = {
                            val current = latestDevices.value.firstOrNull {
                                it.profileId == profileId && it.profileAddress == address
                            }
                            current != null && isEligible(current, address)
                        }
                        val canRequestAudio = { canConnect() && latestAudio.value?.contains(address) == false }
                        val canRequestHeadset = {
                            canConnect() && latestHeadset.value?.contains(address) == false &&
                                nudgeCapabilityStore.availability.value != NudgeAvailability.BROKEN
                        }
                        if (!canRequestAudio() && !canRequestHeadset()) continue
                        val paired = try {
                            bluetoothManager.bondedDevices().first().firstOrNull { it.address == address }
                        } catch (e: SecurityException) {
                            log(TAG) { "Bonded devices unavailable while Bluetooth permission is pending: $e" }
                            null
                        } ?: continue
                        val accepted = if (canRequestAudio() && attempts.tryAcquire(address, timeSource.elapsedRealtime())) {
                            bluetoothManager.requestAudioConnection(paired, canRequestAudio)
                        } else null
                        val headset = if (canRequestHeadset() && headsetAttempts.tryAcquire(address, timeSource.elapsedRealtime())) {
                            bluetoothManager.nudgeConnection(paired, canRequestHeadset).also { nudgeCapabilityStore.record(it) }
                        } else null
                        // Request acceptance does not establish music-profile success.
                        log(TAG) { "AutoConnect($address): audio=$accepted, headset=$headset; awaiting observed A2DP state" }
                        emit(Unit)
                    }
                }
        }
    }.setupCommonEventHandlers(TAG) { "monitor" }

    private fun isEligible(device: PodDevice, address: String): Boolean {
        if (!device.reactions.autoConnect) return false
        val broadcast = device.ble as? ApplePods ?: return false
        if (!broadcast.meta.isIRKMatch || broadcast.meta.profile?.id != device.profileId ||
            broadcast.meta.profile?.address != address) return false
        val remoteUse = when ((broadcast as? HasStateDetectionAirPods)?.state) {
            HasStateDetectionAirPods.ConnectionState.DISCONNECTED -> RemoteUse.DISCONNECTED
            HasStateDetectionAirPods.ConnectionState.IDLE -> RemoteUse.IDLE
            HasStateDetectionAirPods.ConnectionState.MUSIC -> RemoteUse.MUSIC
            HasStateDetectionAirPods.ConnectionState.CALL -> RemoteUse.CALL
            HasStateDetectionAirPods.ConnectionState.RINGING -> RemoteUse.RINGING
            HasStateDetectionAirPods.ConnectionState.HANGING_UP -> RemoteUse.HANGING_UP
            else -> RemoteUse.UNKNOWN
        }
        val age = broadcast.scanResult.observationAgeMillis(timeSource) ?: return false
        if (!IdleReconnectPolicy.allows(remoteUse, age, connected = false)) return false
        val reactions = device.reactions
        return evaluateAutoConnect(
            mainDeviceAddr = address,
            hasBondedDevice = true,
            isAlreadyConnected = false,
            condition = reactions.autoConnectCondition,
            lidState = device.caseLidState,
            isBeingWorn = device.isBeingWorn ?: false,
            isEitherPodInEar = device.isEitherPodInEar ?: false,
            onePodMode = reactions.onePodMode,
            supportsEarDetection = device.hasEarDetection,
            isCaseSealed = device.isCaseSealed,
        ).shouldConnect
    }

    internal fun evaluateAutoConnect(
        mainDeviceAddr: String?,
        hasBondedDevice: Boolean,
        isAlreadyConnected: Boolean,
        condition: AutoConnectCondition,
        lidState: DualApplePods.LidState?,
        isBeingWorn: Boolean,
        isEitherPodInEar: Boolean,
        onePodMode: Boolean,
        supportsEarDetection: Boolean,
        /**
         * Pulses from a closed case are not a reason to wake anything up: the pods are sealed in
         * there and cannot accept a connection. Requesting one only produces phantom connection
         * events (and the battery popups that follow them).
         */
        isCaseSealed: Boolean = false,
    ): AutoConnectDecision {
        if (mainDeviceAddr.isNullOrEmpty()) {
            return AutoConnectDecision(false, "No main device address")
        }
        if (!hasBondedDevice) {
            return AutoConnectDecision(false, "No bonded device")
        }
        if (isAlreadyConnected) {
            return AutoConnectDecision(false, "Already connected")
        }
        if (isCaseSealed) {
            return AutoConnectDecision(false, "Case is shut with both pods inside")
        }
        return when (condition) {
            AutoConnectCondition.WHEN_SEEN -> AutoConnectDecision(true, "WHEN_SEEN: device visible")
            AutoConnectCondition.CASE_OPEN -> {
                if (lidState == null) {
                    AutoConnectDecision(true, "CASE_OPEN: unsupported device, permissive fallback")
                } else when (lidState) {
                    DualApplePods.LidState.OPEN -> AutoConnectDecision(true, "CASE_OPEN: lid is open")
                    else -> AutoConnectDecision(false, "CASE_OPEN: lid is $lidState")
                }
            }
            AutoConnectCondition.IN_EAR -> {
                if (!supportsEarDetection) {
                    return AutoConnectDecision(true, "IN_EAR: unsupported device, permissive fallback")
                }
                val inEar = if (onePodMode) isEitherPodInEar else isBeingWorn
                AutoConnectDecision(inEar, if (inEar) "IN_EAR: pod in ear" else "IN_EAR: not in ear")
            }
        }
    }

    data class AutoConnectDecision(
        val shouldConnect: Boolean,
        val reason: String,
    )

    companion object {
        private val TAG = logTag("Reaction", "AutoConnect")
    }
}
