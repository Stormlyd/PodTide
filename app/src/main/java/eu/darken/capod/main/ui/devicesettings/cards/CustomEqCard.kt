package eu.darken.capod.main.ui.devicesettings.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.material3.TextButton
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.rememberSliderHapticTracker
import eu.darken.capod.common.appleui.tabularNumbers
import eu.darken.capod.common.settings.SettingsSection
import eu.darken.capod.monitor.core.CustomEqSupport
import eu.darken.capod.monitor.core.PodDevice
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import kotlin.math.roundToInt

@Composable
internal fun CustomEqCard(
    device: PodDevice,
    enabled: Boolean,
    onApply: (AapSetting.CustomEq) -> Unit,
    embedded: Boolean = false,
    onRetryAap: (() -> Unit)? = null,
) {
    val content: @Composable () -> Unit = {
        CustomEqBody(
            device = device,
            enabled = enabled,
            onApply = onApply,
            onRetryAap = onRetryAap,
        )
    }
    if (embedded) {
        content()
    } else {
        SettingsSection(title = stringResource(R.string.custom_eq_title)) {
            content()
        }
    }
}

@Composable
internal fun CustomEqBody(
    device: PodDevice,
    enabled: Boolean,
    onApply: (AapSetting.CustomEq) -> Unit,
    onRetryAap: (() -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val model = remember(device.profileId) { CustomEqViewModel(device.customEq) }
    val report = device.customEq
    val confirmationRevision = device.aap?.customEqConfirmationRevision ?: 0L
    val pending = device.pendingCustomEq
    val sessionId = device.aapSessionId
    LaunchedEffect(report, confirmationRevision, pending, device.customEqUnconfirmed, sessionId) {
        model.observe(
            report,
            confirmationRevision,
            pending = pending != null,
            unconfirmed = device.customEqUnconfirmed != null,
            sessionId = sessionId,
        )
    }
    val draft = model.draft
    val unchanged = report != null && report.matchesExact(draft)
    val eqSupport = device.customEqSupport
    val bothInCase = device.aap?.aapEarDetection?.let {
        it.primaryPod == AapSetting.EarDetection.PodPlacement.IN_CASE &&
            it.secondaryPod == AapSetting.EarDetection.PodPlacement.IN_CASE
    } == true
    val canApply = enabled &&
        eqSupport == CustomEqSupport.SUPPORTED &&
        !bothInCase &&
        pending == null &&
        !unchanged

    val blockerMessage = when {
        eqSupport == CustomEqSupport.PHONE_STACK_UNSUPPORTED -> stringResource(R.string.custom_eq_blocked_phone_stack)
        eqSupport == CustomEqSupport.CHANNEL_OCCUPIED -> stringResource(R.string.custom_eq_blocked_channel_occupied)
        eqSupport == CustomEqSupport.MODEL_UNSUPPORTED -> stringResource(R.string.custom_eq_blocked_model_unsupported)
        eqSupport == CustomEqSupport.OLD_FIRMWARE -> stringResource(R.string.custom_eq_blocked_old_firmware)
        eqSupport == CustomEqSupport.AWAITING_AAP -> stringResource(R.string.custom_eq_blocked_awaiting_channel)
        bothInCase -> stringResource(R.string.custom_eq_in_case_blocked)
        else -> null
    }
    val showRetryButton = onRetryAap != null && (
        eqSupport == CustomEqSupport.CHANNEL_OCCUPIED ||
            (eqSupport == CustomEqSupport.AWAITING_AAP && device.isSystemConnected)
        )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = stringResource(R.string.custom_eq_description),
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryInk,
        )

        if (blockerMessage != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = palette.recessedTrack,
                tonalElevation = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = blockerMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.primaryInk,
                        modifier = Modifier.weight(1f),
                    )
                    if (showRetryButton) {
                        TextButton(onClick = { onRetryAap?.invoke() }) {
                            Text(
                                text = stringResource(R.string.podtide_aap_retry_action),
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // Apple-style segmented mode toggle (Recommended vs Custom)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = palette.recessedTrack,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                EqModePill(
                    label = stringResource(R.string.custom_eq_recommended),
                    selected = !draft.isEnabled,
                    onClick = {
                        PodTideHaptics.tap(hapticView)
                        model.selectCustom(false)
                    },
                    modifier = Modifier.weight(1f),
                )
                EqModePill(
                    label = stringResource(R.string.custom_eq_custom),
                    selected = draft.isEnabled,
                    onClick = {
                        PodTideHaptics.tap(hapticView)
                        model.selectCustom(true)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (draft.isEnabled) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                EqBandSlider(stringResource(R.string.custom_eq_low), draft.low, model::setLow)
                EqBandSlider(stringResource(R.string.custom_eq_mid), draft.mid, model::setMid)
                EqBandSlider(stringResource(R.string.custom_eq_high), draft.high, model::setHigh)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = {
                    PodTideHaptics.tap(hapticView)
                    model.reset()
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Text(stringResource(R.string.custom_eq_reset), fontWeight = FontWeight.Medium)
            }
            Button(
                onClick = {
                    PodTideHaptics.confirm(hapticView)
                    onApply(model.markApplying(confirmationRevision, sessionId))
                },
                enabled = canApply,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                modifier = Modifier.weight(1f).height(44.dp),
            ) {
                Text(stringResource(R.string.custom_eq_apply), fontWeight = FontWeight.SemiBold)
            }
        }

        Text(
            text = when {
                pending != null -> stringResource(R.string.custom_eq_pending)
                model.lateReport && report == draft -> stringResource(R.string.custom_eq_device_now_matches)
                unchanged -> stringResource(R.string.custom_eq_current)
                device.customEqUnconfirmed != null || model.awaitingReport -> stringResource(R.string.custom_eq_unconfirmed)
                report == null -> stringResource(R.string.custom_eq_no_report)
                report.isEnabled -> stringResource(R.string.custom_eq_device_custom, report.low, report.mid, report.high)
                else -> stringResource(R.string.custom_eq_device_recommended)
            },
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondaryInk,
        )
    }
}

@Composable
private fun EqModePill(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val pillBg = if (selected) {
        if (palette.isDark) Color(0xFF3A3A3D) else Color.White
    } else {
        Color.Transparent
    }
    Box(
        modifier = modifier
            .then(
                if (selected) {
                    Modifier.shadow(2.dp, RoundedCornerShape(11.dp), ambientColor = Color(0x1F000000), spotColor = Color(0x1F000000))
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(11.dp))
            .background(pillBg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (selected) palette.primaryInk else palette.secondaryInk,
        )
    }
}

@Composable
private fun EqBandSlider(label: String, value: Int, onChange: (Int) -> Unit) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val sliderHaptics = rememberSliderHapticTracker(initialValue = value, tickStep = 2, anchors = setOf(0, 50, 100))
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = palette.primaryInk,
            )
            Text(
                text = value.toString(),
                style = MaterialTheme.typography.labelLarge.tabularNumbers(),
                fontWeight = FontWeight.SemiBold,
                color = palette.accent,
            )
        }
        // Continuous smooth slider with silky stepless micro-haptics
        Slider(
            value = value.toFloat(),
            onValueChange = { next ->
                val rounded = next.roundToInt()
                sliderHaptics.onValueChanged(hapticView, rounded)
                onChange(rounded)
            },
            valueRange = 0f..100f,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.recessedTrack,
            ),
        )
    }
}
