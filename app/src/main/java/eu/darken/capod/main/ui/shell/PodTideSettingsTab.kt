package eu.darken.capod.main.ui.shell

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DevicesOther
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LocationSearching
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.darken.capod.R
import eu.darken.capod.common.BuildConfigWrap
import eu.darken.capod.common.appleui.AppleCardMetrics
import eu.darken.capod.common.appleui.AppleGroupedSection
import eu.darken.capod.common.appleui.AppleIconBadge
import eu.darken.capod.common.appleui.AppleInsetDivider
import eu.darken.capod.common.appleui.AppleNavigationRow
import eu.darken.capod.common.appleui.ApplePageHeader
import eu.darken.capod.common.appleui.AppleSwitchRow
import eu.darken.capod.common.appleui.AppleTokens
import eu.darken.capod.common.appleui.oceanSlateBackdrop
import eu.darken.capod.common.locale.AppLanguage
import eu.darken.capod.common.settings.ThemeColorSelectorDialog
import eu.darken.capod.common.theming.ThemeColor
import eu.darken.capod.common.theming.ThemeMode
import eu.darken.capod.common.theming.ThemeStyle
import eu.darken.capod.main.core.AncTileClickAction
import eu.darken.capod.main.ui.devicesettings.DeviceSettingsViewModel
import eu.darken.capod.main.ui.devicesettings.cards.BatteryHealthTexts
import eu.darken.capod.main.ui.devicesettings.cards.DeviceInfoBottomSheet
import eu.darken.capod.main.ui.devicesettings.cards.buildDeviceInfoDetailItems
import eu.darken.capod.main.ui.devicesettings.cards.rememberDeviceInfoDetailLabels
import eu.darken.capod.main.ui.devicesettings.dialogs.RenameDialog
import eu.darken.capod.main.ui.settings.general.GeneralSettingsViewModel
import eu.darken.capod.pods.core.apple.artwork
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * Tab 3 — Devices & Settings.
 * Clean Apple Settings hierarchy:
 * 1. My Earbuds (Active spotlight + About/Rename + Manage Profiles + Add + Find AirPods)
 * 2. Notifications & Status Bar
 * 3. Appearance & Preferences
 * 4. Diagnostics & Collapsible BLE Compatibility Options
 * 5. Support & About
 */
