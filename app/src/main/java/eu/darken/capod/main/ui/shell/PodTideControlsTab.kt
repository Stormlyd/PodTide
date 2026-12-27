package eu.darken.capod.main.ui.shell

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Loop
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sensors
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleGroupedSection
import eu.darken.capod.common.appleui.AppleInsetDivider
import eu.darken.capod.common.appleui.AppleNavigationRow
import eu.darken.capod.common.appleui.ApplePageHeader
import eu.darken.capod.common.appleui.AppleSwitchRow
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.oceanSlateBackdrop
import eu.darken.capod.common.appleui.rememberSliderHapticTracker
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.main.ui.components.icon
import eu.darken.capod.main.ui.components.shortLabel
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.main.ui.devicesettings.cards.CustomEqBody
import eu.darken.capod.main.ui.devicesettings.components.ConnectedDevicesList
import eu.darken.capod.main.ui.devicesettings.dialogs.AutoConnectConditionDialog
import eu.darken.capod.main.ui.devicesettings.dialogs.ChargedSlotScopeDialog
import eu.darken.capod.main.ui.devicesettings.dialogs.ConversationActionDialog
import eu.darken.capod.main.ui.overview.cards.components.MissingPairedDeviceBanner
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.monitor.core.AapStage
import eu.darken.capod.monitor.core.CustomEqSupport
import eu.darken.capod.monitor.core.resolvedAncCycleMask
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.ReactionConfig
import eu.darken.capod.reaction.core.autoconnect.AutoConnectCondition
import eu.darken.capod.reaction.core.charged.ChargedSlotScope
import eu.darken.capod.reaction.core.conversation.ConversationAction
import eu.darken.capod.reaction.core.conversation.ConversationVolumeMode
import eu.darken.capod.reaction.core.headgesture.GestureAction
import eu.darken.capod.reaction.core.headgesture.HeadGestureConfig
import kotlin.math.roundToInt

/**
 * Tab 2 — Controls & Automation.
 * Wraps [PodTideDeviceControlsContent] with the tab large header, multi-device pill switcher,
 * and empty-profile onboarding state.
 */
