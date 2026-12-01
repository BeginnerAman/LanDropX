package com.landropx.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.landropx.engine.model.ActiveTransferState
import com.landropx.engine.model.BrowserServerState
import com.landropx.engine.model.LocalLinkStatus
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.model.SmartTextNote
import com.landropx.engine.model.TransferFileType
import com.landropx.engine.model.TransferSummary
import com.landropx.engine.network.LocalNetworkState
import com.landropx.engine.smarttext.SmartTextDetector
import com.landropx.engine.trust.TrustedDeviceCodec
import com.landropx.platform.AdSlotProvider
import com.landropx.platform.discovery.DiscoveredEndpoint
import com.landropx.platform.discovery.DiscoveryMode
import com.landropx.platform.discovery.LocalDiscoveryManager
import com.landropx.platform.discovery.PairingUri
import com.landropx.platform.discovery.WifiDirectManager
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

data class ResumableSendSession(
    val peerDeviceId: String,
    val peerName: String,
    val remainingFiles: List<OutboundFile>,
    val totalBytes: Long,
    val reason: String
)

sealed interface TransferEvent {
    data object NavigateToActiveTransfer : TransferEvent
    data object NavigateToTransferComplete : TransferEvent
    data class ShowNotice(val message: String) : TransferEvent
}

/**
 * Coordinates reactive offline network state, discovery, Phone-to-Phone TCP transfers,
 * Laptop Browser HTTP server & QR pairing, trusted device auto-reconnect, and Smart Text actions.
 */
