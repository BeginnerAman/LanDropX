package com.landropx.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography

@Composable
fun StatusPill(
    label: String,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    accentColor: Color = LanColors.AccentPrimary,
    backgroundColor: Color = LanColors.GlassSurfaceRest,
    borderColor: Color = LanColors.GlassBorder,
    onClick: (() -> Unit)? = null
) {
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor, shape)
            .border(1.dp, borderColor, shape)
            .let { mod -> if (onClick != null) mod.clickable(onClick = onClick) else mod }
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        LucideIcon(
            iconRes = iconRes,
            contentDescription = null,
            tint = accentColor,
            size = 14.dp
        )
        Text(
            text = label,
            style = LanTypography.labelMedium,
            color = LanColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
