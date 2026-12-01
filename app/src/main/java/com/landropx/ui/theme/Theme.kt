package com.landropx.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val LanDarkColorScheme = darkColorScheme(
    primary = LanColors.AccentPrimary,
    onPrimary = LanColors.BgCanvas,
    secondary = LanColors.AccentSuccess,
    onSecondary = LanColors.BgCanvas,
    background = LanColors.BgCanvas,
    onBackground = LanColors.TextPrimary,
    surface = LanColors.BgElevated,
    onSurface = LanColors.TextPrimary,
    surfaceVariant = LanColors.GlassSurface,
    onSurfaceVariant = LanColors.TextSecondary,
    error = LanColors.AccentDanger,
    onError = LanColors.BgCanvas,
    outline = LanColors.GlassBorder
)

@Composable
fun LanDropXTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LanDarkColorScheme,
        typography = LanTypography,
        content = content
    )
}
