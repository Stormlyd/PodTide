package eu.darken.capod.main.ui.overview.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import eu.darken.capod.common.theming.LocalBatteryColors
import eu.darken.capod.common.theming.textColorOrNull
import eu.darken.capod.main.ui.components.shortLabelRes
import eu.darken.capod.main.ui.overview.cards.components.AdaptiveNoiseControl
import eu.darken.capod.main.ui.overview.cards.components.AncModeSelector
import eu.darken.capod.main.ui.overview.cards.components.AncSelectorStyle
import eu.darken.capod.main.ui.overview.cards.components.CompactBatterySummary
import eu.darken.capod.main.ui.overview.cards.components.DebugSection
import eu.darken.capod.main.ui.overview.cards.components.MissingPairedDeviceBanner
import eu.darken.capod.main.ui.overview.cards.components.batteryTierState
import eu.darken.capod.monitor.core.AapStage
import eu.darken.capod.monitor.core.BatteryReading
import eu.darken.capod.monitor.core.BatterySource
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.battery.BatteryTier
import eu.darken.capod.monitor.core.battery.CaseCharges
import eu.darken.capod.monitor.core.battery.batteryTier
import eu.darken.capod.monitor.core.battery.caseCharges
import eu.darken.capod.monitor.core.batteryCaseReading
import eu.darken.capod.monitor.core.batteryLeftReading
import eu.darken.capod.monitor.core.batteryRightReading
import eu.darken.capod.monitor.core.cachedBatteryFormatted
import eu.darken.capod.monitor.core.displayAncModes
import eu.darken.capod.monitor.core.lastSeenFormatted
import eu.darken.capod.pods.core.apple.artwork
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.ble.batteryProgress
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods.LidState
import eu.darken.capod.pods.core.apple.ble.formatBatteryDurationShort
import eu.darken.capod.pods.core.apple.ble.formatBatteryPercent
import java.time.Instant

/**
 * Apple-inspired floating hardware stage card for dual-earbud AirPods.
 * Concentric 32dp/24dp geometry, soft light-mode elevation, crisp 28sp tabular battery deck,
 * foldable channel/freshness breakdown, and integrated expanded listening-mode bar.
 */
