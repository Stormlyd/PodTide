package eu.darken.capod.main.ui.quickpanel

import android.bluetooth.BluetoothA2dp
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.common.theming.CapodTheme
import eu.darken.capod.common.uix.Activity2
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.main.core.currentThemeState
import eu.darken.capod.main.core.themeState
import eu.darken.capod.main.ui.MainActivity
import eu.darken.capod.profiles.core.ProfileId
import javax.inject.Inject

/**
 * Floating translucent dialog-style Activity hosting [QuickControlPanel].
 * Requires no SYSTEM_ALERT_WINDOW permission; supports API 31+ cross-window blur with a high-contrast
 * fallback when blur is unsupported.
 */
@AndroidEntryPoint
class QuickControlActivity : Activity2() {

    @Inject lateinit var generalSettings: GeneralSettings

    private val vm: QuickControlViewModel by viewModels()

    private var blurEnabled: Boolean = false
    private var receiverRegistered: Boolean = false

    private val audioReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            vm.refreshVolume()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        configureBackdropBlur()

        consumeLaunchIntent(intent)

        setContent {
            val themeState by generalSettings.themeState.collectAsStateWithLifecycle(
                initialValue = generalSettings.currentThemeState,
            )
            val panelState by vm.state.collectAsStateWithLifecycle()

            CapodTheme(state = themeState) {
                QuickControlPanel(
                    state = panelState,
                    blurEnabled = blurEnabled,
                    onAncModeSelected = { vm.setAncMode(it) },
                    onAdaptiveNoiseChange = { vm.setAdaptiveNoise(it) },
                    onVolumeFractionChange = { vm.setMediaVolumeFraction(it) },
                    onReload = { vm.reloadStatus() },
                    onSelectProfile = { vm.selectProfile(it) },
                    onMoreSettings = { profileId -> openMoreSettings(profileId) },
                    onDismiss = { finish() },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeLaunchIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        registerAudioReceivers()
        vm.refreshVolume()
    }

    override fun onStop() {
        unregisterAudioReceivers()
        super.onStop()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        val handled = super.onKeyDown(keyCode, event)
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            window.decorView.post { vm.refreshVolume() }
        }
        return handled
    }

    private fun consumeLaunchIntent(intent: Intent?) {
        val profileId = intent?.getStringExtra(EXTRA_PROFILE_ID)
            ?: intent?.data?.getQueryParameter(QUERY_PROFILE_ID)?.takeIf { it.isNotBlank() }
        val source = intent?.getStringExtra(EXTRA_SOURCE)
            ?: intent?.data?.getQueryParameter(QUERY_SOURCE)
            ?: SOURCE_UNKNOWN
        log(TAG, INFO) { "consumeLaunchIntent(hasProfileId=${profileId != null}, source=$source)" }
        vm.initialize(profileId, source)
    }

    private fun configureBackdropBlur() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val supported = runCatching { windowManager.isCrossWindowBlurEnabled }.getOrDefault(false)
            blurEnabled = supported
            if (supported) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply {
                    blurBehindRadius = BLUR_RADIUS_PX
                }
                runCatching { window.setBackgroundBlurRadius(BLUR_RADIUS_PX) }
            }
        } else {
            blurEnabled = false
        }
    }

    private fun registerAudioReceivers() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(ACTION_VOLUME_CHANGED)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        }
        runCatching {
            ContextCompat.registerReceiver(this, audioReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
            receiverRegistered = true
        }
    }

    private fun unregisterAudioReceivers() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(audioReceiver) }
        receiverRegistered = false
    }

    private fun openMoreSettings(profileId: ProfileId?) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (!profileId.isNullOrBlank()) {
                putExtra(MainActivity.EXTRA_NAVIGATE_DEVICE_SETTINGS_PROFILE_ID, profileId)
            }
        }
        startActivity(mainIntent)
        finish()
    }

    companion object {
        private val TAG = logTag("QuickPanel", "Activity")
        private const val BLUR_RADIUS_PX = 56
        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

        const val EXTRA_PROFILE_ID = "quick_panel_profile_id"
        const val EXTRA_SOURCE = "quick_panel_source"
        const val QUERY_PROFILE_ID = "profileId"
        const val QUERY_SOURCE = "source"

        const val SOURCE_TILE = "tile"
        const val SOURCE_NOTIFICATION = "notification"
        const val SOURCE_BATTERY_WIDGET = "battery_widget"
        const val SOURCE_ANC_WIDGET = "anc_widget"
        const val SOURCE_UNKNOWN = "unknown"

        /**
         * Builds an intent with a unique URI per (source, profileId, widgetId) so PendingIntents
         * across multiple widgets, notifications, and tiles never collide or hijack each other.
         */
        fun createIntent(
            context: Context,
            profileId: ProfileId? = null,
            source: String = SOURCE_UNKNOWN,
            discriminator: Int = 0,
        ): Intent {
            val uri = Uri.Builder()
                .scheme("podtide")
                .authority("quick-panel")
                .appendQueryParameter(QUERY_SOURCE, source)
                .appendQueryParameter(QUERY_PROFILE_ID, profileId.orEmpty())
                .appendQueryParameter("d", discriminator.toString())
                .build()
            return Intent(context, QuickControlActivity::class.java).apply {
                data = uri
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (!profileId.isNullOrBlank()) putExtra(EXTRA_PROFILE_ID, profileId)
                putExtra(EXTRA_SOURCE, source)
            }
        }
    }
}
