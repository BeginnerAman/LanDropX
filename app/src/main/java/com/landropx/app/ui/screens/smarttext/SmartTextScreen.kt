package com.landropx.app.ui.screens.smarttext

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.landropx.app.R
import com.landropx.app.core.protocol.QrBitmapGenerator
import com.landropx.app.core.smarttext.SmartTextEntity
import com.landropx.app.core.smarttext.SmartTextEntry
import com.landropx.app.core.smarttext.SmartTextPeerState
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.ui.components.EmptyStateView
import com.landropx.app.ui.components.FlatGlassListRow
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.components.OpaqueModalDialog
import com.landropx.app.ui.screens.connect.QrScannerView
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ComposerShape = RoundedCornerShape(14.dp)
private val ActionPillShape = RoundedCornerShape(999.dp)
private val QrCardShape = RoundedCornerShape(18.dp)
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
    onShowQrHost: (wifiRequiredMsg: String) -> Unit,
    onOpenScanner: (wifiRequiredMsg: String) -> Unit,
    onCloseScanner: () -> Unit,
    onPeerQrScanned: (rawUri: String, invalidQrMsg: String) -> Unit,
    onOpenManualModal: (wifiRequiredMsg: String) -> Unit,
    onCloseManualModal: () -> Unit,
    onSubmitManual: (ipPort: String, pin: String, invalidManualMsg: String) -> Unit,
    onDisconnectPeer: () -> Unit,
    onShowNotice: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val tooLargeMsg = stringResource(R.string.smart_text_too_large)
    val syncedTcpMsg = stringResource(R.string.smart_text_synced_tcp)
    val savedLocalMsg = stringResource(R.string.smart_text_synced_local)
    val copiedFeedback = stringResource(R.string.connect_copied)
    val noDialerMsg = stringResource(R.string.smart_text_no_dialer)
    val noBrowserMsg = stringResource(R.string.smart_text_no_browser)
    val wifiRequiredMsg = stringResource(R.string.smart_text_wifi_required)
    val invalidQrMsg = stringResource(R.string.connect_invalid_qr)
    val invalidManualMsg = stringResource(R.string.connect_invalid_manual)

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val cameraPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPerm = granted
        if (granted) onOpenScanner(wifiRequiredMsg)
    }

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

                // Standalone Mobile-to-Mobile Pairing Card / Connected Strip
                SmartTextPeerPairingCard(
                    peerState = state.peerState,
                    isScanningPhone = state.isScanningPhone,
                    hasCameraPerm = hasCameraPerm,
                    onShowQrHost = { onShowQrHost(wifiRequiredMsg) },
                    onScanClick = {
                        if (hasCameraPerm) {
                            onOpenScanner(wifiRequiredMsg)
                        } else {
                            cameraPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    onCloseScanner = onCloseScanner,
                    onRequestCameraPerm = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                    onQrScanned = { raw -> onPeerQrScanned(raw, invalidQrMsg) },
                    onCameraUnavailable = { err ->
                        onCloseScanner()
                        onShowNotice(err, true)
                    },
                    onOpenManual = { onOpenManualModal(wifiRequiredMsg) },
                    onDisconnect = onDisconnectPeer,
                )

                // Composer Card
                GlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val headerText = when (val peer = state.peerState) {
                            is SmartTextPeerState.Connected ->
                                stringResource(R.string.smart_text_paired_with, peer.peerName)
                            else -> stringResource(
                                when (state.connectionStatus) {
                                    SmartTextConnectionStatus.PEER_TCP -> R.string.smart_text_peer_connected
                                    SmartTextConnectionStatus.LAPTOP_HTTP -> R.string.smart_text_laptop_active
                                    SmartTextConnectionStatus.LOCAL_ONLY -> R.string.smart_text_local_ready
                                },
                            )
                        }
                        Text(
                            text = headerText,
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
                            minLines = 2,
                            maxLines = 5,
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
                        EmptyStateView(
                            iconRes = R.drawable.ic_lucide_message_square_text,
                            title = stringResource(R.string.smart_text_empty_title),
                            subtitle = stringResource(R.string.smart_text_empty),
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
                                context = context,
                                copiedFeedback = copiedFeedback,
                                noDialerMsg = noDialerMsg,
                                noBrowserMsg = noBrowserMsg,
                                onShowNotice = onShowNotice,
                            )
                        }
                    }
                }
            }
        }
    }

    if (state.showManualModal) {
        SmartTextManualModal(
            onDismiss = onCloseManualModal,
            onSubmit = { ipPort, pin -> onSubmitManual(ipPort, pin, invalidManualMsg) },
        )
    }
}

