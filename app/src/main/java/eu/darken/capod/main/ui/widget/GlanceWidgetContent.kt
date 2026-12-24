package eu.darken.capod.main.ui.widget

import android.content.Context
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import eu.darken.capod.R
import eu.darken.capod.main.ui.MainActivity
import eu.darken.capod.main.ui.quickpanel.QuickControlActivity
import eu.darken.capod.pods.core.apple.ble.isKnownBattery
import kotlin.math.roundToInt

@Composable
fun GlanceWidgetContent(
    state: WidgetRenderState,
    context: Context,
    appWidgetId: Int = 0,
) {
    val openApp = actionStartActivity(
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    )
    val openPanel = actionStartActivity(
        QuickControlActivity.createIntent(
            context = context,
            profileId = state.profileId,
            source = QuickControlActivity.SOURCE_BATTERY_WIDGET,
            discriminator = appWidgetId,
        )
    )

    when (state) {
        is WidgetRenderState.DualPod -> GlanceDualPod(state, context, GlanceModifier.clickable(openPanel))
        is WidgetRenderState.SinglePod -> GlanceSinglePod(state, context, GlanceModifier.clickable(openPanel))
        is WidgetRenderState.Message -> {
            val action = if (state.profileId != null) openPanel else openApp
            GlanceMessage(state, context, GlanceModifier.clickable(action))
        }
        is WidgetRenderState.Loading -> GlanceLoading(state, context, GlanceModifier.clickable(openApp))
    }
}

private data class RingEntry(
    @DrawableRes val iconRes: Int,
    val percent: Float,
    val charging: Boolean,
    val inEar: Boolean,
    val mirrorIcon: Boolean,
    val caption: String,
    val estimate: String? = null,
    val isPhone: Boolean = false,
)

