package eu.darken.capod.common.appleui

import android.provider.Settings
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Calibrated Apple-inspired semantic design tokens for PodTide.
 * Derived from the PodTide Stitch taste-design specification and floating-card hierarchy:
 * - Light canvas: #F2F2F7, Pure Ceramic Card: #FFFFFF with soft outer shadow (32dp outer / 8dp inset / 24dp inner)
 * - Dark canvas:  #0E0E11 (refined off-black), Graphite Card: #1C1C1E, Elevated Pill: #2C2C2E (0dp shadow, luminance stepping)
 */
@Immutable
data class ApplePalette(
    val isDark: Boolean,
    val canvas: Color,
    val cardSurface: Color,
    val elevatedSurface: Color,
    val recessedTrack: Color,
    val primaryInk: Color,
    val secondaryInk: Color,
    val tertiaryInk: Color,
    val separator: Color,
    val accent: Color,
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
 * Centralized floating-card geometry, elevation, and typography tokens so primary cards
 * share consistent concentric radii and soft light-mode elevation without mutating global styles.
 */
object AppleCardMetrics {
    val OuterCorner: Dp = 32.dp
    val InnerPadding: Dp = 8.dp
    val InnerCorner: Dp = 24.dp
    val SmallCorner: Dp = 16.dp

    val OuterShape: Shape = RoundedCornerShape(OuterCorner)
    val InnerShape: Shape = RoundedCornerShape(InnerCorner)
    val SmallShape: Shape = RoundedCornerShape(SmallCorner)

    val LightShadowElevation: Dp = 20.dp
    val DarkShadowElevation: Dp = 0.dp
    val LightAmbientShadow: Color = Color(0x40000000)
    val LightSpotShadow: Color = Color(0x4D000000)

    val ExpandedModeControlMinHeight: Dp = 72.dp
}

/**
 * Shared typography scale using system CJK/Latin fonts and tabular figures for battery readouts.
 */
object AppleTypography {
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
        fontSize = 28.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.6).sp,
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
 * stepping instead of muddy shadows or nested borders.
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
            return if (isDark) {
                ApplePalette(
                    isDark = true,
                    canvas = Color(0xFF0E0E11),
                    cardSurface = Color(0xFF1C1C1E),
                    elevatedSurface = Color(0xFF2C2C2E),
                    recessedTrack = Color(0xFF262629),
                    primaryInk = Color(0xFFF5F5F7),
                    secondaryInk = Color(0xFF98989D),
                    tertiaryInk = Color(0xFF636366),
                    separator = Color(0x26FFFFFF),
                    accent = scheme.primary,
                    signalGreen = Color(0xFF30D158),
                    amber = Color(0xFFFF9F0A),
                    coral = Color(0xFFFF453A),
                    indigo = Color(0xFF5E5CE6),
                    teal = Color(0xFF40C8E0),
                    purple = Color(0xFFBF5AF2),
                    slateBadge = Color(0xFF636366),
                    heroGlowTop = Color(0xFF22242C),
                    heroGlowBottom = Color(0xFF1C1C1E),
                    navBarSurface = Color(0xFA222226),
                    navBarBorder = Color(0x2AFFFFFF),
                )
            } else {
                ApplePalette(
                    isDark = false,
                    canvas = Color(0xFFF0F0F5),
                    cardSurface = Color(0xFFFFFFFF),
                    elevatedSurface = Color(0xFFFFFFFF),
                    recessedTrack = Color(0xFFEBEBF0),
                    primaryInk = Color(0xFF111113),
                    secondaryInk = Color(0xFF6E6E73),
                    tertiaryInk = Color(0xFF8E8E93),
                    separator = Color(0x1A3C3C43),
                    accent = scheme.primary,
                    signalGreen = Color(0xFF34C759),
                    amber = Color(0xFFFF9500),
                    coral = Color(0xFFFF3B30),
                    indigo = Color(0xFF5856D6),
                    teal = Color(0xFF32ADE6),
                    purple = Color(0xFFAF52DE),
                    slateBadge = Color(0xFF8E8E93),
                    heroGlowTop = Color(0xFFFFFFFF),
                    heroGlowBottom = Color(0xFFFFFFFF),
                    navBarSurface = Color(0xFDFFFFFF),
                    navBarBorder = Color(0x18000000),
                )
            }
        }
}

/** Enforces tabular lining figures ("tnum") so live percentages and dB values never jitter. */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
