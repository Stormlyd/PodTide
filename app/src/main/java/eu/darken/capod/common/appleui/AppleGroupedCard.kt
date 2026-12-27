package eu.darken.capod.common.appleui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import eu.darken.capod.R

/**
 * Inset Grouped section with Ocean Slate card chrome (subtle ambient elevation + cool rim edge).
 */
@Composable
fun AppleGroupedSection(
    modifier: Modifier = Modifier,
    title: String? = null,
    footer: String? = null,
    headerTopPadding: Dp = 14.dp,
    headerBottomPadding: Dp = 6.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = AppleTokens.palette
    Column(modifier = modifier.fillMaxWidth().padding(horizontal = AppleCardMetrics.PageInset)) {
        if (!title.isNullOrBlank()) {
            Text(
                text = title,
                style = AppleTypography.Caption,
                fontWeight = FontWeight.SemiBold,
                color = palette.secondaryInk,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = headerTopPadding, bottom = headerBottomPadding),
            )
        } else {
            Spacer(Modifier.height(10.dp))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .appleCardChrome(
                    palette = palette,
                    shape = AppleCardMetrics.OuterShape,
                    elevation = AppleCardMetrics.SecondaryShadowElevation,
                )
                .clip(AppleCardMetrics.OuterShape),
            content = content,
        )
        if (!footer.isNullOrBlank()) {
            Text(
                text = footer,
                style = AppleTypography.Caption,
                color = palette.secondaryInk,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 7.dp, bottom = 4.dp),
            )
        }
    }
}

@Composable
fun AppleInsetDivider(
    insetStart: Dp = 64.dp,
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = insetStart, end = 16.dp),
        thickness = 0.6.dp,
        color = AppleTokens.palette.separator,
    )
}

/**
 * Refined 34dp Ocean Slate icon badge:
 * - When [containerColor] is [Color.Transparent], renders a crisp 22dp monochrome glyph directly
 *   (used in Home quick controls).
 * - When [containerColor] is provided, renders a calm low-saturation tinted tile (14% alpha light /
 *   22% dark, 10dp corner) with a crisp 21dp unified-weight glyph inside — replacing noisy small
 *   candy-colored squares.
 */
@Composable
fun AppleIconBadge(
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    containerColor: Color,
    iconTint: Color? = null,
    enabled: Boolean = true,
    size: Dp = 34.dp,
) {
    val palette = AppleTokens.palette
    val isTransparent = containerColor == Color.Transparent
    val resolvedBg = if (isTransparent) {
        Color.Transparent
    } else {
        containerColor.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
    }
    val resolvedTint = iconTint ?: when {
        isTransparent -> if (enabled) palette.primaryInk else palette.secondaryInk
        !enabled -> palette.secondaryInk
        palette.isDark -> lerp(containerColor, Color.White, 0.26f)
        else -> containerColor
    }

    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(resolvedBg),
        contentAlignment = Alignment.Center,
    ) {
        val glyphSize = if (isTransparent) 22.dp else 21.dp
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(glyphSize),
            )
        } else if (iconPainter != null) {
            Icon(
                painter = iconPainter,
                contentDescription = null,
                tint = resolvedTint,
                modifier = Modifier.size(glyphSize),
            )
        }
    }
}

