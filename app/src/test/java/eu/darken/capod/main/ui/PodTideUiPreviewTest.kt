package eu.darken.capod.main.ui

import android.content.Context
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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleFloatingTabBar
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideTab
import eu.darken.capod.common.compose.preview.MOCK_NOW
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.locale.AppLanguage
import eu.darken.capod.common.theming.CapodTheme
import eu.darken.capod.common.theming.ThemeColor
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
import eu.darken.capod.monitor.core.cache.CachedDeviceState
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapDiagnosticSnapshot
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.profiles.core.ReactionConfig
import eu.darken.capod.reaction.core.headgesture.HeadGestureConfig
import java.io.File
import java.time.Instant
import org.junit.Assume.assumeNotNull
import org.junit.Test
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import testhelpers.compose.BaseComposeRobolectricTest

@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "zh-rCN-w400dp-h840dp-mdpi")
class PodTideUiPreviewTest : BaseComposeRobolectricTest() {

    private val now = MOCK_NOW.plusSeconds(5)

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

    private fun pro3RealDeviceLike(): PodDevice {
        val base = richAdaptiveDevice()
        val aap = base.aap!!.copy(
            batteries = mapOf(
                AapPodState.BatteryType.LEFT to AapPodState.Battery(
                    type = AapPodState.BatteryType.LEFT,
                    percent = 1.0f,
                    charging = AapPodState.ChargingState.NOT_CHARGING,
                ),
                AapPodState.BatteryType.RIGHT to AapPodState.Battery(
                    type = AapPodState.BatteryType.RIGHT,
                    percent = 1.0f,
                    charging = AapPodState.ChargingState.NOT_CHARGING,
                ),
                AapPodState.BatteryType.CASE to AapPodState.Battery(
                    type = AapPodState.BatteryType.CASE,
                    percent = 1.0f,
                    charging = AapPodState.ChargingState.NOT_CHARGING,
                ),
            ),
            settings = base.aap!!.settings + mapOf(
                AapSetting.CustomEq::class to AapSetting.CustomEq(state = 2, low = 33, mid = 67, high = 22),
                AapSetting.AdaptiveAudioNoise::class to AapSetting.AdaptiveAudioNoise(level = 50),
            ),
        )
        return base.copy(
            label = "AirPods Pro 3",
            isSystemConnected = true,
            ble = MockPodDataProvider.dualPodBatteries(left = 1.0f, right = 1.0f, case = 1.0f, model = PodModel.AIRPODS_PRO3).ble,
            aap = aap,
        )
    }

    /** Matches user's real screenshot: ANC selected (not Adaptive), live L/R 100%, case 100% cached 3m ago, Conversation Awareness OFF, EQ 33/67/22, 65 dB. */
    private fun pro3UserScreenshotLike(): PodDevice {
        val base = pro3RealDeviceLike()
        val aap = base.aap!!.copy(
            batteries = mapOf(
                AapPodState.BatteryType.LEFT to AapPodState.Battery(
                    type = AapPodState.BatteryType.LEFT,
                    percent = 1.0f,
                    charging = AapPodState.ChargingState.NOT_CHARGING,
                ),
                AapPodState.BatteryType.RIGHT to AapPodState.Battery(
                    type = AapPodState.BatteryType.RIGHT,
                    percent = 1.0f,
                    charging = AapPodState.ChargingState.NOT_CHARGING,
                ),
            ),
            settings = base.aap!!.settings + mapOf(
                AapSetting.AncMode::class to AapSetting.AncMode(
                    current = AapSetting.AncMode.Value.ON,
                    supported = listOf(
                        AapSetting.AncMode.Value.OFF,
                        AapSetting.AncMode.Value.TRANSPARENCY,
                        AapSetting.AncMode.Value.ADAPTIVE,
                        AapSetting.AncMode.Value.ON,
                    ),
                ),
                AapSetting.ConversationalAwareness::class to AapSetting.ConversationalAwareness(enabled = false),
                AapSetting.CustomEq::class to AapSetting.CustomEq(state = 2, low = 33, mid = 67, high = 22),
            ),
        )
        return base.copy(
            label = "AirPods Pro 3",
            isSystemConnected = true,
            ble = MockPodDataProvider.dualPodBatteries(left = 1.0f, right = 1.0f, case = null, model = PodModel.AIRPODS_PRO3).ble,
            aap = aap,
            cached = CachedDeviceState(
                profileId = "preview-pro3-real",
                model = PodModel.AIRPODS_PRO3,
                address = "AA:BB:CC:DD:EE:FF",
                left = null,
                right = null,
                case = CachedDeviceState.CachedBatterySlot(1.0f, MOCK_NOW),
                isLeftCharging = false,
                isRightCharging = false,
                isCaseCharging = false,
                lastSeenAt = MOCK_NOW,
            ),
        )
    }

