package eu.darken.capod.pods.core.apple.aap

import android.bluetooth.BluetoothDevice
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
import eu.darken.capod.common.bluetooth.redactedForLogs
import eu.darken.capod.common.coroutine.AppScope
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.engine.AapConnection
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceProfile
import eu.darken.capod.pods.core.apple.aap.protocol.ConversationAwarenessEvent
import eu.darken.capod.pods.core.apple.aap.protocol.KeyExchangeResult
import eu.darken.capod.pods.core.apple.aap.protocol.StemPressEvent
import eu.darken.capod.reaction.core.headgesture.HeadMotion
import eu.darken.capod.xposed.XposedBridgeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Singleton managing all AAP L2CAP connections.
 * Keyed by [BluetoothAddress] (stable across scan gaps and app restarts for bonded devices).
 * Connections are owned internally — consumers interact via [sendCommand] and observe via [allStates]
 * and [diagnostics].
 */
@Singleton
class AapConnectionManager @Inject constructor(
    private val socketFactory: L2capSocketFactory,
    @AppScope private val scope: CoroutineScope,
    private val timeSource: TimeSource,
    private val xposedBridgeState: XposedBridgeState,
) {
    internal constructor(
        socketFactory: L2capSocketFactory,
        scope: CoroutineScope,
        timeSource: TimeSource,
    ) : this(
        socketFactory = socketFactory,
        scope = scope,
        timeSource = timeSource,
        xposedBridgeState = XposedBridgeState(registerOnStartup = false),
    )
    companion object {
        private val TAG = logTag("AAP", "Manager")
    }

    private val mutex = Mutex()
    private val connections = mutableMapOf<BluetoothAddress, AapConnection>()
    private val connectionJobs = mutableMapOf<BluetoothAddress, Job>()
    private val intentionalDisconnects = mutableSetOf<BluetoothAddress>()
    private val probeLocks = ConcurrentHashMap<BluetoothAddress, Mutex>()
    private val renewBudgets = ConcurrentHashMap<BluetoothAddress, AapRenewBudget>()
    private val rebuildDecisionLock = Any()
    private val sessionRebuildDecisions = ConcurrentHashMap<Pair<BluetoothAddress, Long>, Boolean>()

    private val _allStates = MutableStateFlow<Map<BluetoothAddress, AapPodState>>(emptyMap())
    val allStates: StateFlow<Map<BluetoothAddress, AapPodState>> = _allStates.asStateFlow()

    private val _diagnostics = MutableStateFlow<Map<BluetoothAddress, AapDiagnosticSnapshot>>(emptyMap())
    val diagnostics: StateFlow<Map<BluetoothAddress, AapDiagnosticSnapshot>> = _diagnostics.asStateFlow()

    private val _retryRequests = MutableSharedFlow<BluetoothAddress>(extraBufferCapacity = 8)
    val retryRequests: SharedFlow<BluetoothAddress> = _retryRequests.asSharedFlow()

    private val _rebuildRequests = MutableSharedFlow<AapRebuildRequest>(extraBufferCapacity = 8)
    val rebuildRequests: SharedFlow<AapRebuildRequest> = _rebuildRequests.asSharedFlow()

    private val _disconnectEvents = MutableSharedFlow<AapDisconnectEvent>(extraBufferCapacity = 16)
    val disconnectEvents: SharedFlow<AapDisconnectEvent> = _disconnectEvents.asSharedFlow()

    /** Emits when a connection receives private keys (IRK/ENC) from the device. */
    private val _keysReceived = MutableSharedFlow<Pair<BluetoothAddress, KeyExchangeResult>>(extraBufferCapacity = 16)
    val keysReceived: SharedFlow<Pair<BluetoothAddress, KeyExchangeResult>> = _keysReceived.asSharedFlow()

    /** Emits transient stem press events from any connected device. */
    private val _stemPressEvents = MutableSharedFlow<Pair<BluetoothAddress, StemPressEvent>>(extraBufferCapacity = 32)
    val stemPressEvents: SharedFlow<Pair<BluetoothAddress, StemPressEvent>> = _stemPressEvents.asSharedFlow()
    private val _headMotion = MutableSharedFlow<Pair<BluetoothAddress, HeadMotion>>(extraBufferCapacity = 64)
    val headMotion: SharedFlow<Pair<BluetoothAddress, HeadMotion>> = _headMotion.asSharedFlow()
    private val _headSamples = MutableSharedFlow<Pair<BluetoothAddress, eu.darken.capod.reaction.core.headgesture.HeadTrackingSample>>(extraBufferCapacity = 64)
    val headSamples: SharedFlow<Pair<BluetoothAddress, eu.darken.capod.reaction.core.headgesture.HeadTrackingSample>> = _headSamples.asSharedFlow()
    private val _heartRate = MutableSharedFlow<Pair<BluetoothAddress, eu.darken.capod.reaction.core.heartrate.HeartRateReport>>(extraBufferCapacity = 32)
    val heartRate: SharedFlow<Pair<BluetoothAddress, eu.darken.capod.reaction.core.heartrate.HeartRateReport>> = _heartRate.asSharedFlow()

    private val _sleepEvents = MutableSharedFlow<BluetoothAddress>(extraBufferCapacity = 16)
    val sleepEvents: SharedFlow<BluetoothAddress> = _sleepEvents.asSharedFlow()

    private val _conversationalAwarenessEvents =
        MutableSharedFlow<Pair<BluetoothAddress, ConversationAwarenessEvent>>(extraBufferCapacity = 16)
    val conversationalAwarenessEvents: SharedFlow<Pair<BluetoothAddress, ConversationAwarenessEvent>> =
        _conversationalAwarenessEvents.asSharedFlow()

    private val _offRejectedEvents = MutableSharedFlow<BluetoothAddress>(extraBufferCapacity = 16)
    val offRejectedEvents: SharedFlow<BluetoothAddress> = _offRejectedEvents.asSharedFlow()

    private val _settingRejectedEvents =
        MutableSharedFlow<Pair<BluetoothAddress, AapCommand>>(extraBufferCapacity = 16)
    val settingRejectedEvents: SharedFlow<Pair<BluetoothAddress, AapCommand>> =
        _settingRejectedEvents.asSharedFlow()

    fun deviceState(address: BluetoothAddress) = _allStates.map { it[address] }

    /** Inspect available BluetoothSocket constructor signatures on this ROM for Troubleshooter. */
    fun inspectSocketConstructors(): List<String> =
        runCatching { socketFactory.describeSocketConstructors() }.getOrDefault(emptyList())

    /** User-initiated retry: clears circuit breaker for [address] and notifies AapAutoConnect. */
    fun retryConnect(address: BluetoothAddress) {
        log(TAG) { "Manual AAP retry requested for ${address.redactedForLogs()}" }
        resetRenewBudget(address)
        _diagnostics.update { map ->
            val prev = map[address]
            if (prev != null) {
                map + (address to prev.copy(
                    failureReason = AapFailureReason.NONE,
                    consecutiveFailures = 0,
                    circuitBroken = false,
                    sessionTaken = false,
                    updatedAt = timeSource.now(),
                ))
            } else {
                map
            }
        }
        _retryRequests.tryEmit(address)
    }

    /**
     * Unified refresh/probe entry point shared by Home pull-to-refresh, Quick Control Panel
     * refresh button, and control-command verification timeout.
     *
     * - When not READY: delegates to existing [retryConnect] recovery path.
     * - When READY: sends a single NotificationEnable probe on the live socket and waits up to
     *   ~1.5 s for any fresh inbound packet. If alive, keeps the session; if completely silent,
     *   requests a single AAP-only rebuild bounded per system connection by [AapRenewBudget].
     */
    suspend fun probeOrRefresh(
        address: BluetoothAddress,
        reason: AapRenewReason = AapRenewReason.USER,
    ): AapProbeOutcome {
        val lock = probeLocks.computeIfAbsent(address) { Mutex() }
        return lock.withLock {
            if (reason == AapRenewReason.USER) {
                resetRenewBudget(address)
            }
            val activeConn = mutex.withLock { connections[address] }
            if (activeConn == null || activeConn.state.value.connectionState != AapPodState.ConnectionState.READY) {
                if (reason == AapRenewReason.USER) {
                    retryConnect(address)
                }
                return@withLock AapProbeOutcome.RECOVERY_TRIGGERED
            }

            val probe = activeConn.probeChannel()
            when (probe) {
                AapConnection.ProbeResult.ALIVE -> {
                    updateProbeDiagnostics(address, outcome = "alive", incrementRebuild = false)
                    AapProbeOutcome.ALIVE
                }

                AapConnection.ProbeResult.NOT_CONNECTED -> {
                    if (reason == AapRenewReason.USER) retryConnect(address)
                    AapProbeOutcome.RECOVERY_TRIGGERED
                }

                AapConnection.ProbeResult.SILENT -> {
                    val budget = renewBudgets.computeIfAbsent(address) { AapRenewBudget() }
                    if (budget.take(reason)) {
                        log(TAG) {
                            "Probe silent on ${address.redactedForLogs()} session=${activeConn.sessionId} (reason=$reason) — requesting AAP-only rebuild"
                        }
                        updateProbeDiagnostics(address, outcome = "silent_rebuild", incrementRebuild = reason != AapRenewReason.USER)
                        _rebuildRequests.tryEmit(
                            AapRebuildRequest(
                                address = address,
                                reason = reason,
                                sourceSessionId = activeConn.sessionId,
                            )
                        )
                        AapProbeOutcome.REBUILD_REQUESTED
                    } else {
                        log(TAG) {
                            "Probe silent on ${address.redactedForLogs()} session=${activeConn.sessionId} — auto-rebuild budget exhausted for $reason"
                        }
                        updateProbeDiagnostics(
                            address = address,
                            outcome = "budget_exhausted",
                            incrementRebuild = false,
                            failureReason = if (reason == AapRenewReason.TAKEN) {
                                AapFailureReason.CHANNEL_CONTENTION
                            } else {
                                AapFailureReason.HANDSHAKE_TIMEOUT
                            },
                            circuitBroken = true,
                        )
                        AapProbeOutcome.BUDGET_EXHAUSTED
                    }
                }
            }
        }
    }

    internal fun resetRenewBudget(address: BluetoothAddress) {
        renewBudgets[address]?.reset()
        synchronized(rebuildDecisionLock) {
            sessionRebuildDecisions.keys.removeAll { it.first == address }
        }
    }

    internal fun consumeAutoRebuildBudget(address: BluetoothAddress, reason: AapRenewReason): Boolean =
        renewBudgets.computeIfAbsent(address) { AapRenewBudget() }.take(reason)

    private fun handleAutoRebuildSignal(
        address: BluetoothAddress,
        reason: AapRenewReason,
        sessionId: Long,
    ): Boolean {
        val granted: Boolean
        val attemptNum: Int
        synchronized(rebuildDecisionLock) {
            if (sessionId > 0L) {
                sessionRebuildDecisions[address to sessionId]?.let { return it }
            }
            granted = consumeAutoRebuildBudget(address, reason)
            attemptNum = renewBudgets[address]?.usedCount(reason) ?: 1
            if (sessionId > 0L) {
                sessionRebuildDecisions[address to sessionId] = granted
            }
            if (sessionRebuildDecisions.size > 64) {
                sessionRebuildDecisions.keys.removeAll { it.first != address }
            }
        }

        if (granted) {
            log(TAG) {
                "Auto AAP rebuild requested for ${address.redactedForLogs()} session=$sessionId (reason=$reason, attempt=$attemptNum)"
            }
            updateProbeDiagnostics(
                address = address,
                outcome = "auto_rebuild_${reason}_$attemptNum",
                incrementRebuild = true,
            )
            _rebuildRequests.tryEmit(
                AapRebuildRequest(
                    address = address,
                    reason = reason,
                    sourceSessionId = sessionId,
                    attemptNumber = attemptNum,
                )
            )
        } else {
            log(TAG) {
                "Auto AAP rebuild budget exhausted for ${address.redactedForLogs()} session=$sessionId (reason=$reason)"
            }
            updateProbeDiagnostics(
                address = address,
                outcome = "budget_exhausted_$reason",
                incrementRebuild = false,
                failureReason = if (reason == AapRenewReason.TAKEN) {
                    AapFailureReason.CHANNEL_CONTENTION
                } else {
                    AapFailureReason.HANDSHAKE_TIMEOUT
                },
                circuitBroken = reason == AapRenewReason.TAKEN || reason == AapRenewReason.SILENT,
            )
        }
        return granted
    }

    private fun updateProbeDiagnostics(
        address: BluetoothAddress,
        outcome: String,
        incrementRebuild: Boolean,
        failureReason: AapFailureReason? = null,
        circuitBroken: Boolean? = null,
    ) {
        _diagnostics.update { map ->
            val prev = map[address] ?: AapDiagnosticSnapshot(address = address)
            map + (address to prev.copy(
                lastProbeOutcome = outcome,
                autoRebuildCount = prev.autoRebuildCount + if (incrementRebuild) 1 else 0,
                failureReason = failureReason ?: prev.failureReason,
                circuitBroken = circuitBroken ?: prev.circuitBroken,
                updatedAt = timeSource.now(),
            ))
        }
    }

    internal fun updateCircuitBreakerState(
        address: BluetoothAddress,
        consecutiveFailures: Int,
        circuitBroken: Boolean,
    ) {
        _diagnostics.update { map ->
            val prev = map[address] ?: AapDiagnosticSnapshot(address = address)
            map + (address to prev.copy(
                consecutiveFailures = consecutiveFailures,
                circuitBroken = circuitBroken,
                updatedAt = timeSource.now(),
            ))
        }
    }

    internal fun clearDiagnostics(address: BluetoothAddress) {
        synchronized(rebuildDecisionLock) {
            sessionRebuildDecisions.keys.removeAll { it.first == address }
        }
        _diagnostics.update { it - address }
    }

    private fun recordConnectionDiagnostics(
        address: BluetoothAddress,
        transport: AapConnection.TransportDiagnostics,
        failed: Boolean,
        sessionId: Long = 0L,
    ) {
        _diagnostics.update { map ->
            val prev = map[address]
            val failures = if (failed) (prev?.consecutiveFailures ?: 0) + 1 else 0
            map + (address to AapDiagnosticSnapshot(
                address = address,
                failureReason = if (failed) transport.failureReason else AapFailureReason.NONE,
                lastRouteName = transport.lastRouteName ?: prev?.lastRouteName,
                routeAttempts = transport.routeAttempts.ifEmpty { prev?.routeAttempts ?: emptyList() },
                socketConstructors = transport.socketConstructors.ifEmpty { prev?.socketConstructors ?: emptyList() },
                consecutiveFailures = failures,
                circuitBroken = if (failed) prev?.circuitBroken == true else false,
                updatedAt = timeSource.now(),
                sessionId = if (sessionId > 0L) sessionId else (prev?.sessionId ?: 0L),
                sessionTaken = transport.sessionTaken,
                lastProbeOutcome = prev?.lastProbeOutcome,
                autoRebuildCount = prev?.autoRebuildCount ?: 0,
            ))
        }
    }

    suspend fun connect(
        address: BluetoothAddress,
        device: BluetoothDevice,
        model: PodModel,
    ) = mutex.withLock {
        if (connections.containsKey(address)) {
            log(TAG) { "Already connected to $address" }
            return
        }

        intentionalDisconnects.remove(address)

        val profile = AapDeviceProfile.forModel(model)
        val connection = AapConnection(
            device = device,
            profile = profile,
            socketFactory = socketFactory,
            timeSource = timeSource,
            xposedBluetoothHookActive = { xposedBridgeState.state.value.isBluetoothHookReady },
        )
        connections[address] = connection

        try {
            connection.connect(scope)
        } catch (e: Exception) {
            connections.remove(address)
            recordConnectionDiagnostics(address, connection.diagnostics, failed = true)
            throw e
        }

        // Capture route attempts even while handshaking
        if (connection.diagnostics.routeAttempts.isNotEmpty()) {
            val handshakeHealthy = connection.diagnostics.failureReason == AapFailureReason.NONE
            _diagnostics.update { map ->
                val prev = map[address]
                map + (address to AapDiagnosticSnapshot(
                    address = address,
                    failureReason = connection.diagnostics.failureReason,
                    lastRouteName = connection.diagnostics.lastRouteName,
                    routeAttempts = connection.diagnostics.routeAttempts,
                    socketConstructors = connection.diagnostics.socketConstructors.ifEmpty { prev?.socketConstructors ?: emptyList() },
                    consecutiveFailures = if (handshakeHealthy) 0 else (prev?.consecutiveFailures ?: 0),
                    circuitBroken = if (handshakeHealthy) false else (prev?.circuitBroken == true),
                    sessionTaken = if (handshakeHealthy) false else (prev?.sessionTaken == true),
                    updatedAt = timeSource.now(),
                    sessionId = connection.sessionId.takeIf { it > 0L } ?: (prev?.sessionId ?: 0L),
                    lastProbeOutcome = prev?.lastProbeOutcome,
                    autoRebuildCount = prev?.autoRebuildCount ?: 0,
                ))
            }
        }

        connectionJobs[address] = scope.launch {
            launch { connection.headMotion.collect { _headMotion.tryEmit(address to it) } }
            launch { connection.headSamples.collect { _headSamples.tryEmit(address to it) } }
            launch { connection.heartRate.collect { _heartRate.tryEmit(address to it) } }
            launch {
                connection.keysReceived.collect { keys ->
                    _keysReceived.tryEmit(address to keys)
                }
            }
            launch {
                connection.stemPressEvents.collect { event ->
                    _stemPressEvents.tryEmit(address to event)
                }
            }
            launch {
                connection.sleepEvents.collect {
                    _sleepEvents.tryEmit(address)
                }
            }
            launch {
                connection.conversationalAwarenessEvents.collect { event ->
                    _conversationalAwarenessEvents.tryEmit(address to event)
                }
            }
            launch {
                connection.offRejected.collect {
                    _offRejectedEvents.tryEmit(address)
                }
            }
            launch {
                connection.settingRejected.collect { command ->
                    _settingRejectedEvents.tryEmit(address to command)
                }
            }
            launch {
                connection.renewSignals.collect { signal ->
                    val reason = when (signal) {
                        AapConnection.SessionRenewSignal.SILENT -> AapRenewReason.SILENT
                        AapConnection.SessionRenewSignal.TAKEN -> AapRenewReason.TAKEN
                        AapConnection.SessionRenewSignal.NO_BATTERY -> AapRenewReason.NO_BATTERY
                    }
                    handleAutoRebuildSignal(address, reason, connection.sessionId)
                }
            }

            connection.state.collect { podState ->
                if (podState.connectionState == AapPodState.ConnectionState.DISCONNECTED) {
                    log(TAG) { "Connection to ${address.redactedForLogs()} session=${connection.sessionId} disconnected" }
                    val wasIntentional = mutex.withLock {
                        if (connections[address] !== connection) return@withLock null
                        connections.remove(address)
                        connectionJobs.remove(address)
                        connection.disconnect()
                        _allStates.update { it - address }
                        val intentional = address in intentionalDisconnects
                        intentionalDisconnects.remove(address)
                        intentional
                    }

                    if (wasIntentional == false) {
                        val transportDiag = connection.diagnostics
                        if (transportDiag.sessionTaken) {
                            val rebuildGranted = handleAutoRebuildSignal(
                                address = address,
                                reason = AapRenewReason.TAKEN,
                                sessionId = connection.sessionId,
                            )
                            if (!rebuildGranted) {
                                recordConnectionDiagnostics(address, transportDiag, failed = true, sessionId = connection.sessionId)
                            }
                        } else if (!connection.wasEverReady) {
                            recordConnectionDiagnostics(address, transportDiag, failed = true, sessionId = connection.sessionId)
                        }
                        _disconnectEvents.tryEmit(
                            AapDisconnectEvent(
                                address = address,
                                wasEverReady = connection.wasEverReady,
                            )
                        )
                    }

                    cancel()
                } else {
                    if (podState.connectionState == AapPodState.ConnectionState.READY) {
                        recordConnectionDiagnostics(address, connection.diagnostics, failed = false, sessionId = connection.sessionId)
                    }
                    mutex.withLock {
                        if (connections[address] === connection) {
                            _allStates.update { it + (address to podState) }
                        }
                    }
                }
            }
        }
    }

    suspend fun disconnect(address: BluetoothAddress) = mutex.withLock {
        intentionalDisconnects.add(address)
        val connection = connections.remove(address) ?: run {
            intentionalDisconnects.remove(address)
            return
        }
        connectionJobs.remove(address)?.cancel()
        connection.disconnect()
        _allStates.update { it - address }
    }

    suspend fun sendCommand(address: BluetoothAddress, command: AapCommand) {
        val connection = mutex.withLock { connections[address] }
            ?: throw IllegalStateException("No connection for $address")
        connection.send(command)
    }
}

