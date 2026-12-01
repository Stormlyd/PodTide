package eu.darken.capod.common.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Notifications
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import eu.darken.capod.common.appleui.AppleSwitch
import eu.darken.capod.common.appleui.PodTideHaptics
import eu.darken.capod.common.appleui.currentHapticView
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper

@Composable
fun SettingsSwitchItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    requiresUpgrade: Boolean = false,
) {
    val hapticView = currentHapticView()
    SettingsBaseItem(
        icon = icon,
        title = title,
        onClick = {
            val next = !checked
            PodTideHaptics.toggle(hapticView, next)
            onCheckedChange(next)
        },
        modifier = modifier,
        subtitle = subtitle,
        enabled = enabled,
        requiresUpgrade = requiresUpgrade,
        grouped = true,
        trailingContent = {
            AppleSwitch(
                checked = checked,
                onCheckedChange = if (requiresUpgrade) null else onCheckedChange,
                enabled = enabled,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    )
}

@Preview2
@Composable
private fun SettingsSwitchItemOnPreview() = PreviewWrapper {
    SettingsSwitchItem(
        icon = Icons.TwoTone.Notifications,
        title = "Show notifications",
        subtitle = "Display connection notifications",
        checked = true,
        onCheckedChange = {},
    )
}

@Preview2
@Composable
private fun SettingsSwitchItemOffPreview() = PreviewWrapper {
    SettingsSwitchItem(
        icon = Icons.TwoTone.Notifications,
        title = "Show notifications",
        subtitle = "Display connection notifications",
        checked = false,
        onCheckedChange = {},
    )
}
