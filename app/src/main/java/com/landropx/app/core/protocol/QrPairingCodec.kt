package com.landropx.app.core.protocol

import com.landropx.app.core.storage.TransferRole
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

data class QrPairingPayload(
    val ipv4: String,
    val port: Int,
    val pin: String,
    val hostRole: TransferRole,
) {
    /**
     * Transfer direction is immutable: if host is SENDER, scanning peer MUST be RECEIVER;
     * if host is RECEIVER (broken-camera swap), scanning peer MUST be SENDER.
     */
    fun expectedConnectorRole(): TransferRole = hostRole.opposite()
}

object QrPairingCodec {
    const val DEFAULT_CONTROL_PORT = 49200
    private const val SCHEME = "ldx"
    private const val HOST_V2 = "v2"
    private val PIN_CHARS = "0123456789".toCharArray()
    private val IPV4_REGEX = Regex("^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)$")

    fun generatePin(random: SecureRandom = SecureRandom()): String {
        return buildString(6) {
            repeat(6) {
                append(PIN_CHARS[random.nextInt(PIN_CHARS.size)])
            }
        }
    }

    fun encode(payload: QrPairingPayload): String {
        require(isValidIpv4(payload.ipv4)) { "Invalid IPv4 address: ${payload.ipv4}" }
        require(payload.port in 1..65535) { "Invalid port: ${payload.port}" }
        require(isValidPin(payload.pin)) { "Invalid PIN" }

        val enc = StandardCharsets.UTF_8.name()
        val roleChar = if (payload.hostRole == TransferRole.SENDER) "S" else "R"
        return buildString {
            append(SCHEME).append("://").append(HOST_V2)
            append("?ip=").append(URLEncoder.encode(payload.ipv4, enc))
            append("&port=").append(payload.port)
            append("&pin=").append(URLEncoder.encode(payload.pin, enc))
            append("&hostRole=").append(roleChar)
        }
    }

    fun decode(rawUri: String): QrPairingPayload? {
        val trimmed = rawUri.trim()
        if (!trimmed.startsWith("$SCHEME://$HOST_V2", ignoreCase = true)) return null
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        if (!uri.scheme.equals(SCHEME, ignoreCase = true)) return null
        if (!uri.host.equals(HOST_V2, ignoreCase = true)) return null

        val params = parseQueryParams(uri.rawQuery ?: return null)
        val ip = params["ip"] ?: return null
        val port = params["port"]?.toIntOrNull() ?: return null
        val pin = params["pin"] ?: return null
        val roleCode = params["hostRole"]?.uppercase() ?: return null

        val hostRole = when (roleCode) {
            "S" -> TransferRole.SENDER
            "R" -> TransferRole.RECEIVER
            else -> return null
        }

        if (!isValidIpv4(ip) || port !in 1..65535 || !isValidPin(pin)) return null
        return QrPairingPayload(
            ipv4 = ip,
            port = port,
            pin = pin,
            hostRole = hostRole,
        )
    }

    fun parseManualInput(
        ipAndOptionalPort: String,
        pin: String,
        localTransferRole: TransferRole,
    ): QrPairingPayload? {
        val trimmedEndpoint = ipAndOptionalPort.trim()
        val colonIdx = trimmedEndpoint.lastIndexOf(':')
        val ip: String
        val port: Int
        if (colonIdx > 0) {
            ip = trimmedEndpoint.substring(0, colonIdx).trim()
            port = trimmedEndpoint.substring(colonIdx + 1).trim().toIntOrNull() ?: return null
        } else {
            ip = trimmedEndpoint
            port = DEFAULT_CONTROL_PORT
        }

        val cleanPin = pin.trim()
        if (!isValidIpv4(ip) || port !in 1..65535 || !isValidPin(cleanPin)) return null
        return QrPairingPayload(
            ipv4 = ip,
            port = port,
            pin = cleanPin,
            hostRole = localTransferRole.opposite(),
        )
    }

    fun isValidIpv4(ip: String): Boolean = IPV4_REGEX.matches(ip)

    fun isValidPin(pin: String): Boolean =
        pin.length in 4..8 && pin.all { it.isLetterOrDigit() }

    private fun parseQueryParams(rawQuery: String): Map<String, String> {
        val enc = StandardCharsets.UTF_8.name()
        val map = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            val eq = pair.indexOf('=')
            if (eq <= 0) continue
            val key = URLDecoder.decode(pair.substring(0, eq), enc)
            val value = URLDecoder.decode(pair.substring(eq + 1), enc)
            map[key] = value
        }
        return map
    }
}
