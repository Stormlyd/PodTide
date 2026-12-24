package eu.darken.capod.main.ui.quickpanel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleTypography
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.rememberSliderHapticTracker
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.main.ui.components.shortLabelRes
import eu.darken.capod.main.ui.overview.cards.components.AdaptiveNoiseControl
import eu.darken.capod.main.ui.overview.cards.components.AncModeSelector
import eu.darken.capod.main.ui.overview.cards.components.AncSelectorStyle
import eu.darken.capod.monitor.core.AapStage
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.displayAncModes
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.artwork
import eu.darken.capod.pods.core.apple.ble.formatBatteryPercent
import eu.darken.capod.pods.core.apple.ble.isKnownBattery
import eu.darken.capod.profiles.core.ProfileId
import kotlin.math.roundToInt

/**
 * Centered LibrePods-style frosted-glass Quick Control Panel.
 *
 * Layout:
 * 1. Top header: AirPods photo, device name, L / Case / R battery pills, concise status, Reload button.
 * 2. Noise control section: reused [AncModeSelector] (EXPANDED, darkGlass) + conditional Adaptive slider.
 *    (Spatial Audio is deliberately omitted because PodTide does not provide a spatial audio DSP path.)
 * 3. Horizontal media volume pill bar with music-note icon and route-safety guard.
 * 4. Full-width "More Settings" pill navigating straight to the pinned device's configuration.
 */
