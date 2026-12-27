package eu.darken.capod.main.ui.overview.cards

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import eu.darken.capod.R
import eu.darken.capod.common.SystemTimeSource
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.main.ui.overview.cards.components.BatteryRing
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.batteryHeadsetReading
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import java.time.Instant

@Composable
fun SinglePodsCard(
    device: PodDevice,
    isPro: Boolean = true,
    showDebug: Boolean,
    now: Instant,
    isCollapsed: Boolean = false,
    showCardTitle: Boolean = true,
    batteryEstimate: BatteryEstimate? = null,
    onToggleCollapse: (() -> Unit)? = null,
    onAncModeChange: ((AapSetting.AncMode.Value) -> Unit)? = null,
    onAdaptiveNoiseChange: ((Int) -> Unit)? = null,
    onRefreshStatus: (() -> Unit)? = null,
    onUpgrade: (() -> Unit)? = null,
    onDeviceSettings: (() -> Unit)? = null,
    onEditProfile: (() -> Unit)? = null,
) {
    PodOverviewCard(
        device = device,
        showDebug = showDebug,
        now = now,
        isCollapsed = isCollapsed,
        showCardTitle = showCardTitle,
        onToggleCollapse = onToggleCollapse,
        onAncModeChange = onAncModeChange,
        onAdaptiveNoiseChange = onAdaptiveNoiseChange,
        onRefreshStatus = onRefreshStatus,
        onDeviceSettings = onDeviceSettings,
        onEditProfile = onEditProfile,
    ) { expanded ->
        BatteryRing(
            label = stringResource(R.string.popup_headset),
            icon = device.model.iconRes,
            reading = device.batteryHeadsetReading,
            chargingState = device.headsetChargingState,
            isCharging = device.isHeadsetBeingCharged,
            expanded = expanded,
            estimate = batteryEstimate?.headset,
            worn = device.isBeingWorn == true,
        )
    }
}

@Preview2
@Composable
private fun SinglePodsCardFullPreview() = PreviewWrapper {
    SinglePodsCard(
        device = MockPodDataProvider.singlePodMonitoredWithAap(),
        showDebug = false,
        now = SystemTimeSource.now(),
        onDeviceSettings = {},
    )
}

@Preview2
@Composable
private fun SinglePodsCardEstimatePreview() = PreviewWrapper {
    SinglePodsCard(
        device = MockPodDataProvider.singlePodMonitored(),
        showDebug = false,
        now = SystemTimeSource.now(),
        batteryEstimate = BatteryEstimate(
            headset = BatteryEstimate.Pod(minutesRemaining = 320, fractionPerHour = 0.09f, source = BatteryEstimate.Source.LEARNED),
        ),
        onDeviceSettings = {},
    )
}
