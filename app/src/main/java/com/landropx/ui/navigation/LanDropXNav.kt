package com.landropx.ui.navigation

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.landropx.ui.components.LiquidGlassBackground
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.screens.ActiveTransferScreen
import com.landropx.ui.screens.ApkPickerSheet
import com.landropx.ui.screens.HomeHubScreen
import com.landropx.ui.screens.LaptopBrowserSheet
import com.landropx.ui.screens.PeerConnectSheet
import com.landropx.ui.screens.QrScannerSheet
import com.landropx.ui.screens.ReceiveListeningSheet
import com.landropx.ui.screens.SendOptionsSheet
import com.landropx.ui.screens.SmartTextScreen
import com.landropx.ui.screens.TransferCompleteScreen
import com.landropx.ui.theme.LanColors

@Composable
fun LanDropXRoot(viewModel: MainViewModel) {
    val destination by viewModel.destination.collectAsState()
    val activeSheet by viewModel.activeSheet.collectAsState()
    val linkStatus by viewModel.linkStatus.collectAsState()
    val discoveredPeers by viewModel.discoveredPeers.collectAsState()
    val discoveryMode by viewModel.discoveryMode.collectAsState()
    val pendingFiles by viewModel.pendingFiles.collectAsState()
    val targetPeer by viewModel.targetPeer.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val browserServer by viewModel.browserServer.collectAsState()
    val activeTransfer by viewModel.activeTransfer.collectAsState()
    val lastSummary by viewModel.lastSummary.collectAsState()
    val smartTextNotes by viewModel.smartTextNotes.collectAsState()
    val receivePairingUri by viewModel.receivePairingUri.collectAsState()
    val noticeBanner by viewModel.noticeBanner.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.onHomeEntered()
    }

    var pendingPermissionAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.addPickedUris(uris)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        val action = pendingPermissionAction
        pendingPermissionAction = null
        action?.invoke()
    }

    fun runWithContextualPermissions(includeDiscovery: Boolean, action: () -> Unit) {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
                if (includeDiscovery) add(Manifest.permission.NEARBY_WIFI_DEVICES)
            } else if (includeDiscovery) {
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                }
            }
        }
        if (perms.isEmpty()) {
            action()
        } else {
            pendingPermissionAction = action
            permissionLauncher.launch(perms.toTypedArray())
        }
    }

    BackHandler(enabled = activeSheet != ActiveSheet.NONE || destination != AppDestination.HOME) {
        viewModel.handleBack()
    }

    LiquidGlassBackground {
        val safeModifier = Modifier.safeDrawingPadding()

        Box(modifier = Modifier.fillMaxSize()) {
            when (destination) {
                AppDestination.HOME -> HomeHubScreen(
                    linkStatus = linkStatus,
                    trustedDevices = discoveredPeers,
                    latestNote = smartTextNotes.firstOrNull(),
                    isBrowserServerRunning = browserServer.isRunning,
                    onRefreshNetwork = viewModel::refreshNetwork,
                    onToggleBrowserSheet = {
                        runWithContextualPermissions(includeDiscovery = false) {
                            viewModel.openBrowserSheet()
                        }
                    },
                    onSendClick = {
                        runWithContextualPermissions(includeDiscovery = true) {
                            viewModel.openSendSheet()
                        }
                    },
                    onReceiveClick = {
                        runWithContextualPermissions(includeDiscovery = true) {
                            viewModel.startReceiving()
                        }
                    },
                    onTrustedDeviceClick = { peer ->
                        if (pendingFiles.isEmpty()) {
                            runWithContextualPermissions(includeDiscovery = true) {
                                viewModel.openSendSheet(preselectedPeer = peer)
                            }
                        } else {
                            viewModel.sendToDiscoveredPeer(peer)
                        }
                    },
                    onForgetTrustedDevice = viewModel::forgetTrustedDevice,
                    onOpenSmartText = viewModel::openSmartText,
                    modifier = safeModifier
                )

                AppDestination.ACTIVE_TRANSFER -> ActiveTransferScreen(
                    state = activeTransfer,
                    onCancel = viewModel::cancelActiveTransfer,
                    modifier = safeModifier
                )

                AppDestination.TRANSFER_COMPLETE -> TransferCompleteScreen(
                    summary = lastSummary,
                    adSlotProvider = viewModel.adSlotProvider,
                    onSendMore = viewModel::sendMore,
                    onDone = viewModel::navigateHome,
                    modifier = safeModifier
                )

                AppDestination.SMART_TEXT -> SmartTextScreen(
                    notes = smartTextNotes,
                    onlinePeers = discoveredPeers.filter { it.isOnline },
                    onSendNote = viewModel::sendSmartText,
                    onBack = viewModel::navigateHome,
                    modifier = safeModifier
                )
            }

            val notice = noticeBanner
            if (notice != null && destination != AppDestination.ACTIVE_TRANSFER) {
                StatusPill(
                    label = notice,
                    iconRes = LucideIconRes.AlertTriangle,
                    accentColor = LanColors.AccentWarning,
                    backgroundColor = LanColors.BgElevated,
                    borderColor = LanColors.AccentWarning.copy(alpha = 0.4f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .safeDrawingPadding()
                        .padding(bottom = 18.dp, start = 20.dp, end = 20.dp)
                )
            }
        }

        when (activeSheet) {
            ActiveSheet.LAPTOP_BROWSER -> LaptopBrowserSheet(
                serverState = browserServer,
                sharedFileCount = pendingFiles.size,
                onToggleServer = viewModel::toggleBrowserServer,
                onAddSharedFiles = { filePickerLauncher.launch(arrayOf("*/*")) },
                onDismiss = viewModel::closeSheet
            )

            ActiveSheet.SEND_OPTIONS -> SendOptionsSheet(
                pendingFiles = pendingFiles,
                targetPeer = targetPeer,
                onClearTargetPeer = viewModel::clearTargetPeer,
                onPickDocuments = { filePickerLauncher.launch(arrayOf("*/*")) },
                onPickInstalledApps = viewModel::openApkPicker,
                onOpenSmartText = viewModel::openSmartText,
                onRemoveFile = viewModel::removePendingFile,
                onContinueToPeers = viewModel::continueFromSendOptions,
                onShareInLaptopMode = viewModel::shareInLaptopMode,
                onDismiss = viewModel::closeSheet
            )

            ActiveSheet.APK_PICKER -> ApkPickerSheet(
                apps = installedApps,
                onSelectApp = viewModel::addInstalledApk,
                onDismiss = viewModel::openSendSheet
            )

            ActiveSheet.PEER_CONNECT -> PeerConnectSheet(
                peers = discoveredPeers,
                discoveryMode = discoveryMode,
                onSelectPeer = viewModel::sendToDiscoveredPeer,
                onManualConnect = viewModel::sendToManualInput,
                onScanQr = viewModel::openQrScanner,
                onRefreshDiscovery = viewModel::openPeerConnect,
                onDismiss = viewModel::closeSheet
            )

            ActiveSheet.QR_SCANNER -> QrScannerSheet(
                onQrScanned = viewModel::onQrScanned,
                onFallbackToManual = viewModel::openPeerConnect,
                onDismiss = viewModel::openPeerConnect
            )

            ActiveSheet.RECEIVE_LISTENING -> ReceiveListeningSheet(
                localIp = linkStatus.localIp,
                pairingUri = receivePairingUri,
                pin = viewModel.sessionPin,
                discoveryMode = discoveryMode,
                onStopReceiving = viewModel::stopReceiving,
                onDismiss = viewModel::closeSheet
            )

            ActiveSheet.NONE -> Unit
        }
    }
}
