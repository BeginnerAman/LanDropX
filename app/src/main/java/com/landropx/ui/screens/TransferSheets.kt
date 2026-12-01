package com.landropx.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.landropx.engine.model.Formatters
import com.landropx.engine.model.PeerDevice
import com.landropx.platform.discovery.DiscoveryMode
import com.landropx.platform.qr.QrBitmapGenerator
import com.landropx.platform.storage.InstalledAppEntry
import com.landropx.platform.storage.OutboundFile
import com.landropx.ui.components.GlassCard
import com.landropx.ui.components.LucideIcon
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography
import com.landropx.ui.theme.TabularMetricStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SendOptionsSheet(
    pendingFiles: List<OutboundFile>,
    targetPeer: PeerDevice?,
    onClearTargetPeer: () -> Unit,
    onPickDocuments: () -> Unit,
    onPickInstalledApps: () -> Unit,
    onOpenSmartText: () -> Unit,
    onRemoveFile: (String) -> Unit,
    onContinueToPeers: () -> Unit,
    onShareInLaptopMode: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Select Payload to Send", style = LanTypography.headlineSmall)
                if (targetPeer != null) {
                    StatusPill(
                        label = targetPeer.name,
                        iconRes = LucideIconRes.Close,
                        accentColor = LanColors.AccentSuccess,
                        onClick = onClearTargetPeer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickSourceCard(
                    title = "Files & Media",
                    iconRes = LucideIconRes.File,
                    accent = LanColors.AccentPrimary,
                    onClick = onPickDocuments,
                    modifier = Modifier.weight(1f)
                )
                QuickSourceCard(
                    title = "App (.apk)",
                    iconRes = LucideIconRes.Package,
                    accent = LanColors.AccentSuccess,
                    onClick = onPickInstalledApps,
                    modifier = Modifier.weight(1f)
                )
                QuickSourceCard(
                    title = "Quick Text",
                    iconRes = LucideIconRes.MessageSquareText,
                    accent = LanColors.AccentWarning,
                    onClick = onOpenSmartText,
                    modifier = Modifier.weight(1f)
                )
            }

            if (pendingFiles.isNotEmpty()) {
                val totalSize = pendingFiles.sumOf { it.sizeBytes }
                Text(
                    text = "Queued (${pendingFiles.size} · ${Formatters.formatBytes(totalSize)})",
                    style = LanTypography.labelMedium,
                    color = LanColors.TextSecondary
                )

                LazyColumn(
                    modifier = Modifier.heightIn(max = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(pendingFiles, key = { it.id }) { item ->
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LucideIcon(
                                    iconRes = LucideIconRes.forFileType(item.fileType),
                                    contentDescription = null,
                                    tint = LanColors.AccentPrimary,
                                    size = 18.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        style = LanTypography.labelMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = Formatters.formatBytes(item.sizeBytes),
                                        style = LanTypography.labelSmall
                                    )
                                }
                                LucideIcon(
                                    iconRes = LucideIconRes.Close,
                                    contentDescription = "Remove",
                                    tint = LanColors.TextMuted,
                                    size = 16.dp,
                                    modifier = Modifier.clickable { onRemoveFile(item.id) }
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    GlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 16.dp,
                        accentGlow = LanColors.AccentPrimaryGlow,
                        borderColor = LanColors.AccentPrimary.copy(alpha = 0.45f),
                        contentPadding = PaddingValues(vertical = 14.dp),
                        onClick = onContinueToPeers
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                text = if (targetPeer != null) "Send to ${targetPeer.name}" else "Send to Phone",
                                style = LanTypography.titleMedium,
                                color = LanColors.AccentPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    GlassCard(
                        modifier = Modifier.weight(1f),
                        cornerRadius = 16.dp,
                        contentPadding = PaddingValues(vertical = 14.dp),
                        onClick = onShareInLaptopMode
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(text = "Laptop Mode", style = LanTypography.titleMedium)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkPickerSheet(
    apps: List<InstalledAppEntry>,
    onSelectApp: (InstalledAppEntry) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(text = "Installed Apps (.apk)", style = LanTypography.headlineSmall)
            if (apps.isEmpty()) {
                Text(
                    text = "Loading shareable installed applications...",
                    style = LanTypography.bodyMedium
                )
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(apps, key = { it.packageName }) { app ->
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 14.dp,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                            onClick = { onSelectApp(app) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                LucideIcon(
                                    iconRes = LucideIconRes.Package,
                                    contentDescription = null,
                                    tint = LanColors.AccentSuccess,
                                    size = 20.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = app.label,
                                        style = LanTypography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${app.packageName} · ${Formatters.formatBytes(app.sizeBytes)}",
                                        style = LanTypography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                LucideIcon(
                                    iconRes = LucideIconRes.Plus,
                                    contentDescription = "Add APK",
                                    tint = LanColors.AccentPrimary,
                                    size = 18.dp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeerConnectSheet(
    peers: List<PeerDevice>,
    discoveryMode: DiscoveryMode,
    onSelectPeer: (PeerDevice) -> Unit,
    onManualConnect: (String) -> Unit,
    onScanQr: () -> Unit,
    onRefreshDiscovery: () -> Unit,
    onDismiss: () -> Unit
) {
    var manualInput by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(text = "Nearby Devices", style = LanTypography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill(
                        label = "Scan QR",
                        iconRes = LucideIconRes.QrCode,
                        accentColor = LanColors.AccentSuccess,
                        onClick = onScanQr
                    )
                    StatusPill(
                        label = discoveryMode.label,
                        iconRes = LucideIconRes.RefreshCw,
                        accentColor = LanColors.AccentPrimary,
                        onClick = onRefreshDiscovery
                    )
                }
            }

            if (discoveryMode == DiscoveryMode.UDP_FALLBACK || discoveryMode == DiscoveryMode.MANUAL_ONLY) {
                StatusPill(
                    label = if (discoveryMode == DiscoveryMode.UDP_FALLBACK) {
                        "Using local broadcast discovery fallback"
                    } else {
                        "Discovery restricted — use QR or Manual IP"
                    },
                    iconRes = LucideIconRes.AlertTriangle,
                    accentColor = LanColors.AccentWarning
                )
            }

            if (peers.isEmpty()) {
                GlassCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 16.dp,
                    contentPadding = PaddingValues(16.dp)
                ) {
                    Text(
                        text = "Searching nearby Wi-Fi & Wi-Fi Direct devices... Keep Wi-Fi ON and open Receive on the target phone.",
                        style = LanTypography.bodyMedium
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 200.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(peers, key = { it.deviceId }) { peer ->
                        GlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            accentGlow = LanColors.AccentPrimaryGlow,
                            borderColor = LanColors.AccentPrimary.copy(alpha = 0.35f),
                            contentPadding = PaddingValues(14.dp),
                            onClick = { onSelectPeer(peer) }
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                LucideIcon(
                                    iconRes = if (peer.isTrusted) LucideIconRes.ShieldCheck else LucideIconRes.Smartphone,
                                    contentDescription = null,
                                    tint = if (peer.isTrusted) LanColors.AccentSuccess else LanColors.AccentPrimary,
                                    size = 20.dp
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = peer.name, style = LanTypography.titleMedium)
                                    Text(
                                        text = when {
                                            peer.isTrusted && peer.isOnline && peer.ipAddress != null ->
                                                "Trusted · Auto-Reconnect"
                                            peer.isTrusted && peer.isOnline ->
                                                "Trusted · Wi-Fi Direct"
                                            peer.isTrusted ->
                                                "Trusted · ${peer.ipAddress ?: "Wi-Fi Direct Saved"}"
                                            peer.ipAddress != null ->
                                                peer.ipAddress
                                            else ->
                                                "Wi-Fi Direct · Nearby"
                                        },
                                        style = LanTypography.labelSmall
                                    )
                                }
                                StatusPill(
                                    label = "Send",
                                    iconRes = LucideIconRes.Send,
                                    accentColor = LanColors.AccentSuccess
                                )
                            }
                        }
                    }
                }
            }

            Text(text = "Manual IP / Pairing Link Fallback", style = LanTypography.labelMedium)
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (manualInput.isEmpty()) {
                            Text(
                                text = "e.g. 192.168.43.1 or landropx://pair?...",
                                style = LanTypography.bodyMedium,
                                color = LanColors.TextMuted
                            )
                        }
                        BasicTextField(
                            value = manualInput,
                            onValueChange = { manualInput = it },
                            textStyle = TabularMetricStyle,
                            cursorBrush = SolidColor(LanColors.AccentPrimary),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    StatusPill(
                        label = "Connect",
                        iconRes = LucideIconRes.Send,
                        accentColor = LanColors.AccentPrimary,
                        onClick = { onManualConnect(manualInput) }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReceiveListeningSheet(
    localIp: String?,
    pairingUri: String,
    pin: String,
    discoveryMode: DiscoveryMode,
    onStopReceiving: () -> Unit,
    onDismiss: () -> Unit
) {
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(pairingUri) {
        qrBitmap = QrBitmapGenerator.generate(pairingUri, sizePx = 440)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = LanColors.BgElevated,
        scrimColor = Color.Black.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(text = "Ready to Receive", style = LanTypography.headlineSmall)
                    Text(text = discoveryMode.label, style = LanTypography.labelSmall)
                }
                StatusPill(
                    label = "Stop",
                    iconRes = LucideIconRes.Close,
                    accentColor = LanColors.AccentDanger,
                    onClick = onStopReceiving
                )
            }

            Box(
                modifier = Modifier
                    .size(160.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .padding(8.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Receive pairing QR",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    LucideIcon(
                        iconRes = LucideIconRes.QrCode,
                        contentDescription = null,
                        tint = LanColors.BgCanvas,
                        size = 96.dp
                    )
                }
            }

            Text(
                text = if (localIp != null) "Local IP: $localIp:47822" else "Wi-Fi Direct Active · Ready to accept",
                style = TabularMetricStyle
            )
            StatusPill(
                label = "PIN $pin · Saved to Downloads/LanDropX",
                iconRes = LucideIconRes.ShieldCheck,
                accentColor = LanColors.AccentSuccess
            )
        }
    }
}

@Composable
private fun QuickSourceCard(
    title: String,
    iconRes: Int,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier,
        cornerRadius = 16.dp,
        borderColor = accent.copy(alpha = 0.35f),
        contentPadding = PaddingValues(12.dp),
        onClick = onClick
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                LucideIcon(
                    iconRes = iconRes,
                    contentDescription = title,
                    tint = accent,
                    size = 18.dp
                )
            }
            Text(
                text = title,
                style = LanTypography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun OpaqueModalContainer(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    val modalShape = RoundedCornerShape(24.dp)
    val modalSurface = LanColors.BgElevated.copy(alpha = 0.97f)
    val modalBorder = Color(0x2AFFFFFF)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.74f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            Column(
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clip(modalShape)
                    .background(modalSurface, modalShape)
                    .border(width = 1.dp, color = modalBorder, shape = modalShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
fun WifiRequiredDialog(
    statusLabel: String,
    needsRouterForLaptop: Boolean = false,
    onTurnOnWifi: () -> Unit,
    onDismiss: () -> Unit
) {
    val primaryActionShape = RoundedCornerShape(16.dp)

    OpaqueModalContainer(onDismiss = onDismiss) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(LanColors.AccentWarningGlow),
                contentAlignment = Alignment.Center
            ) {
                LucideIcon(
                    iconRes = if (needsRouterForLaptop) LucideIconRes.Wifi else LucideIconRes.WifiOff,
                    contentDescription = null,
                    tint = LanColors.AccentWarning,
                    size = 20.dp
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (needsRouterForLaptop) "Connect Wi-Fi for Laptop Mode" else "Wi-Fi Required",
                    style = LanTypography.headlineSmall.copy(fontSize = 18.sp, lineHeight = 23.sp),
                    maxLines = 2
                )
                Text(
                    text = statusLabel,
                    style = LanTypography.labelSmall,
                    color = LanColors.AccentWarning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Text(
            text = if (needsRouterForLaptop) {
                "Connect phone and laptop to the same Wi-Fi network so your laptop browser can open the transfer URL."
            } else {
                "Turn on Wi-Fi on both phones for direct offline transfer. No router or hotspot is needed."
            },
            style = LanTypography.bodyMedium,
            color = LanColors.TextSecondary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(primaryActionShape)
                .background(Color(0xFF0E2A3F), primaryActionShape)
                .border(1.dp, LanColors.AccentPrimary.copy(alpha = 0.50f), primaryActionShape)
                .clickable(onClick = onTurnOnWifi)
                .padding(vertical = 14.dp, horizontal = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LucideIcon(
                iconRes = LucideIconRes.Wifi,
                contentDescription = null,
                tint = LanColors.AccentPrimary,
                size = 18.dp
            )
            Spacer(modifier = Modifier.size(8.dp))
            Text(
                text = if (needsRouterForLaptop) "Choose Wi-Fi Network" else "Turn On Wi-Fi",
                style = LanTypography.titleMedium,
                color = LanColors.AccentPrimary,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(
                label = "Cancel",
                iconRes = LucideIconRes.Close,
                accentColor = LanColors.TextSecondary,
                backgroundColor = Color(0xFF182234),
                borderColor = Color(0x30FFFFFF),
                onClick = onDismiss
            )
        }
    }
}

@Composable
fun PeerActionDialog(
    peer: PeerDevice,
    resumableFileName: String?,
    resumableRemainingCount: Int,
    resumableTotalBytes: Long,
    onResumeTransfer: () -> Unit,
    onPickNewFiles: () -> Unit,
    onForgetDevice: () -> Unit,
    onDismiss: () -> Unit
) {
    val actionShape = RoundedCornerShape(16.dp)
    val hasResume = !resumableFileName.isNullOrBlank() && resumableRemainingCount > 0

    OpaqueModalContainer(onDismiss = onDismiss) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (peer.isOnline) LanColors.AccentSuccessGlow else LanColors.AccentPrimaryGlow),
                contentAlignment = Alignment.Center
            ) {
                LucideIcon(
                    iconRes = if (peer.isTrusted) LucideIconRes.ShieldCheck else LucideIconRes.Smartphone,
                    contentDescription = null,
                    tint = if (peer.isOnline) LanColors.AccentSuccess else LanColors.AccentPrimary,
                    size = 20.dp
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = peer.name,
                    style = LanTypography.headlineSmall.copy(fontSize = 18.sp, lineHeight = 23.sp),
                    maxLines = 2
                )
                Text(
                    text = when {
                        peer.isTrusted && peer.isOnline -> "Trusted · Ready"
                        peer.isTrusted -> "Trusted · Saved"
                        peer.isOnline -> "Nearby"
                        else -> "Offline"
                    },
                    style = LanTypography.labelSmall,
                    color = if (peer.isOnline) LanColors.AccentSuccess else LanColors.AccentPrimary,
                    maxLines = 1
                )
            }
        }

        if (hasResume) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(actionShape)
                    .background(Color(0xFF1A2233), actionShape)
                    .border(1.dp, LanColors.AccentWarning.copy(alpha = 0.40f), actionShape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Incomplete transfer saved",
                    style = LanTypography.labelMedium,
                    color = LanColors.AccentWarning
                )
                Text(
                    text = if (resumableRemainingCount > 1) {
                        "$resumableFileName + ${resumableRemainingCount - 1} more (${Formatters.formatBytes(resumableTotalBytes)})"
                    } else {
                        "$resumableFileName (${Formatters.formatBytes(resumableTotalBytes)})"
                    },
                    style = LanTypography.bodyMedium,
                    color = LanColors.TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(actionShape)
                    .background(Color(0xFF0E2F26), actionShape)
                    .border(1.dp, LanColors.AccentSuccess.copy(alpha = 0.55f), actionShape)
                    .clickable(onClick = onResumeTransfer)
                    .padding(vertical = 14.dp, horizontal = 16.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LucideIcon(
                    iconRes = LucideIconRes.RefreshCw,
                    contentDescription = null,
                    tint = LanColors.AccentSuccess,
                    size = 18.dp
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = "Resume Transfer",
                    style = LanTypography.titleMedium,
                    color = LanColors.AccentSuccess,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(actionShape)
                .background(Color(0xFF0E2A3F), actionShape)
                .border(1.dp, LanColors.AccentPrimary.copy(alpha = 0.50f), actionShape)
                .clickable(onClick = onPickNewFiles)
                .padding(vertical = 14.dp, horizontal = 16.dp),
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
                text = if (hasResume) "Start New Transfer" else "Send Files or APKs",
                style = LanTypography.titleMedium,
                color = LanColors.AccentPrimary,
                maxLines = 1,
                softWrap = false
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (peer.isTrusted) {
                StatusPill(
                    label = "Remove Device",
                    iconRes = LucideIconRes.Close,
                    accentColor = LanColors.AccentDanger,
                    backgroundColor = Color(0xFF28151B),
                    borderColor = LanColors.AccentDanger.copy(alpha = 0.45f),
                    onClick = onForgetDevice
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            StatusPill(
                label = "Close",
                iconRes = LucideIconRes.Close,
                accentColor = LanColors.TextSecondary,
                backgroundColor = Color(0xFF182234),
                borderColor = Color(0x30FFFFFF),
                onClick = onDismiss
            )
        }
    }
}
