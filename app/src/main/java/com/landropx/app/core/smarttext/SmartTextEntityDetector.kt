package com.landropx.app.core.smarttext

import androidx.compose.runtime.Immutable

/**
 * Pure-Kotlin ReDoS-safe local entity detector for Smart Text.
 * Extracts ONLY OTPs, dialable phone numbers, and http/https URLs from bounded text (<= 16 KB).
 * Plain prose messages produce an empty list so UI renders zero extra chips.
 */
@Immutable
sealed interface SmartTextEntity {
    @Immutable
    data class Otp(val code: String) : SmartTextEntity

    @Immutable
    data class PhoneNumber(
        val display: String,
        val dialUri: String,
    ) : SmartTextEntity

    @Immutable
    data class WebUrl(val url: String) : SmartTextEntity
}

object SmartTextEntityDetector {
    const val MAX_TEXT_BYTES: Int = 16 * 1024

    // Linear, bounded character classes — zero nested quantifiers (ReDoS-safe).
    private val URL_REGEX = Regex("""https?://[A-Za-z0-9\-._~:/?#\[\]@!$&'()*+,;=%]{1,2048}""")

    private val OTP_CONTEXT_BEFORE_REGEX = Regex(
        """(?i)\b(?:otp|passcode|verification|verify|pin|security\s+code|auth\s+code|one-time\s+code|code)\b[^0-9\r\n]{0,20}(\d{4,8})\b""",
    )
    private val OTP_CONTEXT_AFTER_REGEX = Regex(
        """(?i)\b(\d{4,8})\b[^0-9\r\n]{0,20}\b(?:is\s+your\s+)?(?:otp|verification\s+code|security\s+code|passcode)\b""",
    )
    private val STANDALONE_OTP_REGEX = Regex("""^\s*(\d{4,8})\s*$""")

    // Flat bounded phone scan without nested quantifiers.
    private val PHONE_CANDIDATE_REGEX = Regex("""(?<![A-Za-z0-9.])\+?[0-9][0-9\s\-()]{5,18}[0-9](?![A-Za-z0-9.])""")
    private val DATE_LIKE_REGEX = Regex("""^(?:\d{4}[-/]\d{1,2}[-/]\d{1,2}|\d{1,2}[-/]\d{1,2}[-/]\d{2,4})$""")

    fun isWithinByteLimit(text: String): Boolean =
        text.toByteArray(Charsets.UTF_8).size <= MAX_TEXT_BYTES

    fun detect(rawText: String): List<SmartTextEntity> {
        if (rawText.isBlank()) return emptyList()
        if (!isWithinByteLimit(rawText)) return emptyList()

        val entities = ArrayList<SmartTextEntity>(4)
        val seenUrls = HashSet<String>()
        val seenOtps = HashSet<String>()
        val seenPhones = HashSet<String>()

        // Mask consumed spans with spaces so URL ports/IDs or OTPs are not re-matched downstream.
        val working = rawText.toCharArray()

        // 1. HTTP / HTTPS URLs
        for (match in URL_REGEX.findAll(rawText)) {
            val cleaned = trimTrailingUrlPunctuation(match.value)
            if (isValidHttpUrl(cleaned) && seenUrls.add(cleaned)) {
                entities.add(SmartTextEntity.WebUrl(cleaned))
                maskRange(working, match.range.first, match.range.first + cleaned.length)
            }
        }

        val afterUrls = String(working)

        // 2. Context-aware or standalone 4–8 digit OTP
        val standalone = STANDALONE_OTP_REGEX.matchEntire(afterUrls)
        if (standalone != null) {
            val code = standalone.groupValues[1]
            if (seenOtps.add(code)) {
                entities.add(SmartTextEntity.Otp(code))
                maskRange(working, standalone.groups[1]!!.range.first, standalone.groups[1]!!.range.last + 1)
            }
        } else {
            for (regex in listOf(OTP_CONTEXT_BEFORE_REGEX, OTP_CONTEXT_AFTER_REGEX)) {
                for (match in regex.findAll(afterUrls)) {
                    val codeGroup = match.groups[1] ?: continue
                    val code = codeGroup.value
                    if (seenOtps.add(code)) {
                        entities.add(SmartTextEntity.Otp(code))
                        maskRange(working, codeGroup.range.first, codeGroup.range.last + 1)
                    }
                }
            }
        }

        val afterOtps = String(working)

        // 3. Dialable Phone Numbers (7–15 digits, optional leading '+', reject dates/masked OTPs)
        for (match in PHONE_CANDIDATE_REGEX.findAll(afterOtps)) {
            val candidate = match.value.trim()
            if (DATE_LIKE_REGEX.matches(candidate)) continue

            val hasPlus = candidate.startsWith("+")
            val digitsOnly = candidate.filter { it.isDigit() }
            if (digitsOnly.length !in 7..15) continue
            // Avoid matching plain bare unformatted 7–8 digit IDs without separator unless '+' prefixed or 10+ digits.
            val hasPhoneFormatting = hasPlus || candidate.any { it == '-' || it == ' ' || it == '(' }
            if (!hasPhoneFormatting && digitsOnly.length < 10) continue

            val normalized = if (hasPlus) "+$digitsOnly" else digitsOnly
            if (seenPhones.add(normalized)) {
                entities.add(
                    SmartTextEntity.PhoneNumber(
                        display = candidate,
                        dialUri = "tel:$normalized",
                    ),
                )
            }
        }

        return entities
    }

    private fun maskRange(chars: CharArray, startInclusive: Int, endExclusive: Int) {
        val safeStart = startInclusive.coerceAtLeast(0)
        val safeEnd = endExclusive.coerceAtMost(chars.size)
        for (i in safeStart until safeEnd) {
            chars[i] = ' '
        }
    }

    private fun trimTrailingUrlPunctuation(raw: String): String {
        var end = raw.length
        while (end > 0) {
            val ch = raw[end - 1]
            val shouldTrim = when (ch) {
                '.', ',', ';', ':', '!', '?', '"', '\'', ']' -> true
                ')' -> raw.take(end).count { it == '(' } < raw.take(end).count { it == ')' }
                else -> false
            }
            if (!shouldTrim) break
            end--
        }
        return raw.substring(0, end)
    }

    private fun isValidHttpUrl(url: String): Boolean {
        val afterScheme = when {
            url.startsWith("https://", ignoreCase = true) -> url.substring(8)
            url.startsWith("http://", ignoreCase = true) -> url.substring(7)
            else -> return false
        }
        val host = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.isNotBlank() && '.' in host
    }
}
