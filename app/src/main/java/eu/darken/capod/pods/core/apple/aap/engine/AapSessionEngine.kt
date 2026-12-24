package eu.darken.capod.pods.core.apple.aap.engine

import eu.darken.capod.common.TimeSource
import eu.darken.capod.common.debug.logging.Logging.Priority.ERROR
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceProfile
import eu.darken.capod.pods.core.apple.aap.protocol.AapMessage
import eu.darken.capod.pods.core.apple.aap.protocol.AapMessageType
import eu.darken.capod.pods.core.apple.aap.protocol.AapPacket
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.aap.protocol.BuddySensorCodec
import eu.darken.capod.pods.core.apple.aap.protocol.HeadMotionCodec
import eu.darken.capod.reaction.core.headgesture.HeadMotion
import eu.darken.capod.reaction.core.headgesture.HeadTrackingSample
import eu.darken.capod.reaction.core.heartrate.HeartRateReport
import eu.darken.capod.pods.core.apple.aap.protocol.AapSleepEvent
import eu.darken.capod.pods.core.apple.aap.protocol.ConversationAwarenessEvent
import eu.darken.capod.pods.core.apple.aap.protocol.KeyExchangeResult
import eu.darken.capod.pods.core.apple.aap.protocol.StemPressEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.reflect.KClass

/**
 * Owns all AAP session state and decision-making. [AapConnection] is a thin socket wrapper
 * that delegates to this engine for send-path logic and incoming message processing.
 */
