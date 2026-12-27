package eu.darken.capod.common.appleui

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import eu.darken.capod.common.theming.CapodColorsBlue

/**
 * Calibrated Ocean Slate (深海雾蓝) semantic design tokens for PodTide v4.
 * - Default Light: Cool mist-blue gradient backdrop (#D2DFED -> #E5ECF3 -> #ECF1F6),
 *   cool ceramic cards (#F8FAFC) with delicate specular top edge & soft slate shadow,
 *   deep slate-blue accent (#3E6588) & solid selected fill (#365A7A + pure white ink).
 * - Default Dark: Deep ocean ink backdrop (#122132 -> #0D1622 -> #0A121C) with layered
 *   deep slate cards (#162231), steel hairline borders, and crisp luminous slate accents.
 * - Custom user themes (Sunset / Mint / Material You / High Contrast) derive accents
 *   dynamically from MaterialTheme.colorScheme without hardcoding.
 */
@Immutable
data class ApplePalette(
    val isDark: Boolean,
    val canvas: Color,
    val canvasBottom: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val recessedTrack: Color,
    val cardBorder: Color,
    val cardHighlightTop: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val tertiaryInk: Color,
    val separator: Color,
    val accent: Color,
    val onAccent: Color,
    val accentInk: Color,
    val selectedContainer: Color,
    val onSelectedContainer: Color,
    val softTintContainer: Color,
    val onSoftTintContainer: Color,
    val signalGreen: Color,
    val amber: Color,
    val coral: Color,
    val indigo: Color,
    val teal: Color,
    val purple: Color,
    val slateBadge: Color,
    val heroGlowTop: Color,
    val heroGlowBottom: Color,
    val navBarSurface: Color,
    val navBarBorder: Color,
)

/**
 * Centralized hardware-grade geometry, elevation, and typography metrics.
 * Avoids overly rounded pill bloat: 22dp outer cards, 16dp recessed inner tracks, 12dp controls.
 */
object AppleCardMetrics {
    val PageInset: Dp = 16.dp
    val RowMinHeight: Dp = 52.dp
    val OuterCorner: Dp = 22.dp
    val InnerPadding: Dp = 5.dp
    val InnerCorner: Dp = 16.dp
    val SmallCorner: Dp = 12.dp
    val NavBarCorner: Dp = 24.dp

    val OuterShape: Shape = RoundedCornerShape(OuterCorner)
    val InnerShape: Shape = RoundedCornerShape(InnerCorner)
    val SmallShape: Shape = RoundedCornerShape(SmallCorner)
    val NavBarShape: Shape = RoundedCornerShape(NavBarCorner)

    val SheetShape: Shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)

    val LightShadowElevation: Dp = 8.dp
    val SecondaryShadowElevation: Dp = 3.dp
    val DarkShadowElevation: Dp = 0.dp
    val LightAmbientShadow: Color = Color(0x181B2838)
    val LightSpotShadow: Color = Color(0x221B2838)

    val ExpandedModeControlMinHeight: Dp = 56.dp
}

/**
 * Shared typography scale using system CJK/Latin fonts and tabular figures for battery readouts.
 */
object AppleTypography {
    val PageTitle = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.35).sp,
    )
    val Caption = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
    val Title: TextStyle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    )
    val Body: TextStyle = TextStyle(
        fontSize = 16.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Normal,
    )
    val BatteryNumber: TextStyle = TextStyle(
        fontSize = 24.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.5).sp,
        fontFeatureSettings = "tnum",
    )
    val ModeLabel: TextStyle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Medium,
    )
}

/**
 * Applies soft floating elevation ONLY on light themes; dark themes rely on adjacent luminance
 * stepping and crisp steel hairlines instead of muddy shadows.
 */
fun Modifier.appleFloatingShadow(
    isDark: Boolean,
    shape: Shape = AppleCardMetrics.OuterShape,
    elevation: Dp = AppleCardMetrics.LightShadowElevation,
): Modifier = if (isDark || elevation <= 0.dp) {
    this
} else {
    shadow(
        elevation = elevation,
        shape = shape,
        clip = false,
        ambientColor = AppleCardMetrics.LightAmbientShadow,
        spotColor = AppleCardMetrics.LightSpotShadow,
    )
}

/**
 * Hardware-grade card chrome: subtle ambient shadow + cool ceramic surface + delicate top-lit
 * specular hairline on light mode, layered deep ocean surface + cool steel rim on dark mode.
 */
fun Modifier.appleCardChrome(
    palette: ApplePalette,
    shape: Shape = AppleCardMetrics.OuterShape,
    elevation: Dp = AppleCardMetrics.SecondaryShadowElevation,
    isHero: Boolean = false,
): Modifier {
    val resolvedElevation = if (isHero) AppleCardMetrics.LightShadowElevation else elevation
    val borderBrush = Brush.verticalGradient(
        0f to palette.cardHighlightTop,
        0.35f to palette.cardBorder,
        1f to palette.cardBorder,
    )
    return this
        .appleFloatingShadow(palette.isDark, shape = shape, elevation = resolvedElevation)
        .background(palette.cardSurface, shape)
        .border(
            width = if (isHero) 1.dp else 0.75.dp,
            brush = borderBrush,
            shape = shape,
        )
}

