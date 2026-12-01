package com.landropx.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.Formatters
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography
import com.landropx.ui.theme.TabularMetricStyle
import kotlin.math.roundToInt

/**
 * 100% focused transfer view. Zero ads are ever permitted on this screen.
 */
@Composable
fun ActiveTransferScreen(
    state: ActiveTransferState,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val percent = (state.progressFraction * 100f).roundToInt()
    val animatedProgress by animateFloatAsState(
        targetValue = state.progressFraction,
        animationSpec = tween(durationMillis = 140, easing = LinearEasing),
        label = "transfer_progress"
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Transferring",
                    style = LanTypography.labelSmall
                )
                Text(
                    text = state.peerName,
                    style = LanTypography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            StatusPill(
                label = state.modeLabel,
                iconRes = LucideIconRes.Wifi,
                accentColor = LanColors.AccentPrimary
            )
        }

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 24.dp,
            accentGlow = LanColors.AccentPrimaryGlow,
            borderColor = LanColors.AccentPrimary.copy(alpha = 0.28f),
            contentPadding = PaddingValues(22.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(LanColors.AccentPrimary.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        LucideIcon(
                            iconRes = LucideIconRes.forFileType(state.fileType),
                            contentDescription = state.fileType.name,
                            tint = LanColors.AccentPrimary,
                            size = 24.dp
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.fileName,
                            style = LanTypography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "File ${state.currentFileIndex} of ${state.totalFiles}",
                            style = LanTypography.labelSmall
                        )
                    }
                    Text(
                        text = "$percent%",
                        style = TabularMetricStyle,
                        color = LanColors.AccentPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(LanColors.GlassSurface)
                ) {
                    if (animatedProgress > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(animatedProgress.coerceIn(0.01f, 1f))
                                .clip(RoundedCornerShape(999.dp))
                                .background(LanColors.AccentPrimary)
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Transferred",
                            style = LanTypography.labelSmall,
                            maxLines = 1,
                            softWrap = false
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "${Formatters.formatBytes(state.bytesTransferred)} / ${Formatters.formatBytes(state.totalBytes)}",
                            style = TabularMetricStyle,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        MetricBlock(
                            label = "Speed",
                            value = Formatters.formatSpeed(state.speedBytesPerSec),
                            horizontalAlignment = Alignment.Start,
                            modifier = Modifier.weight(1f)
                        )
                        MetricBlock(
                            label = "Remaining",
                            value = Formatters.formatDuration(state.remainingSeconds),
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 18.dp,
            accentGlow = LanColors.AccentDangerGlow,
            borderColor = LanColors.AccentDanger.copy(alpha = 0.35f),
            contentPadding = PaddingValues(vertical = 15.dp),
            onClick = onCancel
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LucideIcon(
                    iconRes = LucideIconRes.Close,
                    contentDescription = "Cancel transfer",
                    tint = LanColors.AccentDanger,
                    size = 18.dp
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "Cancel Transfer",
                    style = LanTypography.titleMedium,
                    color = LanColors.AccentDanger
                )
            }
        }
    }
}

@Composable
private fun MetricBlock(
    label: String,
    value: String,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = LanTypography.labelSmall,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = TabularMetricStyle,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}
