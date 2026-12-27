package eu.darken.capod.main.ui.overview.cards.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.rememberSliderHapticTracker
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Apple iOS 18-inspired Customized Adaptive Audio control.
 *
 * Orientation matches iOS native Settings -> AirPods -> Adaptive Audio:
 * - Left  (fraction 0.0) = Less Noise  -> ANC strength level 100 (wire 0x64)
 * - Center (fraction 0.5) = Default     -> ANC strength level 50  (wire 0x32)
 * - Right (fraction 1.0) = More Noise  -> ANC strength level 0   (wire 0x00)
 */
@Composable
fun AdaptiveNoiseControl(
    level: Int,
    enabled: Boolean,
    onLevelChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    showHeader: Boolean = true,
    showDescription: Boolean = false,
    deviceKey: Any? = null,
    darkGlass: Boolean = false,
) {
    val coercedLevel = level.coerceIn(0, 100)
    // Keep draft state keyed ONLY to deviceKey (NOT coercedLevel) so a delayed device report
    // arriving mid-drag never snaps the slider back under the user's finger.
    var draftLevel by remember(deviceKey) { mutableIntStateOf(coercedLevel) }
    var isDragging by remember(deviceKey) { mutableStateOf(false) }
    var trackWidthPx by remember { mutableFloatStateOf(1f) }
    val hapticView = currentHapticView()
    val sliderHaptics = rememberSliderHapticTracker(
        initialValue = coercedLevel,
        tickStep = 2,
        anchors = setOf(0, 50, 100),
    )

    LaunchedEffect(coercedLevel, isDragging, deviceKey) {
        if (!isDragging) {
            draftLevel = coercedLevel
            sliderHaptics.sync(coercedLevel)
        }
    }

    // Cancel any uncommitted drag preview cleanly when switching device or leaving Adaptive mode.
    DisposableEffect(deviceKey) {
        onDispose {
            isDragging = false
        }
    }

    val density = LocalDensity.current
    val thumbRadiusPx = with(density) { 13.dp.toPx() }

    // Left = 100 (Less Noise), Center = 50 (Default), Right = 0 (More Noise)
    val targetFraction = adaptiveLevelToSliderFraction(draftLevel)
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (isDragging) {
            spring(stiffness = Spring.StiffnessHigh, dampingRatio = Spring.DampingRatioNoBouncy)
        } else {
            spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f)
        },
        label = "adaptiveSliderFraction",
    )
    val thumbScale by animateFloatAsState(
        targetValue = if (isDragging) 1.10f else 1.0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.72f),
        label = "adaptiveThumbScale",
    )

    val palette = AppleTokens.palette
    val isDark = darkGlass || palette.isDark
    val accent = if (darkGlass) Color.White else palette.accent
    val highlightInk = if (darkGlass) Color.White else palette.accentInk
    val primaryTextColor = if (darkGlass) Color.White else palette.primaryInk
    val secondaryTextColor = if (darkGlass) Color.White.copy(alpha = 0.72f) else palette.secondaryInk
    val trackColor = when {
        darkGlass -> Color.White.copy(alpha = 0.22f)
        isDark -> Color(0xFF28394C)
        else -> Color(0xFFD2DCE8)
    }
    val tickColor = when {
        darkGlass -> Color.White.copy(alpha = 0.45f)
        isDark -> Color(0xFF566E87)
        else -> Color(0xFFAAB8C8)
    }
    val thumbBorder = if (isDark) Color(0x33FFFFFF) else Color(0x1F000000)
    val thumbShadow = if (isDark) Color(0x66000000) else Color(0x24000000)

    val sliderLabel = stringResource(R.string.adaptive_noise_strength_label)
    val stateLabel = when {
        draftLevel >= 55 -> stringResource(R.string.adaptive_noise_state_less_noise)
        draftLevel <= 45 -> stringResource(R.string.adaptive_noise_state_more_noise)
        else -> stringResource(R.string.adaptive_noise_state_default)
    }

    fun updateFromX(xPx: Float, commit: Boolean) {
        val usableWidth = (trackWidthPx - thumbRadiusPx * 2f).coerceAtLeast(1f)
        val rawFraction = ((xPx - thumbRadiusPx) / usableWidth).coerceIn(0f, 1f)
        val snappedLevel = snapAdaptiveLevel(sliderFractionToAdaptiveLevel(rawFraction))
        sliderHaptics.onValueChanged(hapticView, snappedLevel)
        draftLevel = snappedLevel
        if (commit) onLevelChange(snappedLevel)
    }

    fun selectPreset(presetLevel: Int) {
        if (!enabled) return
        draftLevel = presetLevel
        sliderHaptics.sync(presetLevel)
        PodTideHaptics.sliderDetent(hapticView)
        onLevelChange(presetLevel)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier else Modifier.alpha(0.48f)),
    ) {
        if (showHeader) {
            val badge: @Composable () -> Unit = {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(
                            if (draftLevel in 46..54) {
                                if (darkGlass) Color.White.copy(alpha = 0.14f)
                                else palette.recessedTrack
                            } else if (darkGlass) {
                                Color.White.copy(alpha = 0.18f)
                            } else {
                                palette.softTintContainer
                            }
                        )
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = stateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (draftLevel in 46..54) {
                            secondaryTextColor
                        } else if (darkGlass) {
                            Color.White
                        } else {
                            palette.onSoftTintContainer
                        },
                    )
                }
            }
            if (density.fontScale >= 1.25f) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.adaptive_noise_strength_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryTextColor,
                    )
                    badge()
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        modifier = Modifier.weight(1f),
                        text = stringResource(R.string.adaptive_noise_strength_label),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryTextColor,
                    )
                    badge()
                }
            }
        }

        // Apple-style center-detented track + elevated white thumb
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .semantics {
                    contentDescription = sliderLabel
                    stateDescription = stateLabel
                    progressBarRangeInfo = ProgressBarRangeInfo(draftLevel.toFloat(), 0f..100f)
                    if (enabled) {
                        setProgress { next ->
                            val level = snapAdaptiveLevel(next.roundToInt().coerceIn(0, 100))
                            if (level == draftLevel) return@setProgress false
                            selectPreset(level)
                            true
                        }
                    } else disabled()
                }
                .onSizeChanged { trackWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        updateFromX(offset.x, commit = true)
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            isDragging = true
                            updateFromX(offset.x, commit = false)
                        },
                        onDragEnd = {
                            isDragging = false
                            onLevelChange(draftLevel)
                        },
                        onDragCancel = {
                            isDragging = false
                            draftLevel = coercedLevel
                        },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            updateFromX(change.position.x, commit = false)
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(48.dp)) {
                val centerY = size.height / 2f
                val trackHeight = 6.dp.toPx()
                val startX = thumbRadiusPx
                val endX = (size.width - thumbRadiusPx).coerceAtLeast(startX + 1f)
                val usableWidth = endX - startX
                val centerX = startX + usableWidth * 0.5f
                val thumbX = startX + usableWidth * animatedFraction

                // Subtle endpoint & center ticks (Apple iOS 18 style)
                val endTickHalf = 5.dp.toPx()
                val centerTickHalf = 8.dp.toPx()
                val tickStroke = 1.5.dp.toPx()
                drawLine(
                    color = tickColor,
                    start = Offset(startX, centerY - endTickHalf),
                    end = Offset(startX, centerY + endTickHalf),
                    strokeWidth = tickStroke,
                )
                drawLine(
                    color = tickColor,
                    start = Offset(endX, centerY - endTickHalf),
                    end = Offset(endX, centerY + endTickHalf),
                    strokeWidth = tickStroke,
                )

                // Full background pill track
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(startX, centerY - trackHeight / 2f),
                    size = Size(usableWidth, trackHeight),
                    cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                )

                // Active tint emanates from center Default mark toward thumb
                val activeStart = minOf(centerX, thumbX)
                val activeWidth = abs(thumbX - centerX)
                if (activeWidth > 0.5f) {
                    drawRoundRect(
                        color = accent,
                        topLeft = Offset(activeStart, centerY - trackHeight / 2f),
                        size = Size(activeWidth, trackHeight),
                        cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
                    )
                }

                // Crisp center detent notch on top of track
                drawLine(
                    color = if (draftLevel in 46..54) accent else tickColor,
                    start = Offset(centerX, centerY - centerTickHalf),
                    end = Offset(centerX, centerY + centerTickHalf),
                    strokeWidth = 2.dp.toPx(),
                )

                // Soft shadow under elevated pure-white circular thumb
                val radius = thumbRadiusPx * thumbScale
                drawCircle(
                    color = thumbShadow,
                    radius = radius + 1.5.dp.toPx(),
                    center = Offset(thumbX, centerY + 1.5.dp.toPx()),
                )
                drawCircle(
                    color = Color.White,
                    radius = radius,
                    center = Offset(thumbX, centerY),
                )
                drawCircle(
                    color = thumbBorder,
                    radius = radius,
                    center = Offset(thumbX, centerY),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.75.dp.toPx()),
                )
            }
        }


        // Three Apple iOS 18 anchor labels — tappable for effortless one-tap positioning
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnchorLabel(
                text = stringResource(R.string.adaptive_noise_anchor_less_noise),
                highlighted = draftLevel >= 55,
                enabled = enabled,
                highlightColor = highlightInk,
                idleColor = secondaryTextColor,
                onClick = { selectPreset(100) },
            )
            AnchorLabel(
                text = stringResource(R.string.adaptive_noise_anchor_default),
                highlighted = draftLevel in 46..54,
                enabled = enabled,
                highlightColor = highlightInk,
                idleColor = secondaryTextColor,
                onClick = { selectPreset(50) },
            )
            AnchorLabel(
                text = stringResource(R.string.adaptive_noise_anchor_more_noise),
                highlighted = draftLevel <= 45,
                enabled = enabled,
                highlightColor = highlightInk,
                idleColor = secondaryTextColor,
                onClick = { selectPreset(0) },
            )
        }

        if (showDescription) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.adaptive_noise_strength_description),
                style = MaterialTheme.typography.bodySmall,
                color = secondaryTextColor,
            )
        }
    }
}