@Composable
fun PodTideControlsTab(
    profiles: List<DeviceProfile>,
    selectedProfileId: String?,
    onSelectProfile: (String) -> Unit,
    deviceState: DeviceSettingsViewModel.State?,
    generalState: GeneralSettingsViewModel.State?,
    headGestureConfig: HeadGestureConfig?,
    onAddDevice: () -> Unit,
    onEditProfile: () -> Unit,
    onAutoConnectChange: (Boolean) -> Unit,
    onAutoConnectConditionChange: (AutoConnectCondition) -> Unit,
    onShowStatusPopUpChange: (Boolean) -> Unit,
    onShowBottomPopupChange: (Boolean) -> Unit,
    onMonitoringEnabledChange: (Boolean) -> Unit,
    onAssociateCompanion: () -> Unit,
    onOpenBackgroundHelp: () -> Unit,
    onAutoPlayChange: (Boolean) -> Unit,
    onStartMusicOnWearChange: (Boolean) -> Unit,
    onAutoPauseChange: (Boolean) -> Unit,
    onOnePodModeChange: (Boolean) -> Unit,
    onConversationalAwarenessChange: (Boolean) -> Unit,
    onConversationActionChange: (ConversationAction) -> Unit,
    onConversationVolumeModeChange: (ConversationVolumeMode) -> Unit,
    onConversationVolumeReductionChange: (Int) -> Unit,
    onConversationVolumeTargetChange: (Int) -> Unit,
    onSleepDetectionChange: (Boolean) -> Unit,
    onPressControlsClick: () -> Unit,
    onListeningModeCycleChange: (Int) -> Unit,
    onAllowOffOptionChange: (Boolean) -> Unit,
    onNcWithOneAirPodChange: (Boolean) -> Unit,
    onVolumeSwipeChange: (Boolean) -> Unit,
    onVolumeSwipeLengthChange: (AapSetting.VolumeSwipeLength.Value) -> Unit,
    onHeadGestureConfigChange: (HeadGestureConfig) -> Unit,
    onHeadPreviewClick: () -> Unit,
    onPersonalizedVolumeChange: (Boolean) -> Unit,
    onToneVolumeChange: (Int) -> Unit,
    onMicrophoneModeChange: (AapSetting.MicrophoneMode.Mode) -> Unit,
    onDynamicEndOfChargeChange: (Boolean) -> Unit,
    onNotifyWhenChargedChange: (Boolean) -> Unit,
    onChargedThresholdChange: (Int) -> Unit,
    onChargedSlotScopeChange: (ChargedSlotScope) -> Unit,
    onNotifyWhenCaseLowChange: (Boolean) -> Unit,
    onCaseLowThresholdChange: (Int) -> Unit,
    onBatteryEstimateEnabledChange: (Boolean) -> Unit,
    onResetBatteryEstimate: () -> Unit,
    bottomContentPadding: PaddingValues,
    onCustomEqApply: (AapSetting.CustomEq) -> Unit = {},
    onForceConnect: () -> Unit = {},
    onRetryAap: () -> Unit = {},
    onHeartRateClick: () -> Unit = {},
) {
    val palette = AppleTokens.palette
    val device = deviceState?.device

    if (profiles.isEmpty() || (device == null && deviceState?.profileModel == null)) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .oceanSlateBackdrop(palette)
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                top = 6.dp,
                bottom = bottomContentPadding.calculateBottomPadding() + 96.dp,
            ),
        ) {
            item(key = "controls_header") {
                ApplePageHeader(
                    title = stringResource(R.string.podtide_controls_title),
                    subtitle = device?.label ?: deviceState?.profileLabel,
                )
            }
            item(key = "controls_empty") {
                AppleGroupedSection {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = stringResource(R.string.podtide_controls_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.primaryInk,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.podtide_controls_empty_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.secondaryInk,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = onAddDevice,
                            shape = AppleCardMetrics.SmallShape,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                        ) {
                            Text(stringResource(R.string.podtide_add_device), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        return
    }

    PodTideDeviceControlsContent(
        deviceState = deviceState,
        generalState = generalState,
        headGestureConfig = headGestureConfig,
        onEditProfile = onEditProfile,
        onForceConnect = onForceConnect,
        onRetryAap = onRetryAap,
        onAutoConnectChange = onAutoConnectChange,
        onAutoConnectConditionChange = onAutoConnectConditionChange,
        onShowStatusPopUpChange = onShowStatusPopUpChange,
        onShowBottomPopupChange = onShowBottomPopupChange,
        onMonitoringEnabledChange = onMonitoringEnabledChange,
        onAssociateCompanion = onAssociateCompanion,
        onOpenBackgroundHelp = onOpenBackgroundHelp,
        onAutoPlayChange = onAutoPlayChange,
        onStartMusicOnWearChange = onStartMusicOnWearChange,
        onAutoPauseChange = onAutoPauseChange,
        onOnePodModeChange = onOnePodModeChange,
        onConversationalAwarenessChange = onConversationalAwarenessChange,
        onConversationActionChange = onConversationActionChange,
        onConversationVolumeModeChange = onConversationVolumeModeChange,
        onConversationVolumeReductionChange = onConversationVolumeReductionChange,
        onConversationVolumeTargetChange = onConversationVolumeTargetChange,
        onSleepDetectionChange = onSleepDetectionChange,
        onPressControlsClick = onPressControlsClick,
        onListeningModeCycleChange = onListeningModeCycleChange,
        onAllowOffOptionChange = onAllowOffOptionChange,
        onNcWithOneAirPodChange = onNcWithOneAirPodChange,
        onVolumeSwipeChange = onVolumeSwipeChange,
        onVolumeSwipeLengthChange = onVolumeSwipeLengthChange,
        onHeadGestureConfigChange = onHeadGestureConfigChange,
        onHeadPreviewClick = onHeadPreviewClick,
        onCustomEqApply = onCustomEqApply,
        onPersonalizedVolumeChange = onPersonalizedVolumeChange,
        onToneVolumeChange = onToneVolumeChange,
        onMicrophoneModeChange = onMicrophoneModeChange,
        onDynamicEndOfChargeChange = onDynamicEndOfChargeChange,
        onNotifyWhenChargedChange = onNotifyWhenChargedChange,
        onChargedThresholdChange = onChargedThresholdChange,
        onChargedSlotScopeChange = onChargedSlotScopeChange,
        onNotifyWhenCaseLowChange = onNotifyWhenCaseLowChange,
        onCaseLowThresholdChange = onCaseLowThresholdChange,
        onBatteryEstimateEnabledChange = onBatteryEstimateEnabledChange,
        onResetBatteryEstimate = onResetBatteryEstimate,
        onHeartRateClick = onHeartRateClick,
        modifier = Modifier
            .fillMaxSize()
            .oceanSlateBackdrop(palette)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            top = 6.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 96.dp,
        ),
        headerContent = {
            item(key = "controls_header") {
                ApplePageHeader(
                    title = stringResource(R.string.podtide_controls_title),
                    subtitle = device?.label ?: deviceState?.profileLabel,
                )
            }
            if (profiles.size > 1) {
                item(key = "controls_switcher") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = AppleCardMetrics.PageInset, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        profiles.forEach { profile ->
                            val isSelected = selectedProfileId == profile.id
                            Surface(
                                shape = RoundedCornerShape(100.dp),
                                color = if (isSelected) palette.selectedContainer else palette.cardSurface,
                                border = if (isSelected) null else BorderStroke(0.75.dp, palette.cardBorder),
                                tonalElevation = 0.dp,
                                modifier = Modifier.clickable { onSelectProfile(profile.id) },
                            ) {
                                Text(
                                    text = profile.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (isSelected) palette.onSelectedContainer else palette.primaryInk,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}

/**
 * Single source of truth for Apple inset-grouped device controls & automation.
 * Shared verbatim between Tab 2 ([PodTideControlsTab]) and the standalone device settings route
 * (`Settings -> Manage Devices -> Device Settings` / [eu.darken.capod.main.ui.devicesettings.DeviceSettingsScreen]).
 */
@Composable
fun PodTideDeviceControlsContent(
    deviceState: DeviceSettingsViewModel.State?,
    generalState: GeneralSettingsViewModel.State?,
    headGestureConfig: HeadGestureConfig?,
    onEditProfile: () -> Unit,
    onForceConnect: () -> Unit = {},
    onRetryAap: () -> Unit = {},
    onAutoConnectChange: (Boolean) -> Unit = {},
    onAutoConnectConditionChange: (AutoConnectCondition) -> Unit = {},
    onShowStatusPopUpChange: (Boolean) -> Unit = {},
    onShowBottomPopupChange: (Boolean) -> Unit = {},
    onMonitoringEnabledChange: (Boolean) -> Unit = {},
    onAssociateCompanion: () -> Unit = {},
    onOpenBackgroundHelp: () -> Unit = {},
    onAutoPlayChange: (Boolean) -> Unit = {},
    onStartMusicOnWearChange: (Boolean) -> Unit = {},
    onAutoPauseChange: (Boolean) -> Unit = {},
    onOnePodModeChange: (Boolean) -> Unit = {},
    onConversationalAwarenessChange: (Boolean) -> Unit = {},
    onConversationActionChange: (ConversationAction) -> Unit = {},
    onConversationVolumeModeChange: (ConversationVolumeMode) -> Unit = {},
    onConversationVolumeReductionChange: (Int) -> Unit = {},
    onConversationVolumeTargetChange: (Int) -> Unit = {},
    onSleepDetectionChange: (Boolean) -> Unit = {},
    onPressControlsClick: () -> Unit = {},
    onListeningModeCycleChange: (Int) -> Unit = {},
    onAllowOffOptionChange: (Boolean) -> Unit = {},
    onNcWithOneAirPodChange: (Boolean) -> Unit = {},
    onVolumeSwipeChange: (Boolean) -> Unit = {},
    onVolumeSwipeLengthChange: (AapSetting.VolumeSwipeLength.Value) -> Unit = {},
    onHeadGestureConfigChange: (HeadGestureConfig) -> Unit = {},
    onHeadPreviewClick: () -> Unit = {},
    onCustomEqApply: (AapSetting.CustomEq) -> Unit = {},
    onPersonalizedVolumeChange: (Boolean) -> Unit = {},
    onToneVolumeChange: (Int) -> Unit = {},
    onMicrophoneModeChange: (AapSetting.MicrophoneMode.Mode) -> Unit = {},
    onDynamicEndOfChargeChange: (Boolean) -> Unit = {},
    onNotifyWhenChargedChange: (Boolean) -> Unit = {},
    onChargedThresholdChange: (Int) -> Unit = {},
    onChargedSlotScopeChange: (ChargedSlotScope) -> Unit = {},
    onNotifyWhenCaseLowChange: (Boolean) -> Unit = {},
    onCaseLowThresholdChange: (Int) -> Unit = {},
    onBatteryEstimateEnabledChange: (Boolean) -> Unit = {},
    onResetBatteryEstimate: () -> Unit = {},
    onHeartRateClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    listTestTag: String? = null,
    contentPadding: PaddingValues = PaddingValues(bottom = 24.dp),
    externalShowCycleDialog: Boolean = false,
    onExternalShowCycleDialogChange: ((Boolean) -> Unit)? = null,
    headerContent: (LazyListScope.() -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    val context = LocalContext.current
    val device = deviceState?.device
    val effectiveModel = device?.model ?: deviceState?.profileModel
    val effectiveFeatures = effectiveModel?.features
    val features = device?.model?.features
    val aapReady = device?.isAapReady == true
    val reactions = device?.reactions ?: ReactionConfig()
    val isClassicallyConnected = device?.isSystemConnected == true || deviceState?.isClassicallyConnected == true
    val failureReason = device?.aapFailureReason ?: deviceState?.aapFailureReason ?: AapFailureReason.NONE

    var showAutoConnectDialog by remember { mutableStateOf(false) }
    var showConversationActionDialog by remember { mutableStateOf(false) }
    var showConversationVolumeModeDialog by remember { mutableStateOf(false) }
    var internalShowCycleDialog by remember { mutableStateOf(false) }
    var showMicDialog by remember { mutableStateOf(false) }
    var showSwipeLengthDialog by remember { mutableStateOf(false) }
    var showChargedScopeDialog by remember { mutableStateOf(false) }
    var showResetEstimateDialog by remember { mutableStateOf(false) }
    var showNodActionDialog by remember { mutableStateOf(false) }
    var showShakeActionDialog by remember { mutableStateOf(false) }
    var showSensitivityDialog by remember { mutableStateOf(false) }
    var showEqSheet by remember { mutableStateOf(false) }

    val showCycleDialog = externalShowCycleDialog || internalShowCycleDialog
    fun setCycleDialogVisible(visible: Boolean) {
        internalShowCycleDialog = visible
        onExternalShowCycleDialogChange?.invoke(visible)
    }

    val callPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        headGestureConfig?.let(onHeadGestureConfigChange)
    }

    fun ensureCallPermissions() {
        val missing = arrayOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.ANSWER_PHONE_CALLS)
            .filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) callPermLauncher.launch(missing.toTypedArray())
    }

    val listModifier = if (listTestTag != null) modifier.testTag(listTestTag) else modifier

    LazyColumn(
        modifier = listModifier,
        contentPadding = contentPadding,
    ) {
        headerContent?.invoke(this)

        // ── Top Status Banners ────────────────────────────────────────────────
        if (device != null && !device.hasSelectedPairedDevice) {
            item(key = "controls_missing_pair") {
                MissingPairedDeviceBanner(
                    onClick = onEditProfile,
                    modifier = Modifier.padding(horizontal = AppleCardMetrics.PageInset, vertical = 8.dp),
                )
            }
        }

        if (device != null && device.hasSelectedPairedDevice &&
            device.ble != null && !device.isAapConnected && !isClassicallyConnected
        ) {
            item(key = "controls_quick_connect") {
                val connecting = deviceState?.isForceConnecting == true
                Button(
                    onClick = onForceConnect,
                    enabled = !connecting,
                    shape = AppleCardMetrics.SmallShape,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.onAccent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AppleCardMetrics.PageInset, vertical = 6.dp)
                        .height(48.dp),
                ) {
                    if (connecting) {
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

        if (device != null && device.hasSelectedPairedDevice && isClassicallyConnected && !aapReady) {
            item(key = "controls_aap_status_banner") {
                AppleAapStatusBanner(
                    stage = device.aapStage,
                    failureReason = failureReason,
                    onRetry = onRetryAap,
                )
            }
        }

        // ── Group 1: Connection & Pop-up ──────────────────────────────────────
        if (device != null) {
            item(key = "group_connection_popup") {
                AppleGroupedSection(
                    title = stringResource(R.string.podtide_section_connection_popup),
                    footer = if (reactions.autoConnect && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        stringResource(R.string.settings_autoconnect_info_android12)
                    } else null,
                ) {
                    AppleSwitchRow(
                        title = stringResource(R.string.settings_autoconnect_label),
                        infoText = stringResource(R.string.settings_autoconnect_description),
                        checked = reactions.autoConnect,
                        onCheckedChange = onAutoConnectChange,
                        icon = Icons.Rounded.BluetoothConnected,
                        iconBackground = palette.accent,
                        enabled = device.hasSelectedPairedDevice,
                    )
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.settings_autoconnect_condition_label),
                        value = stringResource(reactions.autoConnectCondition.labelRes),
                        icon = Icons.Rounded.Workspaces,
                        iconBackground = palette.indigo,
                        enabled = device.hasSelectedPairedDevice && reactions.autoConnect,
                        onClick = { showAutoConnectDialog = true },
                    )
                    AppleInsetDivider()
                    AppleSwitchRow(
                        title = stringResource(R.string.settings_popup_status_label),
                        subtitle = stringResource(R.string.podtide_cue_popup_status),
                        infoText = stringResource(R.string.settings_popup_status_description),
                        checked = reactions.showStatusPopUp,
                        onCheckedChange = onShowStatusPopUpChange,
                        icon = Icons.Rounded.NotificationsActive,
                        iconBackground = palette.purple,
                        enabled = device.hasSelectedPairedDevice,
                    )
                    if (generalState != null) {
                        AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.popup_style_bottom),
                            infoText = stringResource(R.string.popup_styles_bottom_summary),
                            checked = generalState.showBottomPopup,
                            onCheckedChange = onShowBottomPopupChange,
                            icon = Icons.Rounded.Tune,
                            iconBackground = palette.purple,
                            enabled = reactions.showStatusPopUp,
                        )
                        AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.settings_monitoring_enabled_label),
                            infoText = stringResource(R.string.settings_monitoring_enabled_description),
                            checked = generalState.monitoringEnabled,
                            onCheckedChange = onMonitoringEnabledChange,
                            icon = Icons.Rounded.BluetoothSearching,
                            iconBackground = palette.signalGreen,
                        )
                    }
                    // CDM System Wake-up is deliberately NOT gated on AAP (works on Tier A too).
                    if (device.hasSelectedPairedDevice && deviceState != null) {
                        AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.settings_companion_wake_label),
                            badge = stringResource(R.string.podtide_badge_experimental),
                            subtitle = when {
                                !deviceState.isCompanionSupported -> stringResource(R.string.settings_companion_wake_unsupported)
                                else -> stringResource(R.string.podtide_cue_companion_wake)
                            },
                            infoText = stringResource(R.string.settings_companion_wake_description),
                            value = when {
                                !deviceState.isCompanionSupported -> null
                                deviceState.isCompanionAssociated -> stringResource(R.string.settings_companion_wake_associated)
                                else -> stringResource(R.string.settings_companion_wake_action)
                            },
                            icon = Icons.Rounded.Shield,
                            iconBackground = if (deviceState.isCompanionAssociated) palette.signalGreen else palette.teal,
                            enabled = deviceState.isCompanionSupported,
                            showChevron = deviceState.isCompanionSupported && !deviceState.isCompanionAssociated,
                            onClick = {
                                if (deviceState.isCompanionSupported && !deviceState.isCompanionAssociated) {
                                    onAssociateCompanion()
                                }
                            },
                        )
                    }
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.settings_background_help_title),
                        subtitle = stringResource(R.string.podtide_cue_background_help),
                        infoText = stringResource(R.string.settings_background_help_summary),
                        icon = Icons.Rounded.BatteryChargingFull,
                        iconBackground = palette.amber,
                        onClick = onOpenBackgroundHelp,
                    )
                }
            }
        }

        // ── Group 2: Wearing & Playback ───────────────────────────────────────
        if (device != null && features != null && device.hasSelectedPairedDevice) {
            val showSleep = device.isAapConnected && features.hasSleepDetection
            if (features.hasEarDetection || showSleep) {
                item(key = "group_wear_reactions") {
                    AppleGroupedSection(
                        title = stringResource(R.string.podtide_section_wear_playback),
                    ) {
                        var needsDivider = false
                        if (features.hasEarDetection) {
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_autopplay_label),
                                subtitle = stringResource(R.string.podtide_cue_autoplay),
                                infoText = stringResource(R.string.settings_autoplay_description),
                                checked = reactions.autoPlay,
                                onCheckedChange = onAutoPlayChange,
                                icon = Icons.Rounded.PlayCircle,
                                iconBackground = palette.signalGreen,
                            )
                            if (reactions.autoPlay) {
                                AppleInsetDivider()
                                AppleSwitchRow(
                                    title = stringResource(R.string.settings_start_music_on_wear_label),
                                    subtitle = stringResource(R.string.podtide_cue_start_music),
                                    infoText = stringResource(R.string.settings_start_music_on_wear_description),
                                    checked = reactions.startMusicOnWear,
                                    onCheckedChange = onStartMusicOnWearChange,
                                    icon = Icons.Rounded.MusicNote,
                                    iconBackground = palette.signalGreen,
                                )
                            }
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_autopause_label),
                                infoText = stringResource(R.string.settings_autopause_description),
                                checked = reactions.autoPause,
                                onCheckedChange = onAutoPauseChange,
                                icon = Icons.Rounded.PauseCircle,
                                iconBackground = palette.amber,
                            )
                            if (features.hasDualPods) {
                                val onePodActive = reactions.onePodMode ||
                                    reactions.autoPlay ||
                                    reactions.autoPause ||
                                    (reactions.autoConnect && reactions.autoConnectCondition == AutoConnectCondition.IN_EAR)
                                AppleInsetDivider()
                                AppleSwitchRow(
                                    title = stringResource(R.string.settings_onepod_mode_label),
                                    subtitle = stringResource(R.string.podtide_cue_onepod),
                                    infoText = stringResource(R.string.settings_onepod_mode_description),
                                    checked = reactions.onePodMode,
                                    onCheckedChange = onOnePodModeChange,
                                    icon = Icons.Rounded.Headphones,
                                    iconBackground = palette.slateBadge,
                                    enabled = onePodActive,
                                )
                            }
                            needsDivider = true
                        }

                        if (showSleep) {
                            if (needsDivider) AppleInsetDivider()
                            val sleepDet = device.sleepDetection ?: AapSetting.SleepDetection(enabled = true)
                            AppleSwitchRow(
                                title = stringResource(R.string.device_settings_sleep_detection_label),
                                subtitle = stringResource(R.string.podtide_cue_sleep),
                                infoText = stringResource(R.string.device_settings_sleep_detection_description),
                                checked = sleepDet.enabled,
                                onCheckedChange = onSleepDetectionChange,
                                icon = Icons.Rounded.Nightlight,
                                iconBackground = palette.indigo,
                                enabled = aapReady,
                            )
                        }
                    }
                }
            }
        }

        // ── Group 3: Sound & Audio ────────────────────────────────────────────
        val showCustomEqRow = device != null && device.hasSelectedPairedDevice && effectiveFeatures?.hasCustomEq == true
        val convAwareness = device?.conversationalAwareness
        val showConv = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasConversationAwareness && convAwareness != null
        val personalizedVol = device?.personalizedVolume
        val showPersonalizedVol = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasPersonalizedVolume && personalizedVol != null
        val toneVol = device?.toneVolume
        val showToneVol = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasToneVolume && toneVol != null
        val micMode = device?.microphoneMode
        val showMicMode = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasMicrophoneMode && micMode != null

        if (showCustomEqRow || showConv || showPersonalizedVol || showToneVol || showMicMode) {
            item(key = "group_sound_audio") {
                AppleGroupedSection(
                    title = stringResource(R.string.podtide_section_sound_audio),
                ) {
                    var needsDivider = false

                    if (showCustomEqRow && device != null) {
                        val eqValue = when (device.customEqSupport) {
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
                        AppleNavigationRow(
                            title = stringResource(R.string.custom_eq_title),
                            value = eqValue,
                            icon = Icons.Rounded.Equalizer,
                            iconBackground = palette.purple,
                            onClick = { showEqSheet = true },
                        )
                        needsDivider = true
                    }

                    if (showConv && convAwareness != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.conversation_awareness_label),
                            subtitle = stringResource(R.string.podtide_cue_conversation),
                            infoText = stringResource(R.string.device_settings_conversation_awareness_description),
                            checked = convAwareness.enabled,
                            onCheckedChange = onConversationalAwarenessChange,
                            icon = Icons.Rounded.Hearing,
                            iconBackground = palette.accent,
                            enabled = aapReady,
                        )
                        if (convAwareness.enabled) {
                            AppleInsetDivider()
                            AppleNavigationRow(
                                title = stringResource(R.string.settings_conversation_action_label),
                                value = stringResource(reactions.conversationAction.labelRes),
                                icon = Icons.Rounded.RecordVoiceOver,
                                iconBackground = palette.indigo,
                                enabled = aapReady,
                                onClick = { showConversationActionDialog = true },
                            )
                            if (reactions.conversationAction == ConversationAction.LOWER_VOLUME) {
                                AppleInsetDivider()
                                AppleNavigationRow(
                                    title = stringResource(R.string.settings_conversation_volume_mode_label),
                                    value = stringResource(
                                        when (reactions.conversationVolumeMode) {
                                            ConversationVolumeMode.RELATIVE_REDUCTION -> R.string.settings_conversation_volume_mode_relative
                                            ConversationVolumeMode.ABSOLUTE_TARGET -> R.string.settings_conversation_volume_mode_absolute
                                        }
                                    ),
                                    icon = Icons.AutoMirrored.Rounded.VolumeDown,
                                    iconBackground = palette.teal,
                                    enabled = aapReady,
                                    onClick = { showConversationVolumeModeDialog = true },
                                )
                                AppleInsetDivider()
                                if (reactions.conversationVolumeMode == ConversationVolumeMode.RELATIVE_REDUCTION) {
                                    CompactAppleSliderRow(
                                        title = stringResource(R.string.settings_conversation_volume_reduction_label),
                                        value = reactions.conversationVolumeReduction,
                                        range = ReactionConfig.MIN_CONVERSATION_VOLUME_REDUCTION..ReactionConfig.MAX_CONVERSATION_VOLUME_REDUCTION,
                                        enabled = aapReady,
                                        onFinished = onConversationVolumeReductionChange,
                                    )
                                } else {
                                    CompactAppleSliderRow(
                                        title = stringResource(R.string.settings_conversation_volume_target_label),
                                        value = reactions.conversationVolumeTarget,
                                        range = ReactionConfig.MIN_CONVERSATION_VOLUME_TARGET..ReactionConfig.MAX_CONVERSATION_VOLUME_TARGET,
                                        enabled = aapReady,
                                        onFinished = onConversationVolumeTargetChange,
                                    )
                                }
                            }
                        }
                        needsDivider = true
                    }

                    if (showPersonalizedVol && personalizedVol != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.device_settings_personalized_volume_label),
                            subtitle = stringResource(R.string.podtide_cue_personalized_vol),
                            infoText = stringResource(R.string.device_settings_personalized_volume_description),
                            checked = personalizedVol.enabled,
                            onCheckedChange = onPersonalizedVolumeChange,
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            iconBackground = palette.accent,
                            enabled = aapReady,
                        )
                        needsDivider = true
                    }

                    if (showToneVol && toneVol != null) {
                        if (needsDivider) AppleInsetDivider()
                        CompactAppleSliderRow(
                            title = stringResource(R.string.device_settings_tone_volume_label),
                            value = toneVol.level,
                            range = 15..100,
                            enabled = aapReady,
                            onFinished = onToneVolumeChange,
                        )
                        needsDivider = true
                    }

                    if (showMicMode && micMode != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.device_settings_microphone_mode_label),
                            value = micModeText(micMode.mode),
                            icon = Icons.Rounded.Mic,
                            iconBackground = palette.teal,
                            enabled = aapReady,
                            onClick = { showMicDialog = true },
                        )
                    }
                }
            }
        }

        // ── Group 4: Stem Press & Head Gestures ───────────────────────────────
        val showHeadTrackingEntries = effectiveFeatures?.hasHeadTracking == true
        val showHeadGesturesRow = headGestureConfig != null &&
            (effectiveFeatures == null || effectiveFeatures.hasHeadTracking)
        val ancMode = device?.ancMode
        val cycleMask = device?.resolvedAncCycleMask
        val showPressControlsNav = device != null && features != null &&
            device.hasSelectedPairedDevice && device.isAapConnected && (
            (features.hasStemConfig && device.stemConfig != null) ||
                (features.hasPressSpeed && device.pressSpeed != null) ||
                (features.hasPressHoldDuration && device.pressHoldDuration != null) ||
                (features.hasEndCallMuteMic && device.endCallMuteMic != null)
            )
        val showCycleRow = device != null && features != null && device.hasSelectedPairedDevice &&
            features.hasListeningModeCycle && ancMode != null && cycleMask != null
        val showAllowOffRow = device != null && features != null && device.hasSelectedPairedDevice &&
            features.hasAllowOffOption && ancMode != null
        val showNcOneRow = device != null && features != null && device.hasSelectedPairedDevice &&
            features.hasNcOneAirpod && device.ncWithOneAirPod != null
        val showVolSwipeRow = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasVolumeSwipe && device.volumeSwipe != null
        val showVolSwipeLenRow = device != null && features != null && device.hasSelectedPairedDevice &&
            device.isAapConnected && features.hasVolumeSwipeLength && device.volumeSwipeLength != null

        val hasAnyGroup4Row = showPressControlsNav || showCycleRow || showAllowOffRow ||
            showNcOneRow || showVolSwipeRow || showVolSwipeLenRow ||
            showHeadTrackingEntries || showHeadGesturesRow

        if (hasAnyGroup4Row) {
            item(key = "group_press_gestures") {
                val cycleSummary = if (ancMode != null && cycleMask != null) {
                    ancMode.supported
                        .filter { mode -> (cycleMask and modeCycleBit(mode)) != 0 }
                        .joinToString(" · ") { it.shortLabel(context) }
                } else null
                val showOfflineFooter = !aapReady && device != null &&
                    !failureReason.isPhoneStackUnsupported && !failureReason.isChannelContention

                AppleGroupedSection(
                    title = stringResource(R.string.podtide_section_press_gestures),
                    footer = if (showOfflineFooter) stringResource(R.string.podtide_aap_offline_hint) else null,
                ) {
                    var needsDivider = false

                    if (showPressControlsNav) {
                        AppleNavigationRow(
                            title = stringResource(R.string.press_controls_title),
                            subtitle = stringResource(R.string.podtide_cue_press_controls),
                            infoText = stringResource(R.string.press_controls_nav_description),
                            icon = Icons.Rounded.TouchApp,
                            iconBackground = palette.accent,
                            enabled = aapReady,
                            onClick = onPressControlsClick,
                        )
                        needsDivider = true
                    }

                    if (showCycleRow && cycleSummary != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.device_settings_listening_mode_cycle_label),
                            value = cycleSummary,
                            icon = Icons.Rounded.Loop,
                            iconBackground = palette.teal,
                            enabled = aapReady,
                            onClick = { setCycleDialogVisible(true) },
                        )
                        needsDivider = true
                    }

                    if (showAllowOffRow && device != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.device_settings_allow_off_label),
                            subtitle = stringResource(R.string.podtide_cue_allow_off),
                            infoText = stringResource(R.string.device_settings_allow_off_description),
                            checked = device.allowOffOption?.enabled != false,
                            onCheckedChange = onAllowOffOptionChange,
                            icon = Icons.Rounded.DoNotDisturbOn,
                            iconBackground = palette.slateBadge,
                            enabled = aapReady,
                        )
                        needsDivider = true
                    }

                    if (showNcOneRow && device != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.device_settings_nc_one_airpod_label),
                            subtitle = stringResource(R.string.podtide_cue_nc_one),
                            infoText = stringResource(R.string.device_settings_nc_one_airpod_description),
                            checked = device.ncWithOneAirPod!!.enabled,
                            onCheckedChange = onNcWithOneAirPodChange,
                            icon = Icons.Rounded.Headphones,
                            iconBackground = palette.indigo,
                            enabled = aapReady,
                        )
                        needsDivider = true
                    }

                    if (showVolSwipeRow && device != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.device_settings_volume_swipe_label),
                            infoText = stringResource(R.string.device_settings_volume_swipe_description),
                            checked = device.volumeSwipe!!.enabled,
                            onCheckedChange = onVolumeSwipeChange,
                            icon = Icons.Rounded.Swipe,
                            iconBackground = palette.purple,
                            enabled = aapReady,
                        )
                        needsDivider = true
                    }

                    if (showVolSwipeLenRow && device != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.device_settings_volume_swipe_length_label),
                            value = volumeSwipeLengthLabel(device.volumeSwipeLength!!.value),
                            icon = Icons.Rounded.Swipe,
                            iconBackground = palette.purple,
                            enabled = aapReady,
                            onClick = { showSwipeLengthDialog = true },
                        )
                        needsDivider = true
                    }

                    if (showHeadTrackingEntries) {
                        if (needsDivider) AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.head_preview_title),
                            subtitle = stringResource(R.string.podtide_cue_head_preview),
                            infoText = stringResource(R.string.head_preview_entry_description),
                            icon = Icons.Rounded.Sensors,
                            iconBackground = palette.indigo,
                            onClick = onHeadPreviewClick,
                            modifier = Modifier.testTag("head_preview_entry"),
                        )
                        needsDivider = true
                    }

                    if (showHeadGesturesRow && headGestureConfig != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.head_gestures_title),
                            infoText = stringResource(R.string.head_gestures_description),
                            checked = headGestureConfig.enabled,
                            onCheckedChange = { enabled ->
                                onHeadGestureConfigChange(headGestureConfig.copy(enabled = enabled))
                                if (enabled && (headGestureConfig.calls || headGestureConfig.media)) ensureCallPermissions()
                            },
                            icon = Icons.Rounded.Headphones,
                            iconBackground = palette.accent,
                        )
                        if (headGestureConfig.enabled) {
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.head_gestures_calls),
                                subtitle = stringResource(R.string.podtide_cue_head_calls),
                                infoText = stringResource(R.string.head_gestures_calls_description),
                                checked = headGestureConfig.calls,
                                onCheckedChange = { enabled ->
                                    onHeadGestureConfigChange(headGestureConfig.copy(calls = enabled))
                                    if (enabled) ensureCallPermissions()
                                },
                                icon = Icons.Rounded.Phone,
                                iconBackground = palette.signalGreen,
                            )
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.head_gestures_media),
                                subtitle = stringResource(R.string.podtide_cue_head_media),
                                infoText = stringResource(R.string.head_gestures_media_description),
                                checked = headGestureConfig.media,
                                onCheckedChange = { enabled ->
                                    onHeadGestureConfigChange(headGestureConfig.copy(media = enabled))
                                },
                                icon = Icons.Rounded.MusicNote,
                                iconBackground = palette.indigo,
                            )
                            if (headGestureConfig.media) {
                                AppleInsetDivider()
                                AppleNavigationRow(
                                    title = stringResource(R.string.head_gestures_nod),
                                    value = gestureActionText(headGestureConfig.nod),
                                    icon = Icons.Rounded.MusicNote,
                                    iconBackground = palette.indigo,
                                    onClick = { showNodActionDialog = true },
                                )
                                AppleInsetDivider()
                                AppleNavigationRow(
                                    title = stringResource(R.string.head_gestures_shake),
                                    value = gestureActionText(headGestureConfig.shake),
                                    icon = Icons.Rounded.MusicNote,
                                    iconBackground = palette.indigo,
                                    onClick = { showShakeActionDialog = true },
                                )
                            }
                            AppleInsetDivider()
                            AppleNavigationRow(
                                title = stringResource(R.string.head_gestures_sensitivity),
                                value = headGestureConfig.threshold.toString(),
                                icon = Icons.Rounded.Tune,
                                iconBackground = palette.slateBadge,
                                onClick = { showSensitivityDialog = true },
                            )
                        }
                    }
                }
            }
        }

        // ── Group 5: Battery & Health ─────────────────────────────────────────
        val showHeartRateRow = effectiveModel == PodModel.AIRPODS_PRO3
        val showDeviceBatterySection = device != null && features != null && device.hasSelectedPairedDevice
        val chargeCap = device?.dynamicEndOfCharge?.takeIf { features?.hasDynamicEndOfCharge == true }
        if (showDeviceBatterySection || showHeartRateRow) {
            item(key = "group_sound_battery") {
                AppleGroupedSection(
                    title = stringResource(R.string.podtide_section_battery_health),
                ) {
                    var needsDivider = false

                    if (chargeCap != null) {
                        AppleSwitchRow(
                            title = stringResource(R.string.device_settings_charge_cap_label),
                            subtitle = stringResource(R.string.podtide_cue_charge_cap),
                            infoText = stringResource(R.string.device_settings_charge_cap_description),
                            checked = chargeCap.enabled,
                            onCheckedChange = onDynamicEndOfChargeChange,
                            icon = Icons.Rounded.BatteryChargingFull,
                            iconBackground = palette.signalGreen,
                            enabled = aapReady,
                        )
                        needsDivider = true
                    }

                    if (showDeviceBatterySection && deviceState != null && features != null) {
                        if (needsDivider) AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.device_battery_estimate_toggle_label),
                            subtitle = stringResource(R.string.podtide_cue_battery_estimate),
                            infoText = stringResource(R.string.device_battery_estimate_card_desc),
                            checked = deviceState.batteryEstimateEnabled,
                            onCheckedChange = onBatteryEstimateEnabledChange,
                            icon = Icons.Rounded.Schedule,
                            iconBackground = palette.teal,
                        )
                        AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.device_battery_estimate_reset_action),
                            infoText = stringResource(R.string.device_battery_estimate_reset_desc),
                            icon = Icons.Rounded.RestartAlt,
                            iconBackground = palette.slateBadge,
                            onClick = { showResetEstimateDialog = true },
                        )
                        AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.settings_charged_notification_label),
                            infoText = stringResource(R.string.settings_charged_notification_description),
                            checked = reactions.notifyWhenCharged,
                            onCheckedChange = onNotifyWhenChargedChange,
                            icon = Icons.Rounded.NotificationsActive,
                            iconBackground = palette.signalGreen,
                        )
                        if (reactions.notifyWhenCharged) {
                            AppleInsetDivider()
                            CompactAppleSliderRow(
                                title = stringResource(R.string.settings_charged_threshold_label),
                                value = reactions.chargedThreshold,
                                range = ReactionConfig.MIN_CHARGED_THRESHOLD..ReactionConfig.MAX_CHARGED_THRESHOLD,
                                enabled = true,
                                onFinished = onChargedThresholdChange,
                            )
                            if (features.hasCase) {
                                AppleInsetDivider()
                                AppleNavigationRow(
                                    title = stringResource(R.string.settings_charged_scope_label),
                                    value = stringResource(reactions.chargedSlotScope.labelRes),
                                    icon = Icons.Rounded.Workspaces,
                                    iconBackground = palette.signalGreen,
                                    onClick = { showChargedScopeDialog = true },
                                )
                            }
                        }
                        if (features.hasCase) {
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_caselow_reminder_label),
                                infoText = stringResource(R.string.settings_caselow_reminder_description),
                                checked = reactions.notifyWhenCaseLow,
                                onCheckedChange = onNotifyWhenCaseLowChange,
                                icon = Icons.Rounded.BatteryAlert,
                                iconBackground = palette.amber,
                            )
                            if (reactions.notifyWhenCaseLow) {
                                AppleInsetDivider()
                                CompactAppleSliderRow(
                                    title = stringResource(R.string.settings_caselow_threshold_label),
                                    value = reactions.caseLowThreshold,
                                    range = ReactionConfig.MIN_CASE_LOW_THRESHOLD..ReactionConfig.MAX_CASE_LOW_THRESHOLD,
                                    enabled = true,
                                    onFinished = onCaseLowThresholdChange,
                                )
                            }
                        }
                        needsDivider = true
                    }

                    if (showHeartRateRow) {
                        if (needsDivider) AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.heart_rate_title),
                            subtitle = stringResource(R.string.podtide_cue_heart_rate),
                            infoText = stringResource(R.string.heart_rate_entry_description),
                            icon = Icons.Rounded.Favorite,
                            iconBackground = palette.coral,
                            onClick = onHeartRateClick,
                            modifier = Modifier.testTag("heart_rate_entry"),
                        )
                    }
                }
            }
        }

        // ── Connected host devices (when AAP reports multi-point connections) ──
        val connectedHostDevices = device?.connectedDevices
        if (device != null && device.isAapConnected &&
            connectedHostDevices != null && connectedHostDevices.devices.isNotEmpty()
        ) {
            item(key = "group_connected_devices") {
                AppleGroupedSection(
                    title = stringResource(R.string.device_settings_category_connections_label),
                ) {
                    ConnectedDevicesList(
                        devices = connectedHostDevices.devices,
                        audioSource = device.audioSource,
                    )
                }
            }
        }
    }

    // ── Custom EQ ModalBottomSheet (identical to HomeTab!) ────────────────────
    if (showEqSheet && device != null) {
        ModalBottomSheet(
            onDismissRequest = { showEqSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.cardSurface,
            shape = AppleCardMetrics.SheetShape,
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
                    device = device,
                    enabled = aapReady,
                    onApply = onCustomEqApply,
                    onRetryAap = onRetryAap,
                )
            }
        }
    }

    // ── Dialogs ───────────────────────────────────────────────────────────────
    if (showAutoConnectDialog && features != null) {
        AutoConnectConditionDialog(
            current = reactions.autoConnectCondition,
            hasEarDetection = features.hasEarDetection,
            hasCase = features.hasCase,
            onSelect = {
                onAutoConnectConditionChange(it)
                showAutoConnectDialog = false
            },
            onDismiss = { showAutoConnectDialog = false },
        )
    }

    if (showConversationActionDialog) {
        ConversationActionDialog(
            current = reactions.conversationAction,
            onSelect = {
                onConversationActionChange(it)
                showConversationActionDialog = false
            },
            onDismiss = { showConversationActionDialog = false },
        )
    }

    if (showConversationVolumeModeDialog) {
        SimpleChoiceDialog(
            title = stringResource(R.string.settings_conversation_volume_mode_label),
            options = ConversationVolumeMode.entries.map { mode ->
                mode to stringResource(
                    when (mode) {
                        ConversationVolumeMode.RELATIVE_REDUCTION -> R.string.settings_conversation_volume_mode_relative
                        ConversationVolumeMode.ABSOLUTE_TARGET -> R.string.settings_conversation_volume_mode_absolute
                    }
                )
            },
            onSelect = {
                onConversationVolumeModeChange(it)
                showConversationVolumeModeDialog = false
            },
            onDismiss = { showConversationVolumeModeDialog = false },
        )
    }

    val cycleAncMode = device?.ancMode
    if (showCycleDialog && device != null && cycleAncMode != null) {
        val currentMask = (device.listeningModeCycle ?: AapSetting.ListeningModeCycle(0x0E)).modeMask
        val allowOff = device.allowOffOption?.enabled != false
        val modes = if (allowOff) cycleAncMode.supported else cycleAncMode.supported - AapSetting.AncMode.Value.OFF
        AppleListeningCycleDialog(
            supportedModes = modes,
            currentMask = currentMask,
            onSave = {
                onListeningModeCycleChange(it)
                setCycleDialogVisible(false)
            },
            onDismiss = { setCycleDialogVisible(false) },
        )
    }

    if (showMicDialog) {
        SimpleChoiceDialog(
            title = stringResource(R.string.device_settings_microphone_mode_label),
            options = listOf(
                AapSetting.MicrophoneMode.Mode.AUTO to stringResource(R.string.device_settings_microphone_mode_auto),
                AapSetting.MicrophoneMode.Mode.ALWAYS_LEFT to stringResource(R.string.device_settings_microphone_mode_left),
                AapSetting.MicrophoneMode.Mode.ALWAYS_RIGHT to stringResource(R.string.device_settings_microphone_mode_right),
            ),
            onSelect = {
                onMicrophoneModeChange(it)
                showMicDialog = false
            },
            onDismiss = { showMicDialog = false },
        )
    }

    if (showSwipeLengthDialog) {
        SimpleChoiceDialog(
            title = stringResource(R.string.device_settings_volume_swipe_length_label),
            options = AapSetting.VolumeSwipeLength.Value.entries.map { it to volumeSwipeLengthLabel(it) },
            onSelect = {
                onVolumeSwipeLengthChange(it)
                showSwipeLengthDialog = false
            },
            onDismiss = { showSwipeLengthDialog = false },
        )
    }

    if (showChargedScopeDialog) {
        ChargedSlotScopeDialog(
            current = reactions.chargedSlotScope,
            onSelect = {
                onChargedSlotScopeChange(it)
                showChargedScopeDialog = false
            },
            onDismiss = { showChargedScopeDialog = false },
        )
    }

    if (showResetEstimateDialog) {
        AlertDialog(
            onDismissRequest = { showResetEstimateDialog = false },
            title = { Text(stringResource(R.string.device_battery_estimate_reset_confirm_title)) },
            text = { Text(stringResource(R.string.device_battery_estimate_reset_confirm_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showResetEstimateDialog = false
                    onResetBatteryEstimate()
                }) { Text(stringResource(R.string.device_battery_estimate_reset_action)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetEstimateDialog = false }) {
                    Text(stringResource(R.string.general_cancel_action))
                }
            },
        )
    }

    val gestureActions = listOf(
        GestureAction.NONE,
        GestureAction.PLAY_PAUSE,
        GestureAction.NEXT,
        GestureAction.PREVIOUS,
        GestureAction.VOLUME_UP,
        GestureAction.VOLUME_DOWN,
    )
    if (showNodActionDialog && headGestureConfig != null) {
        SimpleChoiceDialog(
            title = stringResource(R.string.head_gestures_nod),
            options = gestureActions.map { it to gestureActionText(it) },
            onSelect = {
                onHeadGestureConfigChange(headGestureConfig.copy(nod = it))
                showNodActionDialog = false
            },
            onDismiss = { showNodActionDialog = false },
        )
    }
    if (showShakeActionDialog && headGestureConfig != null) {
        SimpleChoiceDialog(
            title = stringResource(R.string.head_gestures_shake),
            options = gestureActions.map { it to gestureActionText(it) },
            onSelect = {
                onHeadGestureConfigChange(headGestureConfig.copy(shake = it))
                showShakeActionDialog = false
            },
            onDismiss = { showShakeActionDialog = false },
        )
    }
    if (showSensitivityDialog && headGestureConfig != null) {
        SimpleChoiceDialog(
            title = stringResource(R.string.head_gestures_sensitivity),
            options = listOf(600, 1_000, 1_600, 2_400).map { it to it.toString() },
            onSelect = {
                onHeadGestureConfigChange(headGestureConfig.copy(threshold = it))
                showSensitivityDialog = false
            },
            onDismiss = { showSensitivityDialog = false },
        )
    }
}

