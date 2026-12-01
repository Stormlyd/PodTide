package eu.darken.capod.main.ui.widget

import android.content.Context
import android.content.Intent
import androidx.annotation.Keep
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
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
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import eu.darken.capod.R
import eu.darken.capod.main.ui.MainActivity
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class HeartRateGlanceWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact

    @Keep
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface HeartRateWidgetEntryPoint {
        fun sessionManager(): HeartRateWidgetSessionManager
    }

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = runCatching {
            EntryPointAccessors.fromApplication(context, HeartRateWidgetEntryPoint::class.java)
                .sessionManager()
                .currentSnapshot()
        }.getOrElse { HeartRateWidgetSessionManager.readCached(context) }

        provideContent { HeartRateWidgetContent(snapshot, context) }
    }
}

class HeartRateWidgetProvider : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = HeartRateGlanceWidget()
}

@Keep
class ToggleHeartRateWidgetActionCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val ep = EntryPointAccessors.fromApplication(
            context,
            HeartRateGlanceWidget.HeartRateWidgetEntryPoint::class.java,
        )
        ep.sessionManager().toggleMeasure()
    }
}

@Composable
private fun HeartRateWidgetContent(snapshot: HeartRateWidgetSnapshot, context: Context) {
    val openApp = actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    )
    val toggleMeasure = actionRunCallback<ToggleHeartRateWidgetActionCallback>()

    val bgColor = ColorProvider(
        Color(WidgetRenderStateMapper.resolveThemeColor(context, android.R.attr.colorBackground))
    )
    val primaryArgb = WidgetRenderStateMapper.resolveThemeColor(context, android.R.attr.textColorPrimary)
    val primaryColor = ColorProvider(Color(primaryArgb))
    val secondaryColor = ColorProvider(Color(primaryArgb).copy(alpha = 0.68f))
    val heartRed = ColorProvider(Color(0xFFFF2D55))
    val stopPillBg = ColorProvider(Color(primaryArgb).copy(alpha = 0.14f))
    val whiteColor = ColorProvider(Color.White)

    val title = context.getString(R.string.heart_rate_title)
    val bpmValue = snapshot.lastBpm?.toString() ?: "--"
    val unitLabel = context.getString(R.string.widget_heart_rate_unit)
    val timeText = snapshot.measuredAt?.let {
        DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault())
            .format(it)
    }
    val subtitle = when {
        snapshot.statusMessageRes != null -> context.getString(snapshot.statusMessageRes)
        snapshot.isMeasuring -> context.getString(R.string.widget_heart_rate_measuring)
        timeText != null -> context.getString(R.string.widget_sound_level_measured_at, timeText)
        else -> context.getString(R.string.widget_heart_rate_tap_to_measure)
    }
    val buttonLabel = context.getString(
        if (snapshot.isMeasuring) R.string.widget_measure_stop_action else R.string.widget_measure_action
    )

    val size = LocalSize.current
    val isCompactHeight = size.height < 96.dp

    if (isCompactHeight) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .cornerRadius(22.dp)
                .background(bgColor)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(openApp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "♥ $title",
                    style = TextStyle(
                        color = heartRed,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = bpmValue,
                        style = TextStyle(
                            color = primaryColor,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        ),
                        maxLines = 1,
                    )
                    Text(
                        text = " $unitLabel",
                        style = TextStyle(
                            color = secondaryColor,
                            fontSize = 10.sp,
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
                    .background(if (snapshot.isMeasuring) stopPillBg else heartRed)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clickable(toggleMeasure),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = buttonLabel,
                    style = TextStyle(
                        color = if (snapshot.isMeasuring) primaryColor else whiteColor,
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
                .clickable(openApp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "♥ $title",
                    style = TextStyle(
                        color = heartRed,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                    maxLines = 1,
                    modifier = GlanceModifier.defaultWeight(),
                )
                if (snapshot.isMeasuring) {
                    Text(
                        text = context.getString(R.string.podtide_tile_measuring),
                        style = TextStyle(
                            color = heartRed,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
            Spacer(GlanceModifier.height(4.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = bpmValue,
                    style = TextStyle(
                        color = primaryColor,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = " $unitLabel",
                    style = TextStyle(
                        color = secondaryColor,
                        fontSize = 12.sp,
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
                    text = subtitle,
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
                        .background(if (snapshot.isMeasuring) stopPillBg else heartRed)
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .clickable(toggleMeasure),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = buttonLabel,
                        style = TextStyle(
                            color = if (snapshot.isMeasuring) primaryColor else whiteColor,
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
