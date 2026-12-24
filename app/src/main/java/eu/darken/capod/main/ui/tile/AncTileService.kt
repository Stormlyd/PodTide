package eu.darken.capod.main.ui.tile

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.SystemClock
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import dagger.hilt.android.AndroidEntryPoint
import eu.darken.capod.R
import eu.darken.capod.common.bluetooth.BluetoothAddress
import eu.darken.capod.common.coroutine.DispatcherProvider
import eu.darken.capod.common.debug.logging.Logging.Priority.VERBOSE
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.flow.throttleLatest
import eu.darken.capod.common.hasApiLevel
import eu.darken.capod.main.core.AncTileClickAction
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.main.ui.MainActivity
import eu.darken.capod.main.ui.components.iconDrawableRes
import eu.darken.capod.main.ui.components.shortLabel
import eu.darken.capod.main.ui.quickpanel.QuickControlActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/**
 * Quick Settings tile supporting both:
 * - [AncTileClickAction.OPEN_PANEL]: opens the LibrePods-style [QuickControlActivity] without
 *   invoking [sendNextMode], and keeps the tile clickable ([Tile.STATE_INACTIVE]) even while
 *   controls are temporarily unavailable so the user can inspect the reason and reload.
 * - [AncTileClickAction.CYCLE_MODE]: legacy direct ANC mode cycling for upgraded users or users
 *   who explicitly choose cycle mode.
 */
@AndroidEntryPoint
class AncTileService : TileService() {

    @Inject lateinit var dispatcherProvider: DispatcherProvider
    @Inject lateinit var sendCoordinator: AncTileSendCoordinator
    @Inject lateinit var stateStore: AncTileStateStore
    @Inject lateinit var generalSettings: GeneralSettings

    private var listenScope: CoroutineScope? = null
    private val instanceId = Integer.toHexString(System.identityHashCode(this))

    override fun onCreate() {
        super.onCreate()
        log(TAG, VERBOSE) { "onCreate(instance=$instanceId, sinceDestroy=${elapsedSinceLastDestroy()})" }
    }

    override fun onTileAdded() {
        log(TAG, VERBOSE) { "onTileAdded(instance=$instanceId)" }
        // Render a static placeholder so we never block SystemUI's bind path on a
        // first-emission DataStore/Billing read. onStartListening will fill in real state.
        renderTile(AncTileState.Connecting, AncTileClickAction.OPEN_PANEL)
    }