@Composable
private fun AppleAapStatusBanner(
    stage: AapStage,
    failureReason: AapFailureReason,
    onRetry: () -> Unit,
) {
    val palette = AppleTokens.palette
    val (dotColor, title, body, showRetry) = when {
        failureReason.isPhoneStackUnsupported -> BannerSpec(
            dotColor = palette.teal,
            title = stringResource(R.string.podtide_aap_banner_phone_unsupported_title),
            body = stringResource(R.string.podtide_aap_banner_phone_unsupported_body),
            showRetry = true,
        )
        failureReason.isChannelContention -> BannerSpec(
            dotColor = palette.amber,
            title = stringResource(R.string.podtide_aap_banner_channel_occupied_title),
            body = stringResource(R.string.podtide_aap_banner_channel_occupied_body),
            showRetry = true,
        )
        failureReason == AapFailureReason.HANDSHAKE_TIMEOUT ||
            failureReason == AapFailureReason.IO_ERROR ||
            stage == AapStage.NO_SESSION -> BannerSpec(
            dotColor = palette.accent,
            title = stringResource(R.string.podtide_aap_banner_timeout_title),
            body = stringResource(R.string.podtide_aap_banner_timeout_body),
            showRetry = true,
        )
        else -> BannerSpec(
            dotColor = palette.accent,
            title = stringResource(R.string.podtide_status_aap_connecting),
            body = stringResource(R.string.noise_control_waiting_channel),
            showRetry = false,
        )
    }

    AppleGroupedSection {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.primaryInk,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryInk,
                )
            }
            if (showRetry) {
                TextButton(onClick = onRetry) {
                    Text(
                        text = stringResource(R.string.podtide_aap_retry_action),
                        color = palette.accentInk,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

private data class BannerSpec(
    val dotColor: Color,
    val title: String,
    val body: String,
    val showRetry: Boolean,
)

@Composable
private fun CompactAppleSliderRow(
    title: String,
    value: Int,
    range: IntRange,
    enabled: Boolean,
    onFinished: (Int) -> Unit,
    subtitle: String? = null,
) {
    val palette = AppleTokens.palette
    var draft by remember(value) { mutableIntStateOf(value.coerceIn(range.first, range.last)) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) palette.primaryInk else palette.secondaryInk,
            )
            Text(
                text = "$draft%",
                style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                fontWeight = FontWeight.SemiBold,
                color = palette.accentInk,
            )
        }
        if (!subtitle.isNullOrBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = palette.secondaryInk,
            )
        }
        val hapticView = currentHapticView()
        val sliderHaptics = rememberSliderHapticTracker(
            initialValue = draft,
            tickStep = 3,
            anchors = setOf(range.first, (range.first + range.last) / 2, range.last),
        )
        Slider(
            value = draft.toFloat(),
            onValueChange = { next ->
                val rounded = next.roundToInt()
                sliderHaptics.onValueChanged(hapticView, rounded)
                draft = rounded
            },
            onValueChangeFinished = { onFinished(draft) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.recessedTrack,
            ),
        )
    }
}

