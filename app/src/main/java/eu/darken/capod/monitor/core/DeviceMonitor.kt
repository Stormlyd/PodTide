package eu.darken.capod.monitor.core

import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.bluetooth.BluetoothManager2
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.coroutine.AppScope
import eu.darken.capod.common.debug.Bugs
import eu.darken.capod.common.debug.logging.Logging.Priority.ERROR
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.asLog
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.flow.replayingShare
import eu.darken.capod.monitor.core.aap.AapLifecycleManager
import eu.darken.capod.monitor.core.ble.BlePodMonitor
import eu.darken.capod.monitor.core.cache.DeviceStateCache
import eu.darken.capod.monitor.core.cache.toCachedState
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapDiagnosticSnapshot
import eu.darken.capod.pods.core.apple.ble.devices.ApplePods
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.profiles.core.AppleDeviceProfile
import eu.darken.capod.profiles.core.toReactionConfig
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single merge point: combines BLE scan data ([eu.darken.capod.monitor.core.ble.BlePodMonitor]) with AAP connection data
 * ([AapConnectionManager]) and cached device state ([eu.darken.capod.monitor.core.cache.DeviceStateCache]) into unified [PodDevice] objects.
 *
 * Includes cached-only devices for profiles that have cached state but no live BLE data.
 * Persists live device state to [eu.darken.capod.monitor.core.cache.DeviceStateCache] as a side effect.
 * ViewModels should observe [devices] instead of accessing BlePodMonitor directly.
 */
