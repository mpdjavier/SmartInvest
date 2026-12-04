package com.smartinvest.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Runtime-swappable palette.
 *
 * The app was originally hard-wired to the dark BondTerminal look, so screens read
 * the accent constants directly (`Emerald`, `Amber`, `Background`, ...). Instead of
 * touching every call site, those constants are now getters backed by a Compose
 * snapshot state: [SmartInvestTheme] swaps the active palette when the user picks
 * light/dark or the Material 3 style and the whole UI follows automatically.
 */
internal data class SmartPalette(
    val background: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val surfaceElevated: Color,
    val outline: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val emerald: Color,
    val emeraldSoft: Color,
    val emeraldDim: Color,
    val sky: Color,
    val amber: Color,
    val rose: Color,
    val violet: Color,
    val orange: Color,
)

/** Dark terminal palette: neon green/amber over near-black panels. */
internal val TerminalDarkPalette = SmartPalette(
    background = Color(0xFF030A07),
    surface = Color(0xFF0D1318),
    surfaceVariant = Color(0xFF111820),
    surfaceElevated = Color(0xFF17202A),
    outline = Color(0xFF26313A),
    hairline = Color(0x24A4B6CC),
    textPrimary = Color(0xFFE6EBF2),
    textSecondary = Color(0xFF8C97A8),
    textMuted = Color(0xFF7D8797),
    emerald = Color(0xFF00FF6A),
    emeraldSoft = Color(0xFF22C55E),
    emeraldDim = Color(0xFF00CC55),
    sky = Color(0xFF5599FF),
    amber = Color(0xFFFFB000),
    rose = Color(0xFFFF5C5C),
    violet = Color(0xFFA78BFA),
    orange = Color(0xFFFF8A3D),
)

/** Light terminal palette: the same hierarchy with ink on paper. */
internal val TerminalLightPalette = SmartPalette(
    background = Color(0xFFF4F7F2),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEDF2EA),
    surfaceElevated = Color(0xFFE2EADF),
    outline = Color(0xFFC4D0C2),
    hairline = Color(0x1F1F2E1A),
    textPrimary = Color(0xFF10221A),
    textSecondary = Color(0xFF4A5A52),
    textMuted = Color(0xFF6A7A72),
    emerald = Color(0xFF0B8A3C),
    emeraldSoft = Color(0xFF16A34A),
    emeraldDim = Color(0xFF0A7A34),
    sky = Color(0xFF2563EB),
    amber = Color(0xFFB45309),
    rose = Color(0xFFDC2626),
    violet = Color(0xFF7C3AED),
    orange = Color(0xFFEA580C),
)

/** Dark Material 3 palette: cooler neutrals and softened accents. */
internal val Material3DarkPalette = SmartPalette(
    background = Color(0xFF101418),
    surface = Color(0xFF1A1F24),
    surfaceVariant = Color(0xFF232A31),
    surfaceElevated = Color(0xFF2A323A),
    outline = Color(0xFF46525C),
    hairline = Color(0x33A4B6CC),
    textPrimary = Color(0xFFE2E8F0),
    textSecondary = Color(0xFFA8B3BF),
    textMuted = Color(0xFF8895A3),
    emerald = Color(0xFF6EE7A0),
    emeraldSoft = Color(0xFF34D399),
    emeraldDim = Color(0xFF10B981),
    sky = Color(0xFF60A5FA),
    amber = Color(0xFFFBBF24),
    rose = Color(0xFFF87171),
    violet = Color(0xFFC4B5FD),
    orange = Color(0xFFFB923C),
)

/** Light Material 3 palette: standard light surfaces with accessible accents. */
internal val Material3LightPalette = SmartPalette(
    background = Color(0xFFF7F9FB),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFEEF2F6),
    surfaceElevated = Color(0xFFE3EAF1),
    outline = Color(0xFFC3CDD8),
    hairline = Color(0x1F334155),
    textPrimary = Color(0xFF101A22),
    textSecondary = Color(0xFF46535F),
    textMuted = Color(0xFF64717D),
    emerald = Color(0xFF15803D),
    emeraldSoft = Color(0xFF16A34A),
    emeraldDim = Color(0xFF166534),
    sky = Color(0xFF2563EB),
    amber = Color(0xFFB45309),
    rose = Color(0xFFDC2626),
    violet = Color(0xFF6D28D9),
    orange = Color(0xFFEA580C),
)

private var activePalette by mutableStateOf(TerminalDarkPalette)

/** Called by the theme whenever the mode or style changes. */
internal fun applyPalette(palette: SmartPalette) {
    if (activePalette !== palette) activePalette = palette
}

// Surfaces
val Background: Color get() = activePalette.background
val Surface: Color get() = activePalette.surface
val SurfaceVariant: Color get() = activePalette.surfaceVariant
val SurfaceElevated: Color get() = activePalette.surfaceElevated
val Outline: Color get() = activePalette.outline
val Hairline: Color get() = activePalette.hairline

// Text
val TextPrimary: Color get() = activePalette.textPrimary
val TextSecondary: Color get() = activePalette.textSecondary
val TextMuted: Color get() = activePalette.textMuted

// Accents
val Emerald: Color get() = activePalette.emerald
val EmeraldSoft: Color get() = activePalette.emeraldSoft
val EmeraldDim: Color get() = activePalette.emeraldDim
val Sky: Color get() = activePalette.sky
val Amber: Color get() = activePalette.amber
val Rose: Color get() = activePalette.rose
val Violet: Color get() = activePalette.violet
val Orange: Color get() = activePalette.orange