@Composable
private fun <T> SimpleChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.general_cancel_action))
            }
        },
    )
}

@Composable
private fun AppleListeningCycleDialog(
    supportedModes: List<AapSetting.AncMode.Value>,
    currentMask: Int,
    onSave: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val supportedMask = supportedModes.fold(0) { acc, m -> acc or modeCycleBit(m) }
    var draftMask by remember(currentMask, supportedMask) { mutableIntStateOf(currentMask and supportedMask) }
    val selectedCount = Integer.bitCount(draftMask and supportedMask)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.device_settings_listening_mode_cycle_dialog_title)) },
        text = {
            Column(modifier = Modifier.selectableGroup()) {
                supportedModes.forEach { mode ->
                    val bit = modeCycleBit(mode)
                    val selected = (draftMask and bit) != 0
                    val canToggle = !selected || selectedCount > 2
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selected,
                                enabled = canToggle,
                                role = Role.Checkbox,
                                onClick = {
                                    draftMask = if (selected) draftMask and bit.inv() else draftMask or bit
                                },
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = selected, onCheckedChange = null, enabled = canToggle)
                        Icon(
                            imageVector = mode.icon(),
                            contentDescription = null,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                        Text(
                            text = mode.shortLabel(context),
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(draftMask) }, enabled = selectedCount >= 2) {
                Text(stringResource(R.string.general_save_action))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.general_cancel_action))
            }
        },
    )
}

