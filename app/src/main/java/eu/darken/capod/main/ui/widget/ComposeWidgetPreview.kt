package eu.darken.capod.main.ui.widget

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.pods.core.apple.ble.isKnownBattery
import kotlin.math.roundToInt

@Composable
fun ComposeWidgetPreview(
    state: WidgetRenderState,
    modifier: Modifier = Modifier,
) {
    when (state) {
        is WidgetRenderState.DualPod -> DualPodPreview(state, modifier)
        is WidgetRenderState.SinglePod -> SinglePodPreview(state, modifier)
        is WidgetRenderState.Message -> MessagePreview(state, modifier)
        is WidgetRenderState.Loading -> LoadingPreview(state, modifier)
    }
}

@Composable
fun CheckerboardBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val lightColor = Color(0xFFE8E8E8)
    val darkColor = Color(0xFFD0D0D0)

    Box(
        modifier = modifier.clipToBounds().drawBehind {
            val cellSize = 8.dp.toPx()
            val cols = (size.width / cellSize).toInt() + 1
            val rows = (size.height / cellSize).toInt() + 1
            drawRect(lightColor)
            for (row in 0 until rows) {
                for (col in 0 until cols) {
                    if ((row + col) % 2 == 0) {
                        drawRect(
                            color = darkColor,
                            topLeft = Offset(col * cellSize, row * cellSize),
                            size = Size(cellSize, cellSize),
                        )
                    }
                }
            }
        },
    ) {
        content()
    }
}

