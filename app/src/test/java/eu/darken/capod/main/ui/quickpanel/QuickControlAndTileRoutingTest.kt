package eu.darken.capod.main.ui.quickpanel

import android.app.Application
import android.media.AudioDeviceInfo
import android.service.quicksettings.Tile
import eu.darken.capod.R
import eu.darken.capod.common.coroutine.DispatcherProvider
import eu.darken.capod.main.core.AncTileClickAction
import eu.darken.capod.main.ui.overview.cards.components.orderAncModesForDisplay
import eu.darken.capod.main.ui.tile.AncTileService
import eu.darken.capod.main.ui.tile.AncTileState
import eu.darken.capod.main.ui.widget.WidgetRenderState
import eu.darken.capod.monitor.core.DeviceMonitor
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.monitor.core.worker.MonitorControl
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.pods.core.apple.aap.AapConnectionManager
import eu.darken.capod.pods.core.apple.aap.AapPodState
import eu.darken.capod.pods.core.apple.aap.AapRenewReason
import eu.darken.capod.pods.core.apple.aap.protocol.AapCommand
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import eu.darken.capod.profiles.core.AppleDeviceProfile
import eu.darken.capod.profiles.core.DeviceProfile
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], application = Application::class)
class QuickControlAndTileRoutingTest {

    private val addrA = "AA:BB:CC:DD:EE:01"
    private val addrB = "AA:BB:CC:DD:EE:02"

    private val profileA = AppleDeviceProfile(id = "prof-a", label = "Work Pro 3", model = PodModel.AIRPODS_PRO3, address = addrA)
    private val profileB = AppleDeviceProfile(id = "prof-b", label = "Home Gen 5", model = PodModel.AIRPODS_GEN5, address = addrB)

    private fun testDispatchers(): DispatcherProvider {
        val d = UnconfinedTestDispatcher()
        return object : DispatcherProvider {
            override val Main: CoroutineDispatcher = d
            override val MainImmediate: CoroutineDispatcher = d
            override val Default: CoroutineDispatcher = d
            override val IO: CoroutineDispatcher = d
            override val Unconfined: CoroutineDispatcher = d
        }
    }

    private fun readyDevice(profile: AppleDeviceProfile, isAudioConnected: Boolean = true): PodDevice = PodDevice(
        profileId = profile.id,
        label = profile.label,
        ble = null,
        aap = AapPodState(
            connectionState = AapPodState.ConnectionState.READY,
            settings = mapOf(
                AapSetting.AncMode::class to AapSetting.AncMode(
                    current = AapSetting.AncMode.Value.ON,
                    supported = AapSetting.AncMode.Value.entries,
                ),
            ),
        ),
        profileAddress = profile.address,
        profileModel = profile.model,
        isSystemConnected = isAudioConnected,
    )

    @Test
    fun `tile click action preserves CYCLE_MODE for upgraded users and defaults to OPEN_PANEL for fresh installs`() {
        AncTileClickAction.resolve(stored = null, isOnboardingDone = true) shouldBe AncTileClickAction.CYCLE_MODE
        AncTileClickAction.resolve(stored = null, isOnboardingDone = false) shouldBe AncTileClickAction.OPEN_PANEL
        AncTileClickAction.resolve(stored = AncTileClickAction.OPEN_PANEL, isOnboardingDone = true) shouldBe AncTileClickAction.OPEN_PANEL
        AncTileClickAction.resolve(stored = AncTileClickAction.CYCLE_MODE, isOnboardingDone = false) shouldBe AncTileClickAction.CYCLE_MODE
    }

