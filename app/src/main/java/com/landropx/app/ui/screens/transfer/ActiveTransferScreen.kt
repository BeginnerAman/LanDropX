package com.landropx.app.ui.screens.transfer

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.smarttext.SmartTextEntry
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.QueueItemStatus
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.core.transfer.TransferPathMode
import com.landropx.app.core.transfer.TransferQueueItemState
import com.landropx.app.core.transfer.TransferSessionState
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.components.OpaqueModalDialog
import com.landropx.app.ui.screens.picker.categoryIconRes
import com.landropx.app.ui.screens.smarttext.SmartTextEntryRow
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle
import java.util.Locale

private val PillFullShape = RoundedCornerShape(999.dp)
private val ActionButtonShape = RoundedCornerShape(14.dp)
private val AddFilesShape = RoundedCornerShape(12.dp)
private val QueueRowModifier = Modifier
    .fillMaxWidth()
    .padding(vertical = 2.dp)
private val QueueCategoryIconModifier = Modifier.size(18.dp)
private val QueueSkipButtonModifier = Modifier.size(32.dp)
private val QueueSkipIconModifier = Modifier.size(16.dp)

@Composable
fun ActiveTransferScreen(
    state: TransferSessionState.Transferring,
    smartTextEntries: List<SmartTextEntry> = emptyList(),
    onSendSmartText: (String) -> Unit = {},
    onPauseResumeClick: () -> Unit,
    onAddFilesPicked: (List<Uri>) -> Unit,
    onSkipFileClick: (Int) -> Unit,
    onCancelClick: () -> Unit,
) {
    var showTextSheet by remember { mutableStateOf(false) }
    val addFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onAddFilesPicked(uris)
        }
    }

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
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (state.isPaused) {
                            Surface(
                                shape = PillFullShape,
                                color = LanDropColors.AccentWarningSubtle,
                                border = BorderStroke(1.dp, LanDropColors.AccentWarning.copy(alpha = 0.45f)),
                            ) {
                                Text(
                                    text = stringResource(R.string.transfer_paused_badge),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LanDropColors.AccentWarning,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                        Surface(
                            shape = PillFullShape,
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
                                .clip(PillFullShape),
                            color = if (state.isPaused) LanDropColors.AccentWarning else LanDropColors.AccentPrimary,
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
                                text = if (state.isPaused) {
                                    stringResource(R.string.transfer_paused_badge)
                                } else {
                                    TransferFormatters.formatSpeed(state.speedBytesPerSec)
                                },
                                style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                                color = if (state.isPaused) LanDropColors.AccentWarning else LanDropColors.AccentSuccess,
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

                if (state.inlineAlertMessage != null) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = LanDropColors.AccentWarning.copy(alpha = 0.45f),
                        containerColor = LanDropColors.AccentWarningSubtle,
                        cornerRadius = 14.dp,
                    ) {
                        Text(
                            text = state.inlineAlertMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LanDropColors.TextPrimary,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                // 3. Live Queue Card (with Add Files + Skip controls)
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
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(R.string.transfer_queue_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (state.activeStreams > 1) {
                                    Text(
                                        text = stringResource(R.string.transfer_streams_badge, state.activeStreams),
                                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                        color = LanDropColors.TextSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }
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

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showTextSheet = true },
                                    shape = AddFilesShape,
                                    border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_message_square_text),
                                        contentDescription = null,
                                        tint = LanDropColors.AccentPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.size(5.dp))
                                    Text(
                                        text = if (smartTextEntries.isNotEmpty()) {
                                            "${stringResource(R.string.smart_text_transfer_pill)} (${smartTextEntries.size})"
                                        } else {
                                            stringResource(R.string.smart_text_transfer_pill)
                                        },
                                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                        color = LanDropColors.AccentPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                    )
                                }

                                if (state.role == TransferRole.SENDER) {
                                    OutlinedButton(
                                        onClick = { addFilesLauncher.launch(arrayOf("*/*")) },
                                        shape = AddFilesShape,
                                        border = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.45f)),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_lucide_plus),
                                            contentDescription = null,
                                            tint = LanDropColors.AccentPrimary,
                                            modifier = Modifier.size(15.dp),
                                        )
                                        Spacer(modifier = Modifier.size(5.dp))
                                        Text(
                                            text = stringResource(R.string.transfer_action_add_files),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LanDropColors.AccentPrimary,
                                            maxLines = 1,
                                            softWrap = false,
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(bottom = 4.dp),
                        ) {
                            items(
                                items = state.queueItems,
                                key = { it.fileId },
                                contentType = { "queue_row" },
                            ) { item ->
                                QueueRowItem(
                                    item = item,
                                    onSkipFileClick = onSkipFileClick,
                                )
                            }
                        }
                    }
                }

                // 4. Primary Bottom Sticky Action Row: Pause/Resume + Cancel
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = onPauseResumeClick,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = ActionButtonShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (state.isPaused) {
                                LanDropColors.AccentPrimary
                            } else {
                                LanDropColors.GlassElevated
                            },
                            contentColor = if (state.isPaused) {
                                LanDropColors.CanvasBg
                            } else {
                                LanDropColors.TextPrimary
                            },
                        ),
                        border = BorderStroke(
                            1.dp,
                            if (state.isPaused) LanDropColors.AccentPrimary else LanDropColors.GlassElevatedBorder,
                        ),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (state.isPaused) R.drawable.ic_lucide_play else R.drawable.ic_lucide_pause,
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(
                                if (state.isPaused) R.string.transfer_action_resume else R.string.transfer_action_pause,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }

                    Button(
                        onClick = onCancelClick,
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = ActionButtonShape,
                        contentPadding = PaddingValues(horizontal = 12.dp),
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

    if (showTextSheet) {
        ActiveTransferSmartTextModal(
            entries = smartTextEntries,
            onSendText = onSendSmartText,
            onDismiss = { showTextSheet = false },
        )
    }
}

