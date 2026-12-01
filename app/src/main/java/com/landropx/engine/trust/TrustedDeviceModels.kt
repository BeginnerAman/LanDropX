package com.landropx.engine.trust

import com.landropx.engine.model.PeerDevice
import com.landropx.engine.util.MiniJson
import java.security.MessageDigest
import java.security.SecureRandom

data class TrustedDeviceRecord(
    val deviceId: String,
    val name: String,
    val authToken: String,
    val lastIp: String? = null,
    val lastPort: Int = 47822,
    val lastSeenMs: Long = 0L,
    val p2pAddress: String? = null
)

/**
 * Pure-Kotlin trusted device serializer, challenge-proof generator/verifier, and discovery merger.
 */
object TrustedDeviceCodec {
    private val HEX_CHARS = "0123456789abcdef".toCharArray()
    private val random = SecureRandom()

    fun generateRandomToken(byteCount: Int = 16): String {
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        return toHex(bytes)
    }

    fun computeAuthProof(sharedToken: String, targetDeviceId: String): String {
        if (sharedToken.isBlank() || targetDeviceId.isBlank()) return ""
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$sharedToken:$targetDeviceId".toByteArray(Charsets.UTF_8))
        return toHex(digest)
    }

    fun verifyAuthProof(record: TrustedDeviceRecord?, receiverDeviceId: String, providedProof: String): Boolean {
        if (record == null || providedProof.isBlank()) return false
        val expected = computeAuthProof(record.authToken, receiverDeviceId)
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            providedProof.toByteArray(Charsets.UTF_8)
        )
    }

    fun encodeList(records: List<TrustedDeviceRecord>): String {
        val payload = mapOf(
            "devices" to records.map { r ->
                mapOf(
                    "deviceId" to r.deviceId,
                    "name" to r.name,
                    "authToken" to r.authToken,
                    "lastIp" to r.lastIp,
                    "lastPort" to r.lastPort,
                    "lastSeenMs" to r.lastSeenMs,
                    "p2pAddress" to r.p2pAddress
                )
            }
        )
        return MiniJson.stringify(payload)
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeList(json: String): List<TrustedDeviceRecord> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val root = MiniJson.parseObject(json, maxChars = 131_072)
            val rawDevices = root["devices"] as? List<*> ?: return emptyList()
            rawDevices.mapNotNull { entry ->
                val map = entry as? Map<*, *> ?: return@mapNotNull null
                val id = (map["deviceId"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = (map["name"] as? String).orEmpty().ifBlank { "LanDropX Peer" }
                val token = (map["authToken"] as? String).orEmpty()
                val ip = map["lastIp"] as? String
                val port = (map["lastPort"] as? Number)?.toInt() ?: 47822
                val lastSeen = (map["lastSeenMs"] as? Number)?.toLong() ?: 0L
                val p2pAddr = (map["p2pAddress"] as? String)?.takeIf { it.isNotBlank() }
                TrustedDeviceRecord(id, name, token, ip, port, lastSeen, p2pAddr)
            }
        }.getOrDefault(emptyList())
    }

    fun mergeWithDiscovered(
        trusted: List<TrustedDeviceRecord>,
        discoveredOnline: List<PeerDevice>
    ): List<PeerDevice> {
        val onlineById = discoveredOnline.associateBy { it.deviceId }
        val onlineByP2p = discoveredOnline.mapNotNull { peer ->
            peer.p2pAddress?.takeIf { it.isNotBlank() }?.let { it to peer }
        }.toMap()
        val merged = ArrayList<PeerDevice>()
        val seenIds = HashSet<String>()
        val seenP2p = HashSet<String>()

        // 1. Trusted devices first (online trusted peers prioritized at the front)
        val sortedTrusted = trusted.sortedWith(
            compareByDescending<TrustedDeviceRecord> {
                onlineById.containsKey(it.deviceId) || (!it.p2pAddress.isNullOrBlank() && onlineByP2p.containsKey(it.p2pAddress))
            }.thenByDescending { it.lastSeenMs }
        )
        for (record in sortedTrusted) {
            val live = onlineById[record.deviceId] ?: record.p2pAddress?.let { onlineByP2p[it] }
            seenIds.add(record.deviceId)
            live?.deviceId?.let { seenIds.add(it) }
            val resolvedP2p = live?.p2pAddress ?: record.p2pAddress
            if (!resolvedP2p.isNullOrBlank()) seenP2p.add(resolvedP2p)
            merged.add(
                PeerDevice(
                    deviceId = record.deviceId,
                    name = live?.name ?: record.name,
                    isTrusted = true,
                    isOnline = live != null,
                    ipAddress = live?.ipAddress ?: record.lastIp,
                    p2pAddress = resolvedP2p
                )
            )
        }

        // 2. Newly discovered untrusted nearby devices
        for (peer in discoveredOnline) {
            val p2pMatch = !peer.p2pAddress.isNullOrBlank() && !seenP2p.add(peer.p2pAddress)
            if (seenIds.add(peer.deviceId) && !p2pMatch) {
                merged.add(peer.copy(isTrusted = false))
            }
        }
        return merged
    }

    private fun toHex(bytes: ByteArray): String {
        val out = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            out[i * 2] = HEX_CHARS[v ushr 4]
            out[i * 2 + 1] = HEX_CHARS[v and 0x0F]
        }
        return String(out)
    }
}
