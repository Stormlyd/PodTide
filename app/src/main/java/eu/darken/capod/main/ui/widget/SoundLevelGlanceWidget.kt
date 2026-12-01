package eu.darken.capod.main.ui.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import eu.darken.capod.R
import eu.darken.capod.main.core.sound.SoundLevelReading
import eu.darken.capod.main.core.sound.SoundLevelRepository
import eu.darken.capod.main.ui.sound.QuickSoundMeasureActivity
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class SoundLevelGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val reading = SoundLevelRepository.readCached(context)
        provideContent { SoundLevelWidgetContent(reading, context) }
    }
}

class SoundLevelWidgetProvider : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SoundLevelGlanceWidget()
}

@Composable
private fun SoundLevelWidgetContent(reading: SoundLevelReading?, context: Context) {
    // Tapping anywhere on the card or the Measure pill launches the floating live meter overlay
    // right over the home screen so the user can measure environmental dB immediately.
    val startMeasure = actionStartActivity(
        Intent(context, QuickSoundMeasureActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    )
    val bgArgb = WidgetRenderStateMapper.resolveThemeColor(context, android.R.attr.colorBackground)
    val bgColor = ColorProvider(Color(bgArgb))
    val primaryArgb = WidgetRenderStateMapper.resolveThemeColor(context, android.R.attr.textColorPrimary)
    val primaryColor = ColorProvider(Color(primaryArgb))
    val secondaryColor = ColorProvider(Color(primaryArgb).copy(alpha = 0.68f))

    val accentColor = ColorProvider(
        when (reading?.band) {
            SoundLevelReading.Band.QUIET -> Color(0xFF34C759)
            SoundLevelReading.Band.NORMAL -> Color(0xFF007AFF)
            SoundLevelReading.Band.LOUD -> Color(0xFFFF9500)
            SoundLevelReading.Band.VERY_LOUD -> Color(0xFFFF3B30)
            null -> Color(0xFF007AFF)
        }
    )
    val actionBg = ColorProvider(Color(0xFF007AFF))
    val actionFg = ColorProvider(Color.White)

    val title = context.getString(R.string.sound_level_title)
    val dbValue = reading?.db?.roundToInt()?.toString() ?: "--"
    val bandLabel = reading?.let { context.getString(soundWidgetBandRes(it)) }
    val timeText = reading?.let {
        DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(it.measuredAt)
    }
    val subtitle = when {
        bandLabel != null && timeText != null -> "$bandLabel · $timeText"
        timeText != null -> context.getString(R.string.widget_sound_level_measured_at, timeText)
        else -> context.getString(R.string.widget_sound_level_tap_to_measure)
    }
    val measureLabel = context.getString(R.string.widget_measure_action)

    val size = LocalSize.current
    val isCompactHeight = size.height < 96.dp

    if (isCompactHeight) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(bgColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(startMeasure),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = dbValue,
                        style = TextStyle(
                            color = primaryColor,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = " dB",
                        style = TextStyle(
                            color = accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
                Text(
                    text = subtitle,
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.width(8.dp))
            Row(
                modifier = GlanceModifier
                    .cornerRadius(14.dp)
                    .background(actionBg)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clickable(startMeasure),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = measureLabel,
                    style = TextStyle(
                        color = actionFg,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
        }
    } else {
        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(24.dp)
                .background(bgColor)
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .clickable(startMeasure),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (bandLabel != null) {
                    Text(
                        text = bandLabel,
                        style = TextStyle(
                            color = accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = dbValue,
                    style = TextStyle(
                        color = primaryColor,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = " dB",
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
            }
            Spacer(GlanceModifier.height(6.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = timeText?.let { context.getString(R.string.widget_sound_level_measured_at, it) }
                        ?: context.getString(R.string.widget_sound_level_empty),
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 10.sp,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                Row(
                    modifier = GlanceModifier
                        .cornerRadius(14.dp)
                        .background(actionBg)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .clickable(startMeasure),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = measureLabel,
                        style = TextStyle(
                            color = actionFg,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun soundWidgetBandRes(reading: SoundLevelReading): Int = when (reading.band) {
    SoundLevelReading.Band.QUIET -> R.string.sound_level_band_quiet
    SoundLevelReading.Band.NORMAL -> R.string.sound_level_band_normal
    SoundLevelReading.Band.LOUD -> R.string.sound_level_band_loud
    SoundLevelReading.Band.VERY_LOUD -> R.string.sound_level_band_very_loud
}