@Composable
fun QuickControlPanel(
    state: QuickControlViewModel.State,
    blurEnabled: Boolean,
    onAncModeSelected: (AapSetting.AncMode.Value) -> Unit,
    onAdaptiveNoiseChange: (Int) -> Unit,
    onVolumeFractionChange: (Float) -> Unit,
    onReload: () -> Unit,
    onSelectProfile: (ProfileId) -> Unit,
    onMoreSettings: (ProfileId?) -> Unit,
    onDismiss: () -> Unit,
) {
    val panelSurface = if (blurEnabled) Color(0xCC1E1F24) else Color(0xF01C1D22)
    val panelBorder = Color.White.copy(alpha = 0.14f)
    val innerBlockBg = Color.White.copy(alpha = 0.08f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (blurEnabled) 0.24f else 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .clip(AppleCardMetrics.OuterShape)
                .border(1.dp, panelBorder, AppleCardMetrics.OuterShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            shape = AppleCardMetrics.OuterShape,
            color = panelSurface,
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (val res = state.resolution) {
                    QuickControlViewModel.TargetResolution.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                color = Color.White,
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 2.5.dp,
                            )
                        }
                    }

                    is QuickControlViewModel.TargetResolution.SelectionRequired -> {
                        DevicePickerContent(
                            candidates = res.candidates,
                            innerBlockBg = innerBlockBg,
                            onSelectProfile = onSelectProfile,
                            onDismiss = onDismiss,
                        )
                    }

                    is QuickControlViewModel.TargetResolution.TargetUnavailable -> {
                        UnavailableContent(
                            label = res.label,
                            otherCandidates = res.otherCandidates,
                            innerBlockBg = innerBlockBg,
                            onSelectProfile = onSelectProfile,
                            onMoreSettings = { onMoreSettings(res.requestedProfileId) },
                            onDismiss = onDismiss,
                        )
                    }

                    is QuickControlViewModel.TargetResolution.Pinned -> {
                        PinnedDeviceContent(
                            device = res.device,
                            profileId = res.profileId,
                            state = state,
                            innerBlockBg = innerBlockBg,
                            onAncModeSelected = onAncModeSelected,
                            onAdaptiveNoiseChange = onAdaptiveNoiseChange,
                            onVolumeFractionChange = onVolumeFractionChange,
                            onReload = onReload,
                            onMoreSettings = onMoreSettings,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PinnedDeviceContent(
    device: PodDevice,
    profileId: ProfileId?,
    state: QuickControlViewModel.State,
    innerBlockBg: Color,
    onAncModeSelected: (AapSetting.AncMode.Value) -> Unit,
    onAdaptiveNoiseChange: (Int) -> Unit,
    onVolumeFractionChange: (Float) -> Unit,
    onReload: () -> Unit,
    onMoreSettings: (ProfileId?) -> Unit,
) {
    val context = LocalContext.current
    val hapticView = currentHapticView()
    val deviceName = device.deviceInfo?.name?.takeIf { it.isNotBlank() }
        ?: device.label?.takeIf { it.isNotBlank() }
        ?: device.getLabel(context)

    val (dotColor, statusText) = when {
        device.isAapReady -> Color(0xFF30D158) to stringResource(R.string.podtide_status_aap_ready)
        device.isAudioConnected && device.aapFailureReason.isPhoneStackUnsupported ->
            Color(0xFF40C8E0) to stringResource(R.string.podtide_status_standard_mode)
        device.isAudioConnected && device.aapFailureReason.isChannelContention ->
            Color(0xFFFF9F0A) to stringResource(R.string.podtide_status_channel_occupied)
        device.isAudioConnected -> Color(0xFF0A84FF) to stringResource(R.string.podtide_status_audio_reading_control)
        device.hasLiveBle -> Color(0xFF40C8E0) to stringResource(R.string.podtide_status_ble_nearby)
        else -> Color(0xFF8E8E93) to stringResource(R.string.podtide_status_cached)
    }

    // 1. Top Header: Hero artwork + Name + Status + Battery strip + Reload
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(device.model.artwork.hero),
            contentDescription = null,
            modifier = Modifier
                .size(50.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .padding(4.dp),
            contentScale = ContentScale.Fit,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = deviceName,
                style = AppleTypography.Title.copy(fontSize = 18.sp),
                color = Color.White,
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
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            if (state.isReloading) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(18.dp),
                )
            } else {
                IconButton(onClick = {
                    PodTideHaptics.tap(hapticView)
                    onReload()
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.quick_panel_reload_cd),
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }
    }

    // Compact L / Case / R battery pills (tabular figures)
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (device.hasDualPods) {
            QuickBatteryPill(
                label = stringResource(R.string.pods_left_label_short),
                percentText = formatBatteryPercent(context, device.batteryLeft),
                known = isKnownBattery(device.batteryLeft),
                charging = device.isLeftPodCharging == true,
            )
            if (device.hasCase) {
                QuickBatteryPill(
                    label = stringResource(R.string.pods_case_label_short),
                    percentText = formatBatteryPercent(context, device.batteryCase),
                    known = isKnownBattery(device.batteryCase),
                    charging = device.isCaseCharging == true,
                )
            }
            QuickBatteryPill(
                label = stringResource(R.string.pods_right_label_short),
                percentText = formatBatteryPercent(context, device.batteryRight),
                known = isKnownBattery(device.batteryRight),
                charging = device.isRightPodCharging == true,
            )
        } else {
            QuickBatteryPill(
                label = device.model.label,
                percentText = formatBatteryPercent(context, device.batteryHeadset),
                known = isKnownBattery(device.batteryHeadset),
                charging = device.isHeadsetBeingCharged == true,
            )
        }
    }

    // 2. Noise Control Section (reuses AncModeSelector EXPANDED + darkGlass)
    val ancMode = device.ancMode
    val displayModes = device.displayAncModes
    val adaptiveMode = ancMode?.current == AapSetting.AncMode.Value.ADAPTIVE ||
        device.pendingAncMode == AapSetting.AncMode.Value.ADAPTIVE

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppleCardMetrics.InnerShape)
            .background(innerBlockBg)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.device_settings_noise_control_label),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.78f),
            modifier = Modifier.padding(horizontal = 4.dp),
        )

        if (!device.hasAncControl) {
            Text(
                text = stringResource(R.string.quick_panel_no_anc_support),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        } else {
            if (displayModes.isNotEmpty()) {
                AncModeSelector(
                    currentMode = ancMode?.current,
                    supportedModes = displayModes,
                    onModeSelected = onAncModeSelected,
                    pendingMode = device.pendingAncMode,
                    enabled = device.isAapReady && ancMode != null,
                    style = AncSelectorStyle.EXPANDED,
                    darkGlass = true,
                )
            }

            val hint: String? = when {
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

            if (hint != null) {
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.70f),
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }

            AnimatedVisibility(
                visible = device.hasAdaptiveAudioNoise && adaptiveMode,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                AdaptiveNoiseControl(
                    level = device.adaptiveAudioNoise?.level ?: 50,
                    enabled = device.isAapReady,
                    onLevelChange = onAdaptiveNoiseChange,
                    showHeader = true,
                    showDescription = false,
                    deviceKey = device.profileId ?: device.address,
                    darkGlass = true,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp, end = 4.dp),
                )
            }
        }
    }

    // 3. Horizontal Media Volume Bar (synced with STREAM_MUSIC + route-safety guard)
    QuickVolumeCard(
        volumePercent = state.volumePercent,
        volumeFraction = state.volumeFraction,
        routeSafe = state.routeSafe,
        routeChangedNotice = state.routeChangedNotice,
        innerBlockBg = innerBlockBg,
        onVolumeFractionChange = onVolumeFractionChange,
    )

    // 4. Footer: Full-width "More Settings" pill
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable {
                PodTideHaptics.tap(hapticView)
                onMoreSettings(profileId)
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Tune,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = stringResource(R.string.quick_panel_more_settings),
                style = AppleTypography.Title.copy(fontSize = 15.sp),
                color = Color.White,
            )
        }
    }
}

