package com.landropx.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.landropx.ui.theme.LanColors

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    accentGlow: Color? = null,
    borderColor: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val fillBrush = if (accentGlow != null) {
        Brush.verticalGradient(
            colors = listOf(accentGlow, LanColors.GlassSurfaceRest)
        )
    } else {
        Brush.verticalGradient(
            colors = listOf(LanColors.GlassSurface, LanColors.GlassSurfaceSubtle)
        )
    }

    val strokeBrush = if (borderColor != null) {
        Brush.linearGradient(colors = listOf(borderColor, borderColor.copy(alpha = 0.25f)))
    } else {
        Brush.linearGradient(colors = listOf(LanColors.GlassBorderTop, LanColors.GlassBorderBottom))
    }

    val baseModifier = modifier
        .clip(shape)
        .background(brush = fillBrush, shape = shape)
        .border(width = 1.dp, brush = strokeBrush, shape = shape)
        .let { mod ->
            when {
                onClick != null && onLongClick != null ->
                    mod.combinedClickable(onClick = onClick, onLongClick = onLongClick)
                onClick != null -> mod.clickable(onClick = onClick)
                else -> mod
            }
        }
        .padding(contentPadding)

    Box(modifier = baseModifier, content = content)
}
