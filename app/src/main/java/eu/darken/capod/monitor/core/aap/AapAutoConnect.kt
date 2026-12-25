package eu.darken.capod.monitor.core.aap

import android.bluetooth.BluetoothDevice
import eu.darken.capod.common.bluetooth.BluetoothDevice2
import eu.darken.capod.common.bluetooth.BluetoothManager2
import eu.darken.capod.common.bluetooth.l2cap.HiddenApiBypass
import eu.darken.capod.common.bluetooth.redactedForLogs
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.flow.setupCommonEventHandlers
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.AapRebuildRequest
import eu.darken.capod.pods.core.apple.aap.AapRenewReason
import eu.darken.capod.profiles.core.AppleDeviceProfile
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the AAP control channel of *already system-connected* Apple pods alive,
 * strictly yielding priority to Classic Bluetooth audio (A2DP/HFP) auto-connect:
 *
 * - Never starts a fresh AAP L2CAP connect from raw ACL-only state; `isAclConnected` is ONLY used
 *   to keep an already-READY AAP session alive across brief HFP bounces.
 * - Waits for A2DP audio to settle ([audioSettlingGraceMs]) — or up to [hfpOnlyGraceMs] when only
 *   HFP is connected — before initiating L2CAP so audio auto-connect always gets first priority.
 * - Uses bounded backoff and circuit-breaking so unsupported ROM Bluetooth stacks and OEM native
 *   AirPods managers (ColorOS / HyperOS) are never hammered.
 */
