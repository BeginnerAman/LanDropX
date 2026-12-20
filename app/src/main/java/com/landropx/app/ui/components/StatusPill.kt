package com.landropx.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.ui.theme.LanDropColors

@Composable
fun StatusPill(
    networkState: LocalNetworkState,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val visuals = when (networkState) {
        is LocalNetworkState.Ready -> StatusVisuals(
            dotColor = LanDropColors.AccentSuccess,
            label = stringResource(R.string.wifi_status_ready_short),
        )

        is LocalNetworkState.WifiOnNoNetwork -> StatusVisuals(
            dotColor = LanDropColors.AccentWarning,
            label = stringResource(R.string.wifi_status_no_network_short),
        )

        LocalNetworkState.Off -> StatusVisuals(
            dotColor = LanDropColors.AccentDanger,
            label = stringResource(R.string.wifi_status_off_short),
        )
    }

    val shape = RoundedCornerShape(999.dp)
    val border = BorderStroke(1.dp, LanDropColors.GlassBorder)

    val pillContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(visuals.dotColor, CircleShape),
            )
            Text(
                text = visuals.label,
                style = MaterialTheme.typography.labelMedium,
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
            color = LanDropColors.GlassSurface,
            border = border,
            content = pillContent,
        )
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = LanDropColors.GlassSurface,
            border = border,
            content = pillContent,
        )
    }
}

private data class StatusVisuals(
    val dotColor: Color,
    val label: String,
)
