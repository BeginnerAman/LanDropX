package com.landropx.app.ui.screens.smarttext

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.landropx.app.R
import com.landropx.app.core.smarttext.SmartTextEntity
import com.landropx.app.core.smarttext.SmartTextEntry
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.ui.components.FlatGlassListRow
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

private val ComposerShape = RoundedCornerShape(14.dp)
private val ActionPillShape = RoundedCornerShape(999.dp)
private val EntryPaddingModifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 14.dp, vertical = 12.dp)
private val PillIconModifier = Modifier.size(14.dp)

@Composable
fun SmartTextScreen(
    state: SmartTextUiState,
    onBack: () -> Unit,
    onTextChange: (String) -> Unit,
    onSendClick: (tooLargeMsg: String, syncedTcpMsg: String, savedLocalMsg: String) -> Unit,
    onShowNotice: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val tooLargeMsg = stringResource(R.string.smart_text_too_large)
    val syncedTcpMsg = stringResource(R.string.smart_text_synced_tcp)
    val savedLocalMsg = stringResource(R.string.smart_text_synced_local)
    val copiedFeedback = stringResource(R.string.connect_copied)
    val noDialerMsg = stringResource(R.string.smart_text_no_dialer)
    val noBrowserMsg = stringResource(R.string.smart_text_no_browser)

    val formattedByteCount = remember(state.byteCount) {
        TransferFormatters.formatBytes(state.byteCount.toLong())
    }
    val overLimit = state.byteCount > state.maxBytes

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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_arrow_left),
                            contentDescription = stringResource(R.string.action_back),
                            tint = LanDropColors.TextPrimary,
                        )
                    }
                    Text(
                        text = stringResource(R.string.smart_text_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Composer Card
                GlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = stringResource(
                                when (state.connectionStatus) {
                                    SmartTextConnectionStatus.PEER_TCP -> R.string.smart_text_peer_connected
                                    SmartTextConnectionStatus.LAPTOP_HTTP -> R.string.smart_text_laptop_active
                                    SmartTextConnectionStatus.LOCAL_ONLY -> R.string.smart_text_local_ready
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = if (state.connectionStatus == SmartTextConnectionStatus.LOCAL_ONLY) {
                                LanDropColors.TextSecondary
                            } else {
                                LanDropColors.AccentSuccess
                            },
                        )

                        OutlinedTextField(
                            value = state.composerText,
                            onValueChange = onTextChange,
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 6,
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.smart_text_input_hint),
                                    color = LanDropColors.TextMuted,
                                )
                            },
                            shape = ComposerShape,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = LanDropColors.TextPrimary,
                                unfocusedTextColor = LanDropColors.TextPrimary,
                                focusedBorderColor = if (overLimit) LanDropColors.AccentDanger else LanDropColors.AccentPrimary,
                                unfocusedBorderColor = if (overLimit) LanDropColors.AccentDanger else LanDropColors.GlassBorder,
                                focusedContainerColor = LanDropColors.CanvasBg.copy(alpha = 0.65f),
                                unfocusedContainerColor = LanDropColors.CanvasBg.copy(alpha = 0.65f),
                            ),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.smart_text_byte_counter, formattedByteCount),
                                style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                color = if (overLimit) LanDropColors.AccentDanger else LanDropColors.TextSecondary,
                                maxLines = 1,
                                softWrap = false,
                            )

                            Button(
                                onClick = { onSendClick(tooLargeMsg, syncedTcpMsg, savedLocalMsg) },
                                enabled = state.composerText.isNotBlank() && !overLimit,
                                shape = ComposerShape,
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LanDropColors.AccentPrimary,
                                    contentColor = LanDropColors.CanvasBg,
                                    disabledContainerColor = LanDropColors.GlassSurface,
                                    disabledContentColor = LanDropColors.TextMuted,
                                ),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_send),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(6.dp))
                                Text(
                                    text = stringResource(R.string.smart_text_send),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }
                    }
                }

                if (state.statusNotice != null) {
                    Text(
                        text = state.statusNotice,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (state.isErrorNotice) LanDropColors.AccentDanger else LanDropColors.AccentSuccess,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                if (state.entries.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.smart_text_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = LanDropColors.TextMuted,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 12.dp),
                    ) {
                        items(
                            items = state.entries,
                            key = { it.id },
                            contentType = { "smart_text_entry" },
                        ) { entry ->
                            SmartTextEntryRow(
                                entry = entry,
                                onCopyFullText = {
                                    copyPlainText(context, "LanDropX Text", entry.text)
                                    onShowNotice(copiedFeedback, false)
                                },
                                onCopyOtp = { otp ->
                                    copyPlainText(context, "LanDropX OTP", otp)
                                    onShowNotice("$copiedFeedback: $otp", false)
                                },
                                onDialPhone = { telUri ->
                                    val launched = runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_DIAL, Uri.parse(telUri)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            },
                                        )
                                    }.isSuccess
                                    if (!launched) onShowNotice(noDialerMsg, true)
                                },
                                onOpenUrl = { url ->
                                    val launched = runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            },
                                        )
                                    }.isSuccess
                                    if (!launched) onShowNotice(noBrowserMsg, true)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SmartTextEntryRow(
    entry: SmartTextEntry,
    onCopyFullText: () -> Unit,
    onCopyOtp: (String) -> Unit,
    onDialPhone: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    FlatGlassListRow(compact = true) {
        Column(
            modifier = EntryPaddingModifier,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = entry.sourceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = LanDropColors.TextMuted,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = entry.text,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LanDropColors.TextPrimary,
                    )
                }

                IconButton(
                    onClick = onCopyFullText,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_lucide_copy),
                        contentDescription = stringResource(R.string.connect_copied),
                        tint = LanDropColors.TextSecondary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Strict No-Clutter Rule: Zero extra pills when plain text (entities.isEmpty())
            if (entry.entities.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    for (entity in entry.entities) {
                        when (entity) {
                            is SmartTextEntity.Otp -> EntityActionPill(
                                iconRes = R.drawable.ic_lucide_copy,
                                label = stringResource(R.string.smart_text_action_copy_otp, entity.code),
                                accent = LanDropColors.AccentPrimary,
                                subtleBg = LanDropColors.AccentPrimarySubtle,
                                onClick = { onCopyOtp(entity.code) },
                            )

                            is SmartTextEntity.PhoneNumber -> EntityActionPill(
                                iconRes = R.drawable.ic_lucide_phone,
                                label = stringResource(R.string.smart_text_action_call, entity.display),
                                accent = LanDropColors.AccentSuccess,
                                subtleBg = LanDropColors.AccentSuccessSubtle,
                                onClick = { onDialPhone(entity.dialUri) },
                            )

                            is SmartTextEntity.WebUrl -> EntityActionPill(
                                iconRes = R.drawable.ic_lucide_external_link,
                                label = stringResource(R.string.smart_text_action_open_link),
                                accent = LanDropColors.AccentPrimary,
                                subtleBg = LanDropColors.AccentPrimarySubtle,
                                onClick = { onOpenUrl(entity.url) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntityActionPill(
    iconRes: Int,
    label: String,
    accent: Color,
    subtleBg: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .height(32.dp)
            .clip(ActionPillShape)
            .background(subtleBg, ActionPillShape)
            .border(BorderStroke(1.dp, accent.copy(alpha = 0.45f)), ActionPillShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = accent,
            modifier = PillIconModifier,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = accent,
            maxLines = 1,
            softWrap = false,
        )
    }
}

private fun copyPlainText(context: Context, label: String, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
