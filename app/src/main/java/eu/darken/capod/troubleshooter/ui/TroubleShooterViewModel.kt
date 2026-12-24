package eu.darken.capod.troubleshooter.ui

import android.content.Context
import android.os.Build
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.capod.R
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.bluetooth.ScannerMode
import eu.darken.capod.common.bluetooth.redactedForLogs
import eu.darken.capod.common.coroutine.DispatcherProvider
import eu.darken.capod.common.datastore.valueBlocking
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.uix.ViewModel4
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.monitor.core.AapStage
import eu.darken.capod.monitor.core.DeviceMonitor
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.ble.BlePodMonitor
import eu.darken.capod.monitor.core.ble.BleScanModeController
import eu.darken.capod.monitor.core.primaryDevice
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapDiagnosticSnapshot
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapRouteAttempt
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.ble.BlePodSnapshot
import eu.darken.capod.pods.core.apple.ble.devices.ApplePods
import eu.darken.capod.pods.core.unknown.UnknownSnapshotBle
import eu.darken.capod.profiles.core.AppleDeviceProfile
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import eu.darken.capod.xposed.XposedBridgeState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject

@HiltViewModel
class TroubleShooterViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatcherProvider: DispatcherProvider,
    private val generalSettings: GeneralSettings,
    private val profilesRepo: DeviceProfilesRepo,
    private val blePodMonitor: BlePodMonitor,
    private val bleScanModeController: BleScanModeController,
    private val deviceMonitor: DeviceMonitor,
    private val aapManager: AapConnectionManager,
    private val timeSource: TimeSource,
    private val xposedBridgeState: XposedBridgeState,
) : ViewModel4(dispatcherProvider) {

    private val _bleState = MutableStateFlow<BleState>(BleState.Intro())
    private val socketConstructors: List<String> by lazy { aapManager.inspectSocketConstructors() }

    /** Guards against re-entrant runs (e.g. a double tap on "Try again"). */
    private val runLock = Mutex()

    enum class AapDiagnosticCategory {
        HEALTHY,
        AAP_PARTIAL_FIELDS_MISSING,
        AUDIO_CONNECTED_AAP_FAILED,
        NOT_CONNECTED,
    }

    data class AapDeviceDiagnosticItem(
        val label: String,
        val modelLabel: String,
        val redactedAddress: String,
        val address: BluetoothAddress?,
        val stage: AapStage,
        val failureReason: AapFailureReason,
        val isCircuitBroken: Boolean,
        val consecutiveFailures: Int,
        val activeRoute: String?,
        val lastRouteAttempts: List<AapRouteAttempt>,
        val modelNumber: String?,
        val firmwareVersion: String?,
        val marketingVersion: String?,
        val customEqFirmwareSupport: AapDeviceInfo.CustomEqFirmwareSupport,
        val hasReceivedCustomEqReport: Boolean,
        val isAudioConnected: Boolean = false,
        val hasLiveBle: Boolean = false,
        val hasFreshEarbudBattery: Boolean = false,
        val hasAncMode: Boolean = false,
        val sessionId: Long = 0L,
        val inboundPacketCount: Long = 0L,
        val batteryResubscribeCount: Int = 0,
        val modeResubscribeCount: Int = 0,
        val lastProbeOutcome: String? = null,
        val category: AapDiagnosticCategory = AapDiagnosticCategory.NOT_CONNECTED,
    )

    data class AapDiagnosticsState(
        val apiLevel: Int,
        val release: String,
        val manufacturer: String,
        val displayId: String,
        val socketConstructors: List<String>,
        val xposedSnapshot: XposedBridgeState.Snapshot = XposedBridgeState.Snapshot(),
        val devices: List<AapDeviceDiagnosticItem>,
        val reportText: String,
    )

    data class State(
        val bleState: BleState,
        val aapDiagnostics: AapDiagnosticsState? = null,
    )

    val state = combine(
        _bleState,
        deviceMonitor.devices.onStart { emit(emptyList()) },
        aapManager.diagnostics,
        profilesRepo.profiles.onStart { emit(emptyList()) },
        xposedBridgeState.state,
    ) { bleState, devices, diagnostics, profiles, xposedSnap ->
        State(
            bleState = bleState,
            aapDiagnostics = buildAapDiagnostics(
                devices = devices,
                diagnostics = diagnostics,
                profiles = profiles,
                socketConstructors = socketConstructors,
                xposedSnapshot = xposedSnap,
            ),
        )
    }.asLiveState()

    fun setHfpXaplFixEnabled(enabled: Boolean) {
        xposedBridgeState.setHfpXaplFixEnabled(enabled)
    }

    fun requestXposedBluetoothScope() {
        xposedBridgeState.requestBluetoothScope()
    }

    fun retryAapConnection(address: BluetoothAddress) {
        log(TAG, INFO) { "retryAapConnection(address=${address.redactedForLogs()})" }
        aapManager.retryConnect(address)
    }

    fun retryAllAapConnections() = launch {
        val addresses = profilesRepo.profiles.first().mapNotNull { it.address }.distinct()
        log(TAG, INFO) { "retryAllAapConnections(count=${addresses.size})" }
        addresses.forEach { aapManager.retryConnect(it) }
    }

    init {
        xposedBridgeState.refreshScope()
        _bleState
            .onEach { log(TAG) { "New BLE State: $it" } }
            .launchIn(vmScope)
    }

    private fun progress(message: String) {
        var state = _bleState.value
        if (state !is BleState.Working) {
            state = BleState.Working("Starting...")
        }
        _bleState.value = state.nextStep(message)
    }

    private fun success(message: String) {
        var state = _bleState.value
        if (state !is BleState.Working) {
            state = BleState.Working("Starting...")
        }
        _bleState.value = state.toSuccess(message)
    }

    private fun failure(message: String, type: BleState.Result.Failure.Type) {
        var state = _bleState.value
        if (state !is BleState.Working) {
            state = BleState.Working("Starting...")
        }
        _bleState.value = state.toFailure(message, type)
    }

    fun troubleShootBle() = launch(context = dispatcherProvider.IO) {
        if (!runLock.tryLock()) {
            log(TAG, WARN) { "troubleShootBle() ignored, a run is already in progress" }
            return@launch
        }
        val runId = "run-${timeSource.elapsedRealtime()}"
        log(TAG, INFO) { "troubleShootBle($runId)" }

        try {
            bleScanModeController.withTemporaryOverride(ScannerMode.LOW_LATENCY) override@{
                progress("Diagnostics $runId started.")
                // The combo under which supported headphones were detected (set in sweep 2).
                var supportedCombo: BlePodMonitor.CompatOverride? = null
                // Set only when the run reaches a terminal success. Persisted on exit; staying null
                // (any failure, or cancellation) means we just clear the override, which restores the
                // user's original — never-touched — settings.
                var comboToPersist: BlePodMonitor.CompatOverride? = null
                try {
                    run {
                        progress("Checking for headphones...")
                        if (findLiveBleHeadphones()) {
                            success("Headphones found, nothing to troubleshoot.")
                            return@override
                        } else {
                            progress("Headphones not detected.\n")
                        }
                    }

                    val doScan: suspend (BlePodMonitor.CompatOverride, Boolean, Int) -> ScanAttempt =
                        { combo, unfiltered, stage ->
                            progress(
                                "SCAN[$stage] - Settings: filteringDisabled=${combo.offloadedFilteringDisabled}, " +
                                    "batchingDisabled=${combo.offloadedBatchingDisabled}, " +
                                    "indirectCallback=${combo.indirectCallback}, unfiltered=$unfiltered"
                            )
                            blePodMonitor.clearScanIssue()
                            blePodMonitor.setCompatOverride(combo)
                            blePodMonitor.setUnfilteredOverride(unfiltered)
                            val fresh = collectFreshDevices()
                            val issue = blePodMonitor.lastScanIssue.value
                            val recognized = fresh.devices.count { it !is UnknownSnapshotBle }
                            val configuredAddresses = profilesRepo.profiles
                                .first()
                                .mapNotNull { it.address }
                                .toSet()
                            val matched = fresh.devices.count { it.address in configuredAddresses }
                            val reasonCounts = fresh.devices
                                .mapNotNull { (it.meta as? ApplePods.AppleMeta)?.matchReason }
                                .groupingBy { it.name }
                                .eachCount()
                            progress(
                                "SCAN[$stage]: rawBroadcasts=${fresh.rawCount}, " +
                                    "distinctDevices=${fresh.devices.size}, recognized=$recognized, " +
                                    "matchedConfigured=$matched, issue=${issue ?: "none"}"
                            )
                            if (reasonCounts.isNotEmpty()) {
                                progress("SCAN[$stage] identity: ${reasonCounts.entries.joinToString { "${it.key}=${it.value}" }}")
                            }
                            log(TAG) { "SCAN[$stage]($runId): Fresh BLE devices: ${fresh.devices}" }
                            ScanAttempt(devices = fresh.devices, issue = issue)
                        }

                    run {
                        progress("Checking if we can receive BLE data at all.")
                        var lastIssue: String? = null
                        var gotData = false
                        for ((index, combo) in COMPAT_COMBOS.withIndex()) {
                            val attempt = doScan(combo, true, index + 1)
                            if (attempt.issue != null) lastIssue = attempt.issue
                            if (attempt.devices.isNotEmpty()) {
                                gotData = true
                                break
                            }
                        }
                        if (!gotData) {
                            // A rejected registration is not the same finding as a silent window.
                            val (message, type) = scanFailure(lastIssue)
                            failure(message, type)
                            return@override
                        }
                    }

                    progress("We received at least some BLE data.\n")

                    run {
                        progress("Checking for supported headphones.")
                        supportedCombo = null
                        for ((index, combo) in COMPAT_COMBOS.withIndex()) {
                            val attempt = doScan(combo, false, index + 1)
                            val recognized = attempt.devices.count { it !is UnknownSnapshotBle }
                            if (recognized > 0) {
                                supportedCombo = combo
                                break
                            }
                        }
                        if (supportedCombo == null) {
                            failure("No compatible headphones found", BleState.Result.Failure.Type.HEADPHONES)
                            return@override
                        }
                    }

                    progress("Found some headphones that are supported by CAPod.\n")

                    run {
                        progress("Checking for your headphones with new BLE settings...")
                        if (findLiveBleHeadphones()) {
                            comboToPersist = supportedCombo
                            success("Found your headphones, new BLE settings worked :)!")
                            return@override
                        }
                    }

                    progress("Still no headphones detected that count as yours.\n")

                    run {
                        progress("Checking all closeby headphones.")

                        val otherDevices = collectFreshDevices().devices
                        otherDevices.forEachIndexed { index, dev -> log(TAG) { "Device #$index: $dev" } }

                        val supportedNearby = otherDevices.filter { it !is UnknownSnapshotBle }
                        if (supportedNearby.isEmpty()) {
                            failure(
                                "No supported headphones found near your device.",
                                BleState.Result.Failure.Type.HEADPHONES,
                            )
                            return@override
                        }

                        if (supportedNearby.size > 1) {
                            progress(
                                "Multiple (${supportedNearby.size}) supported earbuds detected nearby; " +
                                    "refusing to auto-bind by strongest signal. Please select your paired device manually."
                            )
                            failure(
                                "Recognized nearby earbuds (${supportedNearby.size}), but identity is ambiguous. Please confirm and bind your paired device in Manage Devices.",
                                BleState.Result.Failure.Type.HEADPHONES,
                            )
                            return@override
                        }

                        val candidate = supportedNearby.single()

                        progress("Headphones found nearby, but not detected as yours.\n")
                        progress("Creating profile for closest headphones.")
                        log(TAG, INFO) { "Candidate is $candidate" }

                        profilesRepo.addProfile(
                            profile = AppleDeviceProfile(
                                label = context.getString(R.string.troubleshooter_title),
                                model = candidate.model,
                            ),
                            addFirst = true,
                        )

                        if (findLiveBleHeadphones()) {
                            comboToPersist = supportedCombo
                            success("Success! Detected your headphones.")
                        } else {
                            failure("No headphones detected near your device.", BleState.Result.Failure.Type.HEADPHONES)
                        }
                    }
                } finally {
                    blePodMonitor.setUnfilteredOverride(false)
                    try {
                        // Persist the winning combo before dropping the override so the effective scan
                        // settings stay equal with no restart flicker. Done in its own try so the
                        // override is still cleared (restoring originals) even if a write throws.
                        comboToPersist?.let { persistCompat(it) }
                    } finally {
                        blePodMonitor.setCompatOverride(null)
                    }
                }
            }
        } finally {
            runLock.unlock()
        }
    }

    /**
     * Waits up to [STEP_TIME] for the primary profile to be backed by a *fresh, live BLE*
     * observation. A cached-only / AAP-only primary does not count — the troubleshooter is about
     * whether BLE advertisements are actually reaching us. The freshness cutoff (snapshot seen at or
     * after this call) means it reflects the currently-active scan settings and doesn't rely on the
     * device cache having been cleared beforehand.
     */
    private suspend fun findLiveBleHeadphones(): Boolean {
        val threshold = timeSource.now()
        return withTimeoutOrNull(STEP_TIME) {
            deviceMonitor.primaryDevice().firstOrNull { device ->
                device?.ble != null && (device.seenLastAt?.let { it >= threshold } == true)
            } != null
        } ?: false
    }

    /**
     * Collects BLE devices observed *after the current scan settings take effect*. Option changes
     * restart the scan after a throttle, and [BlePodMonitor] keeps a 20s device cache, so without a
     * freshness cutoff a stale observation from a previous combo could be mistaken for a "win".
     */
    private suspend fun collectFreshDevices(): FreshScan {
        // Drop anything cached under a previous combo so it can't satisfy this attempt.
        blePodMonitor.clearDeviceCache()
        val freshThreshold = timeSource.now().plusMillis(SCAN_SETTLE_MS)
        val start = timeSource.elapsedRealtime()
        val collected = mutableListOf<BlePodSnapshot>()
        // Accumulate as we go: a timeout must not discard what we already observed. toList() only
        // returns once the flow completes, which a quiet channel may never do within the window.
        withTimeoutOrNull(STEP_TIME) {
            blePodMonitor.devices
                .takeWhile { timeSource.elapsedRealtime() - start < STEP_TIME - 1000 }
                .collect { snapshots -> collected.addAll(snapshots) }
        }
        val fresh = collected.filter { it.seenLastAt >= freshThreshold }
        return FreshScan(
            rawCount = fresh.size,
            devices = fresh.distinctBy { it.address },
        )
    }

    private fun persistCompat(combo: BlePodMonitor.CompatOverride) {
        generalSettings.isOffloadedFilteringDisabled.valueBlocking = combo.offloadedFilteringDisabled
        generalSettings.isOffloadedBatchingDisabled.valueBlocking = combo.offloadedBatchingDisabled
        generalSettings.useIndirectScanResultCallback.valueBlocking = combo.indirectCallback
    }

    private data class FreshScan(
        val rawCount: Int,
        val devices: List<BlePodSnapshot>,
    )

    private data class ScanAttempt(
        val devices: List<BlePodSnapshot>,
        val issue: String?,
    )

    sealed class BleState {
        class Intro : BleState()

        data class Working(
            val current: String,
            val history: List<String> = emptyList(),
        ) : BleState() {

            val allSteps: List<String>
                get() = history + current

            fun nextStep(message: String) = this.copy(
                current = message,
                history = history + current,
            )

            fun toSuccess(message: String) = Result.Success(
                history = history + message,
            )

            fun toFailure(message: String, type: Result.Failure.Type) = Result.Failure(
                failureType = type,
                history = history + message,
            )
        }

        sealed class Result : BleState() {

            abstract val history: List<String>

            data class Success(
                override val history: List<String>,
            ) : Result()

            data class Failure(
                val failureType: Type,
                override val history: List<String>,
            ) : Result() {
                enum class Type {
                    PHONE,
                    HEADPHONES,
                    ;
                }
            }
        }
    }

    companion object {
        const val STEP_TIME = 10 * 1000L

        /**
         * Grace period after switching compat settings before an observation counts as "fresh".
         * Covers [BlePodMonitor]'s ~1s scan-option throttle plus the scanner restart.
         */
        const val SCAN_SETTLE_MS = 1500L

        /**
         * Compatibility combinations to probe, ordered fewest-disables-first so the first one that
         * works (and gets persisted) is the *minimal* set of overrides — e.g. a phone that only
         * needs batching disabled won't also get filtering disabled. Triple semantics:
         * (offloadedFilteringDisabled, offloadedBatchingDisabled, indirectCallback).
         */
        val COMPAT_COMBOS: List<BlePodMonitor.CompatOverride> = listOf(
            BlePodMonitor.CompatOverride(false, false, false), // baseline (no overrides)
            BlePodMonitor.CompatOverride(false, true, false),  // batching only
            BlePodMonitor.CompatOverride(true, false, false),  // filtering only
            BlePodMonitor.CompatOverride(false, false, true),  // indirect callback only
            BlePodMonitor.CompatOverride(false, true, true),   // batching + indirect
            BlePodMonitor.CompatOverride(true, false, true),   // filtering + indirect
            BlePodMonitor.CompatOverride(true, true, false),   // filtering + batching
            BlePodMonitor.CompatOverride(true, true, true),    // everything
        )

        val TAG = logTag("TroubleShooter", "VM")

        /** Distinguish a rejected scan registration from a registered scan that stayed silent. */
        internal fun scanFailure(lastIssue: String?): Pair<String, BleState.Result.Failure.Type> =
            if (lastIssue != null) {
                "BLE scan could not run on this phone: $lastIssue" to BleState.Result.Failure.Type.PHONE
            } else {
                "Scan registered but no BLE data arrived within the window." to BleState.Result.Failure.Type.PHONE
            }

        internal fun buildAapDiagnostics(
            devices: List<PodDevice>,
            diagnostics: Map<BluetoothAddress, AapDiagnosticSnapshot>,
            profiles: List<DeviceProfile>,
            socketConstructors: List<String>,
            xposedSnapshot: XposedBridgeState.Snapshot = XposedBridgeState.Snapshot(),
            apiLevel: Int = Build.VERSION.SDK_INT,
            release: String = Build.VERSION.RELEASE.orEmpty(),
            manufacturer: String = Build.MANUFACTURER.orEmpty(),
            displayId: String = Build.DISPLAY.orEmpty(),
        ): AapDiagnosticsState {
            val deviceByProfile = devices.mapNotNull { dev -> dev.profileId?.let { it to dev } }.toMap()
            val items = profiles.mapNotNull { profile ->
                val address = profile.address ?: return@mapNotNull null
                val device = deviceByProfile[profile.id]
                val snap = diagnostics[address]
                val info = device?.deviceInfo
                val hasEqReport = device?.customEq != null
                val eqFwSupport = device?.customEqFirmwareSupport
                    ?: info?.evaluateCustomEqFirmwareSupport(hasReceivedCustomEqReport = hasEqReport)
                    ?: AapDeviceInfo.CustomEqFirmwareSupport.UNKNOWN
                val telemetry = device?.aap?.telemetry
                val isAudio = device?.isAudioConnected == true
                val hasLiveBle = device?.hasLiveBle == true
                val hasFreshBattery = device?.hasFreshEarbudBattery == true
                val hasAncMode = device?.ancMode != null
                val stage = device?.aapStage ?: AapStage.NOT_CONNECTED
                val needsAnc = (device?.hasAncControl ?: profile.model.features.hasAncControl)
                val category = when {
                    stage == AapStage.READY && (!hasFreshBattery || (needsAnc && !hasAncMode)) ->
                        AapDiagnosticCategory.AAP_PARTIAL_FIELDS_MISSING
                    stage == AapStage.READY -> AapDiagnosticCategory.HEALTHY
                    isAudio -> AapDiagnosticCategory.AUDIO_CONNECTED_AAP_FAILED
                    else -> AapDiagnosticCategory.NOT_CONNECTED
                }
                AapDeviceDiagnosticItem(
                    label = profile.label,
                    modelLabel = device?.model?.label ?: profile.model.label,
                    redactedAddress = address.redactedForLogs(),
                    address = address,
                    stage = stage,
                    failureReason = device?.aapFailureReason ?: snap?.failureReason ?: AapFailureReason.NONE,
                    isCircuitBroken = device?.isAapCircuitBroken ?: snap?.circuitBroken ?: false,
                    consecutiveFailures = snap?.consecutiveFailures ?: 0,
                    activeRoute = snap?.lastRouteName,
                    lastRouteAttempts = snap?.routeAttempts ?: emptyList(),
                    modelNumber = info?.modelNumber?.takeIf { it.isNotBlank() },
                    firmwareVersion = info?.firmwareVersion?.takeIf { it.isNotBlank() },
                    marketingVersion = info?.marketingVersion?.takeIf { it.isNotBlank() },
                    customEqFirmwareSupport = eqFwSupport,
                    hasReceivedCustomEqReport = hasEqReport,
                    isAudioConnected = isAudio,
                    hasLiveBle = hasLiveBle,
                    hasFreshEarbudBattery = hasFreshBattery,
                    hasAncMode = hasAncMode,
                    sessionId = telemetry?.sessionId ?: snap?.sessionId ?: 0L,
                    inboundPacketCount = telemetry?.inboundPacketCount ?: 0L,
                    batteryResubscribeCount = telemetry?.batteryResubscribeCount ?: 0,
                    modeResubscribeCount = telemetry?.modeResubscribeCount ?: 0,
                    lastProbeOutcome = snap?.lastProbeOutcome,
                    category = category,
                )
            }

            val report = buildString {
                appendLine("=== PodTide AAP Diagnostics (Redacted) ===")
                appendLine("System: Android $release (API $apiLevel) | Manufacturer=$manufacturer | Display=$displayId")
                appendLine(
                    "Xposed bridge: active=${xposedSnapshot.isModuleActive} " +
                        "framework=${xposedSnapshot.frameworkName ?: "-"} " +
                        "api=${xposedSnapshot.apiVersion ?: "-"} " +
                        "btInScope=${xposedSnapshot.isBluetoothInScope} " +
                        "hfpXaplGuard=${xposedSnapshot.hfpXaplFixEnabled}"
                )
                appendLine("BluetoothSocket constructors (${socketConstructors.size}):")
                if (socketConstructors.isEmpty()) {
                    appendLine("  (unavailable)")
                } else {
                    socketConstructors.forEach { appendLine("  - $it") }
                }
                appendLine("Configured devices (${items.size}):")
                if (items.isEmpty()) {
                    appendLine("  (none with paired BR/EDR address)")
                } else {
                    items.forEach { item ->
                        appendLine("  * ${item.modelLabel} [${item.redactedAddress}]")
                        appendLine(
                            "    category=${item.category} audio=${item.isAudioConnected} ble=${item.hasLiveBle} " +
                                "stage=${item.stage} failure=${item.failureReason} " +
                                "circuitBroken=${item.isCircuitBroken} failures=${item.consecutiveFailures} " +
                                "activeRoute=${item.activeRoute ?: "-"}"
                        )
                        appendLine(
                            "    session=${item.sessionId} rx=${item.inboundPacketCount} " +
                                "freshBattery=${item.hasFreshEarbudBattery} hasAnc=${item.hasAncMode} " +
                                "batRetry=${item.batteryResubscribeCount} modeRetry=${item.modeResubscribeCount} " +
                                "probe=${item.lastProbeOutcome ?: "-"}"
                        )
                        appendLine(
                            "    0x1D modelNumber=${item.modelNumber ?: "-"} " +
                                "firmware=${item.firmwareVersion ?: "-"} " +
                                "marketing=${item.marketingVersion ?: "-"}"
                        )
                        appendLine(
                            "    0x63 eqSupport=${item.customEqFirmwareSupport} " +
                                "reported=${item.hasReceivedCustomEqReport}"
                        )
                        if (item.lastRouteAttempts.isNotEmpty()) {
                            appendLine("    routes:")
                            item.lastRouteAttempts.forEach { attempt ->
                                val detailPart = attempt.detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""
                                appendLine("      - ${attempt.routeName} (secure=${attempt.secure}): ${attempt.outcome}$detailPart")
                            }
                        }
                    }
                }
            }.trimEnd()

            return AapDiagnosticsState(
                apiLevel = apiLevel,
                release = release,
                manufacturer = manufacturer,
                displayId = displayId,
                socketConstructors = socketConstructors,
                xposedSnapshot = xposedSnapshot,
                devices = items,
                reportText = report,
            )
        }
    }
}
