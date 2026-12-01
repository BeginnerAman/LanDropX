package com.landropx.platform.discovery

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.wifi.WpsInfo
import android.net.wifi.p2p.WifiP2pConfig
import android.net.wifi.p2p.WifiP2pDevice
import android.net.wifi.p2p.WifiP2pManager
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceInfo
import android.net.wifi.p2p.nsd.WifiP2pDnsSdServiceRequest
import android.os.Build
import android.os.Looper
import androidx.core.content.ContextCompat
import com.landropx.engine.protocol.TransferProtocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

data class WifiDirectPeer(
    val deviceAddress: String,
    val deviceName: String,
    val status: Int,
    val lanDropDeviceId: String? = null,
    val tcpPort: Int = TransferProtocol.DEFAULT_TCP_PORT,
    val isLanDropReceiver: Boolean = false
)

data class WifiP2pConnectionState(
    val isGroupFormed: Boolean = false,
    val isGroupOwner: Boolean = false,
    val groupOwnerIp: String? = null,
    val connectedMemberAddresses: Set<String> = emptySet(),
    val updatedAtMs: Long = 0L
)

/**
 * Pure Wi-Fi Direct (WifiP2pManager) discovery, service advertisement, and group connection manager.
 * Allows direct Phone-to-Phone discovery & high-speed transfer with ONLY Wi-Fi ON (no router or hotspot).
 */