data class AapDisconnectEvent(
    val address: BluetoothAddress,
    val wasEverReady: Boolean,
)

enum class AapRenewReason(val limit: Int) {
    /** User-triggered manual refresh/retry; always allowed. */
    USER(Int.MAX_VALUE),
    /** Completely silent AAP channel; up to 2 automatic rebuilds per system connection. */
    SILENT(2),
    /** Explicitly displaced by another host app (0x0002); up to 2 fast automatic rebuilds per system connection. */
    TAKEN(2),
    /** Partial packets arrived without any earbud battery; at most 1 automatic rebuild per system connection. */
    NO_BATTERY(1),
}

enum class AapProbeOutcome {
    ALIVE,
    REBUILD_REQUESTED,
    BUDGET_EXHAUSTED,
    RECOVERY_TRIGGERED,
}

data class AapRebuildRequest(
    val address: BluetoothAddress,
    val reason: AapRenewReason,
    val sourceSessionId: Long,
    val attemptNumber: Int = 1,
)

/** Per-system-connection budget preserved across AAP rebuilds; reset on new BT connection or manual retry. */
internal class AapRenewBudget {
    private val used = ConcurrentHashMap<AapRenewReason, Int>()

    fun take(reason: AapRenewReason): Boolean {
        if (reason == AapRenewReason.USER) return true
        val count = used.merge(reason, 1, Int::plus) ?: 1
        return count <= reason.limit
    }

    fun usedCount(reason: AapRenewReason): Int = used[reason] ?: 0

    fun reset() = used.clear()
}
