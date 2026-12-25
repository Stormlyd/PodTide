package eu.darken.capod.pods.core.apple.aap.engine

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.bluetooth.l2cap.L2capSocketFactory
import eu.darken.capod.common.bluetooth.redactedForLogs
import eu.darken.capod.common.debug.logging.Logging
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapFailureClassifier
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.AapRouteAttempt
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceProfile
import eu.darken.capod.pods.core.apple.aap.protocol.AapFrameReassembler
import eu.darken.capod.pods.core.apple.aap.protocol.AapMessageType
import eu.darken.capod.pods.core.apple.aap.protocol.AapPacket
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.aap.protocol.AapSleepEvent
import eu.darken.capod.pods.core.apple.aap.protocol.ConversationAwarenessEvent
import eu.darken.capod.pods.core.apple.aap.protocol.KeyExchangeResult
import eu.darken.capod.pods.core.apple.aap.protocol.StemPressEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Manages a single AAP L2CAP connection to a device.
 *
 * Key transport behaviors:
 * - Iterates [L2capSocketFactory.candidateRoutes] (secure hidden constructors with Apple SDP UUID first),
 *   switching to the next route both on `connect()` failure AND when a socket connects but returns
 *   immediate EOF (`read() == -1`) within [firstReadProbeMs] before any packet arrives.
 * - Starts `readLoop` BEFORE sending `Handshake (0x0000)`.
 * - Sends post-handshake frames in throttled order after `ConnectResponse` (or [connectResponseWaitMs]):
 *   `0x4D InitExt (H2+ only) -> 0x0F NotificationEnable -> 0x29 EqUnlock -> 0x30 PrivateKeyRequest (+ 0x22 CaseInfo)`.
 * - If no device data arrives within [resubscribeDelayMs], retries `0x4D + 0x0F + 0x29` once on the
 *   same open socket without tearing down L2CAP.
 * - Ensures `0x29` EqUnlock has been sent before any `SetCustomEq (0x63)` write via [ensureEqUnlockSent].
 * - Uses an 8192B read buffer + [AapFrameReassembler] for split 0x17 RTBuddy frames.
 */
