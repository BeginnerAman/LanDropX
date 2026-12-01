package com.landropx.engine.http

import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

data class LaptopPairChallenge(
    val token: String,
    val secret: String,
    val qrPayload: String,
    @Volatile var approved: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Manages laptop browser session challenges paired by scanning a QR rendered on the laptop screen.
 * Pure Kotlin, thread-safe, zero Android dependencies.
 */
class LaptopPairingManager(
    private val maxEntries: Int = 16
) {
    private val random = SecureRandom()
    private val challenges = ConcurrentHashMap<String, LaptopPairChallenge>()

    fun createChallenge(): LaptopPairChallenge {
        pruneOldestIfNeeded()
        val token = randomUrlToken(14)
        val secret = randomUrlToken(8)
        val payload = "$QR_SCHEME?t=$token&s=$secret"
        val challenge = LaptopPairChallenge(token = token, secret = secret, qrPayload = payload)
        challenges[token] = challenge
        return challenge
    }

    fun approveFromScannedQr(rawQr: String): Boolean {
        val (token, secret) = parseQrPayload(rawQr) ?: return false
        val challenge = challenges[token] ?: return false
        val ok = MessageDigest.isEqual(
            challenge.secret.toByteArray(Charsets.UTF_8),
            secret.toByteArray(Charsets.UTF_8)
        )
        if (ok) {
            challenge.approved = true
        }
        return ok
    }

    fun isChallengeApproved(token: String?): Boolean {
        if (token.isNullOrBlank()) return false
        return challenges[token]?.approved == true
    }

    fun clearAll() {
        challenges.clear()
    }

    private fun pruneOldestIfNeeded() {
        if (challenges.size < maxEntries) return
        val oldest = challenges.values.minByOrNull { it.createdAtMs } ?: return
        challenges.remove(oldest.token)
    }

    private fun randomUrlToken(byteCount: Int): String {
        val alphabet = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
        val bytes = ByteArray(byteCount)
        random.nextBytes(bytes)
        val chars = CharArray(byteCount)
        for (i in bytes.indices) {
            chars[i] = alphabet[(bytes[i].toInt() and 0xFF) % alphabet.length]
        }
        return String(chars)
    }

    companion object {
        const val QR_SCHEME = "landropx://lt"

        fun parseQrPayload(raw: String): Pair<String, String>? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(QR_SCHEME, ignoreCase = true)) return null
            val query = trimmed.substringAfter('?', "")
            if (query.isEmpty()) return null
            var token = ""
            var secret = ""
            for (pair in query.split('&')) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = pair.substring(0, eq)
                val value = runCatching { URLDecoder.decode(pair.substring(eq + 1), "UTF-8") }.getOrDefault("")
                if (key == "t") token = value
                if (key == "s") secret = value
            }
            if (token.isBlank() || secret.isBlank()) return null
            return token to secret
        }
    }
}