    @Test
    fun `OPEN_PANEL tile mode never cycles ANC and keeps unavailable states clickable`() {
        val active = AncTileState.Active(
            current = AapSetting.AncMode.Value.ON,
            pending = null,
            visible = AapSetting.AncMode.Value.entries,
            deviceLabel = "AirPods Pro 3",
            deviceAddress = addrA,
            profileId = profileA.id,
        )

        AncTileService.resolveClickDecision(active, AncTileClickAction.OPEN_PANEL) shouldBe
            AncTileService.Companion.TileClickDecision.OPEN_QUICK_PANEL
        AncTileService.resolveClickDecision(active, AncTileClickAction.CYCLE_MODE) shouldBe
            AncTileService.Companion.TileClickDecision.CYCLE_ANC_MODE

        listOf(
            AncTileState.Connecting,
            AncTileState.NotConnected,
            AncTileState.NoAncSupport,
            AncTileState.NoDevice,
        ).forEach { state ->
            AncTileService.resolveClickDecision(state, AncTileClickAction.OPEN_PANEL) shouldBe
                AncTileService.Companion.TileClickDecision.OPEN_QUICK_PANEL
            AncTileService.resolveTileVisualState(state, AncTileClickAction.OPEN_PANEL) shouldBe Tile.STATE_INACTIVE

            AncTileService.resolveClickDecision(state, AncTileClickAction.CYCLE_MODE) shouldBe
                AncTileService.Companion.TileClickDecision.NO_OP
            AncTileService.resolveTileVisualState(state, AncTileClickAction.CYCLE_MODE) shouldBe Tile.STATE_UNAVAILABLE
        }
    }