private fun modeCycleBit(mode: AapSetting.AncMode.Value): Int = when (mode) {
    AapSetting.AncMode.Value.OFF -> 0x01
    AapSetting.AncMode.Value.ON -> 0x02
    AapSetting.AncMode.Value.TRANSPARENCY -> 0x04
    AapSetting.AncMode.Value.ADAPTIVE -> 0x08
}

@Composable
private fun micModeText(mode: AapSetting.MicrophoneMode.Mode): String = stringResource(
    when (mode) {
        AapSetting.MicrophoneMode.Mode.AUTO -> R.string.device_settings_microphone_mode_auto
        AapSetting.MicrophoneMode.Mode.ALWAYS_LEFT -> R.string.device_settings_microphone_mode_left
        AapSetting.MicrophoneMode.Mode.ALWAYS_RIGHT -> R.string.device_settings_microphone_mode_right
    }
)

@Composable
private fun volumeSwipeLengthLabel(value: AapSetting.VolumeSwipeLength.Value): String = stringResource(
    when (value) {
        AapSetting.VolumeSwipeLength.Value.DEFAULT -> R.string.device_settings_volume_swipe_length_default
        AapSetting.VolumeSwipeLength.Value.LONGER -> R.string.device_settings_volume_swipe_length_longer
        AapSetting.VolumeSwipeLength.Value.LONGEST -> R.string.device_settings_volume_swipe_length_longest
    }
)

@Composable
private fun gestureActionText(action: GestureAction): String = stringResource(
    when (action) {
        GestureAction.NONE -> R.string.head_action_none
        GestureAction.PLAY_PAUSE -> R.string.head_action_play_pause
        GestureAction.NEXT -> R.string.head_action_next
        GestureAction.PREVIOUS -> R.string.head_action_previous
        GestureAction.VOLUME_UP -> R.string.head_action_volume_up
        GestureAction.VOLUME_DOWN -> R.string.head_action_volume_down
        else -> R.string.head_action_none
    }
)
