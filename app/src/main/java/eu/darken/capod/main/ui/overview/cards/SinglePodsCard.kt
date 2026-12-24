package eu.darken.capod.main.ui.overview.cards

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R
import eu.darken.capod.common.SystemTimeSource
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.AppleTypography
import eu.darken.capod.common.appleui.appleFloatingShadow
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.theming.textColorOrNull
import eu.darken.capod.main.ui.overview.cards.components.CompactBatterySummary
import eu.darken.capod.main.ui.overview.cards.components.DebugSection
import eu.darken.capod.main.ui.overview.cards.components.MissingPairedDeviceBanner
import eu.darken.capod.main.ui.overview.cards.components.StatusChip
import eu.darken.capod.main.ui.overview.cards.components.batteryTierState
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.battery.BatteryTier
import eu.darken.capod.monitor.core.battery.batteryTier
import eu.darken.capod.monitor.core.cachedBatteryFormatted
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.artwork
import eu.darken.capod.pods.core.apple.ble.batteryProgress
import eu.darken.capod.pods.core.apple.ble.formatBatteryDurationShort
import eu.darken.capod.pods.core.apple.ble.formatBatteryPercent
import java.time.Instant

/**
 * Apple-inspired hardware stage card for single-body headsets (AirPods Max, Beats).
 * Mirrors DualPodsCard's studio backdrop, tabular battery deck, and AppleListeningModeCard.
 */