@SuppressLint("MissingPermission")
internal class AapConnection(
    private val device: BluetoothDevice,
    private val profile: AapDeviceProfile,
    private val socketFactory: L2capSocketFactory,
    timeSource: TimeSource,
    private val connectTimeout: Duration = DEFAULT_CONNECT_TIMEOUT,
    private val handshakeTimeout: Duration = DEFAULT_HANDSHAKE_TIMEOUT,
    private val firstReadProbeMs: Long = DEFAULT_FIRST_READ_PROBE_MS,
    private val connectResponseWaitMs: Long = DEFAULT_CONNECT_RESPONSE_WAIT_MS,
    private val handshakeStepDelayMs: Long = DEFAULT_HANDSHAKE_STEP_DELAY_MS,
    private val resubscribeDelayMs: Long = DEFAULT_RESUBSCRIBE_DELAY_MS,
    private val postReadyEqUnlockDelayMs: Long = DEFAULT_POST_READY_EQ_UNLOCK_DELAY_MS,
    private val firstBatteryCheckMs: Long = DEFAULT_FIRST_BATTERY_CHECK_MS,
    private val secondCheckMs: Long = DEFAULT_SECOND_CHECK_MS,
    private val batteryChaseWaitMs: Long = DEFAULT_BATTERY_CHASE_WAIT_MS,
    private val modeChaseDelayMs: Long = DEFAULT_MODE_CHASE_DELAY_MS,
    private val probeWaitMs: Long = DEFAULT_PROBE_WAIT_MS,
    private val xposedBluetoothHookActive: () -> Boolean = { false },
) {

    enum class ProbeResult {
        ALIVE,
        SILENT,
        NOT_CONNECTED,
    }

    enum class SessionRenewSignal {
        SILENT,
        TAKEN,
        NO_BATTERY,
    }

    data class TransportDiagnostics(
        val failureReason: AapFailureReason = AapFailureReason.NONE,
        val lastRouteName: String? = null,
        val routeAttempts: List<AapRouteAttempt> = emptyList(),
        val socketConstructors: List<String> = emptyList(),
        val sessionTaken: Boolean = false,
    )

    private enum class FirstReadOutcome {
        DATA_RECEIVED,
        IMMEDIATE_EOF,
        PEER_REJECTED,
    }

    private val engine = AapSessionEngine(profile, timeSource)
    private val _renewSignals = MutableSharedFlow<SessionRenewSignal>(extraBufferCapacity = 4)
    val renewSignals: SharedFlow<SessionRenewSignal> = _renewSignals.asSharedFlow()

    /** True once this connection's session reached READY at least once. Survives the engine reset. */
    val wasEverReady: Boolean get() = engine.wasEverReady
    @Volatile
    private var lastSessionId: Long = 0L
    val sessionId: Long get() = engine.sessionId.takeIf { it > 0L } ?: lastSessionId
    val inboundPacketCount: Long get() = engine.inboundPacketCount
    val isSessionTaken: Boolean get() = sessionTaken.get()

    val state: StateFlow<AapPodState> get() = engine.state
    val keysReceived: SharedFlow<KeyExchangeResult> get() = engine.keysReceived
    val stemPressEvents: SharedFlow<StemPressEvent> get() = engine.stemPressEvents
    val headMotion get() = engine.headMotion
    val headSamples get() = engine.headSamples
    val heartRate: SharedFlow<eu.darken.capod.reaction.core.heartrate.HeartRateReport> get() = engine.heartRate
    val sleepEvents: SharedFlow<AapSleepEvent> get() = engine.sleepEvents
    val conversationalAwarenessEvents: SharedFlow<ConversationAwarenessEvent> get() = engine.conversationalAwarenessEvents
    val offRejected: SharedFlow<Unit> get() = engine.offRejected
    val settingRejected: SharedFlow<AapCommand> get() = engine.settingRejected

    @Volatile
    var diagnostics: TransportDiagnostics = TransportDiagnostics()
        private set

    @Volatile
    private var socket: BluetoothSocket? = null
    @Volatile
    private var sessionScope: CoroutineScope? = null
    private var readerJob: Job? = null
    private var handshakeJob: Job? = null
    private var modeChaseJob: Job? = null
    private var watchdogJob: Job? = null
    private val disconnected = AtomicBoolean(false)
    private val eqUnlockSent = AtomicBoolean(false)
    private val peerRejected = AtomicBoolean(false)
    private val sessionTaken = AtomicBoolean(false)
    private val handshakeTimedOut = AtomicBoolean(false)
    private val writeMutex = Mutex()
    private val probeMutex = Mutex()
    private val reassembler = AapFrameReassembler()

    private fun effectiveSupportsAncControl(): Boolean {
        if (runCatching { profile.supportsAncControl }.getOrDefault(false)) return true
        val modelNumber = state.value.deviceInfo?.modelNumber ?: return false
        return PodModel.fromModelNumber(modelNumber)?.features?.hasAncControl == true
    }

    /**
     * Opens the L2CAP socket using candidate routes, starts the read loop before sending handshake,
     * and launches the staged post-handshake sequence in [scope].
     */
    suspend fun connect(scope: CoroutineScope) = withContext(Dispatchers.IO) {
        if (state.value.connectionState != AapPodState.ConnectionState.DISCONNECTED) {
            throw IllegalStateException("connect() called in state ${state.value.connectionState}")
        }

        disconnected.set(false)
        eqUnlockSent.set(false)
        peerRejected.set(false)
        sessionTaken.set(false)
        handshakeTimedOut.set(false)
        sessionScope = scope
        engine.onControlTimeoutChannelProbe = {
            sessionScope?.launch(Dispatchers.IO) {
                val res = probeChannel()
                if (res == ProbeResult.SILENT) {
                    _renewSignals.tryEmit(SessionRenewSignal.SILENT)
                }
            }
        }
        engine.start(scope)
        lastSessionId = engine.sessionId

        val attempts = CopyOnWriteArrayList<AapRouteAttempt>()
        val factoryRoutes = runCatching { socketFactory.candidateRoutes(device, PSM) }.getOrNull().orEmpty()
        val routes = if (factoryRoutes.isNotEmpty()) {
            factoryRoutes
        } else {
            listOf(
                L2capSocketFactory.SocketRoute("legacy_createSocket", secure = false) {
                    socketFactory.createSocket(device, PSM)
                }
            )
        }

        var lastError: Throwable? = null
        var activeSock: BluetoothSocket? = null
        var activeRouteName: String? = null
        var activeAlreadyProbedFirstRead = false
        var connectResponseArrived: CompletableDeferred<Int>? = null
        var anyDataReceived: AtomicBoolean? = null

        try {
            for ((index, route) in routes.withIndex()) {
                val hasMoreRoutes = index < routes.lastIndex
                val sock = try {
                    route.create()
                } catch (e: SecurityException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "permission_denied", e.message)
                    lastError = e
                    throw e
                } catch (e: IllegalArgumentException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "psm_rejected", e.message)
                    lastError = e
                    continue
                } catch (e: NoSuchMethodException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "no_such_method", e.message)
                    lastError = e
                    continue
                } catch (e: ReflectiveOperationException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "reflection_blocked", e.message)
                    lastError = e
                    continue
                } catch (e: IOException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "create_io_error", e.message)
                    lastError = e
                    continue
                } catch (e: Throwable) {
                    attempts += AapRouteAttempt(route.name, route.secure, "create_error", "${e::class.simpleName}: ${e.message}")
                    lastError = e
                    continue
                }

                try {
                    sock.connectCancellable()
                } catch (e: TimeoutCancellationException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "connect_timeout", e.message)
                    lastError = e
                    if (!hasMoreRoutes) throw e
                    continue
                } catch (e: SecurityException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "permission_denied", e.message)
                    lastError = e
                    throw e
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    attempts += AapRouteAttempt(route.name, route.secure, "connect_io_error", e.message)
                    lastError = e
                    log(TAG, Logging.Priority.VERBOSE) { "Route ${route.name} connect failed: ${e.message}" }
                    continue
                } catch (e: Throwable) {
                    attempts += AapRouteAttempt(route.name, route.secure, "connect_error", "${e::class.simpleName}: ${e.message}")
                    lastError = e
                    continue
                }

                // Socket connected! Start readLoop BEFORE sending Handshake so ConnectResponse can never be missed.
                val crDeferred = CompletableDeferred<Int>()
                val firstReadDeferred = CompletableDeferred<FirstReadOutcome>()
                val dataFlag = AtomicBoolean(false)

                socket = sock
                reassembler.reset()
                engine.onHandshakeSent()

                val job = scope.launch(Dispatchers.IO) {
                    readLoop(
                        sock = sock,
                        connectResponseArrived = crDeferred,
                        firstReadOutcome = firstReadDeferred,
                        anyDataReceived = dataFlag,
                        allowRouteRetryOnImmediateEof = hasMoreRoutes,
                    )
                }
                readerJob = job

                try {
                    writeFrame(sock, profile.encodeHandshake(), "Handshake")
                } catch (e: IOException) {
                    job.cancel()
                    sock.closeQuietly()
                    socket = null
                    attempts += AapRouteAttempt(route.name, route.secure, "handshake_write_error", e.message)
                    lastError = e
                    engine.start(scope)
        lastSessionId = engine.sessionId
                    continue
                }

                if (hasMoreRoutes) {
                    val probe = withTimeoutOrNull(firstReadProbeMs) { firstReadDeferred.await() }
                    if (probe == FirstReadOutcome.IMMEDIATE_EOF) {
                        log(TAG, Logging.Priority.WARN) {
                            "Route ${route.name} hit immediate EOF before handshake response — switching route"
                        }
                        job.cancel()
                        sock.closeQuietly()
                        socket = null
                        readerJob = null
                        reassembler.reset()
                        attempts += AapRouteAttempt(route.name, route.secure, "eof_on_first_read")
                        lastError = IOException("Immediate EOF on route ${route.name}")
                        engine.start(scope)
        lastSessionId = engine.sessionId
                        continue
                    }
                    if (probe == FirstReadOutcome.PEER_REJECTED) {
                        attempts += AapRouteAttempt(route.name, route.secure, "peer_rejected")
                        updateDiagnostics(
                            error = null,
                            attempts = attempts,
                            lastRouteName = route.name,
                            peerRejected = true,
                        )
                        return@withContext
                    }
                }

                attempts += AapRouteAttempt(route.name, route.secure, "connected")
                activeSock = sock
                activeRouteName = route.name
                activeAlreadyProbedFirstRead = hasMoreRoutes
                connectResponseArrived = crDeferred
                anyDataReceived = dataFlag
                log(TAG, Logging.Priority.INFO) {
                    "Connected to ${device.address.redactedForLogs()} session=$sessionId via route=${route.name}"
                }
                break
            }

            val sock = activeSock
            if (sock == null) {
                val ctors = runCatching { socketFactory.describeSocketConstructors() }.getOrDefault(emptyList())
                updateDiagnostics(
                    error = lastError,
                    attempts = attempts,
                    lastRouteName = attempts.lastOrNull()?.routeName,
                    socketConstructors = ctors,
                )
                throw (lastError ?: IOException("All L2CAP socket routes failed for ${device.address.redactedForLogs()}"))
            }

            diagnostics = TransportDiagnostics(
                failureReason = AapFailureReason.NONE,
                lastRouteName = activeRouteName,
                routeAttempts = attempts.toList(),
            )

            // Launch throttled post-handshake initialization + unified battery/silent follow-up in scope.
            val crWait = connectResponseArrived!!
            val dataFlag = anyDataReceived!!
            handshakeJob = scope.launch(Dispatchers.IO) {
                runPostHandshakeSequence(
                    sock = sock,
                    connectResponseArrived = crWait,
                    anyDataReceived = dataFlag,
                    alreadyProbedFirstRead = activeAlreadyProbedFirstRead,
                )
            }
            modeChaseJob = scope.launch(Dispatchers.IO) {
                runDelayedModeChase(sock)
            }

            // Handshake watchdog: tear down if neither READY nor DISCONNECTED within handshakeTimeout.
            // Once READY, memorize the winning L2CAP route for instant 1-shot reconnects and
            // dispatch deferred 0x29 EQ unlock independently so battery follow-up waits never block it.
            watchdogJob = scope.launch {
                val settled = withTimeoutOrNull(handshakeTimeout) {
                    state.first {
                        it.connectionState == AapPodState.ConnectionState.READY ||
                            it.connectionState == AapPodState.ConnectionState.DISCONNECTED
                    }
                }
                if (settled?.connectionState == AapPodState.ConnectionState.READY) {
                    activeRouteName?.let { routeName ->
                        runCatching { socketFactory.rememberSuccessfulRoute(device.address, routeName) }
                    }
                    if (profile.encodeEqUnlock() != null && !eqUnlockSent.get()) {
                        launch(Dispatchers.IO) {
                            if (postReadyEqUnlockDelayMs > 0L) delay(postReadyEqUnlockDelayMs)
                            if (!disconnected.get() && socket === sock && !eqUnlockSent.get()) {
                                ensureEqUnlockSent()
                            }
                        }
                    }
                } else if (settled == null && state.value.connectionState != AapPodState.ConnectionState.READY) {
                    log(TAG, Logging.Priority.WARN) {
                        "Handshake timed out after $handshakeTimeout for ${device.address.redactedForLogs()} session=$sessionId — disconnecting"
                    }
                    handshakeTimedOut.set(true)
                    updateDiagnostics(
                        error = null,
                        attempts = attempts,
                        lastRouteName = activeRouteName,
                        handshakeTimedOut = true,
                    )
                    disconnect()
                }
            }
        } catch (e: Exception) {
            log(TAG, Logging.Priority.ERROR) { "Connection failed: $e" }
            if (diagnostics.failureReason == AapFailureReason.NONE) {
                val ctors = runCatching { socketFactory.describeSocketConstructors() }.getOrDefault(emptyList())
                updateDiagnostics(
                    error = e,
                    attempts = attempts,
                    lastRouteName = activeRouteName ?: attempts.lastOrNull()?.routeName,
                    socketConstructors = ctors,
                )
            }
            cleanupSocket()
            readerJob?.cancel()
            readerJob = null
            handshakeJob?.cancel()
            handshakeJob = null
            modeChaseJob?.cancel()
            modeChaseJob = null
            watchdogJob?.cancel()
            watchdogJob = null
            engine.reset()
            throw e
        }
    }

    private suspend fun runPostHandshakeSequence(
        sock: BluetoothSocket,
        connectResponseArrived: CompletableDeferred<Int>,
        anyDataReceived: AtomicBoolean,
        alreadyProbedFirstRead: Boolean = false,
    ) {
        try {
            // Wait briefly for ConnectResponse (0x0001) before sending InitExt / subscriptions.
            // Skip waiting a second time when the multi-route first-read probe already elapsed.
            val status = when {
                connectResponseArrived.isCompleted -> connectResponseArrived.getCompleted()
                !alreadyProbedFirstRead -> withTimeoutOrNull(connectResponseWaitMs) { connectResponseArrived.await() }
                else -> null
            }
            if (status != null && status != 0) return
            if (disconnected.get() || peerRejected.get() || sessionTaken.get() || socket !== sock) return

            // 1. InitExt (0x4D) — H2+ models only
            profile.encodeInitExt()?.let { initExt ->
                delay(handshakeStepDelayMs)
                if (disconnected.get() || socket !== sock) return
                writeFrame(sock, initExt, "InitExt")
            }

            // 2. NotificationEnable (0x0F)
            delay(handshakeStepDelayMs)
            if (disconnected.get() || socket !== sock) return
            for (packet in profile.encodeNotificationEnable()) {
                if (disconnected.get() || socket !== sock) return
                writeFrame(sock, packet, "NotificationEnable")
            }

            // 3. PrivateKeyRequest (0x30) + optional CaseInfoProbe (0x22)
            // Note: 0x29 EqUnlock is deferred until READY (or on-demand before SetCustomEq) so the
            // initial handshake stays lean and matches the v0.4.2 stability baseline.
            delay(handshakeStepDelayMs)
            if (disconnected.get() || socket !== sock) return
            profile.encodePrivateKeyRequest()?.let { keyReq ->
                writeFrame(sock, keyReq, "PrivateKeyRequest")
            }
            profile.encodeCaseInfoRequest()?.let { caseReq ->
                writeFrame(sock, caseReq, "CaseInfoProbe")
            }

            // 4. Unified first battery / silent check (default 600ms, clamped to resubscribeDelayMs for tests).
            // Merged with the legacy silent-resubscribe path so we never double-schedule retries.
            val effectiveFirstCheckMs = minOf(firstBatteryCheckMs, resubscribeDelayMs).coerceAtLeast(10L)
            withTimeoutOrNull(effectiveFirstCheckMs) {
                state.first { it.hasAnyEarbudBattery || it.connectionState == AapPodState.ConnectionState.DISCONNECTED }
            }
            if (disconnected.get() || sessionTaken.get() || socket !== sock) return

            if (!state.value.hasAnyEarbudBattery) {
                val silentBeforeRetry = !anyDataReceived.get() &&
                    state.value.connectionState == AapPodState.ConnectionState.HANDSHAKING
                log(TAG, Logging.Priority.INFO) {
                    "No earbud battery after ${effectiveFirstCheckMs}ms on ${device.address.redactedForLogs()} " +
                        "session=$sessionId (silent=$silentBeforeRetry) — resending subscriptions on same socket"
                }
                engine.markBatteryResubscribe()
                if (silentBeforeRetry) {
                    profile.encodeInitExt()?.let { writeFrame(sock, it, "InitExt(retry)") }
                }
                for (packet in profile.encodeNotificationEnable()) {
                    if (disconnected.get() || socket !== sock) return
                    writeFrame(sock, packet, "NotificationEnable(battery-retry)")
                }
            }

            // 5. Second check (default 1000ms later): separate completely silent vs partial-data-without-battery.
            if (!state.value.hasAnyEarbudBattery) {
                val effectiveSecondCheckMs = if (resubscribeDelayMs < DEFAULT_RESUBSCRIBE_DELAY_MS) {
                    resubscribeDelayMs.coerceAtLeast(50L)
                } else {
                    secondCheckMs
                }
                withTimeoutOrNull(effectiveSecondCheckMs) {
                    state.first { it.hasAnyEarbudBattery || it.connectionState == AapPodState.ConnectionState.DISCONNECTED }
                }
                if (disconnected.get() || sessionTaken.get() || socket !== sock) return

                if (!anyDataReceived.get() && state.value.connectionState != AapPodState.ConnectionState.READY) {
                    log(TAG, Logging.Priority.WARN) {
                        "Channel completely silent (0 data frames) on ${device.address.redactedForLogs()} session=$sessionId — signalling bounded silent rebuild"
                    }
                    _renewSignals.tryEmit(SessionRenewSignal.SILENT)
                    return
                } else if (!state.value.hasAnyEarbudBattery &&
                    state.value.connectionState == AapPodState.ConnectionState.READY
                ) {
                    // Partial data arrived (e.g. EarDetection/DeviceInfo) without any earbud battery.
                    // Wait batteryChaseWaitMs after a single gentle re-subscribe; never disconnect audio.
                    withTimeoutOrNull(batteryChaseWaitMs) {
                        state.first { it.hasAnyEarbudBattery || it.connectionState == AapPodState.ConnectionState.DISCONNECTED }
                    }
                    if (!disconnected.get() && !sessionTaken.get() && socket === sock && !state.value.hasAnyEarbudBattery) {
                        log(TAG, Logging.Priority.WARN) {
                            "Still missing earbud battery after chase on ${device.address.redactedForLogs()} session=$sessionId — signalling NO_BATTERY"
                        }
                        _renewSignals.tryEmit(SessionRenewSignal.NO_BATTERY)
                    }
                }
            }
        } catch (_: CancellationException) {
            // Normal teardown
        } catch (e: Exception) {
            if (!disconnected.get()) {
                log(TAG, Logging.Priority.WARN) { "Post-handshake sequence failed: ${e.message}" }
            }
        }
    }

    /**
     * Separate delayed chase for listening mode (ANC): phone-initiated connections often deliver
     * battery immediately while the mode report arrives 4–6 s later. Re-evaluates model capability
     * if 0x1D DeviceInfo arrives late. Never writes a guessed mode — only resends NotificationEnable once.
     */
    private suspend fun runDelayedModeChase(sock: BluetoothSocket) {
        try {
            // Wait until session is READY and we know the device supports ANC (either initially or via late 0x1D).
            val eligible = state.first { podState ->
                podState.connectionState == AapPodState.ConnectionState.DISCONNECTED ||
                    (podState.connectionState == AapPodState.ConnectionState.READY && effectiveSupportsAncControl())
            }
            if (eligible.connectionState != AapPodState.ConnectionState.READY) return
            if (eligible.setting<AapSetting.AncMode>() != null) return
            if (disconnected.get() || sessionTaken.get() || socket !== sock) return

            val arrivedBeforeChase = withTimeoutOrNull(modeChaseDelayMs) {
                state.first {
                    it.setting<AapSetting.AncMode>() != null ||
                        it.connectionState == AapPodState.ConnectionState.DISCONNECTED
                }
            }
            if (arrivedBeforeChase != null) return
            if (disconnected.get() || sessionTaken.get() || socket !== sock) return
            if (!effectiveSupportsAncControl() || state.value.setting<AapSetting.AncMode>() != null) return

            log(TAG, Logging.Priority.INFO) {
                "Listening mode still missing after ${modeChaseDelayMs}ms on ${device.address.redactedForLogs()} session=$sessionId — resending notifications once"
            }
            engine.markModeResubscribe()
            for (packet in profile.encodeNotificationEnable()) {
                if (disconnected.get() || socket !== sock) return
                writeFrame(sock, packet, "NotificationEnable(mode-chase)")
            }

            val arrivedAfterChase = withTimeoutOrNull(probeWaitMs) {
                state.first {
                    it.setting<AapSetting.AncMode>() != null ||
                        it.connectionState == AapPodState.ConnectionState.DISCONNECTED
                }
            }
            if (arrivedAfterChase == null &&
                !disconnected.get() &&
                socket === sock &&
                state.value.setting<AapSetting.AncMode>() == null
            ) {
                engine.markModeChaseExhausted()
                log(TAG, Logging.Priority.WARN) {
                    "Listening mode chase exhausted for ${device.address.redactedForLogs()} session=$sessionId"
                }
            }
        } catch (_: CancellationException) {
            // Normal teardown
        } catch (e: Exception) {
            if (!disconnected.get()) {
                log(TAG, Logging.Priority.WARN) { "Delayed mode chase failed: ${e.message}" }
            }
        }
    }

    /**
     * Active health probe on an already-READY socket: sends NotificationEnable and waits up to
     * [waitMs] for any new inbound packet. Coalesced via [probeMutex] so concurrent taps share one probe.
     */
    suspend fun probeChannel(waitMs: Long = probeWaitMs): ProbeResult = probeMutex.withLock {
        val sock = socket
        if (disconnected.get() || sock == null || state.value.connectionState != AapPodState.ConnectionState.READY) {
            return@withLock ProbeResult.NOT_CONNECTED
        }
        val beforeCount = engine.inboundPacketCount
        engine.markProbe()
        try {
            for (packet in profile.encodeNotificationEnable()) {
                if (disconnected.get() || socket !== sock) return@withLock ProbeResult.NOT_CONNECTED
                writeFrame(sock, packet, "NotificationEnable(probe)")
            }
        } catch (e: Exception) {
            log(TAG, Logging.Priority.WARN) { "Probe write failed on session=$sessionId: ${e.message}" }
            return@withLock ProbeResult.SILENT
        }

        val response = withTimeoutOrNull(waitMs) {
            state.first {
                it.telemetry.inboundPacketCount > beforeCount ||
                    it.connectionState == AapPodState.ConnectionState.DISCONNECTED
            }
        }
        when {
            disconnected.get() || socket !== sock -> ProbeResult.NOT_CONNECTED
            response != null && response.telemetry.inboundPacketCount > beforeCount -> ProbeResult.ALIVE
            else -> ProbeResult.SILENT
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        closeSession()
    }

    private fun closeSession() {
        if (!disconnected.compareAndSet(false, true)) return
        log(TAG, Logging.Priority.INFO) { "Disconnecting session=$sessionId" }
        handshakeJob?.cancel()
        handshakeJob = null
        modeChaseJob?.cancel()
        modeChaseJob = null
        watchdogJob?.cancel()
        watchdogJob = null
        readerJob?.cancel()
        readerJob = null
        engine.onControlTimeoutChannelProbe = null
        sessionScope = null
        cleanupSocket()
        reassembler.reset()
        if (state.value.connectionState != AapPodState.ConnectionState.DISCONNECTED) engine.reset()
    }

    /**
     * Guarantees the 0x29 EQ unlock packet has been written on the active socket before any
     * Custom EQ (0x63) command is transmitted.
     */
    suspend fun ensureEqUnlockSent() {
        val sock = socket ?: return
        if (disconnected.get()) return
        if (eqUnlockSent.get()) return
        dispatchEqUnlock(sock)
    }

    suspend fun send(command: AapCommand) {
        engine.send(command, ::sendRaw)
    }

    private suspend fun sendRaw(command: AapCommand) {
        if (command is AapCommand.SetCustomEq) {
            ensureEqUnlockSent()
        }
        val bytes = profile.encodeCommand(command)
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                if (disconnected.get()) throw IOException("Session is disconnected")
                val sock = socket ?: throw IOException("Socket is null")
                sock.outputStream.write(bytes)
                sock.outputStream.flush()
                val hex = bytes.joinToString(" ") { "%02X".format(it) }
                log(TAG, Logging.Priority.VERBOSE) { "SEND cmd=$command len=${bytes.size} raw=$hex" }
            }
        }
    }

    private suspend fun writeFrame(sock: BluetoothSocket, bytes: ByteArray, label: String) {
        writeMutex.withLock {
            withContext(Dispatchers.IO) {
                if (disconnected.get() || socket !== sock) throw IOException("Session is disconnected")
                sock.outputStream.write(bytes)
                sock.outputStream.flush()
                val hex = bytes.joinToString(" ") { "%02X".format(it) }
                log(TAG, Logging.Priority.VERBOSE) { "SEND $label len=${bytes.size} raw=$hex" }
            }
        }
    }

    private suspend fun dispatchEqUnlock(sock: BluetoothSocket) {
        val bytes = profile.encodeEqUnlock() ?: return
        try {
            writeFrame(sock, bytes, "EqUnlock")
            eqUnlockSent.set(true)
        } catch (e: Exception) {
            log(TAG, Logging.Priority.WARN) { "EqUnlock send failed: ${e.message}" }
        }
    }

    private suspend fun readLoop(
        sock: BluetoothSocket,
        connectResponseArrived: CompletableDeferred<Int>,
        firstReadOutcome: CompletableDeferred<FirstReadOutcome>,
        anyDataReceived: AtomicBoolean,
        allowRouteRetryOnImmediateEof: Boolean,
    ) = withContext(Dispatchers.IO) {
        val buf = ByteArray(READ_BUFFER_SIZE)
        var sawAnyPacket = false

        try {
            while (isActive) {
                val len = sock.inputStream.read(buf)
                if (len == -1) {
                    log(TAG) { "Stream closed by remote" }
                    if (!sawAnyPacket) {
                        firstReadOutcome.complete(FirstReadOutcome.IMMEDIATE_EOF)
                        if (allowRouteRetryOnImmediateEof) {
                            // Let connect() switch to the next candidate route cleanly.
                            return@withContext
                        }
                        if (diagnostics.failureReason == AapFailureReason.NONE && !wasEverReady) {
                            val updatedAttempts = diagnostics.routeAttempts +
                                AapRouteAttempt(
                                    routeName = diagnostics.lastRouteName ?: "unknown",
                                    secure = true,
                                    outcome = "eof_on_first_read",
                                )
                            updateDiagnostics(
                                error = IOException("Stream closed before handshake response"),
                                attempts = updatedAttempts,
                                lastRouteName = diagnostics.lastRouteName,
                            )
                        }
                    }
                    break
                }

                val chunk = buf.copyOfRange(0, len)
                val frames = reassembler.feed(chunk)
                for (raw in frames) {
                    val packet = AapPacket.parse(raw)
                    if (packet == null) {
                        val hex = raw.joinToString(" ") { "%02X".format(it) }
                        log(TAG, Logging.Priority.INFO) { "Unparseable AAP frame len=${raw.size} raw=$hex" }
                        continue
                    }

                    sawAnyPacket = true

                    when (packet) {
                        is AapPacket.Message -> {
                            firstReadOutcome.complete(FirstReadOutcome.DATA_RECEIVED)
                            if (packet.commandType != AapMessageType.CONTROL.value) {
                                anyDataReceived.set(true)
                            }
                            engine.processMessage(packet)
                        }

                        is AapPacket.ConnectResponse -> {
                            if (packet.service != AAP_SERVICE) {
                                log(TAG) { "Ignoring ConnectResponse for unrelated service=0x${"%04X".format(packet.service)}" }
                                continue
                            }
                            connectResponseArrived.complete(packet.status)
                            if (packet.status != 0) {
                                peerRejected.set(true)
                                firstReadOutcome.complete(FirstReadOutcome.PEER_REJECTED)
                                updateDiagnostics(
                                    error = null,
                                    attempts = diagnostics.routeAttempts,
                                    lastRouteName = diagnostics.lastRouteName,
                                    peerRejected = true,
                                )
                                engine.processConnectResponse(packet)
                                return@withContext
                            }
                            firstReadOutcome.complete(FirstReadOutcome.DATA_RECEIVED)
                            engine.processConnectResponse(packet)
                        }

                        is AapPacket.Disconnect -> {
                            log(TAG, Logging.Priority.INFO) {
                                "Disconnect / SessionTaken received on session=$sessionId: service=0x${"%04X".format(packet.service)} status=0x${"%04X".format(packet.status)}"
                            }
                            if (packet.service == AAP_SERVICE) {
                                sessionTaken.set(true)
                                engine.markSessionTaken()
                                updateDiagnostics(
                                    error = null,
                                    attempts = diagnostics.routeAttempts,
                                    lastRouteName = diagnostics.lastRouteName,
                                    sessionTaken = true,
                                )
                                _renewSignals.tryEmit(SessionRenewSignal.TAKEN)
                                return@withContext
                            }
                        }

                        is AapPacket.DisconnectResponse -> {
                            log(TAG) { "DisconnectResponse received: service=0x${"%04X".format(packet.service)}" }
                        }

                        is AapPacket.Connect -> {
                            log(TAG, Logging.Priority.WARN) {
                                "Unexpected Connect packet from peer: service=0x${"%04X".format(packet.service)}"
                            }
                        }

                        is AapPacket.Unknown -> {
                            val hex = packet.raw.joinToString(" ") { "%02X".format(it) }
                            log(TAG, Logging.Priority.INFO) {
                                "Unknown AAP packet type=0x${"%04X".format(packet.packetType)} len=${packet.raw.size} raw=$hex"
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            if (isActive) {
                log(TAG, Logging.Priority.ERROR) { "Read error: $e" }
                if (!sawAnyPacket) {
                    firstReadOutcome.complete(FirstReadOutcome.IMMEDIATE_EOF)
                }
            }
        } finally {
            // Only retire the session if this reader still owns the active socket.
            if (socket === sock && !(allowRouteRetryOnImmediateEof && !sawAnyPacket)) {
                closeSession()
            }
        }
    }

    private fun updateDiagnostics(
        error: Throwable?,
        attempts: List<AapRouteAttempt>,
        lastRouteName: String?,
        peerRejected: Boolean = false,
        handshakeTimedOut: Boolean = false,
        sessionTaken: Boolean = this.sessionTaken.get(),
        socketConstructors: List<String> = diagnostics.socketConstructors,
    ) {
        val reason = AapFailureClassifier.classify(
            error = error,
            attempts = attempts,
            peerRejected = peerRejected,
            handshakeTimedOut = handshakeTimedOut,
            sessionTaken = sessionTaken,
            xposedBluetoothHookActive = xposedBluetoothHookActive(),
        )
        diagnostics = TransportDiagnostics(
            failureReason = reason,
            lastRouteName = lastRouteName,
            routeAttempts = attempts.toList(),
            socketConstructors = socketConstructors,
            sessionTaken = sessionTaken,
        )
    }

    private fun cleanupSocket() {
        socket?.closeQuietly()
        socket = null
    }

    private suspend fun BluetoothSocket.connectCancellable() {
        val result = CompletableDeferred<Result<Unit>>()
        val cancelled = AtomicBoolean(false)
        val connectThread = Thread(
            {
                val outcome = runCatching { connect() }
                result.complete(outcome)
                if (cancelled.get() && outcome.isSuccess) closeQuietly()
            },
            "AAP-L2CAP-connect-${device.address}",
        ).apply {
            isDaemon = true
            start()
        }

        try {
            withTimeout(connectTimeout) {
                result.await().getOrThrow()
            }
        } catch (e: Exception) {
            cancelled.set(true)
            closeQuietly()
            connectThread.interrupt()
            throw e
        }
    }

    private fun BluetoothSocket.closeQuietly() {
        try {
            close()
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val PSM = 0x1001
        private const val AAP_SERVICE = 0x0004
        private const val READ_BUFFER_SIZE = 8192
        internal val DEFAULT_CONNECT_TIMEOUT = 5.seconds
        internal val DEFAULT_HANDSHAKE_TIMEOUT = 10.seconds
        internal const val DEFAULT_FIRST_READ_PROBE_MS = 350L
        internal const val DEFAULT_CONNECT_RESPONSE_WAIT_MS = 250L
        internal const val DEFAULT_HANDSHAKE_STEP_DELAY_MS = 50L
        internal const val DEFAULT_RESUBSCRIBE_DELAY_MS = 1_500L
        internal const val DEFAULT_POST_READY_EQ_UNLOCK_DELAY_MS = 500L
        internal const val DEFAULT_FIRST_BATTERY_CHECK_MS = 600L
        internal const val DEFAULT_SECOND_CHECK_MS = 1_000L
        internal const val DEFAULT_BATTERY_CHASE_WAIT_MS = 2_000L
        internal const val DEFAULT_MODE_CHASE_DELAY_MS = 6_000L
        internal const val DEFAULT_PROBE_WAIT_MS = 1_500L
        private val TAG = logTag("AAP", "Connection")
    }
}