@Composable
private fun QuickBatteryPill(
    label: String,
    percentText: String,
    known: Boolean,
    charging: Boolean,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.68f),
        )
        Text(
            text = percentText,
            style = MaterialTheme.typography.labelLarge.tabularNumbers(),
            fontWeight = FontWeight.SemiBold,
            color = if (known) Color.White else Color.White.copy(alpha = 0.50f),
        )
        if (charging) {
            Icon(
                imageVector = Icons.Rounded.BatteryChargingFull,
                contentDescription = null,
                tint = Color(0xFF30D158),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun QuickVolumeCard(
    volumePercent: Int,
    volumeFraction: Float,
    routeSafe: Boolean,
    routeChangedNotice: Boolean,
    innerBlockBg: Color,
    onVolumeFractionChange: (Float) -> Unit,
) {
    val hapticView = currentHapticView()
    var widthPx by remember { mutableFloatStateOf(1f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(volumeFraction) }
    val displayFraction = if (isDragging) dragFraction else volumeFraction
    val displayPercent = if (isDragging) (dragFraction * 100f).roundToInt().coerceIn(0, 100) else volumePercent
    val sliderHaptics = rememberSliderHapticTracker(initialValue = volumePercent, tickStep = 5, anchors = setOf(0, 50, 100))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppleCardMetrics.InnerShape)
            .background(innerBlockBg)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.quick_panel_volume_label),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = Color.White.copy(alpha = 0.78f),
            )
            Text(
                text = "$displayPercent%",
                style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                fontWeight = FontWeight.SemiBold,
                color = if (routeSafe) Color.White else Color.White.copy(alpha = 0.50f),
            )
        }

        // Horizontal pill volume bar matching LibrePods-style white filled capsule
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .alpha(if (routeSafe) 1f else 0.45f)
                .clip(RoundedCornerShape(16.dp))
                .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(routeSafe) {
                    if (!routeSafe) return@pointerInput
                    detectTapGestures { offset ->
                        val next = (offset.x / widthPx).coerceIn(0f, 1f)
                        sliderHaptics.onValueChanged(hapticView, (next * 100f).roundToInt())
                        onVolumeFractionChange(next)
                    }
                }
                .pointerInput(routeSafe) {
                    if (!routeSafe) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            val next = (offset.x / widthPx).coerceIn(0f, 1f)
                            dragFraction = next
                            sliderHaptics.onValueChanged(hapticView, (next * 100f).roundToInt())
                            onVolumeFractionChange(next)
                        },
                        onDragEnd = {
                            isDragging = false
                        },
                        onDragCancel = {
                            isDragging = false
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val next = (change.position.x / widthPx).coerceIn(0f, 1f)
                            dragFraction = next
                            sliderHaptics.onValueChanged(hapticView, (next * 100f).roundToInt())
                            onVolumeFractionChange(next)
                        },
                    )
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.16f),
                    size = size,
                    cornerRadius = r,
                )
                val fillW = (size.width * displayFraction.coerceIn(0f, 1f))
                if (fillW > 0.5f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.94f),
                        size = Size(fillW, size.height),
                        cornerRadius = r,
                    )
                }
            }
            val iconColor = if (displayFraction >= 0.12f) Color(0xFF141416) else Color.White.copy(alpha = 0.85f)
            Icon(
                imageVector = if (displayPercent == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = iconColor,
                modifier = Modifier
                    .padding(start = 14.dp)
                    .size(20.dp),
            )
        }

        if (routeChangedNotice || !routeSafe) {
            Text(
                text = stringResource(R.string.quick_panel_volume_route_changed),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFF9F0A),
            )
        }
    }
}