    @Test
    fun `audio route guard allows writes only when target Bluetooth media output is active`() {
        val a2dpTarget = QuickControlAudioRouteGuard.OutputSnapshot(
            type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            address = addrA,
            productName = "AirPods Pro 3",
        )
        val a2dpOther = QuickControlAudioRouteGuard.OutputSnapshot(
            type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            address = addrB,
            productName = "Other Headset",
        )
        val a2dpRedacted = QuickControlAudioRouteGuard.OutputSnapshot(
            type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            address = "00:00:00:00:00:00",
            productName = "AirPods",
        )
        val speaker = QuickControlAudioRouteGuard.OutputSnapshot(
            type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            address = "",
            productName = "Phone",
        )

        // Active target A2DP -> allowed
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, true, listOf(speaker, a2dpTarget)) shouldBe true
        // Switched to speaker only -> blocked
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, true, listOf(speaker)) shouldBe false
        // Switched to a different BT headset -> blocked
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, true, listOf(speaker, a2dpOther)) shouldBe false
        // Audio disconnected -> blocked even if stale A2DP output entry exists
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, false, listOf(a2dpTarget)) shouldBe false
        // Platform-redacted MAC with audio connected -> allowed
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, true, listOf(speaker, a2dpRedacted)) shouldBe true
        QuickControlAudioRouteGuard.evaluateRouteSafety(addrA, false, listOf(speaker, a2dpRedacted)) shouldBe false
    }

    @Test
    fun `QuickControlViewModel pins explicit target, disambiguates multiple devices, and halts volume write on route change`() = runTest {
        val devicesFlow = MutableStateFlow<List<PodDevice>>(listOf(readyDevice(profileA), readyDevice(profileB)))
        val profilesFlow = MutableStateFlow<List<DeviceProfile>>(listOf(profileA, profileB))
        val deviceMonitor = mockk<DeviceMonitor>(relaxed = true) {
            every { devices } returns devicesFlow
        }
        val profilesRepo = mockk<DeviceProfilesRepo>(relaxed = true) {
            every { profiles } returns profilesFlow
        }
        val aapManager = mockk<AapConnectionManager>(relaxed = true)
        val monitorControl = mockk<MonitorControl>(relaxed = true)
        val routeGuard = mockk<QuickControlAudioRouteGuard>()
        var routeSafeNow = true
        every { routeGuard.isMediaRoutedToTarget(any(), any()) } answers { routeSafeNow }
        every { routeGuard.readVolume(any(), any()) } answers {
            QuickControlAudioRouteGuard.VolumeSnapshot(currentIndex = 8, maxIndex = 15, routeSafe = routeSafeNow)
        }
        every { routeGuard.writeVolumeIfRouted(any(), any(), any()) } answers { routeSafeNow }

        val vm = QuickControlViewModel(
            dispatcherProvider = testDispatchers(),
            deviceMonitor = deviceMonitor,
            profilesRepo = profilesRepo,
            aapManager = aapManager,
            monitorControl = monitorControl,
            routeGuard = routeGuard,
        )

        // 1. Implicit launch with two connected devices must ask user to choose instead of guessing.
        vm.initialize(requestedProfileId = null, source = QuickControlActivity.SOURCE_TILE)
        val selection = vm.state.value.resolution.shouldBeInstanceOf<QuickControlViewModel.TargetResolution.SelectionRequired>()
        selection.candidates.map { it.profileId } shouldBe listOf(profileA.id, profileB.id)
        // Writes are ignored until a target is chosen.
        vm.setAncMode(AapSetting.AncMode.Value.TRANSPARENCY)
        coVerify(exactly = 0) { aapManager.sendCommand(any(), any()) }

        // 2. Explicit pin binds strictly to profileA.
        vm.initialize(requestedProfileId = profileA.id, source = QuickControlActivity.SOURCE_BATTERY_WIDGET)
        val pinned = vm.state.value.resolution.shouldBeInstanceOf<QuickControlViewModel.TargetResolution.Pinned>()
        pinned.profileId shouldBe profileA.id

        // Reload calls unified probeOrRefresh(USER).
        vm.reloadStatus()
        coVerify(exactly = 1) { aapManager.probeOrRefresh(addrA, AapRenewReason.USER) }

        // ANC write targets pinned address only.
        vm.setAncMode(AapSetting.AncMode.Value.TRANSPARENCY)
        coVerify(exactly = 1) { aapManager.sendCommand(addrA, AapCommand.SetAncMode(AapSetting.AncMode.Value.TRANSPARENCY)) }

        // Volume write succeeds while routed to target, then stops immediately when route switches away.
        vm.setMediaVolumeFraction(0.6f)
        verify(exactly = 1) { routeGuard.writeVolumeIfRouted(9, addrA, true) }

        routeSafeNow = false
        vm.setMediaVolumeFraction(0.9f)
        verify(exactly = 0) { routeGuard.writeVolumeIfRouted(14, addrA, true) }
        vm.state.value.routeChangedNotice shouldBe true

        // 3. If explicitly pinned target disappears, panel enters TargetUnavailable instead of hijacking profileB.
        devicesFlow.value = listOf(readyDevice(profileB))
        val unavailable = vm.state.value.resolution.shouldBeInstanceOf<QuickControlViewModel.TargetResolution.TargetUnavailable>()
        unavailable.requestedProfileId shouldBe profileA.id
        unavailable.otherCandidates.map { it.profileId } shouldBe listOf(profileB.id)
    }

    @Test
    fun `QuickControlActivity intents have distinct URIs across entries and targets`() {
        val ctx = RuntimeEnvironment.getApplication()
        val tileA = QuickControlActivity.createIntent(ctx, profileA.id, QuickControlActivity.SOURCE_TILE, 1)
        val notifA = QuickControlActivity.createIntent(ctx, profileA.id, QuickControlActivity.SOURCE_NOTIFICATION, 2)
        val notifB = QuickControlActivity.createIntent(ctx, profileB.id, QuickControlActivity.SOURCE_NOTIFICATION, 3)
        val widgetA = QuickControlActivity.createIntent(ctx, profileA.id, QuickControlActivity.SOURCE_BATTERY_WIDGET, 10)
        val ancWidgetA = QuickControlActivity.createIntent(ctx, profileA.id, QuickControlActivity.SOURCE_ANC_WIDGET, 11)

        val uris = listOf(tileA, notifA, notifB, widgetA, ancWidgetA).map { it.data }
        uris.distinct().size shouldBe 5
        tileA.filterEquals(notifA) shouldBe false
        notifA.filterEquals(notifB) shouldBe false
        widgetA.filterEquals(ancWidgetA) shouldBe false
    }

    @Test
    fun `widget preview uses white Pro 3 artwork and expanded selector uses Apple iOS mode order`() {
        val preview = WidgetRenderState.previewDualPod()
        preview.leftIcon shouldBe R.drawable.popup_pro_earbud
        preview.rightIcon shouldBe R.drawable.popup_pro_earbud
        preview.caseIcon shouldBe R.drawable.popup_pro_case

        val ordered = orderAncModesForDisplay(
            listOf(
                AapSetting.AncMode.Value.ON,
                AapSetting.AncMode.Value.OFF,
                AapSetting.AncMode.Value.ADAPTIVE,
                AapSetting.AncMode.Value.TRANSPARENCY,
            )
        )
        ordered shouldBe listOf(
            AapSetting.AncMode.Value.OFF,
            AapSetting.AncMode.Value.TRANSPARENCY,
            AapSetting.AncMode.Value.ADAPTIVE,
            AapSetting.AncMode.Value.ON,
        )
    }
}