@Composable
private fun SmartTextPeerPairingCard(
    peerState: SmartTextPeerState,
    isScanningPhone: Boolean,
    hasCameraPerm: Boolean,
    onShowQrHost: () -> Unit,
    onScanClick: () -> Unit,
    onCloseScanner: () -> Unit,
    onRequestCameraPerm: () -> Unit,
    onQrScanned: (String) -> Unit,
    onCameraUnavailable: (String) -> Unit,
    onOpenManual: () -> Unit,
    onDisconnect: () -> Unit,
) {
    if (isScanningPhone) {
        GlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.smart_text_scan_phone),
                    style = MaterialTheme.typography.titleMedium,
                )
                if (hasCameraPerm) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1.3f)
                            .clip(QrCardShape)
                            .border(BorderStroke(1.5.dp, LanDropColors.AccentPrimary), QrCardShape),
                    ) {
                        QrScannerView(
                            modifier = Modifier.fillMaxSize(),
                            onQrCodeDetected = onQrScanned,
                            onCameraUnavailable = onCameraUnavailable,
                        )
                    }
                } else {
                    Button(
                        onClick = onRequestCameraPerm,
                        modifier = Modifier.fillMaxWidth(),
                        shape = ComposerShape,
                    ) {
                        Text(text = stringResource(R.string.connect_grant_camera))
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = onShowQrHost,
                        modifier = Modifier.weight(1f),
                        shape = ComposerShape,
                        border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                    ) {
                        Text(text = stringResource(R.string.connect_switch_qr_primary))
                    }
                    OutlinedButton(
                        onClick = onCloseScanner,
                        modifier = Modifier.weight(1f),
                        shape = ComposerShape,
                        border = BorderStroke(1.dp, LanDropColors.GlassBorder),
                    ) {
                        Text(text = stringResource(R.string.action_cancel))
                    }
                }
            }
        }
        return
    }

    when (peerState) {
        is SmartTextPeerState.Connected -> {
            FlatGlassListRow(compact = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_wifi),
                            contentDescription = null,
                            tint = LanDropColors.AccentSuccess,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(R.string.smart_text_paired_with, peerState.peerName),
                            style = MaterialTheme.typography.labelLarge,
                            color = LanDropColors.AccentSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(ActionPillShape)
                            .background(LanDropColors.AccentDangerSubtle, ActionPillShape)
                            .border(BorderStroke(1.dp, LanDropColors.AccentDanger.copy(alpha = 0.45f)), ActionPillShape)
                            .clickable(onClick = onDisconnect)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.smart_text_disconnect),
                            style = MaterialTheme.typography.labelMedium,
                            color = LanDropColors.AccentDanger,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }

        is SmartTextPeerState.WaitingForPeer -> {
            val qrBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = peerState.qrContent) {
                value = withContext(Dispatchers.IO) {
                    QrBitmapGenerator.generate(peerState.qrContent, sizePx = 420).asImageBitmap()
                }
            }
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(176.dp)
                            .background(Color.White, QrCardShape)
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qrBitmap != null) {
                            Image(
                                bitmap = qrBitmap!!,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            CircularProgressIndicator(color = LanDropColors.AccentPrimary)
                        }
                    }
                    Text(
                        text = "${peerState.payload.ipv4}:${peerState.payload.port} · PIN ${peerState.payload.pin}",
                        style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                        color = LanDropColors.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = onScanClick,
                            modifier = Modifier.weight(1f),
                            shape = ComposerShape,
                            border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                        ) {
                            Text(text = stringResource(R.string.smart_text_scan_phone), maxLines = 1, softWrap = false)
                        }
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier.weight(1f),
                            shape = ComposerShape,
                            border = BorderStroke(1.dp, LanDropColors.GlassBorder),
                        ) {
                            Text(text = stringResource(R.string.action_cancel), maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }

        is SmartTextPeerState.Connecting -> {
            FlatGlassListRow(compact = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        color = LanDropColors.AccentPrimary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.connect_connecting_peer, peerState.endpointHint),
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .clip(ActionPillShape)
                            .clickable(onClick = onDisconnect)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            style = MaterialTheme.typography.labelMedium,
                            color = LanDropColors.AccentDanger,
                        )
                    }
                }
            }
        }

        SmartTextPeerState.Disconnected,
        is SmartTextPeerState.Error,
        -> {
            var showConnectSheet by remember { mutableStateOf(false) }

            FlatGlassListRow(compact = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(
                                    if (peerState is SmartTextPeerState.Error) {
                                        LanDropColors.AccentDanger
                                    } else {
                                        LanDropColors.TextMuted
                                    },
                                    CircleShape,
                                ),
                        )
                        Text(
                            text = if (peerState is SmartTextPeerState.Error) {
                                peerState.message
                            } else {
                                stringResource(R.string.smart_text_not_paired)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            color = if (peerState is SmartTextPeerState.Error) {
                                LanDropColors.AccentDanger
                            } else {
                                LanDropColors.TextSecondary
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Button(
                        onClick = { showConnectSheet = true },
                        modifier = Modifier.height(34.dp),
                        shape = ActionPillShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LanDropColors.AccentPrimarySubtle,
                            contentColor = LanDropColors.AccentPrimary,
                        ),
                        border = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = stringResource(R.string.smart_text_connect),
                            style = MaterialTheme.typography.labelMedium,
                            color = LanDropColors.AccentPrimary,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }

            if (showConnectSheet) {
                SmartTextConnectModal(
                    onDismiss = { showConnectSheet = false },
                    onShowQrHost = {
                        showConnectSheet = false
                        onShowQrHost()
                    },
                    onScanClick = {
                        showConnectSheet = false
                        onScanClick()
                    },
                    onOpenManual = {
                        showConnectSheet = false
                        onOpenManual()
                    },
                )
            }
        }
    }
}

