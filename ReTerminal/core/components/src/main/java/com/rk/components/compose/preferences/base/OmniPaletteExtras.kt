package com.rk.components.compose.preferences.base

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Extra design tokens from the OmnibotApp palette that do not map onto a
 * Material3 [androidx.compose.material3.ColorScheme] role.
 *
 * Values mirror ui/lib/theme/omni_theme_palette.dart and are provided by
 * the app theme (KarbonTheme). Defaults are the light palette; each token
 * names its dark value.
 */
@Immutable
data class OmniPaletteExtras(
    val isDark: Boolean = false,
    val brandPrimary: Color = Color(0xFF2C7FEB),
    val overlayScrim: Color = Color(0x4D000000),
    /** Tertiary text color (section headers, chevrons, hints). Dark: 0xFF8E8E8E. */
    val textTertiary: Color = Color(0xFF8E8E93),
    /** Hairline between setting rows (borderSubtle at 75% light, 55% dark). Dark: 0x8C383838. */
    val rowDivider: Color = Color(0xBFEBEBEF),
    /** Grouped surfaces a step below the page. Dark: 0xFF292929. */
    val surfaceSecondary: Color = Color(0xFFF5F5F7),
    /** Menus and sheets, lifted above the page. Dark: 0xFF333333. */
    val surfaceElevated: Color = Color(0xFFEFEFF2),
    /** The stronger of the two hairlines: a sheet's drag handle, the edge of a field in focus. Dark: 0xFF4A4A4A. */
    val borderStrong: Color = Color(0xFFD6D6DC),
)

val LocalOmniPaletteExtras = compositionLocalOf { OmniPaletteExtras() }
