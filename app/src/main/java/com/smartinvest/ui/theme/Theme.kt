package com.smartinvest.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.smartinvest.domain.model.ThemeMode
import com.smartinvest.domain.model.ThemeStyle

/** Compact, nearly square corners match the terminal card language. */
private val TerminalShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

/** Standard Material 3 corner scale. */
private val Material3Shapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private fun SmartPalette.toColorScheme(dark: Boolean) = if (dark) {
    darkColorScheme(
        primary = emerald,
        onPrimary = Color(0xFF04150B),
        primaryContainer = emerald.copy(alpha = 0.18f).compositeOver(surface),
        onPrimaryContainer = emeraldSoft,
        inversePrimary = emeraldDim,
        secondary = emeraldSoft,
        onSecondary = Color(0xFF04150B),
        secondaryContainer = emeraldSoft.copy(alpha = 0.16f).compositeOver(surface),
        onSecondaryContainer = emeraldSoft,
        tertiary = amber,
        onTertiary = Color(0xFF1A1200),
        tertiaryContainer = amber.copy(alpha = 0.16f).compositeOver(surface),
        onTertiaryContainer = Color(0xFFFFE0A3),
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = textSecondary,
        surfaceTint = emerald,
        surfaceContainerLowest = background,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceVariant,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceElevated,
        outline = outline,
        outlineVariant = hairline,
        error = rose,
        onError = Color(0xFF200304),
        errorContainer = rose.copy(alpha = 0.18f).compositeOver(surface),
        onErrorContainer = Color(0xFFFFD9D9),
        scrim = Color(0xFF000000),
        inverseSurface = textPrimary,
        inverseOnSurface = background,
    )
} else {
    lightColorScheme(
        primary = emerald,
        onPrimary = Color.White,
        primaryContainer = emerald.copy(alpha = 0.12f).compositeOver(surface),
        onPrimaryContainer = emeraldDim,
        inversePrimary = emeraldSoft,
        secondary = emeraldSoft,
        onSecondary = Color.White,
        secondaryContainer = emeraldSoft.copy(alpha = 0.14f).compositeOver(surface),
        onSecondaryContainer = emeraldDim,
        tertiary = amber,
        onTertiary = Color.White,
        tertiaryContainer = amber.copy(alpha = 0.14f).compositeOver(surface),
        onTertiaryContainer = amber,
        background = background,
        onBackground = textPrimary,
        surface = surface,
        onSurface = textPrimary,
        surfaceVariant = surfaceVariant,
        onSurfaceVariant = textSecondary,
        surfaceTint = emerald,
        surfaceContainerLowest = surface,
        surfaceContainerLow = surface,
        surfaceContainer = surfaceVariant,
        surfaceContainerHigh = surfaceElevated,
        surfaceContainerHighest = surfaceElevated,
        outline = outline,
        outlineVariant = hairline,
        error = rose,
        onError = Color.White,
        errorContainer = rose.copy(alpha = 0.14f).compositeOver(surface),
        onErrorContainer = rose,
        scrim = Color(0xFF000000),
        inverseSurface = textPrimary,
        inverseOnSurface = surface,
    )
}

/**
 * App theme.
 *
 * - [ThemeMode] chooses light, dark or follow-system.
 * - [ThemeStyle] picks the compact terminal language or a standard Material 3 look
 *   (rounded shapes, stock typography and dynamic color on Android 12+).
 */
@Composable
fun SmartInvestTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    themeStyle: ThemeStyle = ThemeStyle.TERMINAL,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val palette = when (themeStyle) {
        ThemeStyle.TERMINAL -> if (darkTheme) TerminalDarkPalette else TerminalLightPalette
        ThemeStyle.MATERIAL3 -> if (darkTheme) Material3DarkPalette else Material3LightPalette
    }
    // Keep the direct accent getters in sync with the selected mode/style.
    SideEffect { applyPalette(palette) }

    val context = LocalContext.current
    val supportsDynamicColor = themeStyle == ThemeStyle.MATERIAL3 &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val colorScheme = if (supportsDynamicColor) {
        if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        palette.toColorScheme(darkTheme)
    }

    val shapes = if (themeStyle == ThemeStyle.TERMINAL) TerminalShapes else Material3Shapes
    val typography = if (themeStyle == ThemeStyle.TERMINAL) SmartTypography else Typography()

    MaterialTheme(
        colorScheme = colorScheme,
        typography = typography,
        shapes = shapes,
        content = content,
    )
}
