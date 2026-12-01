package com.landropx.app.core.http

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Pure-JVM encoder/decoder for offline pairing QR payloads displayed on the Laptop browser screen
 * and scanned by the Phone camera: `landropx-web://pair?token=<token>`.
 */
object WebPairingQrCodec {
    private const val SCHEME = "landropx-web"
    private const val HOST = "pair"

    fun buildPayload(token: String): String =
        "$SCHEME://$HOST?token=${URLEncoder.encode(token.trim(), "UTF-8")}"

    fun parseToken(rawPayload: String): String? {
        val trimmed = rawPayload.trim()
        if (!trimmed.startsWith("$SCHEME://$HOST", ignoreCase = true)) {
            return null
        }
        val query = trimmed.substringAfter('?', missingDelimiterValue = "")
        if (query.isBlank()) return null

        val params = query.split('&')
        for (pair in params) {
            val eqIdx = pair.indexOf('=')
            if (eqIdx <= 0) continue
            val key = pair.substring(0, eqIdx).trim()
            val value = runCatching {
                URLDecoder.decode(pair.substring(eqIdx + 1), "UTF-8")
            }.getOrDefault("").trim()
            if (key.equals("token", ignoreCase = true) && value.length in 6..64) {
                return value
            }
        }
        return null
    }
}
