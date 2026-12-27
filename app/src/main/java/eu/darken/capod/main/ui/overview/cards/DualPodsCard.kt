package eu.darken.capod.main.ui.overview.cards

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import eu.darken.capod.common.appleui.appleCardChrome
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.theming.LocalBatteryColors
import eu.darken.capod.main.ui.components.shortLabelRes
import eu.darken.capod.main.ui.overview.cards.components.AdaptiveNoiseControl
import eu.darken.capod.main.ui.overview.cards.components.AncModeSelector
import eu.darken.capod.main.ui.overview.cards.components.AncSelectorStyle
import eu.darken.capod.main.ui.overview.cards.components.BatteryRing
import eu.darken.capod.main.ui.overview.cards.components.CompactBatterySummary
import eu.darken.capod.main.ui.overview.cards.components.DebugSection
import eu.darken.capod.main.ui.overview.cards.components.MissingPairedDeviceBanner
import eu.darken.capod.monitor.core.AapStage
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.battery.CaseCharges
import eu.darken.capod.monitor.core.battery.caseCharges
import eu.darken.capod.monitor.core.batteryCaseReading
import eu.darken.capod.monitor.core.batteryLeftReading
import eu.darken.capod.monitor.core.batteryRightReading
import eu.darken.capod.monitor.core.cachedBatteryFormatted
import eu.darken.capod.monitor.core.displayAncModes
import eu.darken.capod.monitor.core.lastSeenFormatted
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import java.time.Instant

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
        val model = device.model
        // Use v1 monochrome vector icons for AirPods; Beats retain their model-specific vector shapes.
        val airPods = when (model.caseIconRes) {
            R.drawable.device_airpods_gen1_case, R.drawable.device_airpods_gen3_case,
            R.drawable.device_airpods_gen4anc_case, R.drawable.device_airpods_pro2_case -> true
            else -> false
        }
        Row(Modifier.fillMaxWidth()) {
            BatteryRing(
                label = stringResource(R.string.popup_left),
                icon = model.leftPodIconRes.takeUnless { airPods } ?: R.drawable.ic_notif_airpod_left,
                reading = device.batteryLeftReading,
                chargingState = device.leftPodChargingState,
                isCharging = device.isLeftPodCharging,
                expanded = expanded,
                estimate = batteryEstimate?.left,
                worn = device.hasEarDetection && device.isLeftInEar == true,
                microphone = device.hasDualMicrophone && device.isLeftPodMicrophone == true,
                modifier = Modifier.weight(1f),
            )
            BatteryRing(
                label = stringResource(R.string.popup_right),
                icon = model.rightPodIconRes.takeUnless { airPods } ?: R.drawable.ic_notif_airpod_right,
                reading = device.batteryRightReading,
                chargingState = device.rightPodChargingState,
                isCharging = device.isRightPodCharging,
                expanded = expanded,
                estimate = batteryEstimate?.right,
                worn = device.hasEarDetection && device.isRightInEar == true,
                microphone = device.hasDualMicrophone && device.isRightPodMicrophone == true,
                modifier = Modifier.weight(1f),
            )
            if (device.hasCase) {
                BatteryRing(
                    label = stringResource(R.string.podtide_case_label),
                    icon = model.caseIconRes.takeUnless { airPods } ?: R.drawable.ic_notif_airpod_case,
                    reading = device.batteryCaseReading,
                    chargingState = device.caseChargingState,
                    isCharging = device.isCaseCharging,
                    expanded = expanded,
                    lid = device.caseLidState,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (device.hasCase) {
            caseCharges(model.caseSpec, device.batteryCaseReading)?.let { charges ->
                CaseChargesLine(charges, Modifier.padding(top = 5.dp))
            }
        }
    }
}

@Composable
internal fun PodOverviewCard(
    device: PodDevice,
    showDebug: Boolean,
    now: Instant,
    isCollapsed: Boolean,
    showCardTitle: Boolean,
    onToggleCollapse: (() -> Unit)?,
    onAncModeChange: ((AapSetting.AncMode.Value) -> Unit)?,
    onAdaptiveNoiseChange: ((Int) -> Unit)?,
    onRefreshStatus: (() -> Unit)?,
    onDeviceSettings: (() -> Unit)?,
    onEditProfile: (() -> Unit)?,
    batteries: @Composable (Boolean) -> Unit,
) {
    val palette = AppleTokens.palette
    var expanded by remember(device.profileId, device.address) { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppleCardMetrics.PageInset),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .appleCardChrome(palette = palette, isHero = true)
                .padding(horizontal = 10.dp)
                .padding(top = 6.dp, bottom = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) batterySection@{
            if (showCardTitle || isCollapsed) {
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .then(if (onToggleCollapse != null) Modifier.clickable(onClick = onToggleCollapse) else Modifier)
                        .padding(horizontal = 8.dp)
                        .padding(top = 6.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = device.label ?: device.getLabel(LocalContext.current),
                        style = AppleTypography.Title,
                        color = palette.primaryInk,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp),
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ConnectionStatusPill(
                        device = device,
                        expanded = expanded,
                        onToggleDetails = if (isCollapsed) null else { { expanded = !expanded } },
                    )
                }
                if (onDeviceSettings != null && device.profileId != null) {
                    Spacer(Modifier.width(4.dp))
                    DeviceControlsButton(onDeviceSettings)
                }
            }
            if (isCollapsed) {
                CompactBatterySummary(device = device)
                return@batterySection
            }
            if (device.profileId != null && !device.hasSelectedPairedDevice && onEditProfile != null) {
                MissingPairedDeviceBanner(onClick = onEditProfile)
            }
            Spacer(Modifier.height(4.dp))
            batteries(expanded)
            if (device.isBatteryCached) {
                val cachedText = device.cachedBatteryFormatted(now)
                if (cachedText.isNotBlank()) {
                    val hasLiveEarbud = listOfNotNull(
                        device.batteryLeftReading,
                        device.batteryRightReading,
                    ).any { !it.isHistorical }
                    val caseOnlyCached = hasLiveEarbud &&
                        device.batteryCaseReading?.isHistorical == true &&
                        device.batteryLeftReading?.isHistorical != true &&
                        device.batteryRightReading?.isHistorical != true
                    val cachedLabelRes = if (caseOnlyCached) {
                        R.string.battery_case_cached_label
                    } else {
                        R.string.battery_cached_label
                    }
                    Text(
                        text = stringResource(cachedLabelRes, cachedText),
                        style = AppleTypography.Caption,
                        color = palette.secondaryInk,
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .background(palette.recessedTrack, RoundedCornerShape(100.dp))
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                    )
                }
            }
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                ChannelStatusDetailsBar(
                    device = device,
                    now = now,
                    onRefreshStatus = onRefreshStatus,
                    modifier = Modifier.padding(top = 10.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        if (!isCollapsed && device.hasAncControl) {
            AppleListeningModeCard(
                device = device,
                onAncModeChange = onAncModeChange,
                onAdaptiveNoiseChange = onAdaptiveNoiseChange,
                onRefreshStatus = onRefreshStatus,
            )
        }
        if (!isCollapsed && showDebug) DebugSection(rawDataHex = device.rawDataHex)
    }
}

@Composable
private fun DeviceControlsButton(onClick: () -> Unit) {
    val palette = AppleTokens.palette
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(
            imageVector = Icons.Rounded.Tune,
            contentDescription = stringResource(R.string.device_settings_open_cd),
            tint = palette.onSoftTintContainer,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(palette.softTintContainer)
                .border(0.75.dp, palette.cardBorder, CircleShape)
                .padding(8.dp),
        )
    }
}

@Composable
internal fun ConnectionStatusPill(
    device: PodDevice,
    expanded: Boolean = false,
    onToggleDetails: (() -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    val fontScale = LocalDensity.current.fontScale
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val (dotColor, statusText) = when {
        device.isAapReady -> palette.signalGreen to stringResource(R.string.podtide_status_aap_ready)
        device.isAudioConnected && device.aapFailureReason.isPhoneStackUnsupported ->
            palette.teal to stringResource(R.string.podtide_status_standard_mode)
        device.isAudioConnected && device.aapFailureReason.isChannelContention ->
            palette.amber to stringResource(R.string.podtide_status_channel_occupied)
        device.isAudioConnected && device.aapStage == AapStage.NO_SESSION ->
            palette.accent to stringResource(R.string.popup_audio_connected)
        device.isAudioConnected -> palette.accent to stringResource(R.string.podtide_status_audio_reading_control)
        device.hasLiveBle -> palette.teal to stringResource(R.string.podtide_status_ble_nearby)
        device.isBatteryCached -> palette.tertiaryInk to stringResource(R.string.podtide_status_cached)
        else -> palette.tertiaryInk to stringResource(R.string.device_settings_not_connected_label)
    }

    val action = stringResource(R.string.device_settings_info_details_label)
    val fullA11y = "${device.model.label}, $statusText"
    val allowWrapStatus = fontScale >= 1.2f || screenWidthDp < 340

    Column(
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppleCardMetrics.SmallShape)
            .then(
                if (onToggleDetails != null) {
                    Modifier.clickable(onClickLabel = action, role = Role.Button, onClick = onToggleDetails)
                } else {
                    Modifier
                }
            )
            .semantics(mergeDescendants = true) {
                contentDescription = fullA11y
            }
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = device.model.label,
            style = AppleTypography.Title.copy(fontSize = 16.sp, lineHeight = 20.sp),
            fontWeight = FontWeight.SemiBold,
            color = palette.primaryInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = statusText,
                style = AppleTypography.Caption,
                color = palette.secondaryInk,
                textAlign = TextAlign.Start,
                maxLines = if (allowWrapStatus) 2 else 1,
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
        color = palette.recessedTrack,
        border = BorderStroke(0.75.dp, palette.cardBorder),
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
                            tint = palette.accentInk,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.podtide_refresh_status),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accentInk,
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
            color = AppleTokens.palette.primaryInk,
        )
    }
}

