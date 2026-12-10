package eu.darken.capod.pods.core.apple.aap

import android.bluetooth.BluetoothDevice
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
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

    private val _allStates = MutableStateFlow<Map<BluetoothAddress, AapPodState>>(emptyMap())
    val allStates: StateFlow<Map<BluetoothAddress, AapPodState>> = _allStates.asStateFlow()

    private val _diagnostics = MutableStateFlow<Map<BluetoothAddress, AapDiagnosticSnapshot>>(emptyMap())
    val diagnostics: StateFlow<Map<BluetoothAddress, AapDiagnosticSnapshot>> = _diagnostics.asStateFlow()

    private val _retryRequests = MutableSharedFlow<BluetoothAddress>(extraBufferCapacity = 8)
    val retryRequests: SharedFlow<BluetoothAddress> = _retryRequests.asSharedFlow()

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
        log(TAG) { "Manual AAP retry requested for $address" }
        _diagnostics.update { map ->
            val prev = map[address]
            if (prev != null) {
                map + (address to prev.copy(
                    failureReason = AapFailureReason.NONE,
                    consecutiveFailures = 0,
                    circuitBroken = false,
                    updatedAt = timeSource.now(),
                ))
            } else {
                map
            }
        }
        _retryRequests.tryEmit(address)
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
        _diagnostics.update { it - address }
    }

    private fun recordConnectionDiagnostics(
        address: BluetoothAddress,
        transport: AapConnection.TransportDiagnostics,
        failed: Boolean,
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
            _diagnostics.update { map ->
                val prev = map[address]
                map + (address to AapDiagnosticSnapshot(
                    address = address,
                    failureReason = connection.diagnostics.failureReason,
                    lastRouteName = connection.diagnostics.lastRouteName,
                    routeAttempts = connection.diagnostics.routeAttempts,
                    socketConstructors = connection.diagnostics.socketConstructors.ifEmpty { prev?.socketConstructors ?: emptyList() },
                    consecutiveFailures = prev?.consecutiveFailures ?: 0,
                    circuitBroken = prev?.circuitBroken == true,
                    updatedAt = timeSource.now(),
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

            connection.state.collect { podState ->
                if (podState.connectionState == AapPodState.ConnectionState.DISCONNECTED) {
                    log(TAG) { "Connection to $address disconnected" }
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
                        if (!connection.wasEverReady) {
                            recordConnectionDiagnostics(address, transportDiag, failed = true)
                        }
                        _disconnectEvents.tryEmit(
                            AapDisconnectEvent(
                                address = address,
                                wasEverReady = connection.wasEverReady,
                                failureReason = transportDiag.failureReason,
                            )
                        )
                    }

                    cancel()
                } else {
                    if (podState.connectionState == AapPodState.ConnectionState.READY) {
                        recordConnectionDiagnostics(address, connection.diagnostics, failed = false)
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
    val failureReason: AapFailureReason = AapFailureReason.NONE,
)
