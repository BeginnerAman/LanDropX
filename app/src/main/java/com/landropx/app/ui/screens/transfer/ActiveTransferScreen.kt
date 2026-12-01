package com.landropx.app.ui.screens.transfer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.QueueItemStatus
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.core.transfer.TransferPathMode
import com.landropx.app.core.transfer.TransferQueueItemState
import com.landropx.app.core.transfer.TransferSessionState
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.screens.picker.categoryIconRes
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle
import java.util.Locale

@Composable
fun ActiveTransferScreen(
    state: TransferSessionState.Transferring,
    onCancelClick: () -> Unit,
) {
    val fileProgress = if (state.currentFileTotalBytes > 0L) {
        (state.currentFileBytesTransferred.toFloat() / state.currentFileTotalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        1f
    }
    val percentText = String.format(Locale.US, "%d%%", (fileProgress * 100f).toInt())

    LiquidGlassBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 1. Session Header Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val headerText = if (state.role == TransferRole.SENDER) {
                        stringResource(R.string.transfer_sending_to, state.peerName)
                    } else {
                        stringResource(R.string.transfer_receiving_from, state.peerName)
                    }
                    Text(
                        text = headerText,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    )
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = LanDropColors.AccentPrimarySubtle,
                        border = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.transfer_batch_count,
                                state.currentIndex,
                                state.totalFiles,
                            ),
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                            color = LanDropColors.AccentPrimary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                // 2. Current File & Progress Card (Strict non-overlapping single-line metric rows)
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    elevated = true,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Row A: Category Icon + Filename + Percent
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                painter = painterResource(categoryIconRes(state.currentFileCategory)),
                                contentDescription = null,
                                tint = LanDropColors.AccentPrimary,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = state.currentFileName,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = percentText,
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                                color = LanDropColors.AccentPrimary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }

                        // Row B: Smooth Progress Bar
                        LinearProgressIndicator(
                            progress = { fileProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = LanDropColors.AccentPrimary,
                            trackColor = LanDropColors.CanvasBg,
                            strokeCap = StrokeCap.Round,
                        )

                        // Row C: Dedicated Transferred Size row
                        Text(
                            text = "${TransferFormatters.formatBytes(state.totalBytesTransferred)} / ${TransferFormatters.formatBytes(state.totalBatchBytes)}",
                            style = MaterialTheme.typography.bodyMedium.merge(TabularNumeralStyle),
                            color = LanDropColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )

                        // Row D: Dedicated Speed + Remaining Time row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = TransferFormatters.formatSpeed(state.speedBytesPerSec),
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                                color = LanDropColors.AccentSuccess,
                                maxLines = 1,
                                softWrap = false,
                            )
                            Text(
                                text = TransferFormatters.formatEta(state.etaSeconds),
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                                color = LanDropColors.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }

                // 3. Queue Preview Card
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.transfer_queue_title),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                softWrap = false,
                            )
                            state.activeTransferMode?.let { mode ->
                                Text(
                                    text = stringResource(
                                        if (mode == TransferPathMode.ZERO_COPY_CHANNEL) {
                                            R.string.transfer_mode_zero_copy
                                        } else {
                                            R.string.transfer_mode_buffered
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LanDropColors.AccentPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 4.dp),
                        ) {
                            items(state.queueItems, key = { it.fileId }) { item ->
                                QueueRowItem(item = item)
                            }
                        }
                    }
                }

                // 4. Primary Bottom Action Row (Working Cancel)
                Button(
                    onClick = onCancelClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = LanDropColors.AccentDangerSubtle,
                        contentColor = LanDropColors.AccentDanger,
                    ),
                    border = BorderStroke(1.dp, LanDropColors.AccentDanger.copy(alpha = 0.5f)),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_x),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = stringResource(R.string.action_cancel),
                        style = MaterialTheme.typography.labelLarge,
                        color = LanDropColors.AccentDanger,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueRowItem(item: TransferQueueItemState) {
    val (statusLabel, statusColor) = when (item.status) {
        QueueItemStatus.PENDING -> stringResource(R.string.transfer_queue_pending) to LanDropColors.TextMuted
        QueueItemStatus.ACTIVE -> stringResource(R.string.transfer_queue_active) to LanDropColors.AccentPrimary
        QueueItemStatus.COMPLETED -> stringResource(R.string.transfer_queue_done) to LanDropColors.AccentSuccess
        QueueItemStatus.SKIPPED -> stringResource(R.string.transfer_queue_skipped) to LanDropColors.AccentWarning
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(categoryIconRes(item.category)),
            contentDescription = null,
            tint = statusColor,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = item.name,
            style = MaterialTheme.typography.bodyMedium,
            color = LanDropColors.TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = TransferFormatters.formatBytes(item.sizeBytes),
            style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
            color = LanDropColors.TextSecondary,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = statusLabel,
            style = MaterialTheme.typography.labelMedium,
            color = statusColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