class TransferCoordinator(
    private val appContext: Context,
    private val networkManager: LocalNetworkManager,
    private val discoveryManager: LocalDiscoveryManager,
    private val wifiDirectManager: WifiDirectManager,
    private val storageManager: StorageManager,
    private val trustedRepo: TrustedDeviceRepository,
    private val tcpEngine: TcpTransferEngine,
    private val httpServer: LaptopHttpServer,
    private val adSlotProvider: AdSlotProvider
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val localDeviceId: String = trustedRepo.localDeviceId
    val localDeviceName: String = Build.MODEL.orEmpty().ifBlank { "LanDropX Phone" }
    val sessionPin: String = Random.nextInt(1000, 9999).toString()

    val networkState: StateFlow<LocalNetworkState> = networkManager.networkState
    val linkStatus: StateFlow<LocalLinkStatus> = networkState
        .map { it.linkStatus }
        .stateIn(scope, SharingStarted.Eagerly, networkManager.currentLinkStatus())

    val discoveryMode: StateFlow<DiscoveryMode> = combine(
        discoveryManager.mode,
        networkState,
        wifiDirectManager.p2pPeers
    ) { mode, net, p2p ->
        if (!net.hasLocalNetworkIp && net.isWifiEnabled && p2p.isNotEmpty()) {
            DiscoveryMode.WIFI_DIRECT
        } else if (!net.hasLocalNetworkIp && net.isWifiEnabled && mode == DiscoveryMode.NSD) {
            DiscoveryMode.WIFI_DIRECT
        } else {
            mode
        }
    }.stateIn(scope, SharingStarted.Eagerly, DiscoveryMode.IDLE)

    val discoveredPeers: StateFlow<List<PeerDevice>> = combine(
        trustedRepo.trustedDevices,
        discoveryManager.peers,
        wifiDirectManager.p2pPeers
    ) { trusted, lanOnline, p2pOnline ->
        val p2pDevices = p2pOnline.map { p ->
            PeerDevice(
                deviceId = p.lanDropDeviceId ?: "p2p:${p.deviceAddress}",
                name = p.deviceName,
                isTrusted = false,
                isOnline = true,
                ipAddress = null,
                p2pAddress = p.deviceAddress
            )
        }
        val lanById = lanOnline.associateBy { it.deviceId }
        val p2pById = p2pDevices.associateBy { it.deviceId }
        val combinedIds = (lanById.keys + p2pById.keys).distinct()
        val combinedOnline = combinedIds.mapNotNull { id ->
            val lan = lanById[id]
            val p2p = p2pById[id]
            when {
                lan != null && p2p != null -> lan.copy(p2pAddress = p2p.p2pAddress)
                lan != null -> lan
                else -> p2p
            }
        }
        TrustedDeviceCodec.mergeWithDiscovered(trusted, combinedOnline)
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private val _pendingOutboundFiles = MutableStateFlow<List<OutboundFile>>(emptyList())
    val pendingOutboundFiles: StateFlow<List<OutboundFile>> = _pendingOutboundFiles.asStateFlow()

    private val _resumableSessions = MutableStateFlow<Map<String, ResumableSendSession>>(emptyMap())
    val resumableSessions: StateFlow<Map<String, ResumableSendSession>> = _resumableSessions.asStateFlow()

    @Volatile
    private var activeSendPeerId: String? = null

    private val _browserServer = MutableStateFlow(
        BrowserServerState(
            isRunning = false,
            url = "http://${networkState.value.localIp ?: "192.168.1.x"}:8080",
            pin = sessionPin,
            connectedClients = 0
        )
    )
    val browserServer: StateFlow<BrowserServerState> = _browserServer.asStateFlow()

    private val _isReceiving = MutableStateFlow(false)
    val isReceiving: StateFlow<Boolean> = _isReceiving.asStateFlow()

    private val _isTransferring = MutableStateFlow(false)
    val isTransferring: StateFlow<Boolean> = _isTransferring.asStateFlow()

    private val activeTransferCancelled = AtomicBoolean(false)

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

    init {
        wifiDirectManager.setOnGroupFormedListener { isGroupOwner, groupOwnerIp ->
            networkManager.refreshAsync()
            if (_isReceiving.value) {
                if (!groupOwnerIp.isNullOrBlank()) {
                    _receivePairingUri.value = PairingUri.build(
                        groupOwnerIp,
                        tcpEngine.boundPort,
                        localDeviceId,
                        localDeviceName,
                        sessionPin
                    )
                }
                if (!isGroupOwner && !groupOwnerIp.isNullOrBlank()) {
                    scope.launch(Dispatchers.IO) {
                        discoveryManager.sendImmediateBeacon(
                            targetIp = groupOwnerIp,
                            deviceId = localDeviceId,
                            deviceName = localDeviceName,
                            tcpPort = tcpEngine.boundPort
                        )
                    }
                }
            }
        }

        scope.launch {
            networkState.collect { state ->
                if (!_browserServer.value.isRunning) {
                    _browserServer.update {
                        it.copy(url = "http://${state.localIp ?: "192.168.1.x"}:8080")
                    }
                }
                if (state.isReadyForTransfer) {
                    startPassiveAutoDiscoveryIfPermittedInternal(state)
                }
            }
        }
    }

    private val sessionCallbacks = object : TransferSessionCallbacks {
        override fun onTransferStarted(initial: ActiveTransferState) {
            activeTransferCancelled.set(false)
            _isTransferring.value = true
            _activeTransfer.value = initial
            _events.tryEmit(TransferEvent.NavigateToActiveTransfer)
        }

        override fun onTransferProgress(state: ActiveTransferState) {
            if (activeTransferCancelled.get()) return
            _activeTransfer.value = state
        }

        override fun onTransferFinished(summary: TransferSummary) {
            val targetId = activeSendPeerId
            activeSendPeerId = null
            if (!summary.wasPartial || activeTransferCancelled.get()) {
                _pendingOutboundFiles.value = emptyList()
                if (!targetId.isNullOrBlank()) {
                    _resumableSessions.update { it - targetId }
                }
            }
            if (summary.wasPartial && activeTransferCancelled.get()) {
                _lastSummary.value = summary
                return
            }
            _isTransferring.value = false
            _lastSummary.value = summary
            adSlotProvider.recordTransferCompleted(summary.wasPartial)
            _events.tryEmit(TransferEvent.NavigateToTransferComplete)
        }

        override fun onTransferInterrupted(
            peerId: String,
            peerName: String,
            remainingFiles: List<OutboundFile>,
            reason: String
        ) {
            if (activeTransferCancelled.get() || peerId.isBlank() || remainingFiles.isEmpty()) return
            val session = ResumableSendSession(
                peerDeviceId = peerId,
                peerName = peerName,
                remainingFiles = remainingFiles,
                totalBytes = remainingFiles.sumOf { it.sizeBytes.coerceAtLeast(0L) },
                reason = reason
            )
            _resumableSessions.update { it + (peerId to session) }
            _pendingOutboundFiles.value = emptyList()
        }

        override fun onTransferFailed(message: String) {
            activeSendPeerId = null
            if (activeTransferCancelled.get()) {
                _isTransferring.value = false
                return
            }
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
            _events.tryEmit(TransferEvent.ShowNotice("Smart Text received from $senderName"))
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

    fun onAppResumed() {
        networkManager.onAppResumed()
    }

    fun refreshNetwork() {
        networkManager.refreshAsync()
    }

    fun startPassiveAutoDiscoveryIfPermitted() {
        networkManager.refreshAsync()
        startPassiveAutoDiscoveryIfPermittedInternal(networkState.value)
    }

    private fun startPassiveAutoDiscoveryIfPermittedInternal(state: LocalNetworkState) {
        if (!state.isReadyForTransfer) return
        if (discoveryManager.mode.value != DiscoveryMode.IDLE) return

        val hasDiscoveryPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.NEARBY_WIFI_DEVICES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }

        if (hasDiscoveryPermission) {
            startPeerBrowsing()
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

    fun startPeerBrowsing() {
        val snap = networkManager.snapshot()
        if (!snap.state.isReadyForTransfer) return
        val port = if (_isReceiving.value) tcpEngine.boundPort else 47822
        discoveryManager.start(
            scope = scope,
            deviceId = localDeviceId,
            deviceName = localDeviceName,
            tcpPort = port,
            advertiseSelf = _isReceiving.value,
            browsePeers = true
        )
        wifiDirectManager.startDiscovery(
            scope = scope,
            localDeviceId = localDeviceId,
            localDeviceName = localDeviceName,
            tcpPort = port,
            advertiseService = _isReceiving.value
        )
    }

    fun startReceiving() {
        val snap = networkManager.snapshot()
        val port = tcpEngine.startListening(scope, localDeviceId, localDeviceName, sessionCallbacks)
        _isReceiving.value = true
        val ip = snap.linkStatus.localIp ?: wifiDirectManager.connectionInfo.value.groupOwnerIp ?: "192.168.49.1"
        _receivePairingUri.value = PairingUri.build(ip, port, localDeviceId, localDeviceName, sessionPin)
        discoveryManager.start(
            scope = scope,
            deviceId = localDeviceId,
            deviceName = localDeviceName,
            tcpPort = port,
            advertiseSelf = true,
            browsePeers = true
        )
        wifiDirectManager.startDiscovery(
            scope = scope,
            localDeviceId = localDeviceId,
            localDeviceName = localDeviceName,
            tcpPort = port,
            advertiseService = true
        )
        TransferForegroundService.ensureRunning(appContext)
    }

    fun stopReceiving() {
        _isReceiving.value = false
        tcpEngine.stopListening()
        if (!_browserServer.value.isRunning) {
            discoveryManager.stop()
            wifiDirectManager.stopDiscovery()
        }
    }

    fun toggleBrowserServer(enable: Boolean) {
        if (enable) {
            networkManager.snapshot()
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
            val ip = networkManager.snapshot().linkStatus.localIp ?: "192.168.1.x"
            _browserServer.value = BrowserServerState(
                isRunning = false,
                url = "http://$ip:8080",
                pin = sessionPin,
                connectedClients = 0
            )
        }
    }

    fun approveScannedLaptopQr(rawQr: String): Boolean {
        val approved = httpServer.approveScannedLaptopQr(rawQr)
        _events.tryEmit(
            TransferEvent.ShowNotice(
                if (approved) "Laptop paired and unlocked" else "Invalid or expired laptop QR"
            )
        )
        return approved
    }

    fun forgetTrustedDevice(deviceId: String) {
        trustedRepo.removeTrusted(deviceId)
        _resumableSessions.update { it - deviceId }
        tcpEngine.clearResumableHandlesForPeer(deviceId)
        _events.tryEmit(TransferEvent.ShowNotice("Trusted device removed"))
    }

    fun clearResumableSession(deviceId: String) {
        _resumableSessions.update { it - deviceId }
        tcpEngine.clearResumableHandlesForPeer(deviceId)
    }

    fun clearPendingOutboundFiles() {
        _pendingOutboundFiles.value = emptyList()
    }

    fun resumeTransferForPeer(peer: PeerDevice) {
        val session = _resumableSessions.value[peer.deviceId]
        if (session == null || session.remainingFiles.isEmpty()) {
            _events.tryEmit(TransferEvent.ShowNotice("No interrupted files to resume"))
            return
        }
        sendToPeerEndpoint(peer, session.remainingFiles)
    }

    fun sendToDiscoveredPeer(peer: PeerDevice) {
        sendToPeerEndpoint(peer, _pendingOutboundFiles.value)
    }

    private fun sendToPeerEndpoint(peer: PeerDevice, files: List<OutboundFile>) {
        if (files.isEmpty()) {
            _events.tryEmit(TransferEvent.ShowNotice("Select at least one file or APK first"))
            return
        }
        val net = networkManager.snapshot().state
        val ep = discoveryManager.findEndpoint(peer.deviceId)
        if (ep != null && (net.hasLocalNetworkIp || ep.ipAddress.startsWith("192.168.49."))) {
            sendToEndpoint(ep, files, knownP2pAddress = peer.p2pAddress)
            return
        }

        val saved = trustedRepo.findById(peer.deviceId)
        val p2pAddr = peer.p2pAddress ?: saved?.p2pAddress
        if (!p2pAddr.isNullOrBlank()) {
            _events.tryEmit(TransferEvent.ShowNotice("Connecting to ${peer.name} via Wi-Fi Direct..."))
            startPeerBrowsing()
            scope.launch {
                val res = wifiDirectManager.connectAndResolveTargetIp(
                    peerAddress = p2pAddr,
                    expectedDeviceId = peer.deviceId,
                    waitForClientBeaconIp = { expectedId -> discoveryManager.awaitPeerIp(expectedId) }
                )
                res.onSuccess { resolvedIp ->
                    sendToEndpoint(
                        ep = DiscoveredEndpoint(
                            deviceId = peer.deviceId,
                            name = peer.name,
                            ipAddress = resolvedIp,
                            port = 47822
                        ),
                        files = files,
                        knownP2pAddress = p2pAddr
                    )
                }.onFailure { err ->
                    _events.tryEmit(
                        TransferEvent.ShowNotice(err.message ?: "Wi-Fi Direct failed. Open Receive on target.")
                    )
                }
            }
            return
        }

        val fallbackIp = peer.ipAddress ?: saved?.lastIp
        val fallbackPort = saved?.lastPort ?: 47822
        if (!fallbackIp.isNullOrBlank() && net.hasLocalNetworkIp) {
            sendToEndpoint(
                DiscoveredEndpoint(
                    deviceId = peer.deviceId,
                    name = peer.name,
                    ipAddress = fallbackIp,
                    port = fallbackPort
                ),
                files
            )
        } else {
            _events.tryEmit(TransferEvent.ShowNotice("Open Receive on target phone or keep Wi-Fi ON."))
        }
    }

    fun sendToManualInput(rawInput: String) {
        val ep = PairingUri.parse(rawInput)
        if (ep == null) {
            _events.tryEmit(TransferEvent.ShowNotice("Enter valid IP (e.g. 192.168.1.25) or pairing QR"))
            return
        }
        sendToEndpoint(ep)
    }

    private fun sendToEndpoint(
        ep: DiscoveredEndpoint,
        files: List<OutboundFile> = _pendingOutboundFiles.value,
        knownP2pAddress: String? = null
    ) {
        if (files.isEmpty()) {
            _events.tryEmit(TransferEvent.ShowNotice("Select at least one file or APK first"))
            return
        }
        activeSendPeerId = ep.deviceId
        TransferForegroundService.ensureRunning(appContext)
        discoveryManager.stop()
        wifiDirectManager.stopDiscovery()
        scope.launch {
            tcpEngine.sendFiles(
                host = ep.ipAddress,
                port = ep.port,
                localDeviceId = localDeviceId,
                localDeviceName = localDeviceName,
                files = files,
                callbacks = sessionCallbacks,
                knownPeerId = ep.deviceId,
                knownP2pAddress = knownP2pAddress
            )
        }
    }

    fun cancelActiveTransfer() {
        activeTransferCancelled.set(true)
        val peerId = activeSendPeerId
        activeSendPeerId = null
        val wasActive = _isTransferring.compareAndSet(true, false)
        val snapshot = _activeTransfer.value
        _pendingOutboundFiles.value = emptyList()
        if (!peerId.isNullOrBlank()) {
            _resumableSessions.update { it - peerId }
        }
        tcpEngine.cancelActiveTransfer()
        val cancelledHttp = httpServer.cancelActiveTransfer()
        if (wasActive || cancelledHttp) {
            _lastSummary.value = TransferSummary(
                peerName = snapshot.peerName.ifBlank { "Peer" },
                totalFiles = (snapshot.currentFileIndex - 1).coerceAtLeast(0),
                totalBytes = snapshot.bytesTransferred,
                elapsedSeconds = 1L,
                averageSpeedBytesPerSec = snapshot.speedBytesPerSec,
                wasPartial = true
            )
            _events.tryEmit(TransferEvent.ShowNotice("Transfer cancelled"))
            _events.tryEmit(TransferEvent.NavigateToTransferComplete)
        }
    }

    fun addLocalTextNote(body: String, targetPeer: PeerDevice? = null) {
        val trimmed = body.trim().take(SmartTextDetector.MAX_INPUT_LENGTH)
        if (trimmed.isEmpty()) return
        appendNote(senderName = "This Device", body = trimmed)

        if (targetPeer != null) {
            val live = discoveryManager.findEndpoint(targetPeer.deviceId)
            val saved = trustedRepo.findById(targetPeer.deviceId)
            val host = live?.ipAddress ?: targetPeer.ipAddress ?: saved?.lastIp ?: return
            val port = live?.port ?: saved?.lastPort ?: 47822
            scope.launch {
                val res = tcpEngine.sendTextNote(host, port, localDeviceId, localDeviceName, trimmed)
                if (res.isFailure) {
                    _events.tryEmit(TransferEvent.ShowNotice("Text saved locally; peer unreachable"))
                } else {
                    _events.tryEmit(TransferEvent.ShowNotice("Sent text to ${targetPeer.name}"))
                }
            }
        }
    }

    fun stopAllBackgroundWork() {
        tcpEngine.cancelActiveTransfer()
        stopReceiving()
        toggleBrowserServer(false)
        discoveryManager.stop()
        wifiDirectManager.stopDiscovery()
    }

    private fun appendNote(senderName: String, body: String) {
        val detectedActions = SmartTextDetector.detect(body)
        val note = SmartTextNote(
            id = "note-${System.currentTimeMillis()}-${Random.nextInt(100, 999)}",
            senderName = senderName,
            body = body,
            timestampLabel = "Just now",
            actions = detectedActions
        )
        _smartTextNotes.update { current -> listOf(note) + current }
    }
}
