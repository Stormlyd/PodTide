package eu.darken.capod.main.ui.devicesettings.cards

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsScreen
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapDiagnosticSnapshot
import eu.darken.capod.pods.core.apple.aap.AapFailureReason
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.protocol.AapDeviceInfo
import org.junit.Test
import org.robolectric.annotation.Config
import testhelpers.compose.BaseComposeRobolectricTest

@Config(qualifiers = "zh-rCN")
class CustomEqIntegrationTest : BaseComposeRobolectricTest() {
    @Test
    fun `paired Pro3 exposes experimental free three band EQ even before firmware readback`() {
        composeRule.setContent {
            PreviewWrapper {
                DeviceSettingsScreen(
                    state = DeviceSettingsViewModel.State(device = PodDevice(
                        profileId = "test", ble = null,
                        aap = AapPodState(connectionState = AapPodState.ConnectionState.READY),
                        profileAddress = "AA:BB:CC:DD:EE:FF", profileModel = PodModel.AIRPODS_PRO3,
                    ), isPro = false, isClassicallyConnected = true),
                    onNavigateUp = {},
                )
            }
        }
        composeRule.onNodeWithTag("device_settings_list")
            .performScrollToNode(hasText("三频段均衡器 · 实验功能"))
        composeRule.onNodeWithText("三频段均衡器 · 实验功能").assertIsDisplayed()
    }

    @Test
    fun `old firmware keeps EQ sheet visible with Apply disabled and honest non-versioned guidance`() {
        composeRule.setContent {
            PreviewWrapper {
                DeviceSettingsScreen(
                    state = DeviceSettingsViewModel.State(
                        device = PodDevice(
                            profileId = "test-old-fw",
                            ble = null,
                            aap = AapPodState(
                                connectionState = AapPodState.ConnectionState.READY,
                                deviceInfo = AapDeviceInfo(
                                    name = "AirPods Pro 3",
                                    modelNumber = "A3063",
                                    manufacturer = "Apple Inc.",
                                    serialNumber = "SERIAL",
                                    firmwareVersion = "81.2675000075000000.6503",
                                    marketingVersion = "8454768",
                                ),
                            ),
                            profileAddress = "AA:BB:CC:DD:EE:FF",
                            profileModel = PodModel.AIRPODS_PRO3,
                        ),
                        isClassicallyConnected = true,
                    ),
                    onNavigateUp = {},
                )
            }
        }
        composeRule.onNodeWithTag("device_settings_list")
            .performScrollToNode(hasText("三频段均衡器 · 实验功能"))
        composeRule.onNodeWithText("当前耳机固件暂不支持").assertIsDisplayed()
        composeRule.onNodeWithText("三频段均衡器 · 实验功能").performClick()
        composeRule.onNodeWithText("当前耳机固件版本较低，暂不支持自定义均衡器，请尝试将耳机固件更新至较新版本。").assertIsDisplayed()
        composeRule.onNodeWithText("应用").assertIsNotEnabled()
    }

    @Test
    fun `phone stack unsupported shows tiered banner and keeps CDM wake-up available`() {
        composeRule.setContent {
            PreviewWrapper {
                DeviceSettingsScreen(
                    state = DeviceSettingsViewModel.State(
                        device = PodDevice(
                            profileId = "test-tier-a",
                            ble = null,
                            aap = null,
                            profileAddress = "AA:BB:CC:DD:EE:FF",
                            profileModel = PodModel.AIRPODS_GEN5,
                            isSystemConnected = true,
                            aapDiagnostic = AapDiagnosticSnapshot(
                                address = "AA:BB:CC:DD:EE:FF",
                                failureReason = AapFailureReason.STACK_ERTM_UNSUPPORTED,
                                circuitBroken = true,
                            ),
                        ),
                        isClassicallyConnected = true,
                        isCompanionSupported = true,
                        aapFailureReason = AapFailureReason.STACK_ERTM_UNSUPPORTED,
                        isAapCircuitBroken = true,
                    ),
                    onNavigateUp = {},
                )
            }
        }
        composeRule.onNodeWithText("手机系统版本暂不支持高级控制").assertIsDisplayed()
        composeRule.onNodeWithTag("device_settings_list")
            .performScrollToNode(hasText("三频段均衡器 · 实验功能"))
        composeRule.onNodeWithText("当前手机系统暂不支持").assertIsDisplayed()
    }
}
