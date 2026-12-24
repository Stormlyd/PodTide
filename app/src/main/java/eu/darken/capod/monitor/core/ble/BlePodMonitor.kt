package eu.darken.capod.monitor.core.ble

import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanCallback
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BleScanResult
import eu.darken.capod.common.bluetooth.BleScanException
import eu.darken.capod.common.bluetooth.BleScanner
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.bluetooth.BluetoothDevice2
import eu.darken.capod.common.bluetooth.BluetoothManager2
import eu.darken.capod.common.bluetooth.ScanFilterPolicy
import eu.darken.capod.common.bluetooth.ScannerMode
import eu.darken.capod.common.bluetooth.onlyNewAndUnique
import eu.darken.capod.common.coroutine.AppScope
import eu.darken.capod.common.debug.logging.Logging
import eu.darken.capod.common.debug.logging.asLog
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.flow.replayingShare
import eu.darken.capod.common.flow.throttleLatest
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.main.core.PermissionTool
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.ble.BlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.PodFactory
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.pods.core.apple.ble.protocol.ProximityPairing
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import eu.darken.capod.profiles.core.currentProfiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BlePodMonitor @Inject constructor(
    @AppScope private val appScope: CoroutineScope,
    private val bleScanner: BleScanner,
    private val bleScanModeController: BleScanModeController,
    private val podFactory: PodFactory,
    private val timeSource: TimeSource,
    private val generalSettings: GeneralSettings,
    bluetoothManager: BluetoothManager2,
    private val permissionTool: PermissionTool,
    private val profilesRepo: DeviceProfilesRepo,
    private val aapManager: AapConnectionManager,
) {

    private val deviceCache = mutableMapOf<BlePodSnapshot.Id, BlePodSnapshot>()
    private val cacheLock = Mutex()

    /**
     * Drops all cached observations. The troubleshooter calls this between probe attempts so a
     * previous compat combo's cached devices (kept up to [STALE_DEVICE_TIMEOUT]) can't leak into
     * the next attempt and falsely satisfy it — including via [preferCaseContextPod], which would
     * otherwise hand back a stale snapshot whose timestamp predates the fresh scan.
     */
    suspend fun clearDeviceCache() = cacheLock.withLock {
        log(TAG) { "clearDeviceCache()" }
        deviceCache.clear()
    }

    /**
     * Ephemeral override that disables the proximity-pairing scan filter so
     * the troubleshooter can collect raw BLE broadcasts. Resets to false on
     * every process start; the troubleshooter is the only writer.
     */
    private val unfilteredOverride = MutableStateFlow(false)

    fun setUnfilteredOverride(enabled: Boolean) {
        unfilteredOverride.value = enabled
    }

    /**
     * Ephemeral override for the three BLE compatibility options. The troubleshooter uses this to
     * probe combinations without writing the user's persisted settings: while set, it fully replaces
     * the persisted compat values for the active scan. Resets to null on every process start; the
     * troubleshooter is the only writer and always clears it when finished, so clearing it restores
     * the user's original settings for free.
     */
    private val compatOverride = MutableStateFlow<CompatOverride?>(null)

    /** Last scan start/transport failure. Cleared when data arrives or a new configuration starts. */
    private val _lastScanIssue = MutableStateFlow<String?>(null)
    val lastScanIssue: StateFlow<String?> = _lastScanIssue

    /** Bounded foreground supplement scan deadline (elapsedRealtime ms) when READY AAP lacks battery. */
    private val batterySupplementActive = MutableStateFlow(false)
    private var batterySupplementJob: kotlinx.coroutines.Job? = null

    fun requestForegroundBatterySupplement(timeoutMs: Long = BATTERY_SUPPLEMENT_TIMEOUT_MS) {
        if (batterySupplementActive.value) return
        log(TAG) { "Starting bounded foreground BLE battery supplement scan (max ${timeoutMs}ms)" }
        batterySupplementActive.value = true
        batterySupplementJob?.cancel()
        batterySupplementJob = appScope.launch {
            try {
                delay(timeoutMs)
            } finally {
                batterySupplementActive.value = false
            }
        }
    }

    fun cancelForegroundBatterySupplement() {
        batterySupplementJob?.cancel()
        batterySupplementJob = null
        batterySupplementActive.value = false
    }

    fun clearScanIssue() {
        _lastScanIssue.value = null
    }

    fun setCompatOverride(override: CompatOverride?) {
        log(TAG) { "setCompatOverride($override)" }
        compatOverride.value = override
    }

    data class CompatOverride(
        val offloadedFilteringDisabled: Boolean,
        val offloadedBatchingDisabled: Boolean,
        val indirectCallback: Boolean,
    )

    /** Persisted compat settings, transparently replaced by [compatOverride] while it is set. */
    private val effectiveCompat: Flow<CompatOverride> = combine(
        compatOverride,
        generalSettings.isOffloadedFilteringDisabled.flow,
        generalSettings.isOffloadedBatchingDisabled.flow,
        generalSettings.useIndirectScanResultCallback.flow,
    ) { override, filteringDisabled, batchingDisabled, indirectCallback ->
        override ?: CompatOverride(
            offloadedFilteringDisabled = filteringDisabled,
            offloadedBatchingDisabled = batchingDisabled,
            indirectCallback = indirectCallback,
        )
    }

    /**
     * Audio connection and control-channel state, sampled together so the scan gate below can tell
     * "the system is connected" apart from "we actually have live data through AAP".
     */
    private val audioAndControl: Flow<Pair<List<BluetoothDevice2>, Map<BluetoothAddress, AapPodState>>> = combine(
        bluetoothManager.connectedDevices.onStart { emit(emptyList()) },
        aapManager.allStates,
    ) { connected, aapStates -> connected to aapStates }

    val devices: Flow<List<BlePodSnapshot>> = combine(
        permissionTool.missingScanPermissions,
        bluetoothManager.isBluetoothEnabled,
        profilesRepo.profiles,
        audioAndControl,
        combine(unfilteredOverride, batterySupplementActive) { u, b -> u to b },
    ) { missing, enabled, profiles, (connected, aapStates), (troubleshooting, batterySupplement) ->
        val ready = missing.isEmpty() && enabled
        val addresses = profiles.mapNotNull { it.address?.takeIf(String::isNotBlank) }
        val allConnected = addresses.isNotEmpty() && addresses.all { address ->
            connected.any { it.address.equals(address, ignoreCase = true) }
        }
        // A2DP/HFP connected is NOT the same thing as "we get live data": that only comes from the
        // control channel (AAP) or from BLE. Pausing discovery on the audio event alone left the app
        // with neither channel whenever the AAP handshake stalled, which reads as "plays music fine
        // but PodTide goes offline after ~30 s". Keep scanning until the control channel is READY.
        val allControlled = addresses.isNotEmpty() && addresses.all { address ->
            aapStates.entries.any { (aapAddress, state) ->
                aapAddress.equals(address, ignoreCase = true) &&
                    state.connectionState == AapPodState.ConnectionState.READY
            }
        }
        val anyReadyMissingBattery = addresses.any { address ->
            val st = aapStates.entries.firstOrNull { it.key.equals(address, ignoreCase = true) }?.value
            st != null && st.connectionState == AapPodState.ConnectionState.READY && !st.hasAnyEarbudBattery
        }
        if (batterySupplement && !anyReadyMissingBattery) {
            cancelForegroundBatterySupplement()
        }
        val needBatterySupplement = batterySupplement && anyReadyMissingBattery
        // An explicit troubleshooting scan or bounded foreground battery supplement still runs while connected.
        ready to (!(allConnected && allControlled) || troubleshooting || needBatterySupplement)
    }
        .distinctUntilChanged()
        .flatMapLatest { (isReady, shouldScan) ->
            if (!isReady) {
                log(TAG, Logging.Priority.WARN) { "Bluetooth is not ready" }
                flowOf(null)
            } else {
                val staleEvictionTicker: Flow<Collection<BleScanResult>> = flow {
                    while (true) {
                        delay(STALE_EVICTION_INTERVAL.toMillis())
                        emit(emptyList())
                    }
                }
                // Connected devices use the control channel for available live data. Cached BLE
                // state ages normally; resume discovery immediately after a disconnect.
                val scan = if (shouldScan) createBleScanner() else flowOf(emptyList())
                merge(scan, staleEvictionTicker)
            }
        }
        .map { results -> results?.mapNotNull { podFactory.createPod(it) } }
        .map { processWithCache(it).values }
        .flatMapLatest { devices ->
            flowOf(sortPodsToInterest(devices))
        }
        .retryWhen { cause, attempt ->
            if (cause is SecurityException) {
                log(
                    TAG,
                    Logging.Priority.WARN
                ) { "PodMonitor failed due to missing permission, rechecking and retrying: ${cause.asLog()}" }
                permissionTool.recheck()
                emit(emptyList())
                delay(3000)
                true
            } else {
                // Give a rejected registration time to recover instead of repeatedly hitting
                // the scanner's rate limit. Thirty seconds is our retry policy, not a probe.
                val retryDelayMs = if (cause is BleScanException && cause.errorCode == ScanCallback.SCAN_FAILED_SCANNING_TOO_FREQUENTLY) 30_000L else 3_000L
                log(TAG, Logging.Priority.WARN) { "PodMonitor failed (attempt=$attempt), retrying in ${retryDelayMs}ms: ${cause.asLog()}" }
                delay(retryDelayMs)
                true
            }
        }
        .onStart { emit(emptyList()) }
        .replayingShare(appScope)

    private suspend fun sortPodsToInterest(devices: Collection<BlePodSnapshot>): List<BlePodSnapshot> {
        val now = timeSource.now()
        val profiles = profilesRepo.currentProfiles() ?: emptyList()

        return devices.sortedWith(
            compareBy<BlePodSnapshot> { device ->
                // Use profile position in list as priority (0 = highest priority)
                device.meta.profile?.let { profile ->
                    profiles.indexOfFirst { it.id == profile.id }.takeIf { it >= 0 } ?: Int.MAX_VALUE
                } ?: Int.MAX_VALUE
            }
                .thenBy {
                    val age = Duration.between(it.seenLastAt, now).seconds
                    if (age < 5) 0L else (age / 3L)
                }
                .thenByDescending { it.signalQuality }
                .thenByDescending { (it.seenCounter / 10) }
        )
    }

    private data class ScannerOptions(
        val scannerMode: ScannerMode,
        val showUnfiltered: Boolean,
        val offloadedFilteringDisabled: Boolean,
        val offloadedBatchingDisabled: Boolean,
        val disableDirectCallback: Boolean,
    )

    private fun createBleScanner() = combine(
        bleScanModeController.scannerMode,
        unfilteredOverride,
        effectiveCompat,
    ) { scannermode, showUnfiltered, compat ->
        ScannerOptions(
            scannerMode = scannermode,
            showUnfiltered = showUnfiltered,
            offloadedFilteringDisabled = compat.offloadedFilteringDisabled,
            offloadedBatchingDisabled = compat.offloadedBatchingDisabled,
            disableDirectCallback = compat.indirectCallback,
        )
    }
        .throttleLatest(1000)
        .flatMapLatest { options ->
            val filters = when {
                options.showUnfiltered -> {
                    log(TAG, Logging.Priority.WARN) { "Using unfiltered scan mode" }
                    setOf(ScanFilter.Builder().build())
                }

                else -> ProximityPairing.getBleScanFilter()
            }

            flow {
                _lastScanIssue.value = null
                emitAll(
                    bleScanner.scan(
                        filters = filters,
                        filterPolicy = when {
                            options.showUnfiltered -> ScanFilterPolicy.MATCH_ALL
                            else -> ScanFilterPolicy.PROXIMITY_PAIRING
                        },
                        scannerMode = options.scannerMode,
                        disableOffloadFiltering = options.offloadedFilteringDisabled,
                        disableOffloadBatching = options.offloadedBatchingDisabled,
                        disableDirectScanCallback = options.disableDirectCallback,
                    )
                )
            }
        }
        .onEach { _lastScanIssue.value = null }
        .catch { e ->
            _lastScanIssue.value = when (e) {
                is BleScanException -> "scan failed (code=${e.errorCode})"
                is SecurityException -> "scan permission denied: ${e.message}"
                else -> "${e::class.simpleName}: ${e.message}"
            }
            throw e
        }
        .map { it.onlyNewAndUnique() }

    private suspend fun processWithCache(
        newPods: List<PodFactory.Result>?
    ): Map<BlePodSnapshot.Id, BlePodSnapshot> = cacheLock.withLock {
        if (newPods == null) {
            log(TAG) { "Null result, Bluetooth is disabled." }
            deviceCache.clear()
            return emptyMap()
        }

        val now = timeSource.now()
        deviceCache.toList().forEach { (key, value) ->
            if (Duration.between(value.seenLastAt, now) > STALE_DEVICE_TIMEOUT) {
                log(TAG, Logging.Priority.VERBOSE) { "Removing stale device from cache: $value" }
                deviceCache.remove(key)
            }
        }

        val pods = mutableMapOf<BlePodSnapshot.Id, BlePodSnapshot>()

        pods.putAll(deviceCache)

        newPods.map { it.device }.forEach { newPod ->
            // A delayed batch can contain an earlier case frame. Keep the latest measured state,
            // including across an address-to-identity reassignment.
            if (pods.values.any { it.address == newPod.address && it.isNewerMeasurementThan(newPod) }) {
                return@forEach
            }
            pods.values
                .filter { it.identifier != newPod.identifier && it.address == newPod.address }
                .forEach { reassigned ->
                    log(TAG, Logging.Priority.VERBOSE) {
                        "Removing device whose address moved to ${newPod.identifier}: $reassigned"
                    }
                    deviceCache.remove(reassigned.identifier)
                    pods.remove(reassigned.identifier)
                }

            val existing = pods[newPod.identifier]
            val preferred = if (existing != null) {
                preferCaseContextPod(existing, newPod)
            } else {
                newPod
            }
            deviceCache[preferred.identifier] = preferred
            pods[preferred.identifier] = preferred
        }

        return pods
    }

    /**
     * When two scan results in the same batch map to the same device identity,
     * prefer the one broadcasting from inside the case (has case context bits set).
     * It carries authoritative case state and battery data.
     */
    private fun preferCaseContextPod(
        existing: BlePodSnapshot,
        incoming: BlePodSnapshot,
    ): BlePodSnapshot {
        if (existing.isNewerMeasurementThan(incoming)) return existing
        val existingDual = existing as? DualApplePods
        val incomingDual = incoming as? DualApplePods
        if (existingDual == null || incomingDual == null) return incoming

        // Only prefer an existing case-context frame within the same observation window.
        // Keeping an older case-context frame past this window freezes scanResult age and
        // causes AutoConnect's freshness check (IdleReconnectPolicy) to reject reconnects.
        val withinPreferenceWindow = !incoming.isSignificantlyNewerThan(existing, CASE_CONTEXT_PREFERENCE_WINDOW)
        return when {
            existingDual.hasCaseContext && !incomingDual.hasCaseContext && withinPreferenceWindow -> existing
            !existingDual.hasCaseContext && incomingDual.hasCaseContext -> incoming
            else -> incoming
        }
    }

    private fun BlePodSnapshot.isNewerMeasurementThan(other: BlePodSnapshot): Boolean {
        val mine = scanResult.observedElapsedRealtimeNanos ?: return false
        val theirs = other.scanResult.observedElapsedRealtimeNanos ?: return true
        return mine > theirs
    }

    private fun BlePodSnapshot.isSignificantlyNewerThan(other: BlePodSnapshot, window: Duration): Boolean {
        val mine = scanResult.observedElapsedRealtimeNanos
        val theirs = other.scanResult.observedElapsedRealtimeNanos
        if (mine != null && theirs != null) {
            return (mine - theirs) > window.toNanos()
        }
        return Duration.between(other.seenLastAt, seenLastAt) > window
    }

    companion object {
        private val TAG = logTag("Monitor", "PodMonitor")
        private val STALE_DEVICE_TIMEOUT = Duration.ofSeconds(20)
        private val STALE_EVICTION_INTERVAL = Duration.ofSeconds(10)
        // Preserve authoritative case-context frames (lid OPEN / sealed case) across the initial
        // 2s retry rung while still letting fresher non-case frames refresh timestamps before
        // IdleReconnectPolicy's 5s cutoff.
        private val CASE_CONTEXT_PREFERENCE_WINDOW = Duration.ofMillis(3_500)
        internal const val BATTERY_SUPPLEMENT_TIMEOUT_MS = 15_000L
    }
}
