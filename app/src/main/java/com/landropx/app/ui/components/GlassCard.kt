package com.landropx.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.landropx.app.ui.theme.LanDropColors

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    elevated: Boolean = false,
    cornerRadius: Dp = 20.dp,
    borderColor: Color = if (elevated) LanDropColors.GlassElevatedBorder else LanDropColors.GlassBorder,
    containerColor: Color = if (elevated) LanDropColors.GlassElevated else LanDropColors.GlassSurface,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val border = remember(borderColor) { BorderStroke(1.dp, borderColor) }
    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = border,
            content = content,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = containerColor,
            border = border,
            content = content,
        )
    }
}
