package eu.darken.capod.main.ui.devicesettings

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MOCK_NOW
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.error.ErrorEventHandler
import eu.darken.capod.common.navigation.NavigationEventHandler
import eu.darken.capod.main.ui.devicesettings.cards.BatteryHealthTexts
import eu.darken.capod.main.ui.devicesettings.cards.BatteryRuntimeWarningBanner
import eu.darken.capod.main.ui.devicesettings.cards.DeviceInfoBottomSheet
import eu.darken.capod.main.ui.devicesettings.cards.buildDeviceInfoDetailItems
import eu.darken.capod.main.ui.devicesettings.cards.buildModelLabel
import eu.darken.capod.main.ui.devicesettings.cards.rememberDeviceInfoDetailLabels
import eu.darken.capod.main.ui.devicesettings.dialogs.RenameDialog
import eu.darken.capod.main.ui.devicesettings.dialogs.SystemRenameUnavailableDialog
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.main.ui.settings.general.SettingsHelpLauncher
import eu.darken.capod.main.ui.shell.PodTideDeviceControlsContent
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.reaction.core.autoconnect.AutoConnectCondition
import eu.darken.capod.reaction.core.charged.ChargedSlotScope
import eu.darken.capod.reaction.core.conversation.ConversationAction
import eu.darken.capod.reaction.core.conversation.ConversationVolumeMode
import eu.darken.capod.reaction.core.headgesture.HeadGestureConfig
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
fun DeviceSettingsScreenHost(
    profileId: String,
    vm: DeviceSettingsViewModel = hiltViewModel(),
    generalVm: GeneralSettingsViewModel = hiltViewModel(),
) {
    ErrorEventHandler(vm)
    ErrorEventHandler(generalVm)
    NavigationEventHandler(vm)
    NavigationEventHandler(generalVm)

    LaunchedEffect(profileId) { vm.initialize(profileId) }

    val context = LocalContext.current
    val resources = LocalResources.current
    val snackbarHostState = remember { SnackbarHostState() }
    var showRenameUnavailableDialog by rememberSaveable { mutableStateOf(false) }
    var showListeningModeCycleDialog by rememberSaveable { mutableStateOf(false) }
    var showBackgroundHelpDialog by rememberSaveable { mutableStateOf(false) }
    var helpLaunchFailed by remember { mutableStateOf(false) }
    val state by vm.state.collectAsStateWithLifecycle(initialValue = null)
    val generalState by generalVm.state.collectAsStateWithLifecycle(initialValue = null)
    val offRejectedMessage = stringResource(R.string.device_settings_anc_off_rejected_message)
    val ancNotConfirmedMessage = stringResource(R.string.anc_mode_not_confirmed_message)
    val chargeCapRejectedMessage = stringResource(R.string.device_settings_charge_cap_rejected_message)
    val customEqRejectedMessage = stringResource(R.string.custom_eq_not_confirmed)
    val pendingInfoMessage = stringResource(R.string.device_settings_pending_info)
    val companionCreatedMessage = stringResource(R.string.settings_companion_wake_created)

    val companionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { /* result is reported through the CompanionDeviceManager callback */ }

    val hasPendingSettings = state?.device?.hasPendingSettings
    var lastPendingState by remember { mutableStateOf<Boolean?>(null) }
    LaunchedEffect(hasPendingSettings) {
        val current = hasPendingSettings ?: return@LaunchedEffect
        val previous = lastPendingState
        lastPendingState = current
        if (previous == false && current) {
            snackbarHostState.showSnackbar(pendingInfoMessage)
        }
    }

    LaunchedEffect(Unit) {
        vm.events.collect { event ->
            when (event) {
                DeviceSettingsViewModel.Event.OpenBluetoothSettings -> {
                    try {
                        context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                    } catch (_: SecurityException) {
                        // Some OEMs restrict launching Bluetooth settings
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

                DeviceSettingsViewModel.Event.OffModeRejectedByDevice -> {
                    snackbarHostState.showSnackbar(offRejectedMessage)
                }

                DeviceSettingsViewModel.Event.AncModeNotConfirmedByDevice -> {
                    snackbarHostState.showSnackbar(ancNotConfirmedMessage)
                }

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

    if (showBackgroundHelpDialog) {
        AlertDialog(
            onDismissRequest = { showBackgroundHelpDialog = false },
            title = { Text(stringResource(R.string.settings_background_help_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.settings_background_help_body))
                    Text(
                        stringResource(R.string.settings_background_help_path),
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    if (helpLaunchFailed) {
                        Text(
                            stringResource(R.string.settings_background_help_failure),
                            modifier = Modifier.padding(top = 12.dp),
                        )
                    }
                    Button(
                        onClick = {
                            helpLaunchFailed = !SettingsHelpLauncher.openAppDetails(context)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(top = 12.dp),
                    ) {
                        Text(stringResource(R.string.settings_background_help_open))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBackgroundHelpDialog = false }) {
                    Text(stringResource(android.R.string.ok))
                }
            },
        )
    }

    val currentState = state ?: return
    val headGestureConfig by vm.headGestureConfig.collectAsStateWithLifecycle()

    DeviceSettingsScreen(
        state = currentState,
        generalState = generalState,
        snackbarHostState = snackbarHostState,
        showListeningModeCycleDialog = showListeningModeCycleDialog,
        onShowListeningModeCycleDialogChange = { showListeningModeCycleDialog = it },
        onNavigateUp = { vm.navUp() },
        onAncModeChange = { vm.setAncMode(it) },
        onCustomEqApply = { vm.setCustomEq(it) },
        onConversationalAwarenessChange = { vm.setConversationalAwareness(it) },
        onConversationActionChange = { vm.setConversationAction(it) },
        onConversationVolumeReductionChange = { vm.setConversationVolumeReduction(it) },
        onConversationVolumeModeChange = { vm.setConversationVolumeMode(it) },
        onConversationVolumeTargetChange = { vm.setConversationVolumeTarget(it) },
        onNcWithOneAirPodChange = { vm.setNcWithOneAirPod(it) },
        onPersonalizedVolumeChange = { vm.setPersonalizedVolume(it) },
        onToneVolumeChange = { vm.setToneVolume(it) },
        onAdaptiveAudioNoiseChange = { vm.setAdaptiveAudioNoise(it) },
        onVolumeSwipeChange = { vm.setVolumeSwipe(it) },
        onVolumeSwipeLengthChange = { vm.setVolumeSwipeLength(it) },
        onMicrophoneModeChange = { vm.setMicrophoneMode(it) },
        onListeningModeCycleChange = { vm.setListeningModeCycle(it) },
        onAllowOffOptionChange = { vm.setAllowOffOption(it) },
        onSleepDetectionChange = { vm.setSleepDetection(it) },
        onDynamicEndOfChargeChange = { vm.setDynamicEndOfCharge(it) },
        onDeviceNameChange = { vm.setDeviceName(it) },
        onPressControlsClick = { vm.navToPressControls() },
        onHeartRateClick = { vm.navToHeartRate() },
        onHeadPreviewClick = { vm.navToHeadPreview() },
        headGestureConfig = headGestureConfig,
        onHeadGestureConfigChange = { vm.setHeadGestureConfig(it) },
        onEditProfile = { vm.navToEditProfile() },
        onForceConnect = { vm.forceConnect() },
        onRetryAap = { vm.retryAapConnection() },
        onUpgrade = { vm.launchUpgrade() },
        onOnePodModeChange = { vm.setOnePodMode(it) },
        onAutoPlayChange = { vm.setAutoPlay(it) },
        onAutoPauseChange = { vm.setAutoPause(it) },
        onStartMusicOnWearChange = { vm.setStartMusicOnWear(it) },
        onAutoConnectChange = { vm.setAutoConnect(it) },
        onAutoConnectConditionChange = { vm.setAutoConnectCondition(it) },
        onShowStatusPopUpChange = { vm.setShowStatusPopUp(it) },
        onShowBottomPopupChange = { generalVm.setShowBottomPopup(it) },
        onMonitoringEnabledChange = { generalVm.setMonitoringEnabled(it) },
        onOpenBackgroundHelp = {
            helpLaunchFailed = false
            showBackgroundHelpDialog = true
        },
        onNotifyWhenChargedChange = { vm.setNotifyWhenCharged(it) },
        onChargedThresholdChange = { vm.setChargedThreshold(it) },
        onChargedSlotScopeChange = { vm.setChargedSlotScope(it) },
        onNotifyWhenCaseLowChange = { vm.setNotifyWhenCaseLow(it) },
        onCaseLowThresholdChange = { vm.setCaseLowThreshold(it) },
        onOpenIssueTracker = { vm.openIssueTracker() },
        onOpenAapTracker = { vm.openAapCompatibilityTracker() },
        onBatteryEstimateEnabledChange = { vm.setBatteryEstimateEnabled(it) },
        onResetBatteryEstimate = { vm.resetBatteryEstimate() },
        onAssociateCompanion = { vm.associateCompanion() },
    )
}

@Composable
fun DeviceSettingsScreen(
    state: DeviceSettingsViewModel.State,
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    showListeningModeCycleDialog: Boolean = false,
    onShowListeningModeCycleDialogChange: (Boolean) -> Unit = {},
    onNavigateUp: () -> Unit,
    onAncModeChange: (AapSetting.AncMode.Value) -> Unit = {},
    onCustomEqApply: (AapSetting.CustomEq) -> Unit = {},
    onConversationalAwarenessChange: (Boolean) -> Unit = {},
    onConversationActionChange: (ConversationAction) -> Unit = {},
    onConversationVolumeReductionChange: (Int) -> Unit = {},
    onConversationVolumeModeChange: (ConversationVolumeMode) -> Unit = {},
    onConversationVolumeTargetChange: (Int) -> Unit = {},
    onNcWithOneAirPodChange: (Boolean) -> Unit = {},
    onPersonalizedVolumeChange: (Boolean) -> Unit = {},
    onToneVolumeChange: (Int) -> Unit = {},
    onAdaptiveAudioNoiseChange: (Int) -> Unit = {},
    onVolumeSwipeChange: (Boolean) -> Unit = {},
    onVolumeSwipeLengthChange: (AapSetting.VolumeSwipeLength.Value) -> Unit = {},
    onMicrophoneModeChange: (AapSetting.MicrophoneMode.Mode) -> Unit = {},
    onListeningModeCycleChange: (Int) -> Unit = {},
    onAllowOffOptionChange: (Boolean) -> Unit = {},
    onSleepDetectionChange: (Boolean) -> Unit = {},
    onDynamicEndOfChargeChange: (Boolean) -> Unit = {},
    onDeviceNameChange: (String) -> Unit = {},
    onPressControlsClick: () -> Unit = {},
    onEditProfile: () -> Unit = {},
    onForceConnect: () -> Unit = {},
    onUpgrade: () -> Unit = {},
    onOnePodModeChange: (Boolean) -> Unit = {},
    onAutoPlayChange: (Boolean) -> Unit = {},
    onAutoPauseChange: (Boolean) -> Unit = {},
    onStartMusicOnWearChange: (Boolean) -> Unit = {},
    onAutoConnectChange: (Boolean) -> Unit = {},
    onAutoConnectConditionChange: (AutoConnectCondition) -> Unit = {},
    onShowStatusPopUpChange: (Boolean) -> Unit = {},
    onNotifyWhenChargedChange: (Boolean) -> Unit = {},
    onChargedThresholdChange: (Int) -> Unit = {},
    onChargedSlotScopeChange: (ChargedSlotScope) -> Unit = {},
    onNotifyWhenCaseLowChange: (Boolean) -> Unit = {},
    onCaseLowThresholdChange: (Int) -> Unit = {},
    onOpenIssueTracker: () -> Unit = {},
    onOpenAapTracker: () -> Unit = {},
    onBatteryEstimateEnabledChange: (Boolean) -> Unit = {},
    onResetBatteryEstimate: () -> Unit = {},
    headGestureConfig: HeadGestureConfig? = null,
    onHeadGestureConfigChange: (HeadGestureConfig) -> Unit = {},
    onHeartRateClick: () -> Unit = {},
    onHeadPreviewClick: () -> Unit = {},
    onAssociateCompanion: () -> Unit = {},
    generalState: GeneralSettingsViewModel.State? = null,
    onShowBottomPopupChange: (Boolean) -> Unit = {},
    onMonitoringEnabledChange: (Boolean) -> Unit = {},
    onOpenBackgroundHelp: () -> Unit = {},
    onRetryAap: () -> Unit = {},
) {
    val palette = AppleTokens.palette
    val device = state.device
    var showDeviceDetails by rememberSaveable { mutableStateOf(false) }
    var showRenameDialog by rememberSaveable { mutableStateOf(false) }

    val locale = LocalConfiguration.current.locales[0]
    val zoneId = ZoneId.systemDefault()
    val dateFormatter = remember(locale, zoneId) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
            .withLocale(locale)
            .withZone(zoneId)
    }
    val detailLabels = rememberDeviceInfoDetailLabels()
    val batteryHealthTexts = when {
        state.batteryHealth != null -> BatteryHealthTexts(
            left = state.batteryHealth.left?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
            right = state.batteryHealth.right?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
            headset = state.batteryHealth.headset?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
        )
        state.batteryHealthPending -> BatteryHealthTexts(
            pending = stringResource(R.string.device_settings_info_battery_health_pending),
        )
        else -> null
    }
    val detailItems = if (device != null) {
        buildDeviceInfoDetailItems(
            info = device.deviceInfo,
            labels = detailLabels,
            formatDate = { instant -> dateFormatter.format(instant) },
            batteryHealth = batteryHealthTexts,
        )
    } else {
        emptyList()
    }

    LaunchedEffect(detailItems) {
        if (detailItems.isEmpty()) showDeviceDetails = false
    }

    if (showDeviceDetails && detailItems.isNotEmpty()) {
        DeviceInfoBottomSheet(
            items = detailItems,
            onDismiss = { showDeviceDetails = false },
        )
    }

    val currentDeviceName = device?.deviceInfo?.name?.takeIf { it.isNotBlank() }
    if (showRenameDialog && currentDeviceName != null) {
        RenameDialog(
            currentName = currentDeviceName,
            onConfirm = { newName ->
                onDeviceNameChange(newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    val topBarTitle = device?.label ?: state.profileLabel ?: stringResource(R.string.device_settings_title)
    val topBarSubtitle = device?.let { buildModelLabel(it) }
        ?: state.profileModel?.takeUnless { it == PodModel.UNKNOWN }?.label

    Scaffold(
        containerColor = palette.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = palette.canvas,
                    titleContentColor = palette.primaryInk,
                    navigationIconContentColor = palette.primaryInk,
                    actionIconContentColor = palette.primaryInk,
                ),
                title = {
                    Column {
                        Text(
                            text = topBarTitle,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (topBarSubtitle != null) {
                            Text(
                                text = topBarSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateUp) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = null,
                        )
                    }
                },
                actions = {
                    if (device?.isAapReady == true && currentDeviceName != null) {
                        IconButton(onClick = { showRenameDialog = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.device_settings_info_bt_name_label),
                                tint = palette.accent,
                            )
                        }
                    }
                    if (detailItems.isNotEmpty()) {
                        IconButton(onClick = { showDeviceDetails = true }) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = stringResource(R.string.device_settings_info_details_action),
                                tint = palette.accent,
                            )
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
    ) { paddingValues ->
        PodTideDeviceControlsContent(
            deviceState = state,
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
                .background(palette.canvas),
            listTestTag = "device_settings_list",
            contentPadding = PaddingValues(
                top = paddingValues.calculateTopPadding(),
                bottom = paddingValues.calculateBottomPadding() + 24.dp,
            ),
            externalShowCycleDialog = showListeningModeCycleDialog,
            onExternalShowCycleDialogChange = onShowListeningModeCycleDialogChange,
            headerContent = {
                val runtimeWarning = state.batteryRuntimeWarning
                if (device != null && device.hasSelectedPairedDevice && runtimeWarning != null) {
                    item("battery_runtime_warning") {
                        BatteryRuntimeWarningBanner(
                            slot = runtimeWarning.slot,
                            percent = runtimeWarning.reading.percent,
                            onClick = { showDeviceDetails = true },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            },
        )
    }
}

internal fun previewFullState(isPro: Boolean) = DeviceSettingsViewModel.State(
    device = PodDevice(
        profileId = "preview",
        label = "My AirPods Pro",
        ble = MockPodDataProvider.airPodsProWithKeys(),
        aap = AapPodState(
            connectionState = AapPodState.ConnectionState.READY,
            deviceInfo = AapDeviceInfo(
                name = "AirPods Pro",
                modelNumber = "A2699",
                manufacturer = "Apple Inc.",
                serialNumber = "W5J7KV0N04",
                firmwareVersion = "7A305",
                hardwareVersion = "1.0.0",
                leftEarbudSerial = "H3KL7HR926JY",
                rightEarbudSerial = "H3KL2AYL26K0",
                marketingVersion = "8454624",
                leftEarbudFirstPaired = Instant.ofEpochSecond(1697480211L),
                rightEarbudFirstPaired = Instant.ofEpochSecond(1697480211L),
            ),
            settings = mapOf(
                AapSetting.AncMode::class to AapSetting.AncMode(
                    current = AapSetting.AncMode.Value.ADAPTIVE,
                    supported = listOf(
                        AapSetting.AncMode.Value.OFF,
                        AapSetting.AncMode.Value.ON,
                        AapSetting.AncMode.Value.TRANSPARENCY,
                        AapSetting.AncMode.Value.ADAPTIVE,
                    ),
                ),
                AapSetting.ConversationalAwareness::class to AapSetting.ConversationalAwareness(enabled = true),
                AapSetting.NcWithOneAirPod::class to AapSetting.NcWithOneAirPod(enabled = true),
                AapSetting.PersonalizedVolume::class to AapSetting.PersonalizedVolume(enabled = false),
                AapSetting.ToneVolume::class to AapSetting.ToneVolume(level = 75),
                AapSetting.AdaptiveAudioNoise::class to AapSetting.AdaptiveAudioNoise(level = 50),
                AapSetting.PressSpeed::class to AapSetting.PressSpeed(value = AapSetting.PressSpeed.Value.DEFAULT),
                AapSetting.PressHoldDuration::class to AapSetting.PressHoldDuration(value = AapSetting.PressHoldDuration.Value.DEFAULT),
                AapSetting.VolumeSwipe::class to AapSetting.VolumeSwipe(enabled = true),
                AapSetting.VolumeSwipeLength::class to AapSetting.VolumeSwipeLength(value = AapSetting.VolumeSwipeLength.Value.DEFAULT),
                AapSetting.EndCallMuteMic::class to AapSetting.EndCallMuteMic(
                    muteMic = AapSetting.EndCallMuteMic.MuteMicMode.DOUBLE_PRESS,
                    endCall = AapSetting.EndCallMuteMic.EndCallMode.SINGLE_PRESS,
                ),
                AapSetting.DynamicEndOfCharge::class to AapSetting.DynamicEndOfCharge(enabled = true),
            ),
        ),
    ),
    now = MOCK_NOW,
    isPro = isPro,
    isClassicallyConnected = true,
)

@Preview2
@Composable
private fun DeviceSettingsFullProPreview() = PreviewWrapper {
    DeviceSettingsScreen(
        state = previewFullState(isPro = true),
        onNavigateUp = {},
    )
}

@Preview2
@Composable
private fun DeviceSettingsFullNonProPreview() = PreviewWrapper {
    DeviceSettingsScreen(
        state = previewFullState(isPro = false),
        onNavigateUp = {},
    )
}

@Preview2
@Composable
private fun DeviceSettingsInfoOnlyPreview() = PreviewWrapper {
    DeviceSettingsScreen(
        state = DeviceSettingsViewModel.State(
            device = PodDevice(
                profileId = "preview-info",
                label = "My AirPods Pro",
                ble = MockPodDataProvider.airPodsProMixed(),
                aap = null,
            ),
            now = MOCK_NOW,
        ),
        onNavigateUp = {},
    )
}
