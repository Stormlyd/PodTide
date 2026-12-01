package eu.darken.capod.main.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import eu.darken.capod.common.appleui.AppleFloatingTabBar
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideTab
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.locale.AppLanguage
import eu.darken.capod.common.theming.CapodTheme
import eu.darken.capod.common.theming.ThemeMode
import eu.darken.capod.common.theming.ThemeState
import eu.darken.capod.main.core.MonitorMode
import eu.darken.capod.main.core.sound.SoundLevelReading
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.main.ui.overview.OverviewViewModel
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.main.ui.shell.PodTideControlsTab
import eu.darken.capod.main.ui.shell.PodTideHomeTab
import eu.darken.capod.main.ui.shell.PodTideSettingsTab
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.profiles.core.ReactionConfig
import eu.darken.capod.reaction.core.headgesture.HeadGestureConfig
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import testhelpers.compose.BaseComposeRobolectricTest
import java.io.File
import java.time.Instant

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w400dp-h840dp-mdpi")
class PodTideUiPreviewTest : BaseComposeRobolectricTest() {

    private val now: Instant = Instant.parse("2026-11-30T08:00:00Z")

    private fun richAdaptiveDevice(): PodDevice {
        val base = MockPodDataProvider.dualPodFullyLoaded()
        val aap = base.aap!!.copy(
            connectionState = AapPodState.ConnectionState.READY,
            deviceInfo = AapDeviceInfo(
                name = "AirPods Pro 3",
                modelNumber = "A3063",
                manufacturer = "Apple Inc.",
                serialNumber = "H2PRO39988",
                firmwareVersion = "8A293c",
            ),
            settings = base.aap!!.settings + mapOf(
                AapSetting.AncMode::class to AapSetting.AncMode(
                    current = AapSetting.AncMode.Value.ADAPTIVE,
                    supported = listOf(
                        AapSetting.AncMode.Value.OFF,
                        AapSetting.AncMode.Value.TRANSPARENCY,
                        AapSetting.AncMode.Value.ADAPTIVE,
                        AapSetting.AncMode.Value.ON,
                    ),
                ),
                AapSetting.AdaptiveAudioNoise::class to AapSetting.AdaptiveAudioNoise(level = 72),
                AapSetting.ConversationalAwareness::class to AapSetting.ConversationalAwareness(enabled = true),
                AapSetting.CustomEq::class to AapSetting.CustomEq(state = 2, low = 55, mid = 50, high = 62),
                AapSetting.PersonalizedVolume::class to AapSetting.PersonalizedVolume(enabled = true),
                AapSetting.ToneVolume::class to AapSetting.ToneVolume(level = 75),
                AapSetting.VolumeSwipe::class to AapSetting.VolumeSwipe(enabled = true),
                AapSetting.MicrophoneMode::class to AapSetting.MicrophoneMode(AapSetting.MicrophoneMode.Mode.AUTO),
                AapSetting.AllowOffOption::class to AapSetting.AllowOffOption(enabled = true),
                AapSetting.DynamicEndOfCharge::class to AapSetting.DynamicEndOfCharge(enabled = true),
            ),
        )
        return base.copy(
            label = "我的 AirPods Pro 3",
            aap = aap,
            profileAddress = "AA:BB:CC:DD:EE:FF",
            reactions = ReactionConfig(
                autoConnect = true,
                showPopUpOnCaseOpen = true,
                showPopUpOnConnection = true,
                autoPlay = true,
                autoPause = true,
            ),
        )
    }

    private fun sampleGeneralState() = GeneralSettingsViewModel.State(
        isUpgradeLocked = false,
        showConnectedNotification = true,
        keepNotificationAfterDisconnect = false,
        showBatteryInStatusBar = true,
        isOffloadedFilteringDisabled = false,
        isOffloadedBatchingDisabled = false,
        useIndirectScanResultCallback = false,
        hideUnmatchedDevices = true,
        themeState = ThemeState(),
        showBottomPopup = true,
        showTopPopup = false,
        showLiveBatteryInNotification = true,
        monitoringEnabled = true,
        showIdleNotification = false,
    )

