package eu.darken.capod.main.ui.overview.cards.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.AppleTypography
import eu.darken.capod.common.appleui.rememberReduceMotion
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.theming.LocalBatteryColors
import eu.darken.capod.common.theming.textColorOrNull
import eu.darken.capod.monitor.core.BatteryReading
import eu.darken.capod.monitor.core.BatterySource
import eu.darken.capod.monitor.core.battery.BatteryEstimate
import eu.darken.capod.monitor.core.battery.BatteryTier
import eu.darken.capod.monitor.core.battery.batteryTier
import eu.darken.capod.pods.core.apple.aap.AapPodState.ChargingState
import eu.darken.capod.pods.core.apple.ble.batteryProgress
import eu.darken.capod.pods.core.apple.ble.devices.DualApplePods.LidState
import eu.darken.capod.pods.core.apple.ble.formatBatteryDurationShort
import eu.darken.capod.pods.core.apple.ble.formatBatteryPercent

/** Each slot owns its freshness. A live bud must never make a cached sibling look live. */
@Composable
internal fun BatteryRing(
    label: String,
    @DrawableRes icon: Int,
    reading: BatteryReading?,
    chargingState: ChargingState?,
    isCharging: Boolean?,
    expanded: Boolean,
    modifier: Modifier = Modifier,
    mirror: Boolean = false,
    estimate: BatteryEstimate.Pod? = null,
    worn: Boolean = false,
    microphone: Boolean = false,
    lid: LidState? = null,
) {
    val palette = AppleTokens.palette
    val level = reading?.percent ?: -1f
    val tier = batteryTier(level)
    val known = tier != BatteryTier.UNKNOWN
    val historical = reading?.isHistorical == true
    val charging = !historical && isCharging == true
    val optimized = charging && chargingState == ChargingState.CHARGING_OPTIMIZED
    val ringColor = when {
        tier == BatteryTier.CRITICAL -> palette.coral
        tier == BatteryTier.WARN -> palette.amber
        historical -> palette.tertiaryInk
        charging -> palette.signalGreen
        else -> palette.accent
    }
    val track = palette.primaryInk.copy(alpha = if (palette.isDark) 0.15f else 0.10f)
    val reduceMotion = rememberReduceMotion()
    val fontScale = LocalDensity.current.fontScale
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val progress by animateFloatAsState(
        targetValue = batteryProgress(level),
        animationSpec = if (!known || historical || reduceMotion) snap() else tween(450),
        label = "batteryLevel",
    )
    // Keep text outside the gauge so large fonts do not collide with the stroke.
    Column(
        modifier = modifier
            .batteryTierState(tier)
            .semantics(mergeDescendants = true) { },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 4.dp)
                .widthIn(max = 58.dp)
                .fillMaxWidth()
                .aspectRatio(1f),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val stroke = 4.dp.toPx()
                val diameter = (size.minDimension - stroke).coerceAtLeast(0f)
                drawCircle(track, radius = diameter / 2f, style = Stroke(stroke))
                if (known && progress > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        topLeft = Offset(stroke / 2f, stroke / 2f),
                        size = Size(diameter, diameter),
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
            val photo = icon == R.drawable.popup_pro_earbud || icon == R.drawable.popup_pro_case
            val artwork = Modifier.fillMaxSize(if (photo) 0.66f else 0.52f)
                .graphicsLayer {
                    scaleX = if (mirror) -1f else 1f
                    alpha = if (historical || !known) 0.48f else 1f
                }
            if (photo) {
                Image(
                    painter = painterResource(icon),
                    contentDescription = null,
                    modifier = artwork,
                    contentScale = if (icon == R.drawable.popup_pro_earbud) ContentScale.Crop else ContentScale.Fit,
                )
            } else {
                Icon(painterResource(icon), contentDescription = null, modifier = artwork, tint = palette.primaryInk)
            }
            if (charging) {
                Icon(
                    imageVector = Icons.Rounded.Bolt,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).size(19.dp)
                        .background(palette.cardSurface, CircleShape).padding(1.dp)
                        .background(palette.signalGreen, CircleShape).padding(1.dp),
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val numberStyle = if (screenWidthDp < 340 && fontScale >= 1.25f) {
            AppleTypography.BatteryNumber.copy(fontSize = 21.sp, lineHeight = 25.sp)
        } else {
            AppleTypography.BatteryNumber
        }
        Text(
            text = formatBatteryPercent(LocalContext.current, if (known) batteryProgress(level) else level),
            style = numberStyle,
            color = if (historical || !known) palette.secondaryInk else tier.textColorOrNull() ?: palette.primaryInk,
            textAlign = TextAlign.Center,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = label,
            style = AppleTypography.Caption,
            color = palette.secondaryInk,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        val context = LocalContext.current
        if (known && !historical && estimate != null) {
            Text(
                text = formatBatteryDurationShort(context, estimate.minutesRemaining),
                style = MaterialTheme.typography.labelSmall.tabularNumbers(),
                color = palette.secondaryInk,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp),
            )
        }
        if (historical) {
            BatteryBadge(
                label = stringResource(R.string.podtide_battery_source_cache),
                containerColor = palette.recessedTrack,
                contentColor = palette.secondaryInk,
            )
        } else if (charging) {
            val chargingLabel = stringResource(
                if (optimized) R.string.pods_charging_optimized_label else R.string.pods_charging_label
            )
            val duration = estimate?.minutesUntilCharged?.takeIf { known && !optimized }
            BatteryBadge(
                label = if (duration == null) chargingLabel else "$chargingLabel · " + formatBatteryDurationShort(context, duration),
                containerColor = palette.signalGreen.copy(alpha = 0.14f),
                contentColor = LocalBatteryColors.current.positiveText,
            )
        }
        if (worn && microphone) {
            BatteryDualStatusBadge(
                topLabel = stringResource(R.string.pods_inear_label),
                bottomLabel = stringResource(R.string.pods_microphone_label),
                bottomIcon = Icons.Rounded.Mic,
                containerColor = palette.softTintContainer,
                contentColor = palette.onSoftTintContainer,
            )
        } else if (worn || microphone) {
            val singleLabel = stringResource(if (worn) R.string.pods_inear_label else R.string.pods_microphone_label)
            BatteryBadge(
                label = singleLabel,
                containerColor = palette.softTintContainer,
                contentColor = palette.onSoftTintContainer,
                leadingIcon = if (microphone) Icons.Rounded.Mic else null,
            )
        }
        when (lid) {
            LidState.OPEN -> BatteryBadge(
                label = stringResource(R.string.pods_case_status_open_label),
                containerColor = palette.softTintContainer,
                contentColor = palette.onSoftTintContainer,
            )
            LidState.CLOSED -> BatteryBadge(
                label = stringResource(R.string.pods_case_status_closed_label),
                containerColor = palette.recessedTrack,
                contentColor = palette.secondaryInk,
            )
            else -> Unit
        }
        if (expanded && !historical && known) {
            val source = when (reading?.source) {
                BatterySource.AAP -> R.string.podtide_battery_source_aap
                BatterySource.BLE -> R.string.podtide_battery_source_ble
                else -> null
            }
            if (source != null) {
                Text(
                    text = stringResource(source),
                    style = AppleTypography.Caption,
                    color = palette.secondaryInk,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun BatteryBadge(
    label: String,
    containerColor: Color,
    contentColor: Color,
    leadingIcon: ImageVector? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        modifier = Modifier
            .padding(top = 4.dp, start = 2.dp, end = 2.dp)
            .background(containerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(11.dp),
            )
        }
        Text(
            text = label,
            color = contentColor,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun BatteryDualStatusBadge(
    topLabel: String,
    bottomLabel: String,
    bottomIcon: ImageVector,
    containerColor: Color,
    contentColor: Color,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(top = 4.dp, start = 2.dp, end = 2.dp)
            .background(containerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = topLabel,
            color = contentColor,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            softWrap = false,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(
                imageVector = bottomIcon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(10.dp),
            )
            Text(
                text = bottomLabel,
                color = contentColor,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
