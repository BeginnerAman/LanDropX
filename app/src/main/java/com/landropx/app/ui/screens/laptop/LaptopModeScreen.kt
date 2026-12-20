package com.landropx.app.ui.screens.laptop

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.landropx.app.R
import com.landropx.app.core.network.LocalNetworkState
import com.landropx.app.core.storage.ActionLaunchOutcome
import com.landropx.app.core.storage.AppIconLruCache
import com.landropx.app.core.storage.OutgoingPayloadItem
import com.landropx.app.core.storage.PayloadCategory
import com.landropx.app.core.storage.ReceivedActionLauncher
import com.landropx.app.core.transfer.ReceivedFileResult
import com.landropx.app.core.transfer.TransferFormatters
import com.landropx.app.ui.components.AsyncMediaThumb
import com.landropx.app.ui.components.FlatGlassListRow
import com.landropx.app.ui.components.GlassCard
import com.landropx.app.ui.components.LiquidGlassBackground
import com.landropx.app.ui.components.TintedActionDefaults
import com.landropx.app.ui.screens.connect.QrScannerView
import com.landropx.app.ui.screens.picker.categoryIconRes
import com.landropx.app.ui.theme.LanDropColors
import com.landropx.app.ui.theme.TabularNumeralStyle

private val PillShape = RoundedCornerShape(14.dp)
private val ActionChipShape = RoundedCornerShape(12.dp)
private val FullPillShape = RoundedCornerShape(999.dp)
private val ScannerFrameShape = RoundedCornerShape(18.dp)
private val RowInnerModifier = Modifier
    .fillMaxWidth()
    .padding(horizontal = 12.dp, vertical = 10.dp)

