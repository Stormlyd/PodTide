package eu.darken.capod.main.ui.overview.cards.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.AppleTypography
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.appleui.rememberReduceMotion
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper
import eu.darken.capod.main.ui.components.icon
import eu.darken.capod.main.ui.components.shortLabelRes
import eu.darken.capod.pods.core.apple.aap.protocol.AapSetting
import kotlin.math.abs
import kotlin.math.roundToInt

enum class AncSelectorStyle {
    /** Equal-width columns with 24dp icon above always-visible 13sp label (Home & Quick Panel). */
    EXPANDED,

    /** Single-row compact segmented pill for space-constrained surfaces. */
    COMPACT,
}

private val CompactTrackShape = AppleCardMetrics.InnerShape
private val CompactThumbShape = AppleCardMetrics.SmallShape
private val CompactTrackInset = 4.dp
private val CompactTrackHeight = 46.dp
private val CollapsedSlotWidth = 50.dp

/** Apple iOS display order: Off -> Transparency -> Adaptive -> Noise Cancellation. */
internal val AppleAncModeDisplayOrder = listOf(
    AapSetting.AncMode.Value.OFF,
    AapSetting.AncMode.Value.TRANSPARENCY,
    AapSetting.AncMode.Value.ADAPTIVE,
    AapSetting.AncMode.Value.ON,
)

internal fun orderAncModesForDisplay(
    supportedModes: List<AapSetting.AncMode.Value>,
): List<AapSetting.AncMode.Value> {
    if (supportedModes.size <= 1) return supportedModes
    val orderIndex = AppleAncModeDisplayOrder.withIndex().associate { it.value to it.index }
    return supportedModes.distinct().sortedBy { orderIndex[it] ?: Int.MAX_VALUE }
}

/**
 * Unified listening-mode picker supporting:
 * - [AncSelectorStyle.EXPANDED]: equal-width vertical icon+label slots with spring sliding pill
 *   (56dp min height, 24dp icons, always-visible 13/17sp labels, Reduce Motion support).
 * - [AncSelectorStyle.COMPACT]: single-row pill with sliding active label.
 *
 * Accepts a nullable [currentMode]: when `currentMode == null` and `pendingMode == null`, zero
 * slots are highlighted so unconfirmed state never falsely illuminates ANC.
 */
@Composable
fun AncModeSelector(
    modifier: Modifier = Modifier,
    currentMode: AapSetting.AncMode.Value?,
    supportedModes: List<AapSetting.AncMode.Value>,
    onModeSelected: (AapSetting.AncMode.Value) -> Unit,
    pendingMode: AapSetting.AncMode.Value? = null,
    enabled: Boolean = true,
    style: AncSelectorStyle = AncSelectorStyle.EXPANDED,
    darkGlass: Boolean = false,
) {
    val orderedModes = remember(supportedModes) { orderAncModesForDisplay(supportedModes) }
    if (orderedModes.isEmpty()) return

    when (style) {
        AncSelectorStyle.EXPANDED -> ExpandedAncModeSelector(
            modifier = modifier,
            currentMode = currentMode,
            orderedModes = orderedModes,
            onModeSelected = onModeSelected,
            pendingMode = pendingMode,
            enabled = enabled,
            darkGlass = darkGlass,
        )

        AncSelectorStyle.COMPACT -> CompactAncModeSelector(
            modifier = modifier,
            currentMode = currentMode,
            orderedModes = orderedModes,
            onModeSelected = onModeSelected,
            pendingMode = pendingMode,
            enabled = enabled,
        )
    }
}

