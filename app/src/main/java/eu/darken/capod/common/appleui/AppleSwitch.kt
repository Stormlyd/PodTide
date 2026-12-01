package eu.darken.capod.common.appleui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * Tactile iOS-style capsule switch with spring physics and subtle elevation.
 */
@Composable
fun AppleSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    activeTrackColor: Color? = null,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val resolvedOnColor = activeTrackColor ?: palette.signalGreen
    val offTrackColor = if (palette.isDark) Color(0xFF39393D) else Color(0xFFE5E5EA)

    val trackColor by animateColorAsState(
        targetValue = if (checked) resolvedOnColor else offTrackColor,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "appleSwitchTrack",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "appleSwitchThumb",
    )

    val interactiveModifier = if (onCheckedChange != null) {
        Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Switch,
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onValueChange = { next ->
                PodTideHaptics.toggle(hapticView, next)
                onCheckedChange(next)
            },
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(if (enabled) Modifier else Modifier.alpha(0.45f))
            .size(width = 50.dp, height = 30.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(trackColor)
            .then(interactiveModifier)
            .padding(2.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(26.dp)
                .shadow(
                    elevation = if (palette.isDark) 2.dp else 3.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x33000000),
                    spotColor = Color(0x33000000),
                )
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}