@Composable
fun LaptopModeScreen(
    state: LaptopModeUiState,
    iconCache: AppIconLruCache,
    onEnsureStarted: () -> Unit,
    onStopAndBack: () -> Unit,
    onTogglePairing: (Boolean) -> Unit,
    onOpenScanner: () -> Unit,
    onCloseScanner: () -> Unit,
    onQrScanned: (rawQr: String, approvedMsg: String, invalidMsg: String) -> Unit,
    onApprovePending: () -> Unit,
    onAddSharedUris: (List<Uri>) -> Unit,
    onClearShared: () -> Unit,
    onCancelActiveTransfer: () -> Unit,
    onFeedback: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val server = state.serverState
    val thumbPx = with(LocalDensity.current) { 40.dp.roundToPx() }

    val approvedMsg = stringResource(R.string.laptop_qr_approved_feedback)
    val invalidMsg = stringResource(R.string.laptop_qr_invalid_feedback)
    val copiedMsg = stringResource(R.string.connect_copied)
    val installPermHint = stringResource(R.string.outcome_install_perm_hint)
    val noViewerHint = stringResource(R.string.outcome_no_viewer_hint)
    val missingHint = stringResource(R.string.outcome_file_missing_hint)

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
        if (granted) onOpenScanner()
    }

    val addFilesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onAddSharedUris(uris)
    }

    LaunchedEffect(state.networkState) {
        if (state.networkState is LocalNetworkState.Ready) {
            onEnsureStarted()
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
                    .widthIn(max = 580.dp)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    IconButton(onClick = onStopAndBack) {
                        Icon(
                            painter = painterResource(R.drawable.ic_lucide_arrow_left),
                            contentDescription = stringResource(R.string.action_back),
                            tint = LanDropColors.TextPrimary,
                        )
                    }
                    Text(
                        text = stringResource(R.string.laptop_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                if (state.isScanningLaptopQr) {
                    LaptopQrScannerCard(
                        hasCameraPermission = hasCameraPerm,
                        onRequestPermission = { cameraPermLauncher.launch(Manifest.permission.CAMERA) },
                        onQrDetected = { raw -> onQrScanned(raw, approvedMsg, invalidMsg) },
                        onCameraUnavailable = { err ->
                            onCloseScanner()
                            onFeedback(err, true)
                        },
                        onClose = onCloseScanner,
                    )
                    return@Column
                }

                // Server URL & Pairing Card (progressive disclosure for minimal clutter)
                GlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(
                                        if (server.isRunning) LanDropColors.AccentSuccess else LanDropColors.AccentWarning,
                                        CircleShape,
                                    ),
                            )
                            Text(
                                text = stringResource(
                                    if (server.isRunning) R.string.laptop_status_running else R.string.laptop_status_stopped,
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = LanDropColors.TextPrimary,
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(PillShape)
                                .background(LanDropColors.CanvasBg, PillShape)
                                .border(BorderStroke(1.dp, LanDropColors.GlassBorder), PillShape)
                                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = server.serverUrl.ifBlank { "http://..." },
                                style = MaterialTheme.typography.titleMedium.merge(TabularNumeralStyle),
                                color = LanDropColors.AccentPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                onClick = {
                                    if (server.serverUrl.isNotBlank()) {
                                        copyUrlToClipboard(context, server.serverUrl)
                                        onFeedback("$copiedMsg: ${server.serverUrl}", false)
                                    }
                                },
                                enabled = server.serverUrl.isNotBlank(),
                                shape = ActionChipShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                modifier = Modifier.height(34.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = LanDropColors.GlassElevated,
                                    contentColor = LanDropColors.TextPrimary,
                                ),
                                border = BorderStroke(1.dp, LanDropColors.GlassElevatedBorder),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_copy),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(modifier = Modifier.size(5.dp))
                                Text(
                                    text = stringResource(R.string.laptop_copy_url),
                                    style = MaterialTheme.typography.labelMedium,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        Text(
                            text = stringResource(R.string.laptop_open_browser_hint),
                            style = MaterialTheme.typography.labelMedium,
                            color = LanDropColors.TextMuted,
                        )

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(LanDropColors.GlassBorder),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text(
                                    text = stringResource(R.string.laptop_require_pairing),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.TextPrimary,
                                )
                                Text(
                                    text = stringResource(R.string.laptop_qr_hint),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LanDropColors.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = server.pairingRequired,
                                onCheckedChange = onTogglePairing,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = LanDropColors.CanvasBg,
                                    checkedTrackColor = LanDropColors.AccentPrimary,
                                ),
                            )
                        }

                        if (server.pairingRequired) {
                            Button(
                                onClick = {
                                    if (hasCameraPerm) {
                                        onOpenScanner()
                                    } else {
                                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                                shape = PillShape,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                colors = TintedActionDefaults.primaryColors(),
                                border = TintedActionDefaults.primaryBorder(),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_lucide_scan_line),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = stringResource(R.string.laptop_scan_qr),
                                    style = MaterialTheme.typography.labelLarge,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                        }

                        if (server.pairingRequired && server.pendingPairingTokens.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ActionChipShape)
                                    .background(LanDropColors.AccentWarningSubtle, ActionChipShape)
                                    .border(BorderStroke(1.dp, LanDropColors.AccentWarning.copy(alpha = 0.45f)), ActionChipShape)
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = stringResource(
                                        R.string.laptop_pending_browsers,
                                        server.pendingPairingTokens.size,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = LanDropColors.AccentWarning,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(FullPillShape)
                                        .background(LanDropColors.AccentWarningSubtle, FullPillShape)
                                        .border(BorderStroke(1.dp, LanDropColors.AccentWarning.copy(alpha = 0.4f)), FullPillShape)
                                        .clickable(onClick = onApprovePending)
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text(
                                        text = stringResource(R.string.laptop_allow_browser),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = LanDropColors.AccentWarning,
                                    )
                                }
                            }
                        }
                    }
                }

                if (state.feedbackMessage != null) {
                    val accent = if (state.isErrorFeedback) LanDropColors.AccentDanger else LanDropColors.AccentSuccess
                    Text(
                        text = state.feedbackMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }

                // Active HTTP Upload / Download Transfer Progress Card with Instant Cancel
                server.activeTransfer?.let { active ->
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        borderColor = LanDropColors.AccentPrimary.copy(alpha = 0.45f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(
                                        if (active.isUploadToPhone) {
                                            R.string.laptop_uploading_label
                                        } else {
                                            R.string.laptop_downloading_label
                                        },
                                    ),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = LanDropColors.AccentPrimary,
                                )
                                Text(
                                    text = active.formattedSpeed,
                                    style = MaterialTheme.typography.labelLarge.merge(TabularNumeralStyle),
                                    color = LanDropColors.AccentSuccess,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Text(
                                text = active.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val frac = if (active.totalBytes > 0L) {
                                (active.bytesTransferred.toFloat() / active.totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0.5f
                            }
                            LinearProgressIndicator(
                                progress = { frac },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(FullPillShape),
                                color = LanDropColors.AccentPrimary,
                                trackColor = LanDropColors.CanvasBg,
                                strokeCap = StrokeCap.Round,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = active.formattedProgress,
                                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                                    color = LanDropColors.TextSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                OutlinedButton(
                                    onClick = onCancelActiveTransfer,
                                    shape = ActionChipShape,
                                    border = BorderStroke(1.dp, LanDropColors.AccentDanger.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp),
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
                }

                // Single LazyColumn hosting both Shared-to-Laptop & Received-from-Laptop lists
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 10.dp),
                ) {
                    item(key = "shared_header", contentType = "section_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.laptop_shared_files_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (server.offeredFiles.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = onClearShared,
                                        shape = ActionChipShape,
                                        border = BorderStroke(1.dp, LanDropColors.GlassBorder),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.laptop_clear_files),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LanDropColors.TextSecondary,
                                        )
                                    }
                                }
                                OutlinedButton(
                                    onClick = { addFilesLauncher.launch(arrayOf("*/*")) },
                                    shape = ActionChipShape,
                                    border = BorderStroke(1.dp, LanDropColors.AccentPrimary.copy(alpha = 0.45f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp),
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_lucide_plus),
                                        contentDescription = null,
                                        tint = LanDropColors.AccentPrimary,
                                        modifier = Modifier.size(14.dp),
                                    )
                                    Spacer(modifier = Modifier.size(4.dp))
                                    Text(
                                        text = stringResource(R.string.laptop_add_files),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = LanDropColors.AccentPrimary,
                                    )
                                }
                            }
                        }
                    }

                    if (server.offeredFiles.isEmpty()) {
                        item(key = "shared_empty", contentType = "empty_hint") {
                            FlatGlassListRow(compact = true) {
                                Row(
                                    modifier = RowInnerModifier,
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .background(LanDropColors.CanvasBg, ActionChipShape)
                                            .border(BorderStroke(1.dp, LanDropColors.GlassBorder), ActionChipShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_lucide_folder_open),
                                            contentDescription = null,
                                            tint = LanDropColors.TextMuted,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.laptop_no_shared_files_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = LanDropColors.TextPrimary,
                                        )
                                        Text(
                                            text = stringResource(R.string.laptop_no_shared_files),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = LanDropColors.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        items(
                            items = server.offeredFiles,
                            key = { "offered:${it.id}" },
                            contentType = { "offered_item" },
                        ) { offered ->
                            LaptopOfferedRow(offered = offered, iconCache = iconCache, thumbPx = thumbPx)
                        }
                    }

                    if (server.receivedUploads.isNotEmpty()) {
                        item(key = "received_header", contentType = "section_header") {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.laptop_received_title),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }

                        items(
                            items = server.receivedUploads,
                            key = { "uploaded:${it.fileId}:${it.name}" },
                            contentType = { "uploaded_item" },
                        ) { received ->
                            LaptopReceivedRow(
                                item = received,
                                iconCache = iconCache,
                                thumbPx = thumbPx,
                                onOpenOrInstall = {
                                    when (ReceivedActionLauncher.openOrInstall(context, received)) {
                                        ActionLaunchOutcome.OPENED -> Unit
                                        ActionLaunchOutcome.NEEDS_INSTALL_PERMISSION ->
                                            onFeedback(installPermHint, true)
                                        ActionLaunchOutcome.NO_VIEWER_APP ->
                                            onFeedback(noViewerHint, true)
                                        ActionLaunchOutcome.FILE_UNAVAILABLE ->
                                            onFeedback(missingHint, true)
                                    }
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
private fun LaptopQrScannerCard(
    hasCameraPermission: Boolean,
    onRequestPermission: () -> Unit,
    onQrDetected: (String) -> Unit,
    onCameraUnavailable: (String) -> Unit,
    onClose: () -> Unit,
) {
    GlassCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(R.string.laptop_qr_scan_title),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(R.string.laptop_qr_scan_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = LanDropColors.TextSecondary,
            )

            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(ScannerFrameShape)
                        .border(BorderStroke(1.5.dp, LanDropColors.AccentPrimary), ScannerFrameShape),
                ) {
                    QrScannerView(
                        modifier = Modifier.fillMaxSize(),
                        onQrCodeDetected = onQrDetected,
                        onCameraUnavailable = onCameraUnavailable,
                    )
                }
            } else {
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier.fillMaxWidth(),
                    shape = PillShape,
                    colors = TintedActionDefaults.primaryColors(),
                    border = TintedActionDefaults.primaryBorder(),
                ) {
                    Text(text = stringResource(R.string.connect_grant_camera))
                }
            }

            OutlinedButton(
                onClick = onClose,
                modifier = Modifier.fillMaxWidth(),
                shape = PillShape,
                border = BorderStroke(1.dp, LanDropColors.GlassBorder),
            ) {
                Text(text = stringResource(R.string.action_cancel))
            }
        }
    }
}

@Composable
private fun LaptopOfferedRow(
    offered: OutgoingPayloadItem,
    iconCache: AppIconLruCache,
    thumbPx: Int,
) {
    val sizeLabel = remember(offered.sizeBytes) { TransferFormatters.formatBytes(offered.sizeBytes) }
    FlatGlassListRow(compact = true) {
        Row(
            modifier = RowInnerModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncMediaThumb(
                cacheId = offered.directFilePath ?: offered.sourceUriString,
                sourceUriString = offered.sourceUriString,
                directFilePath = offered.directFilePath,
                category = offered.category,
                iconCache = iconCache,
                targetPx = thumbPx,
                placeholderIconRes = categoryIconRes(offered.category),
                placeholderTint = LanDropColors.AccentPrimary,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = offered.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sizeLabel,
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                    color = LanDropColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun LaptopReceivedRow(
    item: ReceivedFileResult,
    iconCache: AppIconLruCache,
    thumbPx: Int,
    onOpenOrInstall: () -> Unit,
) {
    val isApk = item.category == PayloadCategory.APK
    val accentColor = if (isApk) LanDropColors.AccentPrimary else LanDropColors.AccentSuccess
    FlatGlassListRow(compact = true) {
        Row(
            modifier = RowInnerModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncMediaThumb(
                cacheId = item.directFilePath ?: item.uriString ?: "${item.fileId}:${item.name}",
                sourceUriString = item.uriString,
                directFilePath = item.directFilePath,
                category = item.category,
                iconCache = iconCache,
                targetPx = thumbPx,
                placeholderIconRes = categoryIconRes(item.category),
                placeholderTint = accentColor,
                useSuccessPlaceholderBg = !isApk,
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.formattedSize,
                    style = MaterialTheme.typography.labelMedium.merge(TabularNumeralStyle),
                    color = LanDropColors.TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(ActionChipShape)
                    .background(
                        if (isApk) LanDropColors.AccentPrimarySubtle else LanDropColors.AccentSuccessSubtle,
                        ActionChipShape,
                    )
                    .border(BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)), ActionChipShape)
                    .clickable(onClick = onOpenOrInstall)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(
                        if (isApk) R.string.outcome_action_install_apk else R.string.outcome_action_open,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = accentColor,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

private fun copyUrlToClipboard(context: Context, url: String) {
    runCatching {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("LanDropX Laptop URL", url))
    }
}