@Composable
private fun RowInfoButton(
    title: String,
    infoText: String,
    modifier: Modifier = Modifier,
) {
    val palette = AppleTokens.palette
    var showDialog by remember { mutableStateOf(false) }
    val cd = stringResource(R.string.podtide_row_info_cd, title)
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button) { showDialog = true }
            .semantics { contentDescription = cd },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = null,
            tint = palette.tertiaryInk,
            modifier = Modifier.size(16.dp),
        )
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            containerColor = palette.cardSurface,
            title = {
                Text(
                    text = title,
                    style = AppleTypography.Title,
                    color = palette.primaryInk,
                )
            },
            text = {
                Text(
                    text = infoText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.secondaryInk,
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(
                        text = stringResource(android.R.string.ok),
                        color = palette.accentInk,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RowTitleWithBadge(
    title: String,
    badge: String?,
    enabled: Boolean,
) {
    val palette = AppleTokens.palette
    if (badge.isNullOrBlank()) {
        Text(
            text = title,
            style = AppleTypography.Body,
            fontWeight = FontWeight.Normal,
            color = if (enabled) palette.primaryInk else palette.secondaryInk,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = AppleTypography.Body,
                fontWeight = FontWeight.Normal,
                color = if (enabled) palette.primaryInk else palette.secondaryInk,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) palette.onSoftTintContainer else palette.secondaryInk,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier
                    .background(
                        color = if (enabled) palette.softTintContainer else palette.recessedTrack,
                        shape = RoundedCornerShape(6.dp),
                    )
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
fun AppleNavigationRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    badge: String? = null,
    infoText: String? = null,
    icon: ImageVector? = null,
    iconPainter: Painter? = null,
    iconBackground: Color = Color.Transparent,
    enabled: Boolean = true,
    showChevron: Boolean = true,
    minHeight: Dp = AppleCardMetrics.RowMinHeight,
    verticalPadding: Dp = 9.dp,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    val stackValue = LocalDensity.current.fontScale >= 1.25f || LocalConfiguration.current.screenWidthDp < 340
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, role = Role.Button) {
                PodTideHaptics.tap(hapticView)
                onClick()
            }
            .heightIn(min = minHeight)
            .padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null || iconPainter != null) {
            AppleIconBadge(
                icon = icon,
                iconPainter = iconPainter,
                containerColor = iconBackground,
                enabled = enabled,
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            RowTitleWithBadge(title = title, badge = badge, enabled = enabled)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = AppleTypography.Caption,
                    color = palette.secondaryInk,
                    maxLines = if (LocalDensity.current.fontScale >= 1.25f) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (stackValue && !value.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = value,
                    style = AppleTypography.Caption.tabularNumbers(),
                    color = palette.secondaryInk,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!infoText.isNullOrBlank()) {
            Spacer(Modifier.width(4.dp))
            RowInfoButton(title = title, infoText = infoText)
        }
        if (!stackValue && !value.isNullOrBlank()) {
            Spacer(Modifier.width(6.dp))
            Text(
                modifier = Modifier.widthIn(max = 148.dp),
                text = value,
                style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                color = palette.secondaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (showChevron && enabled) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = palette.tertiaryInk,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
fun AppleSwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    badge: String? = null,
    infoText: String? = null,
    icon: ImageVector? = null,
    iconBackground: Color = Color.Transparent,
    enabled: Boolean = true,
    minHeight: Dp = AppleCardMetrics.RowMinHeight,
    verticalPadding: Dp = 9.dp,
) {
    val palette = AppleTokens.palette
    val hapticView = currentHapticView()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, enabled = enabled, role = Role.Switch) { next ->
                PodTideHaptics.toggle(hapticView, next)
                onCheckedChange(next)
            }
            .heightIn(min = minHeight)
            .padding(horizontal = 16.dp, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            AppleIconBadge(
                icon = icon,
                containerColor = iconBackground,
                enabled = enabled,
            )
            Spacer(Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            RowTitleWithBadge(title = title, badge = badge, enabled = enabled)
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = AppleTypography.Caption,
                    color = palette.secondaryInk,
                    maxLines = if (LocalDensity.current.fontScale >= 1.25f) 3 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!infoText.isNullOrBlank()) {
            Spacer(Modifier.width(4.dp))
            RowInfoButton(title = title, infoText = infoText)
        }
        Spacer(Modifier.width(8.dp))
        AppleSwitch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

@Composable
fun ApplePageHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val palette = AppleTokens.palette
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = AppleCardMetrics.PageInset, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = AppleTypography.PageTitle,
                color = palette.primaryInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = AppleTypography.Caption,
                    color = palette.secondaryInk,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}
