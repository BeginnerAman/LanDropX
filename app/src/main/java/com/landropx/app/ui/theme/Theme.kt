package com.landropx.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DarkScheme = darkColorScheme(
    primary = LanDropColors.AccentPrimary,
    onPrimary = LanDropColors.CanvasBg,
    secondary = LanDropColors.AccentSuccess,
    onSecondary = LanDropColors.CanvasBg,
    error = LanDropColors.AccentDanger,
    onError = LanDropColors.CanvasBg,
    background = LanDropColors.CanvasBg,
    onBackground = LanDropColors.TextPrimary,
    surface = LanDropColors.GlassSurface,
    onSurface = LanDropColors.TextPrimary,
    surfaceVariant = LanDropColors.GlassElevated,
    onSurfaceVariant = LanDropColors.TextSecondary,
    outline = LanDropColors.GlassBorder,
)

@Composable
fun LanDropXTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = LanDropTypography,
        content = content,
    )
}