    private fun render(
        name: String,
        dark: Boolean,
        tab: PodTideTab,
        homeDevice: PodDevice? = null,
        expandDetails: Boolean = false,
        fontScale: Float = 1f,
        themeColor: ThemeColor = ThemeColor.BLUE,
        customNow: Instant = now,
        customEstimate: BatteryEstimate? = null,
        soundLevelDb: Float = 65f,
    ) {
        val output = System.getenv("PODBRIDGE_PREVIEW_DIR")
        assumeNotNull(output)
        File(output!!).mkdirs()

        val sample = homeDevice ?: richAdaptiveDevice().copy(
            isSystemConnected = true,
            ble = MockPodDataProvider.dualPodBatteries(model = PodModel.AIRPODS_PRO3).ble,
        )
        val profile = MockPodDataProvider.profile(sample.label ?: sample.model.label, sample.model)
        val device = sample.copy(profileId = profile.id)
        val estimate = customEstimate ?: BatteryEstimate(
            left = BatteryEstimate.Pod(464, 0.13f, BatteryEstimate.Source.LIVE),
            right = BatteryEstimate.Pod(405, 0.15f, BatteryEstimate.Source.LIVE),
        )
        val overviewState = OverviewViewModel.State(
            now = customNow,
            permissions = emptySet(),
            devices = listOf(device),
            isDebug = false,
            isBluetoothEnabled = true,
            effectiveMode = MonitorMode.ALWAYS,
            profiles = listOf(profile),
            upgradeInfo = MockPodDataProvider.fossInfo(),
            showUnmatchedDevices = false,
            batteryEstimates = mapOf(device.profileId!! to estimate),
        )
        val deviceState = DeviceSettingsViewModel.State(
            device = device,
            profileLabel = profile.label,
            now = customNow,
            isCompanionSupported = true,
            isCompanionAssociated = true,
            batteryEstimateEnabled = true,
        )
        val generalState = sampleGeneralState()

        lateinit var view: View
        composeRule.setContent {
            view = LocalView.current
            CapodTheme(ThemeState(mode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT, color = themeColor)) {
                val density = LocalDensity.current
                val palette = AppleTokens.palette
                CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                    Box(Modifier.fillMaxSize().background(palette.canvas)) {
                        when (tab) {
                            PodTideTab.HOME -> PodTideHomeTab(
                                state = overviewState,
                                selectedProfileId = device.profileId,
                                onSelectProfile = {},
                                isForceConnecting = false,
                                soundLevelReading = SoundLevelReading(db = soundLevelDb, measuredAt = customNow, calibrationDb = 100),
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
                                onRetryAap = {},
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
        if (expandDetails) {
            val context = ApplicationProvider.getApplicationContext<Context>()
            composeRule.onNodeWithText(context.getString(R.string.podtide_status_aap_ready)).performClick()
        }
        composeRule.waitForIdle()
        val bitmap = composeRule.runOnIdle {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }
        File(output, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h1440dp-mdpi")
    fun homeNarrowLargeText() = render(
        "PodTide-home-large-text.png", dark = false, tab = PodTideTab.HOME, fontScale = 1.35f,
    )

    @Test fun homeDetails() = render(
        "PodTide-home-details.png", dark = false, tab = PodTideTab.HOME, expandDetails = true,
    )

    @Test fun homeCharging() = render(
        "PodTide-home-charging.png", dark = false, tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.dualPodMonitoredMixed().copy(
            profileAddress = "AA:BB:CC:DD:EE:FF",
            isSystemConnected = true,
        ),
    )

    @Test fun homeCached() = render(
        "PodTide-home-cached.png", dark = true, tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.dualPodCachedOnly(),
    )

    @Test fun homeHeadset() = render(
        "PodTide-home-headset.png", dark = false, tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.singlePodBattery(0.12f).copy(profileAddress = "AA:BB:CC:DD:EE:FF"),
    )

    @Test fun homeChannelOccupied() = render(
        "PodTide-home-occupied.png", dark = false, tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.dualPodBatteries(
            left = 0.80f,
            right = 0.45f,
            case = 0.60f,
            model = PodModel.AIRPODS_PRO3,
        ).copy(
            label = "我的 AirPods Pro 3",
            profileAddress = "AA:BB:CC:DD:EE:FF",
            isSystemConnected = true,
            aap = null,
            aapDiagnostic = AapDiagnosticSnapshot(
                address = "AA:BB:CC:DD:EE:FF",
                failureReason = AapFailureReason.CHANNEL_CONTENTION,
                circuitBroken = true,
                sessionTaken = true,
                updatedAt = now,
            ),
        ),
    )

    @Test fun homeGen5QuickControls() {
        val base = richAdaptiveDevice()
        val gen5 = base.copy(
            label = "我的 AirPods 5",
            ble = MockPodDataProvider.dualPodBatteries(model = PodModel.AIRPODS_GEN5).ble,
            aap = base.aap!!.copy(
                deviceInfo = base.aap!!.deviceInfo!!.copy(
                    name = "AirPods 5",
                    modelNumber = "A3531",
                    firmwareVersion = "9B47",
                ),
            ),
        )
        render("PodTide-home-gen5.png", dark = false, tab = PodTideTab.HOME, homeDevice = gen5)
    }

    @Test fun homeLight() = render("PodTide-home-light.png", dark = false, tab = PodTideTab.HOME)
    @Test fun homeDark() = render("PodTide-home-dark.png", dark = true, tab = PodTideTab.HOME)
    @Test fun controlsLight() = render("PodTide-controls-light.png", dark = false, tab = PodTideTab.CONTROLS)
    @Test fun controlsDark() = render("PodTide-controls-dark.png", dark = true, tab = PodTideTab.CONTROLS)
    @Test fun settingsLight() = render("PodTide-settings-light.png", dark = false, tab = PodTideTab.SETTINGS)
    @Test fun settingsDark() = render("PodTide-settings-dark.png", dark = true, tab = PodTideTab.SETTINGS)

    // ── v4 Ocean Slate Real-Device & Edge-Case Verification Matrix ────────────
    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
    fun v4Home360ZhLight() = render(
        "v4-home-360dp-zh-light.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h860dp-xhdpi")
    fun v4Home360ZhFs115() = render(
        "v4-home-360dp-zh-fs115.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
        fontScale = 1.15f,
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h960dp-xhdpi")
    fun v4Home360ZhFs130() = render(
        "v4-home-360dp-zh-fs130.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
        fontScale = 1.30f,
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-xhdpi")
    fun v4Home393ZhLight() = render(
        "v4-home-393dp-zh-light.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-xhdpi")
    fun v4Home393ZhDark() = render(
        "v4-home-393dp-zh-dark.png",
        dark = true,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h800dp-xhdpi")
    fun v4Home320ZhLight() = render(
        "v4-home-320dp-zh-light.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h852dp-xhdpi")
    fun v4Home393EnLight() = render(
        "v4-home-393dp-en-light.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
    fun v4Home360Cached3m() {
        val baseCached = MockPodDataProvider.dualPodCachedOnly()
        val cached3m = baseCached.copy(
            label = "AirPods Pro 3",
            profileModel = PodModel.AIRPODS_PRO3,
            cached = baseCached.cached!!.copy(
                model = PodModel.AIRPODS_PRO3,
                left = CachedDeviceState.CachedBatterySlot(1.0f, MOCK_NOW),
                right = CachedDeviceState.CachedBatterySlot(1.0f, MOCK_NOW),
                case = CachedDeviceState.CachedBatterySlot(1.0f, MOCK_NOW),
                lastSeenAt = MOCK_NOW,
            ),
        )
        render(
            "v4-home-360dp-cached-3m.png",
            dark = false,
            tab = PodTideTab.HOME,
            homeDevice = cached3m,
            customNow = MOCK_NOW.plusSeconds(180),
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
    fun v4HomeLongNameSingleLow() = render(
        "v4-home-longname-single-low.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.dualPodBatteries(
            left = 0.14f,
            right = -1f,
            case = 0.08f,
            model = PodModel.AIRPODS_PRO3,
        ).copy(
            label = "办公室主力降噪 AirPods Pro 3 尊享纪念版",
            profileAddress = "AA:BB:CC:DD:EE:FF",
            isSystemConnected = true,
        ),
        customEstimate = BatteryEstimate(
            left = BatteryEstimate.Pod(48, 0.16f, BatteryEstimate.Source.LIVE),
            right = null,
        ),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
    fun v4HomeMaxBleOnly() = render(
        "v4-home-max-ble-only.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = MockPodDataProvider.singlePodBattery(0.12f).copy(
            label = "AirPods Max",
            profileAddress = "AA:BB:CC:DD:EE:FF",
            isSystemConnected = false,
        ),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-xhdpi")
    fun v4Home393ThemeAmber() = render(
        "v4-home-393dp-theme-amber.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3RealDeviceLike(),
        themeColor = ThemeColor.AMBER,
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h960dp-xhdpi")
    fun v4Controls393ZhLight() = render(
        "v4-controls-393dp-zh-light.png",
        dark = false,
        tab = PodTideTab.CONTROLS,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h960dp-xhdpi")
    fun v4Controls393ZhDark() = render(
        "v4-controls-393dp-zh-dark.png",
        dark = true,
        tab = PodTideTab.CONTROLS,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h960dp-xhdpi")
    fun v4Controls360ZhFs115() = render(
        "v4-controls-360dp-zh-fs115.png",
        dark = false,
        tab = PodTideTab.CONTROLS,
        homeDevice = pro3RealDeviceLike(),
        fontScale = 1.15f,
    )

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h960dp-xhdpi")
    fun v4Controls393EnLight() = render(
        "v4-controls-393dp-en-light.png",
        dark = false,
        tab = PodTideTab.CONTROLS,
        homeDevice = pro3RealDeviceLike(),
    )

    @Test
    @Config(qualifiers = "zh-rCN-w360dp-h800dp-xhdpi")
    fun v4Home360AncRealMatch() = render(
        "v4-home-360dp-anc-real-match.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3UserScreenshotLike(),
        customNow = MOCK_NOW.plusSeconds(180),
        soundLevelDb = 65f,
    )

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h852dp-xhdpi")
    fun v4Home393AncRealMatch() = render(
        "v4-home-393dp-anc-real-match.png",
        dark = false,
        tab = PodTideTab.HOME,
        homeDevice = pro3UserScreenshotLike(),
        customNow = MOCK_NOW.plusSeconds(180),
        soundLevelDb = 65f,
    )
}
