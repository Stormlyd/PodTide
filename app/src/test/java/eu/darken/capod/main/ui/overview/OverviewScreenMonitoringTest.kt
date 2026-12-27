package eu.darken.capod.main.ui.overview

import android.content.Context
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.compose.foundation.layout.PaddingValues
import eu.darken.capod.R
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.common.compose.preview.MOCK_NOW
import eu.darken.capod.common.compose.preview.MockPodDataProvider
import eu.darken.capod.common.theming.ThemeState
import eu.darken.capod.main.core.MonitorMode
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.main.ui.shell.PodTideControlsTab
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.cache.CachedDeviceState
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.pods.core.apple.ble.formatBatteryDurationShort
import eu.darken.capod.reaction.core.headgesture.HeadGestureConfig
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config
import testhelpers.compose.BaseComposeRobolectricTest

class OverviewScreenMonitoringTest : BaseComposeRobolectricTest() {

    private val context: Context
        get() = ApplicationProvider.getApplicationContext()

    private fun state(
        effectiveMode: MonitorMode,
        address: String?,
    ) = OverviewViewModel.State(
        now = MOCK_NOW,
        permissions = emptySet(),
        devices = emptyList(),
        isDebug = false,
        isBluetoothEnabled = true,
        effectiveMode = effectiveMode,
        profiles = listOf(
            MockPodDataProvider.profile("My Headphones", PodModel.AIRPODS_PRO2, address = address),
        ),
        upgradeInfo = MockPodDataProvider.fossInfo(),
        showUnmatchedDevices = false,
    )

    @Test
    fun `MANUAL mode states that background monitoring is off`() {
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(effectiveMode = MonitorMode.MANUAL, address = null),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        composeRule.onAllNodesWithText(context.getString(R.string.overview_monitoring_off_label))
            .assertCountEquals(1)
        composeRule.onAllNodesWithText(context.getString(R.string.overview_monitoring_active_label))
            .assertCountEquals(0)
    }

