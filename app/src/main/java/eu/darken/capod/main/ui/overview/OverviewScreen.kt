package eu.darken.capod.main.ui.overview

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.darken.capod.R
import eu.darken.capod.common.PrivacyPolicy
import eu.darken.capod.common.SystemTimeSource
import eu.darken.capod.common.appleui.AppleFloatingTabBar
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideTab
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.error.ErrorEventHandler
import eu.darken.capod.common.locale.AppLanguages
import eu.darken.capod.common.navigation.NavigationEventHandler
import eu.darken.capod.common.permissions.Permission
import eu.darken.capod.main.core.MonitorMode
import eu.darken.capod.main.core.sound.SoundLevelMeter
import eu.darken.capod.main.core.sound.SoundLevelReading
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.main.ui.devicesettings.dialogs.SystemRenameUnavailableDialog
import eu.darken.capod.main.ui.settings.SettingsViewModel
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.main.ui.settings.general.SettingsHelpLauncher
import eu.darken.capod.main.ui.shell.PodTideControlsTab
import eu.darken.capod.main.ui.shell.PodTideHomeTab
import eu.darken.capod.main.ui.shell.PodTideSettingsTab
import eu.darken.capod.main.ui.sound.SoundLevelViewModel
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting

internal fun profiledDeviceKey(
    device: PodDevice,
    index: Int,
    duplicateProfileIds: Set<String>,
): String {
    val pid = requireNotNull(device.profileId)
    return if (pid !in duplicateProfileIds) {
        "profiled:$pid"
    } else {
        "profiled:$pid:${device.identifier ?: "idx:$index"}"
    }
}

internal fun unmatchedDeviceKey(device: PodDevice, index: Int): String =
    "unmatched:${device.identifier ?: "idx:$index"}"

private enum class ShellHelpDialog { BACKGROUND, FIND_AIRPODS }

