package eu.darken.capod.monitor.ui

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import eu.darken.capod.R
import eu.darken.capod.monitor.core.PodDevice
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.mockk.every
import io.mockk.mockk
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = Application::class)
class MonitorNotificationsTest {

    private fun earbuds(
        left: Float,
        right: Float,
        leftCharging: Boolean? = null,
        rightCharging: Boolean? = null,
    ): PodDevice = mockk {
        every { hasDualPods } returns true
        every { batteryLeft } returns left
        every { batteryRight } returns right
        every { isLeftPodCharging } returns leftCharging
        every { isRightPodCharging } returns rightCharging
    }

    @Test
    fun `early notification is user presentable`() {
        // It can be the notification the user sees for the whole lifetime of a service that never
        // finishes starting up, so it has to stand on its own.
        val notification = MonitorNotifications.createEarlyNotification(RuntimeEnvironment.getApplication())

        notification.extras.getString(Notification.EXTRA_TITLE).isNullOrBlank() shouldBe false
        notification.extras.getString(Notification.EXTRA_TEXT).isNullOrBlank() shouldBe false
        notification.smallIcon shouldNotBe null
        notification.contentIntent shouldNotBe null
    }

    @Test fun `service notification reflects connection state`() {
        val context = RuntimeEnvironment.getApplication()
        val notifications = MonitorNotifications(context, context.getSystemService(NotificationManager::class.java), MonitorNotificationViewFactory(context))
        notifications.getGenericNotification(false).extras.getString(Notification.EXTRA_TEXT) shouldBe context.getString(R.string.monitor_notification_running)
        notifications.getGenericNotification(true).extras.getString(Notification.EXTRA_TEXT) shouldBe context.getString(R.string.monitor_notification_connected)
    }

    @Test
    fun `status bar battery of earbuds ignores the headset level`() {
        earbuds(left = 0.8f, right = 0.35f).statusBarBatteryPercent() shouldBe 35
    }

    @Test
    fun `status bar battery skips the pod that is charging`() {
        earbuds(left = 0.2f, right = 0.6f, leftCharging = true).statusBarBatteryPercent() shouldBe 60
        earbuds(left = 0.6f, right = 0.2f, rightCharging = true).statusBarBatteryPercent() shouldBe 60
    }

    @Test
    fun `status bar battery picks the lower pod when both are charging`() {
        earbuds(left = 0.2f, right = 0.6f, leftCharging = true, rightCharging = true)
            .statusBarBatteryPercent() shouldBe 20
    }

    @Test
    fun `status bar battery falls back to the charging pod when the other is unknown`() {
        earbuds(left = 0.2f, right = -1f, leftCharging = true).statusBarBatteryPercent() shouldBe 20
    }

    @Test
    fun `status bar battery of a headset ignores the pod levels`() {
        val device = mockk<PodDevice> {
            every { hasDualPods } returns false
            every { batteryHeadset } returns 0.72f
        }

        device.statusBarBatteryPercent() shouldBe 72
    }

    @Test
    fun `status bar battery picks the lower known pod`() {
        lowestKnownPercent(0.8f, 0.35f) shouldBe 35
        lowestKnownPercent(-1f, 0.6f) shouldBe 60
        lowestKnownPercent(1f) shouldBe 100
    }

    @Test
    fun `status bar battery is absent without a known level`() {
        lowestKnownPercent(-1f, -1f) shouldBe null
        lowestKnownPercent(Float.NaN) shouldBe null
    }

    @Test
    fun `connected battery notification title shows device name and state without duplicating percentages`() {
        val context = RuntimeEnvironment.getApplication()
        val notifications = MonitorNotifications(
            context,
            context.getSystemService(NotificationManager::class.java),
            MonitorNotificationViewFactory(context),
        )
        val device = mockk<PodDevice>(relaxed = true) {
            every { label } returns "AirPods 5"
            every { deviceInfo } returns null
            every { model } returns eu.darken.capod.pods.core.apple.PodModel.AIRPODS_GEN5
            every { hasDualPods } returns true
            every { hasCase } returns true
            every { hasEarDetection } returns true
            every { isBeingWorn } returns true
            every { isHeadsetBeingCharged } returns false
            every { batteryLeft } returns 0.85f
            every { batteryCase } returns 0.90f
            every { batteryRight } returns 0.80f
        }

        val notification = notifications.getNotification(device)
        val title = notification.extras.getString(Notification.EXTRA_TITLE).orEmpty()
        title.contains("AirPods 5") shouldBe true
        title.contains("85%") shouldBe false
        title.contains("90%") shouldBe false
        title.contains("80%") shouldBe false
        notification.contentView shouldNotBe null
        notification.actions.size shouldBe 1
        notification.actions[0].title shouldBe context.getString(R.string.quick_panel_notification_action)
    }

    @Test
    fun `idle notification without device does not attach Quick Control action`() {
        val context = RuntimeEnvironment.getApplication()
        val notifications = MonitorNotifications(
            context,
            context.getSystemService(NotificationManager::class.java),
            MonitorNotificationViewFactory(context),
        )
        val idle = notifications.getNotification(null)
        (idle.actions?.size ?: 0) shouldBe 0
    }
}
