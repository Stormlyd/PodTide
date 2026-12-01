package eu.darken.capod.common.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.twotone.Notifications
import eu.darken.capod.common.compose.Preview2
import eu.darken.capod.common.compose.PreviewWrapper

@Composable
fun SettingsSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        if (title != null) {
            SettingsCategoryHeader(
                text = title,
                modifier = Modifier.padding(bottom = 2.dp),
            )
        }
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            tonalElevation = 0.dp,
        ) {
            Column(content = content)
        }
    }
}

@Preview2
@Composable
private fun SettingsSectionPreview() = PreviewWrapper {
    SettingsSection(title = "Reactions") {
        SettingsSwitchItem(
            icon = Icons.TwoTone.Notifications,
            title = "Auto Play",
            subtitle = "Resume playback when AirPods are inserted",
            checked = true,
            onCheckedChange = {},
        )
        SettingsSwitchItem(
            icon = Icons.TwoTone.Notifications,
            title = "Auto Pause",
            subtitle = "Pause when AirPods are removed",
            checked = false,
            onCheckedChange = {},
        )
    }
}