@OptIn(ExperimentalLayoutApi::class)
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
    val context = LocalContext.current
    val palette = AppleTokens.palette

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .appleFloatingShadow(palette.isDark, AppleCardMetrics.OuterShape),
            shape = AppleCardMetrics.OuterShape,
            color = palette.cardSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(palette.heroGlowTop, palette.heroGlowBottom),
                        )
                    )
                    .padding(horizontal = 18.dp, vertical = 18.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (onToggleCollapse != null) {
                                Modifier.clickable(onClick = onToggleCollapse)
                            } else {
                                Modifier
                            }
                        ),
                ) {
                    if (isCollapsed) {
                        Image(
                            painter = painterResource(device.model.artwork.hero),
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            contentScale = ContentScale.Fit,
                        )
                        Spacer(Modifier.width(12.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        if (showCardTitle || isCollapsed) {
                            Text(
                                text = device.label ?: device.getLabel(context),
                                style = MaterialTheme.typography.titleLarge.copy(
                                    fontSize = 19.sp,
                                    letterSpacing = (-0.2).sp,
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                        }
                        ConnectionStatusPill(device = device, modelText = device.getLabel(context))
                    }

                    if (device.profileId != null && onDeviceSettings != null) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.recessedTrack),
                            contentAlignment = Alignment.Center,
                        ) {
                            IconButton(onClick = onDeviceSettings) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = stringResource(R.string.device_settings_open_cd),
                                    tint = palette.secondaryInk,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                if (!isCollapsed
                    && device.profileId != null
                    && !device.hasSelectedPairedDevice
                    && onEditProfile != null
                ) {
                    Spacer(Modifier.height(12.dp))
                    MissingPairedDeviceBanner(onClick = onEditProfile)
                }

                if (isCollapsed) {
                    Spacer(Modifier.height(8.dp))
                    CompactBatterySummary(device = device)
                } else {
                    SinglePodsStageExpanded(
                        device = device,
                        now = now,
                        batteryEstimate = batteryEstimate,
                    )
                }
            }
        }

        if (!isCollapsed && device.hasAncControl) {
            AppleListeningModeCard(
                device = device,
                onAncModeChange = onAncModeChange,
                onAdaptiveNoiseChange = onAdaptiveNoiseChange,
                onRefreshStatus = onRefreshStatus,
            )
        }

        if (!isCollapsed && showDebug) {
            DebugSection(rawDataHex = device.rawDataHex)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SinglePodsStageExpanded(
    device: PodDevice,
    now: Instant,
    batteryEstimate: BatteryEstimate?,
) {
    val context = LocalContext.current
    val palette = AppleTokens.palette

    val percent = device.batteryHeadset
    val tier = batteryTier(percent)
    val isKnown = tier != BatteryTier.UNKNOWN
    val animatedProgress by animateFloatAsState(
        targetValue = batteryProgress(percent),
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "singleGaugeProgress",
    )
    val ringColor = when (tier) {
        BatteryTier.CRITICAL -> palette.coral
        BatteryTier.WARN -> palette.amber
        BatteryTier.GOOD -> palette.signalGreen
        BatteryTier.UNKNOWN -> palette.tertiaryInk
    }

    Spacer(Modifier.height(10.dp))

    Image(
        painter = painterResource(device.model.artwork.hero),
        contentDescription = null,
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        contentScale = ContentScale.Fit,
    )

    Spacer(Modifier.height(14.dp))

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (!device.isLive && !device.isAudioConnected) Modifier.alpha(0.68f) else Modifier),
        shape = AppleCardMetrics.InnerShape,
        color = if (palette.isDark) palette.recessedTrack else Color(0xFFF6F6FA),
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(80.dp)
                    .batteryTierState(tier),
            ) {
                CircularProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.size(80.dp),
                    color = if (palette.isDark) Color(0xFF3A3A3D) else Color(0xFFE2E2E8),
                    strokeWidth = 7.dp,
                    trackColor = if (palette.isDark) Color(0xFF3A3A3D) else Color(0xFFE2E2E8),
                    strokeCap = StrokeCap.Round,
                )
                if (isKnown) {
                    CircularProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.size(80.dp),
                        color = ringColor,
                        strokeWidth = 7.dp,
                        trackColor = Color.Transparent,
                        strokeCap = StrokeCap.Round,
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = formatBatteryPercent(context, percent),
                        style = MaterialTheme.typography.titleLarge.tabularNumbers(),
                        fontWeight = FontWeight.Bold,
                        color = tier.textColorOrNull() ?: if (isKnown) {
                            palette.primaryInk
                        } else {
                            palette.secondaryInk
                        },
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val headsetEstimate = batteryEstimate?.headset
                if (headsetEstimate != null) {
                    Text(
                        text = formatBatteryDurationShort(context, headsetEstimate.minutesRemaining),
                        style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                        fontWeight = FontWeight.Medium,
                        color = palette.primaryInk,
                        maxLines = 1,
                    )
                }

                FlowRow(
                    modifier = Modifier.animateContentSize(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    when (device.headsetChargingState
                        ?: device.isHeadsetBeingCharged?.let { if (it) AapPodState.ChargingState.CHARGING else null }) {
                        AapPodState.ChargingState.CHARGING_OPTIMIZED -> StatusChip(
                            icon = Icons.Rounded.BatteryChargingFull,
                            label = stringResource(R.string.pods_charging_optimized_label),
                        )
                        AapPodState.ChargingState.CHARGING -> {
                            val untilCharged = batteryEstimate?.headset?.minutesUntilCharged
                                ?.let { formatBatteryDurationShort(context, it) }
                            StatusChip(
                                icon = Icons.Rounded.BatteryChargingFull,
                                label = untilCharged
                                    ?.let { "${stringResource(R.string.pods_charging_label)} · $it" }
                                    ?: stringResource(R.string.pods_charging_label),
                            )
                        }
                        else -> Unit
                    }
                    if (device.isBeingWorn == true) {
                        StatusChip(
                            icon = Icons.Rounded.Hearing,
                            label = stringResource(R.string.pods_inear_label),
                        )
                    }
                }
            }
        }
    }

    if (device.isBatteryCached && !device.isLive) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.battery_cached_label, device.cachedBatteryFormatted(now)),
            style = MaterialTheme.typography.labelSmall,
            color = palette.secondaryInk,
            modifier = Modifier.fillMaxWidth(),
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
