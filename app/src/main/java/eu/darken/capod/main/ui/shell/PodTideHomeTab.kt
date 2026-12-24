package eu.darken.capod.main.ui.shell

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LocationSearching
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import eu.darken.capod.R
import eu.darken.capod.common.BuildConfigWrap
import eu.darken.capod.common.appleui.AppleIconBadge
import eu.darken.capod.common.appleui.ApplePageHeader
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.rememberSliderHapticTracker
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.permissions.Permission
import eu.darken.capod.main.core.sound.SoundLevelMeter
import eu.darken.capod.main.core.sound.SoundLevelReading
import eu.darken.capod.main.ui.devicesettings.cards.CustomEqBody
import eu.darken.capod.main.ui.overview.OverviewViewModel
import eu.darken.capod.main.ui.overview.cards.BackgroundMonitoringOffCard
import eu.darken.capod.main.ui.overview.cards.BluetoothDisabledCard
import eu.darken.capod.main.ui.overview.cards.DualPodsCard
import eu.darken.capod.main.ui.overview.cards.MonitoringActiveCard
import eu.darken.capod.main.ui.overview.cards.NoProfilesCard
import eu.darken.capod.main.ui.overview.cards.PermissionCard
import eu.darken.capod.main.ui.overview.cards.RecoveringConnectionCard
import eu.darken.capod.main.ui.overview.cards.ReviewCard
import eu.darken.capod.main.ui.overview.cards.SinglePodsCard
import eu.darken.capod.main.ui.overview.cards.TroubleshootSuggestionCard
import eu.darken.capod.main.ui.overview.cards.UnknownPodDeviceCard
import eu.darken.capod.main.ui.overview.cards.UnmatchedDevicesCard
import eu.darken.capod.main.ui.overview.profiledDeviceKey
import eu.darken.capod.main.ui.overview.unmatchedDeviceKey
import eu.darken.capod.monitor.core.CustomEqSupport
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import kotlin.math.roundToInt

/**
 * Tab 1 — Earbuds (Home Stage).
 * Clean Apple hardware companion workspace:
 * - Minimal header + device selector pills (no cluttered CAPod TopAppBar)
 * - Hero AirPods stage + tabular battery deck + floating-pill listening mode + iOS 18 Adaptive Audio slider
 * - 2x2 Apple Control Center Quick Grid (Conversation Awareness, EQ Sheet, Sound Level Sheet, Heart Rate / Head Pose / Find)
 */