    @Test
    fun `the setup action invokes the callback`() {
        var clicked = false

        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(effectiveMode = MonitorMode.MANUAL, address = null),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                    onSetupPairedDevice = { clicked = true },
                )
            }
        }

        composeRule.onNodeWithText(context.getString(R.string.overview_monitoring_off_action))
            .performSemanticsAction(SemanticsActions.OnClick)

        composeRule.runOnIdle {
            assertTrue(clicked)
        }
    }

    @Test
    fun `AUTOMATIC mode without devices keeps the searching card`() {
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(effectiveMode = MonitorMode.AUTOMATIC, address = "AA:BB:CC:DD:EE:FF"),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        composeRule.onAllNodesWithText(context.getString(R.string.overview_monitoring_active_label))
            .assertCountEquals(1)
        composeRule.onAllNodesWithText(context.getString(R.string.overview_monitoring_off_label))
            .assertCountEquals(0)
    }

    @Test
    fun `overview keeps settings access without the temporary scan chooser`() {
        var settingsOpened = false
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(effectiveMode = MonitorMode.AUTOMATIC, address = null),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = { settingsOpened = true },
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        composeRule.onAllNodesWithText("Background scan")
            .assertCountEquals(0)
        composeRule.onNodeWithContentDescription(context.getString(R.string.settings_general_label))
            .assertExists().performClick()
        composeRule.runOnIdle { assertTrue(settingsOpened) }
    }

    @Test
    @Config(qualifiers = "w400dp-h1000dp")
    fun selectingAnOfflineProfileRemovesPreviousDeviceControls() {
        val live = MockPodDataProvider.profile("Live", PodModel.AIRPODS_PRO2)
        val offline = MockPodDataProvider.profile("Other pair", PodModel.AIRPODS_GEN1)
        val device = MockPodDataProvider.dualPodFullyLoaded().copy(profileId = live.id, profileAddress = live.address)
        val overview = state(MonitorMode.ALWAYS, live.address).copy(
            profiles = listOf(live, offline),
            devices = listOf(device),
        )
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = overview,
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }
        val eq = context.getString(R.string.podtide_tile_eq_title)
        composeRule.onNodeWithText(eq).assertExists()
        composeRule.onNodeWithText(offline.label).performClick()
        composeRule.onNodeWithText(eq).assertDoesNotExist()
        composeRule.onNodeWithText(context.getString(R.string.device_settings_not_connected_label)).assertExists()
        composeRule.onNodeWithText(live.label).performClick()
        composeRule.onNodeWithText(eq).assertExists()
    }

    @Test
    @Config(qualifiers = "w400dp-h1000dp")
    fun homeShowsUsefulReadingsAndSettingsWithoutOpeningDetails() {
        val live = MockPodDataProvider.profile("Daily pair", PodModel.AIRPODS_PRO2)
        val device = MockPodDataProvider.dualPodFullyLoaded().copy(profileId = live.id, profileAddress = live.address)
        val estimate = BatteryEstimate(
            left = BatteryEstimate.Pod(310, 0.14f, BatteryEstimate.Source.LIVE),
            right = BatteryEstimate.Pod(295, 0.15f, BatteryEstimate.Source.LIVE),
        )
        val overview = state(MonitorMode.ALWAYS, live.address).copy(
            profiles = listOf(live),
            devices = listOf(device),
            batteryEstimates = mapOf(live.id to estimate),
        )
        var opened: String? = null
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = overview,
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                    onDeviceSettings = { opened = it.profileId },
                )
            }
        }

        composeRule.onNodeWithText(device.model.label).assertIsDisplayed()
        composeRule.onNodeWithText(formatBatteryDurationShort(context, 310)).assertIsDisplayed()
        composeRule.onNodeWithText(formatBatteryDurationShort(context, 295)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.pods_microphone_label), substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText(context.getString(R.string.pods_inear_label), substring = true).assertCountEquals(2)
        composeRule.onNodeWithText(context.resources.getQuantityString(R.plurals.battery_case_charges_approx, 2, 2))
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription(context.getString(R.string.device_settings_open_cd))
            .assertIsDisplayed().performClick()
        composeRule.runOnIdle { assertTrue(opened == live.id) }
    }

    @Test
    @Config(qualifiers = "w400dp-h1100dp")
    fun offlineConversationShowsWaitingAndCannotBeToggled() {
        val profile = MockPodDataProvider.profile("Offline", PodModel.AIRPODS_PRO2)
        val overview = state(MonitorMode.ALWAYS, profile.address).copy(
            profiles = listOf(profile),
            devices = listOf(MockPodDataProvider.dualPodCachedOnly().copy(profileId = profile.id)),
        )
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = overview,
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }
        composeRule.onNodeWithText(context.getString(R.string.podtide_tile_conversation_title))
            .assertIsNotEnabled()
            .assert(hasText(context.getString(R.string.podtide_tile_waiting_aap)))
        composeRule.onNodeWithText(context.getString(R.string.podtide_tile_off)).assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w400dp-h1100dp")
    fun adaptiveNoiseHidesHelperParagraphAndQuickListExposesSwitchAndRows() {
        val profile = MockPodDataProvider.profile("Adaptive Pro 3", PodModel.AIRPODS_PRO3)
        val base = MockPodDataProvider.dualPodFullyLoaded()
        val device = base.copy(
            profileId = profile.id,
            profileAddress = profile.address,
            ble = MockPodDataProvider.dualPodBatteries(model = PodModel.AIRPODS_PRO3).ble,
            aap = base.aap!!.copy(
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
                ),
            ),
        )
        val overview = state(MonitorMode.ALWAYS, profile.address).copy(
            profiles = listOf(profile),
            devices = listOf(device),
        )
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = overview,
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        // Noise control keeps title + state badge, removes helper explanation paragraph.
        composeRule.onNodeWithText(context.getString(R.string.adaptive_noise_strength_label)).assertExists()
        composeRule.onAllNodesWithText(context.getString(R.string.adaptive_noise_strength_description)).assertCountEquals(0)

        // Quick controls render single Apple grouped list with real switch + 3-band EQ + sound + heart rate.
        composeRule.onNodeWithText(context.getString(R.string.podtide_tile_conversation_title)).assertIsOn()
        composeRule.onNodeWithText("55 / 50 / 62").assertExists()
        composeRule.onNodeWithText(context.getString(R.string.podtide_tile_sound_level_title)).assertExists()
        composeRule.onNodeWithText(context.getString(R.string.podtide_tile_heart_rate_title)).assertExists()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun cachedTimestampShowsOnlyWhenCached() {
        val profile = MockPodDataProvider.profile("Pro 3", PodModel.AIRPODS_PRO3)
        val cached = MockPodDataProvider.dualPodCachedOnly().copy(profileId = profile.id)
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(MonitorMode.ALWAYS, profile.address).copy(
                        now = MOCK_NOW.plusSeconds(180),
                        profiles = listOf(profile),
                        devices = listOf(cached),
                    ),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }
        val cachedPrefix = context.getString(R.string.battery_cached_label, "").trim()
        composeRule.onNodeWithText(cachedPrefix, substring = true).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w393dp-h900dp")
    fun controlsTabShowsConciseRowsAndRevealsFullInfoDialog() {
        val profile = MockPodDataProvider.profile("Pro 3", PodModel.AIRPODS_PRO3)
        val device = MockPodDataProvider.dualPodFullyLoaded().copy(
            profileId = profile.id,
            profileAddress = profile.address,
            isSystemConnected = true,
        )
        val deviceState = DeviceSettingsViewModel.State(
            device = device,
            profileLabel = profile.label,
            now = MOCK_NOW,
            isCompanionSupported = true,
            isCompanionAssociated = false,
            batteryEstimateEnabled = true,
        )
        val generalState = GeneralSettingsViewModel.State(
            isUpgradeLocked = false,
            showConnectedNotification = true,
            keepNotificationAfterDisconnect = false,
            showBatteryInStatusBar = false,
            isOffloadedFilteringDisabled = false,
            isOffloadedBatchingDisabled = false,
            useIndirectScanResultCallback = false,
            hideUnmatchedDevices = false,
            themeState = ThemeState(),
            showBottomPopup = true,
            showTopPopup = false,
            showLiveBatteryInNotification = true,
            monitoringEnabled = true,
            showIdleNotification = false,
        )

        composeRule.setContent {
            PreviewWrapper {
                PodTideControlsTab(
                    profiles = listOf(profile),
                    selectedProfileId = profile.id,
                    onSelectProfile = {},
                    deviceState = deviceState,
                    generalState = generalState,
                    headGestureConfig = HeadGestureConfig(enabled = true),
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
            }
        }

        // Redundant cue is omitted on Auto connect; distinguishing cues stay inline; full description opens in info dialog.
        composeRule.onAllNodesWithText(context.getString(R.string.podtide_cue_autoconnect)).assertCountEquals(0)
        composeRule.onNodeWithText(context.getString(R.string.podtide_cue_popup_status)).assertIsDisplayed()
        composeRule.onNodeWithText(context.getString(R.string.podtide_badge_experimental)).assertIsDisplayed()
        composeRule.onAllNodesWithText(context.getString(R.string.settings_autoconnect_description)).assertCountEquals(0)
        val infoCd = context.getString(
            R.string.podtide_row_info_cd,
            context.getString(R.string.settings_autoconnect_label),
        )
        composeRule.onNodeWithContentDescription(infoCd).assertIsDisplayed().performClick()
        composeRule.onNodeWithText(context.getString(R.string.settings_autoconnect_description)).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun homeHeaderDeduplicatesModelLabelAndPreservesCustomAlias() {
        val defaultProfile = MockPodDataProvider.profile(PodModel.AIRPODS_PRO3.label, PodModel.AIRPODS_PRO3)
        val base = MockPodDataProvider.dualPodFullyLoaded()
        val defaultDevice = base.copy(
            profileId = defaultProfile.id,
            profileAddress = defaultProfile.address,
            label = PodModel.AIRPODS_PRO3.label,
            ble = MockPodDataProvider.dualPodBatteries(model = PodModel.AIRPODS_PRO3).ble,
        )
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(MonitorMode.ALWAYS, defaultProfile.address).copy(
                        profiles = listOf(defaultProfile),
                        devices = listOf(defaultDevice),
                    ),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        // Top header falls back to localized "My Earbuds" instead of repeating "AirPods Pro 3" twice.
        composeRule.onNodeWithText(context.getString(R.string.podtide_section_my_devices)).assertIsDisplayed()
        composeRule.onAllNodesWithText(PodModel.AIRPODS_PRO3.label).assertCountEquals(1)
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun mixedLiveBudsAndCachedCaseUsesCaseSpecificCacheLabel() {
        val profile = MockPodDataProvider.profile(PodModel.AIRPODS_PRO3.label, PodModel.AIRPODS_PRO3)
        val base = MockPodDataProvider.dualPodFullyLoaded()
        val liveBudsCachedCase = base.copy(
            profileId = profile.id,
            profileAddress = profile.address,
            label = PodModel.AIRPODS_PRO3.label,
            isSystemConnected = true,
            ble = MockPodDataProvider.dualPodBatteries(left = 1.0f, right = 1.0f, case = null, model = PodModel.AIRPODS_PRO3).ble,
            aap = base.aap!!.copy(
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
            ),
            cached = CachedDeviceState(
                profileId = profile.id,
                model = PodModel.AIRPODS_PRO3,
                address = profile.address,
                left = null,
                right = null,
                case = CachedDeviceState.CachedBatterySlot(1.0f, MOCK_NOW),
                lastSeenAt = MOCK_NOW,
            ),
        )
        composeRule.setContent {
            PreviewWrapper {
                OverviewScreen(
                    state = state(MonitorMode.ALWAYS, profile.address).copy(
                        now = MOCK_NOW.plusSeconds(180),
                        profiles = listOf(profile),
                        devices = listOf(liveBudsCachedCase),
                    ),
                    onRequestPermission = {},
                    onBluetoothSettings = {},
                    onManageDevices = {},
                    onSettings = {},
                    onUpgrade = {},
                    onToggleUnmatched = {},
                )
            }
        }

        val caseCachedPrefix = context.getString(R.string.battery_case_cached_label, "").trim()
        composeRule.onNodeWithText(caseCachedPrefix, substring = true).assertIsDisplayed()
        composeRule.onAllNodesWithText(context.getString(R.string.podtide_battery_source_cache)).assertCountEquals(1)
    }
}