@Composable
private fun GlanceDualPod(
    state: WidgetRenderState.DualPod,
    context: Context,
    clickModifier: GlanceModifier,
) {
    val size = LocalSize.current
    val mirrorRight = state.rightIcon == R.drawable.popup_pro_earbud && state.rightIcon == state.leftIcon
    val entries = buildList {
        add(
            RingEntry(
                iconRes = state.leftIcon,
                percent = state.leftPercent,
                charging = state.leftCharging,
                inEar = state.leftInEar,
                mirrorIcon = false,
                caption = context.getString(R.string.pods_left_label_short),
                estimate = state.leftEstimate,
            )
        )
        add(
            RingEntry(
                iconRes = state.rightIcon,
                percent = state.rightPercent,
                charging = state.rightCharging,
                inEar = state.rightInEar,
                mirrorIcon = mirrorRight,
                caption = context.getString(R.string.pods_right_label_short),
                estimate = state.rightEstimate,
            )
        )
        add(
            RingEntry(
                iconRes = state.caseIcon,
                percent = state.casePercent,
                charging = state.caseCharging,
                inEar = false,
                mirrorIcon = false,
                caption = context.getString(R.string.podtide_case_label),
            )
        )
        state.phoneBattery?.let { phone ->
            add(
                RingEntry(
                    iconRes = R.drawable.ic_widget_phone_24,
                    percent = phone.percent?.let { it / 100f } ?: -1f,
                    charging = phone.charging,
                    inEar = false,
                    mirrorIcon = false,
                    caption = context.getString(R.string.widget_phone_battery_label),
                    isPhone = true,
                )
            )
        }
    }

    val useHorizontalStrip = state.layout == BatteryLayout.WIDE ||
        (state.layout != BatteryLayout.TINY_COLUMN && (size.width >= 200.dp || size.height < 105.dp))

    when {
        state.layout == BatteryLayout.TINY_COLUMN -> {
            GlanceWidgetRoot(
                bgColor = state.resolvedBgColor,
                clickModifier = clickModifier,
                horizontalPadding = 6.dp,
                verticalPadding = 6.dp,
                cornerRadius = 20.dp,
            ) {
                entries.forEachIndexed { idx, entry ->
                    if (idx > 0) Spacer(GlanceModifier.height(if (entries.size > 3) 2.dp else 3.dp))
                    GlanceCompactRingRow(entry, state, context, showCaption = false)
                }
            }
        }

        useHorizontalStrip -> {
            val isUltraShort = size.height < 82.dp
            val showHeader = state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank() && size.height >= 120.dp
            val ringDp = when {
                isUltraShort -> 38.dp
                entries.size >= 4 -> 42.dp
                else -> 48.dp
            }
            GlanceWidgetRoot(
                bgColor = state.resolvedBgColor,
                clickModifier = clickModifier,
                horizontalPadding = if (isUltraShort) 12.dp else 14.dp,
                verticalPadding = if (isUltraShort) 6.dp else 10.dp,
                cornerRadius = 24.dp,
            ) {
                if (showHeader) {
                    GlanceAppleHeader(
                        label = state.deviceLabel!!,
                        textColor = state.resolvedTextColor,
                        modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp),
                    )
                }
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    entries.forEach { entry ->
                        if (isUltraShort) {
                            GlanceInlineRingCell(
                                entry = entry,
                                state = state,
                                context = context,
                                ringDp = ringDp,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                        } else {
                            GlanceStackedRingCell(
                                entry = entry,
                                state = state,
                                context = context,
                                ringDp = ringDp,
                                showCaption = size.height >= 102.dp,
                                showEstimate = size.height >= 140.dp,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                        }
                    }
                }
            }
        }

        else -> {
            // 2x2 Apple Battery Card: header + L/R hero rings + centered Case pill (or 2x2 grid with Phone)
            val hasPhone = entries.size >= 4
            val subPillColor = subtlePillColor(state.resolvedBgColor, state.resolvedTextColor)
            GlanceWidgetRoot(
                bgColor = state.resolvedBgColor,
                clickModifier = clickModifier,
                horizontalPadding = 12.dp,
                verticalPadding = 10.dp,
                cornerRadius = 24.dp,
            ) {
                if (state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank()) {
                    GlanceAppleHeader(
                        label = state.deviceLabel,
                        textColor = state.resolvedTextColor,
                        modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp),
                    )
                }

                // Top Row: Left & Right earbuds
                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlanceStackedRingCell(
                        entry = entries[0],
                        state = state,
                        context = context,
                        ringDp = if (hasPhone) 38.dp else 48.dp,
                        showCaption = hasPhone,
                        showEstimate = false,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                    GlanceStackedRingCell(
                        entry = entries[1],
                        state = state,
                        context = context,
                        ringDp = if (hasPhone) 38.dp else 48.dp,
                        showCaption = hasPhone,
                        showEstimate = false,
                        modifier = GlanceModifier.defaultWeight(),
                    )
                }

                Spacer(GlanceModifier.height(if (hasPhone) 5.dp else 8.dp))

                if (hasPhone) {
                    // Bottom Row: Case & Phone
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlanceStackedRingCell(
                            entry = entries[2],
                            state = state,
                            context = context,
                            ringDp = 38.dp,
                            showCaption = true,
                            showEstimate = false,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        GlanceStackedRingCell(
                            entry = entries[3],
                            state = state,
                            context = context,
                            ringDp = 38.dp,
                            showCaption = true,
                            showEstimate = false,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                    }
                } else {
                    // Sleek centered Charging Case Apple capsule pill
                    val caseEntry = entries[2]
                    val caseBmp = AppleBatteryRingRenderer.renderRingBitmap(
                        context = context,
                        iconRes = caseEntry.iconRes,
                        percent = caseEntry.percent,
                        charging = caseEntry.charging,
                        inEar = false,
                        mirrorIcon = false,
                        bgColor = state.resolvedBgColor,
                        textColor = state.resolvedTextColor,
                        iconColor = state.resolvedIconColor,
                        sizePx = 112,
                    )
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .cornerRadius(14.dp)
                            .background(fixedColor(subPillColor))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            provider = ImageProvider(caseBmp),
                            contentDescription = caseEntry.caption,
                            modifier = GlanceModifier.size(28.dp),
                        )
                        Spacer(GlanceModifier.width(8.dp))
                        Text(
                            text = caseEntry.caption,
                            style = TextStyle(
                                color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            maxLines = 1,
                        )
                        Spacer(GlanceModifier.width(6.dp))
                        Text(
                            text = formatGlancePercent(caseEntry.percent),
                            style = TextStyle(
                                color = fixedColor(state.resolvedTextColor),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlanceSinglePod(
    state: WidgetRenderState.SinglePod,
    context: Context,
    clickModifier: GlanceModifier,
) {
    val size = LocalSize.current
    val mainEntry = RingEntry(
        iconRes = state.headsetIcon,
        percent = state.percent,
        charging = state.charging,
        inEar = state.worn,
        mirrorIcon = false,
        caption = state.deviceLabel ?: context.getString(R.string.app_name),
        estimate = state.estimate,
    )
    val phoneEntry = state.phoneBattery?.let { phone ->
        RingEntry(
            iconRes = R.drawable.ic_widget_phone_24,
            percent = phone.percent?.let { it / 100f } ?: -1f,
            charging = phone.charging,
            inEar = false,
            mirrorIcon = false,
            caption = context.getString(R.string.widget_phone_battery_label),
            isPhone = true,
        )
    }

    when (state.layout) {
        BatteryLayout.TINY_COLUMN -> {
            GlanceWidgetRoot(
                bgColor = state.resolvedBgColor,
                clickModifier = clickModifier,
                horizontalPadding = 6.dp,
                verticalPadding = 6.dp,
                cornerRadius = 20.dp,
            ) {
                GlanceCompactRingRow(mainEntry, state, context)
                phoneEntry?.let {
                    Spacer(GlanceModifier.height(4.dp))
                    GlanceCompactRingRow(it, state, context)
                }
            }
        }

        else -> {
            val isWide = state.layout == BatteryLayout.WIDE || size.width >= 200.dp || size.height < 100.dp
            GlanceWidgetRoot(
                bgColor = state.resolvedBgColor,
                clickModifier = clickModifier,
                horizontalPadding = 14.dp,
                verticalPadding = 10.dp,
                cornerRadius = 24.dp,
            ) {
                if (isWide) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlanceInlineRingCell(
                            entry = mainEntry,
                            state = state,
                            context = context,
                            ringDp = 46.dp,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        phoneEntry?.let {
                            GlanceInlineRingCell(
                                entry = it,
                                state = state,
                                context = context,
                                ringDp = 42.dp,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                        }
                    }
                } else {
                    if (state.theme.showDeviceLabel && !state.deviceLabel.isNullOrBlank()) {
                        GlanceAppleHeader(
                            label = state.deviceLabel,
                            textColor = state.resolvedTextColor,
                            modifier = GlanceModifier.fillMaxWidth().padding(bottom = 6.dp),
                        )
                    }
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlanceStackedRingCell(
                            entry = mainEntry,
                            state = state,
                            context = context,
                            ringDp = 52.dp,
                            showCaption = false,
                            showEstimate = state.estimate != null,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        phoneEntry?.let {
                            GlanceStackedRingCell(
                                entry = it,
                                state = state,
                                context = context,
                                ringDp = 46.dp,
                                showCaption = true,
                                showEstimate = false,
                                modifier = GlanceModifier.defaultWeight(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlanceStackedRingCell(
    entry: RingEntry,
    state: WidgetRenderState,
    context: Context,
    ringDp: Dp,
    showCaption: Boolean,
    showEstimate: Boolean,
    modifier: GlanceModifier = GlanceModifier,
) {
    val bmp = AppleBatteryRingRenderer.renderRingBitmap(
        context = context,
        iconRes = entry.iconRes,
        percent = entry.percent,
        charging = entry.charging,
        inEar = entry.inEar,
        mirrorIcon = entry.mirrorIcon,
        bgColor = state.resolvedBgColor,
        textColor = state.resolvedTextColor,
        iconColor = state.resolvedIconColor,
        sizePx = 144,
    )
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = entry.caption,
            modifier = GlanceModifier.size(ringDp),
        )
        Spacer(GlanceModifier.height(4.dp))
        Row(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatGlancePercent(entry.percent),
                style = TextStyle(
                    color = fixedColor(state.resolvedTextColor),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
            if (entry.charging) {
                GlanceChargingGlyph(
                    contentDescription = if (entry.isPhone) {
                        context.getString(R.string.widget_phone_charging_description)
                    } else {
                        null
                    },
                )
            }
        }
        if (showCaption) {
            Text(
                text = entry.caption,
                style = TextStyle(
                    color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
        if (showEstimate && entry.estimate != null) {
            Text(
                text = entry.estimate,
                style = TextStyle(
                    color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                    fontSize = 10.sp,
                    textAlign = TextAlign.Center,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GlanceInlineRingCell(
    entry: RingEntry,
    state: WidgetRenderState,
    context: Context,
    ringDp: Dp,
    modifier: GlanceModifier = GlanceModifier,
) {
    val bmp = AppleBatteryRingRenderer.renderRingBitmap(
        context = context,
        iconRes = entry.iconRes,
        percent = entry.percent,
        charging = entry.charging,
        inEar = entry.inEar,
        mirrorIcon = entry.mirrorIcon,
        bgColor = state.resolvedBgColor,
        textColor = state.resolvedTextColor,
        iconColor = state.resolvedIconColor,
        sizePx = 128,
    )
    Row(
        modifier = modifier.padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = entry.caption,
            modifier = GlanceModifier.size(ringDp),
        )
        Spacer(GlanceModifier.width(6.dp))
        Column(verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = formatGlancePercent(entry.percent),
                    style = TextStyle(
                        color = fixedColor(state.resolvedTextColor),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                if (entry.charging) {
                    GlanceChargingGlyph(
                        contentDescription = if (entry.isPhone) {
                            context.getString(R.string.widget_phone_charging_description)
                        } else {
                            null
                        },
                    )
                }
            }
            Text(
                text = entry.caption,
                style = TextStyle(
                    color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GlanceCompactRingRow(
    entry: RingEntry,
    state: WidgetRenderState,
    context: Context,
    showCaption: Boolean = false,
) {
    val bmp = AppleBatteryRingRenderer.renderRingBitmap(
        context = context,
        iconRes = entry.iconRes,
        percent = entry.percent,
        charging = entry.charging,
        inEar = entry.inEar,
        mirrorIcon = entry.mirrorIcon,
        bgColor = state.resolvedBgColor,
        textColor = state.resolvedTextColor,
        iconColor = state.resolvedIconColor,
        sizePx = 84,
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            provider = ImageProvider(bmp),
            contentDescription = entry.caption,
            modifier = GlanceModifier.size(20.dp),
        )
        Spacer(GlanceModifier.width(4.dp))
        if (showCaption) {
            Text(
                text = entry.caption,
                style = TextStyle(
                    color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                ),
                maxLines = 1,
            )
            Spacer(GlanceModifier.width(4.dp))
        }
        Text(
            text = formatGlancePercent(entry.percent),
            style = TextStyle(
                color = fixedColor(state.resolvedTextColor),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            ),
            maxLines = 1,
        )
        if (entry.charging) {
            GlanceChargingGlyph(
                contentDescription = if (entry.isPhone) {
                    context.getString(R.string.widget_phone_charging_description)
                } else {
                    null
                },
            )
        }
    }
}

@Composable
private fun GlanceChargingGlyph(contentDescription: String?) {
    Image(
        provider = ImageProvider(R.drawable.ic_baseline_power_24),
        contentDescription = contentDescription,
        colorFilter = ColorFilter.tint(ColorProvider(Color(0xFF34C759))),
        modifier = GlanceModifier.padding(start = 2.dp).size(11.dp),
    )
}

@Composable
private fun GlanceAppleHeader(
    label: String,
    textColor: Int,
    modifier: GlanceModifier = GlanceModifier,
) {
    Text(
        text = label,
        style = TextStyle(
            color = fixedColor(mutedTextColor(textColor, alpha = 0xCC)),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        modifier = modifier,
    )
}

@Composable
private fun GlanceMessage(
    state: WidgetRenderState.Message,
    context: Context,
    clickModifier: GlanceModifier,
) {
    val isCompact = state.layout == BatteryLayout.TINY_COLUMN
    GlanceWidgetRoot(
        bgColor = state.resolvedBgColor,
        clickModifier = clickModifier,
        horizontalPadding = if (isCompact) 6.dp else 16.dp,
        verticalPadding = if (isCompact) 6.dp else 10.dp,
        cornerRadius = 24.dp,
    ) {
        Text(
            text = state.primaryText,
            style = TextStyle(
                color = fixedColor(state.resolvedTextColor),
                fontSize = if (isCompact) 11.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            modifier = GlanceModifier.fillMaxWidth(),
            maxLines = if (isCompact) 2 else 3,
        )
        if (!isCompact && state.secondaryText != null) {
            Spacer(GlanceModifier.height(3.dp))
            Text(
                text = state.secondaryText,
                style = TextStyle(
                    color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                ),
                modifier = GlanceModifier.fillMaxWidth(),
                maxLines = 3,
            )
        }
        state.phoneBattery?.let { phone ->
            Spacer(GlanceModifier.height(6.dp))
            GlanceCompactRingRow(
                entry = RingEntry(
                    iconRes = R.drawable.ic_widget_phone_24,
                    percent = phone.percent?.let { it / 100f } ?: -1f,
                    charging = phone.charging,
                    inEar = false,
                    mirrorIcon = false,
                    caption = context.getString(R.string.widget_phone_battery_label),
                    isPhone = true,
                ),
                state = state,
                context = context,
                showCaption = !isCompact,
            )
        }
    }
}

@Composable
private fun GlanceLoading(
    state: WidgetRenderState.Loading,
    context: Context,
    clickModifier: GlanceModifier,
) {
    GlanceWidgetRoot(
        bgColor = state.resolvedBgColor,
        clickModifier = clickModifier,
        horizontalPadding = 12.dp,
        verticalPadding = 10.dp,
        cornerRadius = 24.dp,
    ) {
        Text(
            text = "…",
            style = TextStyle(
                color = fixedColor(mutedTextColor(state.resolvedTextColor)),
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            ),
            modifier = GlanceModifier.fillMaxWidth(),
        )
        state.phoneBattery?.let { phone ->
            Spacer(GlanceModifier.height(6.dp))
            GlanceCompactRingRow(
                entry = RingEntry(
                    iconRes = R.drawable.ic_widget_phone_24,
                    percent = phone.percent?.let { it / 100f } ?: -1f,
                    charging = phone.charging,
                    inEar = false,
                    mirrorIcon = false,
                    caption = context.getString(R.string.widget_phone_battery_label),
                    isPhone = true,
                ),
                state = state,
                context = context,
                showCaption = state.layout != BatteryLayout.TINY_COLUMN,
            )
        }
    }
}

@Composable
private fun GlanceWidgetRoot(
    bgColor: Int,
    clickModifier: GlanceModifier,
    horizontalPadding: Dp = 14.dp,
    verticalPadding: Dp = 10.dp,
    cornerRadius: Dp = 24.dp,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = clickModifier
            .fillMaxSize()
            .background(fixedColor(bgColor))
            .cornerRadius(cornerRadius)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        content()
    }
}

private fun fixedColor(argb: Int): ColorProvider = ColorProvider(Color(argb))

private fun mutedTextColor(argb: Int, alpha: Int = 0xAA): Int =
    (argb and 0x00FFFFFF) or (alpha shl 24)

private fun subtlePillColor(bgColor: Int, textColor: Int): Int {
    val alpha = if (AppleBatteryRingRenderer.isDarkSurface(bgColor)) 0x1E else 0x10
    return (textColor and 0x00FFFFFF) or (alpha shl 24)
}

private fun formatGlancePercent(percent: Float): String =
    if (isKnownBattery(percent)) "${(percent * 100f).roundToInt()}%" else "—"
