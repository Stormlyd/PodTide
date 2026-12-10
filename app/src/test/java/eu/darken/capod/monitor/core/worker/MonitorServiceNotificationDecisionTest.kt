package eu.darken.capod.monitor.core.worker

import eu.darken.capod.monitor.core.PodDevice
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Test
import testhelpers.BaseTest

class MonitorServiceNotificationDecisionTest : BaseTest() {

    private fun device(
        isSystemConnected: Boolean,
        isAapConnected: Boolean = false,
        isLive: Boolean = isSystemConnected || isAapConnected,
    ): PodDevice = mockk {
        every { this@mockk.isSystemConnected } returns isSystemConnected
        every { this@mockk.isAapConnected } returns isAapConnected
        every { this@mockk.isLive } returns isLive
    }

    private fun settings(useExtra: Boolean, keepAfter: Boolean) = NotificationSettings(
        useExtraNotification = useExtra,
        keepAfterDisconnect = keepAfter,
    )

    @Test
    fun `extra off, null device - cancel`() {
        decideExtraNotificationAction(null, settings(useExtra = false, keepAfter = false)) shouldBe
            ExtraNotificationAction.Cancel
    }

    @Test
    fun `extra off, connected device - cancel`() {
        decideExtraNotificationAction(device(isSystemConnected = true), settings(useExtra = false, keepAfter = false)) shouldBe
            ExtraNotificationAction.Cancel
    }

    @Test
    fun `extra off, disconnected device, keepAfter true - cancel (extra off wins)`() {
        decideExtraNotificationAction(device(isSystemConnected = false), settings(useExtra = false, keepAfter = true)) shouldBe
            ExtraNotificationAction.Cancel
    }

    @Test
    fun `extra on, connected device, keepAfter false - post`() {
        val connected = device(isSystemConnected = true)
        decideExtraNotificationAction(connected, settings(useExtra = true, keepAfter = false)) shouldBe
            ExtraNotificationAction.Post(connected)
    }

    @Test
    fun `extra on, aap-connected device, keepAfter true - post`() {
        val connected = device(isSystemConnected = false, isAapConnected = true)
        decideExtraNotificationAction(connected, settings(useExtra = true, keepAfter = true)) shouldBe
            ExtraNotificationAction.Post(connected)
    }

    @Test
    fun `extra on, nearby BLE-only disconnected device, keepAfter false - cancel`() {
        val nearbyDisconnected = device(isSystemConnected = false, isAapConnected = false, isLive = true)
        decideExtraNotificationAction(nearbyDisconnected, settings(useExtra = true, keepAfter = false)) shouldBe
            ExtraNotificationAction.Cancel
    }

    @Test
    fun `extra on, disconnected device, keepAfter true - keep existing`() {
        decideExtraNotificationAction(device(isSystemConnected = false), settings(useExtra = true, keepAfter = true)) shouldBe
            ExtraNotificationAction.KeepExisting
    }

    @Test
    fun `extra on, null device, keepAfter false - cancel`() {
        decideExtraNotificationAction(null, settings(useExtra = true, keepAfter = false)) shouldBe
            ExtraNotificationAction.Cancel
    }

    @Test
    fun `extra on, null device, keepAfter true - keep existing`() {
        decideExtraNotificationAction(null, settings(useExtra = true, keepAfter = true)) shouldBe
            ExtraNotificationAction.KeepExisting
    }
}