internal class AapSessionEngine(
    profile: AapDeviceProfile,
    private val timeSource: TimeSource,
) {

    private val _state = MutableStateFlow(AapPodState())
    val state: StateFlow<AapPodState> = _state.asStateFlow()

    private val _keysReceived = MutableSharedFlow<KeyExchangeResult>(extraBufferCapacity = 1)
    val keysReceived: SharedFlow<KeyExchangeResult> = _keysReceived.asSharedFlow()

    private val _stemPressEvents =
        MutableSharedFlow<StemPressEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val stemPressEvents: SharedFlow<StemPressEvent> = _stemPressEvents.asSharedFlow()
    private val _headMotion = MutableSharedFlow<HeadMotion>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val headMotion: SharedFlow<HeadMotion> = _headMotion.asSharedFlow()
    private val _headSamples = MutableSharedFlow<HeadTrackingSample>(extraBufferCapacity = 32, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val headSamples: SharedFlow<HeadTrackingSample> = _headSamples.asSharedFlow()
    private val _heartRate = MutableSharedFlow<HeartRateReport>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val heartRate: SharedFlow<HeartRateReport> = _heartRate.asSharedFlow()

    private val _sleepEvents =
        MutableSharedFlow<AapSleepEvent>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val sleepEvents: SharedFlow<AapSleepEvent> = _sleepEvents.asSharedFlow()

    private val _conversationalAwarenessEvents =
        MutableSharedFlow<ConversationAwarenessEvent>(extraBufferCapacity = 8, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val conversationalAwarenessEvents: SharedFlow<ConversationAwarenessEvent> =
        _conversationalAwarenessEvents.asSharedFlow()

    private val _offRejected =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val offRejected: SharedFlow<Unit> = _offRejected.asSharedFlow()

    /**
     * Fires whenever a write command fails verification after the coordinator's single retry —
     * i.e. the device neither echoed the expected state nor retried into a matching one.
     * Separate from [offRejected] which is specialised for the ANC-OFF UX path. Consumers filter
     * by the command type they care about (e.g. the charge-cap toggle shows a snackbar).
     */
    private val _settingRejected =
        MutableSharedFlow<AapCommand>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val settingRejected: SharedFlow<AapCommand> = _settingRejected.asSharedFlow()

    private val hidTracker = HidTracker { msg -> log(TAG) { msg } }
    private val inboundInterpreter = AapInboundInterpreter(profile)
    private val ancController = AapAncController()
    private val outboundController = AapOutboundController(
        timeSource = timeSource,
        supportsAllowOffOption = runCatching { profile.supportsAllowOffOption }.getOrDefault(false),
    )

    private val sendMutex = Mutex()
    private val timerJobs = mutableMapOf<EngineTimerKey, Job>()

    private var scope: CoroutineScope? = null
    private var activeSendRaw: (suspend (AapCommand) -> Unit)? = null
    private var runtimeState = EngineRuntimeState()

    /** Optional hook invoked when an ANC command times out on a completely silent channel. */
    var onControlTimeoutChannelProbe: (() -> Unit)? = null

    val sessionId: Long get() = _state.value.telemetry.sessionId
    val inboundPacketCount: Long get() = _state.value.telemetry.inboundPacketCount

    /**
     * True once this session has reached [AapPodState.ConnectionState.READY] at least once.
     * Deliberately NOT cleared by [reset] — consumers read it at disconnect time to tell a
     * working session that dropped apart from one that never completed the handshake (drives
     * the reconnect backoff). Cleared only when a fresh session starts.
     */
    private var _wasEverReady: Boolean = false
    val wasEverReady: Boolean get() = _wasEverReady

    fun start(scope: CoroutineScope) {
        dispatch(AapEngineEvent.SessionStarted(scope))
    }

    fun onHandshakeSent() {
        dispatch(AapEngineEvent.HandshakeSent)
    }

    fun reset() {
        dispatch(AapEngineEvent.ResetRequested)
    }

    fun markBatteryResubscribe() {
        val t = _state.value.telemetry
        _state.value = _state.value.copy(telemetry = t.copy(batteryResubscribeCount = t.batteryResubscribeCount + 1))
    }

    fun markModeResubscribe() {
        val t = _state.value.telemetry
        _state.value = _state.value.copy(telemetry = t.copy(modeResubscribeCount = t.modeResubscribeCount + 1))
    }

    fun markModeChaseExhausted() {
        val t = _state.value.telemetry
        if (!t.modeChaseExhausted) {
            _state.value = _state.value.copy(telemetry = t.copy(modeChaseExhausted = true))
        }
    }

    fun markProbe() {
        val t = _state.value.telemetry
        _state.value = _state.value.copy(telemetry = t.copy(probeCount = t.probeCount + 1))
    }

    fun markSessionTaken() {
        val t = _state.value.telemetry
        _state.value = _state.value.copy(telemetry = t.copy(sessionTaken = true))
    }

    suspend fun send(command: AapCommand, sendRaw: suspend (AapCommand) -> Unit) {
        scope ?: throw IllegalStateException("Cannot send command without an active session scope")
        sendMutex.withLock {
            activeSendRaw = sendRaw
            val decision = outboundController.onCommandRequested(_state.value, runtimeState.outbound, command)
            applyOutboundDecisionInline(decision)
        }
    }

    fun processMessage(message: AapMessage) {
        dispatch(AapEngineEvent.MessageReceived(message))
    }

    /**
     * Handle a Connect Response (packet type 0x0001) from the peer. Stores
     * the 64-bit features bitmask in [AapPodState.negotiatedFeatures] for
     * future correlation work, but does NOT drive state transitions itself —
     * the first subsequent Message packet triggers HANDSHAKING → READY via
     * the existing logic.
     *
     * On non-zero status we log an error and skip the features update; the
     * engine stays in HANDSHAKING (no probes should fire until the session
     * succeeds).
     */
    fun processConnectResponse(packet: AapPacket.ConnectResponse) {
        dispatch(AapEngineEvent.ConnectResponseReceived(packet))
    }

    private fun dispatch(event: AapEngineEvent) {
        when (event) {
            is AapEngineEvent.SessionStarted -> {
                scope = event.scope
                _wasEverReady = false
                runtimeState = EngineRuntimeState()
                val newSessionId = NEXT_SESSION_ID.incrementAndGet()
                _state.value = AapPodState(
                    connectionState = AapPodState.ConnectionState.CONNECTING,
                    telemetry = AapPodState.SessionTelemetry(
                        sessionId = newSessionId,
                        connectedAt = timeSource.now(),
                    ),
                )
            }

            AapEngineEvent.HandshakeSent -> {
                runtimeState = runtimeState.copy(handshakeResponseReceived = false)
                _state.value = _state.value.copy(connectionState = AapPodState.ConnectionState.HANDSHAKING)
            }

            AapEngineEvent.ResetRequested -> {
                cancelAllTimers()
                hidTracker.flush()
                hidTracker.reset()
                scope = null
                activeSendRaw = null
                runtimeState = EngineRuntimeState()
                _state.value = AapPodState(connectionState = AapPodState.ConnectionState.DISCONNECTED)
            }

            is AapEngineEvent.MessageReceived -> handleMessageReceived(event.message)
            is AapEngineEvent.ConnectResponseReceived -> handleConnectResponse(event.packet)
            is AapEngineEvent.InboundUpdateDecoded -> handleInboundUpdate(event.update)
            is AapEngineEvent.TimerFired -> handleTimerFired(event.key)
        }
    }

    private fun handleConnectResponse(packet: AapPacket.ConnectResponse) {
        if (packet.status != 0) {
            log(TAG, ERROR) {
                "ConnectResponse rejected (status=0x${"%04X".format(packet.status)}) — tearing down: " +
                        "major=${packet.major} minor=${packet.minor} " +
                        "features=0x${"%016X".format(packet.features.toLong())}"
            }
            // Hard protocol rejection: don't wait out the handshake watchdog — disconnect now so
            // the reconnect path can recover (or back off). Nested dispatch mirrors the existing
            // inbound-update re-dispatch pattern.
            dispatch(AapEngineEvent.ResetRequested)
            return
        }

        log(TAG, INFO) {
            "ConnectResponse OK: session=${_state.value.telemetry.sessionId} major=${packet.major} minor=${packet.minor} " +
                    "features=0x${"%016X".format(packet.features.toLong())}"
        }
        val now = timeSource.now()
        val prevTelemetry = _state.value.telemetry
        _state.value = _state.value.copy(
            negotiatedFeatures = packet.features,
            connectResponseStatus = packet.status,
            lastMessageAt = now,
            telemetry = prevTelemetry.copy(
                handshakeResponseAt = prevTelemetry.handshakeResponseAt ?: now,
                lastInboundPacketAt = now,
                inboundPacketCount = prevTelemetry.inboundPacketCount + 1,
            ),
        )
    }

    private fun handleMessageReceived(message: AapMessage) {
        val now = timeSource.now()
        val curTelemetry = _state.value.telemetry
        _state.value = _state.value.copy(
            telemetry = curTelemetry.copy(
                lastInboundPacketAt = now,
                inboundPacketCount = curTelemetry.inboundPacketCount + 1,
            ),
        )
        if (message.commandType != AapMessageType.BUDDY_COMMAND.value) {
            val hex = message.raw.joinToString(" ") { "%02X".format(it) }
            log(TAG, VERBOSE) {
                "MSG cmd=0x${"%04X".format(message.commandType)} len=${message.raw.size} raw=$hex"
            }
            hidTracker.flush()
        }

        if (!runtimeState.handshakeResponseReceived &&
            message.commandType != AapMessageType.CONTROL.value &&
            _state.value.connectionState == AapPodState.ConnectionState.HANDSHAKING
        ) {
            runtimeState = runtimeState.copy(handshakeResponseReceived = true)
            _wasEverReady = true
            val t = _state.value.telemetry
            _state.value = _state.value.copy(
                connectionState = AapPodState.ConnectionState.READY,
                telemetry = t.copy(readyAt = t.readyAt ?: now),
            )
            log(TAG) { "Connection READY (session=${t.sessionId})" }
        }

        if (message.commandType == AapMessageType.BUDDY_COMMAND.value) {
            val prevDiscovery = _state.value.sensorDiscovery
            val meta = BuddySensorCodec.observeMetadata(message.raw)
            var nextDiscovery = prevDiscovery.copy(raw0x17Packets = prevDiscovery.raw0x17Packets + 1)
            if (meta != null) {
                val newMotionService = meta.motionServiceId ?: nextDiscovery.motionServiceId
                val newAdvertised = if (meta.advertisedServices.isNotEmpty()) {
                    nextDiscovery.advertisedServices + meta.advertisedServices
                } else {
                    nextDiscovery.advertisedServices
                }
                val newAck = meta.ackServices.lastOrNull() ?: nextDiscovery.lastAckService
                val newRemoteHidId = meta.remoteHidMotionDeviceId ?: nextDiscovery.remoteHidMotionDeviceId
                val newHasRemoteHid = nextDiscovery.hasRemoteHidAnnouncement || meta.isRemoteHidFrame
                if (newMotionService != null && newMotionService != prevDiscovery.motionServiceId) {
                    log(TAG, INFO) {
                        "Discovered RTBuddy devmotion6 service=$newMotionService (advertised=$newAdvertised)"
                    }
                }
                nextDiscovery = nextDiscovery.copy(
                    motionServiceId = newMotionService,
                    advertisedServices = newAdvertised,
                    remoteHidMotionDeviceId = newRemoteHidId,
                    hasRemoteHidAnnouncement = newHasRemoteHid,
                    lastAckService = newAck,
                )
            }

            BuddySensorCodec.decodeHeartRate(message.raw)?.let {
                _heartRate.tryEmit(HeartRateReport(it, timeSource.elapsedRealtime()))
                _state.value = _state.value.copy(
                    sensorDiscovery = nextDiscovery,
                    lastMessageAt = timeSource.now(),
                )
                return
            }
            HeadMotionCodec.decodeSample(
                raw = message.raw,
                receivedAtMs = timeSource.elapsedRealtime(),
                expectedMotionService = nextDiscovery.motionServiceId,
                expectedRemoteHidDeviceId = nextDiscovery.remoteHidMotionDeviceId,
            )?.let {
                _headSamples.tryEmit(it)
                _headMotion.tryEmit(it.motion)
                _state.value = _state.value.copy(
                    sensorDiscovery = nextDiscovery.copy(
                        decodedMotionPackets = nextDiscovery.decodedMotionPackets + 1,
                    ),
                    lastMessageAt = timeSource.now(),
                )
                return
            }
            hidTracker.consume(message.payload)
            _state.value = _state.value.copy(
                sensorDiscovery = nextDiscovery,
                lastMessageAt = timeSource.now(),
            )
            return
        }

        if (message.commandType == AapMessageType.INFORMATION.value) {
            logDeviceInfoDiagnostics(message.payload)
        }

        val update = inboundInterpreter.decode(message)
        if (update != null) {
            dispatch(AapEngineEvent.InboundUpdateDecoded(update))
        } else {
            logUnhandledMessage(message)
        }
    }

    private fun handleInboundUpdate(update: AapInboundUpdate) {
        when (update) {
            is AapInboundUpdate.StemPress -> {
                _stemPressEvents.tryEmit(update.event)
                log(TAG) { "Stem press: ${update.event.pressType} ${update.event.bud}" }
            }

            is AapInboundUpdate.Battery -> {
                val now = timeSource.now()
                val valid = update.batteries
                    .filterValues { it.charging != AapPodState.ChargingState.DISCONNECTED }
                    .mapValues { (_, battery) -> battery.copy(reportedAt = now) }
                val mergedBatteries = _state.value.batteries + valid
                val hasEarbudNow = mergedBatteries[AapPodState.BatteryType.LEFT] != null ||
                    mergedBatteries[AapPodState.BatteryType.RIGHT] != null ||
                    mergedBatteries[AapPodState.BatteryType.SINGLE] != null
                val prevTelemetry = _state.value.telemetry
                val nextTelemetry = if (hasEarbudNow && prevTelemetry.firstEarbudBatteryAt == null) {
                    prevTelemetry.copy(firstEarbudBatteryAt = now)
                } else {
                    prevTelemetry
                }
                _state.value = _state.value.copy(
                    batteries = mergedBatteries,
                    lastMessageAt = now,
                    telemetry = nextTelemetry,
                )
                log(TAG) {
                    "Battery update: ${update.batteries.entries.map { "${it.key}=${(it.value.percent * 100).toInt()}% ${it.value.charging}" }}"
                }
            }

            is AapInboundUpdate.PrivateKeys -> {
                log(TAG) {
                    "Private keys received: IRK=${update.result.irk != null}, ENC=${update.result.encKey != null}"
                }
                _state.value = _state.value.copy(lastMessageAt = timeSource.now())
                _keysReceived.tryEmit(update.result)
            }

            is AapInboundUpdate.DeviceInfo -> {
                _state.value = _state.value.copy(deviceInfo = update.info, lastMessageAt = timeSource.now())
                log(TAG) { "Device info: ${update.info.name} (${update.info.modelNumber})" }
            }

            is AapInboundUpdate.CaseInfo -> {
                _state.value = _state.value.copy(caseInfo = update.info, lastMessageAt = timeSource.now())
                val hex = update.info.rawPayload.joinToString(" ") { "%02X".format(it) }
                log(TAG, INFO) { "Case info: ${update.info.rawPayload.size}B payload=[$hex]" }
            }

            is AapInboundUpdate.SleepEvent -> {
                _state.value = _state.value.copy(lastMessageAt = timeSource.now())
                val hex = update.event.rawPayload.joinToString(" ") { "%02X".format(it) }
                log(TAG, INFO) { "Sleep event: ${update.event.rawPayload.size}B payload=[$hex]" }
                _sleepEvents.tryEmit(update.event)
            }

            is AapInboundUpdate.DynamicEndOfChargeEvent -> {
                _state.value = _state.value.copy(lastMessageAt = timeSource.now())
                val hex = update.event.rawPayload.joinToString(" ") { "%02X".format(it) }
                log(TAG, INFO) { "Dynamic EoC event: ${update.event.rawPayload.size}B payload=[$hex]" }
            }

            is AapInboundUpdate.Setting -> handleSettingUpdate(update.key, update.value)
        }
    }

    private fun handleSettingUpdate(key: KClass<out AapSetting>, value: AapSetting) {
        if (value is AapSetting.AncMode) {
            val now = timeSource.now()
            val prevTelemetry = _state.value.telemetry
            if (prevTelemetry.firstAncModeAt == null || prevTelemetry.modeChaseExhausted) {
                _state.value = _state.value.copy(
                    telemetry = prevTelemetry.copy(
                        firstAncModeAt = prevTelemetry.firstAncModeAt ?: now,
                        modeChaseExhausted = false,
                    ),
                )
            }
            val decision = ancController.onAncSetting(
                podState = _state.value,
                runtimeState = runtimeState.anc,
                key = key,
                value = value,
                isRecentAncSend = isRecentAncSend(),
                now = now,
            )
            applyAncDecision(decision)
            reconcileVerification(key)
            return
        }

        val previous = _state.value.settings[key]
        val clearPrimaryPod = value is AapSetting.EarDetection && run {
            val prev = _state.value.setting<AapSetting.EarDetection>()
            // A symmetric frame (e.g. NOT_IN_EAR/NOT_IN_EAR) mirrors onto itself, so a repeat of it is not a swap.
            prev != null && prev.primaryPod != prev.secondaryPod &&
                prev.primaryPod == value.secondaryPod && prev.secondaryPod == value.primaryPod
        }

        var newState = _state.value.withSetting(key, value).copy(lastMessageAt = timeSource.now())
        if (clearPrimaryPod) {
            newState = newState.copy(settings = newState.settings - AapSetting.PrimaryPod::class)
        }
        _state.value = newState
        log(TAG) {
            "Setting: ${key.simpleName} = $value${if (clearPrimaryPod) " (swap, PrimaryPod cleared)" else ""} [was: $previous]"
        }

        reconcileVerification(key)

        if (value is AapSetting.EarDetection) {
            applyAncDecision(ancController.onEarDetectionUpdated(_state.value, runtimeState.anc))
            if (value.isEitherPodInEar) {
                applyOutboundDecisionAsync(
                    outboundController.onEarDetectionInEar(_state.value, runtimeState.outbound),
                )
            }
        }

        // Re-emit every (well-formed) Conversational Awareness frame as a classified event for the
        // conversation reaction: START / RESUME / HOLD / STOP. The decoder already dropped malformed
        // frames (rawValue stays null only in that case). The raw payload remains logged.
        if (value is AapSetting.ConversationalAwarenessState) {
            value.rawValue?.let { _conversationalAwarenessEvents.tryEmit(ConversationAwarenessEvent.fromStatus(it)) }
        }
    }

    private fun handleTimerFired(key: EngineTimerKey) {
        when (key) {
            EngineTimerKey.AncDebounce -> {
                val decision = ancController.onAncDebounceTimerFired(
                    podState = _state.value,
                    runtimeState = runtimeState.anc,
                    now = timeSource.now(),
                    isRecentAncSend = isRecentAncSend(),
                )
                applyAncDecision(decision)
            }

            EngineTimerKey.AllowOffInference -> {
                applyAncDecision(ancController.onAllowOffInferenceTimerFired(_state.value, runtimeState.anc))
            }

            EngineTimerKey.Verification -> {
                applyOutboundDecisionAsync(
                    outboundController.onVerificationTimerFired(_state.value, runtimeState.outbound),
                )
            }

            EngineTimerKey.CustomEqVerification -> {
                applyOutboundDecisionAsync(
                    outboundController.onCustomEqVerificationTimerFired(_state.value, runtimeState.outbound),
                )
            }
        }
    }

    private fun applyAncDecision(decision: AncDecision) {
        _state.value = decision.podState
        runtimeState = runtimeState.copy(anc = decision.runtimeState)
        decision.logs.forEach { log(TAG) { it } }
        applyTimerActions(decision.timerActions)
    }

    /**
     * Settle an outstanding verification against state we just applied. Confirmations are honoured
     * the moment the device's report lands rather than at the verification deadline, so a reply
     * arriving close to that deadline can't be misread as a divergence.
     */
    private fun reconcileVerification(observedKey: KClass<out AapSetting>) {
        if (runtimeState.outbound.verification == null &&
            runtimeState.outbound.customEqVerification == null &&
            _state.value.customEqUnconfirmed == null
        ) return
        val decision = outboundController.onStateObserved(_state.value, runtimeState.outbound, observedKey)
        if (decision.runtimeState == runtimeState.outbound && decision.podState == _state.value) return
        _state.value = decision.podState
        runtimeState = runtimeState.copy(outbound = decision.runtimeState)
        decision.logs.forEach { log(TAG) { it } }
        applyTimerActions(decision.timerActions)
    }

    /**
     * Apply the non-send side of a decision (state, runtime, logs) and prepare the send context.
     *
     * Returns `null` when there's nothing to send — either the decision carries no commands, or
     * no transport is currently available. In both "nothing to send" paths, the decision's timer
     * actions and rejection handling are applied before returning, so callers only need to worry
     * about the send path itself.
     */
    private fun applyDecisionStateAndPrepareSend(decision: OutboundDecision): OutboundSendContext? {
        val previousState = _state.value
        val previousVerification = runtimeState.outbound.verification
        val previousCustomEqVerification = runtimeState.outbound.customEqVerification

        _state.value = decision.podState
        runtimeState = runtimeState.copy(outbound = decision.runtimeState)
        decision.logs.forEach { log(TAG) { it } }

        if (decision.commandsToSend.isEmpty()) {
            applyTimerActions(decision.timerActions)
            handleRejectedCommand(decision.rejectedCommand)
            if (decision.shouldProbeChannel) onControlTimeoutChannelProbe?.invoke()
            return null
        }

        val sendFn = activeSendRaw
        if (sendFn == null) {
            log(TAG, ERROR) { "No sendRaw available for outbound send" }
            restoreVerification(previousVerification, previousCustomEqVerification)
            return null
        }

        return OutboundSendContext(sendFn, previousState, previousVerification, previousCustomEqVerification, decision)
    }

    private fun restoreVerification(previousVerification: VerificationState?, previousCustomEqVerification: VerificationState?) {
        runtimeState = runtimeState.copy(outbound = runtimeState.outbound.copy(
            verification = previousVerification,
            customEqVerification = previousCustomEqVerification,
        ))
    }

    /**
     * A send that threw never reached the device, so an optimistically stored pending ANC mode has
     * nothing left to confirm it. Clearing it stops the UI from showing a mode we failed to request.
     */
    private fun clearPendingAfterFailedSend(commands: List<AapCommand>) {
        val anc = commands.filterIsInstance<AapCommand.SetAncMode>().lastOrNull()
        val eq = commands.filterIsInstance<AapCommand.SetCustomEq>().lastOrNull()
        _state.value = _state.value.copy(
            pendingAncMode = if (anc != null && _state.value.pendingAncMode == anc.mode) null else _state.value.pendingAncMode,
            pendingCustomEq = if (eq != null && _state.value.pendingCustomEq == eq.value) null else _state.value.pendingCustomEq,
        )
    }

    /** User-initiated send: runs in the caller's coroutine, errors propagate back to the caller. */
    private suspend fun applyOutboundDecisionInline(decision: OutboundDecision) {
        val ctx = applyDecisionStateAndPrepareSend(decision) ?: return
        try {
            sendCommands(ctx.sendFn, ctx.decision.commandsToSend, ctx.previousState)
            applyTimerActions(ctx.decision.timerActions)
            handleRejectedCommand(ctx.decision.rejectedCommand)
        } catch (e: Exception) {
            restoreVerification(ctx.previousVerification, ctx.previousCustomEqVerification)
            clearPendingAfterFailedSend(ctx.decision.commandsToSend)
            markFailedCustomEqSend(ctx.decision.commandsToSend)
            throw e
        }
    }

    /** Engine-initiated send (timer fired, ear-detection flush): launched on the engine's scope. */
    private fun applyOutboundDecisionAsync(decision: OutboundDecision) {
        val ctx = applyDecisionStateAndPrepareSend(decision) ?: return
        val currentScope = scope
        if (currentScope == null) {
            log(TAG, ERROR) { "No scope available for outbound async send" }
            restoreVerification(ctx.previousVerification, ctx.previousCustomEqVerification)
            clearPendingAfterFailedSend(ctx.decision.commandsToSend)
            rejectFailedCustomEqSend(ctx.decision.commandsToSend)
            return
        }
        currentScope.launch {
            try {
                sendCommands(ctx.sendFn, ctx.decision.commandsToSend, ctx.previousState)
                applyTimerActions(ctx.decision.timerActions)
                handleRejectedCommand(ctx.decision.rejectedCommand)
            } catch (_: Exception) {
                restoreVerification(ctx.previousVerification, ctx.previousCustomEqVerification)
                clearPendingAfterFailedSend(ctx.decision.commandsToSend)
                rejectFailedCustomEqSend(ctx.decision.commandsToSend)
            }
        }
    }

    private fun rejectFailedCustomEqSend(commands: List<AapCommand>) {
        val eq = commands.filterIsInstance<AapCommand.SetCustomEq>().lastOrNull() ?: return
        runtimeState = runtimeState.copy(outbound = runtimeState.outbound.copy(customEqVerification = null))
        markFailedCustomEqSend(commands)
        handleRejectedCommand(eq)
    }

    /** A send that never reached the device leaves the request unconfirmed, not "rejected". */
    private fun markFailedCustomEqSend(commands: List<AapCommand>) {
        val eq = commands.filterIsInstance<AapCommand.SetCustomEq>().lastOrNull() ?: return
        _state.value = _state.value.copy(customEqUnconfirmed = eq.value)
    }

    private suspend fun sendCommands(
        sendFn: suspend (AapCommand) -> Unit,
        commands: List<AapCommand>,
        previousState: AapPodState,
    ) {
        commands.forEach { command ->
            try {
                wrappedSend(sendFn, command)
            } catch (e: Exception) {
                if (command is AapCommand.SetDeviceName && previousState.deviceInfo != null) {
                    _state.value = _state.value.copy(deviceInfo = previousState.deviceInfo)
                }
                if (commands.size == 1) {
                    throw e
                }
                log(TAG, ERROR) { "Flush failed at ${command::class.simpleName}: $e" }
                throw e
            }
        }
    }

    private suspend fun wrappedSend(sendFn: suspend (AapCommand) -> Unit, command: AapCommand) {
        sendFn(command)
        val now = timeSource.currentTimeMillis()
        runtimeState = runtimeState.copy(
            lastSentCommand = command,
            lastSentAtMs = now,
            lastAncSentAtMs = if (command is AapCommand.SetAncMode) now else runtimeState.lastAncSentAtMs,
        )
    }

    private fun handleRejectedCommand(command: AapCommand?) {
        if (command == null) return
        if (command is AapCommand.SetAncMode && command.mode == AapSetting.AncMode.Value.OFF) {
            applyAncDecision(ancController.onOffRejected(_state.value, runtimeState.anc))
            _offRejected.tryEmit(Unit)
        }
        _settingRejected.tryEmit(command)
    }

    private fun scheduleTimer(key: EngineTimerKey, delayMs: Long) {
        val currentScope = scope ?: return
        timerJobs.remove(key)?.cancel()
        timerJobs[key] = currentScope.launch {
            delay(delayMs)
            timerJobs.remove(key)
            dispatch(AapEngineEvent.TimerFired(key))
        }
    }

    private fun cancelTimer(key: EngineTimerKey) {
        timerJobs.remove(key)?.cancel()
    }

    private fun cancelAllTimers() {
        timerJobs.values.forEach { it.cancel() }
        timerJobs.clear()
    }

    private fun applyTimerActions(actions: List<EngineTimerAction>) {
        actions.forEach { action ->
            when (action) {
                is EngineTimerAction.Start -> scheduleTimer(action.key, action.delayMs)
                is EngineTimerAction.Cancel -> cancelTimer(action.key)
            }
        }
    }

    private fun isRecentAncSend(): Boolean =
        runtimeState.lastAncSentAtMs > 0L && (timeSource.currentTimeMillis() - runtimeState.lastAncSentAtMs) <= 3000L

    private fun currentSendDebugInfo(): SendDebugInfo {
        val sinceLastSend =
            if (runtimeState.lastSentAtMs == 0L) -1L else timeSource.currentTimeMillis() - runtimeState.lastSentAtMs
        val lastSend = runtimeState.lastSentCommand?.let { it::class.simpleName } ?: "none"
        return SendDebugInfo(sinceLastSend = sinceLastSend, lastSend = lastSend)
    }

    private fun logDeviceInfoDiagnostics(payload: ByteArray) {
        val segments = AapDeviceInfoDiagnostics.describeSegments(payload)
        log(TAG, INFO) {
            "DeviceInfoDump #173: payload=${payload.size} bytes, segments=${segments.size}"
        }
        segments.forEach { seg ->
            // Labels per the Wireshark AAP dissector. The segmenter knows the schema —
            // segments 11 and 12 are fixed 17-byte UUIDs.
            val label = when (seg.index) {
                0 -> "name"
                1 -> "modelNumber"
                2 -> "manufacturer"
                3 -> "serialNumber"
                4 -> "firmwareVersion"
                5 -> "firmwareVersionPending"
                6 -> "hardwareVersion"
                7 -> "eaProtocolName"
                8 -> "leftEarbudSerial"
                9 -> "rightEarbudSerial"
                10 -> "marketingVersion"
                11 -> "leftEarbudUuid (17 bytes fixed)"
                12 -> "rightEarbudUuid (17 bytes fixed)"
                13 -> "leftEarbudFirstPaired"
                14 -> "rightEarbudFirstPaired"
                else -> "unknown"
            }
            val rendered = seg.utf8?.let { "\"$it\"" } ?: "<non-utf8>"
            log(TAG, INFO) {
                "DeviceInfoDump #173: [${seg.index}] off=${seg.offset} len=${seg.length} ($label) $rendered hex=${seg.hex}"
            }
        }
    }

    private fun logUnhandledMessage(message: AapMessage) {
        val payloadHex = message.payload.joinToString(" ") { "%02X".format(it) }
        val sendInfo = currentSendDebugInfo()

        if (message.commandType == AapMessageType.CONTROL.value && message.payload.size >= 2) {
            val settingId = message.payload[0].toInt() and 0xFF
            val value = message.payload[1].toInt() and 0xFF
            val boolHint = value.appleBoolHint()
            val tailHex = if (message.payload.size > 2) {
                message.payload.copyOfRange(2, message.payload.size)
                    .joinToString(" ") { "%02X".format(it) }
            } else {
                ""
            }
            log(TAG, INFO) {
                buildString {
                    append("Unhandled setting id=0x${"%02X".format(settingId)} ")
                    append("value=0x${"%02X".format(value)}")
                    boolHint?.let { append(" appleBool=$it") }
                    append(" payload=${message.payload.size}B")
                    if (tailHex.isNotEmpty()) append(" tail=[$tailHex]")
                    append(" sinceLastSend=${sendInfo.sinceLastSend}ms lastSend=${sendInfo.lastSend}")
                }
            }
            return
        }

        if (message.commandType == AapMessageType.MAC_ADDRESS.value && message.payload.size >= 6) {
            val macRaw = message.payload.formatMac(reverse = false)
            val macReversed = message.payload.formatMac(reverse = true)
            val tailHex = if (message.payload.size > 6) {
                message.payload.copyOfRange(6, message.payload.size).joinToString(" ") { "%02X".format(it) }
            } else {
                ""
            }
            _state.value = _state.value.copy(lastMessageAt = timeSource.now())
            log(TAG, VERBOSE) {
                buildString {
                    append("Known cmd=0x000C (${AapMessageType.MAC_ADDRESS.wiresharkName})")
                    append(" payload=${message.payload.size}B")
                    append(" macRaw=$macRaw macReversed=$macReversed")
                    if (tailHex.isNotEmpty()) append(" tail=[$tailHex]")
                    append(" sinceLastSend=${sendInfo.sinceLastSend}ms lastSend=${sendInfo.lastSend}")
                }
            }
            return
        }

        if (message.commandType in KNOWN_NON_SETTINGS_COMMANDS) {
            _state.value = _state.value.copy(lastMessageAt = timeSource.now())
            val namedType = AapMessageType.byValue(message.commandType)
            val nameLabel = namedType?.let { " (${it.wiresharkName})" } ?: ""
            log(TAG, VERBOSE) {
                "Known cmd=0x${"%04X".format(message.commandType)}$nameLabel payload=${message.payload.size}B [$payloadHex] sinceLastSend=${sendInfo.sinceLastSend}ms lastSend=${sendInfo.lastSend}"
            }
            return
        }

        val namedType = AapMessageType.byValue(message.commandType)
        val nameLabel = namedType?.let { " (${it.wiresharkName})" } ?: " (unknown)"
        log(TAG, INFO) {
            "Unhandled cmd=0x${"%04X".format(message.commandType)}$nameLabel payload=${message.payload.size}B [$payloadHex] sinceLastSend=${sendInfo.sinceLastSend}ms lastSend=${sendInfo.lastSend}"
        }
    }

    companion object {
        private val TAG = logTag("AAP", "Engine")
        private val NEXT_SESSION_ID = java.util.concurrent.atomic.AtomicLong(0L)

        /**
         * Opcodes we see on-wire but don't model as a domain update. Decoded only
         * enough to refresh `lastMessageAt` (freshness feeds the AAP quality boost
         * in PodDevice.computeAapBoost). Add newly-catalogued push-only opcodes here
         * when they appear in captures so logs get a named label AND freshness stays
         * intact.
         */
        private val KNOWN_NON_SETTINGS_COMMANDS: Set<Int> = setOf(
            0x0000,                                             // Connect (shouldn't reach here but historically observed)
            AapMessageType.CAPABILITIES.value,                  // 0x0002
            AapMessageType.DEVICE_LIST.value,                   // 0x000B
            AapMessageType.TRIANGLE_STATUS_REQUEST.value,       // 0x0015
            AapMessageType.MAGNET_LINK.value,                   // 0x0016
            AapMessageType.TIMESTAMP.value,                     // 0x001B
            AapMessageType.UNKNOWN_0X21.value,                  // 0x0021
            AapMessageType.CASE_INFO.value,                     // 0x0023 (handled via decoder later; still refresh)
            AapMessageType.GYRO_INFO.value,                     // 0x0028
            AapMessageType.STREAM_STATE_INFO.value,             // 0x002B
            AapMessageType.GAPA_CHALLENGE.value,                // 0x002C
            AapMessageType.UNKNOWN_0X40.value,                  // 0x0040
            AapMessageType.ADAPTIVE_VOLUME_MESSAGE.value,       // 0x004C
            AapMessageType.SOURCE_FEATURE_CAPABILITIES.value,   // 0x004D
            AapMessageType.FEATURE_PROX_CARD_STATUS_UPDATE.value, // 0x004E
            AapMessageType.UARP_DATA.value,                     // 0x004F
            AapMessageType.UNKNOWN_0X50.value,                  // 0x0050
            AapMessageType.SOURCE_CONTEXT.value,                // 0x0052
            AapMessageType.SET_BAND_EDGES.value,                // 0x0054 RF band gating (push-only; see AapMessageType kdoc)
            AapMessageType.UNKNOWN_0X55.value,                  // 0x0055
            AapMessageType.SLEEP_DETECTION_UPDATE.value,        // 0x0057
            AapMessageType.UNKNOWN_0X58.value,                  // 0x0058
            AapMessageType.DYNAMIC_END_OF_CHARGE.value,         // 0x0059
            AapMessageType.PERSONAL_TRANSLATION.value,          // 0x0060
        )
    }
}

/**
 * Synchronous engine events. User-initiated sends are intentionally not modeled here — they
 * require a suspending transport callback and are handled directly in [AapSessionEngine.send].
 */
internal sealed interface AapEngineEvent {
    data class SessionStarted(val scope: CoroutineScope) : AapEngineEvent
    data object HandshakeSent : AapEngineEvent
    data object ResetRequested : AapEngineEvent
    data class MessageReceived(val message: AapMessage) : AapEngineEvent
    data class ConnectResponseReceived(val packet: AapPacket.ConnectResponse) : AapEngineEvent
    data class InboundUpdateDecoded(val update: AapInboundUpdate) : AapEngineEvent
    data class TimerFired(val key: EngineTimerKey) : AapEngineEvent
}

internal data class EngineRuntimeState(
    val handshakeResponseReceived: Boolean = false,
    val lastSentCommand: AapCommand? = null,
    val lastSentAtMs: Long = 0L,
    val lastAncSentAtMs: Long = 0L,
    val outbound: OutboundRuntimeState = OutboundRuntimeState(),
    val anc: AncRuntimeState = AncRuntimeState(),
)

internal sealed interface EngineTimerKey {
    data object AncDebounce : EngineTimerKey
    data object AllowOffInference : EngineTimerKey
    data object Verification : EngineTimerKey
    data object CustomEqVerification : EngineTimerKey
}

internal sealed interface EngineTimerAction {
    data class Start(val key: EngineTimerKey, val delayMs: Long) : EngineTimerAction
    data class Cancel(val key: EngineTimerKey) : EngineTimerAction
}

private data class OutboundSendContext(
    val sendFn: suspend (AapCommand) -> Unit,
    val previousState: AapPodState,
    val previousVerification: VerificationState?,
    val previousCustomEqVerification: VerificationState?,
    val decision: OutboundDecision,
)

private data class SendDebugInfo(
    val sinceLastSend: Long,
    val lastSend: String,
)

/** Apple wire-format boolean: 0x01 = true, 0x02 = false. */
private fun Int.appleBoolHint(): Boolean? = when (this) {
    0x01 -> true
    0x02 -> false
    else -> null
}

/** Format 6-byte MAC address, optionally reversed. */
private fun ByteArray.formatMac(reverse: Boolean): String {
    val indices = if (reverse) (5 downTo 0) else (0..5)
    return indices.joinToString(":") { "%02X".format(this[it]) }
}
