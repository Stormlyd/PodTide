package eu.darken.capod.common.appleui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.R

enum class PodTideTab {
    HOME,
    CONTROLS,
    SETTINGS,
}

/**
 * Floating Apple-style 3-tab bottom capsule bar.
 * Cleanly differentiates PodTide's spatial navigation from CAPod / LibrePods single-page feeds.
 */
@Composable
fun AppleFloatingTabBar(
    selectedTab: PodTideTab,
    onSelectTab: (PodTideTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.35f to palette.canvasBottom.copy(alpha = 0.84f),
                    1f to palette.canvasBottom.copy(alpha = 0.98f),
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = AppleCardMetrics.PageInset, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .appleFloatingShadow(palette.isDark, shape = AppleCardMetrics.NavBarShape, elevation = 8.dp)
                .border(0.8.dp, palette.navBarBorder, AppleCardMetrics.NavBarShape),
            shape = AppleCardMetrics.NavBarShape,
            color = palette.navBarSurface,
            tonalElevation = 0.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TabPillItem(
                    tab = PodTideTab.HOME,
                    icon = Icons.Rounded.Headphones,
                    label = stringResource(R.string.podtide_tab_earbuds),
                    cd = stringResource(R.string.podtide_tab_earbuds),
                    isSelected = selectedTab == PodTideTab.HOME,
                    onClick = {
                        if (selectedTab != PodTideTab.HOME) {
                            PodTideHaptics.tap(hapticView)
                            onSelectTab(PodTideTab.HOME)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                TabPillItem(
                    tab = PodTideTab.CONTROLS,
                    icon = Icons.Rounded.Tune,
                    label = stringResource(R.string.podtide_tab_controls),
                    cd = stringResource(R.string.podtide_tab_controls),
                    isSelected = selectedTab == PodTideTab.CONTROLS,
                    onClick = {
                        if (selectedTab != PodTideTab.CONTROLS) {
                            PodTideHaptics.tap(hapticView)
                            onSelectTab(PodTideTab.CONTROLS)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                TabPillItem(
                    tab = PodTideTab.SETTINGS,
                    icon = Icons.Rounded.Settings,
                    label = stringResource(R.string.podtide_tab_settings),
                    cd = stringResource(R.string.settings_general_label),
                    isSelected = selectedTab == PodTideTab.SETTINGS,
                    onClick = {
                        if (selectedTab != PodTideTab.SETTINGS) {
                            PodTideHaptics.tap(hapticView)
                            onSelectTab(PodTideTab.SETTINGS)
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TabPillItem(
    tab: PodTideTab,
    icon: ImageVector,
    label: String,
    cd: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    val pillColor by animateColorAsState(
        targetValue = if (isSelected) palette.selectedContainer else Color.Transparent,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "tabPillBg_${tab.name}",
    )
    val contentColor by animateColorAsState(
        targetValue = if (isSelected) palette.onSelectedContainer else palette.secondaryInk,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "tabPillContent_${tab.name}",
    )

    Column(
        modifier = modifier
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(pillColor)
            .semantics { contentDescription = cd }
            .selectable(
                selected = isSelected,
                role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            modifier = Modifier.clearAndSetSemantics { },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
