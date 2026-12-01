package com.landropx.app.ui.screens.complete

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.storage.ActionLaunchOutcome
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.ReceivedActionLauncher
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.ReceivedFileResult
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.core.transfer.TransferSessionState
import com.landropx.app.ui.ads.AdSlotController
import com.landropx.app.ui.ads.QuietTransferCompleteAdSlot
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.screens.picker.categoryIconRes
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

@Composable
fun TransferOutcomeScreen(
    state: TransferSessionState,
    adSlotController: AdSlotController,
    sessionKey: String,
    onRepeatActionClick: (TransferRole) -> Unit,
    onDoneClick: () -> Unit,
) {
    val context = LocalContext.current
    var actionFeedback by remember(sessionKey) { mutableStateOf<String?>(null) }

    val installPermHint = stringResource(R.string.outcome_install_perm_hint)
    val noViewerHint = stringResource(R.string.outcome_no_viewer_hint)
    val missingHint = stringResource(R.string.outcome_file_missing_hint)

    LiquidGlassBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 540.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    elevated = true,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        val visuals = when (state) {
                            is TransferSessionState.Completed -> OutcomeVisuals(
                                iconRes = if (state.corruptFiles > 0 || state.skippedFiles > 0) {
                                    R.drawable.ic_lucide_alert_triangle
                                } else {
                                    R.drawable.ic_lucide_check_circle
                                },
                                accent = if (state.corruptFiles > 0) {
                                    LanDropColors.AccentWarning
                                } else {
                                    LanDropColors.AccentSuccess
                                },
                                title = stringResource(R.string.outcome_complete_title),
                                detail = stringResource(
                                    R.string.outcome_summary_size,
                                    TransferFormatters.formatBytes(state.totalBytes),
                                    TransferFormatters.formatSpeed(state.averageSpeedBytesPerSec),
                                    TransferFormatters.formatDuration(state.elapsedMillis),
                                ),
                            )

                            is TransferSessionState.InsufficientStorage -> OutcomeVisuals(
                                iconRes = R.drawable.ic_lucide_alert_triangle,
                                accent = LanDropColors.AccentWarning,
                                title = stringResource(R.string.storage_insufficient_title),
                                detail = stringResource(R.string.storage_insufficient_body),
                            )

                            is TransferSessionState.Cancelled -> OutcomeVisuals(
                                iconRes = R.drawable.ic_lucide_x,
                                accent = LanDropColors.AccentDanger,
                                title = stringResource(R.string.outcome_cancelled_title),
                                detail = state.reason,
                            )

                            is TransferSessionState.Failed -> OutcomeVisuals(
                                iconRes = R.drawable.ic_lucide_alert_triangle,
                                accent = LanDropColors.AccentWarning,
                                title = stringResource(R.string.outcome_failed_title),
                                detail = state.message,
                            )

                            else -> OutcomeVisuals(
                                iconRes = R.drawable.ic_lucide_check_circle,
                                accent = LanDropColors.AccentPrimary,
                                title = stringResource(R.string.outcome_complete_title),
                                detail = "",
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(60.dp)
                                .background(visuals.accent.copy(alpha = 0.14f), RoundedCornerShape(18.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(visuals.iconRes),
                                contentDescription = null,
                                tint = visuals.accent,
                                modifier = Modifier.size(30.dp),
                            )
                        }

                        Text(
                            text = visuals.title,
                            style = MaterialTheme.typography.titleLarge,
                            textAlign = TextAlign.Center,
                        )

                        if (state is TransferSessionState.Completed) {
                            Text(
                                text = stringResource(
                                    R.string.outcome_summary_files,
                                    state.completedFiles,
                                    state.totalFiles,
                                ),
                                style = MaterialTheme.typography.bodyLarge.merge(TabularNumeralStyle),
                                color = LanDropColors.TextPrimary,
                                textAlign = TextAlign.Center,
                            )
                            if (state.skippedFiles > 0) {
                                Text(
                                    text = stringResource(R.string.outcome_skipped_note, state.skippedFiles),
                                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                    color = LanDropColors.AccentWarning,
                                )
                            }
                            if (state.corruptFiles > 0) {
                                Text(
                                    text = stringResource(R.string.outcome_corrupt_note, state.corruptFiles),
                                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                    color = LanDropColors.AccentDanger,
                                )
                            }
                        }

                        if (visuals.detail.isNotBlank()) {
                            Text(
                                text = visuals.detail,
                                style = MaterialTheme.typography.bodyMedium.merge(TabularNumeralStyle),
                                color = LanDropColors.TextSecondary,
                                textAlign = TextAlign.Center,
                            )
                        }

                        if (state is TransferSessionState.InsufficientStorage) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(LanDropColors.CanvasBg.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                StorageStatRow(
                                    label = stringResource(R.string.storage_required_label),
                                    value = TransferFormatters.formatBytes(state.requiredBytes),
                                    valueColor = LanDropColors.AccentWarning,
                                )
                                StorageStatRow(
                                    label = stringResource(R.string.storage_available_label),
                                    value = TransferFormatters.formatBytes(state.availableBytes),
                                    valueColor = LanDropColors.AccentDanger,
                                )
                            }
                        }

                        // 1-Tap Contextual Receiver Actions (Install APK / Open)
                        if (state is TransferSessionState.Completed && state.receivedItems.isNotEmpty()) {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 220.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                items(state.receivedItems, key = { "${it.fileId}:${it.name}" }) { item ->
                                    ReceivedActionRow(
                                        item = item,
                                        onActionClick = {
                                            when (ReceivedActionLauncher.openOrInstall(context, item)) {
                                                ActionLaunchOutcome.OPENED -> actionFeedback = null
                                                ActionLaunchOutcome.NEEDS_INSTALL_PERMISSION ->
                                                    actionFeedback = installPermHint
                                                ActionLaunchOutcome.NO_VIEWER_APP ->
                                                    actionFeedback = noViewerHint
                                                ActionLaunchOutcome.FILE_UNAVAILABLE ->
                                                    actionFeedback = missingHint
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (actionFeedback != null) {
                            Text(
                                text = actionFeedback!!,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LanDropColors.AccentWarning,
                                textAlign = TextAlign.Center,
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Primary Actions Row: Send More / Receive Again + Done
                        val sessionRole = when (state) {
                            is TransferSessionState.Completed -> state.role
                            is TransferSessionState.Cancelled -> state.role
                            is TransferSessionState.Failed -> state.role
                            is TransferSessionState.InsufficientStorage -> state.role
                            TransferSessionState.Idle,
                            is TransferSessionState.Transferring,
                            -> TransferRole.SENDER
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            OutlinedButton(
                                onClick = { onRepeatActionClick(sessionRole) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (sessionRole == TransferRole.SENDER) {
                                            R.string.outcome_action_send_more
                                        } else {
                                            R.string.outcome_action_receive_again
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.AccentPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }

                            Button(
                                onClick = onDoneClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(50.dp),
                                shape = RoundedCornerShape(14.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LanDropColors.AccentPrimary,
                                    contentColor = LanDropColors.CanvasBg,
                                ),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_done),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.CanvasBg,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                // Quiet Ad Slot strictly on Transfer Complete ONLY (>= 24.dp below primary actions, 0.dp offline).
                if (state is TransferSessionState.Completed) {
                    QuietTransferCompleteAdSlot(
                        controller = adSlotController,
                        sessionKey = sessionKey,
                    )
                }
            }
        }
    }
}

@Composable
private fun ReceivedActionRow(
    item: ReceivedFileResult,
    onActionClick: () -> Unit,
) {
    val isApk = item.category == PayloadCategory.APK
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(LanDropColors.CanvasBg.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(categoryIconRes(item.category)),
            contentDescription = null,
            tint = if (isApk) LanDropColors.AccentPrimary else LanDropColors.AccentSuccess,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelLarge,
                color = LanDropColors.TextPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = TransferFormatters.formatBytes(item.sizeBytes),
                style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                color = LanDropColors.TextSecondary,
                maxLines = 1,
                softWrap = false,
            )
        }
        Button(
            onClick = onActionClick,
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            modifier = Modifier.height(36.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isApk) LanDropColors.AccentPrimarySubtle else LanDropColors.AccentSuccessSubtle,
                contentColor = if (isApk) LanDropColors.AccentPrimary else LanDropColors.AccentSuccess,
            ),
            border = BorderStroke(
                1.dp,
                (if (isApk) LanDropColors.AccentPrimary else LanDropColors.AccentSuccess).copy(alpha = 0.45f),
            ),
        ) {
            Icon(
                painter = painterResource(
                    if (isApk) R.drawable.ic_lucide_package else R.drawable.ic_lucide_folder_open,
                ),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(
                text = stringResource(
                    if (isApk) R.string.outcome_action_install_apk else R.string.outcome_action_open,
                ),
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun StorageStatRow(
    label: String,
    value: String,
    valueColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = LanDropColors.TextSecondary,
            modifier = Modifier
                .weight(1f)
                .padding(end = 10.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
            color = valueColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private data class OutcomeVisuals(
    val iconRes: Int,
    val accent: Color,
    val title: String,
    val detail: String,
)