@Composable
private fun SmartTextConnectModal(
    onDismiss: () -> Unit,
    onShowQrHost: () -> Unit,
    onScanClick: () -> Unit,
    onOpenManual: () -> Unit,
) {
    OpaqueModalDialog(onDismissRequest = onDismiss) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.smart_text_pair_sheet_title),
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
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = stringResource(R.string.smart_text_pair_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = LanDropColors.TextSecondary,
        )
        Spacer(modifier = Modifier.height(16.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onShowQrHost,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = ComposerShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LanDropColors.AccentPrimary,
                    contentColor = LanDropColors.CanvasBg,
                ),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_qr_code),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.smart_text_show_qr),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            OutlinedButton(
                onClick = onScanClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = ComposerShape,
                border = BorderStroke(1.dp, LanDropColors.ModalBorder),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_scan_line),
                    contentDescription = null,
                    tint = LanDropColors.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.smart_text_scan_phone),
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            OutlinedButton(
                onClick = onOpenManual,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = ComposerShape,
                border = BorderStroke(1.dp, LanDropColors.ModalBorder),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lucide_keyboard),
                    contentDescription = null,
                    tint = LanDropColors.TextSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.smart_text_manual_connect),
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun SmartTextManualModal(
    onDismiss: () -> Unit,
    onSubmit: (ipPort: String, pin: String) -> Unit,
) {
    var ipPort by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }

    OpaqueModalDialog(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.connect_manual_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = ipPort,
            onValueChange = { ipPort = it },
            singleLine = true,
            label = { Text(text = stringResource(R.string.connect_manual_ip_hint)) },
            modifier = Modifier.fillMaxWidth(),
            shape = ComposerShape,
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it },
            singleLine = true,
            label = { Text(text = stringResource(R.string.connect_manual_pin_hint)) },
            modifier = Modifier.fillMaxWidth(),
            shape = ComposerShape,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                shape = ComposerShape,
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
            Button(
                onClick = { onSubmit(ipPort, pin) },
                modifier = Modifier.weight(1f),
                shape = ComposerShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = LanDropColors.AccentPrimary,
                    contentColor = LanDropColors.CanvasBg,
                ),
            ) {
                Text(text = stringResource(R.string.connect_manual_submit))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartTextEntryRow(
    entry: SmartTextEntry,
    context: Context,
    copiedFeedback: String,
    noDialerMsg: String,
    noBrowserMsg: String,
    onShowNotice: (String, Boolean) -> Unit,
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
                    onClick = {
                        copyPlainText(context, "LanDropX Text", entry.text)
                        onShowNotice(copiedFeedback, false)
                    },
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

            // Strict No-Clutter Rule: Zero extra chips when plain text (entities.isEmpty())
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
                                onClick = {
                                    copyPlainText(context, "LanDropX OTP", entity.code)
                                    onShowNotice("$copiedFeedback: ${entity.code}", false)
                                },
                            )

                            is SmartTextEntity.PhoneNumber -> EntityActionPill(
                                iconRes = R.drawable.ic_lucide_phone,
                                label = stringResource(R.string.smart_text_action_call, entity.display),
                                accent = LanDropColors.AccentSuccess,
                                subtleBg = LanDropColors.AccentSuccessSubtle,
                                onClick = {
                                    val launched = runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_DIAL, Uri.parse(entity.dialUri)).apply {
                                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                            },
                                        )
                                    }.isSuccess
                                    if (!launched) onShowNotice(noDialerMsg, true)
                                },
                            )

                            is SmartTextEntity.WebUrl -> EntityActionPill(
                                iconRes = R.drawable.ic_lucide_external_link,
                                label = stringResource(R.string.smart_text_action_open_link),
                                accent = LanDropColors.AccentPrimary,
                                subtleBg = LanDropColors.AccentPrimarySubtle,
                                onClick = {
                                    val launched = runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(entity.url)).apply {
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