@Composable
private fun AnchorLabel(
    text: String,
    highlighted: Boolean,
    enabled: Boolean,
    highlightColor: Color,
    idleColor: Color,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = if (highlighted) FontWeight.SemiBold else FontWeight.Normal,
        color = if (highlighted) highlightColor else idleColor,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
    )
}

/** Maps ANC strength level (100 = Less Noise, 50 = Default, 0 = More Noise) to slider position (0f..1f). */
internal fun adaptiveLevelToSliderFraction(level: Int): Float =
    ((100 - level.coerceIn(0, 100)) / 100f).coerceIn(0f, 1f)

/** Maps slider position (0f = Less Noise, 0.5f = Default, 1f = More Noise) to ANC strength level (100..0). */
internal fun sliderFractionToAdaptiveLevel(fraction: Float): Int =
    ((1f - fraction.coerceIn(0f, 1f)) * 100f).roundToInt().coerceIn(0, 100)

/** Soft magnetic detent around center Default (50) and endpoints (0, 100) for Apple-like precision. */
internal fun snapAdaptiveLevel(rawLevel: Int): Int = when {
    rawLevel in 47..53 -> 50
    rawLevel >= 98 -> 100
    rawLevel <= 2 -> 0
    else -> rawLevel.coerceIn(0, 100)
}

private fun detentOf(level: Int): Int = when (level) {
    100 -> -1
    50 -> 1
    0 -> 2
    else -> 0
}

@Preview2
@Composable
private fun AdaptiveNoiseControlDefaultPreview() = PreviewWrapper {
    AdaptiveNoiseControl(
        level = 50,
        enabled = true,
        onLevelChange = {},
        modifier = Modifier.padding(16.dp),
    )
}

@Preview2
@Composable
private fun AdaptiveNoiseControlLessNoisePreview() = PreviewWrapper {
    AdaptiveNoiseControl(
        level = 85,
        enabled = true,
        onLevelChange = {},
        modifier = Modifier.padding(16.dp),
    )
}
