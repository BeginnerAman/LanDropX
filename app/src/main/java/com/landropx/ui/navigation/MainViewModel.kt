package com.landropx.ui.navigation

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.landropx.data.ResumableSendSession
import com.landropx.data.TransferCoordinator
import com.landropx.data.TransferEvent
import com.landropx.di.AppContainer
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.BrowserServerState
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferSummary
import com.landropx.engine.network.LocalNetworkState
import com.landropx.platform.AdSlotProvider
import com.landropx.platform.discovery.DiscoveryMode
import com.landropx.platform.storage.InstalledAppEntry
import com.landropx.platform.storage.OutboundFile
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class AppDestination {
    HOME,
    ACTIVE_TRANSFER,
    TRANSFER_COMPLETE,
    SMART_TEXT
}

enum class ActiveSheet {
    NONE,
    LAPTOP_BROWSER,
    LAPTOP_QR_SCANNER,
    SEND_OPTIONS,
    APK_PICKER,
    PEER_CONNECT,
    QR_SCANNER,
    RECEIVE_LISTENING
}

class MainViewModel(
    private val coordinator: TransferCoordinator,
    val adSlotProvider: AdSlotProvider
) : ViewModel() {

    val networkState: StateFlow<LocalNetworkState> = coordinator.networkState
    val linkStatus: StateFlow<LocalLinkStatus> = coordinator.linkStatus
    val discoveredPeers: StateFlow<List<PeerDevice>> = coordinator.discoveredPeers
    val discoveryMode: StateFlow<DiscoveryMode> = coordinator.discoveryMode
    val pendingFiles: StateFlow<List<OutboundFile>> = coordinator.pendingOutboundFiles
    val resumableSessions: StateFlow<Map<String, ResumableSendSession>> = coordinator.resumableSessions
    val browserServer: StateFlow<BrowserServerState> = coordinator.browserServer
    val activeTransfer: StateFlow<ActiveTransferState> = coordinator.activeTransfer
    val lastSummary: StateFlow<TransferSummary> = coordinator.lastSummary
    val smartTextNotes: StateFlow<List<SmartTextNote>> = coordinator.smartTextNotes
    val receivePairingUri: StateFlow<String> = coordinator.receivePairingUri
    val sessionPin: String = coordinator.sessionPin

    private val _destination = MutableStateFlow(AppDestination.HOME)
    val destination: StateFlow<AppDestination> = _destination.asStateFlow()

    private val _activeSheet = MutableStateFlow(ActiveSheet.NONE)
    val activeSheet: StateFlow<ActiveSheet> = _activeSheet.asStateFlow()

    private val _targetPeer = MutableStateFlow<PeerDevice?>(null)
    val targetPeer: StateFlow<PeerDevice?> = _targetPeer.asStateFlow()

    private val _installedApps = MutableStateFlow<List<InstalledAppEntry>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppEntry>> = _installedApps.asStateFlow()

    private val _noticeBanner = MutableStateFlow<String?>(null)
    val noticeBanner: StateFlow<String?> = _noticeBanner.asStateFlow()

    private val _showWifiRequiredDialog = MutableStateFlow(false)
    val showWifiRequiredDialog: StateFlow<Boolean> = _showWifiRequiredDialog.asStateFlow()

    private val _wifiPromptRequiresLanIp = MutableStateFlow(false)
    val wifiPromptRequiresLanIp: StateFlow<Boolean> = _wifiPromptRequiresLanIp.asStateFlow()

    private val _selectedPeerForAction = MutableStateFlow<PeerDevice?>(null)
    val selectedPeerForAction: StateFlow<PeerDevice?> = _selectedPeerForAction.asStateFlow()

    private var pendingWifiAction: (() -> Unit)? = null

    init {
        viewModelScope.launch {
            coordinator.events.collect { event ->
                when (event) {
                    TransferEvent.NavigateToActiveTransfer -> {
                        _activeSheet.value = ActiveSheet.NONE
                        _destination.value = AppDestination.ACTIVE_TRANSFER
                    }
                    TransferEvent.NavigateToTransferComplete -> {
                        _activeSheet.value = ActiveSheet.NONE
                        _targetPeer.value = null
                        _destination.value = AppDestination.TRANSFER_COMPLETE
                    }
                    is TransferEvent.ShowNotice -> showNotice(event.message)
                }
            }
        }

        // Auto-dismiss Wi-Fi prompt and resume pending action the instant Wi-Fi becomes ready
        viewModelScope.launch {
            networkState.collect { state ->
                val satisfied = if (_wifiPromptRequiresLanIp.value) {
                    state.hasLocalNetworkIp
                } else {
                    state.isReadyForTransfer
                }
                if (satisfied && _showWifiRequiredDialog.value) {
                    _showWifiRequiredDialog.value = false
                    _wifiPromptRequiresLanIp.value = false
                    val action = pendingWifiAction
                    pendingWifiAction = null
                    action?.invoke()
                }
            }
        }
    }

    fun onHomeEntered() {
        coordinator.startPassiveAutoDiscoveryIfPermitted()
    }

    fun onAppResumed() {
        coordinator.onAppResumed()
    }

    fun refreshNetwork() {
        coordinator.startPassiveAutoDiscoveryIfPermitted()
    }

    fun dismissWifiPrompt() {
        _showWifiRequiredDialog.value = false
        _wifiPromptRequiresLanIp.value = false
        pendingWifiAction = null
    }

    fun requireNetworkThen(action: () -> Unit) {
        coordinator.refreshNetwork()
        if (networkState.value.isReadyForTransfer) {
            action()
        } else {
            _wifiPromptRequiresLanIp.value = false
            pendingWifiAction = action
            _showWifiRequiredDialog.value = true
        }
    }

    private fun requireLanIpForLaptopThen(action: () -> Unit) {
        coordinator.refreshNetwork()
        if (networkState.value.hasLocalNetworkIp) {
            action()
        } else {
            _wifiPromptRequiresLanIp.value = true
            pendingWifiAction = action
            _showWifiRequiredDialog.value = true
        }
    }

    fun openBrowserSheet() {
        requireLanIpForLaptopThen {
            if (!browserServer.value.isRunning) {
                coordinator.toggleBrowserServer(true)
            }
            _activeSheet.value = ActiveSheet.LAPTOP_BROWSER
        }
    }

    fun openLaptopQrScanner() {
        _activeSheet.value = ActiveSheet.LAPTOP_QR_SCANNER
    }

    fun onLaptopQrScanned(raw: String) {
        coordinator.approveScannedLaptopQr(raw)
        _activeSheet.value = ActiveSheet.LAPTOP_BROWSER
    }

    fun openSendSheet(preselectedPeer: PeerDevice? = null) {
        requireNetworkThen {
            if (preselectedPeer != null) {
                _targetPeer.value = preselectedPeer
            }
            _activeSheet.value = ActiveSheet.SEND_OPTIONS
        }
    }

    fun clearTargetPeer() {
        _targetPeer.value = null
    }

    fun continueFromSendOptions() {
        val target = _targetPeer.value
        if (target != null) {
            coordinator.sendToDiscoveredPeer(target)
        } else {
            openPeerConnect()
        }
    }

    fun openApkPicker() {
        _activeSheet.value = ActiveSheet.APK_PICKER
        coordinator.loadInstalledApps { apps ->
            _installedApps.value = apps
        }
    }

    fun openPeerConnect() {
        coordinator.startPeerBrowsing()
        _activeSheet.value = ActiveSheet.PEER_CONNECT
    }

    fun openQrScanner() {
        _activeSheet.value = ActiveSheet.QR_SCANNER
    }

    fun onQrScanned(raw: String) {
        _activeSheet.value = ActiveSheet.PEER_CONNECT
        coordinator.sendToManualInput(raw)
    }

    fun startReceiving() {
        requireNetworkThen {
            coordinator.startReceiving()
            _activeSheet.value = ActiveSheet.RECEIVE_LISTENING
        }
    }

    fun stopReceiving() {
        coordinator.stopReceiving()
        _activeSheet.value = ActiveSheet.NONE
    }

    fun closeSheet() {
        if (_activeSheet.value == ActiveSheet.RECEIVE_LISTENING) {
            coordinator.stopReceiving()
        }
        _activeSheet.value = ActiveSheet.NONE
    }

    fun toggleBrowserServer(enable: Boolean) {
        coordinator.toggleBrowserServer(enable)
    }

    fun addPickedUris(uris: List<Uri>) {
        coordinator.addPickedUris(uris)
    }

    fun addInstalledApk(entry: InstalledAppEntry) {
        coordinator.addInstalledApk(entry)
        _activeSheet.value = ActiveSheet.SEND_OPTIONS
    }

    fun removePendingFile(id: String) {
        coordinator.removePendingFile(id)
    }

    fun shareInLaptopMode() {
        openBrowserSheet()
    }

    fun sendToDiscoveredPeer(peer: PeerDevice) {
        requireNetworkThen {
            coordinator.sendToDiscoveredPeer(peer)
        }
    }

    fun onHomePeerClick(peer: PeerDevice) {
        requireNetworkThen {
            if (resumableSessions.value.containsKey(peer.deviceId)) {
                _selectedPeerForAction.value = peer
            } else {
                openSendSheet(preselectedPeer = peer)
            }
        }
    }

    fun onHomePeerLongClick(peer: PeerDevice) {
        _selectedPeerForAction.value = peer
    }

    fun dismissPeerActionDialog() {
        _selectedPeerForAction.value = null
    }

    fun resumePeerTransfer(peer: PeerDevice) {
        _selectedPeerForAction.value = null
        requireNetworkThen {
            coordinator.resumeTransferForPeer(peer)
        }
    }

    fun startNewTransferForPeer(peer: PeerDevice) {
        _selectedPeerForAction.value = null
        coordinator.clearResumableSession(peer.deviceId)
        coordinator.clearPendingOutboundFiles()
        openSendSheet(preselectedPeer = peer)
    }

    fun forgetTrustedDevice(peer: PeerDevice) {
        _selectedPeerForAction.value = null
        coordinator.forgetTrustedDevice(peer.deviceId)
        if (_targetPeer.value?.deviceId == peer.deviceId) {
            _targetPeer.value = null
        }
    }

    fun sendToManualInput(input: String) {
        coordinator.sendToManualInput(input)
    }

    fun cancelActiveTransfer() {
        coordinator.cancelActiveTransfer()
    }

    fun openSmartText() {
        _activeSheet.value = ActiveSheet.NONE
        _destination.value = AppDestination.SMART_TEXT
    }

    fun sendSmartText(text: String, targetPeer: PeerDevice?) {
        coordinator.addLocalTextNote(text, targetPeer)
    }

    fun navigateHome() {
        _destination.value = AppDestination.HOME
        coordinator.startPassiveAutoDiscoveryIfPermitted()
    }

    fun sendMore() {
        _destination.value = AppDestination.HOME
        openSendSheet()
    }

    fun handleBack(): Boolean {
        if (_selectedPeerForAction.value != null) {
            dismissPeerActionDialog()
            return true
        }
        if (_showWifiRequiredDialog.value) {
            dismissWifiPrompt()
            return true
        }
        if (_activeSheet.value == ActiveSheet.LAPTOP_QR_SCANNER) {
            _activeSheet.value = ActiveSheet.LAPTOP_BROWSER
            return true
        }
        if (_activeSheet.value == ActiveSheet.QR_SCANNER) {
            _activeSheet.value = ActiveSheet.PEER_CONNECT
            return true
        }
        if (_activeSheet.value != ActiveSheet.NONE) {
            closeSheet()
            return true
        }
        return when (_destination.value) {
            AppDestination.HOME -> false
            AppDestination.ACTIVE_TRANSFER -> {
                cancelActiveTransfer()
                true
            }
            AppDestination.TRANSFER_COMPLETE,
            AppDestination.SMART_TEXT -> {
                _destination.value = AppDestination.HOME
                true
            }
        }
    }

    private fun showNotice(message: String) {
        _noticeBanner.value = message
        viewModelScope.launch {
            delay(3500L)
            if (_noticeBanner.value == message) {
                _noticeBanner.value = null
            }
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        coordinator = container.transferCoordinator,
                        adSlotProvider = container.adSlotProvider
                    ) as T
                }
            }
        }
    }
}