    private fun render(name: String, dark: Boolean, tab: PodTideTab) {
        val output = System.getenv("PODBRIDGE_PREVIEW_DIR")
        assumeNotNull(output)
        File(output!!).mkdirs()

        val device = richAdaptiveDevice()
        val profile = MockPodDataProvider.profile("我的 AirPods Pro 3", PodModel.AIRPODS_PRO3)
        val overviewState = OverviewViewModel.State(
            now = now,
            permissions = emptySet(),
            devices = listOf(device),
            isDebug = false,
            isBluetoothEnabled = true,
            effectiveMode = MonitorMode.ALWAYS,
            profiles = listOf(profile),
            upgradeInfo = MockPodDataProvider.fossInfo(),
            showUnmatchedDevices = false,
            batteryEstimates = mapOf(
                device.profileId!! to BatteryEstimate(
                    left = BatteryEstimate.Pod(310, 0.14f, BatteryEstimate.Source.LIVE),
                    right = BatteryEstimate.Pod(295, 0.15f, BatteryEstimate.Source.LIVE),
                ),
            ),
        )
        val deviceState = DeviceSettingsViewModel.State(
            device = device,
            profileLabel = profile.label,
            now = now,
            isCompanionSupported = true,
            isCompanionAssociated = true,
            batteryEstimateEnabled = true,
        )
        val generalState = sampleGeneralState()

        lateinit var view: View
        composeRule.setContent {
            view = LocalView.current
            CapodTheme(ThemeState(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT)) {
                val density = LocalDensity.current
                val palette = AppleTokens.palette
                CompositionLocalProvider(LocalDensity provides Density(density.density, 1f)) {
                    Box(Modifier.fillMaxSize().background(palette.canvas)) {
                        when (tab) {
                            PodTideTab.HOME -> PodTideHomeTab(
                                state = overviewState,
                                selectedProfileId = device.profileId,
                                onSelectProfile = {},
                                isForceConnecting = false,
                                soundLevelReading = SoundLevelReading(db = 46f, measuredAt = now, calibrationDb = 100),
                                soundLevelMeasuring = false,
                                soundLevelError = null,
                                soundCalibration = 100,
                                onStartSoundLevel = {},
                                onStopSoundLevel = {},
                                onSoundCalibrationChange = {},
                                onRequestPermission = {},
                                onBluetoothSettings = {},
                                onManageDevices = {},
                                onAddDevice = {},
                                onTroubleShooter = {},
                                onUpgrade = {},
                                onToggleUnmatched = {},
                                onAncModeChange = { _, _ -> },
                                onAdaptiveNoiseChange = { _, _ -> },
                                onConversationalAwarenessChange = { _, _ -> },
                                onCustomEqApply = {},
                                onForceConnect = {},
                                onOpenControlsTab = {},
                                onEditProfile = {},
                                onSetupPairedDevice = {},
                                onHeartRateClick = {},
                                onHeadPreviewClick = {},
                                onFindAirPodsClick = {},
                                onReviewNow = null,
                                onReviewDismiss = {},
                                bottomContentPadding = PaddingValues(),
                            )

                            PodTideTab.CONTROLS -> PodTideControlsTab(
                                profiles = listOf(profile),
                                selectedProfileId = profile.id,
                                onSelectProfile = {},
                                deviceState = deviceState,
                                generalState = generalState,
                                headGestureConfig = HeadGestureConfig(enabled = true, calls = true, media = false),
                                onAddDevice = {},
                                onEditProfile = {},
                                onAutoConnectChange = {},
                                onAutoConnectConditionChange = {},
                                onShowStatusPopUpChange = {},
                                onShowBottomPopupChange = {},
                                onMonitoringEnabledChange = {},
                                onAssociateCompanion = {},
                                onOpenBackgroundHelp = {},
                                onAutoPlayChange = {},
                                onStartMusicOnWearChange = {},
                                onAutoPauseChange = {},
                                onOnePodModeChange = {},
                                onConversationalAwarenessChange = {},
                                onConversationActionChange = {},
                                onConversationVolumeModeChange = {},
                                onConversationVolumeReductionChange = {},
                                onConversationVolumeTargetChange = {},
                                onSleepDetectionChange = {},
                                onPressControlsClick = {},
                                onListeningModeCycleChange = {},
                                onAllowOffOptionChange = {},
                                onNcWithOneAirPodChange = {},
                                onVolumeSwipeChange = {},
                                onVolumeSwipeLengthChange = {},
                                onHeadGestureConfigChange = {},
                                onHeadPreviewClick = {},
                                onPersonalizedVolumeChange = {},
                                onToneVolumeChange = {},
                                onMicrophoneModeChange = {},
                                onDynamicEndOfChargeChange = {},
                                onNotifyWhenChargedChange = {},
                                onChargedThresholdChange = {},
                                onChargedSlotScopeChange = {},
                                onNotifyWhenCaseLowChange = {},
                                onCaseLowThresholdChange = {},
                                onBatteryEstimateEnabledChange = {},
                                onResetBatteryEstimate = {},
                                bottomContentPadding = PaddingValues(),
                            )

                            PodTideTab.SETTINGS -> PodTideSettingsTab(
                                deviceState = deviceState,
                                generalState = generalState,
                                selectedLanguage = AppLanguage.SIMPLIFIED_CHINESE,
                                onLanguageSelected = {},
                                onRenameDevice = {},
                                onManageDevices = {},
                                onAddDevice = {},
                                onFindAirPodsClick = {},
                                onShowIdleNotificationChanged = {},
                                onShowLiveBatteryInNotificationChanged = {},
                                onShowConnectedNotificationChanged = {},
                                onKeepNotificationAfterDisconnectChanged = {},
                                onShowBatteryInStatusBarChanged = {},
                                onHideUnmatchedDevicesChanged = {},
                                onThemeModeSelected = {},
                                onThemeStyleSelected = {},
                                onThemeColorSelected = {},
                                onTroubleShooter = {},
                                onOffloadedFilteringDisabledChanged = {},
                                onOffloadedBatchingDisabledChanged = {},
                                onUseIndirectScanResultCallbackChanged = {},
                                onSupport = {},
                                onWiki = {},
                                onChangelog = {},
                                onAcknowledgements = {},
                                onPrivacyPolicy = {},
                                bottomContentPadding = PaddingValues(),
                            )
                        }

                        AppleFloatingTabBar(
                            selectedTab = tab,
                            onSelectTab = {},
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val bitmap = composeRule.runOnIdle {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(output, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun homeLight() = render("PodTide-home-light.png", dark = false, tab = PodTideTab.HOME)
    @Test fun homeDark() = render("PodTide-home-dark.png", dark = true, tab = PodTideTab.HOME)
    @Test fun controlsLight() = render("PodTide-controls-light.png", dark = false, tab = PodTideTab.CONTROLS)
    @Test fun settingsLight() = render("PodTide-settings-light.png", dark = false, tab = PodTideTab.SETTINGS)
    @Test fun settingsDark() = render("PodTide-settings-dark.png", dark = true, tab = PodTideTab.SETTINGS)
}
