package com.landropx.app.ui.screens.connect

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.landropx.app.R
import com.landropx.app.core.storage.TransferRole
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.components.OpaqueModalDialog
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle
import kotlinx.coroutines.delay

@Composable
fun ConnectScreen(
    state: ConnectUiState,
    onBack: () -> Unit,
    onToggleRoleSwap: () -> Unit,
    onQrScanned: (String) -> Unit,
    onCameraUnavailable: (String) -> Unit,
    onOpenManualModal: () -> Unit,
    onCloseManualModal: () -> Unit,
    onSubmitManual: (String, String) -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(state.viewMode) {
        if (state.viewMode == ConnectViewMode.SCAN_QR && !hasCameraPermission) {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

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
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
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

                    val roleBadgeText = if (state.transferRole == TransferRole.SENDER) {
                        stringResource(
                            R.string.connect_sending_badge,
                            state.outgoingCount,
                            TransferFormatters.formatBytes(state.outgoingTotalBytes),
                        )
                    } else {
                        stringResource(R.string.connect_receiving_badge)
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = LanDropColors.AccentPrimarySubtle,
                        border = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.35f)),
                    ) {
                        Text(
                            text = roleBadgeText,
                            style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                            color = LanDropColors.AccentPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        )
                    }
                }

                when (state.viewMode) {
                    ConnectViewMode.SHOW_QR -> QrDisplaySection(state = state)
                    ConnectViewMode.SCAN_QR -> QrScanSection(
                        state = state,
                        hasCameraPermission = hasCameraPermission,
                        onRequestCamera = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                        onSwitchToQr = onToggleRoleSwap,
                        onQrScanned = onQrScanned,
                        onCameraUnavailable = onCameraUnavailable,
                    )
                }

                if (state.errorMessage != null) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = LanDropColors.AccentDanger.copy(alpha = 0.45f),
                        containerColor = LanDropColors.AccentDangerSubtle,
                        cornerRadius = 16.dp,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.errorMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = LanDropColors.TextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                            )
                            OutlinedButton(
                                onClick = onRetry,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, LanDropColors.AccentDanger.copy(alpha = 0.5f)),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = stringResource(R.string.action_retry),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.TextPrimary,
                                )
                            }
                        }
                    }
                }

                // Compact side-by-side secondary options: QR/Scan swap + Manual IP/PIN.
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val isScan = state.viewMode == ConnectViewMode.SCAN_QR
                    Button(
                        onClick = onToggleRoleSwap,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = LanDropColors.GlassElevated,
                            contentColor = LanDropColors.TextPrimary,
                        ),
                        border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                    ) {
                        Icon(
                            painter = painterResource(
                                if (isScan) R.drawable.ic_lucide_qr_code else R.drawable.ic_lucide_scan_line,
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(
                                if (isScan) R.string.connect_switch_to_qr else R.string.connect_switch_to_scan,
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = LanDropColors.TextPrimary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    OutlinedButton(
                        onClick = onOpenManualModal,
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        border = BorderStroke(1.dp, LanDropColors.GlassBorder),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_keyboard),
                            contentDescription = null,
                            tint = LanDropColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = stringResource(R.string.connect_manual_button),
                            style = MaterialTheme.typography.labelLarge,
                            color = LanDropColors.TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Text(
                    text = stringResource(
                        if (state.transferRole == TransferRole.SENDER) {
                            R.string.connect_direction_sending
                        } else {
                            R.string.connect_direction_receiving
                        },
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = LanDropColors.TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (state.showManualModal) {
        ManualIpPinModal(
            onDismiss = onCloseManualModal,
            onSubmit = onSubmitManual,
        )
    }
}

@Composable
private fun QrDisplaySection(state: ConnectUiState) {
    val context = LocalContext.current
    var copiedFeedback by remember { mutableStateOf(false) }

    LaunchedEffect(copiedFeedback) {
        if (copiedFeedback) {
            delay(2000L)
            copiedFeedback = false
        }
    }

    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevated = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val qrBitmap = state.qrBitmap
            if (qrBitmap != null) {
                Box(
                    modifier = Modifier
                        .size(252.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White)
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = qrBitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            } else {
                Box(
                    modifier = Modifier.size(252.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = LanDropColors.AccentPrimary)
                }
            }

            val payload = state.qrPayload
            if (payload != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    EndpointChip(
                        label = stringResource(R.string.connect_ip_label),
                        value = "${payload.ipv4}:${payload.port}",
                        modifier = Modifier.weight(1.4f),
                        onCopy = {
                            copyToClipboard(context, "LanDropX Endpoint", "${payload.ipv4}:${payload.port}")
                            copiedFeedback = true
                        },
                    )
                    EndpointChip(
                        label = stringResource(R.string.connect_pin_label),
                        value = payload.pin,
                        modifier = Modifier.weight(1f),
                        onCopy = {
                            copyToClipboard(context, "LanDropX PIN", payload.pin)
                            copiedFeedback = true
                        },
                    )
                }
            }

            Text(
                text = if (copiedFeedback) {
                    stringResource(R.string.connect_copied)
                } else {
                    stringResource(R.string.connect_waiting_peer)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (copiedFeedback) LanDropColors.AccentSuccess else LanDropColors.TextSecondary,
            )
        }
    }
}

@Composable
private fun EndpointChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onCopy: () -> Unit,
) {
    Surface(
        onClick = onCopy,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = LanDropColors.CanvasBg.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, LanDropColors.GlassBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = LanDropColors.TextMuted,
                    maxLines = 1,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                    color = LanDropColors.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                painter = painterResource(R.drawable.ic_lucide_copy),
                contentDescription = null,
                tint = LanDropColors.TextSecondary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun QrScanSection(
    state: ConnectUiState,
    hasCameraPermission: Boolean,
    onRequestCamera: () -> Unit,
    onSwitchToQr: () -> Unit,
    onQrScanned: (String) -> Unit,
    onCameraUnavailable: (String) -> Unit,
) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        elevated = true,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(20.dp))
                .background(LanDropColors.CanvasBg),
            contentAlignment = Alignment.Center,
        ) {
            when {
                state.isConnecting -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(color = LanDropColors.AccentPrimary)
                        Text(
                            text = stringResource(R.string.connect_connecting_peer, "peer"),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }

                !hasCameraPermission || state.cameraUnavailableMessage != null -> {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_alert_triangle),
                            contentDescription = null,
                            tint = LanDropColors.AccentWarning,
                            modifier = Modifier.size(32.dp),
                        )
                        Text(
                            text = stringResource(R.string.connect_camera_denied_title),
                            style = MaterialTheme.typography.titleMedium,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = state.cameraUnavailableMessage
                                ?: stringResource(R.string.connect_camera_denied_body),
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                        Button(
                            onClick = onSwitchToQr,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = LanDropColors.AccentPrimary,
                                contentColor = LanDropColors.CanvasBg,
                            ),
                        ) {
                            Text(
                                text = stringResource(R.string.connect_switch_qr_primary),
                                style = MaterialTheme.typography.labelLarge,
                                color = LanDropColors.CanvasBg,
                            )
                        }
                        if (!hasCameraPermission) {
                            OutlinedButton(
                                onClick = onRequestCamera,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, LanDropColors.GlassBorder),
                            ) {
                                Text(
                                    text = stringResource(R.string.connect_grant_camera),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.TextPrimary,
                                )
                            }
                        }
                    }
                }

                else -> {
                    QrScannerView(
                        modifier = Modifier.fillMaxSize(),
                        onQrCodeDetected = onQrScanned,
                        onCameraUnavailable = onCameraUnavailable,
                    )
                    Box(
                        modifier = Modifier
                            .size(210.dp)
                            .border(2.dp, LanDropColors.AccentPrimary.copy(alpha = 0.85f), RoundedCornerShape(18.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualIpPinModal(
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit,
) {
    var endpoint by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }

    OpaqueModalDialog(onDismissRequest = onDismiss) {
        Text(
            text = stringResource(R.string.connect_manual_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(modifier = Modifier.height(14.dp))
        OutlinedTextField(
            value = endpoint,
            onValueChange = { endpoint = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.connect_manual_ip_hint)) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = LanDropColors.TextPrimary,
                unfocusedTextColor = LanDropColors.TextPrimary,
                focusedBorderColor = LanDropColors.AccentPrimary,
                unfocusedBorderColor = LanDropColors.ModalBorder,
            ),
        )
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(
            value = pin,
            onValueChange = { pin = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.connect_manual_pin_hint)) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = LanDropColors.TextPrimary,
                unfocusedTextColor = LanDropColors.TextPrimary,
                focusedBorderColor = LanDropColors.AccentPrimary,
                unfocusedBorderColor = LanDropColors.ModalBorder,
            ),
        )
        Spacer(modifier = Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, LanDropColors.ModalBorder),
            ) {
                Text(
                    text = stringResource(R.string.action_cancel),
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.TextSecondary,
                )
            }
            Button(
                onClick = { onSubmit(endpoint, pin) },
                modifier = Modifier
                    .weight(1.2f)
                    .height(48.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = LanDropColors.AccentPrimary,
                    contentColor = LanDropColors.CanvasBg,
                ),
            ) {
                Text(
                    text = stringResource(R.string.connect_manual_submit),
                    style = MaterialTheme.typography.labelLarge,
                    color = LanDropColors.CanvasBg,
                )
            }
        }
    }
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    }
}