@Composable
fun DualPodsCard(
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
    var showChannelDetails by remember(device.profileId, device.address) { mutableStateOf(false) }

    // Never dim the whole device as disconnected while system audio is actively connected.
    val isWholeDeviceOffline = !device.isLive && !device.isAudioConnected
    val leftReading = device.batteryLeftReading
    val rightReading = device.batteryRightReading
    val caseReading = device.batteryCaseReading

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Primary Floating Hardware Stage + Battery Deck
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
                // Header row: status pill + optional title + settings shortcut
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
                                style = AppleTypography.Title,
                                color = palette.primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(3.dp))
                        }
                        ConnectionStatusPill(
                            device = device,
                            modelText = device.getLabel(context),
                            expanded = showChannelDetails,
                            onToggleDetails = if (!isCollapsed) {
                                { showChannelDetails = !showChannelDetails }
                            } else {
                                null
                            },
                        )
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

                // Folded channel & freshness breakdown (kept hidden in normal flow to reduce density)
                AnimatedVisibility(
                    visible = !isCollapsed && showChannelDetails,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    ChannelStatusDetailsBar(
                        device = device,
                        now = now,
                        onRefreshStatus = onRefreshStatus,
                        modifier = Modifier.padding(top = 10.dp),
                    )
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
                    // Hero studio showcase
                    Spacer(Modifier.height(6.dp))
                    Image(
                        painter = painterResource(device.model.artwork.hero),
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(106.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.height(12.dp))

                    // Twin Left / Right battery pods
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (isWholeDeviceOffline) Modifier.alpha(0.68f) else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        ApplePodBatteryTile(
                            label = stringResource(R.string.popup_left),
                            iconRes = device.model.artwork.popupLeft,
                            mirrorIcon = false,
                            batteryPercent = device.batteryLeft,
                            reading = leftReading,
                            chargingState = device.leftPodChargingState
                                ?: device.isLeftPodCharging?.let { if (it) AapPodState.ChargingState.CHARGING else null },
                            isInEar = device.isLeftInEar ?: false,
                            showEarDetection = device.hasEarDetection && device.hasDualPods,
                            isMicrophone = device.isLeftPodMicrophone ?: false,
                            showMicrophone = device.hasDualMicrophone,
                            timeRemaining = batteryEstimate?.left?.let { formatBatteryDurationShort(context, it.minutesRemaining) },
                            untilCharged = batteryEstimate?.left?.minutesUntilCharged?.let { formatBatteryDurationShort(context, it) },
                            modifier = Modifier.weight(1f),
                        )

                        ApplePodBatteryTile(
                            label = stringResource(R.string.popup_right),
                            iconRes = device.model.artwork.popupRight,
                            mirrorIcon = true,
                            batteryPercent = device.batteryRight,
                            reading = rightReading,
                            chargingState = device.rightPodChargingState
                                ?: device.isRightPodCharging?.let { if (it) AapPodState.ChargingState.CHARGING else null },
                            isInEar = device.isRightInEar ?: false,
                            showEarDetection = device.hasEarDetection && device.hasDualPods,
                            isMicrophone = device.isRightPodMicrophone ?: false,
                            showMicrophone = device.hasDualMicrophone,
                            timeRemaining = batteryEstimate?.right?.let { formatBatteryDurationShort(context, it.minutesRemaining) },
                            untilCharged = batteryEstimate?.right?.minutesUntilCharged?.let { formatBatteryDurationShort(context, it) },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Charging case integrated strip
                    if (device.hasCase) {
                        Spacer(Modifier.height(10.dp))
                        AppleCaseBatteryStrip(
                            device = device,
                            caseReading = caseReading,
                            modifier = if (isWholeDeviceOffline) Modifier.alpha(0.68f) else Modifier,
                        )
                    }

                    if (device.isBatteryCached) {
                        val cachedText = device.cachedBatteryFormatted(now)
                        if (cachedText.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.battery_cached_label, cachedText),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.secondaryInk,
                                modifier = Modifier.align(Alignment.End),
                            )
                        }
                    }
                }
            }
        }

        // 2. Dedicated Floating Listening Mode & Adaptive Audio Card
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

