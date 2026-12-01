package com.landropx.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

@Composable
fun StatusPill(
    networkState: LocalNetworkState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val (iconRes, tint, bgColor, label) = when (networkState) {
        is LocalNetworkState.Ready -> StatusVisuals(
            iconRes = R.drawable.ic_lucide_wifi,
            tint = LanDropColors.AccentSuccess,
            bgColor = LanDropColors.AccentSuccessSubtle,
            label = stringResource(R.string.wifi_status_ready_format, networkState.ipv4),
        )

        is LocalNetworkState.WifiOnNoNetwork -> StatusVisuals(
            iconRes = R.drawable.ic_lucide_wifi,
            tint = LanDropColors.AccentWarning,
            bgColor = LanDropColors.AccentWarningSubtle,
            label = stringResource(R.string.wifi_status_on_no_network),
        )

        LocalNetworkState.Off -> StatusVisuals(
            iconRes = R.drawable.ic_lucide_wifi_off,
            tint = LanDropColors.AccentDanger,
            bgColor = LanDropColors.AccentDangerSubtle,
            label = stringResource(R.string.wifi_status_off),
        )
    }

    val shape = RoundedCornerShape(999.dp)
    val border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))

    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                color = LanDropColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = bgColor,
            border = border,
            content = pillContent,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = bgColor,
            border = border,
            content = pillContent,
        )
    }
}

private data class StatusVisuals(
    val iconRes: Int,
    val tint: androidx.compose.ui.graphics.Color,
    val bgColor: androidx.compose.ui.graphics.Color,
    val label: String,
)
