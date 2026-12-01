package eu.darken.capod.pods.core.apple.aap.engine

import eu.darken.capod.common.TimeSource
import eu.darken.capod.pods.core.apple.aap.protocol.*
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.PodModel
import io.kotest.matchers.shouldBe
import io.kotest.matchers.collections.shouldContain
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.*
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import java.time.Instant

class CustomEqEngineTest : BaseTest() {
    private val clock = mockk<TimeSource> {
        every { now() } returns Instant.ofEpochMilli(1000)
        every { currentTimeMillis() } returns 1000
    }
    private val profile = DefaultAapDeviceProfile(PodModel.AIRPODS_PRO3)
    private val eq = AapSetting.CustomEq(2, 0, 50, 100)
    private fun frame(opcode: Int, vararg payload: Int) = AapMessage.parse(
        byteArrayOf(4, 0, 4, 0, opcode.toByte(), 0) + payload.map { it.toByte() }.toByteArray())!!
    private fun ready(scope: TestScope) = AapSessionEngine(profile, clock).apply {
        start(scope); onHandshakeSent(); processMessage(frame(2))
    }

    @Test
    fun `previous equal readback and unrelated traffic mark EQ unconfirmed without false rejection`() = runTest {
        val engine = ready(this)
        engine.processMessage(AapMessage.parse(profile.encodeCommand(AapCommand.SetCustomEq(eq)))!!)
        val rejected = mutableListOf<AapCommand>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.settingRejected.collect { rejected += it } }
        val sent = mutableListOf<AapCommand>()
        engine.send(AapCommand.SetCustomEq(eq)) { sent += it }
        engine.processMessage(frame(9, 0x26, 1))
        advanceTimeBy(4001); runCurrent()
        // Custom EQ does not emit red rejection on silent firmware echo; it records customEqUnconfirmed instead.
        rejected shouldBe emptyList()
        sent.size shouldBe 2
        engine.state.value.customEqUnconfirmed shouldBe eq
        engine.state.value.customEqConfirmationRevision shouldBe 0
        engine.reset()
    }

    @Test
    fun `concurrent ANC rejects missing echo while EQ transitions to unconfirmed`() = runTest {
        val engine = ready(this)
        val rejected = mutableListOf<AapCommand>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.settingRejected.collect { rejected += it } }
        val anc = AapCommand.SetAncMode(AapSetting.AncMode.Value.ON)
        engine.send(anc) { }
        engine.send(AapCommand.SetCustomEq(eq)) { }
        advanceTimeBy(4001); runCurrent()
        rejected shouldContain anc
        rejected.none { it is AapCommand.SetCustomEq } shouldBe true
        engine.state.value.customEqUnconfirmed shouldBe eq
        engine.reset()
    }

    @Test
    fun `only a new matching EQ frame confirms the request`() = runTest {
        val engine = ready(this)
        val sent = mutableListOf<AapCommand>()
        engine.send(AapCommand.SetCustomEq(eq)) { sent += it }
        engine.state.value.pendingCustomEq shouldBe eq
        engine.processMessage(AapMessage.parse(profile.encodeCommand(AapCommand.SetCustomEq(eq.copy(high = 99))))!!)
        engine.state.value.pendingCustomEq shouldBe eq
        engine.state.value.customEqConfirmationRevision shouldBe 0
        engine.processMessage(AapMessage.parse(profile.encodeCommand(AapCommand.SetCustomEq(eq)))!!)
        engine.state.value.pendingCustomEq shouldBe null
        engine.state.value.customEqConfirmationRevision shouldBe 1
        advanceTimeBy(4001); runCurrent()
        sent.size shouldBe 1
        engine.reset()
    }

    @Test
    fun `late matching report after timeout is reported without a live verification slot`() {
        val controller = AapOutboundController(clock)
        val command = AapCommand.SetCustomEq(eq)
        val requested = controller.onCommandRequested(AapPodState(), OutboundRuntimeState(), command)
        val retried = controller.onCustomEqVerificationTimerFired(requested.podState, requested.runtimeState)
        val timedOut = controller.onCustomEqVerificationTimerFired(retried.podState, retried.runtimeState)
        timedOut.podState.customEqUnconfirmed shouldBe eq

        // A fresh 0x63 report equal to the timed-out target arrives later.
        val reportedState = timedOut.podState.withSetting(AapSetting.CustomEq::class, eq)
        val observed = controller.onStateObserved(
            reportedState,
            timedOut.runtimeState,
            AapSetting.CustomEq::class,
        )
        observed.podState.customEqUnconfirmed shouldBe null
        observed.podState.customEqConfirmationRevision shouldBe 1
        observed.runtimeState.customEqVerification shouldBe null
    }

    @Test
    fun `EQ sends immediately while NOT_IN_EAR and rejects only when both pods are IN_CASE`() {
        val controller = AapOutboundController(clock)
        val outOfEar = AapPodState().withSetting(
            AapSetting.EarDetection::class,
            AapSetting.EarDetection(
                AapSetting.EarDetection.PodPlacement.NOT_IN_EAR,
                AapSetting.EarDetection.PodPlacement.NOT_IN_EAR,
            ),
        )
        val command = AapCommand.SetCustomEq(eq)
        val sentOutOfEar = controller.onCommandRequested(outOfEar, OutboundRuntimeState(), command)
        sentOutOfEar.commandsToSend shouldBe listOf(command)
        sentOutOfEar.podState.pendingCustomEq shouldBe eq
        sentOutOfEar.runtimeState.customEqVerification?.command shouldBe command
        sentOutOfEar.timerActions shouldContain EngineTimerAction.Start(
            EngineTimerKey.CustomEqVerification,
            AapOutboundController.VERIFICATION_TIMEOUT_MS,
        )

        val bothInCase = AapPodState().withSetting(
            AapSetting.EarDetection::class,
            AapSetting.EarDetection(
                AapSetting.EarDetection.PodPlacement.IN_CASE,
                AapSetting.EarDetection.PodPlacement.IN_CASE,
            ),
        )
        val rejectedInCase = controller.onCommandRequested(bothInCase, OutboundRuntimeState(), command)
        rejectedInCase.commandsToSend shouldBe emptyList()
        rejectedInCase.rejectedCommand shouldBe command
        rejectedInCase.podState.pendingCustomEq shouldBe null
    }
}
