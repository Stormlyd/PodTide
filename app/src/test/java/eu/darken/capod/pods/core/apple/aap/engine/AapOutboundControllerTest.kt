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
}
