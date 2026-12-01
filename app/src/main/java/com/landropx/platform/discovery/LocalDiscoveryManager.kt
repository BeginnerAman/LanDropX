package com.landropx.platform.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import com.landropx.engine.model.PeerDevice
import com.landropx.engine.protocol.TransferProtocol
import com.landropx.engine.util.MiniJson
import com.landropx.platform.network.LocalNetworkManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class DiscoveryMode(val label: String) {
    IDLE("Idle"),
    NSD("Wi-Fi Auto-Discovery"),
    UDP_FALLBACK("Wi-Fi Broadcast"),
    WIFI_DIRECT("Wi-Fi Direct"),
    MANUAL_ONLY("Manual IP / QR Mode")
}

data class DiscoveredEndpoint(
    val deviceId: String,
    val name: String,
    val ipAddress: String,
    val port: Int,
    val pin: String? = null,
    val nsdServiceName: String? = null,
    val lastSeenMs: Long = System.currentTimeMillis()
)

object PairingUri {
    fun build(ip: String, port: Int, deviceId: String, name: String, pin: String): String {
        val encName = URLEncoder.encode(name, "UTF-8")
        val encId = URLEncoder.encode(deviceId, "UTF-8")
        return "landropx://pair?ip=$ip&port=$port&id=$encId&name=$encName&pin=$pin"
    }

    fun parse(raw: String): DiscoveredEndpoint? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("landropx://", ignoreCase = true)) {
            val query = trimmed.substringAfter('?', "")
            if (query.isEmpty()) return null
            val params = LinkedHashMap<String, String>()
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq > 0) {
                    val k = pair.substring(0, eq)
                    val v = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
                    params[k] = v
                }
            }
            val ip = params["ip"]?.takeIf { isValidIpv4(it) } ?: return null
            val port = params["port"]?.toIntOrNull()?.takeIf { it in 1024..65535 } ?: TransferProtocol.DEFAULT_TCP_PORT
            val id = params["id"].orEmpty().ifBlank { "manual-$ip" }
            val name = params["name"].orEmpty().ifBlank { ip }
            val pin = params["pin"]
            return DiscoveredEndpoint(deviceId = id, name = name, ipAddress = ip, port = port, pin = pin)
        }

        // Raw IP or IP:Port fallback
        val hostPart = trimmed.substringBefore(':')
        if (!isValidIpv4(hostPart)) return null
        val portPart = if (':' in trimmed) {
            trimmed.substringAfter(':').toIntOrNull()?.takeIf { it in 1024..65535 } ?: return null
        } else {
            TransferProtocol.DEFAULT_TCP_PORT
        }
        return DiscoveredEndpoint(
            deviceId = "manual-$hostPart:$portPart",
            name = hostPart,
            ipAddress = hostPart,
            port = portPart
        )
    }

    private fun isValidIpv4(ip: String): Boolean {
        val parts = ip.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val n = part.toIntOrNull() ?: return false
            n in 0..255
        }
    }
}

/**
 * Dual-layer local peer discovery: NSD (_landropx._tcp.) primary + UDP beacon fallback (47821).
 * Always releases MulticastLock on stop.
 */