    override fun onStartListening() {
        log(TAG, VERBOSE) { "onStartListening(instance=$instanceId, sinceDestroy=${elapsedSinceLastDestroy()})" }
        listenScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + dispatcherProvider.Default)
        listenScope = scope
        scope.launch {
            combine(
                stateStore.state,
                generalSettings.ancTileClickAction,
            ) { state, action -> state to action }
                .throttleLatest(250)
                .collect { (state, action) ->
                    log(TAG, VERBOSE) { "collector: state=$state action=$action" }
                    withContext(dispatcherProvider.Main) { renderTile(state, action) }
                }
        }
    }

    override fun onStopListening() {
        log(TAG, VERBOSE) { "onStopListening(instance=$instanceId)" }
        listenScope?.cancel()
        listenScope = null
    }

    override fun onDestroy() {
        val now = SystemClock.elapsedRealtime()
        log(TAG, VERBOSE) { "onDestroy(instance=$instanceId)" }
        lastDestroyAt = now
        listenScope?.cancel()
        super.onDestroy()
    }

    override fun onClick() {
        log(TAG, VERBOSE) { "onClick(instance=$instanceId, sinceDestroy=${elapsedSinceLastDestroy()}) received tap" }
        val state = stateStore.currentState()
        val action = generalSettings.currentAncTileClickAction
        log(TAG, VERBOSE) { "onClick: resolved state=$state action=$action" }
        dispatchClick(state, action)
    }

    private fun dispatchClick(state: AncTileState, action: AncTileClickAction) {
        log(TAG, VERBOSE) { "dispatchClick(state=$state, action=$action)" }
        when (resolveClickDecision(state, action)) {
            TileClickDecision.OPEN_UPGRADE_OR_MAIN -> openMainActivityWithUpgrade()
            TileClickDecision.OPEN_QUICK_PANEL -> {
                val profileId = (state as? AncTileState.Active)?.profileId ?: stateStore.currentPrimaryProfileId()
                openQuickControlPanel(profileId)
            }
            TileClickDecision.CYCLE_ANC_MODE -> {
                if (state is AncTileState.Active) sendNextMode(state)
            }
            TileClickDecision.NO_OP -> Unit
        }
    }

    private fun sendNextMode(state: AncTileState.Active) {
        val nextMode = pickNextMode(state.visible, state.current, state.pending)
        log(TAG, VERBOSE) {
            "sendNextMode: visible=${state.visible} current=${state.current} pending=${state.pending} -> next=$nextMode"
        }
        if (nextMode == null || nextMode == (state.pending ?: state.current)) {
            log(TAG, VERBOSE) { "sendNextMode: no advance possible (visible=${state.visible})" }
            return
        }
        val address: BluetoothAddress = state.deviceAddress ?: run {
            log(TAG, WARN) { "sendNextMode: state has no device address" }
            return
        }

        sendCoordinator.scheduleSetAncMode(address, nextMode, 1.seconds)

        val optimisticState = state.copy(pending = nextMode)
        renderTile(optimisticState, AncTileClickAction.CYCLE_MODE)
    }

    private fun openQuickControlPanel(profileId: String?) {
        val intent = QuickControlActivity.createIntent(
            context = this,
            profileId = profileId,
            source = QuickControlActivity.SOURCE_TILE,
            discriminator = profileId?.hashCode() ?: 0,
        )
        launchActivityAndCollapse(intent, requestCode = 101)
    }

    private fun openMainActivityWithUpgrade() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_NAVIGATE_TO_UPGRADE, true)
        }
        launchActivityAndCollapse(intent, requestCode = 0)
    }

    private fun launchActivityAndCollapse(intent: Intent, requestCode: Int) {
        if (hasApiLevel(34)) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun renderTile(state: AncTileState, action: AncTileClickAction) {
        val tile = qsTile ?: run {
            log(TAG, VERBOSE) { "renderTile: skipped, qsTile is null (state=$state)" }
            return
        }
        log(TAG, VERBOSE) { "renderTile: state=$state action=$action" }
        val baseLabel = getString(R.string.tile_anc_label)

        val tileState = resolveTileVisualState(state, action)
        val (subtitle, iconRes) = when (state) {
            AncTileState.NotPro -> getString(R.string.common_upgrade_required_label) to R.drawable.ic_anc_off
            AncTileState.PermissionRequired ->
                getString(R.string.tile_anc_subtitle_permission_required) to R.drawable.ic_anc_off
            AncTileState.BluetoothOff ->
                getString(R.string.tile_anc_subtitle_bluetooth_off) to R.drawable.ic_anc_off
            AncTileState.NoDevice ->
                getString(R.string.tile_anc_subtitle_no_device) to R.drawable.ic_anc_off
            AncTileState.NoAncSupport ->
                getString(R.string.tile_anc_subtitle_no_anc_support) to R.drawable.ic_anc_off
            AncTileState.NotConnected ->
                getString(R.string.anc_widget_aap_not_connected_label) to R.drawable.ic_anc_off
            AncTileState.Connecting ->
                getString(R.string.anc_widget_aap_connecting_label) to R.drawable.ic_anc_off
            is AncTileState.Active -> {
                val displayMode = state.pending?.takeIf { it in state.visible } ?: state.current
                displayMode.shortLabel(this) to displayMode.iconDrawableRes()
            }
        }

        tile.icon = Icon.createWithResource(this, iconRes)
        tile.state = tileState
        if (hasApiLevel(29)) {
            tile.label = baseLabel
            tile.subtitle = subtitle
        } else {
            tile.label = "$baseLabel · $subtitle"
        }
        if (hasApiLevel(30)) {
            tile.stateDescription = subtitle
        }
        tile.updateTile()
    }

    companion object {
        private val TAG = logTag("Tile", "Anc")
        @Volatile private var lastDestroyAt: Long? = null

        internal enum class TileClickDecision {
            OPEN_UPGRADE_OR_MAIN,
            OPEN_QUICK_PANEL,
            CYCLE_ANC_MODE,
            NO_OP,
        }

        /**
         * Pure click routing decision:
         * - In [AncTileClickAction.OPEN_PANEL] mode, NEVER cycles ANC mode (never invokes `sendNextMode`);
         *   opens the Quick Control Panel even when controls are unavailable/connecting so the user
         *   can see why and trigger Reload.
         * - In [AncTileClickAction.CYCLE_MODE], preserves original direct-cycle behavior.
         */
        internal fun resolveClickDecision(
            state: AncTileState,
            action: AncTileClickAction,
        ): TileClickDecision = when (state) {
            AncTileState.NotPro,
            AncTileState.PermissionRequired -> TileClickDecision.OPEN_UPGRADE_OR_MAIN
            is AncTileState.Active -> when (action) {
                AncTileClickAction.OPEN_PANEL -> TileClickDecision.OPEN_QUICK_PANEL
                AncTileClickAction.CYCLE_MODE -> TileClickDecision.CYCLE_ANC_MODE
            }
            AncTileState.NoDevice,
            AncTileState.NoAncSupport,
            AncTileState.NotConnected,
            AncTileState.Connecting -> when (action) {
                AncTileClickAction.OPEN_PANEL -> TileClickDecision.OPEN_QUICK_PANEL
                AncTileClickAction.CYCLE_MODE -> TileClickDecision.NO_OP
            }
            AncTileState.BluetoothOff -> TileClickDecision.NO_OP
        }

        /**
         * Pure visual tile state mapping:
         * In [AncTileClickAction.OPEN_PANEL] mode, temporarily unavailable/connecting/non-ANC states
         * map to [Tile.STATE_INACTIVE] (tappable) instead of [Tile.STATE_UNAVAILABLE] so the user
         * can enter the panel to inspect status and reload.
         */
        internal fun resolveTileVisualState(
            state: AncTileState,
            action: AncTileClickAction,
        ): Int = when (state) {
            is AncTileState.Active -> Tile.STATE_ACTIVE
            AncTileState.NotPro,
            AncTileState.PermissionRequired -> Tile.STATE_INACTIVE
            AncTileState.BluetoothOff -> Tile.STATE_UNAVAILABLE
            AncTileState.NoDevice,
            AncTileState.NoAncSupport,
            AncTileState.NotConnected,
            AncTileState.Connecting -> if (action == AncTileClickAction.OPEN_PANEL) {
                Tile.STATE_INACTIVE
            } else {
                Tile.STATE_UNAVAILABLE
            }
        }

        private fun elapsedSinceLastDestroy(): String {
            val destroyedAt = lastDestroyAt ?: return "n/a"
            return "${SystemClock.elapsedRealtime() - destroyedAt}ms"
        }
    }
}
