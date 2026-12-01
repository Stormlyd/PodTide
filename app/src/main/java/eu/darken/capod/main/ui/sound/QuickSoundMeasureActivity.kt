package eu.darken.capod.main.ui.sound

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.AndroidEntryPoint
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.theming.CapodTheme
import eu.darken.capod.common.uix.Activity2
import eu.darken.capod.main.core.GeneralSettings
import eu.darken.capod.main.core.currentThemeState
import eu.darken.capod.main.core.sound.SoundLevelMeter
import eu.darken.capod.main.core.sound.SoundLevelReading
import eu.darken.capod.main.core.sound.SoundLevelRepository
import eu.darken.capod.main.core.themeState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Lightweight floating Apple-style card launched directly from the home-screen Sound Level widget.
 * Keeps microphone capture cleanly in a foreground Activity (compliant with Android 11-16
 * microphone privacy rules) while streaming live readings back to the desktop widget.
 */
@AndroidEntryPoint
class QuickSoundMeasureActivity : Activity2() {

    @Inject lateinit var generalSettings: GeneralSettings
    @Inject lateinit var meter: SoundLevelMeter
    @Inject lateinit var repository: SoundLevelRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setFinishOnTouchOutside(true)

        setContent {
            val themeState by generalSettings.themeState.collectAsStateWithLifecycle(
                initialValue = generalSettings.currentThemeState,
            )
            CapodTheme(state = themeState) {
                QuickSoundMeasureDialog(
                    meter = meter,
                    repository = repository,
                    onDone = { finish() },
                )
            }
        }
    }
}

@Composable
private fun QuickSoundMeasureDialog(
    meter: SoundLevelMeter,
    repository: SoundLevelRepository,
    onDone: () -> Unit,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var isMeasuring by remember { mutableStateOf(false) }
    var liveReading by remember { mutableStateOf(repository.lastReading.value) }
    var error by remember { mutableStateOf<String?>(null) }
    var measureJob by remember { mutableStateOf<Job?>(null) }

    fun stopMeasure() {
        measureJob?.cancel()
        measureJob = null
        isMeasuring = false
    }

    fun startMeasure() {
        if (isMeasuring) return
        error = null
        isMeasuring = true
        measureJob = scope.launch {
            var lastPersistedAt = 0L
            meter.stream()
                .onEach { reading ->
                    liveReading = reading
                    val now = reading.measuredAt.toEpochMilli()
                    if (now - lastPersistedAt >= 1_000L) {
                        lastPersistedAt = now
                        repository.record(reading)
                    }
                }
                .catch { e ->
                    error = e.message ?: e::class.simpleName
                    isMeasuring = false
                }
                .collect()
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok) startMeasure()
    }

    // Auto-start immediately when opened from the desktop widget
    LaunchedEffect(granted) {
        if (granted) startMeasure()
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) stopMeasure()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            stopMeasure()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val bandColor = when (liveReading?.band) {
        SoundLevelReading.Band.QUIET -> Color(0xFF34C759)
        SoundLevelReading.Band.NORMAL -> Color(0xFF007AFF)
        SoundLevelReading.Band.LOUD -> Color(0xFFFF9500)
        SoundLevelReading.Band.VERY_LOUD -> Color(0xFFFF3B30)
        null -> palette.accent
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 16.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            ),
        shape = RoundedCornerShape(28.dp),
        color = palette.cardSurface,
        shadowElevation = 12.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = stringResource(R.string.sound_level_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.primaryInk,
                    )
                    Text(
                        text = if (isMeasuring) {
                            stringResource(R.string.widget_measure_live_hint)
                        } else {
                            stringResource(R.string.sound_level_privacy)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryInk,
                    )
                }
                liveReading?.let { reading ->
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(bandColor.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(quickBandRes(reading)),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = bandColor,
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (!granted) {
                Text(
                    text = stringResource(R.string.sound_level_permission_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryInk,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            PodTideHaptics.tap(hapticView)
                            onDone()
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.general_cancel_action))
                    }
                    Button(
                        onClick = {
                            PodTideHaptics.confirm(hapticView)
                            permLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(R.string.sound_level_grant))
                    }
                }
                return@Column
            }

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = liveReading?.db?.roundToInt()?.toString() ?: "--",
                    style = MaterialTheme.typography.displayMedium.copy(fontSize = 46.sp).tabularNumbers(),
                    fontWeight = FontWeight.Bold,
                    color = palette.primaryInk,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "dB",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.secondaryInk,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { ((liveReading?.db ?: 0f) / 120f).coerceIn(0f, 1f) },
                color = bandColor,
                trackColor = palette.recessedTrack,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(100.dp)),
            )

            error?.let { msg ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.sound_level_error, msg),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        if (isMeasuring) {
                            PodTideHaptics.tap(hapticView)
                            stopMeasure()
                        } else {
                            PodTideHaptics.confirm(hapticView)
                            startMeasure()
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        stringResource(
                            if (isMeasuring) R.string.sound_level_stop else R.string.sound_level_start
                        )
                    )
                }
                Button(
                    onClick = {
                        PodTideHaptics.confirm(hapticView)
                        stopMeasure()
                        onDone()
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.widget_measure_done))
                }
            }
        }
    }
}

private fun quickBandRes(reading: SoundLevelReading): Int = when (reading.band) {
    SoundLevelReading.Band.QUIET -> R.string.sound_level_band_quiet
    SoundLevelReading.Band.NORMAL -> R.string.sound_level_band_normal
    SoundLevelReading.Band.LOUD -> R.string.sound_level_band_loud
    SoundLevelReading.Band.VERY_LOUD -> R.string.sound_level_band_very_loud
}