@Composable
private fun ExpandedAncModeSelector(
    modifier: Modifier,
    currentMode: AapSetting.AncMode.Value?,
    orderedModes: List<AapSetting.AncMode.Value>,
    onModeSelected: (AapSetting.AncMode.Value) -> Unit,
    pendingMode: AapSetting.AncMode.Value?,
    enabled: Boolean,
    darkGlass: Boolean,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val reduceMotion = rememberReduceMotion()

    val currentIndex = currentMode?.let { orderedModes.indexOf(it) } ?: -1
    val requestedMode = pendingMode ?: currentMode
    val requestedIndex = requestedMode?.let { orderedModes.indexOf(it) } ?: -1
    val targetIndex = if (requestedIndex >= 0) requestedIndex else currentIndex
    val isPending = pendingMode != null && requestedIndex >= 0 && pendingMode != currentMode
    val hasHighlight = targetIndex >= 0

    val lastKnownIndex = remember { mutableIntStateOf(targetIndex.coerceAtLeast(0)) }
    val thumbIndex = if (hasHighlight) targetIndex else lastKnownIndex.intValue
    SideEffect { if (hasHighlight) lastKnownIndex.intValue = targetIndex }

    val thumbAlpha by animateFloatAsState(
        targetValue = if (hasHighlight) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(180),
        label = "expandedAncThumbAlpha",
    )

    val pendingPulse = if (isPending && !reduceMotion) {
        val pulse by rememberInfiniteTransition(label = "expandedAncPending").animateFloat(
            initialValue = 0.22f,
            targetValue = 0.42f,
            animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
            label = "expandedAncPendingPulse",
        )
        pulse
    } else if (isPending) {
        0.30f
    } else {
        1f
    }

    val containerBg = if (darkGlass) Color.White.copy(alpha = 0.08f) else palette.recessedTrack
    val selectedColor = if (darkGlass) Color.White else palette.selectedContainer
    val pendingBorderColor = if (darkGlass) Color.White else palette.accent
    val pendingPillBg = if (darkGlass) {
        Color.White.copy(alpha = pendingPulse * 0.5f)
    } else {
        palette.softTintContainer.copy(alpha = (pendingPulse + 0.50f).coerceAtMost(0.95f))
    }
    val activeInk = when {
        isPending -> if (darkGlass) Color.White else palette.accentInk
        darkGlass -> Color(0xFF141416)
        else -> palette.onSelectedContainer
    }
    val pendingPreviousInk = if (darkGlass) Color.White else palette.accentInk
    val idleInk = if (darkGlass) Color.White.copy(alpha = 0.72f) else palette.secondaryInk

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (!darkGlass) {
                    Modifier.border(0.6.dp, palette.separator, AppleCardMetrics.InnerShape)
                } else {
                    Modifier
                }
            )
            .then(if (enabled) Modifier else Modifier.alpha(0.55f)),
        shape = AppleCardMetrics.InnerShape,
        color = containerBg,
        tonalElevation = 0.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AppleCardMetrics.InnerPadding),
        ) {
            val slotCount = orderedModes.size
            val slotWidth = maxWidth / slotCount.toFloat()
            val targetOffset = slotWidth * thumbIndex
            val animatedOffset by animateDpAsState(
                targetValue = targetOffset,
                animationSpec = if (reduceMotion) {
                    snap()
                } else {
                    spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow)
                },
                label = "expandedAncThumbOffset",
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min)
                    .heightIn(min = AppleCardMetrics.ExpandedModeControlMinHeight),
            ) {
                // Sliding active / pending pill
                Box(
                    modifier = Modifier
                        .offset(x = animatedOffset)
                        .width(slotWidth)
                        .fillMaxHeight()
                        .alpha(thumbAlpha)
                        .then(
                            if (!isPending && !darkGlass && !palette.isDark) {
                                Modifier.shadow(
                                    elevation = 2.dp,
                                    shape = AppleCardMetrics.SmallShape,
                                    ambientColor = Color(0x16000000),
                                    spotColor = Color(0x16000000),
                                )
                            } else {
                                Modifier
                            }
                        )
                        .clip(AppleCardMetrics.SmallShape)
                        .background(if (isPending) pendingPillBg else selectedColor)
                        .then(
                            if (isPending) {
                                Modifier.border(1.5.dp, pendingBorderColor, AppleCardMetrics.SmallShape)
                            } else {
                                Modifier
                            }
                        ),
                )

                val labelFontSize = when {
                    slotWidth < 68.dp -> 11.sp
                    slotWidth < 78.dp -> 12.sp
                    else -> AppleTypography.ModeLabel.fontSize
                }
                val labelLineHeight = when {
                    slotWidth < 68.dp -> 15.sp
                    slotWidth < 78.dp -> 16.sp
                    else -> AppleTypography.ModeLabel.lineHeight
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AppleCardMetrics.ExpandedModeControlMinHeight)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    orderedModes.forEachIndexed { index, mode ->
                        val isSelected = hasHighlight && index == targetIndex
                        val isPendingSlot = isPending && index == targetIndex
                        val label = stringResource(mode.shortLabelRes())
                        val waitingDesc = stringResource(R.string.anc_mode_waiting_confirm, label)
                        val targetTint = when {
                            isSelected -> activeInk
                            isPending && index == currentIndex -> pendingPreviousInk
                            else -> idleInk
                        }
                        val tint by animateColorAsState(
                            targetValue = targetTint,
                            animationSpec = if (reduceMotion) snap() else tween(180),
                            label = "expandedAncTint_${mode.name}",
                        )

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .heightIn(min = AppleCardMetrics.ExpandedModeControlMinHeight)
                                .clip(AppleCardMetrics.SmallShape)
                                .selectable(
                                    selected = index == currentIndex,
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                    onClick = {
                                        PodTideHaptics.toggle(hapticView, true)
                                        onModeSelected(mode)
                                    },
                                )
                                .semantics {
                                    contentDescription = label
                                    if (isPendingSlot) {
                                        stateDescription = waitingDesc
                                    }
                                }
                                .padding(horizontal = 2.dp, vertical = 5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                imageVector = mode.icon(),
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(24.dp),
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            val canWrap = label.contains(' ')
                            val slotLabelSize = if (!canWrap && label.length >= 10 && slotWidth < 92.dp) {
                                11.5.sp
                            } else {
                                labelFontSize
                            }
                            Text(
                                text = label,
                                style = AppleTypography.ModeLabel.copy(
                                    fontSize = slotLabelSize,
                                    lineHeight = labelLineHeight,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                ),
                                color = tint,
                                maxLines = if (canWrap) 2 else 1,
                                softWrap = canWrap,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.clearAndSetSemantics { },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact listening-mode picker: single-row track showing the label on the active slot only.
 */
@Composable
private fun CompactAncModeSelector(
    modifier: Modifier,
    currentMode: AapSetting.AncMode.Value?,
    orderedModes: List<AapSetting.AncMode.Value>,
    onModeSelected: (AapSetting.AncMode.Value) -> Unit,
    pendingMode: AapSetting.AncMode.Value?,
    enabled: Boolean,
) {
    val reduceMotion = rememberReduceMotion()
    val currentIndex = currentMode?.let { orderedModes.indexOf(it) } ?: -1
    val requestedIndex = (pendingMode ?: currentMode)?.let { orderedModes.indexOf(it) } ?: -1
    val targetIndex = if (requestedIndex >= 0) requestedIndex else currentIndex
    val isPending = pendingMode != null && requestedIndex >= 0 && pendingMode != currentMode

    val lastKnownIndex = remember { mutableIntStateOf(targetIndex.coerceAtLeast(0)) }
    val thumbIndex = if (targetIndex >= 0) targetIndex else lastKnownIndex.intValue
    SideEffect { if (targetIndex >= 0) lastKnownIndex.intValue = targetIndex }

    val animatedIndex by animateFloatAsState(
        targetValue = thumbIndex.toFloat(),
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "ancThumbPosition",
    )
    val thumbAlpha by animateFloatAsState(
        targetValue = if (targetIndex >= 0) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else tween(200),
        label = "ancThumbAlpha",
    )
    val pendingFill = if (isPending && !reduceMotion) {
        val pulse by rememberInfiniteTransition(label = "ancPending").animateFloat(
            initialValue = 0.10f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
            label = "ancPendingPulse",
        )
        pulse
    } else if (isPending) {
        0.22f
    } else {
        0f
    }

    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val accent = palette.accent
    val thumbBg = palette.selectedContainer
    val activeContent = if (isPending) palette.accentInk else palette.onSelectedContainer
    val idleContent = palette.secondaryInk

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier else Modifier.alpha(0.45f)),
        shape = CompactTrackShape,
        color = palette.recessedTrack,
        tonalElevation = 0.dp,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(CompactTrackInset)
                .height(CompactTrackHeight),
        ) {
            val slots = orderedModes.size
            val equalWidth = maxWidth / slots.toFloat()
            val collapsedWidth = minOf(CollapsedSlotWidth, equalWidth)
            val expandedWidth = maxWidth - collapsedWidth * (slots - 1)

            val position = animatedIndex.coerceIn(0f, (slots - 1).toFloat())
            val reveals = orderedModes.indices.map {
                if (targetIndex < 0) 0f else (1f - abs(it - position)).coerceIn(0f, 1f)
            }
            val widths = if (targetIndex < 0) {
                List(slots) { equalWidth }
            } else {
                reveals.map { collapsedWidth + (expandedWidth - collapsedWidth) * it }
            }
            val thumbOffset = collapsedWidth * position

            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .width(expandedWidth)
                    .fillMaxHeight()
                    .alpha(thumbAlpha)
                    .then(
                        if (!isPending) {
                            Modifier.shadow(
                                elevation = if (palette.isDark) 2.dp else 3.dp,
                                shape = CompactThumbShape,
                                ambientColor = Color(0x24000000),
                                spotColor = Color(0x24000000),
                            )
                        } else {
                            Modifier
                        }
                    )
                    .clip(CompactThumbShape)
                    .background(if (isPending) accent.copy(alpha = pendingFill) else thumbBg)
                    .then(if (isPending) Modifier.border(1.5.dp, accent, CompactThumbShape) else Modifier),
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .selectableGroup(),
            ) {
                orderedModes.forEachIndexed { index, mode ->
                    AncModeSlot(
                        mode = mode,
                        label = stringResource(mode.shortLabelRes()),
                        reveal = reveals[index],
                        width = widths[index],
                        contentColor = when {
                            isPending && index == currentIndex -> palette.accentInk
                            else -> lerp(idleContent, activeContent, reveals[index])
                        },
                        selected = index == currentIndex,
                        pending = isPending && index == targetIndex,
                        enabled = enabled,
                        onClick = {
                            PodTideHaptics.toggle(hapticView, true)
                            onModeSelected(mode)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AncModeSlot(
    mode: AapSetting.AncMode.Value,
    label: String,
    reveal: Float,
    width: Dp,
    contentColor: Color,
    selected: Boolean,
    pending: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val waitingDesc = stringResource(R.string.anc_mode_waiting_confirm, label)
    Box(
        modifier = Modifier
            .width(width)
            .fillMaxHeight()
            .clip(CompactThumbShape)
            .selectable(
                selected = selected,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics {
                contentDescription = label
                if (pending) stateDescription = waitingDesc
            }
            .clipToBounds(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 2.dp),
        ) {
            Icon(
                imageVector = mode.icon(),
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(6.dp * reveal))
            RevealingLabel(text = label, reveal = reveal, color = contentColor)
        }
    }
}

@Composable
private fun RevealingLabel(
    text: String,
    reveal: Float,
    color: Color,
) {
    if (reveal <= 0f) return
    Box(modifier = Modifier.clipToBounds()) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .clearAndSetSemantics { }
                .alpha(reveal)
                .layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints.copy(minWidth = 0))
                    layout((placeable.width * reveal).roundToInt(), placeable.height) {
                        placeable.placeRelative(0, 0)
                    }
                },
        )
    }
}

private val PreviewModes = listOf(
    AapSetting.AncMode.Value.OFF,
    AapSetting.AncMode.Value.TRANSPARENCY,
    AapSetting.AncMode.Value.ADAPTIVE,
    AapSetting.AncMode.Value.ON,
)

@Preview2
@Composable
private fun AncModeSelectorExpandedPreview() = PreviewWrapper {
    AncModeSelector(
        currentMode = AapSetting.AncMode.Value.ON,
        supportedModes = PreviewModes,
        onModeSelected = {},
        style = AncSelectorStyle.EXPANDED,
    )
}

@Preview2
@Composable
private fun AncModeSelectorPendingPreview() = PreviewWrapper {
    AncModeSelector(
        currentMode = AapSetting.AncMode.Value.ON,
        supportedModes = PreviewModes,
        onModeSelected = {},
        pendingMode = AapSetting.AncMode.Value.TRANSPARENCY,
        style = AncSelectorStyle.EXPANDED,
    )
}

@Preview2
@Composable
private fun AncModeSelectorUnknownModePreview() = PreviewWrapper {
    AncModeSelector(
        currentMode = null,
        supportedModes = PreviewModes,
        onModeSelected = {},
        enabled = false,
        style = AncSelectorStyle.EXPANDED,
    )
}

@Preview2
@Composable
private fun AncModeSelectorCompactPreview() = PreviewWrapper {
    AncModeSelector(
        currentMode = AapSetting.AncMode.Value.ADAPTIVE,
        supportedModes = PreviewModes,
        onModeSelected = {},
        style = AncSelectorStyle.COMPACT,
    )
}
