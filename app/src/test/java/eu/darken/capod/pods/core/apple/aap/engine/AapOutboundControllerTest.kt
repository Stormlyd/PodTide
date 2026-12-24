package eu.darken.capod.pods.core.apple.aap.engine

import eu.darken.capod.common.TimeSource
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import java.time.Instant

class AapOutboundControllerTest : BaseTest() {

    private val clock = mockk<TimeSource> {
        every { now() } returns Instant.ofEpochMilli(1000)
        every { currentTimeMillis() } returns 1000L
    }

    private fun stateInEar(allowOffEnabled: Boolean? = null): AapPodState {
        var s = AapPodState(connectionState = AapPodState.ConnectionState.READY)
            .withSetting(
                AapSetting.EarDetection::class,
                AapSetting.EarDetection(
                    AapSetting.EarDetection.PodPlacement.IN_EAR,
                    AapSetting.EarDetection.PodPlacement.IN_EAR,
                ),
            )
            .withSetting(
                AapSetting.AncMode::class,
                AapSetting.AncMode(
                    current = AapSetting.AncMode.Value.ON,
                    supported = AapSetting.AncMode.Value.entries,
                ),
            )
        if (allowOffEnabled != null) {
            s = s.withSetting(AapSetting.AllowOffOption::class, AapSetting.AllowOffOption(enabled = allowOffEnabled))
        }
        return s
    }