@Composable
fun PodTideHomeTab(
    state: OverviewViewModel.State,
    selectedProfileId: String?,
    onSelectProfile: (String) -> Unit,
    isForceConnecting: Boolean,
    soundLevelReading: SoundLevelReading?,
    soundLevelMeasuring: Boolean,
    soundLevelError: String?,
    soundCalibration: Int,
    onStartSoundLevel: () -> Unit,
    onStopSoundLevel: () -> Unit,
    onSoundCalibrationChange: (Int) -> Unit,
    onRequestPermission: (Permission) -> Unit,
    onBluetoothSettings: () -> Unit,
    onManageDevices: () -> Unit,
    onAddDevice: () -> Unit,
    onTroubleShooter: () -> Unit,
    onUpgrade: () -> Unit,
    onToggleUnmatched: () -> Unit,
    onAncModeChange: (PodDevice, AapSetting.AncMode.Value) -> Unit,
    onAdaptiveNoiseChange: (PodDevice, Int) -> Unit,
    onConversationalAwarenessChange: (PodDevice, Boolean) -> Unit,
    onCustomEqApply: (AapSetting.CustomEq) -> Unit,
    onForceConnect: () -> Unit,
    onOpenControlsTab: () -> Unit,
    onEditProfile: (PodDevice) -> Unit,
    onSetupPairedDevice: () -> Unit,
    onHeartRateClick: (String) -> Unit,
    onHeadPreviewClick: (String) -> Unit,
    onFindAirPodsClick: () -> Unit,
    onReviewNow: (() -> Unit)?,
    onReviewDismiss: () -> Unit,
    bottomContentPadding: PaddingValues,
    isRefreshing: Boolean = false,
    onRetryAap: ((PodDevice) -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    val haptics = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Never keep phone mic running when leaving foreground.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) onStopSoundLevel()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showEqSheet by remember { mutableStateOf(false) }
    var showSoundSheet by remember { mutableStateOf(false) }

    val activeDevice: PodDevice? = remember(state.visibleProfiledDevices, selectedProfileId) {
        state.visibleProfiledDevices.firstOrNull { it.profileId == selectedProfileId }
            ?: state.visibleProfiledDevices.firstOrNull()
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = { activeDevice?.let { onRetryAap?.invoke(it) } },
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas)
            .statusBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = 4.dp,
                bottom = bottomContentPadding.calculateBottomPadding() + 92.dp,
            ),
        ) {
        // 1. Apple Large Header
        item(key = "home_header") {
            ApplePageHeader(
                title = activeDevice?.label ?: stringResource(R.string.app_name),
                subtitle = if (activeDevice != null) {
                    activeDevice.model.label
                } else {
                    stringResource(R.string.podtide_tab_earbuds)
                },
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val btState = state.bluetoothIconState
                        if (btState != OverviewViewModel.BluetoothIconState.HIDDEN) {
                            CircularHeaderAction(
                                icon = when (btState) {
                                    OverviewViewModel.BluetoothIconState.DISABLED -> Icons.Rounded.BluetoothDisabled
                                    OverviewViewModel.BluetoothIconState.CONNECTED -> Icons.Rounded.BluetoothConnected
                                    else -> Icons.Rounded.Bluetooth
                                },
                                tint = when (btState) {
                                    OverviewViewModel.BluetoothIconState.DISABLED -> palette.coral
                                    OverviewViewModel.BluetoothIconState.CONNECTED -> palette.accent
                                    else -> palette.primaryInk
                                },
                                cd = stringResource(
                                    when (btState) {
                                        OverviewViewModel.BluetoothIconState.DISABLED -> R.string.overview_bluetooth_disabled_icon_cd
                                        OverviewViewModel.BluetoothIconState.CONNECTED -> R.string.overview_bluetooth_connected_icon_cd
                                        else -> R.string.overview_bluetooth_nearby_icon_cd
                                    }
                                ),
                                onClick = onBluetoothSettings,
                            )
                        }
                        CircularHeaderAction(
                            icon = Icons.Rounded.Add,
                            tint = palette.primaryInk,
                            cd = stringResource(R.string.podtide_add_device),
                            onClick = if (state.profiles.isEmpty()) onAddDevice else onManageDevices,
                        )
                    }
                },
            )
        }

        // 2. Multi-device pill switcher (only when 2+ profiles exist)
        if (state.profiles.size > 1) {
            item(key = "device_switcher") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    state.profiles.forEach { profile ->
                        val isSelected = (selectedProfileId ?: activeDevice?.profileId) == profile.id
                        Surface(
                            shape = RoundedCornerShape(100.dp),
                            color = if (isSelected) palette.accent else palette.cardSurface,
                            tonalElevation = 0.dp,
                            modifier = Modifier.clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectProfile(profile.id)
                            },
                        ) {
                            Text(
                                text = profile.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (isSelected) Color.White else palette.primaryInk,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // 3. Actionable banners (Permissions, Bluetooth disabled, No profiles)
        items(
            items = state.permissions.sortedByDescending { it.isScanBlocking },
            key = { it.permissionId },
        ) { permission ->
            PermissionCard(
                permission = permission,
                onRequest = onRequestPermission,
            )
        }

        if (!state.isBluetoothEnabled && !state.isScanBlocked) {
            item(key = "bluetooth_disabled") {
                BluetoothDisabledCard()
            }
        }

        if (state.profiles.isEmpty() && !state.isScanBlocked && state.isBluetoothEnabled) {
            item(key = "no_profiles") {
                NoProfilesCard(onManageDevices = onManageDevices)
            }
        }

        if (state.showReviewCard) {
            item(key = "review") {
                ReviewCard(
                    onReview = onReviewNow,
                    onDismiss = onReviewDismiss,
                )
            }
        }

        // 4. Active Hardware Stage & Controls
        if (!state.isScanBlocked && state.isBluetoothEnabled) {
            if (state.monitoringStatus == OverviewViewModel.MonitoringStatus.BACKGROUND_OFF) {
                item(key = "monitoring_off") {
                    BackgroundMonitoringOffCard(onSetupPairedDevice = onSetupPairedDevice)
                }
            }

            if (activeDevice != null) {
                item(key = "active_hero_${activeDevice.profileId ?: activeDevice.identifier}") {
                    val isPro = state.upgradeInfo.isPro || BuildConfigWrap.FLAVOR == BuildConfigWrap.Flavor.FOSS
                    when {
                        activeDevice.hasDualPods -> DualPodsCard(
                            device = activeDevice,
                            isPro = isPro,
                            showDebug = state.isDebug,
                            now = state.now,
                            isCollapsed = false,
                            showCardTitle = false,
                            batteryEstimate = state.estimateFor(activeDevice),
                            onAncModeChange = { mode -> onAncModeChange(activeDevice, mode) },
                            onAdaptiveNoiseChange = { level -> onAdaptiveNoiseChange(activeDevice, level) },
                            onRefreshStatus = onRetryAap?.let { retry -> { retry(activeDevice) } },
                            onUpgrade = onUpgrade,
                            onDeviceSettings = onOpenControlsTab,
                            onEditProfile = { onEditProfile(activeDevice) },
                        )
                        activeDevice.model != PodModel.UNKNOWN -> SinglePodsCard(
                            device = activeDevice,
                            isPro = isPro,
                            showDebug = state.isDebug,
                            now = state.now,
                            isCollapsed = false,
                            showCardTitle = false,
                            batteryEstimate = state.estimateFor(activeDevice),
                            onAncModeChange = { mode -> onAncModeChange(activeDevice, mode) },
                            onAdaptiveNoiseChange = { level -> onAdaptiveNoiseChange(activeDevice, level) },
                            onRefreshStatus = onRetryAap?.let { retry -> { retry(activeDevice) } },
                            onUpgrade = onUpgrade,
                            onDeviceSettings = onOpenControlsTab,
                            onEditProfile = { onEditProfile(activeDevice) },
                        )
                        else -> UnknownPodDeviceCard(device = activeDevice, showDebug = state.isDebug)
                    }
                }

                // Quick one-tap Connect button when nearby via BLE but not connected to audio yet
                if (activeDevice.hasSelectedPairedDevice && activeDevice.ble != null &&
                    !activeDevice.isSystemConnected && !activeDevice.isAapConnected
                ) {
                    item(key = "quick_connect_cta") {
                        Button(
                            onClick = onForceConnect,
                            enabled = !isForceConnecting,
                            shape = RoundedCornerShape(18.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .height(48.dp),
                        ) {
                            if (isForceConnecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                text = stringResource(R.string.podtide_quick_connect),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                // 5. Apple Control Center 2x2 Quick Action Grid
                item(key = "quick_control_grid") {
                    PodTideQuickControlGrid(
                        device = activeDevice,
                        soundLevelReading = soundLevelReading,
                        soundLevelMeasuring = soundLevelMeasuring,
                        onToggleConversationAwareness = { enabled ->
                            onConversationalAwarenessChange(activeDevice, enabled)
                        },
                        onOpenEqSheet = { showEqSheet = true },
                        onOpenSoundSheet = { showSoundSheet = true },
                        onHeartRateClick = {
                            activeDevice.profileId?.let(onHeartRateClick)
                        },
                        onHeadPreviewClick = {
                            activeDevice.profileId?.let(onHeadPreviewClick)
                        },
                        onFindAirPodsClick = onFindAirPodsClick,
                    )
                }
            }

            val suppressRecovering = activeDevice != null &&
                activeDevice.isAapCircuitBroken &&
                activeDevice.aapFailureReason.isPhoneStackUnsupported
            if (state.showRecoveringHint && !suppressRecovering) {
                item(key = "recovering_connection") {
                    RecoveringConnectionCard()
                }
            }

            if (state.showTroubleshootSuggestion) {
                item(key = "troubleshoot_suggestion") {
                    TroubleshootSuggestionCard(onTroubleShooter = onTroubleShooter)
                }
            }

            if (state.monitoringStatus == OverviewViewModel.MonitoringStatus.SEARCHING) {
                item(key = "monitoring_active") {
                    MonitoringActiveCard()
                }
            }

            if (state.shouldShowUnmatchedSection) {
                item(key = "unmatched_header") {
                    UnmatchedDevicesCard(
                        count = state.visibleUnmatchedDevices.size,
                        isExpanded = state.showUnmatchedDevices,
                        onToggle = onToggleUnmatched,
                    )
                }
                if (state.showUnmatchedDevices) {
                    itemsIndexed(
                        items = state.visibleUnmatchedDevices,
                        key = { index, device -> unmatchedDeviceKey(device, index) },
                    ) { _, device ->
                        val isPro = state.upgradeInfo.isPro || BuildConfigWrap.FLAVOR == BuildConfigWrap.Flavor.FOSS
                        when {
                            device.hasDualPods -> DualPodsCard(
                                device = device,
                                isPro = isPro,
                                showDebug = state.isDebug,
                                now = state.now,
                                onAncModeChange = { mode -> onAncModeChange(device, mode) },
                                onAdaptiveNoiseChange = { level -> onAdaptiveNoiseChange(device, level) },
                                onUpgrade = onUpgrade,
                            )
                            device.model != PodModel.UNKNOWN -> SinglePodsCard(
                                device = device,
                                isPro = isPro,
                                showDebug = state.isDebug,
                                now = state.now,
                                onAncModeChange = { mode -> onAncModeChange(device, mode) },
                                onAdaptiveNoiseChange = { level -> onAdaptiveNoiseChange(device, level) },
                                onUpgrade = onUpgrade,
                            )
                            else -> UnknownPodDeviceCard(device = device, showDebug = state.isDebug)
                        }
                    }
                }
            }
        }
    }
    }

    // Apple ModalBottomSheet for Custom 3-band EQ
    if (showEqSheet && activeDevice != null) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 28.dp)) {
                Text(
                    text = stringResource(R.string.podtide_eq_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = palette.primaryInk,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                CustomEqBody(
                    device = activeDevice,
                    enabled = activeDevice.isAapReady,
                    onApply = onCustomEqApply,
                    onRetryAap = onRetryAap?.let { retry -> { retry(activeDevice) } },
                )
            }
        }
    }

    // Apple ModalBottomSheet for Ambient Sound Level Meter + Calibration
    if (showSoundSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSoundSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.cardSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        ) {
            AppleSoundLevelSheetContent(
                reading = soundLevelReading,
                isMeasuring = soundLevelMeasuring,
                error = soundLevelError,
                calibration = soundCalibration,
                onStart = onStartSoundLevel,
                onStop = onStopSoundLevel,
                onCalibrationChange = onSoundCalibrationChange,
            )
        }
    }
}

@Composable
private fun CircularHeaderAction(
    icon: ImageVector,
    tint: Color,
    cd: String,
    onClick: () -> Unit,
) {
    val palette = AppleTokens.palette
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(palette.cardSurface),
        contentAlignment = Alignment.Center,
    ) {
        IconButton(onClick = onClick) {
            Icon(
                imageVector = icon,
                contentDescription = cd,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun PodTideQuickControlGrid(
    device: PodDevice,
    soundLevelReading: SoundLevelReading?,
    soundLevelMeasuring: Boolean,
    onToggleConversationAwareness: (Boolean) -> Unit,
    onOpenEqSheet: () -> Unit,
    onOpenSoundSheet: () -> Unit,
    onHeartRateClick: () -> Unit,
    onHeadPreviewClick: () -> Unit,
    onFindAirPodsClick: () -> Unit,
) {
    val palette = AppleTokens.palette
    val features = device.model.features
    val convEnabled = device.conversationalAwareness?.enabled == true
    val canToggleConv = features.hasConversationAwareness && device.isAapReady && device.conversationalAwareness != null
    val canOpenEq = features.hasCustomEq

    val eqSubtitle = when (device.customEqSupport) {
        CustomEqSupport.MODEL_UNSUPPORTED -> stringResource(R.string.custom_eq_tile_model_unsupported)
        CustomEqSupport.PHONE_STACK_UNSUPPORTED -> stringResource(R.string.custom_eq_tile_phone_unsupported)
        CustomEqSupport.CHANNEL_OCCUPIED -> stringResource(R.string.custom_eq_tile_channel_occupied)
        CustomEqSupport.OLD_FIRMWARE -> stringResource(R.string.custom_eq_tile_old_firmware)
        CustomEqSupport.AWAITING_AAP -> stringResource(R.string.podtide_tile_waiting_aap)
        CustomEqSupport.SUPPORTED -> when {
            device.customEq?.isEnabled == true -> {
                val eq = device.customEq!!
                "${eq.low} / ${eq.mid} / ${eq.high}"
            }
            device.customEqUnconfirmed?.isEnabled == true -> {
                val eq = device.customEqUnconfirmed!!
                "${eq.low} / ${eq.mid} / ${eq.high}"
            }
            else -> stringResource(R.string.custom_eq_recommended)
        }
    }

    val soundSubtitle = when {
        soundLevelReading != null -> {
            val band = stringResource(soundBandRes(soundLevelReading))
            "${soundLevelReading.db.roundToInt()} dB · $band"
        }
        soundLevelMeasuring -> stringResource(R.string.podtide_tile_measuring)
        else -> stringResource(R.string.podtide_tile_tap_measure)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.podtide_quick_controls_title),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
            fontWeight = FontWeight.Medium,
            color = palette.secondaryInk,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp),
        )

        // Row 1: Conversation Awareness + Custom EQ
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppleControlTile(
                icon = Icons.Rounded.RecordVoiceOver,
                iconBg = if (convEnabled) palette.accent else palette.indigo,
                title = stringResource(R.string.podtide_tile_conversation_title),
                subtitle = when {
                    !features.hasConversationAwareness -> stringResource(R.string.custom_eq_tile_model_unsupported)
                    device.aapFailureReason.isPhoneStackUnsupported -> stringResource(R.string.custom_eq_tile_phone_unsupported)
                    device.aapFailureReason.isChannelContention -> stringResource(R.string.custom_eq_tile_channel_occupied)
                    !canToggleConv -> stringResource(R.string.podtide_tile_waiting_aap)
                    convEnabled -> stringResource(R.string.podtide_tile_on)
                    else -> stringResource(R.string.podtide_tile_off)
                },
                active = convEnabled && canToggleConv,
                enabled = canToggleConv,
                onClick = { onToggleConversationAwareness(!convEnabled) },
                modifier = Modifier.weight(1f),
            )

            AppleControlTile(
                icon = Icons.Rounded.Equalizer,
                iconBg = palette.purple,
                title = stringResource(R.string.podtide_tile_eq_title),
                subtitle = eqSubtitle,
                active = device.customEqSupport == CustomEqSupport.SUPPORTED &&
                    (device.customEq?.isEnabled == true || device.customEqUnconfirmed?.isEnabled == true),
                enabled = canOpenEq,
                onClick = onOpenEqSheet,
                modifier = Modifier.weight(1f),
            )
        }

        // Row 2: Ambient Sound Level + Context Sensor (Heart Rate on Pro 3 / Head Pose / Find AirPods)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AppleControlTile(
                icon = Icons.Rounded.GraphicEq,
                iconBg = palette.teal,
                title = stringResource(R.string.podtide_tile_sound_level_title),
                subtitle = soundSubtitle,
                active = soundLevelMeasuring,
                enabled = true,
                onClick = onOpenSoundSheet,
                modifier = Modifier.weight(1f),
            )

            when {
                device.model == PodModel.AIRPODS_PRO3 && device.profileId != null -> {
                    AppleControlTile(
                        icon = Icons.Rounded.Favorite,
                        iconBg = palette.coral,
                        title = stringResource(R.string.podtide_tile_heart_rate_title),
                        subtitle = stringResource(R.string.podtide_tile_tap_open),
                        active = false,
                        enabled = true,
                        onClick = onHeartRateClick,
                        modifier = Modifier.weight(1f),
                    )
                }
                features.hasHeadTracking && device.profileId != null -> {
                    AppleControlTile(
                        icon = Icons.Rounded.Sensors,
                        iconBg = palette.indigo,
                        title = stringResource(R.string.podtide_tile_head_pose_title),
                        subtitle = stringResource(R.string.podtide_tile_tap_open),
                        active = false,
                        enabled = true,
                        onClick = onHeadPreviewClick,
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> {
                    AppleControlTile(
                        icon = Icons.Rounded.LocationSearching,
                        iconBg = palette.signalGreen,
                        title = stringResource(R.string.podtide_tile_find_title),
                        subtitle = stringResource(R.string.podtide_tile_tap_open),
                        active = false,
                        enabled = true,
                        onClick = onFindAirPodsClick,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AppleControlTile(
    icon: ImageVector,
    iconBg: Color,
    title: String,
    subtitle: String,
    active: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val surfaceColor = if (active) {
        palette.accent.copy(alpha = if (palette.isDark) 0.22f else 0.11f)
    } else {
        palette.cardSurface
    }

    Surface(
        modifier = modifier
            .height(92.dp)
            .then(if (enabled) Modifier else Modifier.alpha(0.55f))
            .clip(RoundedCornerShape(22.dp))
            .clickable(enabled = enabled) {
                PodTideHaptics.tap(hapticView)
                onClick()
            },
        shape = RoundedCornerShape(22.dp),
        color = surfaceColor,
        tonalElevation = 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            AppleIconBadge(
                icon = icon,
                containerColor = if (active) palette.accent else iconBg,
                size = 32.dp,
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                    color = if (active) palette.accent else palette.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun AppleSoundLevelSheetContent(
    reading: SoundLevelReading?,
    isMeasuring: Boolean,
    error: String?,
    calibration: Int,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onCalibrationChange: (Int) -> Unit,
) {
    val palette = AppleTokens.palette
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { result ->
        granted = result
        if (result) onStart()
    }
    val db = reading?.db
    val levelColor = when (reading?.band) {
        SoundLevelReading.Band.QUIET -> palette.signalGreen
        SoundLevelReading.Band.NORMAL -> palette.accent
        SoundLevelReading.Band.LOUD -> palette.amber
        SoundLevelReading.Band.VERY_LOUD -> palette.coral
        null -> palette.accent
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .padding(bottom = 32.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.podtide_sound_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = palette.primaryInk,
            )
            Text(
                text = stringResource(R.string.sound_level_subtitle),
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondaryInk,
            )
        }

        Spacer(Modifier.height(16.dp))

        if (!granted) {
            Text(
                text = stringResource(R.string.sound_level_permission_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondaryInk,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = { launcher.launch(Manifest.permission.RECORD_AUDIO) },
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Text(stringResource(R.string.sound_level_grant), fontWeight = FontWeight.SemiBold)
            }
            return
        }

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = db?.roundToInt()?.toString() ?: "--",
                style = MaterialTheme.typography.displayMedium.tabularNumbers(),
                fontWeight = FontWeight.Bold,
                color = palette.primaryInk,
            )
            Text(
                text = " dB",
                style = MaterialTheme.typography.titleMedium,
                color = palette.secondaryInk,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Spacer(Modifier.weight(1f))
            reading?.let {
                Box(
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(100.dp))
                        .background(levelColor.copy(alpha = 0.14f))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stringResource(soundBandRes(it)),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = levelColor,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        LinearProgressIndicator(
            progress = { ((db ?: 0f) / 120f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(100.dp)),
            color = levelColor,
            trackColor = palette.recessedTrack,
            strokeCap = StrokeCap.Round,
        )

        Spacer(Modifier.height(16.dp))

        if (isMeasuring) {
            OutlinedButton(
                onClick = onStop,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Text(stringResource(R.string.sound_level_stop), fontWeight = FontWeight.SemiBold)
            }
        } else {
            Button(
                onClick = onStart,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                modifier = Modifier.fillMaxWidth().height(46.dp),
            ) {
                Text(stringResource(R.string.sound_level_start), fontWeight = FontWeight.SemiBold)
            }
        }

        error?.let { message ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.sound_level_error, message),
                style = MaterialTheme.typography.bodySmall,
                color = palette.coral,
            )
        }

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.sound_level_calibration_label, calibration),
                style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                fontWeight = FontWeight.Medium,
                color = palette.primaryInk,
            )
        }
        val calHapticView = currentHapticView()
        val calSliderHaptics = rememberSliderHapticTracker(
            initialValue = calibration,
            tickStep = 1,
            anchors = setOf(SoundLevelMeter.MIN_CALIBRATION_DB, SoundLevelMeter.DEFAULT_CALIBRATION_DB, SoundLevelMeter.MAX_CALIBRATION_DB),
        )
        Slider(
            value = calibration.toFloat(),
            onValueChange = { next ->
                val rounded = next.roundToInt()
                calSliderHaptics.onValueChanged(calHapticView, rounded)
                onCalibrationChange(rounded)
            },
            valueRange = SoundLevelMeter.MIN_CALIBRATION_DB.toFloat()..
                SoundLevelMeter.MAX_CALIBRATION_DB.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.recessedTrack,
            ),
        )
        Text(
            text = "${stringResource(R.string.sound_level_calibration_description)} · ${stringResource(R.string.sound_level_privacy)}",
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryInk,
        )
    }
}

private fun soundBandRes(reading: SoundLevelReading): Int = when (reading.band) {
    SoundLevelReading.Band.QUIET -> R.string.sound_level_band_quiet
    SoundLevelReading.Band.NORMAL -> R.string.sound_level_band_normal
    SoundLevelReading.Band.LOUD -> R.string.sound_level_band_loud
    SoundLevelReading.Band.VERY_LOUD -> R.string.sound_level_band_very_loud
}