@Composable
fun PodTideSettingsTab(
    deviceState: DeviceSettingsViewModel.State?,
    generalState: GeneralSettingsViewModel.State?,
    selectedLanguage: AppLanguage,
    onLanguageSelected: (AppLanguage) -> Unit,
    onRenameDevice: (String) -> Unit,
    onManageDevices: () -> Unit,
    onAddDevice: () -> Unit,
    onFindAirPodsClick: () -> Unit,
    onShowIdleNotificationChanged: (Boolean) -> Unit,
    onShowLiveBatteryInNotificationChanged: (Boolean) -> Unit,
    onShowConnectedNotificationChanged: (Boolean) -> Unit,
    onKeepNotificationAfterDisconnectChanged: (Boolean) -> Unit,
    onShowBatteryInStatusBarChanged: (Boolean) -> Unit = {},
    onHideUnmatchedDevicesChanged: (Boolean) -> Unit,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onThemeStyleSelected: (ThemeStyle) -> Unit,
    onThemeColorSelected: (ThemeColor) -> Unit,
    onAncTileClickActionSelected: (AncTileClickAction) -> Unit = {},
    onTroubleShooter: () -> Unit,
    onOffloadedFilteringDisabledChanged: (Boolean) -> Unit,
    onOffloadedBatchingDisabledChanged: (Boolean) -> Unit,
    onUseIndirectScanResultCallbackChanged: (Boolean) -> Unit,
    onSupport: () -> Unit,
    onWiki: () -> Unit,
    onChangelog: () -> Unit,
    onAcknowledgements: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    bottomContentPadding: PaddingValues,
) {
    val palette = AppleTokens.palette
    val device = deviceState?.device

    var showLanguageDialog by remember { mutableStateOf(false) }
    var showThemeModeDialog by remember { mutableStateOf(false) }
    var showThemeStyleDialog by remember { mutableStateOf(false) }
    var showColorDialog by remember { mutableStateOf(false) }
    var showTileActionDialog by remember { mutableStateOf(false) }
    var showBleCompat by remember { mutableStateOf(false) }
    var showDeviceInfoSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }

    val locale = LocalConfiguration.current.locales[0]
    val zoneId = ZoneId.systemDefault()
    val dateFormatter = remember(locale, zoneId) {
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).withZone(zoneId)
    }
    val detailLabels = rememberDeviceInfoDetailLabels()
    val batteryHealthTexts = when {
        deviceState?.batteryHealth != null -> BatteryHealthTexts(
            left = deviceState.batteryHealth.left?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
            right = deviceState.batteryHealth.right?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
            headset = deviceState.batteryHealth.headset?.let {
                stringResource(R.string.device_settings_info_battery_health_value, it.percent)
            },
        )
        deviceState?.batteryHealthPending == true -> BatteryHealthTexts(
            pending = stringResource(R.string.device_settings_info_battery_health_pending),
        )
        else -> null
    }
    val detailItems = if (device != null) {
        buildDeviceInfoDetailItems(
            info = device.deviceInfo,
            labels = detailLabels,
            formatDate = { instant -> dateFormatter.format(instant) },
            batteryHealth = batteryHealthTexts,
        )
    } else emptyList()

    val isMaterialYouActive = generalState?.themeState?.style == ThemeStyle.MATERIAL_YOU &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .oceanSlateBackdrop(palette)
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            top = 6.dp,
            bottom = bottomContentPadding.calculateBottomPadding() + 96.dp,
        ),
    ) {
        item(key = "settings_header") {
            ApplePageHeader(title = stringResource(R.string.podtide_tab_settings))
        }

        // ── Group 1: My Earbuds ───────────────────────────────────────────────
        item(key = "group_my_devices") {
            AppleGroupedSection(title = stringResource(R.string.podtide_section_my_devices)) {
                if (device != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = detailItems.isNotEmpty()) { showDeviceInfoSheet = true }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            painter = painterResource(device.model.artwork.hero),
                            contentDescription = null,
                            modifier = Modifier
                                .size(50.dp)
                                .clip(AppleCardMetrics.SmallShape)
                                .background(palette.recessedTrack)
                                .padding(4.dp),
                            contentScale = ContentScale.Fit,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.deviceInfo?.name?.takeIf { it.isNotBlank() }
                                    ?: device.label
                                    ?: device.model.label,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.primaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val fw = device.deviceInfo?.firmwareVersion?.takeIf { it.isNotBlank() }
                            Text(
                                text = if (fw != null) "${device.model.label} · $fw" else device.model.label,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryInk,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (detailItems.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = stringResource(R.string.podtide_device_details),
                                tint = palette.accentInk,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                    if (device.isAapReady && device.deviceInfo != null) {
                        AppleInsetDivider()
                        AppleNavigationRow(
                            title = stringResource(R.string.device_settings_rename_label),
                            value = device.deviceInfo?.name,
                            icon = Icons.Rounded.Edit,
                            iconBackground = palette.accent,
                            onClick = { showRenameDialog = true },
                        )
                    }
                    AppleInsetDivider()
                }

                AppleNavigationRow(
                    title = stringResource(R.string.settings_devices_label),
                    subtitle = stringResource(R.string.settings_devices_description),
                    icon = Icons.Rounded.DevicesOther,
                    iconBackground = palette.indigo,
                    onClick = onManageDevices,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.podtide_add_device),
                    icon = Icons.Rounded.Add,
                    iconBackground = palette.signalGreen,
                    onClick = onAddDevice,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.settings_find_airpods_title),
                    subtitle = stringResource(R.string.settings_find_airpods_summary),
                    icon = Icons.Rounded.LocationSearching,
                    iconBackground = palette.signalGreen,
                    onClick = onFindAirPodsClick,
                )
            }
        }

        // ── Group 2: Notifications ────────────────────────────────────────────
        if (generalState != null) {
            item(key = "group_notifications") {
                AppleGroupedSection(title = stringResource(R.string.podtide_section_notifications)) {
                    AppleSwitchRow(
                        title = stringResource(R.string.settings_monitor_live_battery_label),
                        subtitle = stringResource(R.string.podtide_cue_notif_live_battery),
                        infoText = stringResource(R.string.podtide_live_battery_connected_only_desc),
                        checked = generalState.showLiveBatteryInNotification,
                        onCheckedChange = onShowLiveBatteryInNotificationChanged,
                        icon = Icons.Rounded.BatteryStd,
                        iconBackground = palette.signalGreen,
                    )
                    AppleInsetDivider()
                    AppleSwitchRow(
                        title = stringResource(R.string.settings_monitor_idle_notification_label),
                        subtitle = stringResource(R.string.podtide_cue_notif_idle),
                        infoText = stringResource(R.string.settings_monitor_idle_notification_description),
                        checked = generalState.showIdleNotification,
                        onCheckedChange = onShowIdleNotificationChanged,
                        icon = Icons.Rounded.Notifications,
                        iconBackground = palette.slateBadge,
                    )
                    if (generalState.showLiveBatteryInNotification) {
                        AppleInsetDivider()
                        AppleSwitchRow(
                            title = stringResource(R.string.settings_monitor_connected_notification_label),
                            infoText = stringResource(R.string.settings_monitor_connected_notification_description),
                            checked = generalState.showConnectedNotification,
                            onCheckedChange = onShowConnectedNotificationChanged,
                            icon = Icons.Rounded.Notifications,
                            iconBackground = palette.coral,
                        )
                        if (generalState.showConnectedNotification) {
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_keep_notification_after_disconnect_label),
                                infoText = stringResource(R.string.settings_keep_notification_after_disconnect_description),
                                checked = generalState.keepNotificationAfterDisconnect,
                                onCheckedChange = onKeepNotificationAfterDisconnectChanged,
                                icon = Icons.Rounded.Notifications,
                                iconBackground = palette.amber,
                            )
                        }
                    }
                }
            }

            // ── Group 3: Appearance & Preferences ─────────────────────────────
            item(key = "group_appearance") {
                AppleGroupedSection(title = stringResource(R.string.podtide_section_appearance)) {
                    AppleNavigationRow(
                        title = stringResource(R.string.app_language_title),
                        value = stringResource(
                            when (selectedLanguage) {
                                AppLanguage.SYSTEM -> R.string.app_language_system
                                AppLanguage.SIMPLIFIED_CHINESE -> R.string.app_language_chinese
                                AppLanguage.ENGLISH -> R.string.app_language_english
                            }
                        ),
                        icon = Icons.Rounded.Language,
                        iconBackground = palette.accent,
                        onClick = { showLanguageDialog = true },
                    )
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.ui_theme_mode_label),
                        value = stringResource(generalState.themeState.mode.labelRes),
                        icon = Icons.Rounded.DarkMode,
                        iconBackground = palette.indigo,
                        onClick = { showThemeModeDialog = true },
                    )
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.ui_theme_style_label),
                        value = stringResource(generalState.themeState.style.labelRes),
                        icon = Icons.Rounded.Contrast,
                        iconBackground = palette.slateBadge,
                        onClick = { showThemeStyleDialog = true },
                    )
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.ui_theme_color_label),
                        value = if (isMaterialYouActive) {
                            stringResource(R.string.ui_theme_color_disabled_materialyou)
                        } else {
                            stringResource(generalState.themeState.color.labelRes)
                        },
                        icon = Icons.Rounded.Palette,
                        iconBackground = palette.purple,
                        enabled = !isMaterialYouActive,
                        onClick = { showColorDialog = true },
                    )
                    AppleInsetDivider()
                    AppleNavigationRow(
                        title = stringResource(R.string.settings_tile_click_action_title),
                        subtitle = stringResource(R.string.settings_tile_click_action_desc),
                        value = stringResource(
                            when (generalState.ancTileClickAction) {
                                AncTileClickAction.OPEN_PANEL -> R.string.settings_tile_click_action_panel
                                AncTileClickAction.CYCLE_MODE -> R.string.settings_tile_click_action_cycle
                            }
                        ),
                        icon = Icons.Rounded.Tune,
                        iconBackground = palette.teal,
                        onClick = { showTileActionDialog = true },
                    )
                    AppleInsetDivider()
                    AppleSwitchRow(
                        title = stringResource(R.string.settings_overview_hide_unmatched_label),
                        subtitle = stringResource(R.string.settings_overview_hide_unmatched_description),
                        checked = generalState.hideUnmatchedDevices,
                        onCheckedChange = onHideUnmatchedDevicesChanged,
                        icon = Icons.Rounded.VisibilityOff,
                        iconBackground = palette.slateBadge,
                    )
                }
            }

            // ── Group 4: Diagnostics & Collapsible BLE Compatibility ──────────
            item(key = "group_diagnostics") {
                AppleGroupedSection(title = stringResource(R.string.podtide_section_diagnostics)) {
                    AppleNavigationRow(
                        title = stringResource(R.string.troubleshooter_title),
                        subtitle = stringResource(R.string.podtide_troubleshooter_subtitle),
                        icon = Icons.Rounded.BugReport,
                        iconBackground = palette.amber,
                        onClick = onTroubleShooter,
                    )
                    AppleInsetDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showBleCompat = !showBleCompat }
                            .padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppleIconBadge(icon = Icons.Rounded.Tune, containerColor = palette.slateBadge)
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.podtide_ble_compat_toggle),
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.primaryInk,
                            )
                            Text(
                                text = stringResource(R.string.podtide_ble_compat_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.secondaryInk,
                            )
                        }
                        Icon(
                            imageVector = if (showBleCompat) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = palette.tertiaryInk,
                        )
                    }
                    AnimatedVisibility(
                        visible = showBleCompat,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column {
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_compat_offloaded_filtering_disabled_title),
                                subtitle = stringResource(R.string.settings_compat_offloaded_filtering_disabled_summary),
                                checked = generalState.isOffloadedFilteringDisabled,
                                onCheckedChange = onOffloadedFilteringDisabledChanged,
                                icon = Icons.Rounded.FilterList,
                                iconBackground = palette.slateBadge,
                            )
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_compat_offloaded_batching_disabled_title),
                                subtitle = stringResource(R.string.settings_compat_offloaded_batching_disabled_summary),
                                checked = generalState.isOffloadedBatchingDisabled,
                                onCheckedChange = onOffloadedBatchingDisabledChanged,
                                icon = Icons.Rounded.Tune,
                                iconBackground = palette.slateBadge,
                            )
                            AppleInsetDivider()
                            AppleSwitchRow(
                                title = stringResource(R.string.settings_compat_indirectcallback_title),
                                subtitle = stringResource(R.string.settings_compat_indirectcallback_summary),
                                checked = generalState.useIndirectScanResultCallback,
                                onCheckedChange = onUseIndirectScanResultCallbackChanged,
                                icon = Icons.Rounded.AccountTree,
                                iconBackground = palette.slateBadge,
                            )
                        }
                    }
                }
            }
        }

        // ── Group 5: Support & About ──────────────────────────────────────────
        item(key = "group_about") {
            AppleGroupedSection(title = stringResource(R.string.podtide_section_about)) {
                AppleNavigationRow(
                    title = stringResource(R.string.settings_support_label),
                    subtitle = stringResource(R.string.settings_support_description),
                    icon = Icons.Rounded.SupportAgent,
                    iconBackground = palette.accent,
                    onClick = onSupport,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.settings_wiki_label),
                    subtitle = stringResource(R.string.settings_wiki_description),
                    icon = Icons.AutoMirrored.Rounded.MenuBook,
                    iconBackground = palette.teal,
                    onClick = onWiki,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.changelog_label),
                    value = BuildConfigWrap.VERSION_DESCRIPTION,
                    icon = Icons.Rounded.Info,
                    iconBackground = palette.indigo,
                    onClick = onChangelog,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.settings_acknowledgements_label),
                    subtitle = stringResource(R.string.general_thank_you_label),
                    icon = Icons.Rounded.Favorite,
                    iconBackground = palette.coral,
                    onClick = onAcknowledgements,
                )
                AppleInsetDivider()
                AppleNavigationRow(
                    title = stringResource(R.string.settings_privacy_policy_label),
                    subtitle = stringResource(R.string.settings_privacy_policy_desc),
                    icon = Icons.Rounded.Policy,
                    iconBackground = palette.slateBadge,
                    onClick = onPrivacyPolicy,
                )
            }
        }
    }

    // ── Sheets & Dialogs ──────────────────────────────────────────────────────

    if (showDeviceInfoSheet && detailItems.isNotEmpty()) {
        DeviceInfoBottomSheet(
            items = detailItems,
            onDismiss = { showDeviceInfoSheet = false },
        )
    }

    if (showRenameDialog && device?.deviceInfo != null) {
        RenameDialog(
            currentName = device.deviceInfo!!.name,
            onConfirm = { newName ->
                onRenameDevice(newName)
                showRenameDialog = false
            },
            onDismiss = { showRenameDialog = false },
        )
    }

    if (showLanguageDialog) {
        SettingsPickerDialog(
            title = stringResource(R.string.app_language_title),
            options = AppLanguage.entries.map { opt ->
                opt to stringResource(
                    when (opt) {
                        AppLanguage.SYSTEM -> R.string.app_language_system
                        AppLanguage.SIMPLIFIED_CHINESE -> R.string.app_language_chinese
                        AppLanguage.ENGLISH -> R.string.app_language_english
                    }
                )
            },
            onSelect = {
                onLanguageSelected(it)
                showLanguageDialog = false
            },
            onDismiss = { showLanguageDialog = false },
        )
    }

    if (showThemeModeDialog) {
        SettingsPickerDialog(
            title = stringResource(R.string.ui_theme_mode_label),
            options = ThemeMode.entries.map { it to stringResource(it.labelRes) },
            onSelect = {
                onThemeModeSelected(it)
                showThemeModeDialog = false
            },
            onDismiss = { showThemeModeDialog = false },
        )
    }

    if (showThemeStyleDialog) {
        SettingsPickerDialog(
            title = stringResource(R.string.ui_theme_style_label),
            options = ThemeStyle.entries.map { it to stringResource(it.labelRes) },
            onSelect = {
                onThemeStyleSelected(it)
                showThemeStyleDialog = false
            },
            onDismiss = { showThemeStyleDialog = false },
        )
    }

    if (showColorDialog && generalState != null) {
        ThemeColorSelectorDialog(
            selectedColor = generalState.themeState.color,
            onColorSelected = {
                onThemeColorSelected(it)
                showColorDialog = false
            },
            onDismiss = { showColorDialog = false },
        )
    }

    if (showTileActionDialog) {
        SettingsPickerDialog(
            title = stringResource(R.string.settings_tile_click_action_title),
            options = listOf(
                AncTileClickAction.OPEN_PANEL to stringResource(R.string.settings_tile_click_action_panel),
                AncTileClickAction.CYCLE_MODE to stringResource(R.string.settings_tile_click_action_cycle),
            ),
            onSelect = {
                onAncTileClickActionSelected(it)
                showTileActionDialog = false
            },
            onDismiss = { showTileActionDialog = false },
        )
    }
}

@Composable
private fun <T> SettingsPickerDialog(
    title: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.general_cancel_action))
            }
        },
    )
}