    @Test
    fun `SetAncMode OFF automatically prepends SetAllowOffOption true when Allow Off is not enabled`() {
        val controller = AapOutboundController(clock, supportsAllowOffOption = true)

        val resultFromDisabled = controller.onCommandRequested(
            podState = stateInEar(allowOffEnabled = false),
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
        resultFromDisabled.commandsToSend shouldContainExactly listOf(
            AapCommand.SetAllowOffOption(true),
            AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )

        val resultFromUnknown = controller.onCommandRequested(
            podState = stateInEar(allowOffEnabled = null),
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
        resultFromUnknown.commandsToSend shouldContainExactly listOf(
            AapCommand.SetAllowOffOption(true),
            AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
    }

    @Test
    fun `SetAncMode OFF does not prepend SetAllowOffOption when already enabled or unsupported`() {
        val supportedController = AapOutboundController(clock, supportsAllowOffOption = true)
        val alreadyEnabled = supportedController.onCommandRequested(
            podState = stateInEar(allowOffEnabled = true),
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
        alreadyEnabled.commandsToSend shouldContainExactly listOf(
            AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )

        val unsupportedController = AapOutboundController(clock, supportsAllowOffOption = false)
        val unsupported = unsupportedController.onCommandRequested(
            podState = stateInEar(allowOffEnabled = false),
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
        unsupported.commandsToSend shouldContainExactly listOf(
            AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
    }

    @Test
    fun `queued SetAncMode OFF flushes with SetAllowOffOption true once pods enter ear`() {
        val controller = AapOutboundController(clock, supportsAllowOffOption = true)
        val outOfEar = AapPodState(connectionState = AapPodState.ConnectionState.READY)
            .withSetting(
                AapSetting.EarDetection::class,
                AapSetting.EarDetection(
                    AapSetting.EarDetection.PodPlacement.NOT_IN_EAR,
                    AapSetting.EarDetection.PodPlacement.NOT_IN_EAR,
                ),
            )
            .withSetting(AapSetting.AllowOffOption::class, AapSetting.AllowOffOption(enabled = false))

        val queued = controller.onCommandRequested(
            podState = outOfEar,
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
        queued.commandsToSend shouldBe emptyList()

        val inEar = queued.podState.withSetting(
            AapSetting.EarDetection::class,
            AapSetting.EarDetection(
                AapSetting.EarDetection.PodPlacement.IN_EAR,
                AapSetting.EarDetection.PodPlacement.NOT_IN_EAR,
            ),
        )
        val flushed = controller.onEarDetectionInEar(inEar, queued.runtimeState)
        flushed.commandsToSend shouldContainExactly listOf(
            AapCommand.SetAllowOffOption(true),
            AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF),
        )
    }

    @Test
    fun `duplicate in-flight SetAncMode tap is deduplicated and newer target supersedes older`() {
        val controller = AapOutboundController(clock, supportsAllowOffOption = true)
        val initial = stateInEar(allowOffEnabled = true)

        val first = controller.onCommandRequested(
            podState = initial,
            runtimeState = OutboundRuntimeState(),
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY),
        )
        first.commandsToSend shouldContainExactly listOf(AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY))
        first.podState.pendingAncMode shouldBe AapSetting.AncMode.Value.TRANSPARENCY

        // Duplicate tap for same in-flight target must not resend.
        val dup = controller.onCommandRequested(
            podState = first.podState,
            runtimeState = first.runtimeState,
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY),
        )
        dup.commandsToSend shouldBe emptyList()
        dup.podState.pendingAncMode shouldBe AapSetting.AncMode.Value.TRANSPARENCY

        // Rapid switch to ADAPTIVE keeps latest target and ignores an older TRANSPARENCY echo.
        val second = controller.onCommandRequested(
            podState = dup.podState,
            runtimeState = dup.runtimeState,
            command = AapCommand.SetAncMode(AapSetting.AncMode.Value.ADAPTIVE),
        )
        second.podState.pendingAncMode shouldBe AapSetting.AncMode.Value.ADAPTIVE

        val lateOldReport = second.podState.withSetting(
            AapSetting.AncMode::class,
            AapSetting.AncMode(AapSetting.AncMode.Value.TRANSPARENCY, AapSetting.AncMode.Value.entries),
        )
        val afterOldReport = controller.onStateObserved(lateOldReport, second.runtimeState, AapSetting.AncMode::class)
        afterOldReport.podState.pendingAncMode shouldBe AapSetting.AncMode.Value.ADAPTIVE

        // Matching ADAPTIVE echo confirms and records CONFIRMED outcome.
        val matchingReport = afterOldReport.podState.withSetting(
            AapSetting.AncMode::class,
            AapSetting.AncMode(AapSetting.AncMode.Value.ADAPTIVE, AapSetting.AncMode.Value.entries),
        )
        val confirmed = controller.onStateObserved(matchingReport, afterOldReport.runtimeState, AapSetting.AncMode::class)
        confirmed.podState.pendingAncMode shouldBe null
        confirmed.podState.lastAncOutcome shouldBe AapPodState.ControlOutcome.CONFIRMED
    }

    @Test
    fun `ANC timeout distinguishes CHANNEL_UNRESPONSIVE vs REJECTED vs UNCONFIRMED`() {
        val controller = AapOutboundController(clock, supportsAllowOffOption = true)
        val base = stateInEar(allowOffEnabled = true).copy(
            telemetry = AapPodState.SessionTelemetry(inboundPacketCount = 5L),
        )

        // 1. Zero new packets -> CHANNEL_UNRESPONSIVE + shouldProbeChannel = true
        val req1 = controller.onCommandRequested(base, OutboundRuntimeState(), AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY))
        val retry1 = controller.onVerificationTimerFired(req1.podState, req1.runtimeState)
        val fail1 = controller.onVerificationTimerFired(retry1.podState, retry1.runtimeState)
        fail1.podState.lastAncOutcome shouldBe AapPodState.ControlOutcome.CHANNEL_UNRESPONSIVE
        fail1.shouldProbeChannel shouldBe true

        // 2. Packets arrived during wait, non-OFF mode -> UNCONFIRMED, no channel probe
        val req2 = controller.onCommandRequested(base, OutboundRuntimeState(), AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY))
        val withTraffic = req2.podState.copy(telemetry = req2.podState.telemetry.copy(inboundPacketCount = 8L))
        val retry2 = controller.onVerificationTimerFired(withTraffic, req2.runtimeState)
        val fail2 = controller.onVerificationTimerFired(retry2.podState, retry2.runtimeState)
        fail2.podState.lastAncOutcome shouldBe AapPodState.ControlOutcome.UNCONFIRMED
        fail2.shouldProbeChannel shouldBe false

        // 3. Packets arrived during wait, OFF mode -> REJECTED
        val req3 = controller.onCommandRequested(base, OutboundRuntimeState(), AapCommand.SetAncMode(AapSetting.AncMode.Value.OFF))
        val withTraffic3 = req3.podState.copy(telemetry = req3.podState.telemetry.copy(inboundPacketCount = 8L))
        val retry3 = controller.onVerificationTimerFired(withTraffic3, req3.runtimeState)
        val fail3 = controller.onVerificationTimerFired(retry3.podState, retry3.runtimeState)
        fail3.podState.lastAncOutcome shouldBe AapPodState.ControlOutcome.REJECTED
        fail3.shouldProbeChannel shouldBe false
    }
}