@Singleton
class DeviceMonitor @Inject constructor(
    @AppScope private val appScope: CoroutineScope,
    private val blePodMonitor: BlePodMonitor,
    private val aapManager: AapConnectionManager,
    private val bluetoothManager: BluetoothManager2,
    private val deviceStateCache: DeviceStateCache,
    private val profilesRepo: DeviceProfilesRepo,
    private val aapLifecycleManager: AapLifecycleManager,
    private val timeSource: TimeSource,
) {
    init {
        aapLifecycleManager.start()
    }

    private val aapDiagnosticsFlow: Flow<Map<BluetoothAddress, AapDiagnosticSnapshot>> =
        runCatching { aapManager.diagnostics }.getOrElse { flowOf(emptyMap()) }

    private val liveState: Flow<LiveMergeState> = combine(
        blePodMonitor.devices,
        aapManager.allStates,
        aapDiagnosticsFlow,
        bluetoothManager.connectedDevices.onStart { emit(emptyList()) },
        profilesRepo.profiles,
    ) { pods, aapStates, aapDiagnostics, connectedBtDevices, profiles ->
        val profilesById = profiles.associateBy { it.id }
        val connectedAddresses = connectedBtDevices.mapTo(mutableSetOf()) { it.address }

        // Live devices — BLE + AAP. Cache is merged later so cache writes don't feed back here.
        val liveDevices = pods.map { pod ->
            val profile = pod.meta.profile?.id?.let(profilesById::get)
            PodDevice(
                profileId = profile?.id,
                label = profile?.label,
                ble = pod,
                aap = aapStates.forProfile(profile),
                profileAddress = profile?.address,
                profileModel = profile?.model,
                profileKeyState = profile.toBleKeyState(),
                profileLearnedAllowOffEnabled = (profile as? AppleDeviceProfile)?.learnedAllowOffEnabled,
                profileLastRequestedListeningModeCycleMask = (profile as? AppleDeviceProfile)?.lastRequestedListeningModeCycleMask,
                profileAdaptiveNoiseLevel = (profile as? AppleDeviceProfile)?.learnedAdaptiveNoiseLevel,
                reactions = profile.toReactionConfig(),
                batteryEstimateEnabled = (profile as? AppleDeviceProfile)?.batteryEstimateEnabled ?: true,
                isSystemConnected = profile?.address in connectedAddresses,
                aapDiagnostic = aapDiagnostics.forProfile(profile),
            )
        }

        LiveMergeState(
            liveDevices = liveDevices,
            profiles = profiles,
            aapStates = aapStates,
            aapDiagnostics = aapDiagnostics,
            connectedAddresses = connectedAddresses,
        )
    }.onEach { liveState ->
        persistLiveDevices(liveState.liveDevices + aapOnlyForPersistence(liveState))
    }

    /**
     * AAP-only profiles whose state didn't make it into [LiveMergeState.liveDevices] (no BLE pod
     * in the current scan). Without this, [persistLiveDevices] would only ever see BLE-backed
     * devices, and AAP-delivered DeviceInfo (earbud serials, marketing version) for an out-of-BLE
     * pod would never reach the cache even though the AAP socket is alive.
     */
    private fun aapOnlyForPersistence(state: LiveMergeState): List<PodDevice> {
        val coveredProfileIds = state.liveDevices.mapNotNull { it.profileId }.toSet()
        return state.profiles.mapNotNull { profile ->
            if (profile.id in coveredProfileIds) return@mapNotNull null
            val aap = state.aapStates.forProfile(profile) ?: return@mapNotNull null
            PodDevice(
                profileId = profile.id,
                label = profile.label,
                ble = null,
                aap = aap,
                profileAddress = profile.address,
                profileModel = profile.model,
                profileKeyState = profile.toBleKeyState(),
                profileLearnedAllowOffEnabled = (profile as? AppleDeviceProfile)?.learnedAllowOffEnabled,
                profileLastRequestedListeningModeCycleMask = (profile as? AppleDeviceProfile)?.lastRequestedListeningModeCycleMask,
                profileAdaptiveNoiseLevel = (profile as? AppleDeviceProfile)?.learnedAdaptiveNoiseLevel,
                reactions = profile.toReactionConfig(),
                batteryEstimateEnabled = (profile as? AppleDeviceProfile)?.batteryEstimateEnabled ?: true,
                isSystemConnected = profile.address in state.connectedAddresses,
                aapDiagnostic = state.aapDiagnostics.forProfile(profile),
            )
        }
    }

    val devices: Flow<List<PodDevice>> = combine(
        liveState,
        deviceStateCache.cachedStates,
    ) { liveState, cachedStates ->
        val liveDevices = liveState.liveDevices.map { device ->
            device.copy(cached = device.profileId?.let { cachedStates[it] })
        }
        val profiles = liveState.profiles
        val aapStates = liveState.aapStates
        val aapDiagnostics = liveState.aapDiagnostics
        val connectedAddresses = liveState.connectedAddresses

        // Collapse live duplicates sharing an identity-backed profile — e.g. when the legacy
        // signal-quality fallback misattributed ambient strangers to our profile.
        // Only applied when the group has at least one IRK-verified candidate; for no-IRK
        // profiles, multiple hits are genuinely different devices and must all remain visible.
        val profileDedupedLive = run {
            val anonymous = liveDevices.filter { it.profileId == null }
            val byProfile = liveDevices
                .filter { it.profileId != null }
                .groupBy { it.profileId!! }
                .flatMap { (_, group) ->
                    val hasIrkMatch = group.any { (it.ble as? ApplePods)?.meta?.isIRKMatch == true }
                    if (!hasIrkMatch || group.size == 1) {
                        group
                    } else {
                        listOf(
                            group.sortedWith(
                                compareByDescending<PodDevice> { (it.ble as? ApplePods)?.meta?.isIRKMatch == true }
                                    .thenByDescending { it.signalQuality }
                            ).first()
                        )
                    }
                }
            byProfile + anonymous
        }

        // Non-live devices — profiles with no live BLE detection. Synthesize from cache
        // and/or AAP, whichever is available:
        //   - cache only           → "cached-only" case (PR #484 fixed AAP attach here)
        //   - AAP only             → cold-start case: AAP connected but no battery message
        //                            received yet, so no cache write has happened
        //   - cache + AAP          → mid-session BLE staleness with AAP still alive
        val liveProfileIds = profileDedupedLive.mapNotNull { it.profileId }.toSet()
        val nonLiveDevices = profiles
            .filter { it.id !in liveProfileIds }
            .mapNotNull { profile ->
                val cached = cachedStates[profile.id]
                val aap = aapStates.forProfile(profile)
                val isSystemConnected = profile.address in connectedAddresses
                // A profile the system itself reports as connected is a real, configured device even
                // when no BLE data and no AAP session exist. Dropping it here made the card vanish for
                // the whole time the control channel was recovering (audio kept working).
                if (cached == null && aap == null && !isSystemConnected) return@mapNotNull null
                PodDevice(
                    profileId = profile.id,
                    label = profile.label,
                    ble = null,
                    aap = aap,
                    cached = cached,
                    profileAddress = profile.address,
                    profileModel = profile.model,
                    profileKeyState = profile.toBleKeyState(),
                    profileLearnedAllowOffEnabled = (profile as? AppleDeviceProfile)?.learnedAllowOffEnabled,
                    profileLastRequestedListeningModeCycleMask = (profile as? AppleDeviceProfile)?.lastRequestedListeningModeCycleMask,
                profileAdaptiveNoiseLevel = (profile as? AppleDeviceProfile)?.learnedAdaptiveNoiseLevel,
                    reactions = profile.toReactionConfig(),
                    batteryEstimateEnabled = (profile as? AppleDeviceProfile)?.batteryEstimateEnabled ?: true,
                    isSystemConnected = profile.address in connectedAddresses,
                    aapDiagnostic = aapDiagnostics.forProfile(profile),
                )
            }

        // De-dupe by verified identity only. Same-model devices are NOT collapsed: an anonymous
        // BLE pod that happens to share the model of a non-live profile may be a different pair
        // (a second set of the same model), and hiding it made that pair undiscoverable. The
        // IRK-based dedupe above is the only place allowed to collapse pods.
        val dedupedLiveDevices = profileDedupedLive

        dedupedLiveDevices + nonLiveDevices
    }.replayingShare(appScope)

    /**
     * Connection-aware "primary" device for display surfaces (ongoing notification, case popup):
     * ranks by [PodDevice.tierRank] (system-connected > live > offline) with the user's
     * profile-list order as the tiebreaker. Unlike [primaryDevice], this does NOT blindly pick the
     * first profile, so a worn/connected pod is surfaced even when a different profile sits higher
     * in the list. Shared so multiple display collectors don't each re-run the combine.
     */
    val primaryDeviceByTier: Flow<PodDevice?> = combine(
        devices,
        profilesRepo.profiles,
    ) { devices, profiles ->
        val profileOrder = profiles.mapIndexed { index, profile -> profile.id to index }.toMap()
        devices.primaryByTier(profileOrder)
    }.replayingShare(appScope)

    private val reportedPersistFailures = mutableSetOf<String>()

    private suspend fun persistLiveDevices(devices: List<PodDevice>) {
        for (device in devices) {
            val profileId = device.profileId ?: continue
            try {
                val existing = deviceStateCache.cachedStates.value[profileId]
                val newState = device.copy(cached = existing).toCachedState(existing, timeSource.now()) ?: continue

                log(TAG, VERBOSE) { "Persisting state for $profileId" }
                deviceStateCache.save(profileId, newState)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(TAG, ERROR) { "Failed to persist state for $profileId: ${e.asLog()}" }
                if (reportedPersistFailures.add(profileId)) {
                    runCatching { Bugs.report(tag = TAG, message = "persistLiveDevices failed for $profileId", exception = e) }
                }
            }
        }
    }

    private data class LiveMergeState(
        val liveDevices: List<PodDevice>,
        val profiles: List<DeviceProfile>,
        val aapStates: Map<BluetoothAddress, AapPodState>,
        val aapDiagnostics: Map<BluetoothAddress, AapDiagnosticSnapshot>,
        val connectedAddresses: Set<BluetoothAddress>,
    )

    fun requestForegroundBatterySupplement(timeoutMs: Long = BlePodMonitor.BATTERY_SUPPLEMENT_TIMEOUT_MS) {
        blePodMonitor.requestForegroundBatterySupplement(timeoutMs)
    }

    suspend fun getDeviceForProfile(profileId: String): PodDevice? {
        log(TAG) { "getDeviceForProfile(profileId=$profileId)" }

        val liveDevice = devices.firstOrNull()?.firstOrNull { it.profileId == profileId }
        if (liveDevice != null) {
            log(TAG) { "Found live device for profile $profileId" }
            return liveDevice
        }

        val profile = profilesRepo.profiles.firstOrNull()?.firstOrNull { it.id == profileId }
        if (profile == null) {
            log(TAG) { "No profile with id $profileId" }
            return null
        }
        val cached = deviceStateCache.load(profileId)
        val aap = aapManager.allStates.value.forProfile(profile)
        val aapDiag = runCatching { aapManager.diagnostics.value }.getOrDefault(emptyMap()).forProfile(profile)

        log(TAG) {
            "Synthesizing device for profile $profileId (cached=${cached != null}, aap=${aap != null})"
        }
        return PodDevice(
            profileId = profileId,
            label = profile.label,
            ble = null,
            aap = aap,
            cached = cached,
            profileAddress = profile.address,
            profileModel = profile.model,
            profileKeyState = profile.toBleKeyState(),
            profileLearnedAllowOffEnabled = (profile as? AppleDeviceProfile)?.learnedAllowOffEnabled,
            profileLastRequestedListeningModeCycleMask = (profile as? AppleDeviceProfile)?.lastRequestedListeningModeCycleMask,
            profileAdaptiveNoiseLevel = (profile as? AppleDeviceProfile)?.learnedAdaptiveNoiseLevel,
            reactions = profile.toReactionConfig(),
            batteryEstimateEnabled = (profile as? AppleDeviceProfile)?.batteryEstimateEnabled ?: true,
            aapDiagnostic = aapDiag,
        )
    }

    /**
     * Single source of truth for "find the AAP state that belongs to this profile".
     * AAP is keyed by the bonded BR/EDR address, which lives on [DeviceProfile.address].
     * Used by both the live and cached-only branches of [devices] so they cannot drift apart.
     */
    private fun <T> Map<BluetoothAddress, T>.forProfile(profile: DeviceProfile?): T? =
        profile?.address?.let { this[it] }

    /**
     * Derives the stable badge key state from the profile's stored IRK/ENC. Used so the badge
     * icons don't evaporate every time the BLE scanner misses a scan batch.
     */
    private fun DeviceProfile?.toBleKeyState(): BleKeyState {
        val apple = this as? AppleDeviceProfile ?: return BleKeyState.NONE
        if (apple.identityKey == null) return BleKeyState.NONE
        return if (apple.encryptionKey != null) BleKeyState.IRK_AND_ENCRYPTED else BleKeyState.IRK_ONLY
    }

    companion object {
        private val TAG = logTag("DeviceMonitor")
    }
}