@Composable
private fun DualPodPreview(
    state: WidgetRenderState.DualPod,
    modifier: Modifier = Modifier,
) {
    val bgColor = Color(state.resolvedBgColor)
    val textColor = Color(state.resolvedTextColor)
    val mirrorRight = state.rightIcon == R.drawable.popup_pro_earbud && state.rightIcon == state.leftIcon
    val hasPhone = state.phoneBattery != null

    when (state.layout) {
        BatteryLayout.WIDE -> {
            WidgetContainer(bgColor = bgColor, modifier = modifier, horizontalPadding = 14.dp, verticalPadding = 10.dp) {
                if (state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank()) {
                    DeviceLabel(state.deviceLabel, true, textColor, Modifier.padding(bottom = 6.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleRingPreviewItem(state.leftIcon, state.leftPercent, state.leftCharging, state.leftInEar, false, stringResource(R.string.pods_left_label_short), state, 46.dp, state.leftEstimate)
                    AppleRingPreviewItem(state.rightIcon, state.rightPercent, state.rightCharging, state.rightInEar, mirrorRight, stringResource(R.string.pods_right_label_short), state, 46.dp, state.rightEstimate)
                    AppleRingPreviewItem(state.caseIcon, state.casePercent, state.caseCharging, false, false, stringResource(R.string.podtide_case_label), state, 46.dp)
                    state.phoneBattery?.let { phone ->
                        AppleRingPreviewItem(
                            R.drawable.ic_widget_phone_24,
                            phone.percent?.let { it / 100f } ?: -1f,
                            phone.charging,
                            false,
                            false,
                            stringResource(R.string.widget_phone_battery_label),
                            state,
                            46.dp,
                        )
                    }
                }
            }
        }

        BatteryLayout.NARROW -> {
            val pillAlpha = if (AppleBatteryRingRenderer.isDarkSurface(state.resolvedBgColor)) 0.12f else 0.06f
            WidgetContainer(bgColor = bgColor, modifier = modifier, horizontalPadding = 12.dp, verticalPadding = 10.dp) {
                if (state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank()) {
                    DeviceLabel(state.deviceLabel, true, textColor, Modifier.padding(bottom = 6.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleRingPreviewItem(
                        state.leftIcon,
                        state.leftPercent,
                        state.leftCharging,
                        state.leftInEar,
                        false,
                        if (hasPhone) stringResource(R.string.pods_left_label_short) else null,
                        state,
                        if (hasPhone) 38.dp else 48.dp,
                    )
                    AppleRingPreviewItem(
                        state.rightIcon,
                        state.rightPercent,
                        state.rightCharging,
                        state.rightInEar,
                        mirrorRight,
                        if (hasPhone) stringResource(R.string.pods_right_label_short) else null,
                        state,
                        if (hasPhone) 38.dp else 48.dp,
                    )
                }
                Spacer(Modifier.height(if (hasPhone) 6.dp else 8.dp))
                if (hasPhone) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleRingPreviewItem(
                            state.caseIcon,
                            state.casePercent,
                            state.caseCharging,
                            false,
                            false,
                            stringResource(R.string.podtide_case_label),
                            state,
                            38.dp,
                        )
                        val phone = state.phoneBattery!!
                        AppleRingPreviewItem(
                            R.drawable.ic_widget_phone_24,
                            phone.percent?.let { it / 100f } ?: -1f,
                            phone.charging,
                            false,
                            false,
                            stringResource(R.string.widget_phone_battery_label),
                            state,
                            38.dp,
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(textColor.copy(alpha = pillAlpha))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleRingGlyph(state.caseIcon, state.casePercent, state.caseCharging, false, false, state, 28.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.podtide_case_label),
                            fontSize = 11.sp,
                            color = textColor.copy(alpha = 0.7f),
                            maxLines = 1,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = formatPercent(state.casePercent),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = textColor,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        BatteryLayout.TINY_COLUMN -> {
            WidgetContainer(bgColor = bgColor, modifier = modifier, horizontalPadding = 6.dp, verticalPadding = 6.dp, cornerRadius = 20.dp) {
                TinyRingRow(state.leftIcon, state.leftPercent, state.leftCharging, false, state)
                Spacer(Modifier.height(3.dp))
                TinyRingRow(state.rightIcon, state.rightPercent, state.rightCharging, mirrorRight, state)
                Spacer(Modifier.height(3.dp))
                TinyRingRow(state.caseIcon, state.casePercent, state.caseCharging, false, state)
            }
        }
    }
}

@Composable
private fun SinglePodPreview(
    state: WidgetRenderState.SinglePod,
    modifier: Modifier = Modifier,
) {
    val bgColor = Color(state.resolvedBgColor)
    val textColor = Color(state.resolvedTextColor)
    when (state.layout) {
        BatteryLayout.TINY_COLUMN -> {
            WidgetContainer(bgColor = bgColor, modifier = modifier, horizontalPadding = 6.dp, verticalPadding = 6.dp, cornerRadius = 20.dp) {
                TinyRingRow(state.headsetIcon, state.percent, state.charging, false, state)
            }
        }
        else -> {
            WidgetContainer(bgColor = bgColor, modifier = modifier, horizontalPadding = 14.dp, verticalPadding = 10.dp) {
                if (state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank()) {
                    DeviceLabel(state.deviceLabel, true, textColor, Modifier.padding(bottom = 6.dp))
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppleRingPreviewItem(state.headsetIcon, state.percent, state.charging, state.worn, false, null, state, 50.dp, state.estimate)
                    state.phoneBattery?.let { phone ->
                        AppleRingPreviewItem(
                            R.drawable.ic_widget_phone_24,
                            phone.percent?.let { it / 100f } ?: -1f,
                            phone.charging,
                            false,
                            false,
                            stringResource(R.string.widget_phone_battery_label),
                            state,
                            46.dp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppleRingPreviewItem(
    icon: Int,
    percent: Float,
    charging: Boolean,
    inEar: Boolean,
    mirrorIcon: Boolean,
    caption: String?,
    state: WidgetRenderState,
    ringSize: Dp,
    estimate: String? = null,
) {
    val textColor = Color(state.resolvedTextColor)
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        AppleRingGlyph(icon, percent, charging, inEar, mirrorIcon, state, ringSize)
        Spacer(Modifier.height(4.dp))
        Text(
            text = formatPercent(percent),
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
        )
        if (!caption.isNullOrBlank()) {
            Text(
                text = caption,
                fontSize = 10.sp,
                color = textColor.copy(alpha = 0.68f),
                maxLines = 1,
            )
        }
        if (!estimate.isNullOrBlank()) {
            Text(
                text = estimate,
                fontSize = 10.sp,
                color = textColor.copy(alpha = 0.65f),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun AppleRingGlyph(
    icon: Int,
    percent: Float,
    charging: Boolean,
    inEar: Boolean,
    mirrorIcon: Boolean,
    state: WidgetRenderState,
    ringSize: Dp,
) {
    val trackColor = Color(AppleBatteryRingRenderer.ringTrackColor(state.resolvedBgColor, state.resolvedTextColor))
    val arcColor = Color(AppleBatteryRingRenderer.ringArcColor(percent, charging, state.resolvedBgColor))
    val isPhoto = AppleBatteryRingRenderer.isPhotoArtwork(icon)
    val tint = if (isPhoto) null else ColorFilter.tint(Color(state.resolvedIconColor))
    val known = isKnownBattery(percent)

    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(ringSize)) {
            val stroke = size.minDimension * 0.105f
            val inset = stroke * 0.72f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(width = stroke),
            )
            if (known) {
                val sweep = (percent.coerceIn(0f, 1f) * 360f).coerceAtLeast(if (percent > 0f) 10f else 0f)
                drawArc(
                    color = arcColor,
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Image(
            painter = painterResource(icon),
            contentDescription = null,
            colorFilter = tint,
            modifier = Modifier
                .size(ringSize * if (isPhoto) 0.56f else 0.46f)
                .graphicsLayer { if (mirrorIcon) scaleX = -1f },
        )
        if (charging || inEar) {
            Canvas(modifier = Modifier.size(ringSize)) {
                val r = size.minDimension * if (charging) 0.12f else 0.08f
                val cx = size.width - r - size.minDimension * 0.04f
                val cy = size.height - r - size.minDimension * 0.04f
                drawCircle(
                    color = if (charging) Color(0xFF34C759) else Color(0xFF0A84FF),
                    radius = r,
                    center = Offset(cx, cy),
                )
            }
        }
    }
}

@Composable
private fun TinyRingRow(
    icon: Int,
    percent: Float,
    charging: Boolean,
    mirrorIcon: Boolean,
    state: WidgetRenderState,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppleRingGlyph(icon, percent, charging, false, mirrorIcon, state, 20.dp)
        Spacer(Modifier.width(4.dp))
        Text(
            text = formatPercent(percent),
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(state.resolvedTextColor),
            maxLines = 1,
        )
    }
}

@Composable
private fun MessagePreview(
    state: WidgetRenderState.Message,
    modifier: Modifier = Modifier,
) {
    val bgColor = Color(state.resolvedBgColor)
    val textColor = Color(state.resolvedTextColor)
    val isCompact = state.layout == BatteryLayout.TINY_COLUMN

    WidgetContainer(
        bgColor = bgColor,
        modifier = modifier,
        horizontalPadding = if (isCompact) 6.dp else 16.dp,
        verticalPadding = if (isCompact) 6.dp else 10.dp,
    ) {
        Text(
            text = state.primaryText,
            fontSize = if (isCompact) 11.sp else 13.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            textAlign = TextAlign.Center,
            maxLines = if (isCompact) 2 else 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (!isCompact && state.secondaryText != null) {
            Spacer(Modifier.height(3.dp))
            Text(
                text = state.secondaryText,
                fontSize = 11.sp,
                color = textColor.copy(alpha = 0.72f),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun LoadingPreview(
    state: WidgetRenderState.Loading,
    modifier: Modifier = Modifier,
) {
    WidgetContainer(
        bgColor = Color(state.resolvedBgColor),
        modifier = modifier,
        horizontalPadding = 12.dp,
        verticalPadding = 10.dp,
    ) {
        Text(
            text = "…",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = Color(state.resolvedTextColor).copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun WidgetContainer(
    bgColor: Color,
    modifier: Modifier = Modifier,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 10.dp,
    cornerRadius: Dp = 24.dp,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(bgColor)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        content()
    }
}

@Composable
private fun DeviceLabel(
    label: String?,
    visible: Boolean,
    textColor: Color,
    modifier: Modifier = Modifier,
) {
    if (visible && label != null) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = textColor.copy(alpha = 0.78f),
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

private fun formatPercent(percent: Float): String =
    if (isKnownBattery(percent)) "${(percent * 100f).roundToInt()}%" else "—"

@Preview2
@Composable
private fun PreviewDualTiny11() = PreviewWrapper {
    ComposeWidgetPreview(
        state = WidgetRenderState.previewDualPod(layout = BatteryLayout.TINY_COLUMN),
        modifier = Modifier.size(64.dp),
    )
}

@Preview2
@Composable
private fun PreviewDualNarrow() = PreviewWrapper {
    ComposeWidgetPreview(
        state = WidgetRenderState.previewDualPod(layout = BatteryLayout.NARROW),
        modifier = Modifier.size(164.dp),
    )
}

@Preview2
@Composable
private fun PreviewDualWide() = PreviewWrapper {
    ComposeWidgetPreview(
        state = WidgetRenderState.previewDualPod(layout = BatteryLayout.WIDE),
        modifier = Modifier.size(width = 320.dp, height = 104.dp),
    )
}