@Composable
private fun AppleListeningModeCard(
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
    val canControl = device.hasAncControl && device.isAapReady && ancMode != null && onAncModeChange != null
    val showReloadAction = onRefreshStatus != null && device.isAudioConnected && (
        ancMode == null ||
            device.lastAncOutcome == AapPodState.ControlOutcome.CHANNEL_UNRESPONSIVE ||
            device.lastAncOutcome == AapPodState.ControlOutcome.UNCONFIRMED
        )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .appleCardChrome(
                palette = palette,
                elevation = AppleCardMetrics.SecondaryShadowElevation,
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.device_settings_noise_control_label),
                    style = AppleTypography.Body,
                    fontWeight = FontWeight.Medium,
                    color = palette.primaryInk,
                    modifier = Modifier.weight(1f),
                )
                if (showReloadAction) {
                    TextButton(
                        onClick = { onRefreshStatus?.invoke() },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = palette.accentInk,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.podtide_refresh_status),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.accentInk,
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))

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
                        .padding(horizontal = 12.dp),
                )
            }

            AnimatedVisibility(
                visible = device.hasAdaptiveAudioNoise && adaptiveMode,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                    Spacer(Modifier.height(6.dp))
                    AdaptiveNoiseControl(
                        level = device.adaptiveAudioNoise?.level ?: 50,
                        enabled = device.isAapReady && onAdaptiveNoiseChange != null,
                        onLevelChange = { onAdaptiveNoiseChange?.invoke(it) },
                        showDescription = false,
                        deviceKey = device.profileId ?: device.address,
                    )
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
        textAlign = TextAlign.Center,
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