@Composable
internal fun ConnectionStatusPill(
    device: PodDevice,
    modelText: String,
    expanded: Boolean = false,
    onToggleDetails: (() -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    val (dotColor, statusText) = when {
        device.isAapReady -> palette.signalGreen to stringResource(R.string.podtide_status_aap_ready)
        device.isAudioConnected && device.aapFailureReason.isPhoneStackUnsupported ->
            palette.teal to stringResource(R.string.podtide_status_standard_mode)
        device.isAudioConnected && device.aapFailureReason.isChannelContention ->
            palette.amber to stringResource(R.string.podtide_status_channel_occupied)
        device.isAudioConnected -> palette.accent to stringResource(R.string.podtide_status_audio_reading_control)
        device.hasLiveBle -> palette.teal to stringResource(R.string.podtide_status_ble_nearby)
        else -> palette.tertiaryInk to stringResource(R.string.podtide_status_cached)
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = if (onToggleDetails != null) {
            Modifier
                .clip(RoundedCornerShape(100.dp))
                .clickable(onClick = onToggleDetails)
                .padding(vertical = 2.dp, horizontal = 2.dp)
        } else {
            Modifier
        },
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = "$modelText · $statusText",
            style = MaterialTheme.typography.labelMedium,
            color = palette.secondaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (onToggleDetails != null) {
            Icon(
                imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = palette.tertiaryInk,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChannelStatusDetailsBar(
    device: PodDevice,
    now: Instant,
    onRefreshStatus: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val audioOk = device.isAudioConnected
    val bleOk = device.hasLiveBle
    val aapReady = device.isAapReady
    val aapWaiting = device.isAudioConnected && !aapReady &&
        (device.aapStage == AapStage.OPENING || device.aapStage == AapStage.HANDSHAKING)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = AppleCardMetrics.SmallShape,
        color = if (palette.isDark) palette.recessedTrack else Color(0xFFF5F5FA),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ChannelBadge(
                    label = stringResource(R.string.podtide_status_audio_channel_connected),
                    state = stringResource(if (audioOk) R.string.podtide_channel_on else R.string.podtide_channel_off),
                    tint = if (audioOk) palette.signalGreen else palette.tertiaryInk,
                )
                ChannelBadge(
                    label = stringResource(R.string.podtide_status_ble_channel_label),
                    state = stringResource(if (bleOk) R.string.podtide_channel_on else R.string.podtide_channel_off),
                    tint = if (bleOk) palette.teal else palette.tertiaryInk,
                )
                ChannelBadge(
                    label = stringResource(R.string.podtide_status_aap_channel_label),
                    state = stringResource(
                        when {
                            aapReady -> R.string.podtide_channel_on
                            aapWaiting -> R.string.podtide_channel_waiting
                            else -> R.string.podtide_channel_off
                        }
                    ),
                    tint = when {
                        aapReady -> palette.signalGreen
                        aapWaiting -> palette.accent
                        else -> palette.amber
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val updated = device.lastSeenFormatted(now)
                if (updated.isNotBlank()) {
                    Text(
                        text = updated,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryInk,
                    )
                } else {
                    Spacer(Modifier.width(1.dp))
                }
                if (onRefreshStatus != null && (device.isAudioConnected || device.isAapConnected)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .clickable(onClick = onRefreshStatus)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.podtide_refresh_status),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelBadge(
    label: String,
    state: String,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(tint),
        )
        Text(
            text = "$label · $state",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = tint,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ApplePodBatteryTile(
    label: String,
    iconRes: Int,
    mirrorIcon: Boolean,
    batteryPercent: Float,
    reading: BatteryReading?,
    chargingState: AapPodState.ChargingState?,
    isInEar: Boolean,
    showEarDetection: Boolean,
    isMicrophone: Boolean,
    showMicrophone: Boolean,
    timeRemaining: String?,
    untilCharged: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = AppleTokens.palette
    val tier = batteryTier(batteryPercent)
    val isKnown = tier != BatteryTier.UNKNOWN
    val isHistoricalSlot = reading?.isHistorical == true
    val animatedProgress by animateFloatAsState(
        targetValue = batteryProgress(batteryPercent),
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "applePodBatteryProgress",
    )
    val fillColor = when (tier) {
        BatteryTier.CRITICAL -> palette.coral
        BatteryTier.WARN -> palette.amber
        BatteryTier.GOOD -> palette.signalGreen
        BatteryTier.UNKNOWN -> palette.tertiaryInk
    }

    Surface(
        modifier = modifier
            .batteryTierState(tier)
            .then(if (isHistoricalSlot) Modifier.alpha(0.76f) else Modifier),
        shape = AppleCardMetrics.InnerShape,
        color = if (palette.isDark) palette.recessedTrack else Color(0xFFF6F6FA),
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Image(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    modifier = Modifier
                        .size(30.dp)
                        .graphicsLayer { scaleX = if (mirrorIcon) -1f else 1f },
                    contentScale = if (iconRes == R.drawable.popup_pro_earbud) ContentScale.Crop else ContentScale.Fit,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = palette.secondaryInk,
                )
            }

            Spacer(Modifier.height(6.dp))

            Text(
                text = formatBatteryPercent(context, batteryPercent),
                style = AppleTypography.BatteryNumber,
                color = tier.textColorOrNull() ?: if (isKnown) palette.primaryInk else palette.secondaryInk,
            )

            Spacer(Modifier.height(6.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(100.dp))
                    .background(if (palette.isDark) Color(0xFF3A3A3D) else Color(0xFFE2E2E8)),
            ) {
                if (isKnown) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedProgress.coerceIn(0.03f, 1f))
                            .height(5.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(fillColor),
                    )
                }
            }

            if (timeRemaining != null) {
                Spacer(Modifier.height(5.dp))
                Text(
                    text = timeRemaining,
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = palette.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val hasBadges = chargingState == AapPodState.ChargingState.CHARGING ||
                chargingState == AapPodState.ChargingState.CHARGING_OPTIMIZED ||
                (showEarDetection && isInEar) ||
                (showMicrophone && isMicrophone) ||
                isHistoricalSlot

            if (hasBadges) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    when (chargingState) {
                        AapPodState.ChargingState.CHARGING_OPTIMIZED -> MicroStatusTag(
                            icon = Icons.Rounded.BatteryChargingFull,
                            text = stringResource(R.string.pods_charging_optimized_label),
                            tint = palette.signalGreen,
                        )
                        AapPodState.ChargingState.CHARGING -> MicroStatusTag(
                            icon = Icons.Rounded.BatteryChargingFull,
                            text = untilCharged?.let { "${stringResource(R.string.pods_charging_label)} · $it" }
                                ?: stringResource(R.string.pods_charging_label),
                            tint = palette.signalGreen,
                        )
                        else -> Unit
                    }
                    if (showEarDetection && isInEar) {
                        MicroStatusTag(
                            icon = Icons.Rounded.Hearing,
                            text = stringResource(R.string.pods_inear_label),
                            tint = palette.accent,
                        )
                    }
                    if (showMicrophone && isMicrophone) {
                        MicroStatusTag(
                            icon = Icons.Rounded.Mic,
                            text = stringResource(R.string.pods_microphone_label),
                            tint = palette.secondaryInk,
                        )
                    }
                    if (isHistoricalSlot) {
                        MicroTextTag(
                            text = stringResource(R.string.podtide_battery_source_cache),
                            tint = palette.secondaryInk,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MicroTextTag(
    text: String,
    tint: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

@Composable
private fun MicroStatusTag(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(11.dp),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
            fontWeight = FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppleCaseBatteryStrip(
    device: PodDevice,
    caseReading: BatteryReading?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val palette = AppleTokens.palette
    val tier = batteryTier(device.batteryCase)
    val isKnown = tier != BatteryTier.UNKNOWN
    val progress by animateFloatAsState(
        targetValue = batteryProgress(device.batteryCase),
        animationSpec = tween(550, easing = FastOutSlowInEasing),
        label = "appleCaseBatteryProgress",
    )
    val fillColor = when (tier) {
        BatteryTier.CRITICAL -> palette.coral
        BatteryTier.WARN -> palette.amber
        BatteryTier.GOOD -> palette.signalGreen
        BatteryTier.UNKNOWN -> palette.tertiaryInk
    }
    val charges = caseCharges(device.model.caseSpec, caseReading)

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (caseReading?.isHistorical == true) Modifier.alpha(0.78f) else Modifier),
        shape = AppleCardMetrics.SmallShape,
        color = if (palette.isDark) palette.recessedTrack else Color(0xFFF6F6FA),
        tonalElevation = 0.dp,
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .batteryTierState(tier),
            ) {
                Image(
                    painter = painterResource(device.model.artwork.popupCase),
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.podtide_case_label),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = palette.primaryInk,
                )
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(if (palette.isDark) Color(0xFF3A3A3D) else Color(0xFFE2E2E8)),
                ) {
                    if (isKnown) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceIn(0.03f, 1f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(100.dp))
                                .background(fillColor),
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = formatBatteryPercent(context, device.batteryCase),
                    style = MaterialTheme.typography.titleSmall.tabularNumbers(),
                    fontWeight = FontWeight.SemiBold,
                    color = tier.textColorOrNull() ?: if (isKnown) palette.primaryInk else palette.secondaryInk,
                )
            }

            val caseCharging = device.caseChargingState
                ?: device.isCaseCharging?.let { if (it) AapPodState.ChargingState.CHARGING else null }
            val lidState = device.caseLidState
            val showSubRow = charges != null ||
                caseCharging == AapPodState.ChargingState.CHARGING ||
                caseCharging == AapPodState.ChargingState.CHARGING_OPTIMIZED ||
                lidState == LidState.OPEN ||
                lidState == LidState.CLOSED ||
                caseReading?.source == BatterySource.CACHE

            if (showSubRow) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (charges != null) {
                        CaseChargesLine(
                            charges = charges,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        when (caseCharging) {
                            AapPodState.ChargingState.CHARGING_OPTIMIZED -> MicroStatusTag(
                                icon = Icons.Rounded.BatteryChargingFull,
                                text = stringResource(R.string.pods_charging_optimized_label),
                                tint = palette.signalGreen,
                            )
                            AapPodState.ChargingState.CHARGING -> MicroStatusTag(
                                icon = Icons.Rounded.BatteryChargingFull,
                                text = stringResource(R.string.pods_charging_label),
                                tint = palette.signalGreen,
                            )
                            else -> Unit
                        }
                        if (lidState == LidState.OPEN || lidState == LidState.CLOSED) {
                            MicroStatusTag(
                                icon = Icons.Rounded.CheckCircle,
                                text = when (lidState) {
                                    LidState.OPEN -> stringResource(R.string.pods_case_status_open_label)
                                    LidState.CLOSED -> stringResource(R.string.pods_case_status_closed_label)
                                    else -> ""
                                },
                                tint = if (lidState == LidState.OPEN) palette.accent else palette.secondaryInk,
                            )
                        }
                        if (caseReading?.isHistorical == true) {
                            MicroTextTag(
                                text = stringResource(R.string.podtide_battery_source_cache),
                                tint = palette.secondaryInk,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AppleListeningModeCard(
    device: PodDevice,
    onAncModeChange: ((AapSetting.AncMode.Value) -> Unit)?,
    onAdaptiveNoiseChange: ((Int) -> Unit)?,
    onRefreshStatus: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val ancMode = device.ancMode
    val displayModes = device.displayAncModes
    val adaptiveMode = ancMode?.current == AapSetting.AncMode.Value.ADAPTIVE ||
        device.pendingAncMode == AapSetting.AncMode.Value.ADAPTIVE
    val canControl = device.isAapReady && ancMode != null
    val showReloadAction = onRefreshStatus != null && device.isAudioConnected && (
        ancMode == null ||
            device.lastAncOutcome == AapPodState.ControlOutcome.CHANNEL_UNRESPONSIVE ||
            device.lastAncOutcome == AapPodState.ControlOutcome.UNCONFIRMED
        )

    Surface(
        modifier = modifier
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
                .padding(horizontal = 14.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.device_settings_noise_control_label),
                    style = AppleTypography.Title.copy(fontSize = 15.sp, lineHeight = 20.sp),
                    color = palette.secondaryInk,
                )
                if (showReloadAction) {
                    TextButton(
                        onClick = { onRefreshStatus?.invoke() },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = palette.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.podtide_refresh_status),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accent,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))

            // Keep the mode bar visible when hardware supports ANC, with currentMode = null so
            // unknown state never falsely highlights ANC.
            if (displayModes.isNotEmpty()) {
                AncModeSelector(
                    currentMode = ancMode?.current,
                    supportedModes = displayModes,
                    onModeSelected = { onAncModeChange?.invoke(it) },
                    pendingMode = device.pendingAncMode,
                    enabled = canControl,
                    style = AncSelectorStyle.EXPANDED,
                )
            }

            val statusHint: String? = when {
                device.pendingAncMode != null -> stringResource(
                    R.string.anc_mode_waiting_confirm,
                    stringResource(device.pendingAncMode!!.shortLabelRes()),
                )
                ancMode == null && device.isModeChaseExhausted ->
                    stringResource(R.string.anc_mode_not_received_retry_hint)
                ancMode == null -> stringResource(
                    when {
                        device.aapStage == AapStage.NOT_CONNECTED -> R.string.noise_control_waiting_system
                        device.aapStage == AapStage.READY -> R.string.noise_control_waiting_state
                        device.aapFailureReason.isPhoneStackUnsupported -> R.string.noise_control_channel_phone_unsupported
                        device.aapFailureReason.isChannelContention -> R.string.noise_control_channel_occupied
                        device.aapStage == AapStage.NO_SESSION -> R.string.noise_control_channel_failed
                        else -> R.string.noise_control_waiting_channel
                    }
                )
                device.lastAncOutcome == AapPodState.ControlOutcome.CHANNEL_UNRESPONSIVE ->
                    stringResource(R.string.anc_channel_unresponsive_message)
                device.lastAncOutcome == AapPodState.ControlOutcome.REJECTED ->
                    stringResource(R.string.device_settings_anc_off_rejected_message)
                device.lastAncOutcome == AapPodState.ControlOutcome.UNCONFIRMED ->
                    stringResource(R.string.anc_mode_not_confirmed_message)
                else -> null
            }

            if (statusHint != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryInk,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                )
            }

            AnimatedVisibility(
                visible = device.hasAdaptiveAudioNoise && adaptiveMode,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 4.dp)) {
                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(thickness = 0.5.dp, color = palette.separator)
                    Spacer(Modifier.height(14.dp))
                    AdaptiveNoiseControl(
                        level = device.adaptiveAudioNoise?.level ?: 50,
                        enabled = device.isAapReady,
                        onLevelChange = { onAdaptiveNoiseChange?.invoke(it) },
                        deviceKey = device.profileId ?: device.address,
                    )
                }
            }
        }
    }
}

@Composable
private fun CaseChargesLine(
    charges: CaseCharges,
    modifier: Modifier = Modifier,
) {
    val text = when (charges.display) {
        CaseCharges.Display.EMPTY -> stringResource(R.string.battery_case_charges_empty)
        CaseCharges.Display.LESS_THAN_ONE -> stringResource(R.string.battery_case_charges_less_than_one)
        CaseCharges.Display.UNCERTAIN -> stringResource(R.string.battery_case_charges_uncertain)
        CaseCharges.Display.AT_LEAST -> pluralStringResource(
            R.plurals.battery_case_charges_at_least,
            charges.count,
            charges.count,
        )
        CaseCharges.Display.APPROXIMATE -> pluralStringResource(
            R.plurals.battery_case_charges_approx,
            charges.count,
            charges.count,
        )
    }
    val state = when (charges.adequacy) {
        CaseCharges.Adequacy.ENOUGH -> stringResource(R.string.battery_case_charges_state_enough_cd)
        CaseCharges.Adequacy.NOT_ENOUGH -> stringResource(R.string.battery_case_charges_state_not_enough_cd)
        CaseCharges.Adequacy.UNCERTAIN -> stringResource(R.string.battery_case_charges_state_uncertain_cd)
    }
    val color = when (charges.adequacy) {
        CaseCharges.Adequacy.ENOUGH -> LocalBatteryColors.current.positiveText
        CaseCharges.Adequacy.NOT_ENOUGH -> LocalBatteryColors.current.warnText
        CaseCharges.Adequacy.UNCERTAIN -> AppleTokens.palette.secondaryInk
    }

    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        textAlign = TextAlign.Start,
        modifier = modifier.semantics { stateDescription = state },
    )
}

@Preview2
@Composable
private fun DualPodsCardFullPreview() = PreviewWrapper {
    DualPodsCard(
        device = MockPodDataProvider.dualPodFullyLoaded(),
        showDebug = false,
        now = SystemTimeSource.now(),
        isPro = true,
        batteryEstimate = BatteryEstimate(
            left = BatteryEstimate.Pod(minutesRemaining = 135, fractionPerHour = 0.18f, source = BatteryEstimate.Source.LIVE),
            right = BatteryEstimate.Pod(minutesRemaining = 122, fractionPerHour = 0.20f, source = BatteryEstimate.Source.LIVE),
        ),
        onDeviceSettings = {},
        onRefreshStatus = {},
    )
}
