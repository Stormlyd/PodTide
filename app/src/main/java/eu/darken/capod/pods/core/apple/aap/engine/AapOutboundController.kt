package eu.darken.capod.pods.core.apple.aap.engine

import eu.darken.capod.common.TimeSource
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting

internal data class VerificationState(
    val command: AapCommand,
    val attempt: Int = 0,
    val requestId: Long = 0L,
    val inboundPacketsAtStart: Long = 0L,
)

internal data class OutboundRuntimeState(
    val pendingCommands: List<AapCommand> = emptyList(),
    val verification: VerificationState? = null,
    val customEqVerification: VerificationState? = null,
    val nextRequestId: Long = 1L,
)

internal data class OutboundDecision(
    val podState: AapPodState,
    val runtimeState: OutboundRuntimeState,
    val commandsToSend: List<AapCommand> = emptyList(),
    val timerActions: List<EngineTimerAction> = emptyList(),
    val logs: List<String> = emptyList(),
    val rejectedCommand: AapCommand? = null,
    val shouldProbeChannel: Boolean = false,
)

internal class AapOutboundController(
    private val timeSource: TimeSource,
    private val supportsAllowOffOption: Boolean = false,
) {

    private val coordinator = AapSettingsCoordinator(timeSource)

    companion object {
        const val VERIFICATION_TIMEOUT_MS = 2000L
    }

    private fun isBothPodsInCase(ear: AapSetting.EarDetection?): Boolean =
        ear != null &&
            ear.primaryPod == AapSetting.EarDetection.PodPlacement.IN_CASE &&
            ear.secondaryPod == AapSetting.EarDetection.PodPlacement.IN_CASE

    private fun expandAllowOffUnlock(
        podState: AapPodState,
        command: AapCommand,
    ): List<AapCommand> {
        if (command is AapCommand.SetAncMode &&
            command.mode == AapSetting.AncMode.Value.OFF &&
            supportsAllowOffOption &&
            podState.setting<AapSetting.AllowOffOption>()?.enabled != true
        ) {
            return listOf(AapCommand.SetAllowOffOption(true), command)
        }
        return listOf(command)
    }

    fun onCommandRequested(
        podState: AapPodState,
        runtimeState: OutboundRuntimeState,
        command: AapCommand,
    ): OutboundDecision {
        // Deduplicate repeated in-flight taps targeting the exact same ANC mode or Custom EQ value.
        if (command is AapCommand.SetAncMode &&
            podState.pendingAncMode == command.mode &&
            runtimeState.verification?.command == command
        ) {
            return OutboundDecision(
                podState = podState,
                runtimeState = runtimeState,
                logs = listOf("Deduplicated in-flight SetAncMode(${command.mode})"),
            )
        }
        if (command is AapCommand.SetCustomEq &&
            podState.pendingCustomEq == command.value &&
            runtimeState.customEqVerification?.command == command
        ) {
            return OutboundDecision(
                podState = podState,
                runtimeState = runtimeState,
                logs = listOf("Deduplicated in-flight SetCustomEq(${command.value})"),
            )
        }

        // Custom EQ (0x63) bypasses the silent ear-gating queue (matches LibrePods / podlink / PairFree / MagicPodsCore).
        // Only reject explicitly when both buds are confirmed IN_CASE.
        if (command is AapCommand.SetCustomEq) {
            val earDetection = podState.setting<AapSetting.EarDetection>()
            if (isBothPodsInCase(earDetection)) {
                return OutboundDecision(
                    podState = podState.copy(pendingCustomEq = null),
                    runtimeState = runtimeState,
                    logs = listOf("Both pods are in case, rejecting SetCustomEq"),
                    rejectedCommand = command,
                )
            }
        }

        // Metadata, charge-cap, sensor streaming, and Custom EQ commands bypass ear-gating.
        if (command !is AapCommand.SetDeviceName &&
            command !is AapCommand.SetDynamicEndOfCharge &&
            command !is AapCommand.SetHeadTracking &&
            command !is AapCommand.RequestSensorDescriptors &&
            command !is AapCommand.ConnectRemoteHidHost &&
            command !is AapCommand.SetRemoteHidHeadTracking &&
            command !is AapCommand.SetHeartRateTracking &&
            command !is AapCommand.SetCustomEq
        ) {
            val earDetection = podState.setting<AapSetting.EarDetection>()
            if (earDetection != null && !earDetection.isEitherPodInEar) {
                val result = coordinator.enqueue(runtimeState.pendingCommands, command, podState)
                return OutboundDecision(
                    podState = applyPendingSnapshot(
                        result.optimisticState ?: podState,
                        result.snapshot,
                        if (command is AapCommand.SetAncMode) command.mode else result.snapshot.pendingAncMode,
                    ),
                    runtimeState = runtimeState.copy(pendingCommands = result.pendingCommands),
                    logs = listOf("No pod in ear, queuing: ${command::class.simpleName}"),
                )
            }
        }

        var updatedPodState = podState
        var updatedRuntimeState = runtimeState
        val requestId = updatedRuntimeState.nextRequestId
        updatedRuntimeState = updatedRuntimeState.copy(nextRequestId = requestId + 1)

        if (command is AapCommand.SetAncMode || command is AapCommand.SetCustomEq) {
            val result = coordinator.removeFromQueue(runtimeState.pendingCommands, command::class)
            updatedPodState = applyPendingSnapshot(
                updatedPodState,
                result.snapshot,
                if (command is AapCommand.SetAncMode) command.mode else updatedPodState.pendingAncMode,
            )
            if (command is AapCommand.SetAncMode) {
                updatedPodState = updatedPodState.copy(
                    ancRequestRevision = updatedPodState.ancRequestRevision + 1,
                    lastAncOutcome = null,
                )
            }
            if (command is AapCommand.SetCustomEq) {
                updatedPodState = updatedPodState.copy(pendingCustomEq = command.value, customEqUnconfirmed = null)
            }
            updatedRuntimeState = updatedRuntimeState.copy(pendingCommands = result.pendingCommands)
        }

        coordinator.optimisticUpdate(updatedPodState, command)?.let { updatedPodState = it }

        val commandsToSend = expandAllowOffUnlock(updatedPodState, command)
        val verificationCheck = coordinator.verificationFor(command)
        val packetsNow = podState.telemetry.inboundPacketCount
        return OutboundDecision(
            podState = updatedPodState,
            runtimeState = updatedRuntimeState.copy(
                verification = if (command is AapCommand.SetCustomEq) {
                    updatedRuntimeState.verification
                } else {
                    verificationCheck?.let {
                        VerificationState(
                            command = command,
                            attempt = 0,
                            requestId = requestId,
                            inboundPacketsAtStart = packetsNow,
                        )
                    } ?: updatedRuntimeState.verification
                },
                customEqVerification = if (command is AapCommand.SetCustomEq) {
                    VerificationState(
                        command = command,
                        attempt = 0,
                        requestId = requestId,
                        inboundPacketsAtStart = packetsNow,
                    )
                } else {
                    updatedRuntimeState.customEqVerification
                },
            ),
            commandsToSend = commandsToSend,
            timerActions = if (verificationCheck != null) {
                listOf(
                    EngineTimerAction.Start(
                        if (command is AapCommand.SetCustomEq) EngineTimerKey.CustomEqVerification else EngineTimerKey.Verification,
                        VERIFICATION_TIMEOUT_MS,
                    )
                )
            } else {
                emptyList()
            },
            logs = if (commandsToSend.size > 1) {
                listOf("Prepending SetAllowOffOption(true) before SetAncMode(OFF)")
            } else {
                emptyList()
            },
        )
    }

    fun onEarDetectionInEar(
        podState: AapPodState,
        runtimeState: OutboundRuntimeState,
    ): OutboundDecision {
        val result = coordinator.flush(runtimeState.pendingCommands)
        if (result.commands.isEmpty()) return OutboundDecision(podState, runtimeState.copy(pendingCommands = result.pendingCommands))

        val ancCommand = result.commands.firstOrNull { it is AapCommand.SetAncMode } as? AapCommand.SetAncMode
        val updatedPodState = applyPendingSnapshot(
            podState,
            result.snapshot,
            ancCommand?.mode ?: podState.pendingAncMode,
        )
        val eqCommand = result.commands.filterIsInstance<AapCommand.SetCustomEq>().lastOrNull()
        val toVerify = result.commands.firstOrNull { it is AapCommand.SetAncMode }
            ?: result.commands.lastOrNull { it !is AapCommand.SetCustomEq }
        val verificationCheck = toVerify?.let { coordinator.verificationFor(it) }
        val expandedCommands = result.commands.flatMap { expandAllowOffUnlock(updatedPodState, it) }

        return OutboundDecision(
            podState = updatedPodState.copy(
                pendingCustomEq = eqCommand?.value ?: updatedPodState.pendingCustomEq,
                customEqUnconfirmed = if (eqCommand != null) null else updatedPodState.customEqUnconfirmed,
            ),
            runtimeState = runtimeState.copy(
                pendingCommands = result.pendingCommands,
                verification = if (verificationCheck != null) {
                    VerificationState(command = checkNotNull(toVerify), attempt = 0)
                } else {
                    runtimeState.verification
                },
                customEqVerification = eqCommand?.let { VerificationState(it) } ?: runtimeState.customEqVerification,
            ),
            commandsToSend = expandedCommands,
            timerActions = buildList {
                if (verificationCheck != null) add(EngineTimerAction.Start(EngineTimerKey.Verification, VERIFICATION_TIMEOUT_MS))
                if (eqCommand != null) add(EngineTimerAction.Start(EngineTimerKey.CustomEqVerification, VERIFICATION_TIMEOUT_MS))
            },
            logs = listOf("Pod in ear, flushing ${result.commands.size} queued commands"),
        )
    }

    fun onStateObserved(
        podState: AapPodState,
        runtimeState: OutboundRuntimeState,
        observedKey: kotlin.reflect.KClass<out AapSetting>,
    ): OutboundDecision {
        if (observedKey == AapSetting.CustomEq::class) {
            val reportedEq = podState.setting<AapSetting.CustomEq>() ?: return OutboundDecision(podState, runtimeState)
            val eqVerification = runtimeState.customEqVerification
            if (eqVerification == null) {
                val lateTarget = podState.customEqUnconfirmed ?: return OutboundDecision(podState, runtimeState)
                if (!reportedEq.matchesExact(lateTarget)) {
                    return OutboundDecision(podState, runtimeState)
                }
                return OutboundDecision(
                    podState = podState.copy(
                        customEqUnconfirmed = null,
                        customEqConfirmationRevision = podState.customEqConfirmationRevision + 1,
                    ),
                    runtimeState = runtimeState,
                )
            }
            val eqTarget = (eqVerification.command as? AapCommand.SetCustomEq)?.value
                ?: return OutboundDecision(podState, runtimeState)
            if (!reportedEq.matchesExact(eqTarget)) return OutboundDecision(podState, runtimeState)
            return OutboundDecision(
                podState = clearPendingForCommand(podState, eqVerification.command).copy(
                    customEqConfirmationRevision = podState.customEqConfirmationRevision + 1,
                    customEqUnconfirmed = null,
                ),
                runtimeState = runtimeState.copy(customEqVerification = null),
                timerActions = listOf(EngineTimerAction.Cancel(EngineTimerKey.CustomEqVerification)),
            )
        }
        val verification = runtimeState.verification ?: return OutboundDecision(podState, runtimeState)
        if (verification.command !is AapCommand.SetAncMode) return OutboundDecision(podState, runtimeState)
        if (observedKey != AapSetting.AncMode::class) return OutboundDecision(podState, runtimeState)
        val check = coordinator.verificationFor(verification.command)
            ?: return OutboundDecision(podState, runtimeState)
        if (!check(podState)) return OutboundDecision(podState, runtimeState)
        return OutboundDecision(
            podState = clearPendingForCommand(podState, verification.command).copy(
                lastAncOutcome = AapPodState.ControlOutcome.CONFIRMED,
                lastAncOutcomeAt = timeSource.now(),
            ),
            runtimeState = runtimeState.copy(verification = null),
            timerActions = listOf(EngineTimerAction.Cancel(EngineTimerKey.Verification)),
        )
    }

    fun onVerificationTimerFired(
        podState: AapPodState,
        runtimeState: OutboundRuntimeState,
    ): OutboundDecision {
        val verification = runtimeState.verification ?: return OutboundDecision(podState, runtimeState)
        val check = coordinator.verificationFor(verification.command)
            ?: return OutboundDecision(
                podState = podState,
                runtimeState = runtimeState.copy(verification = null),
            )

        if (check(podState)) {
            return OutboundDecision(
                podState = clearPendingForCommand(podState, verification.command).let { s ->
                    if (verification.command is AapCommand.SetAncMode) {
                        s.copy(
                            lastAncOutcome = AapPodState.ControlOutcome.CONFIRMED,
                            lastAncOutcomeAt = timeSource.now(),
                        )
                    } else {
                        s
                    }
                },
                runtimeState = runtimeState.copy(verification = null),
            )
        }

        val ear = podState.setting<AapSetting.EarDetection>()
        if (ear != null && !ear.isEitherPodInEar) {
            return OutboundDecision(
                podState = clearPendingForCommand(podState, verification.command),
                runtimeState = runtimeState.copy(verification = null),
                logs = listOf("Verification aborted for ${verification.command::class.simpleName}: no pod in ear"),
            )
        }

        if (verification.attempt == 0) {
            return OutboundDecision(
                podState = podState,
                runtimeState = runtimeState.copy(verification = verification.copy(attempt = 1)),
                commandsToSend = listOf(verification.command),
                timerActions = listOf(EngineTimerAction.Start(EngineTimerKey.Verification, VERIFICATION_TIMEOUT_MS)),
                logs = listOf("Divergence detected for ${verification.command::class.simpleName}, re-sending"),
            )
        }

        val channelSilent = podState.telemetry.inboundPacketCount <= verification.inboundPacketsAtStart
        val outcome = when {
            verification.command !is AapCommand.SetAncMode -> null
            channelSilent -> AapPodState.ControlOutcome.CHANNEL_UNRESPONSIVE
            verification.command.mode == AapSetting.AncMode.Value.OFF -> AapPodState.ControlOutcome.REJECTED
            else -> AapPodState.ControlOutcome.UNCONFIRMED
        }
        val cleared = clearPendingForCommand(podState, verification.command).let { s ->
            if (outcome != null) {
                s.copy(lastAncOutcome = outcome, lastAncOutcomeAt = timeSource.now())
            } else {
                s
            }
        }
        return OutboundDecision(
            podState = cleared,
            runtimeState = runtimeState.copy(verification = null),
            logs = listOf("Verification finished without match for ${verification.command::class.simpleName} (outcome=${outcome ?: "REJECTED"}, silent=$channelSilent)"),
            rejectedCommand = verification.command,
            shouldProbeChannel = verification.command is AapCommand.SetAncMode && channelSilent,
        )
    }

    fun onCustomEqVerificationTimerFired(
        podState: AapPodState,
        runtimeState: OutboundRuntimeState,
    ): OutboundDecision {
        val verification = runtimeState.customEqVerification ?: return OutboundDecision(podState, runtimeState)
        val eqCommand = verification.command as AapCommand.SetCustomEq

        // Only abort if both buds are explicitly placed back in the case.
        if (isBothPodsInCase(podState.setting<AapSetting.EarDetection>())) {
            return OutboundDecision(
                podState = clearPendingForCommand(podState, eqCommand),
                runtimeState = runtimeState.copy(customEqVerification = null),
                logs = listOf("Custom EQ verification aborted: both pods in case"),
                rejectedCommand = eqCommand,
            )
        }

        if (verification.attempt == 0) {
            return OutboundDecision(
                podState = podState,
                runtimeState = runtimeState.copy(customEqVerification = verification.copy(attempt = 1)),
                commandsToSend = listOf(eqCommand),
                timerActions = listOf(EngineTimerAction.Start(EngineTimerKey.CustomEqVerification, VERIFICATION_TIMEOUT_MS)),
                logs = listOf("Custom EQ unconfirmed after initial send, re-sending once"),
            )
        }

        // Some firmware accepts 0x63 writes without immediately pushing an echo back.
        // Surface as sent/unconfirmed (customEqUnconfirmed) rather than raising a false rejection error.
        return OutboundDecision(
            podState = clearPendingForCommand(podState, eqCommand)
                .copy(customEqUnconfirmed = eqCommand.value),
            runtimeState = runtimeState.copy(customEqVerification = null),
            logs = listOf("Custom EQ sent without immediate device echo; keeping unconfirmed target"),
            rejectedCommand = null,
        )
    }

    private fun clearPendingForCommand(
        podState: AapPodState,
        command: AapCommand,
    ): AapPodState = when {
        command is AapCommand.SetAncMode && podState.pendingAncMode == command.mode -> podState.copy(pendingAncMode = null)
        command is AapCommand.SetCustomEq && podState.pendingCustomEq == command.value -> podState.copy(pendingCustomEq = null)
        else -> podState
    }

    private fun applyPendingSnapshot(
        podState: AapPodState,
        snapshot: AapSettingsCoordinator.PendingSnapshot,
        ancPendingMode: AapSetting.AncMode.Value?,
    ): AapPodState = podState.copy(
        pendingAncMode = ancPendingMode,
        pendingSettingsCount = snapshot.count,
    )
}
