package eu.darken.capod.monitor.ui

import android.content.Context
import android.view.View
import android.widget.RemoteViews
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.capod.R
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.battery.CaseCharges
import eu.darken.capod.monitor.core.battery.caseCharges
import eu.darken.capod.monitor.core.battery.displayFraction
import eu.darken.capod.monitor.core.battery.displayMinutes
import eu.darken.capod.monitor.core.batteryCaseReading
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.ble.formatBatteryDurationShort
import eu.darken.capod.pods.core.apple.ble.formatBatteryPercent
import eu.darken.capod.pods.core.apple.ble.getBatteryDrawable
import eu.darken.capod.pods.core.apple.ble.isKnownBattery
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt


class MonitorNotificationViewFactory @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun createContentView(device: PodDevice): RemoteViews = when {
        device.hasDualPods -> createDualPods(device)
        device.model != PodModel.UNKNOWN -> createSinglePod(device)
        else -> createUnknownDevice(device)
    }

    private fun createDualPods(device: PodDevice): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_dual_pods_small
    ).apply {
        // Left: crisp theme-adaptive vector logo + compact L badge + percentage
        val leftPercent = device.batteryLeft
        setImageViewResource(R.id.pod_left_icon, R.drawable.ic_notif_airpod_left)
        setTextViewText(R.id.pod_left_label, "L ${formatBatteryPercent(context, leftPercent)}")
        val isLeftPodCharging = device.isLeftPodCharging ?: false
        setViewVisibility(R.id.pod_left_charging, if (isLeftPodCharging) View.VISIBLE else View.GONE)
        val isLeftPodInEar = device.isLeftInEar ?: false
        setViewVisibility(R.id.pod_left_ear, if (isLeftPodInEar) View.VISIBLE else View.GONE)

        // Case: crisp theme-adaptive vector logo + localized short case tag + percentage
        setViewVisibility(R.id.pod_case_container, if (device.hasCase) View.VISIBLE else View.GONE)
        if (device.hasCase) {
            setImageViewResource(R.id.pod_case_icon, R.drawable.ic_notif_airpod_case)
            val casePercent = device.batteryCase
            val caseTag = context.getString(R.string.pods_case_label_short)
            setTextViewText(R.id.pod_case_label, "$caseTag ${formatBatteryPercent(context, casePercent)}")
            setViewVisibility(R.id.pod_case_charging, if (device.isCaseCharging == true) View.VISIBLE else View.GONE)
        } else {
            setViewVisibility(R.id.pod_case_charging, View.GONE)
        }

        // Right: crisp theme-adaptive vector logo + compact R badge + percentage
        val rightPercent = device.batteryRight
        setImageViewResource(R.id.pod_right_icon, R.drawable.ic_notif_airpod_right)
        setTextViewText(R.id.pod_right_label, "R ${formatBatteryPercent(context, rightPercent)}")
        val isRightPodCharging = device.isRightPodCharging ?: false
        setViewVisibility(R.id.pod_right_charging, if (isRightPodCharging) View.VISIBLE else View.GONE)
        val isRightPodInEar = device.isRightInEar ?: false
        setViewVisibility(R.id.pod_right_ear, if (isRightPodInEar) View.VISIBLE else View.GONE)
    }

    private fun createSinglePod(device: PodDevice): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_single_pods_small
    ).apply {
        val headsetPercent = device.batteryHeadset
        setTextViewText(R.id.headphones_label, device.getLabel(context))
        setImageViewResource(R.id.headphones_icon, R.drawable.ic_notif_headphones)
        setImageViewResource(R.id.headphones_battery_icon, getBatteryDrawable(headsetPercent))
        setTextViewText(R.id.headphones_battery_label, formatBatteryPercent(context, headsetPercent))
        setViewVisibility(
            R.id.headphones_worn,
            if (device.hasEarDetection && device.isBeingWorn == true) View.VISIBLE else View.GONE,
        )
        setViewVisibility(
            R.id.headphones_charging,
            if (device.isHeadsetBeingCharged == true) View.VISIBLE else View.GONE
        )
    }

    private fun createUnknownDevice(device: PodDevice): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_unknown_device_small
    ).apply {
        setTextViewText(R.id.device, device.getLabel(context))
    }

    fun createBigContentView(device: PodDevice, estimate: BatteryEstimate? = null): RemoteViews = when {
        device.hasDualPods -> createDualPodsBig(device, estimate)
        device.model != PodModel.UNKNOWN -> createSinglePodBig(device, estimate)
        else -> createUnknownDeviceBig(device)
    }

    private fun createDualPodsBig(device: PodDevice, estimate: BatteryEstimate?): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_dual_pods_big
    ).apply {
        // Left
        val leftPercent = device.batteryLeft
        setImageViewResource(R.id.pod_left_icon, R.drawable.ic_notif_airpod_left)
        setProgressBar(R.id.pod_left_progress, 100, percentToInt(leftPercent), false)
        setTextViewText(
            R.id.pod_left_label,
            formatBatteryPercent(context, leftPercent) +
                estimateSuffix(estimate?.left, device.isLeftPodCharging == true)
        )
        val isLeftPodCharging = device.isLeftPodCharging ?: false
        setViewVisibility(R.id.pod_left_charging, if (isLeftPodCharging) View.VISIBLE else View.GONE)
        val isLeftPodInEar = device.isLeftInEar ?: false
        setViewVisibility(R.id.pod_left_ear, if (isLeftPodInEar) View.VISIBLE else View.GONE)

        // Case
        setViewVisibility(R.id.pod_case_container, if (device.hasCase) View.VISIBLE else View.GONE)
        if (device.hasCase) {
            setImageViewResource(R.id.pod_case_icon, R.drawable.ic_notif_airpod_case)
            val casePercent = device.batteryCase
            setProgressBar(R.id.pod_case_progress, 100, percentToInt(casePercent), false)
            setTextViewText(
                R.id.pod_case_label,
                formatBatteryPercent(context, casePercent) + caseChargesSuffix(device)
            )
            setViewVisibility(R.id.pod_case_charging, if (device.isCaseCharging == true) View.VISIBLE else View.GONE)
        }

        // Right
        val rightPercent = device.batteryRight
        setImageViewResource(R.id.pod_right_icon, R.drawable.ic_notif_airpod_right)
        setProgressBar(R.id.pod_right_progress, 100, percentToInt(rightPercent), false)
        setTextViewText(
            R.id.pod_right_label,
            formatBatteryPercent(context, rightPercent) +
                estimateSuffix(estimate?.right, device.isRightPodCharging == true)
        )
        val isRightPodCharging = device.isRightPodCharging ?: false
        setViewVisibility(R.id.pod_right_charging, if (isRightPodCharging) View.VISIBLE else View.GONE)
        val isRightPodInEar = device.isRightInEar ?: false
        setViewVisibility(R.id.pod_right_ear, if (isRightPodInEar) View.VISIBLE else View.GONE)
    }

    private fun createSinglePodBig(device: PodDevice, estimate: BatteryEstimate?): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_single_pods_big
    ).apply {
        val headsetPercent = device.batteryHeadset
        setTextViewText(R.id.headphones_label, device.getLabel(context))
        setImageViewResource(R.id.headphones_icon, R.drawable.ic_notif_headphones)
        setProgressBar(R.id.headphones_battery_progress, 100, percentToInt(headsetPercent), false)
        setTextViewText(
            R.id.headphones_battery_label,
            formatBatteryPercent(context, headsetPercent) +
                estimateSuffix(estimate?.headset, device.isHeadsetBeingCharged == true)
        )
        setViewVisibility(
            R.id.headphones_worn,
            if (device.hasEarDetection && device.isBeingWorn == true) View.VISIBLE else View.GONE,
        )
        setViewVisibility(
            R.id.headphones_charging,
            if (device.isHeadsetBeingCharged == true) View.VISIBLE else View.GONE
        )
    }

    private fun createUnknownDeviceBig(device: PodDevice): RemoteViews = RemoteViews(
        context.packageName,
        R.layout.monitor_notification_unknown_device_big
    ).apply {
        setTextViewText(R.id.device, device.getLabel(context))
    }

    private fun percentToInt(percent: Float): Int =
        if (isKnownBattery(percent)) (percent * 100).roundToInt().coerceIn(0, 100) else 0

    private fun estimateSuffix(pod: BatteryEstimate.Pod?, charging: Boolean): String =
        pod?.displayMinutes(charging)?.let { " · ${formatBatteryDurationShort(context, it)}" } ?: ""

    /**
     * How many more full pair charges the case holds, e.g. " · 0.8 charges". Empty when the model
     * publishes no case figure, so the row keeps showing the percentage alone.
     */
    private fun caseChargesSuffix(device: PodDevice): String {
        val spec = device.model.caseSpec ?: return ""
        val charges = caseCharges(spec, device.batteryCaseReading) ?: return ""
        val amount = String.format(Locale.getDefault(), "%.1f", charges.displayFraction)
        // An empty case has nothing for an open ended spec to undersell, so it drops the "+".
        val resId =
            if (spec.isLowerBound && charges.display != CaseCharges.Display.EMPTY) {
                R.string.battery_case_charges_short_at_least
            } else {
                R.string.battery_case_charges_short
            }
        return " · ${context.getString(resId, amount)}"
    }

}