/** Unified Ocean Slate vertical mist gradient backdrop shared across Home, Controls, and Settings. */
fun Modifier.oceanSlateBackdrop(palette: ApplePalette): Modifier = background(
    Brush.verticalGradient(
        0f to palette.heroGlowTop,
        0.38f to palette.heroGlowBottom,
        1f to palette.canvasBottom,
    )
)

/** Respects Android's system "Remove animations" / animator duration scale setting. */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) == 0f
        }.getOrDefault(false)
    }
}

object AppleTokens {
    val palette: ApplePalette
        @Composable
        @ReadOnlyComposable
        get() {
            val scheme = MaterialTheme.colorScheme
            val isDark = scheme.background.luminance() < 0.5f
            val isDefaultLight = !isDark && scheme.primary == CapodColorsBlue.primaryLight
            val isDefaultDark = isDark && scheme.primary == CapodColorsBlue.primaryDark

            val accent = when {
                isDefaultLight -> Color(0xFF3E6588)
                isDefaultDark -> Color(0xFF5A89B4)
                else -> scheme.primary
            }
            val onAccent = when {
                isDefaultLight -> Color.White
                isDefaultDark -> Color.White
                else -> scheme.onPrimary
            }
            val accentInk = when {
                isDefaultLight -> Color(0xFF2C5070)
                isDefaultDark -> Color(0xFF8CB8E0)
                !isDark && scheme.primary.luminance() > 0.35f -> scheme.onPrimaryContainer
                else -> scheme.primary
            }
            val selectedContainer = when {
                isDefaultLight -> Color(0xFF365A7A)
                isDefaultDark -> Color(0xFF3D668B)
                else -> scheme.primary
            }
            val onSelectedContainer = when {
                isDefaultLight -> Color.White
                isDefaultDark -> Color.White
                else -> scheme.onPrimary
            }
            val softTintContainer = when {
                isDefaultLight -> Color(0xFFE0EAF4)
                isDefaultDark -> Color(0xFF1E3247)
                else -> scheme.primaryContainer
            }
            val onSoftTintContainer = when {
                isDefaultLight -> Color(0xFF224260)
                isDefaultDark -> Color(0xFFCEE1F4)
                else -> scheme.onPrimaryContainer
            }
            return if (isDark) {
                ApplePalette(
                    isDark = true,
                    canvas = Color(0xFF0D1622),
                    canvasBottom = Color(0xFF0A121C),
                    cardSurface = Color(0xFF162231),
                    elevatedSurface = Color(0xFF1E2E42),
                    recessedTrack = Color(0xFF101A26),
                    cardBorder = Color(0x2689B0D6),
                    cardHighlightTop = Color(0x36A6C8EB),
                    primaryInk = Color(0xFFEDF3F8),
                    secondaryInk = Color(0xFF93A8BE),
                    tertiaryInk = Color(0xFF647B92),
                    separator = Color(0x2095B3D1),
                    accent = accent,
                    onAccent = onAccent,
                    accentInk = accentInk,
                    selectedContainer = selectedContainer,
                    onSelectedContainer = onSelectedContainer,
                    softTintContainer = softTintContainer,
                    onSoftTintContainer = onSoftTintContainer,
                    signalGreen = Color(0xFF4FBF8A),
                    amber = Color(0xFFE5A147),
                    coral = Color(0xFFE5686E),
                    indigo = Color(0xFF869AD1),
                    teal = Color(0xFF5EB4C4),
                    purple = Color(0xFFA095D6),
                    slateBadge = Color(0xFF7B90A6),
                    heroGlowTop = Color(0xFF132234),
                    heroGlowBottom = Color(0xFF0D1622),
                    navBarSurface = Color(0xF5152130),
                    navBarBorder = Color(0x2A89B0D6),
                )
            } else {
                ApplePalette(
                    isDark = false,
                    canvas = Color(0xFFE5ECF3),
                    canvasBottom = Color(0xFFEDF1F6),
                    cardSurface = Color(0xFFF8FAFC),
                    elevatedSurface = Color(0xFFFFFFFF),
                    recessedTrack = Color(0xFFE3ECF4),
                    cardBorder = Color(0x1E1B2838),
                    cardHighlightTop = Color(0xE6FFFFFF),
                    primaryInk = Color(0xFF1B2838),
                    secondaryInk = Color(0xFF516478),
                    tertiaryInk = Color(0xFF7B8EA2),
                    separator = Color(0x1A1B2838),
                    accent = accent,
                    onAccent = onAccent,
                    accentInk = accentInk,
                    selectedContainer = selectedContainer,
                    onSelectedContainer = onSelectedContainer,
                    softTintContainer = softTintContainer,
                    onSoftTintContainer = onSoftTintContainer,
                    signalGreen = Color(0xFF2D8C61),
                    amber = Color(0xFFC27418),
                    coral = Color(0xFFC4424A),
                    indigo = Color(0xFF4A6294),
                    teal = Color(0xFF2E7788),
                    purple = Color(0xFF635B96),
                    slateBadge = Color(0xFF5B6E82),
                    heroGlowTop = Color(0xFFD2DFED),
                    heroGlowBottom = Color(0xFFE5ECF3),
                    navBarSurface = Color(0xF6F8FAFC),
                    navBarBorder = Color(0x221B2838),
                )
            }
        }
}

/** Enforces tabular lining figures ("tnum") so live percentages and dB values never jitter. */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
