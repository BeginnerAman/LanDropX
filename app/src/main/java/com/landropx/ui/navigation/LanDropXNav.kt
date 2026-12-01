package com.landropx.ui.navigation

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.landropx.ui.components.LiquidGlassBackground
import com.landropx.ui.components.LucideIconRes
import com.landropx.ui.components.StatusPill
import com.landropx.ui.screens.ActiveTransferScreen
import com.landropx.ui.screens.ApkPickerSheet
import com.landropx.ui.screens.HomeHubScreen
import com.landropx.ui.screens.LaptopBrowserSheet
import com.landropx.ui.screens.PeerActionDialog
import com.landropx.ui.screens.PeerConnectSheet
import com.landropx.ui.screens.QrScannerSheet
import com.landropx.ui.screens.ReceiveListeningSheet
import com.landropx.ui.screens.SendOptionsSheet
import com.landropx.ui.screens.SmartTextScreen
import com.landropx.ui.screens.TransferCompleteScreen
import com.landropx.ui.screens.WifiRequiredDialog
import com.landropx.ui.theme.LanColors

@Composable
fun LanDropXRoot(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val destination by viewModel.destination.collectAsState()
    val activeSheet by viewModel.activeSheet.collectAsState()
    val networkState by viewModel.networkState.collectAsState()
    val linkStatus by viewModel.linkStatus.collectAsState()
    val discoveredPeers by viewModel.discoveredPeers.collectAsState()
    val discoveryMode by viewModel.discoveryMode.collectAsState()
    val pendingFiles by viewModel.pendingFiles.collectAsState()
    val resumableSessions by viewModel.resumableSessions.collectAsState()
    val targetPeer by viewModel.targetPeer.collectAsState()
    val installedApps by viewModel.installedApps.collectAsState()
    val browserServer by viewModel.browserServer.collectAsState()
    val activeTransfer by viewModel.activeTransfer.collectAsState()
    val lastSummary by viewModel.lastSummary.collectAsState()
    val smartTextNotes by viewModel.smartTextNotes.collectAsState()
    val receivePairingUri by viewModel.receivePairingUri.collectAsState()
    val noticeBanner by viewModel.noticeBanner.collectAsState()
    val showWifiRequiredDialog by viewModel.showWifiRequiredDialog.collectAsState()
    val selectedPeerForAction by viewModel.selectedPeerForAction.collectAsState()

    LaunchedEffect(Unit) {
        viewModel.onHomeEntered()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.onAppResumed()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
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

    fun openWifiPanelOrSettings() {
        val launchedPanel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                context.startActivity(Intent(Settings.Panel.ACTION_WIFI))
            }.isSuccess
        } else {
            false
        }
        if (!launchedPanel) {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
            }
        }
    }

    val hotspotSettingsIntent = remember(context) { resolveHotspotSettingsIntent(context) }

    fun openHotspotSettings() {
        val target = hotspotSettingsIntent ?: Intent(Settings.ACTION_WIRELESS_SETTINGS)
        runCatching { context.startActivity(target) }.onFailure {
            runCatching { context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        }
    }

    BackHandler(
        enabled = selectedPeerForAction != null ||
            showWifiRequiredDialog ||
            activeSheet != ActiveSheet.NONE ||
            destination != AppDestination.HOME
    ) {
        viewModel.handleBack()
    }

    LiquidGlassBackground {
        val safeModifier = Modifier.safeDrawingPadding()

        Box(modifier = Modifier.fillMaxSize()) {
            when (destination) {
                AppDestination.HOME -> HomeHubScreen(
                    linkStatus = linkStatus,
                    trustedDevices = discoveredPeers,
                    resumablePeerIds = resumableSessions.keys,
                    latestNote = smartTextNotes.firstOrNull(),
                    isBrowserServerRunning = browserServer.isRunning,
                    onRefreshNetwork = viewModel::refreshNetwork,
                    onToggleBrowserSheet = {
                        viewModel.requireNetworkThen {
                            runWithContextualPermissions(includeDiscovery = false) {
                                viewModel.openBrowserSheet()
                            }
                        }
                    },
                    onSendClick = {
                        viewModel.requireNetworkThen {
                            runWithContextualPermissions(includeDiscovery = true) {
                                viewModel.openSendSheet()
                            }
                        }
                    },
                    onReceiveClick = {
                        viewModel.requireNetworkThen {
                            runWithContextualPermissions(includeDiscovery = true) {
                                viewModel.startReceiving()
                            }
                        }
                    },
                    onTrustedDeviceClick = { peer ->
                        viewModel.requireNetworkThen {
                            runWithContextualPermissions(includeDiscovery = true) {
                                viewModel.onHomePeerClick(peer)
                            }
                        }
                    },
                    onTrustedDeviceLongClick = viewModel::onHomePeerLongClick,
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

        if (showWifiRequiredDialog) {
            WifiRequiredDialog(
                statusLabel = linkStatus.label,
                isConnecting = networkState.isWifiEnabled && !networkState.isReadyForTransfer,
                showHotspotButton = hotspotSettingsIntent != null,
                onTurnOnWifi = ::openWifiPanelOrSettings,
                onOpenHotspotSettings = ::openHotspotSettings,
                onDismiss = viewModel::dismissWifiPrompt
            )
        }

        val actionPeer = selectedPeerForAction
        if (actionPeer != null) {
            val resumeSession = resumableSessions[actionPeer.deviceId]
            PeerActionDialog(
                peer = actionPeer,
                resumableFileName = resumeSession?.remainingFiles?.firstOrNull()?.name,
                resumableRemainingCount = resumeSession?.remainingFiles?.size ?: 0,
                resumableTotalBytes = resumeSession?.totalBytes ?: 0L,
                onResumeTransfer = { viewModel.resumePeerTransfer(actionPeer) },
                onPickNewFiles = {
                    runWithContextualPermissions(includeDiscovery = true) {
                        viewModel.startNewTransferForPeer(actionPeer)
                    }
                },
                onForgetDevice = { viewModel.forgetTrustedDevice(actionPeer) },
                onDismiss = viewModel::dismissPeerActionDialog
            )
        }

        when (activeSheet) {
            ActiveSheet.LAPTOP_BROWSER -> LaptopBrowserSheet(
                serverState = browserServer,
                sharedFileCount = pendingFiles.size,
                onToggleServer = viewModel::toggleBrowserServer,
                onScanLaptopQr = viewModel::openLaptopQrScanner,
                onAddSharedFiles = { filePickerLauncher.launch(arrayOf("*/*")) },
                onDismiss = viewModel::closeSheet
            )

            ActiveSheet.LAPTOP_QR_SCANNER -> QrScannerSheet(
                onQrScanned = viewModel::onLaptopQrScanned,
                onFallbackToManual = viewModel::openBrowserSheet,
                onDismiss = viewModel::openBrowserSheet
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

private fun resolveHotspotSettingsIntent(context: Context): Intent? {
    val pm = context.packageManager
    val candidates = listOf(
        Intent("android.settings.TETHER_SETTINGS"),
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
    )
    return candidates.firstOrNull { it.resolveActivity(pm) != null }
}