class WifiDirectManager(
    context: Context
) {
    private val appContext = context.applicationContext
    private val manager: WifiP2pManager? =
        appContext.getSystemService(Context.WIFI_P2P_SERVICE) as? WifiP2pManager
    private val channel: WifiP2pManager.Channel? =
        manager?.initialize(appContext, Looper.getMainLooper(), null)

    private val _isP2pEnabled = MutableStateFlow(false)
    val isP2pEnabled: StateFlow<Boolean> = _isP2pEnabled.asStateFlow()

    private val _p2pPeers = MutableStateFlow<List<WifiDirectPeer>>(emptyList())
    val p2pPeers: StateFlow<List<WifiDirectPeer>> = _p2pPeers.asStateFlow()

    private val _connectionInfo = MutableStateFlow(WifiP2pConnectionState())
    val connectionInfo: StateFlow<WifiP2pConnectionState> = _connectionInfo.asStateFlow()

    private val serviceMetadataByMac = ConcurrentHashMap<String, ServiceTxtMeta>()
    private var receiver: BroadcastReceiver? = null
    private var refreshJob: Job? = null
    private var registeredLocalService: WifiP2pDnsSdServiceInfo? = null
    private var serviceRequest: WifiP2pDnsSdServiceRequest? = null
    private var onGroupFormedListener: ((isGroupOwner: Boolean, groupOwnerIp: String?) -> Unit)? = null

    private data class ServiceTxtMeta(
        val deviceId: String,
        val deviceName: String,
        val port: Int
    )

    fun hasP2pPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.NEARBY_WIFI_DEVICES
        } else {
            Manifest.permission.ACCESS_FINE_LOCATION
        }
        return ContextCompat.checkSelfPermission(appContext, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun setOnGroupFormedListener(listener: (isGroupOwner: Boolean, groupOwnerIp: String?) -> Unit) {
        onGroupFormedListener = listener
    }

    @SuppressLint("MissingPermission")
    fun startDiscovery(
        scope: CoroutineScope,
        localDeviceId: String,
        localDeviceName: String,
        tcpPort: Int,
        advertiseService: Boolean
    ) {
        val mgr = manager ?: return
        val ch = channel ?: return
        if (!hasP2pPermission()) return

        ensureReceiverRegistered()
        mgr.requestConnectionInfo(ch) { info ->
            updateConnectionInfo(info)
        }

        if (advertiseService) {
            registerLocalDnsSdService(mgr, ch, localDeviceId, localDeviceName, tcpPort)
        }
        setupServiceDiscoveryListeners(mgr, ch)

        refreshJob?.cancel()
        refreshJob = scope.launch(Dispatchers.Main) {
            while (isActive) {
                if (hasP2pPermission()) {
                    runCatching {
                        mgr.discoverPeers(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {}
                            override fun onFailure(reason: Int) {}
                        })
                    }
                    runCatching {
                        mgr.discoverServices(ch, object : WifiP2pManager.ActionListener {
                            override fun onSuccess() {}
                            override fun onFailure(reason: Int) {}
                        })
                    }
                    runCatching {
                        mgr.requestPeers(ch) { list ->
                            publishPeerList(list?.deviceList?.toList().orEmpty())
                        }
                    }
                }
                delay(8_000L)
            }
        }
    }

    fun stopDiscovery() {
        refreshJob?.cancel()
        refreshJob = null
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null) {
            registeredLocalService?.let { svc ->
                runCatching { mgr.removeLocalService(ch, svc, null) }
            }
            serviceRequest?.let { req ->
                runCatching { mgr.removeServiceRequest(ch, req, null) }
            }
            runCatching { mgr.stopPeerDiscovery(ch, null) }
        }
        registeredLocalService = null
        serviceRequest = null
    }

    fun disconnectGroup() {
        val mgr = manager ?: return
        val ch = channel ?: return
        runCatching {
            mgr.removeGroup(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    _connectionInfo.value = WifiP2pConnectionState()
                }
                override fun onFailure(reason: Int) {}
            })
        }
    }

    fun dispose() {
        stopDiscovery()
        receiver?.let { r ->
            runCatching { appContext.unregisterReceiver(r) }
        }
        receiver = null
    }

    @SuppressLint("MissingPermission")
    suspend fun connectAndResolveTargetIp(
        peerAddress: String,
        expectedDeviceId: String?,
        waitForClientBeaconIp: suspend (expectedId: String?) -> String?,
        timeoutMs: Long = 28_000L
    ): Result<String> {
        val mgr = manager ?: return Result.failure(IllegalStateException("Wi-Fi Direct not supported on device"))
        val ch = channel ?: return Result.failure(IllegalStateException("Wi-Fi Direct channel unavailable"))
        if (!hasP2pPermission()) {
            return Result.failure(IllegalStateException("Nearby Wi-Fi permission required for Wi-Fi Direct"))
        }

        ensureReceiverRegistered()

        // Reuse existing group if already connected to this peer
        val existing = _connectionInfo.value
        if (existing.isGroupFormed && existing.connectedMemberAddresses.contains(peerAddress)) {
            if (!existing.isGroupOwner && !existing.groupOwnerIp.isNullOrBlank()) {
                return Result.success(existing.groupOwnerIp)
            }
            if (existing.isGroupOwner) {
                val clientIp = waitForClientBeaconIp(expectedDeviceId)
                if (!clientIp.isNullOrBlank()) return Result.success(clientIp)
            }
        }

        val config = WifiP2pConfig().apply {
            deviceAddress = peerAddress
            wps.setup = WpsInfo.PBC
            groupOwnerIntent = 0 // Prefer target receiver as Group Owner (192.168.49.1)
        }

        val connectAck = CompletableDeferred<Result<Unit>>()
        mgr.connect(ch, config, object : WifiP2pManager.ActionListener {
            override fun onSuccess() {
                connectAck.complete(Result.success(Unit))
            }

            override fun onFailure(reason: Int) {
                connectAck.complete(Result.failure(IllegalStateException("Wi-Fi Direct connect failed (code $reason)")))
            }
        })

        val ackResult = withTimeoutOrNull(8_000L) { connectAck.await() }
            ?: return Result.failure(IllegalStateException("Wi-Fi Direct connection request timed out"))
        if (ackResult.isFailure) {
            return Result.failure(ackResult.exceptionOrNull() ?: IllegalStateException("Wi-Fi Direct connect failed"))
        }

        val formed = withTimeoutOrNull(timeoutMs) {
            _connectionInfo.first { it.isGroupFormed && (!it.groupOwnerIp.isNullOrBlank()) }
        } ?: return Result.failure(
            IllegalStateException("Target did not accept Wi-Fi Direct connection in time")
        )

        if (!formed.isGroupOwner) {
            val goIp = formed.groupOwnerIp
            if (!goIp.isNullOrBlank()) {
                return Result.success(goIp)
            }
        }

        // If this device was elected Group Owner, wait briefly for Receiver's immediate UDP beacon
        val clientIp = waitForClientBeaconIp(expectedDeviceId)
        return if (!clientIp.isNullOrBlank()) {
            Result.success(clientIp)
        } else {
            Result.failure(IllegalStateException("Connected via Wi-Fi Direct, awaiting receiver address"))
        }
    }

    private fun ensureReceiverRegistered() {
        if (receiver != null) return
        val filter = IntentFilter().apply {
            addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION)
            addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION)
        }
        val rec = object : BroadcastReceiver() {
            @SuppressLint("MissingPermission")
            @Suppress("DEPRECATION")
            override fun onReceive(context: Context?, intent: Intent?) {
                val mgr = manager ?: return
                val ch = channel ?: return
                when (intent?.action) {
                    WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION -> {
                        val state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1)
                        _isP2pEnabled.value = (state == WifiP2pManager.WIFI_P2P_STATE_ENABLED)
                    }

                    WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION -> {
                        if (hasP2pPermission()) {
                            runCatching {
                                mgr.requestPeers(ch) { list ->
                                    publishPeerList(list?.deviceList?.toList().orEmpty())
                                }
                            }
                        }
                    }

                    WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION -> {
                        mgr.requestConnectionInfo(ch) { info ->
                            updateConnectionInfo(info)
                        }
                    }
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(appContext, rec, filter, ContextCompat.RECEIVER_EXPORTED)
            receiver = rec
        }
    }

    @SuppressLint("MissingPermission")
    private fun updateConnectionInfo(info: android.net.wifi.p2p.WifiP2pInfo?) {
        if (info == null || !info.groupFormed) {
            _connectionInfo.value = WifiP2pConnectionState()
            return
        }
        val goIp = info.groupOwnerAddress?.hostAddress
        val isOwner = info.isGroupOwner
        val mgr = manager
        val ch = channel
        if (mgr != null && ch != null && hasP2pPermission()) {
            runCatching {
                mgr.requestGroupInfo(ch) { group ->
                    val members = HashSet<String>()
                    group?.owner?.deviceAddress?.let { members.add(it) }
                    group?.clientList?.forEach { c ->
                        c.deviceAddress?.let { members.add(it) }
                    }
                    _connectionInfo.value = WifiP2pConnectionState(
                        isGroupFormed = true,
                        isGroupOwner = isOwner,
                        groupOwnerIp = goIp,
                        connectedMemberAddresses = members,
                        updatedAtMs = System.currentTimeMillis()
                    )
                }
            }.onFailure {
                _connectionInfo.value = WifiP2pConnectionState(
                    isGroupFormed = true,
                    isGroupOwner = isOwner,
                    groupOwnerIp = goIp,
                    updatedAtMs = System.currentTimeMillis()
                )
            }
        } else {
            _connectionInfo.value = WifiP2pConnectionState(
                isGroupFormed = true,
                isGroupOwner = isOwner,
                groupOwnerIp = goIp,
                updatedAtMs = System.currentTimeMillis()
            )
        }
        onGroupFormedListener?.invoke(isOwner, goIp)
    }

    @SuppressLint("MissingPermission")
    private fun registerLocalDnsSdService(
        mgr: WifiP2pManager,
        ch: WifiP2pManager.Channel,
        deviceId: String,
        deviceName: String,
        tcpPort: Int
    ) {
        val txt = mapOf(
            "id" to deviceId,
            "name" to deviceName.take(36),
            "port" to tcpPort.toString()
        )
        val info = WifiP2pDnsSdServiceInfo.newInstance(
            "LanDropX-${deviceId.take(6)}",
            SERVICE_TYPE,
            txt
        )
        registeredLocalService = info
        runCatching {
            mgr.clearLocalServices(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    runCatching { mgr.addLocalService(ch, info, null) }
                }

                override fun onFailure(reason: Int) {
                    runCatching { mgr.addLocalService(ch, info, null) }
                }
            })
        }
    }

    @SuppressLint("MissingPermission")
    private fun setupServiceDiscoveryListeners(mgr: WifiP2pManager, ch: WifiP2pManager.Channel) {
        mgr.setDnsSdResponseListeners(
            ch,
            { _, _, _ -> },
            { fullDomainName, record, srcDevice ->
                if (!fullDomainName.contains("landropx", ignoreCase = true)) return@setDnsSdResponseListeners
                val mac = srcDevice?.deviceAddress ?: return@setDnsSdResponseListeners
                val id = record["id"]?.takeIf { it.isNotBlank() } ?: return@setDnsSdResponseListeners
                val name = record["name"]?.takeIf { it.isNotBlank() }
                    ?: srcDevice.deviceName.orEmpty().ifBlank { "LanDropX Peer" }
                val port = record["port"]?.toIntOrNull() ?: TransferProtocol.DEFAULT_TCP_PORT
                serviceMetadataByMac[mac] = ServiceTxtMeta(id, name, port)
                publishPeerList(_p2pPeers.value.mapNotNull { existing ->
                    // Re-merge metadata onto current peer snapshot
                    WifiP2pDevice().apply {
                        deviceAddress = existing.deviceAddress
                        deviceName = existing.deviceName
                        status = existing.status
                    }
                })
            }
        )
        val req = WifiP2pDnsSdServiceRequest.newInstance()
        serviceRequest = req
        runCatching {
            mgr.clearServiceRequests(ch, object : WifiP2pManager.ActionListener {
                override fun onSuccess() {
                    runCatching { mgr.addServiceRequest(ch, req, null) }
                }

                override fun onFailure(reason: Int) {
                    runCatching { mgr.addServiceRequest(ch, req, null) }
                }
            })
        }
    }

    private fun publishPeerList(devices: List<WifiP2pDevice>) {
        val mapped = devices
            .filter { !it.deviceAddress.isNullOrBlank() }
            .map { dev ->
                val meta = serviceMetadataByMac[dev.deviceAddress]
                WifiDirectPeer(
                    deviceAddress = dev.deviceAddress,
                    deviceName = meta?.deviceName
                        ?: dev.deviceName.orEmpty().ifBlank { dev.deviceAddress },
                    status = dev.status,
                    lanDropDeviceId = meta?.deviceId,
                    tcpPort = meta?.port ?: TransferProtocol.DEFAULT_TCP_PORT,
                    isLanDropReceiver = meta != null
                )
            }
            .sortedWith(
                compareByDescending<WifiDirectPeer> { it.isLanDropReceiver }
                    .thenBy { it.status == WifiP2pDevice.CONNECTED }
                    .thenBy { it.deviceName.lowercase() }
            )
        _p2pPeers.value = mapped
    }

    companion object {
        private const val SERVICE_TYPE = "_landropx._tcp"
    }
}