class LocalDiscoveryManager(
    private val context: Context,
    private val networkManager: LocalNetworkManager
) {
    private val nsdManager: NsdManager? = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager: WifiManager? = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

    private val _mode = MutableStateFlow(DiscoveryMode.IDLE)
    val mode: StateFlow<DiscoveryMode> = _mode.asStateFlow()

    private val endpointsByKey = ConcurrentHashMap<String, DiscoveredEndpoint>()
    private val _peers = MutableStateFlow<List<PeerDevice>>(emptyList())
    val peers: StateFlow<List<PeerDevice>> = _peers.asStateFlow()

    private val resolveMutex = Mutex()
    private var scopeJob: Job? = null
    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var localDeviceId: String = ""

    fun start(
        scope: CoroutineScope,
        deviceId: String,
        deviceName: String,
        tcpPort: Int,
        advertiseSelf: Boolean,
        browsePeers: Boolean
    ) {
        stop()
        localDeviceId = deviceId
        endpointsByKey.clear()
        _peers.value = emptyList()

        acquireMulticastLock()
        _mode.value = DiscoveryMode.NSD

        if (advertiseSelf) {
            registerNsdService(deviceId, deviceName, tcpPort)
        }
        if (browsePeers) {
            startNsdBrowse(scope)
        }

        // Start UDP beacon listener + periodic broadcaster as seamless fallback for OEM hotspots
        scopeJob = scope.launch(Dispatchers.IO) {
            if (browsePeers) {
                launch { listenUdpBeacons() }
            }
            if (advertiseSelf) {
                launch { broadcastUdpBeacons(deviceId, deviceName, tcpPort) }
            }
            while (isActive) {
                delay(4000L)
                pruneStalePeers()
            }
        }
    }

    fun stop() {
        scopeJob?.cancel()
        scopeJob = null

        registrationListener?.let { listener ->
            runCatching { nsdManager?.unregisterService(listener) }
        }
        registrationListener = null

        discoveryListener?.let { listener ->
            runCatching { nsdManager?.stopServiceDiscovery(listener) }
        }
        discoveryListener = null

        releaseMulticastLock()
        _mode.value = DiscoveryMode.IDLE
    }

    fun findEndpoint(deviceId: String): DiscoveredEndpoint? {
        return endpointsByKey.values.firstOrNull { it.deviceId == deviceId }
    }

    suspend fun awaitPeerIp(expectedDeviceId: String?, timeoutMs: Long = 12_000L): String? {
        val started = System.currentTimeMillis()
        while (System.currentTimeMillis() - started < timeoutMs) {
            val matched = if (!expectedDeviceId.isNullOrBlank()) {
                findEndpoint(expectedDeviceId)?.ipAddress
            } else {
                null
            }
            val p2pFallback = endpointsByKey.values
                .filter { it.ipAddress.startsWith("192.168.49.") }
                .maxByOrNull { it.lastSeenMs }
                ?.ipAddress
            val resolved = matched ?: p2pFallback
            if (!resolved.isNullOrBlank()) return resolved
            delay(250L)
        }
        return null
    }

    private fun registerNsdService(deviceId: String, deviceName: String, tcpPort: Int) {
        val mgr = nsdManager ?: run {
            _mode.value = DiscoveryMode.UDP_FALLBACK
            return
        }
        val info = NsdServiceInfo().apply {
            serviceName = "LanDropX-${deviceId.take(6)}"
            serviceType = SERVICE_TYPE
            port = tcpPort
            setAttribute("id", deviceId)
            setAttribute("name", deviceName.take(40))
            setAttribute("v", "1")
        }

        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                if (_mode.value == DiscoveryMode.NSD) _mode.value = DiscoveryMode.UDP_FALLBACK
            }
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
        }
        registrationListener = listener
        runCatching {
            mgr.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _mode.value = DiscoveryMode.UDP_FALLBACK
        }
    }

    private fun startNsdBrowse(scope: CoroutineScope) {
        val mgr = nsdManager ?: run {
            _mode.value = DiscoveryMode.UDP_FALLBACK
            return
        }
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("landropx", ignoreCase = true)) return
                scope.launch(Dispatchers.IO) {
                    resolveServiceSerialized(mgr, serviceInfo)
                }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val removed = endpointsByKey.entries.removeIf {
                    it.key == serviceInfo.serviceName || it.value.nsdServiceName == serviceInfo.serviceName
                }
                if (removed) publishPeers()
            }
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                _mode.value = DiscoveryMode.UDP_FALLBACK
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        discoveryListener = listener
        runCatching {
            mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        }.onFailure {
            _mode.value = DiscoveryMode.UDP_FALLBACK
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun resolveServiceSerialized(mgr: NsdManager, info: NsdServiceInfo) {
        resolveMutex.withLock {
            runCatching {
                val latch = kotlinx.coroutines.CompletableDeferred<NsdServiceInfo?>()
                mgr.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        latch.complete(null)
                    }
                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        latch.complete(resolved)
                    }
                })
                val resolved = kotlinx.coroutines.withTimeoutOrNull(2500L) { latch.await() } ?: return@withLock
                val hostIp = resolved.host?.hostAddress ?: return@withLock
                val attrs = resolved.attributes
                val idBytes = attrs["id"]
                val peerId = idBytes?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() } ?: resolved.serviceName
                if (peerId == localDeviceId) return@withLock

                val peerName = attrs["name"]?.let { String(it, Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
                    ?: resolved.serviceName
                val endpoint = DiscoveredEndpoint(
                    deviceId = peerId,
                    name = peerName,
                    ipAddress = hostIp,
                    port = resolved.port,
                    nsdServiceName = resolved.serviceName
                )
                endpointsByKey[peerId] = endpoint
                publishPeers()
            }
        }
    }

    private suspend fun listenUdpBeacons() {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                soTimeout = 1500
                bind(InetSocketAddress(TransferProtocol.DEFAULT_UDP_PORT))
            }
            val buf = ByteArray(1024)
            val packet = DatagramPacket(buf, buf.size)
            while (kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive == true) {
                try {
                    socket.receive(packet)
                    val senderIp = packet.address?.hostAddress ?: continue
                    val raw = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                    val map = runCatching { MiniJson.parseObject(raw, 1024) }.getOrNull() ?: continue
                    if (map["t"] != "ldx_beacon") continue
                    val peerId = (map["id"] as? String).orEmpty().take(64)
                    if (peerId.isEmpty() || peerId == localDeviceId) continue
                    val peerName = (map["name"] as? String).orEmpty().ifBlank { senderIp }.take(48)
                    val port = (map["port"] as? Number)?.toInt() ?: TransferProtocol.DEFAULT_TCP_PORT

                    val isNewViaUdp = !endpointsByKey.containsKey(peerId)
                    endpointsByKey[peerId] = DiscoveredEndpoint(
                        deviceId = peerId,
                        name = peerName,
                        ipAddress = senderIp,
                        port = port
                    )
                    if (isNewViaUdp && _mode.value == DiscoveryMode.NSD) {
                        _mode.value = DiscoveryMode.UDP_FALLBACK
                    }
                    publishPeers()
                } catch (_: java.net.SocketTimeoutException) {
                    // Expected polling timeout so coroutine cancellation stays responsive
                }
            }
        } catch (_: Throwable) {
            if (_mode.value == DiscoveryMode.UDP_FALLBACK) {
                _mode.value = DiscoveryMode.MANUAL_ONLY
            }
        } finally {
            runCatching { socket?.close() }
        }
    }

    fun sendImmediateBeacon(targetIp: String, deviceId: String, deviceName: String, tcpPort: Int) {
        runCatching {
            val payload = MiniJson.stringify(
                mapOf(
                    "t" to "ldx_beacon",
                    "id" to deviceId,
                    "name" to deviceName.take(40),
                    "port" to tcpPort
                )
            ).toByteArray(Charsets.UTF_8)
            val addr = InetAddress.getByName(targetIp)
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.send(DatagramPacket(payload, payload.size, addr, TransferProtocol.DEFAULT_UDP_PORT))
            }
        }
    }

    private suspend fun broadcastUdpBeacons(deviceId: String, deviceName: String, tcpPort: Int) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
            }
            val payload = MiniJson.stringify(
                mapOf(
                    "t" to "ldx_beacon",
                    "id" to deviceId,
                    "name" to deviceName.take(40),
                    "port" to tcpPort
                )
            ).toByteArray(Charsets.UTF_8)

            val globalBroadcast = InetAddress.getByName("255.255.255.255")
            while (kotlinx.coroutines.currentCoroutineContext()[Job]?.isActive == true) {
                val snap = networkManager.snapshot()
                val targets = (listOfNotNull(snap.broadcastAddress) +
                    networkManager.allLanBroadcastAddresses() +
                    globalBroadcast).distinctBy { it.hostAddress }
                for (target in targets) {
                    runCatching {
                        socket.send(DatagramPacket(payload, payload.size, target, TransferProtocol.DEFAULT_UDP_PORT))
                    }
                }
                delay(2000L)
            }
        } catch (_: Throwable) {
            // Non-fatal: manual IP/QR remains available
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun pruneStalePeers() {
        val cutoff = System.currentTimeMillis() - 15_000L
        val removed = endpointsByKey.entries.removeIf { it.value.lastSeenMs < cutoff }
        if (removed) publishPeers()
    }

    private fun publishPeers() {
        _peers.value = endpointsByKey.values
            .sortedBy { it.name.lowercase() }
            .map { ep ->
                PeerDevice(
                    deviceId = ep.deviceId,
                    name = ep.name,
                    isTrusted = false,
                    isOnline = true,
                    ipAddress = ep.ipAddress
                )
            }
    }

    private fun acquireMulticastLock() {
        if (multicastLock?.isHeld == true) return
        runCatching {
            multicastLock = wifiManager?.createMulticastLock("LanDropX:Discovery")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun releaseMulticastLock() {
        runCatching {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        }
        multicastLock = null
    }

    companion object {
        private const val SERVICE_TYPE = "_landropx._tcp."
    }
}