@Composable
private fun ActiveTransferSmartTextModal(
    entries: List<SmartTextEntry>,
    onSendText: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf<String?>(null) }
    val copiedFeedback = stringResource(R.string.connect_copied)
    val noDialerMsg = stringResource(R.string.smart_text_no_dialer)
    val noBrowserMsg = stringResource(R.string.smart_text_no_browser)

    OpaqueModalDialog(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.smart_text_title),
                style = MaterialTheme.typography.titleMedium,
            )
            IconButton(onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_x),
                    contentDescription = stringResource(R.string.action_close),
                    tint = LanDropColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
            placeholder = {
                Text(
                    text = stringResource(R.string.smart_text_input_hint),
                    color = LanDropColors.TextMuted,
                )
            },
            shape = ActionButtonShape,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = LanDropColors.TextPrimary,
                unfocusedTextColor = LanDropColors.TextPrimary,
                focusedBorderColor = LanDropColors.AccentPrimary,
                unfocusedBorderColor = LanDropColors.GlassBorder,
            ),
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (draft.isNotBlank()) {
                    onSendText(draft)
                    draft = ""
                }
            },
            enabled = draft.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
            shape = ActionButtonShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = LanDropColors.AccentPrimary,
                contentColor = LanDropColors.CanvasBg,
            ),
        ) {
            Text(text = stringResource(R.string.smart_text_send))
        }
        if (notice != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = notice!!,
                style = MaterialTheme.typography.labelMedium,
                color = LanDropColors.AccentSuccess,
            )
        }
        if (entries.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    items = entries,
                    key = { it.id },
                    contentType = { "transfer_text_entry" },
                ) { entry ->
                    SmartTextEntryRow(
                        entry = entry,
                        context = context,
                        copiedFeedback = copiedFeedback,
                        noDialerMsg = noDialerMsg,
                        noBrowserMsg = noBrowserMsg,
                        onShowNotice = { msg, _ -> notice = msg },
                    )
                }
            }
        }
    }
}

@Composable
private fun QueueRowItem(
    item: TransferQueueItemState,
    onSkipFileClick: (Int) -> Unit,
) {
    val activeString = stringResource(R.string.transfer_queue_active)
    val (statusLabel, statusColor) = when (item.status) {
        QueueItemStatus.PENDING -> stringResource(R.string.transfer_queue_pending) to LanDropColors.TextMuted
        QueueItemStatus.ACTIVE -> {
            val label = remember(item.sizeBytes, item.bytesTransferred, activeString) {
                if (item.sizeBytes > 0L) {
                    val pct = ((item.bytesTransferred.coerceAtMost(item.sizeBytes) * 100L) / item.sizeBytes)
                        .toInt()
                        .coerceIn(0, 100)
                    String.format(Locale.US, "%d%%", pct)
                } else {
                    activeString
                }
            }
            label to LanDropColors.AccentPrimary
        }
        QueueItemStatus.COMPLETED -> stringResource(R.string.transfer_queue_done) to LanDropColors.AccentSuccess
        QueueItemStatus.SKIPPED -> stringResource(R.string.transfer_queue_skipped) to LanDropColors.AccentWarning
        QueueItemStatus.CORRUPT_CHECKSUM -> stringResource(R.string.transfer_queue_corrupt) to LanDropColors.AccentDanger
    }

    val skipHandler = remember(item.fileId, onSkipFileClick) { { onSkipFileClick(item.fileId) } }
    val metricTextStyle = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle)

    Row(
        modifier = QueueRowModifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painter = painterResource(categoryIconRes(item.category)),
            contentDescription = null,
            tint = statusColor,
            modifier = QueueCategoryIconModifier,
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
            text = item.formattedSize,
            style = metricTextStyle,
            color = LanDropColors.TextSecondary,
            maxLines = 1,
            softWrap = false,
        )
        Text(
            text = statusLabel,
            style = metricTextStyle,
            color = statusColor,
            maxLines = 1,
            softWrap = false,
        )
        if (item.status == QueueItemStatus.PENDING || item.status == QueueItemStatus.ACTIVE) {
            IconButton(
                onClick = skipHandler,
                modifier = QueueSkipButtonModifier,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_skip_forward),
                    contentDescription = stringResource(R.string.transfer_action_skip),
                    tint = LanDropColors.TextSecondary,
                    modifier = QueueSkipIconModifier,
                )
            }
        }
    }
}