@Composable
fun OverviewScreenHost(
    vm: OverviewViewModel = hiltViewModel(),
    soundVm: SoundLevelViewModel = hiltViewModel(),
    deviceVm: DeviceSettingsViewModel = hiltViewModel(),
    generalVm: GeneralSettingsViewModel = hiltViewModel(),
    settingsVm: SettingsViewModel = hiltViewModel(),
) {
    ErrorEventHandler(vm)
    ErrorEventHandler(deviceVm)
    ErrorEventHandler(generalVm)
    ErrorEventHandler(settingsVm)
    NavigationEventHandler(vm)
    NavigationEventHandler(deviceVm)
    NavigationEventHandler(generalVm)
    NavigationEventHandler(settingsVm)

    val context = LocalContext.current
    val resources = LocalResources.current
    val palette = AppleTokens.palette
    val snackbarHostState = remember { SnackbarHostState() }

    val offRejectedMessage = stringResource(R.string.device_settings_anc_off_rejected_message)
    val ancNotConfirmedMessage = stringResource(R.string.anc_mode_not_confirmed_message)
    val chargeCapRejectedMessage = stringResource(R.string.device_settings_charge_cap_rejected_message)
    val customEqRejectedMessage = stringResource(R.string.custom_eq_not_confirmed)
    val pendingInfoMessage = stringResource(R.string.device_settings_pending_info)
    val companionCreatedMessage = stringResource(R.string.settings_companion_wake_created)

    var selectedTab by rememberSaveable { mutableStateOf(PodTideTab.HOME) }
    var selectedProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    var showRenameUnavailableDialog by rememberSaveable { mutableStateOf(false) }
    var helpDialog by remember { mutableStateOf<ShellHelpDialog?>(null) }
    var helpLaunchFailed by remember { mutableStateOf(false) }
    var selectedLanguage by remember { mutableStateOf(AppLanguages.current(context)) }

    // Collect workerAutolaunch passively to keep monitoring active
    LaunchedEffect(Unit) {
        vm.workerAutolaunch.collect {}
    }

    // CompanionDeviceManager association confirmation launcher
    val companionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { /* result is reported through the CompanionDeviceManager callback */ }

    // Overview-level AAP rejection snackbars
    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                OverviewViewModel.Event.OffModeRejectedByDevice -> {
                    snackbarHostState.showSnackbar(offRejectedMessage)
                }

                OverviewViewModel.Event.AncModeNotConfirmedByDevice -> {
                    snackbarHostState.showSnackbar(ancNotConfirmedMessage)
                }

                OverviewViewModel.Event.AncChannelUnresponsive -> {
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.anc_channel_unresponsive_message),
                    )
                }
            }
        }
    }

    // Device-level events (EQ, Charge cap, Rename, Companion wake-up, Send failure)
    LaunchedEffect(Unit) {
        deviceVm.events.collect { event ->
            when (event) {
                DeviceSettingsViewModel.Event.OpenBluetoothSettings -> {
                    try {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    } catch (_: SecurityException) {
                        // Some OEMs restrict opening Bluetooth settings without permission
                    }
                }

                is DeviceSettingsViewModel.Event.SendFailed -> {
                    snackbarHostState.showSnackbar(
                        resources.getString(R.string.device_settings_send_failed, event.message ?: ""),
                    )
                }

                DeviceSettingsViewModel.Event.SystemRenameUnavailable -> {
                    showRenameUnavailableDialog = true
                }

                // Handled once above via vm.events to avoid duplicate snackbars
                DeviceSettingsViewModel.Event.OffModeRejectedByDevice,
                DeviceSettingsViewModel.Event.AncModeNotConfirmedByDevice -> Unit

                DeviceSettingsViewModel.Event.DynamicEndOfChargeRejectedByDevice -> {
                    snackbarHostState.showSnackbar(chargeCapRejectedMessage)
                }

                DeviceSettingsViewModel.Event.CustomEqNotConfirmedByDevice -> {
                    snackbarHostState.showSnackbar(customEqRejectedMessage)
                }

                is DeviceSettingsViewModel.Event.CompanionConfirmationRequired -> {
                    companionLauncher.launch(
                        IntentSenderRequest.Builder(event.intentSender).build()
                    )
                }

                DeviceSettingsViewModel.Event.CompanionAssociationCreated -> {
                    snackbarHostState.showSnackbar(companionCreatedMessage)
                }

                is DeviceSettingsViewModel.Event.CompanionAssociationFailed -> {
                    snackbarHostState.showSnackbar(
                        resources.getString(
                            R.string.settings_companion_wake_failed,
                            event.reason ?: "",
                        ),
                    )
                }
            }
        }
    }

    // Permission handling
    var awaitingPermission by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        vm.onPermissionResult()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaitingPermission) {
            awaitingPermission = false
            vm.onSettingsPermissionResult()
        }
    }

    LaunchedEffect(Unit) {
        vm.requestPermissionEvent.collect { permission ->
            when (permission) {
                Permission.IGNORE_BATTERY_OPTIMIZATION -> {
                    awaitingPermission = true
                    context.startActivity(
                        Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                            "package:${context.packageName}".toUri()
                        )
                    )
                }

                Permission.SYSTEM_ALERT_WINDOW -> {
                    awaitingPermission = true
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            "package:${context.packageName}".toUri()
                        )
                    )
                }

                else -> {
                    permissionLauncher.launch(permission.permissionId)
                }
            }
        }
    }

    val state by vm.state.collectAsStateWithLifecycle(initialValue = null)
    val isRefreshing by vm.isRefreshing.collectAsStateWithLifecycle()
    val soundReading by soundVm.lastReading.collectAsStateWithLifecycle()
    val soundCalibration by soundVm.calibration.collectAsStateWithLifecycle()
    val deviceState by deviceVm.state.collectAsStateWithLifecycle(initialValue = null)
    val headGestureConfig by deviceVm.headGestureConfig.collectAsStateWithLifecycle()
    val generalState by generalVm.state.collectAsStateWithLifecycle(initialValue = null)

    val currentState = state ?: return

    val effectiveProfileId = selectedProfileId?.takeIf { id -> currentState.profiles.any { it.id == id } }
        ?: currentState.visibleProfiledDevices.firstOrNull()?.profileId
        ?: currentState.profiles.firstOrNull()?.id

    LaunchedEffect(effectiveProfileId) {
        if (effectiveProfileId != null) {
            deviceVm.initialize(effectiveProfileId)
        }
    }

    val hasPendingSettings = deviceState?.device?.hasPendingSettings
    var lastPendingState by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(hasPendingSettings) {
        val current = hasPendingSettings ?: return@LaunchedEffect
        val previous = lastPendingState
        lastPendingState = current
        if (previous == false && current) {
            snackbarHostState.showSnackbar(pendingInfoMessage)
        }
    }

    val activity = context as? Activity

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        Scaffold(
            containerColor = palette.canvas,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 84.dp),
                )
            },
        ) { innerPadding ->
            Crossfade(
                targetState = selectedTab,
                animationSpec = tween(durationMillis = 180),
                label = "podtideShellTab",
            ) { tab ->
                when (tab) {
                    PodTideTab.HOME -> PodTideHomeTab(
                        state = currentState,
                        selectedProfileId = effectiveProfileId,
                        onSelectProfile = { selectedProfileId = it },
                        isForceConnecting = deviceState?.isForceConnecting == true,
                        soundLevelReading = soundReading,
                        soundLevelMeasuring = soundVm.isMeasuring,
                        soundLevelError = soundVm.error,
                        soundCalibration = soundCalibration,
                        onStartSoundLevel = soundVm::start,
                        onStopSoundLevel = soundVm::stop,
                        onSoundCalibrationChange = soundVm::setCalibration,
                        onRequestPermission = { vm.requestPermission(it) },
                        onBluetoothSettings = {
                            try {
                                context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                            } catch (_: SecurityException) {
                                // Some devices require BT permission to open BT settings
                            }
                        },
                        onManageDevices = { vm.goToDeviceManager() },
                        onAddDevice = { vm.goToAddProfile() },
                        onTroubleShooter = { vm.goToTroubleShooter() },
                        onUpgrade = { vm.onUpgrade() },
                        onToggleUnmatched = { vm.toggleUnmatchedDevices() },
                        onAncModeChange = { device, mode -> vm.setAncMode(device, mode) },
                        onAdaptiveNoiseChange = { device, level -> vm.setAdaptiveNoise(device, level) },
                        onConversationalAwarenessChange = { device, enabled ->
                            vm.setConversationalAwareness(device, enabled)
                        },
                        onCustomEqApply = { eq -> deviceVm.setCustomEq(eq) },
                        onForceConnect = { deviceVm.forceConnect() },
                        onOpenControlsTab = {
                            if (currentState.showReactionsHint) vm.dismissReactionsHint()
                            selectedTab = PodTideTab.CONTROLS
                        },
                        onEditProfile = { device -> vm.goToEditProfile(device) },
                        onSetupPairedDevice = {
                            currentState.soleProfileId?.let { vm.goToEditProfile(it) } ?: vm.goToDeviceManager()
                        },
                        onHeartRateClick = { profileId -> vm.goToHeartRate(profileId) },
                        onHeadPreviewClick = { profileId -> vm.goToHeadPreview(profileId) },
                        onFindAirPodsClick = {
                            helpLaunchFailed = false
                            helpDialog = ShellHelpDialog.FIND_AIRPODS
                        },
                        onReviewNow = activity?.let { host -> { vm.reviewNow(host) } },
                        onReviewDismiss = { vm.reviewDismiss() },
                        bottomContentPadding = innerPadding,
                        isRefreshing = isRefreshing,
                        onRetryAap = { device -> vm.retryAapConnection(device) },
                    )

                    PodTideTab.CONTROLS -> PodTideControlsTab(
                        profiles = currentState.profiles,
                        selectedProfileId = effectiveProfileId,
                        onSelectProfile = { selectedProfileId = it },
                        deviceState = deviceState,
                        generalState = generalState,
                        headGestureConfig = headGestureConfig,
                        onAddDevice = { vm.goToAddProfile() },
                        onEditProfile = { deviceVm.navToEditProfile() },
                        onForceConnect = { deviceVm.forceConnect() },
                        onRetryAap = { deviceVm.retryAapConnection() },
                        onCustomEqApply = { deviceVm.setCustomEq(it) },
                        onHeartRateClick = { deviceVm.navToHeartRate() },
                        onAutoConnectChange = { deviceVm.setAutoConnect(it) },
                        onAutoConnectConditionChange = { deviceVm.setAutoConnectCondition(it) },
                        onShowStatusPopUpChange = { deviceVm.setShowStatusPopUp(it) },
                        onShowBottomPopupChange = { generalVm.setShowBottomPopup(it) },
                        onMonitoringEnabledChange = { generalVm.setMonitoringEnabled(it) },
                        onAssociateCompanion = { deviceVm.associateCompanion() },
                        onOpenBackgroundHelp = {
                            helpLaunchFailed = false
                            helpDialog = ShellHelpDialog.BACKGROUND
                        },
                        onAutoPlayChange = { deviceVm.setAutoPlay(it) },
                        onStartMusicOnWearChange = { deviceVm.setStartMusicOnWear(it) },
                        onAutoPauseChange = { deviceVm.setAutoPause(it) },
                        onOnePodModeChange = { deviceVm.setOnePodMode(it) },
                        onConversationalAwarenessChange = { deviceVm.setConversationalAwareness(it) },
                        onConversationActionChange = { deviceVm.setConversationAction(it) },
                        onConversationVolumeModeChange = { deviceVm.setConversationVolumeMode(it) },
                        onConversationVolumeReductionChange = { deviceVm.setConversationVolumeReduction(it) },
                        onConversationVolumeTargetChange = { deviceVm.setConversationVolumeTarget(it) },
                        onSleepDetectionChange = { deviceVm.setSleepDetection(it) },
                        onPressControlsClick = { deviceVm.navToPressControls() },
                        onListeningModeCycleChange = { deviceVm.setListeningModeCycle(it) },
                        onAllowOffOptionChange = { deviceVm.setAllowOffOption(it) },
                        onNcWithOneAirPodChange = { deviceVm.setNcWithOneAirPod(it) },
                        onVolumeSwipeChange = { deviceVm.setVolumeSwipe(it) },
                        onVolumeSwipeLengthChange = { deviceVm.setVolumeSwipeLength(it) },
                        onHeadGestureConfigChange = { deviceVm.setHeadGestureConfig(it) },
                        onHeadPreviewClick = { deviceVm.navToHeadPreview() },
                        onPersonalizedVolumeChange = { deviceVm.setPersonalizedVolume(it) },
                        onToneVolumeChange = { deviceVm.setToneVolume(it) },
                        onMicrophoneModeChange = { deviceVm.setMicrophoneMode(it) },
                        onDynamicEndOfChargeChange = { deviceVm.setDynamicEndOfCharge(it) },
                        onNotifyWhenChargedChange = { deviceVm.setNotifyWhenCharged(it) },
                        onChargedThresholdChange = { deviceVm.setChargedThreshold(it) },
                        onChargedSlotScopeChange = { deviceVm.setChargedSlotScope(it) },
                        onNotifyWhenCaseLowChange = { deviceVm.setNotifyWhenCaseLow(it) },
                        onCaseLowThresholdChange = { deviceVm.setCaseLowThreshold(it) },
                        onBatteryEstimateEnabledChange = { deviceVm.setBatteryEstimateEnabled(it) },
                        onResetBatteryEstimate = { deviceVm.resetBatteryEstimate() },
                        bottomContentPadding = innerPadding,
                    )

                    PodTideTab.SETTINGS -> PodTideSettingsTab(
                        deviceState = deviceState,
                        generalState = generalState,
                        selectedLanguage = selectedLanguage,
                        onLanguageSelected = { selected ->
                            AppLanguages.select(context, selected)
                            selectedLanguage = selected
                        },
                        onRenameDevice = { deviceVm.setDeviceName(it) },
                        onManageDevices = { vm.goToDeviceManager() },
                        onAddDevice = { vm.goToAddProfile() },
                        onFindAirPodsClick = {
                            helpLaunchFailed = false
                            helpDialog = ShellHelpDialog.FIND_AIRPODS
                        },
                        onShowIdleNotificationChanged = { generalVm.setShowIdleNotification(it) },
                        onShowLiveBatteryInNotificationChanged = { generalVm.setShowLiveBatteryInNotification(it) },
                        onShowConnectedNotificationChanged = { generalVm.setShowConnectedNotification(it) },
                        onKeepNotificationAfterDisconnectChanged = { generalVm.setKeepNotificationAfterDisconnect(it) },
                        onHideUnmatchedDevicesChanged = { generalVm.setHideUnmatchedDevices(it) },
                        onThemeModeSelected = { generalVm.setThemeMode(it) },
                        onThemeStyleSelected = { generalVm.setThemeStyle(it) },
                        onThemeColorSelected = { generalVm.setThemeColor(it) },
                        onAncTileClickActionSelected = { generalVm.setAncTileClickAction(it) },
                        onTroubleShooter = { vm.goToTroubleShooter() },
                        onOffloadedFilteringDisabledChanged = { generalVm.setOffloadedFilteringDisabled(it) },
                        onOffloadedBatchingDisabledChanged = { generalVm.setOffloadedBatchingDisabled(it) },
                        onUseIndirectScanResultCallbackChanged = { generalVm.setUseIndirectScanResultCallback(it) },
                        onSupport = { vm.goToSupport() },
                        onWiki = { settingsVm.openUrl("https://github.com/Stormlyd/PodTide") },
                        onChangelog = { settingsVm.openUrl("https://github.com/Stormlyd/PodTide/releases") },
                        onAcknowledgements = { vm.goToAcknowledgements() },
                        onPrivacyPolicy = { settingsVm.openUrl(PrivacyPolicy.URL) },
                        bottomContentPadding = innerPadding,
                    )
                }
            }
        }

        // Floating Apple 3-tab bottom capsule bar
        AppleFloatingTabBar(
            selectedTab = selectedTab,
            onSelectTab = { selectedTab = it },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showRenameUnavailableDialog) {
        SystemRenameUnavailableDialog(
            onOpenBluetoothSettings = {
                showRenameUnavailableDialog = false
                try {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                } catch (_: SecurityException) {
                    // Ignore restricted settings launch
                }
            },
            onDismiss = { showRenameUnavailableDialog = false },
        )
    }

    helpDialog?.let { dialog ->
        val background = dialog == ShellHelpDialog.BACKGROUND
        AlertDialog(
            onDismissRequest = { helpDialog = null },
            title = {
                Text(
                    stringResource(
                        if (background) R.string.settings_background_help_title
                        else R.string.settings_find_airpods_title
                    )
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(
                            if (background) R.string.settings_background_help_body
                            else R.string.settings_find_airpods_body
                        )
                    )
                    if (background) {
                        Text(
                            stringResource(R.string.settings_background_help_path),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    if (helpLaunchFailed) {
                        Text(
                            stringResource(
                                if (background) R.string.settings_background_help_failure
                                else R.string.settings_find_airpods_failure
                            ),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    Button(
                        onClick = {
                            helpLaunchFailed = !(
                                if (background) SettingsHelpLauncher.openAppDetails(context)
                                else SettingsHelpLauncher.openFindDevices(context)
                                )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(top = 12.dp),
                    ) {
                        Text(
                            stringResource(
                                if (background) R.string.settings_background_help_open
                                else R.string.settings_find_airpods_open
                            )
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { helpDialog = null },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(stringResource(R.string.settings_help_close))
                }
            },
        )
    }
}

/**
 * Stateless Home Stage composable preserved for Compose Previews and UI tests
 * (including OverviewScreenMonitoringTest).
 */
@Composable
fun OverviewScreen(
    state: OverviewViewModel.State,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onRequestPermission: (Permission) -> Unit,
    onBluetoothSettings: () -> Unit,
    onManageDevices: () -> Unit,
    onSettings: () -> Unit,
    onTroubleShooter: () -> Unit = {},
    onUpgrade: () -> Unit,
    onToggleUnmatched: () -> Unit,
    onAncModeChange: (PodDevice, AapSetting.AncMode.Value) -> Unit = { _, _ -> },
    onAdaptiveNoiseChange: (PodDevice, Int) -> Unit = { _, _ -> },
    soundLevelReading: SoundLevelReading? = null,
    soundLevelMeasuring: Boolean = false,
    soundLevelError: String? = null,
    soundCalibration: Int = SoundLevelMeter.DEFAULT_CALIBRATION_DB,
    onStartSoundLevel: () -> Unit = {},
    onStopSoundLevel: () -> Unit = {},
    onSoundCalibrationChange: (Int) -> Unit = {},
    onDeviceSettings: (PodDevice) -> Unit = {},
    onEditProfile: (PodDevice) -> Unit = {},
    onToggleDeviceExpansion: (PodDevice) -> Unit = {},
    onSetupPairedDevice: () -> Unit = {},
    onReviewNow: (() -> Unit)? = null,
    onReviewDismiss: () -> Unit = {},
) {
    val palette = AppleTokens.palette
    var selectedProfileId by rememberSaveable { mutableStateOf<String?>(null) }
    val effectiveProfileId = selectedProfileId?.takeIf { id -> state.profiles.any { it.id == id } }
        ?: state.visibleProfiledDevices.firstOrNull()?.profileId
        ?: state.profiles.firstOrNull()?.id

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvas),
    ) {
        Scaffold(
            containerColor = palette.canvas,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 84.dp),
                )
            },
        ) { innerPadding ->
            PodTideHomeTab(
                state = state,
                selectedProfileId = effectiveProfileId,
                onSelectProfile = { selectedProfileId = it },
                isForceConnecting = false,
                soundLevelReading = soundLevelReading,
                soundLevelMeasuring = soundLevelMeasuring,
                soundLevelError = soundLevelError,
                soundCalibration = soundCalibration,
                onStartSoundLevel = onStartSoundLevel,
                onStopSoundLevel = onStopSoundLevel,
                onSoundCalibrationChange = onSoundCalibrationChange,
                onRequestPermission = onRequestPermission,
                onBluetoothSettings = onBluetoothSettings,
                onManageDevices = onManageDevices,
                onAddDevice = onManageDevices,
                onTroubleShooter = onTroubleShooter,
                onUpgrade = onUpgrade,
                onToggleUnmatched = onToggleUnmatched,
                onAncModeChange = onAncModeChange,
                onAdaptiveNoiseChange = onAdaptiveNoiseChange,
                onConversationalAwarenessChange = { _, _ -> },
                onCustomEqApply = {},
                onForceConnect = {},
                onOpenControlsTab = {
                    state.visibleProfiledDevices.firstOrNull()?.let(onDeviceSettings)
                },
                onEditProfile = onEditProfile,
                onSetupPairedDevice = onSetupPairedDevice,
                onHeartRateClick = {},
                onHeadPreviewClick = {},
                onFindAirPodsClick = {},
                onReviewNow = onReviewNow,
                onReviewDismiss = onReviewDismiss,
                bottomContentPadding = innerPadding,
            )
        }

        AppleFloatingTabBar(
            selectedTab = PodTideTab.HOME,
            onSelectTab = { tab ->
                when (tab) {
                    PodTideTab.HOME -> Unit
                    PodTideTab.CONTROLS -> state.visibleProfiledDevices.firstOrNull()?.let(onDeviceSettings)
                    PodTideTab.SETTINGS -> onSettings()
                }
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }
}

@Preview2
@Composable
private fun OverviewScreenWithDevicesPreview() = PreviewWrapper {
    OverviewScreen(
        state = OverviewViewModel.State(
            now = SystemTimeSource.now(),
            permissions = emptySet(),
            devices = listOf(
                MockPodDataProvider.dualPodFullyLoaded(),
                MockPodDataProvider.singlePodMonitored(),
                MockPodDataProvider.unknownMonitored(),
            ),
            isDebug = false,
            isBluetoothEnabled = true,
            effectiveMode = MonitorMode.AUTOMATIC,
            profiles = listOf(
                MockPodDataProvider.profile("My AirPods Pro", PodModel.AIRPODS_PRO2),
                MockPodDataProvider.profile("AirPods Max", PodModel.AIRPODS_MAX),
            ),
            upgradeInfo = MockPodDataProvider.fossInfo(),
            showUnmatchedDevices = false,
            showReactionsHint = false,
            userExpandedIds = setOf("preview-single"),
            batteryEstimates = mapOf(
                "preview-dual-full" to BatteryEstimate(
                    left = BatteryEstimate.Pod(minutesRemaining = 135, fractionPerHour = 0.18f, source = BatteryEstimate.Source.LIVE),
                    right = BatteryEstimate.Pod(minutesRemaining = 122, fractionPerHour = 0.20f, source = BatteryEstimate.Source.LIVE),
                ),
                "preview-single" to BatteryEstimate(
                    headset = BatteryEstimate.Pod(minutesRemaining = 320, fractionPerHour = 0.09f, source = BatteryEstimate.Source.LEARNED),
                ),
            ),
        ),
        onRequestPermission = {},
        onBluetoothSettings = {},
        onManageDevices = {},
        onSettings = {},
        onUpgrade = {},
        onToggleUnmatched = {},
    )
}

@Preview2
@Composable
private fun OverviewScreenEmptyPreview() = PreviewWrapper {
    OverviewScreen(
        state = OverviewViewModel.State(
            now = SystemTimeSource.now(),
            permissions = emptySet(),
            devices = emptyList(),
            isDebug = false,
            isBluetoothEnabled = true,
            effectiveMode = MonitorMode.AUTOMATIC,
            profiles = listOf(MockPodDataProvider.profile("My AirPods", PodModel.AIRPODS_PRO2)),
            upgradeInfo = MockPodDataProvider.fossInfo(),
            showUnmatchedDevices = false,
        ),
        onRequestPermission = {},
        onBluetoothSettings = {},
        onManageDevices = {},
        onSettings = {},
        onUpgrade = {},
        onToggleUnmatched = {},
    )
}

@Preview2
@Composable
private fun OverviewScreenMonitoringOffPreview() = PreviewWrapper {
    OverviewScreen(
        state = OverviewViewModel.State(
            now = SystemTimeSource.now(),
            permissions = emptySet(),
            devices = emptyList(),
            isDebug = false,
            isBluetoothEnabled = true,
            effectiveMode = MonitorMode.MANUAL,
            profiles = listOf(
                MockPodDataProvider.profile("My AirPods", PodModel.AIRPODS_PRO2, address = null),
            ),
            upgradeInfo = MockPodDataProvider.fossInfo(),
            showUnmatchedDevices = false,
        ),
        onRequestPermission = {},
        onBluetoothSettings = {},
        onManageDevices = {},
        onSettings = {},
        onUpgrade = {},
        onToggleUnmatched = {},
    )
}
