package eu.darken.capod.main.ui.widget

import android.content.Context
import androidx.annotation.StringRes
import androidx.glance.appwidget.updateAll
import dagger.hilt.android.qualifiers.ApplicationContext
import eu.darken.capod.R
import eu.darken.capod.common.coroutine.AppScope
import eu.darken.capod.common.debug.logging.Logging.Priority.INFO
import eu.darken.capod.common.debug.logging.Logging.Priority.WARN
import eu.darken.capod.common.debug.logging.log
import eu.darken.capod.common.debug.logging.logTag
import eu.darken.capod.pods.core.apple.PodModel
import eu.darken.capod.profiles.core.DeviceProfilesRepo
import eu.darken.capod.reaction.core.heartrate.HeartRateController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

data class HeartRateWidgetSnapshot(
    val lastBpm: Int? = null,
    val measuredAt: Instant? = null,
    val isMeasuring: Boolean = false,
    @StringRes val statusMessageRes: Int? = null,
)

/**
 * Orchestrates bounded on-demand AirPods Pro 3 heart-rate measurements started directly from
 * [HeartRateGlanceWidget]. Automatically times out after [SESSION_TIMEOUT_MS] so the earbud
 * PPG sensor is never left running indefinitely in the background.
 */
@Singleton
class HeartRateWidgetSessionManager @Inject constructor(
    @ApplicationContext private val context: Context,
    @AppScope private val appScope: CoroutineScope,
    private val heartRateController: HeartRateController,
    private val profilesRepo: DeviceProfilesRepo,
) {
    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var activeJob: Job? = null

    @Volatile
    private var activeProfileId: String? = null

    @Volatile
    private var liveMeasuring: Boolean = false

    @Volatile
    private var liveBpm: Int? = null

    @Volatile
    private var liveStatusRes: Int? = null

    fun currentSnapshot(): HeartRateWidgetSnapshot {
        val cached = readCached(context)
        return HeartRateWidgetSnapshot(
            lastBpm = liveBpm ?: cached.lastBpm,
            measuredAt = cached.measuredAt,
            isMeasuring = liveMeasuring,
            statusMessageRes = liveStatusRes,
        )
    }

    suspend fun toggleMeasure() {
        if (liveMeasuring || activeJob?.isActive == true) {
            log(TAG, INFO) { "Stopping desktop widget heart-rate session" }
            stopMeasure()
            return
        }

        val profiles = runCatching { profilesRepo.profiles.first() }.getOrDefault(emptyList())
        val target = profiles.firstOrNull { it.model == PodModel.AIRPODS_PRO3 && !it.address.isNullOrBlank() }
            ?: profiles.firstOrNull { !it.address.isNullOrBlank() }

        if (target == null) {
            liveMeasuring = false
            liveStatusRes = R.string.widget_no_data_label
            refreshWidget()
            return
        }

        if (target.model != PodModel.AIRPODS_PRO3) {
            liveMeasuring = false
            liveStatusRes = R.string.heart_rate_unsupported_model
            refreshWidget()
            return
        }

        val profileId = target.id
        activeProfileId = profileId
        liveMeasuring = true
        liveBpm = null
        liveStatusRes = R.string.widget_heart_rate_measuring
        refreshWidget()

        activeJob = appScope.launch {
            var monitorJob: Job? = null
            var stateJob: Job? = null
            try {
                heartRateController.start(profileId)
                if (!heartRateController.hasActiveMonitor()) {
                    monitorJob = launch { heartRateController.monitor().collect { } }
                }
                stateJob = launch {
                    var lastPushedBpm: Int? = null
                    var lastPushedMsg: Int? = liveStatusRes
                    var lastPushAt = 0L
                    heartRateController.states.collect { map ->
                        val uiState = map[profileId] ?: return@collect
                        val bpm = uiState.reading.bpm
                        val msg = uiState.messageRes
                        val now = System.currentTimeMillis()
                        if (bpm != null) {
                            liveBpm = bpm
                            liveStatusRes = null
                            persistReading(bpm, now)
                        } else if (msg != null) {
                            liveStatusRes = msg
                        }
                        val changed = bpm != lastPushedBpm || msg != lastPushedMsg
                        if (changed && (now - lastPushAt >= 1_000L || lastPushedBpm == null)) {
                            lastPushedBpm = bpm
                            lastPushedMsg = msg
                            lastPushAt = now
                            refreshWidget()
                        }
                    }
                }
                delay(SESSION_TIMEOUT_MS)
                log(TAG, INFO) { "Desktop widget heart-rate session auto-stopped after ${SESSION_TIMEOUT_MS}ms" }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log(TAG, WARN) { "Desktop widget heart-rate session failed: ${e.message}" }
                liveStatusRes = R.string.heart_rate_start_failed
            } finally {
                stateJob?.cancel()
                monitorJob?.cancel()
                heartRateController.stop(profileId)
                if (activeProfileId == profileId) {
                    activeProfileId = null
                }
                liveMeasuring = false
                if (liveBpm != null) {
                    liveStatusRes = null
                }
                refreshWidget()
            }
        }
    }

    suspend fun stopMeasure() {
        val job = activeJob
        activeJob = null
        val pid = activeProfileId
        activeProfileId = null
        liveMeasuring = false
        job?.cancel()
        if (pid != null) {
            heartRateController.stop(pid)
        }
        if (liveBpm != null) {
            liveStatusRes = null
        }
        refreshWidget()
    }

    private fun persistReading(bpm: Int, epochMs: Long) {
        prefs.edit()
            .putInt(KEY_BPM, bpm)
            .putLong(KEY_TIME, epochMs)
            .apply()
    }

    private suspend fun refreshWidget() {
        runCatching { HeartRateGlanceWidget().updateAll(context) }
    }

    companion object {
        private val TAG = logTag("Widget", "HeartRate", "Session")
        private const val PREFS = "heart_rate_widget"
        private const val KEY_BPM = "last_bpm"
        private const val KEY_TIME = "last_time"
        internal const val SESSION_TIMEOUT_MS = 45_000L

        fun readCached(context: Context): HeartRateWidgetSnapshot {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.contains(KEY_BPM)) return HeartRateWidgetSnapshot()
            val bpm = prefs.getInt(KEY_BPM, -1).takeIf { it in 1..255 }
            val time = prefs.getLong(KEY_TIME, 0L).takeIf { it > 0L }?.let { Instant.ofEpochMilli(it) }
            return HeartRateWidgetSnapshot(lastBpm = bpm, measuredAt = time)
        }
    }
}