@Singleton
class AapAutoConnect private constructor(
    private val aapManager: AapConnectionManager,
    private val profilesRepo: DeviceProfilesRepo,
    private val bluetoothManager: BluetoothManager2,
    private val audioSettlingGraceMs: Long,
    private val hfpOnlyGraceMs: Long,
) {
    @Inject
    constructor(
        aapManager: AapConnectionManager,
        profilesRepo: DeviceProfilesRepo,
        bluetoothManager: BluetoothManager2,
    ) : this(
        aapManager = aapManager,
        profilesRepo = profilesRepo,
        bluetoothManager = bluetoothManager,
        audioSettlingGraceMs = AUDIO_SETTLING_GRACE_MS,
        hfpOnlyGraceMs = HFP_ONLY_GRACE_MS,
    )

    internal constructor(
        aapManager: AapConnectionManager,
        profilesRepo: DeviceProfilesRepo,
        bluetoothManager: BluetoothManager2,
        audioSettlingGraceMs: Long,
    ) : this(
        aapManager = aapManager,
        profilesRepo = profilesRepo,
        bluetoothManager = bluetoothManager,
        audioSettlingGraceMs = audioSettlingGraceMs,
        hfpOnlyGraceMs = if (audioSettlingGraceMs == 0L) 0L else HFP_ONLY_GRACE_MS,
    )

    private val processedModelCorrections = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    private val preReadyFailures = ConcurrentHashMap<String, Int>()
    private val lastFailureReasons = ConcurrentHashMap<String, AapFailureReason>()
    private val circuitBroken = ConcurrentHashMap<String, Boolean>()
    private val manualRetryPending = ConcurrentHashMap<String, Boolean>()
    private val pendingRebuilds = ConcurrentHashMap<String, AapRebuildRequest>()
    private val activeRebuilds = ConcurrentHashMap<String, AapRebuildRequest>()
    private val manualRetryVersion = MutableStateFlow(0L)

    private fun latestFailureReason(address: String): AapFailureReason =
        aapManager.diagnostics.value[address]?.failureReason?.takeIf { it != AapFailureReason.NONE }
            ?: lastFailureReasons[address]
            ?: AapFailureReason.NONE

    private fun cooldownFor(address: String): Long {
        val failures = preReadyFailures[address] ?: 0
        if (failures <= 0) return 0L
        val reason = latestFailureReason(address)
        if (reason.isChannelContention) return CONTENTION_BACKOFF_MS
        return if (failures <= HANDSHAKE_BACKOFF.size) {
            HANDSHAKE_BACKOFF[failures - 1]
        } else {
            LONG_COOLDOWN_MS
        }
    }

    private fun shouldStopRetrying(address: String): Boolean {
        val failures = preReadyFailures[address] ?: 0
        if (failures <= 0) return false
        val reason = latestFailureReason(address)
        return when {
            reason.shouldCircuitBreak -> failures >= MAX_STACK_UNSUPPORTED_ATTEMPTS
            reason.isChannelContention -> failures >= MAX_CONTENTION_ROUNDS
            else -> false
        }
    }

    fun monitor(): Flow<Unit> = merge(
        recoveryDriver(),
        penaltyTracker(),
        manualRetryTracker(),
        rebuildRequestTracker(),
        correctModelOnDeviceInfo(),
    )

    private data class RecoveryInput(
        val profiles: List<DeviceProfile>,
        val connectedDevices: List<BluetoothDevice2>,
        val bondedDevices: Set<BluetoothDevice2>,
        val states: Map<String, AapPodState>,
        val retryEpoch: Long,
    )

    private fun manualRetryTracker(): Flow<Unit> = channelFlow<Unit> {
        aapManager.retryRequests.collect { address ->
            log(TAG, INFO) { "Manual AAP retry triggered for ${address.redactedForLogs()} — clearing penalties & circuit breaker" }
            preReadyFailures.remove(address)
            lastFailureReasons.remove(address)
            circuitBroken.remove(address)
            pendingRebuilds.remove(address)
            activeRebuilds.remove(address)
            manualRetryPending[address] = true
            manualRetryVersion.value += 1
        }
    }.setupCommonEventHandlers(TAG) { "manualRetry" }

    private fun rebuildRequestsFlow(): Flow<AapRebuildRequest> =
        runCatching { aapManager.rebuildRequests }.getOrElse { flowOf() }

    private fun rebuildRequestTracker(): Flow<Unit> = channelFlow<Unit> {
        rebuildRequestsFlow().collect { request ->
            val currentSessionId = aapManager.allStates.value[request.address]?.telemetry?.sessionId ?: 0L
            if (request.sourceSessionId > 0L && currentSessionId > 0L && currentSessionId != request.sourceSessionId) {
                log(TAG, VERBOSE) {
                    "Ignoring stale AAP rebuild request for ${request.address.redactedForLogs()} " +
                        "(reqSession=${request.sourceSessionId}, curSession=$currentSessionId)"
                }
                return@collect
            }
            log(TAG, INFO) {
                "Scheduling serialized AAP-only rebuild for ${request.address.redactedForLogs()} (reason=${request.reason})"
            }
            if (request.reason == AapRenewReason.USER) {
                preReadyFailures.remove(request.address)
                lastFailureReasons.remove(request.address)
                circuitBroken.remove(request.address)
            }
            pendingRebuilds[request.address] = request
            manualRetryVersion.value += 1
        }
    }.setupCommonEventHandlers(TAG) { "rebuildRequests" }

    private fun audioConnectedFlow(): Flow<Set<String>?> =
        runCatching { bluetoothManager.audioConnectedAddresses }.getOrElse { flowOf(null) }

    private fun recoveryDriver(): Flow<Unit> = channelFlow<Unit> {
        val jobs = mutableMapOf<String, Job>()
        var lastConnected: Set<String> = emptySet()
        try {
            combine(
                profilesRepo.profiles,
                bluetoothManager.connectedDevices,
                bluetoothManager.bondedDevices(),
                aapManager.allStates,
                manualRetryVersion,
            ) { profiles, connectedDevices, bondedDevices, states, retryEpoch ->
                RecoveryInput(profiles, connectedDevices, bondedDevices, states, retryEpoch)
            }.collect { input ->
                val bonded = input.bondedDevices.associateBy { it.address }
                val profileConnected = input.connectedDevices.map { it.address }.toSet()

                // ACL cross-check ONLY protects an already-READY (or active) AAP session from brief
                // HFP AT bounces; NEVER use raw ACL alone to race ahead of A2DP/HFP auto-connect.
                val aclKeepAlive = input.profiles
                    .mapNotNull { it.address }
                    .filter { addr ->
                        addr !in profileConnected &&
                            input.states[addr]?.connectionState == AapPodState.ConnectionState.READY &&
                            isAclConnected(bonded[addr]?.internal)
                    }
                    .toSet()

                val connected = profileConnected + aclKeepAlive

                // Fresh system connection clears prior circuit breakers, penalties, and auto-rebuild budgets.
                (connected - lastConnected).forEach { address ->
                    preReadyFailures.remove(address)
                    lastFailureReasons.remove(address)
                    circuitBroken.remove(address)
                    pendingRebuilds.remove(address)
                    activeRebuilds.remove(address)
                    runCatching { aapManager.resetRenewBudget(address) }
                    aapManager.clearDiagnostics(address)
                }
                // System disconnect cancels any stale pending rebuilds for that address.
                (lastConnected - connected).forEach { address ->
                    pendingRebuilds.remove(address)
                    activeRebuilds.remove(address)
                }
                lastConnected = connected

                val targets = input.profiles
                    .filter { profile ->
                        val address = profile.address
                        val hasPendingRebuild = address != null && pendingRebuilds.containsKey(address)
                        !address.isNullOrBlank() &&
                            address in profileConnected &&
                            address in bonded &&
                            (circuitBroken[address] != true || hasPendingRebuild) &&
                            (input.states[address]?.connectionState != AapPodState.ConnectionState.READY || hasPendingRebuild)
                    }
                    .associateBy { it.address!! }

                jobs.keys.filter { it !in targets.keys }.forEach { address ->
                    jobs.remove(address)?.cancel()
                }
                targets.forEach { (address, profile) ->
                    val rebuildReq = pendingRebuilds.remove(address)
                    if (rebuildReq != null) {
                        // Serialize per-device: mark active BEFORE launching so penaltyTracker never races.
                        jobs.remove(address)?.cancel()
                        activeRebuilds[address] = rebuildReq
                        val device = bonded[address] ?: run {
                            activeRebuilds.remove(address, rebuildReq)
                            return@forEach
                        }
                        jobs[address] = launch {
                            performSerializedRebuild(address, profile, device, rebuildReq)
                        }
                    } else if (jobs[address]?.isActive != true) {
                        val device = bonded[address] ?: return@forEach
                        val skipGrace = manualRetryPending.remove(address) == true
                        jobs[address] = launch { recover(address, profile, device, skipInitialGrace = skipGrace) }
                    }
                }
            }
        } finally {
            jobs.values.forEach { it.cancel() }
            jobs.clear()
        }
    }.setupCommonEventHandlers(TAG) { "recovery" }

    private fun penaltyTracker(): Flow<Unit> = channelFlow<Unit> {
        aapManager.disconnectEvents.collect { event ->
            val rebuildInFlight = pendingRebuilds.containsKey(event.address) || activeRebuilds.containsKey(event.address)
            if (rebuildInFlight) {
                // This disconnect belongs to the retiring session of a granted serialized rebuild.
                // Never record a failure penalty or trigger 60s contention backoff during rebuild.
                return@collect
            }
            val diag = aapManager.diagnostics.value[event.address]
            if (diag?.sessionTaken == true) {
                lastFailureReasons[event.address] = AapFailureReason.CHANNEL_CONTENTION
                if (diag.circuitBroken) {
                    circuitBroken[event.address] = true
                } else {
                    val failures = preReadyFailures.merge(event.address, 1, Int::plus) ?: 1
                    if (failures >= MAX_CONTENTION_ROUNDS) {
                        circuitBroken[event.address] = true
                        aapManager.updateCircuitBreakerState(event.address, failures, circuitBroken = true)
                    }
                }
            } else if (event.wasEverReady) {
                preReadyFailures.remove(event.address)
                lastFailureReasons.remove(event.address)
                circuitBroken.remove(event.address)
            } else {
                val reason = diag?.failureReason ?: AapFailureReason.NONE
                if (reason != AapFailureReason.NONE) {
                    lastFailureReasons[event.address] = reason
                }
                preReadyFailures.merge(event.address, 1, Int::plus)
            }
        }
    }.setupCommonEventHandlers(TAG) { "penalties" }

    private suspend fun performSerializedRebuild(
        address: String,
        profile: DeviceProfile,
        bonded: BluetoothDevice2,
        request: AapRebuildRequest,
    ) {
        try {
            // Clear stale failure/cooldown state for this granted rebuild so recover() never hits 60s backoff.
            preReadyFailures.remove(address)
            lastFailureReasons.remove(address)
            circuitBroken.remove(address)
            if (request.reason == AapRenewReason.TAKEN) {
                // Fast tiered courtesy pause so an OEM popup reading initial battery finishes without tug-of-war.
                val pauseMs = if (request.attemptNumber <= 1) {
                    TAKEN_REBUILD_FIRST_DELAY_MS
                } else {
                    TAKEN_REBUILD_SECOND_DELAY_MS
                }
                delay(pauseMs)
            }
            // Only tear down the AAP L2CAP socket — NEVER disconnect Classic BT audio or change audio output.
            runCatching { aapManager.disconnect(address) }
            recover(address, profile, bonded, skipInitialGrace = true)
        } finally {
            activeRebuilds.remove(address, request)
        }
    }

    private suspend fun awaitAudioSettled(address: String) {
        if (audioSettlingGraceMs <= 0L && hfpOnlyGraceMs <= 0L) return
        val audioFlow = audioConnectedFlow()
        val initialAudio = withTimeoutOrNull(150L) { audioFlow.first() }
        if (initialAudio != null && address !in initialAudio && hfpOnlyGraceMs > 0L) {
            log(TAG) { "Deferring AAP for $address until A2DP audio connects (up to ${hfpOnlyGraceMs}ms)" }
            val a2dpArrived = withTimeoutOrNull(hfpOnlyGraceMs) {
                audioFlow.first { it != null && address in it }
            } != null
            if (!a2dpArrived) {
                // HFP-only session (e.g. call-only or single-ear HFP): already waited hfpOnlyGraceMs.
                log(TAG) { "A2DP not observed after ${hfpOnlyGraceMs}ms for $address — proceeding with AAP" }
                return
            }
        }
        if (audioSettlingGraceMs > 0L) {
            log(TAG, VERBOSE) { "Waiting ${audioSettlingGraceMs}ms audio settling grace before AAP connect for $address" }
            delay(audioSettlingGraceMs)
        }
    }

    private suspend fun recover(
        address: String,
        profile: DeviceProfile,
        bonded: BluetoothDevice2,
        skipInitialGrace: Boolean = false,
    ) {
        val bluetoothDevice = bonded.internal ?: return
        var attempt = 0

        if (!skipInitialGrace && (preReadyFailures[address] ?: 0) == 0) {
            awaitAudioSettled(address)
        }

        while (true) {
            if (shouldStopRetrying(address)) {
                val failures = preReadyFailures[address] ?: 0
                val reason = latestFailureReason(address)
                circuitBroken[address] = true
                aapManager.updateCircuitBreakerState(address, failures, circuitBroken = true)
                log(TAG, WARN) {
                    "AAP recovery circuit-broken for $address after $failures failures (reason=$reason); waiting for reconnect or manual retry"
                }
                return
            }

            val cooldown = cooldownFor(address)
            if (cooldown > 0) {
                log(TAG) { "AAP recovery cooldown ${cooldown}ms for $address (preReadyFailures=${preReadyFailures[address]}, reason=${latestFailureReason(address)})" }
                delay(cooldown)
            }

            if (aapManager.allStates.value[address]?.connectionState == AapPodState.ConnectionState.READY) {
                log(TAG, VERBOSE) { "AAP recovery already satisfied for $address" }
                preReadyFailures.remove(address)
                lastFailureReasons.remove(address)
                circuitBroken.remove(address)
                return
            }

            attempt++
            try {
                log(TAG) { "AAP recovery attempt $attempt for $address (${profile.label})" }
                aapManager.connect(address, bluetoothDevice, profile.model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(TAG, WARN) { "AAP recovery attempt $attempt failed for $address: ${e.message}" }
                val failures = preReadyFailures.merge(address, 1, Int::plus) ?: 1
                aapManager.diagnostics.value[address]?.failureReason?.takeIf { it != AapFailureReason.NONE }?.let {
                    lastFailureReasons[address] = it
                }
                aapManager.updateCircuitBreakerState(address, failures, circuitBroken = false)
                continue
            }

            if (awaitReady(address)) {
                log(TAG) { "AAP recovery reached READY for $address after $attempt attempt(s)" }
                preReadyFailures.remove(address)
                lastFailureReasons.remove(address)
                circuitBroken.remove(address)
                return
            }

            log(TAG, WARN) { "AAP recovery attempt $attempt did not reach READY for $address" }
            val failures = preReadyFailures.merge(address, 1, Int::plus) ?: 1
            aapManager.diagnostics.value[address]?.failureReason?.takeIf { it != AapFailureReason.NONE }?.let {
                lastFailureReasons[address] = it
            }
            aapManager.updateCircuitBreakerState(address, failures, circuitBroken = false)
        }
    }

    private suspend fun awaitReady(address: String): Boolean {
        val states = aapManager.allStates
            .map { it[address]?.connectionState }
            .distinctUntilChanged()

        val started = withTimeoutOrNull(START_TIMEOUT_MS) {
            states.first { it != null && it != AapPodState.ConnectionState.DISCONNECTED }
        } ?: return false
        if (started == AapPodState.ConnectionState.READY) return true

        val settled = withTimeoutOrNull(READY_TIMEOUT_MS) {
            states.first {
                it == AapPodState.ConnectionState.READY || it == AapPodState.ConnectionState.DISCONNECTED
            }
        }
        return settled == AapPodState.ConnectionState.READY
    }

    private fun correctModelOnDeviceInfo(): Flow<Unit> = aapManager.allStates
        .map { states -> states.mapValues { (_, state) -> state.deviceInfo?.modelNumber } }
        .distinctUntilChanged()
        .map { modelNumbers ->
            processedModelCorrections.retainAll(modelNumbers.keys)

            for ((address, modelNumber) in modelNumbers) {
                if (modelNumber == null) continue
                if (address in processedModelCorrections) continue
                processedModelCorrections.add(address)

                try {
                    val detectedModel = PodModel.fromModelNumber(modelNumber)
                    if (detectedModel == null) {
                        log(TAG, INFO) { "AAP reported unmapped model number '$modelNumber' for $address" }
                        continue
                    }

                    val profile = profilesRepo.profiles.first()
                        .filterIsInstance<AppleDeviceProfile>()
                        .firstOrNull { it.address == address }
                        ?: continue

                    if (profile.model == detectedModel) {
                        log(TAG, VERBOSE) { "AAP model confirmed for $address: $detectedModel" }
                        continue
                    }

                    if (profile.model.isInterchangeableWith(detectedModel)) {
                        log(TAG) { "AAP model refined within family for $address: ${profile.model} -> $detectedModel" }
                        profilesRepo.updateProfile(profile.copy(model = detectedModel))
                        continue
                    }

                    log(TAG) { "AAP model mismatch for $address: profile=${profile.model}, detected=$detectedModel" }

                    delay(2.seconds)

                    aapManager.disconnect(address)
                    profilesRepo.updateProfile(profile.copy(model = detectedModel))
                    log(TAG) { "AAP model corrected for $address: ${profile.model} -> $detectedModel" }

                    val bonded = bluetoothManager.bondedDevices().first()
                        .firstOrNull { it.address == address }
                    if (bonded != null) {
                        aapManager.connect(address, bonded.internal!!, detectedModel)
                        log(TAG) { "AAP reconnected $address with corrected model $detectedModel" }
                    }
                } catch (e: Exception) {
                    log(TAG, WARN) { "AAP model correction failed for $address: ${e.message}" }
                }
            }
        }
        .setupCommonEventHandlers(TAG) { "correctModel" }

    companion object {
        private val TAG = logTag("Monitor", "AapAutoConnect")

        internal const val START_TIMEOUT_MS = 3_000L
        internal const val READY_TIMEOUT_MS = 10_000L

        /** Bounded escalating backoff for standard retries: 2s → 6s → 15s. */
        internal val HANDSHAKE_BACKOFF = longArrayOf(2_000L, 6_000L, 15_000L)

        /** After 3 failures caused by an unsupported phone Bluetooth stack, circuit-break. */
        internal const val MAX_STACK_UNSUPPORTED_ATTEMPTS = 3

        /** Backoff when OEM native AirPods service (ColorOS / HyperOS) contends for PSM 0x1001. */
        internal const val CONTENTION_BACKOFF_MS = 60_000L
        internal const val MAX_CONTENTION_ROUNDS = 2

        /** Slow steady-state cooldown after exhausting the initial 2s/6s/15s ladder on transient errors. */
        internal const val LONG_COOLDOWN_MS = 60_000L

        /** Yield to Classic Bluetooth A2DP audio negotiation before opening L2CAP PSM 0x1001. */
        internal const val AUDIO_SETTLING_GRACE_MS = 1_200L

        /** Extra wait when only HFP is connected so A2DP can finish establishing first. */
        internal const val HFP_ONLY_GRACE_MS = 3_000L

        /** Fast tiered courtesy delays before taking back an AAP channel after a SessionTaken (0x0002) frame. */
        internal const val TAKEN_REBUILD_FIRST_DELAY_MS = 350L
        internal const val TAKEN_REBUILD_SECOND_DELAY_MS = 900L

        /**
         * Safely invokes hidden `BluetoothDevice.isConnected()` (ACL link status).
         * Returns false on JVM mocks or when hidden API access is unavailable.
         */
        internal fun isAclConnected(device: BluetoothDevice?): Boolean {
            if (device == null) return false
            return runCatching {
                HiddenApiBypass.ensureBluetoothExempted()
                val method = BluetoothDevice::class.java.getMethod("isConnected")
                (method.invoke(device) as? Boolean) == true
            }.getOrDefault(false)
        }
    }
}
