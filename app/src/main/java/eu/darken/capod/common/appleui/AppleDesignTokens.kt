package eu.darken.capod.common.appleui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle

/**
 * Calibrated Apple-inspired semantic design tokens for PodTide.
 * Derived from the PodTide Stitch taste-design specification:
 * - Light canvas: #F2F2F7, Pure Ceramic Card: #FFFFFF, Recessed Well: #E9E9EE
 * - Dark canvas:  #0E0E11 (refined off-black), Graphite Card: #1C1C1E, Elevated Pill: #2C2C2E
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
                    heroGlowTop = Color(0xFF262934),
                    heroGlowBottom = Color(0xFF1C1C1E),
                    navBarSurface = Color(0xFA222226),
                    navBarBorder = Color(0x2AFFFFFF),
                )
            } else {
                ApplePalette(
                    isDark = false,
                    canvas = Color(0xFFF2F2F7),
                    cardSurface = Color(0xFFFFFFFF),
                    elevatedSurface = Color(0xFFFFFFFF),
                    recessedTrack = Color(0xFFE9E9EE),
                    primaryInk = Color(0xFF111113),
                    secondaryInk = Color(0xFF6E6E73),
                    tertiaryInk = Color(0xFF8E8E93),
                    separator = Color(0x1F3C3C43),
                    accent = scheme.primary,
                    signalGreen = Color(0xFF34C759),
                    amber = Color(0xFFFF9500),
                    coral = Color(0xFFFF3B30),
                    indigo = Color(0xFF5856D6),
                    teal = Color(0xFF32ADE6),
                    purple = Color(0xFFAF52DE),
                    slateBadge = Color(0xFF8E8E93),
                    heroGlowTop = Color(0xFFF6F8FC),
                    heroGlowBottom = Color(0xFFFFFFFF),
                    navBarSurface = Color(0xFDFFFFFF),
                    navBarBorder = Color(0x18000000),
                )
            }
        }
}

/** Enforces tabular lining figures ("tnum") so live percentages and dB values never jitter. */
fun TextStyle.tabularNumbers(): TextStyle = copy(fontFeatureSettings = "tnum")
