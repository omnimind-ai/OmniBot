package com.rk.components.compose.preferences.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Extra design tokens from the OmnibotApp palette that do not map onto a
 * Material3 [androidx.compose.material3.ColorScheme] role.
 *
 * Values mirror ui/lib/theme/omni_theme_palette.dart and are provided by
 * the app theme (KarbonTheme). Defaults are the light palette.
 */
@Immutable
data class OmniPaletteExtras(
    val isDark: Boolean = false,
    val brandPrimary: Color = Color(0xFF2C7FEB),
    val overlayScrim: Color = Color(0x4D000000),
    /** Tertiary text color (section headers, chevrons, hints). */
    val textTertiary: Color = Color(0xFF8E8E93),
    /** Hairline between setting rows (borderSubtle at 75% light, 55% dark). */
    val rowDivider: Color = Color(0xBFEBEBEF),
)

val LocalOmniPaletteExtras = compositionLocalOf { OmniPaletteExtras() }
