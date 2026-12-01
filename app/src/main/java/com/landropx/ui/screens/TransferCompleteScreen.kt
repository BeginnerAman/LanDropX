package com.landropx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.landropx.engine.model.Formatters
import com.landropx.engine.model.TransferSummary
import com.landropx.platform.AdSlotProvider
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography
import com.landropx.ui.theme.TabularMetricStyle

@Composable
fun TransferCompleteScreen(
    summary: TransferSummary,
    adSlotProvider: AdSlotProvider,
    onSendMore: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (summary.wasPartial) LanColors.AccentWarning else LanColors.AccentSuccess
    val accentGlow = if (summary.wasPartial) LanColors.AccentWarningGlow else LanColors.AccentSuccessGlow

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(accentGlow),
            contentAlignment = Alignment.Center
        ) {
            LucideIcon(
                iconRes = if (summary.wasPartial) LucideIconRes.AlertTriangle else LucideIconRes.Check,
                contentDescription = null,
                tint = accent,
                size = 34.dp
            )
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (summary.wasPartial) "Transfer Stopped" else "Transfer Complete",
                style = LanTypography.headlineLarge
            )
            Text(
                text = "Peer: ${summary.peerName}",
                style = LanTypography.bodyMedium
            )
        }

        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 22.dp,
            contentPadding = PaddingValues(18.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SummaryRow(label = "Files", value = "${summary.totalFiles}")
                SummaryRow(label = "Total Size", value = Formatters.formatBytes(summary.totalBytes))
                SummaryRow(label = "Duration", value = Formatters.formatDuration(summary.elapsedSeconds))
                SummaryRow(
                    label = "Avg Speed",
                    value = Formatters.formatSpeed(summary.averageSpeedBytesPerSec)
                )
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                accentGlow = LanColors.AccentPrimaryGlow,
                borderColor = LanColors.AccentPrimary.copy(alpha = 0.4f),
                contentPadding = PaddingValues(vertical = 16.dp),
                onClick = onSendMore
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LucideIcon(
                        iconRes = LucideIconRes.Send,
                        contentDescription = null,
                        tint = LanColors.AccentPrimary,
                        size = 18.dp
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = "Send More",
                        style = LanTypography.titleMedium,
                        color = LanColors.AccentPrimary
                    )
                }
            }

            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(vertical = 16.dp),
                onClick = onDone
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Done",
                        style = LanTypography.titleMedium
                    )
                }
            }
        }

        // Single non-intrusive ad slot safely separated below primary actions (0.dp when disabled/offline)
        adSlotProvider.TransferCompleteAdSlot(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp)
        )
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = LanTypography.bodyMedium
        )
        Text(
            text = value,
            style = TabularMetricStyle
        )
    }
}
