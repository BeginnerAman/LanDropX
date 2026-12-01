package com.landropx.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import com.landropx.app.ui.theme.LanDropColors

/**
 * GPU-lightweight dark liquid glass canvas using static radial gradients.
 * Zero live Modifier.blur() calls.
 */
@Composable
fun LiquidGlassBackground(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(LanDropColors.CanvasBg)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            LanDropColors.AccentPrimary.copy(alpha = 0.14f),
                            LanDropColors.CanvasBg.copy(alpha = 0f),
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.08f),
                        radius = size.maxDimension * 0.58f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            LanDropColors.AccentSuccess.copy(alpha = 0.09f),
                            LanDropColors.CanvasBg.copy(alpha = 0f),
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.86f),
                        radius = size.maxDimension * 0.55f,
                    ),
                )
            },
        content = content,
    )
}
