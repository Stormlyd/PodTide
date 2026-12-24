package eu.darken.capod.reaction.core.popup

import android.bluetooth.BluetoothDevice
import android.bluetooth.le.ScanResult
import eu.darken.capod.common.bluetooth.BleScanResult
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods
import eu.darken.capod.profiles.core.ReactionConfig
import eu.darken.capod.reaction.core.autoconnect.AutoConnectCondition
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import testhelpers.BaseTest
import testhelpers.TestTimeSource
import java.time.Duration
import java.time.Instant

class PopUpReactionLogicTest : BaseTest() {

    private lateinit var popUpReaction: PopUpReaction

    /** No persisted round by default: these tests exercise a cold start. */
    private fun emptyStore(): PopUpStateStore = mockk(relaxed = true) {
        coEvery { loadRestorableRound() } returns null
    }

    private fun createReaction(
        timeSource: TestTimeSource,
        store: PopUpStateStore = emptyStore(),
    ) = PopUpReaction(
        deviceMonitor = mockk(relaxed = true),
        bluetoothManager = mockk(relaxed = true),
        timeSource = timeSource,
        popUpStateStore = store,
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    @BeforeEach
    fun setup() {
        popUpReaction = createReaction(TestTimeSource())
    }

    @Nested
    inner class CasePopUpTests {

        private val now = Instant.ofEpochSecond(1000)
        private val cooldown = Duration.ofSeconds(10)

        private fun evaluate(
            currentLidState: DualApplePods.LidState?,
            lastShownTime: Instant? = null,
        ) = popUpReaction.evaluateCasePopUp(
            currentLidState = currentLidState,
            lastShownTime = lastShownTime,
            now = now,
            cooldownDuration = cooldown,
        )

        @Test
        fun `lid OPEN with no cooldown (first show) - should show`() {
            val decision = evaluate(
                currentLidState = DualApplePods.LidState.OPEN,
                lastShownTime = null,
            )
            decision.shouldShow shouldBe true
            decision.shouldHide shouldBe false
        }

        @Test
        fun `lid OPEN within cooldown - should NOT show`() {
            val decision = evaluate(
                currentLidState = DualApplePods.LidState.OPEN,
                lastShownTime = now.minusSeconds(5),
            )
            decision.shouldShow shouldBe false
        }

        @Test
        fun `lid OPEN with cooldown expired - should show`() {
            val decision = evaluate(
                currentLidState = DualApplePods.LidState.OPEN,
                lastShownTime = now.minusSeconds(15),
            )
            decision.shouldShow shouldBe true
        }

        @Test
        fun `lid OPEN with cooldown exactly at boundary - should show`() {
            val decision = evaluate(
                currentLidState = DualApplePods.LidState.OPEN,
                lastShownTime = now.minusSeconds(10),
            )
            decision.shouldShow shouldBe true
        }

        @Test
        fun `lid CLOSED - should NOT show, should hide, should reset cooldown`() {
            val decision = evaluate(currentLidState = DualApplePods.LidState.CLOSED)
            decision.shouldShow shouldBe false
            decision.shouldHide shouldBe true
            decision.shouldResetCooldown shouldBe true
        }

        @Test
        fun `lid UNKNOWN - should NOT show, should hide, should NOT reset cooldown`() {
            val decision = evaluate(currentLidState = DualApplePods.LidState.UNKNOWN)
            decision.shouldShow shouldBe false
            decision.shouldHide shouldBe true
            decision.shouldResetCooldown shouldBe false
        }

        @Test
        fun `lid NOT_IN_CASE - should NOT show, should hide, should NOT reset cooldown`() {
            val decision = evaluate(currentLidState = DualApplePods.LidState.NOT_IN_CASE)
            decision.shouldShow shouldBe false
            decision.shouldHide shouldBe true
            decision.shouldResetCooldown shouldBe false
        }

        @Test
        fun `null lid state (non-DualApplePods) - should NOT show, should NOT hide`() {
            val decision = evaluate(currentLidState = null)
            decision.shouldShow shouldBe false
            decision.shouldHide shouldBe false
            decision.shouldResetCooldown shouldBe false
        }
    }

    @Nested
    inner class ConnectionPopUpTests {

        private fun evaluate(
            hasConnectedDevice: Boolean = true,
            hasPodDevice: Boolean = true,
            hasAlreadyShown: Boolean = false,
            broadcastAge: Duration = Duration.ofSeconds(5),
            connectionAge: Duration = Duration.ofSeconds(5),
            isCaseSealed: Boolean = false,
        ) = popUpReaction.evaluateConnectionPopUp(
            hasConnectedDevice = hasConnectedDevice,
            hasPodDevice = hasPodDevice,
            hasAlreadyShown = hasAlreadyShown,
            broadcastAge = broadcastAge,
            connectionAge = connectionAge,
            isCaseSealed = isCaseSealed,
        )

        /**
         * The reported bug: earbuds sit in a shut case for a long time and a popup appears out of
         * nowhere. A connection observed while both pods are sealed in the case cannot be a
         * user-facing "connected" moment, so it must not surface cached battery.
         */
        @Test
        fun `sealed case connection - should NOT show`() {
            evaluate(isCaseSealed = true).shouldShow shouldBe false
        }

        @Test
        fun `sealed case wins even with a very fresh broadcast - should NOT show`() {
            evaluate(
                broadcastAge = Duration.ofMillis(500),
                connectionAge = Duration.ofMillis(500),
                isCaseSealed = true,
            ).shouldShow shouldBe false
        }

        @Test
        fun `pods out of the case - should show`() {
            evaluate(isCaseSealed = false).shouldShow shouldBe true
        }

        @Test
        fun `connected + pod found + within age + not shown yet - should show`() {
            evaluate().shouldShow shouldBe true
        }

        @Test
        fun `not connected - should NOT show`() {
            evaluate(hasConnectedDevice = false).shouldShow shouldBe false
        }

        @Test
        fun `connected but no pod device - should NOT show`() {
            evaluate(hasPodDevice = false).shouldShow shouldBe false
        }

        @Test
        fun `connected long ago - should NOT show`() {
            evaluate(
                broadcastAge = Duration.ofSeconds(5),
                connectionAge = Duration.ofSeconds(60),
            ).shouldShow shouldBe false
        }

        @Test
        fun `already shown for this connection - should NOT show`() {
            evaluate(hasAlreadyShown = true).shouldShow shouldBe false
        }

        @Test
        fun `broadcast device age much older than connection (false positive) - should NOT show`() {
            evaluate(
                broadcastAge = Duration.ofSeconds(60),
                connectionAge = Duration.ofSeconds(5),
            ).shouldShow shouldBe false
        }

        @Test
        fun `broadcast device age within threshold of connection - should show`() {
            evaluate(
                broadcastAge = Duration.ofSeconds(20),
                connectionAge = Duration.ofSeconds(5),
            ).shouldShow shouldBe true
        }

        @Test
        fun `broadcast device age exactly at threshold - should NOT show`() {
            evaluate(
                broadcastAge = Duration.ofSeconds(36),
                connectionAge = Duration.ofSeconds(5),
            ).shouldShow shouldBe false
        }

        @Test
        fun `negative durations (reversed Duration-between args) must still detect false positives`() {
            // Duration.between(now, pastTimestamp) produces negative durations.
            // The false-positive filter must work regardless of sign.
            evaluate(
                broadcastAge = Duration.ofSeconds(-60),
                connectionAge = Duration.ofSeconds(-5),
            ).shouldShow shouldBe false
        }
    }

    @Nested
    inner class CooldownGuardTests {

        private val timeSource = TestTimeSource(wallNow = Instant.parse("2026-01-01T00:00:00Z"), elapsedRealtimeNanosValue = 100_000_000_000L)
        private val reaction = createReaction(timeSource)

        @Test
        fun `UNKNOWN hide does not refresh the show cooldown (issue 598)`() {
            // Show on OPEN → cooldown stamped now.
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()

            // Long past the 10s cooldown, a transient out-of-case frame hides the popup...
            timeSource.advanceBy(Duration.ofSeconds(11))
            reaction.throttleCasePopUps(device(DualApplePods.LidState.UNKNOWN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupHide>()

            // ...and must NOT have refreshed the cooldown: a genuine OPEN 1s later still shows.
            timeSource.advanceBy(Duration.ofSeconds(1))
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()
        }

        @Test
        fun `OPEN within cooldown is still throttled`() {
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()
            timeSource.advanceBy(Duration.ofSeconds(5))
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN)) shouldBe null
        }

        private fun device(lid: DualApplePods.LidState?) = mockDevice(lid = lid, clock = timeSource, lastSeen = timeSource.now())
    }

    @Nested
    inner class StaleCloseTests {

        private val timeSource = TestTimeSource(wallNow = Instant.parse("2026-01-01T00:00:00Z"), elapsedRealtimeNanosValue = 100_000_000_000L)
        private val reaction = createReaction(timeSource)

        @Test
        fun `fresh OPEN broadcast keeps the popup`() {
            reaction.isCaseOpenBroadcastFresh(mockDevice(DualApplePods.LidState.OPEN, lastSeen = timeSource.now(), clock = timeSource)) shouldBe true
        }

        @Test
        fun `OPEN broadcast older than the timeout does not keep the popup`() {
            val stale = timeSource.now().minus(Duration.ofSeconds(10))
            reaction.isCaseOpenBroadcastFresh(mockDevice(DualApplePods.LidState.OPEN, lastSeen = stale, clock = timeSource)) shouldBe false
        }

        @Test
        fun `CLOSED lid is not kept open`() {
            reaction.isCaseOpenBroadcastFresh(mockDevice(DualApplePods.LidState.CLOSED, lastSeen = timeSource.now(), clock = timeSource)) shouldBe false
        }

        @Test
        fun `null lid (dropped to cache, out of range) is not kept open`() {
            reaction.isCaseOpenBroadcastFresh(mockDevice(lid = null, lastSeen = timeSource.now(), clock = timeSource)) shouldBe false
        }

        @Test
        fun `ineligible device is not kept open`() {
            reaction.isCaseOpenBroadcastFresh(
                mockDevice(DualApplePods.LidState.OPEN, eligible = false, lastSeen = timeSource.now(), clock = timeSource)
            ) shouldBe false
        }

        @Test
        fun `null device is not kept open`() {
            reaction.isCaseOpenBroadcastFresh(null) shouldBe false
        }

        @Test
        fun `native old OPEN cannot show even when callback arrived now`() {
            reaction.throttleCasePopUps(mockDevice(
                DualApplePods.LidState.OPEN,
                lastSeen = timeSource.now(),
                clock = timeSource,
                nativeAgeMillis = 20_000,
            )) shouldBe null
            reaction.throttleCasePopUps(mockDevice(
                DualApplePods.LidState.OPEN,
                lastSeen = timeSource.now(),
                clock = timeSource,
            )).shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()
        }

        @Test
        fun `future wall timestamp cannot keep stale OPEN visible`() {
            reaction.isCaseOpenBroadcastFresh(mockDevice(
                DualApplePods.LidState.OPEN,
                lastSeen = timeSource.now().plusSeconds(60),
                clock = timeSource,
                nativeAgeMillis = 20_000,
            )) shouldBe false
        }

        @Test
        fun `invalid or future native OPEN cannot show`() {
            for (invalid in listOf(0L, 101_000_000_000L)) {
                reaction.throttleCasePopUps(mockDevice(
                    DualApplePods.LidState.OPEN,
                    lastSeen = timeSource.now(),
                    clock = timeSource,
                    nativeTimestampNanos = invalid,
                )) shouldBe null
            }
        }
    }

    @Nested
    inner class StatusPopUpSwitchTests {

        @Test
        fun `the merged switch follows the OR migration table`() {
            ReactionConfig(showPopUpOnCaseOpen = false, showPopUpOnConnection = false).showStatusPopUp shouldBe false
            ReactionConfig(showPopUpOnCaseOpen = true, showPopUpOnConnection = false).showStatusPopUp shouldBe true
            ReactionConfig(showPopUpOnCaseOpen = false, showPopUpOnConnection = true).showStatusPopUp shouldBe true
            ReactionConfig(showPopUpOnCaseOpen = true, showPopUpOnConnection = true).showStatusPopUp shouldBe true
        }

        @Test
        fun `a legacy profile keeps its popup after the merge`() {
            // Old installs stored the two flags separately; neither may be lost by the merge.
            ReactionConfig(showPopUpOnConnection = true).showStatusPopUp shouldBe true
            ReactionConfig(showPopUpOnCaseOpen = true).showStatusPopUp shouldBe true
        }

        @Test
        fun `merging the popup switches leaves auto-connect untouched`() {
            val config = ReactionConfig(showPopUpOnCaseOpen = true, showPopUpOnConnection = false)
            config.showStatusPopUp shouldBe true
            config.autoConnect shouldBe false
            config.autoConnectCondition shouldBe AutoConnectCondition.WHEN_SEEN
        }
    }

    @Nested
    inner class PopUpRoundTests {

        private val timeSource = TestTimeSource(
            wallNow = Instant.parse("2026-01-01T00:00:00Z"),
            elapsedRealtimeMs = 100_000L,
            elapsedRealtimeNanosValue = 100_000_000_000L,
        )
        private val store = mockk<PopUpStateStore>(relaxed = true) {
            coEvery { loadRestorableRound() } returns null
        }
        private val reaction = createReaction(timeSource, store)

        @Test
        fun `a case popup opens a round and persists it`() {
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()

            reaction.isSameRound("profile-1") shouldBe true
            coVerify { store.saveRound("profile-1", 100_000L) }
        }

        @Test
        fun `a round stays joinable inside the window and expires after it`() {
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
            timeSource.advanceBy(PopUpReaction.ROUND_WINDOW)
            reaction.isSameRound("profile-1") shouldBe true

            timeSource.advanceBy(Duration.ofSeconds(1))
            reaction.isSameRound("profile-1") shouldBe false
        }

        @Test
        fun `closing the lid ends the round and clears the persisted record`() {
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
            timeSource.advanceBy(Duration.ofSeconds(11))
            reaction.throttleCasePopUps(device(DualApplePods.LidState.CLOSED))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupHide>()

            reaction.isSameRound("profile-1") shouldBe false
            coVerify { store.clearRound("profile-1") }
        }

        @Test
        fun `an unknown or missing profile never joins a round`() {
            reaction.isSameRound("other-profile") shouldBe false
            reaction.isSameRound(null) shouldBe false
        }

        @Test
        fun `stale open broadcast after lid close does not trigger a new popup while a fresh reopen does`() {
            val openBroadcastTime = timeSource.now()
            reaction.throttleCasePopUps(device(DualApplePods.LidState.OPEN))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()

            timeSource.advanceBy(Duration.ofSeconds(11))
            reaction.throttleCasePopUps(device(DualApplePods.LidState.CLOSED))
                .shouldBeInstanceOf<PopUpReaction.Event.PopupHide>()

            // Stale cached OPEN broadcast predating the close (age > freshness window) must NOT re-pop.
            timeSource.advanceBy(Duration.ofSeconds(5))
            val staleOpen = mockDevice(
                lid = DualApplePods.LidState.OPEN,
                clock = timeSource,
                lastSeen = openBroadcastTime,
            )
            reaction.throttleCasePopUps(staleOpen) shouldBe null

            // Genuine fresh OPEN broadcast after close triggers cleanly again.
            val freshReopen = device(DualApplePods.LidState.OPEN)
            reaction.throttleCasePopUps(freshReopen)
                .shouldBeInstanceOf<PopUpReaction.Event.PopupShow>()
        }

        @Test
        fun `already shown connection does not re-popup during sustained connection or AAP rebuild`() {
            reaction.evaluateConnectionPopUp(
                hasConnectedDevice = true,
                hasPodDevice = true,
                hasAlreadyShown = true,
                broadcastAge = Duration.ofSeconds(1),
                connectionAge = Duration.ofSeconds(2),
                isCaseSealed = false,
            ).shouldShow shouldBe false
        }

        private fun device(lid: DualApplePods.LidState?) =
            mockDevice(lid = lid, clock = timeSource, lastSeen = timeSource.now())
    }

    private fun mockDevice(
        lid: DualApplePods.LidState?,
        eligible: Boolean = true,
        lastSeen: Instant = Instant.parse("2026-01-01T00:00:00Z"),
        profile: String? = "profile-1",
        clock: TestTimeSource = TestTimeSource(wallNow = Instant.parse("2026-01-01T00:00:00Z"), elapsedRealtimeNanosValue = 100_000_000_000L),
        nativeAgeMillis: Long? = null,
        nativeTimestampNanos: Long? = null,
    ): PodDevice = mockk(relaxed = true) {
        val ageMs = nativeAgeMillis ?: Duration.between(lastSeen, clock.now()).toMillis().coerceAtLeast(0L)
        val native = mockk<ScanResult> {
            every { device } returns mockk<BluetoothDevice> { every { address } returns "AA:BB:CC:DD:EE:FF" }
            every { rssi } returns -55
            every { timestampNanos } returns (nativeTimestampNanos ?: clock.elapsedRealtimeNanos() - ageMs * 1_000_000L)
            every { scanRecord } returns null
        }
        val scan = BleScanResult.fromScanResult(native, clock)
        every { caseLidState } returns lid
        every { isCaseSealed } returns false
        // A real config, so the merged `showStatusPopUp` switch is exercised instead of stubbed.
        every { reactions } returns ReactionConfig(
            showPopUpOnCaseOpen = eligible,
            showPopUpOnConnection = eligible,
        )
        // isCaseOpenBroadcastFresh reads BLE freshness via device.ble?.seenLastAt.
        every { ble } returns mockk(relaxed = true) {
            every { seenLastAt } returns lastSeen
            every { scanResult } returns scan
        }
        every { profileId } returns profile
    }
}
