package com.landropx.data

import android.content.Context
import android.net.Uri
import android.os.Build
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.BrowserServerState
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.platform.discovery.DiscoveredEndpoint
import com.landropx.platform.discovery.DiscoveryMode
import com.landropx.platform.discovery.LocalDiscoveryManager
import com.landropx.platform.discovery.PairingUri
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.platform.server.BrowserServerDelegate
import com.landropx.platform.server.LaptopHttpServer
import com.landropx.platform.service.TransferForegroundService
import com.landropx.platform.storage.InstalledAppEntry
import com.landropx.platform.storage.OutboundFile
import com.landropx.platform.storage.StorageManager
import com.landropx.platform.transfer.TcpTransferEngine
import com.landropx.platform.transfer.TransferSessionCallbacks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

sealed interface TransferEvent {
    data object NavigateToActiveTransfer : TransferEvent
    data object NavigateToTransferComplete : TransferEvent
    data class ShowNotice(val message: String) : TransferEvent
}

/**
 * Coordinates Phase 2 local network, discovery, Phone-to-Phone TCP transfers,
 * Laptop Browser HTTP server, and shared file/text session state.
 */
class TransferCoordinator(
    private val appContext: Context,
    private val networkManager: LocalNetworkManager,
    private val discoveryManager: LocalDiscoveryManager,
    private val storageManager: StorageManager,
    private val tcpEngine: TcpTransferEngine,
    private val httpServer: LaptopHttpServer
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val localDeviceId: String = UUID.randomUUID().toString().replace("-", "").take(12)
    val localDeviceName: String = Build.MODEL.orEmpty().ifBlank { "LanDropX Phone" }
    val sessionPin: String = Random.nextInt(1000, 9999).toString()

    private val _linkStatus = MutableStateFlow(networkManager.currentLinkStatus())
    val linkStatus: StateFlow<LocalLinkStatus> = _linkStatus.asStateFlow()

    val discoveryMode: StateFlow<DiscoveryMode> = discoveryManager.mode
    val discoveredPeers: StateFlow<List<PeerDevice>> = discoveryManager.peers

    private val _pendingOutboundFiles = MutableStateFlow<List<OutboundFile>>(emptyList())
    val pendingOutboundFiles: StateFlow<List<OutboundFile>> = _pendingOutboundFiles.asStateFlow()

    private val _browserServer = MutableStateFlow(
        BrowserServerState(
            isRunning = false,
            url = "http://${_linkStatus.value.localIp ?: "192.168.1.x"}:8080",
            pin = sessionPin,
            connectedClients = 0
        )
    )
    val browserServer: StateFlow<BrowserServerState> = _browserServer.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    private val _receivePairingUri = MutableStateFlow("")
    val receivePairingUri: StateFlow<String> = _receivePairingUri.asStateFlow()

    private val _activeTransfer = MutableStateFlow(
        ActiveTransferState(
            peerName = "",
            modeLabel = "Local Wi-Fi",
            fileName = "",
            fileType = TransferFileType.OTHER,
            currentFileIndex = 0,
            totalFiles = 0,
            bytesTransferred = 0L,
            totalBytes = 0L,
            speedBytesPerSec = 0L,
            remainingSeconds = 0L
        )
    )
    val activeTransfer: StateFlow<ActiveTransferState> = _activeTransfer.asStateFlow()

    private val _lastSummary = MutableStateFlow(
        TransferSummary(
            peerName = "",
            totalFiles = 0,
            totalBytes = 0L,
            elapsedSeconds = 0L,
            averageSpeedBytesPerSec = 0L
        )
    )
    val lastSummary: StateFlow<TransferSummary> = _lastSummary.asStateFlow()

    private val _smartTextNotes = MutableStateFlow<List<SmartTextNote>>(emptyList())
    val smartTextNotes: StateFlow<List<SmartTextNote>> = _smartTextNotes.asStateFlow()

    private val _events = MutableSharedFlow<TransferEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<TransferEvent> = _events.asSharedFlow()

    private val sessionCallbacks = object : TransferSessionCallbacks {
        override fun onTransferStarted(initial: ActiveTransferState) {
            _isTransferring.value = true
            _activeTransfer.value = initial
            _events.tryEmit(TransferEvent.NavigateToActiveTransfer)
        }

        override fun onTransferProgress(state: ActiveTransferState) {
            _activeTransfer.value = state
        }

        override fun onTransferFinished(summary: TransferSummary) {
            _isTransferring.value = false
            _lastSummary.value = summary
            _events.tryEmit(TransferEvent.NavigateToTransferComplete)
        }

        override fun onTransferFailed(message: String) {
            _isTransferring.value = false
            _events.tryEmit(TransferEvent.ShowNotice(message))
            if (_activeTransfer.value.totalFiles > 0) {
                _lastSummary.value = TransferSummary(
                    peerName = _activeTransfer.value.peerName,
                    totalFiles = _activeTransfer.value.currentFileIndex.coerceAtLeast(0),
                    totalBytes = _activeTransfer.value.bytesTransferred,
                    elapsedSeconds = 1L,
                    averageSpeedBytesPerSec = 0L,
                    wasPartial = true
                )
                _events.tryEmit(TransferEvent.NavigateToTransferComplete)
            }
        }

        override fun onIncomingTextReceived(senderName: String, body: String) {
            appendNote(senderName = senderName, body = body)
            _events.tryEmit(TransferEvent.ShowNotice("Text received from $senderName"))
        }
    }

    private val browserDelegate = object : BrowserServerDelegate, TransferSessionCallbacks by sessionCallbacks {
        override fun sharedFiles(): List<OutboundFile> = _pendingOutboundFiles.value
        override fun recentTexts(): List<SmartTextNote> = _smartTextNotes.value
        override fun onBrowserTextPosted(body: String) {
            appendNote(senderName = "Laptop Browser", body = body)
        }
        override fun onClientCountChanged(activeClients: Int) {
            _browserServer.update { it.copy(connectedClients = activeClients) }
        }
    }

    fun refreshNetwork() {
        val snap = networkManager.snapshot()
        _linkStatus.value = snap.linkStatus
        if (!_browserServer.value.isRunning) {
            _browserServer.update {
                it.copy(url = "http://${snap.linkStatus.localIp ?: "192.168.1.x"}:8080")
            }
        }
    }

    fun addPickedUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            val resolved = storageManager.fromPickedUris(uris)
            if (resolved.isNotEmpty()) {
                _pendingOutboundFiles.update { current -> current + resolved }
            }
        }
    }

    fun loadInstalledApps(onLoaded: (List<InstalledAppEntry>) -> Unit) {
        scope.launch(Dispatchers.IO) {
            val apps = storageManager.listShareableInstalledApps()
            kotlinx.coroutines.withContext(Dispatchers.Main) {
                onLoaded(apps)
            }
        }
    }

    fun addInstalledApk(entry: InstalledAppEntry) {
        val apk = storageManager.toOutboundApk(entry)
        _pendingOutboundFiles.update { current -> current + apk }
    }

    fun removePendingFile(id: String) {
        _pendingOutboundFiles.update { list -> list.filterNot { it.id == id } }
    }

    fun clearPendingFiles() {
        _pendingOutboundFiles.value = emptyList()
    }

    fun startPeerBrowsing() {
        refreshNetwork()
        val port = if (_isReceiving.value) tcpEngine.boundPort else 47822
        discoveryManager.start(
            scope = scope,
            deviceId = localDeviceId,
            deviceName = localDeviceName,
            tcpPort = port,
            advertiseSelf = _isReceiving.value,
            browsePeers = true
        )
    }

    fun startReceiving() {
        refreshNetwork()
        val port = tcpEngine.startListening(scope, localDeviceId, localDeviceName, sessionCallbacks)
        _isReceiving.value = true
        val ip = _linkStatus.value.localIp ?: "192.168.1.x"
        _receivePairingUri.value = PairingUri.build(ip, port, localDeviceId, localDeviceName, sessionPin)
        discoveryManager.start(
            scope = scope,
            deviceId = localDeviceId,
            deviceName = localDeviceName,
            tcpPort = port,
            advertiseSelf = true,
            browsePeers = true
        )
        TransferForegroundService.ensureRunning(appContext)
    }

    fun stopReceiving() {
        _isReceiving.value = false
        tcpEngine.stopListening()
        if (!_browserServer.value.isRunning) {
            discoveryManager.stop()
        }
    }

    fun toggleBrowserServer(enable: Boolean) {
        if (enable) {
            refreshNetwork()
            val url = httpServer.start(scope, sessionPin, browserDelegate)
            _browserServer.value = BrowserServerState(
                isRunning = true,
                url = url,
                pin = sessionPin,
                connectedClients = 0
            )
            TransferForegroundService.ensureRunning(appContext)
        } else {
            httpServer.stop()
            val ip = networkManager.currentLinkStatus().localIp ?: "192.168.1.x"
            _browserServer.value = BrowserServerState(
                isRunning = false,
                url = "http://$ip:8080",
                pin = sessionPin,
                connectedClients = 0
            )
        }
    }

    fun sendToDiscoveredPeer(peer: PeerDevice) {
        val ep = discoveryManager.findEndpoint(peer.deviceId)
        if (ep != null) {
            sendToEndpoint(ep)
        } else if (!peer.ipAddress.isNullOrBlank()) {
            sendToEndpoint(
                DiscoveredEndpoint(
                    deviceId = peer.deviceId,
                    name = peer.name,
                    ipAddress = peer.ipAddress,
                    port = 47822
                )
            )
        } else {
            _events.tryEmit(TransferEvent.ShowNotice("Peer endpoint unavailable. Use IP fallback."))
        }
    }

    fun sendToManualInput(rawInput: String) {
        val ep = PairingUri.parse(rawInput)
        if (ep == null) {
            _events.tryEmit(TransferEvent.ShowNotice("Enter valid IP (e.g. 192.168.1.25) or pairing link"))
            return
        }
        sendToEndpoint(ep)
    }

    private fun sendToEndpoint(ep: DiscoveredEndpoint) {
        val files = _pendingOutboundFiles.value
        if (files.isEmpty()) {
            _events.tryEmit(TransferEvent.ShowNotice("Select at least one file or APK first"))
            return
        }
        TransferForegroundService.ensureRunning(appContext)
        discoveryManager.stop()
        scope.launch {
            tcpEngine.sendFiles(
                host = ep.ipAddress,
                port = ep.port,
                localDeviceId = localDeviceId,
                localDeviceName = localDeviceName,
                files = files,
                callbacks = sessionCallbacks
            )
        }
    }

    fun cancelActiveTransfer() {
        tcpEngine.cancelActiveTransfer()
    }

    fun addLocalTextNote(body: String, targetPeer: PeerDevice? = null) {
        val trimmed = body.trim().take(16_384)
        if (trimmed.isEmpty()) return
        appendNote(senderName = "This Device", body = trimmed)

        if (targetPeer != null) {
            val ep = discoveryManager.findEndpoint(targetPeer.deviceId) ?: return
            scope.launch {
                val res = tcpEngine.sendTextNote(ep.ipAddress, ep.port, localDeviceId, localDeviceName, trimmed)
                if (res.isFailure) {
                    _events.tryEmit(TransferEvent.ShowNotice("Text saved locally; peer unreachable"))
                }
            }
        }
    }

    fun stopAllBackgroundWork() {
        tcpEngine.cancelActiveTransfer()
        stopReceiving()
        toggleBrowserServer(false)
        discoveryManager.stop()
    }

    private fun appendNote(senderName: String, body: String) {
        val note = SmartTextNote(
            id = "note-${System.currentTimeMillis()}-${Random.nextInt(100, 999)}",
            senderName = senderName,
            body = body,
            timestampLabel = "Just now",
            actions = emptyList() // Rule-based Smart Text action chips wired in Phase 3
        )
        _smartTextNotes.update { current -> listOf(note) + current }
    }
}