@Composable
private fun DevicePickerContent(
    candidates: List<QuickControlViewModel.TargetCandidate>,
    innerBlockBg: Color,
    onSelectProfile: (ProfileId) -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = stringResource(R.string.quick_panel_select_device_title),
            style = AppleTypography.Title,
            color = Color.White,
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.quick_panel_close_cd),
                tint = Color.White.copy(alpha = 0.72f),
            )
        }
    }
    Text(
        text = stringResource(R.string.quick_panel_select_device_body),
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.72f),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        candidates.forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(AppleCardMetrics.SmallShape)
                    .background(innerBlockBg)
                    .clickable { onSelectProfile(item.profileId) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(item.model.artwork.hero),
                    contentDescription = null,
                    modifier = Modifier.size(38.dp),
                    contentScale = ContentScale.Fit,
                )
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.label,
                        style = AppleTypography.Title.copy(fontSize = 15.sp),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (item.isAapReady) {
                            stringResource(R.string.podtide_status_aap_ready)
                        } else if (item.isAudioConnected) {
                            stringResource(R.string.podtide_status_audio_reading_control)
                        } else {
                            stringResource(R.string.podtide_status_cached)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }
            }
        }
    }
}

@Composable
private fun UnavailableContent(
    label: String?,
    otherCandidates: List<QuickControlViewModel.TargetCandidate>,
    innerBlockBg: Color,
    onSelectProfile: (ProfileId) -> Unit,
    onMoreSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label ?: stringResource(R.string.quick_panel_title),
            style = AppleTypography.Title,
            color = Color.White,
        )
        IconButton(onClick = onDismiss) {
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = stringResource(R.string.quick_panel_close_cd),
                tint = Color.White.copy(alpha = 0.72f),
            )
        }
    }
    Text(
        text = stringResource(R.string.quick_panel_target_unavailable),
        style = MaterialTheme.typography.bodySmall,
        color = Color.White.copy(alpha = 0.72f),
    )
    if (otherCandidates.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            otherCandidates.forEach { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(AppleCardMetrics.SmallShape)
                        .background(innerBlockBg)
                        .clickable { onSelectProfile(item.profileId) }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(
                        painter = painterResource(item.model.artwork.hero),
                        contentDescription = null,
                        modifier = Modifier.size(34.dp),
                        contentScale = ContentScale.Fit,
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = item.label,
                        style = AppleTypography.Title.copy(fontSize = 15.sp),
                        color = Color.White,
                    )
                }
            }
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onMoreSettings),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(R.string.quick_panel_more_settings),
            style = AppleTypography.Title.copy(fontSize = 15.sp),
            color = Color.White,
        )
    }
}

@Preview2
@Composable
private fun QuickControlPanelReadyPreview() = PreviewWrapper {
    val device = MockPodDataProvider.dualPodFullyLoaded()
    QuickControlPanel(
        state = QuickControlViewModel.State(
            resolution = QuickControlViewModel.TargetResolution.Pinned(device, device.profileId),
            volumeIndex = 11,
            maxVolumeIndex = 15,
            routeSafe = true,
        ),
        blurEnabled = false,
        onAncModeSelected = {},
        onAdaptiveNoiseChange = {},
        onVolumeFractionChange = {},
        onReload = {},
        onSelectProfile = {},
        onMoreSettings = {},
        onDismiss = {},
    )
}
