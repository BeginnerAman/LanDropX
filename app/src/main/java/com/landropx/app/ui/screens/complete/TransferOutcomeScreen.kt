package com.landropx.app.ui.screens.complete

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.core.transfer.TransferSessionState
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

@Composable
fun TransferOutcomeScreen(
    state: TransferSessionState,
    onDoneClick: () -> Unit,
) {
    LiquidGlassBackground {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            contentAlignment = Alignment.Center,
        ) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp),
                elevated = true,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val visuals = when (state) {
                        is TransferSessionState.Completed -> OutcomeVisuals(
                            iconRes = R.drawable.ic_lucide_check_circle,
                            accent = LanDropColors.AccentSuccess,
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
                            .size(64.dp)
                            .background(visuals.accent.copy(alpha = 0.14f), RoundedCornerShape(18.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(visuals.iconRes),
                            contentDescription = null,
                            tint = visuals.accent,
                            modifier = Modifier.size(32.dp),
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

                    Spacer(modifier = Modifier.height(8.dp))

                    Button(
                        onClick = onDoneClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LanDropColors.AccentPrimary,
                            contentColor = LanDropColors.CanvasBg,
                        ),
                    ) {
                        Text(
                            text = stringResource(R.string.action_done),
                            style = MaterialTheme.typography.labelLarge,
                            color = LanDropColors.CanvasBg,
                        )
                    }
                }
            }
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
