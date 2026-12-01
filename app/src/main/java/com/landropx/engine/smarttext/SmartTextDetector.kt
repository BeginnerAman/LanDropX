package com.landropx.engine.smarttext

import com.landropx.engine.model.SmartTextAction
import com.landropx.engine.model.SmartTextActionType

/**
 * Offline, rule-based entity detector for OTP, Phone Numbers, and HTTP/HTTPS URLs.
 * Pure Kotlin with linear-time ReDoS-safe regexes and bounded 16 KB input.
 */
object SmartTextDetector {
    const val MAX_INPUT_LENGTH: Int = 16_384
    private const val MAX_ACTIONS_PER_NOTE: Int = 6

    private val URL_REGEX = Regex("(?i)\\bhttps?://[^\\s<>\"'\\]]+")

    private val OTP_KEYWORD_BEFORE_REGEX = Regex(
        "(?i)\\b(?:otp|one[\\s-]?time[\\s-]?(?:password|passcode|code)|verification\\s+code|security\\s+code|passcode|pin|verify|2fa|auth(?:entication)?\\s+code|login\\s+code)\\b[^0-9\\n]{0,24}(?<!\\d[.-])([0-9]{4,8})(?![0-9]|\\.[0-9]|-[0-9])\\b"
    )

    private val OTP_KEYWORD_AFTER_REGEX = Regex(
        "(?i)(?<!\\d[.-])\\b([0-9]{4,8})\\b(?![0-9]|\\.[0-9]|-[0-9])[^a-z0-9\\n]{1,12}(?:is\\s+your\\s+|for\\s+)?(?:otp|verification\\s+code|security\\s+code|passcode|pin|2fa)\\b"
    )

    private val OTP_STANDALONE_REGEX = Regex("^\\s*([0-9]{4,8})\\s*$")

    private val PHONE_CANDIDATE_REGEX = Regex(
        "(?<![\\w./-])(\\+?[0-9][0-9\\s\\-().]{5,18}[0-9])(?![\\w/])"
    )

    private val IPV4_SHAPE = Regex("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$")
    private val DATE_SHAPE = Regex("^(?:\\d{4}[-/.]\\d{1,2}[-/.]\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{2,4})$")

    private data class MatchedAction(
        val startOffset: Int,
        val action: SmartTextAction
    )

    fun detect(rawText: String): List<SmartTextAction> {
        if (rawText.isBlank()) return emptyList()
        val text = if (rawText.length > MAX_INPUT_LENGTH) rawText.substring(0, MAX_INPUT_LENGTH) else rawText

        val results = ArrayList<MatchedAction>()
        val occupiedSpans = ArrayList<IntRange>()

        // 1. URLs (http/https only)
        URL_REGEX.findAll(text).forEach { match ->
            val cleaned = trimUrlTrailingPunctuation(match.value)
            if (isSafeHttpUrl(cleaned)) {
                val endOffset = match.range.first + cleaned.length - 1
                occupiedSpans.add(match.range.first..endOffset)
                results.add(
                    MatchedAction(
                        startOffset = match.range.first,
                        action = SmartTextAction(
                            type = SmartTextActionType.URL,
                            label = "Open Link",
                            value = cleaned
                        )
                    )
                )
            }
        }

        // 2. OTPs (keyword-anchored or standalone 4..8 digit code)
        val otpMatches = sequence {
            yieldAll(OTP_KEYWORD_BEFORE_REGEX.findAll(text))
            yieldAll(OTP_KEYWORD_AFTER_REGEX.findAll(text))
            OTP_STANDALONE_REGEX.find(text)?.let { yield(it) }
        }
        otpMatches.forEach { match ->
            val group = match.groups[1] ?: return@forEach
            val span = group.range
            if (overlapsAny(span, occupiedSpans)) return@forEach
            occupiedSpans.add(span)
            results.add(
                MatchedAction(
                    startOffset = span.first,
                    action = SmartTextAction(
                        type = SmartTextActionType.OTP,
                        label = "Copy OTP",
                        value = group.value
                    )
                )
            )
        }

        // 3. Phone Numbers (safe ACTION_DIAL targets)
        PHONE_CANDIDATE_REGEX.findAll(text).forEach { match ->
            val group = match.groups[1] ?: return@forEach
            val span = group.range
            if (overlapsAny(span, occupiedSpans)) return@forEach

            val normalized = normalizePhoneCandidate(group.value) ?: return@forEach
            occupiedSpans.add(span)
            results.add(
                MatchedAction(
                    startOffset = span.first,
                    action = SmartTextAction(
                        type = SmartTextActionType.PHONE,
                        label = "Call",
                        value = normalized
                    )
                )
            )
        }

        return results
            .sortedBy { it.startOffset }
            .map { it.action }
            .distinctBy { it.type to it.value }
            .take(MAX_ACTIONS_PER_NOTE)
    }

    private fun overlapsAny(candidate: IntRange, existing: List<IntRange>): Boolean {
        return existing.any { span ->
            candidate.first <= span.last && span.first <= candidate.last
        }
    }

    private fun trimUrlTrailingPunctuation(raw: String): String {
        var s = raw
        while (s.isNotEmpty()) {
            val last = s.last()
            val shouldTrim = when (last) {
                '.', ',', ';', ':', '!', '?' -> true
                ')' -> s.count { it == ')' } > s.count { it == '(' }
                else -> false
            }
            if (!shouldTrim) break
            s = s.dropLast(1)
        }
        return s
    }

    private fun isSafeHttpUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return false
        val authority = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.isNotBlank() && '.' in authority || authority.startsWith("localhost", ignoreCase = true)
    }

    private fun normalizePhoneCandidate(raw: String): String? {
        val trimmed = raw.trim()
        if (IPV4_SHAPE.matches(trimmed) || DATE_SHAPE.matches(trimmed)) return null

        val hasPlus = trimmed.startsWith('+')
        val hasSeparator = trimmed.any { it == ' ' || it == '-' || it == '(' || it == ')' }
        val digits = buildString(trimmed.length) {
            for (ch in trimmed) {
                if (ch in '0'..'9') append(ch)
            }
        }

        if (digits.length !in 7..15) return null
        if (!hasPlus && !hasSeparator && digits.length !in 10..13) return null

        return if (hasPlus) "+$digits" else digits
    }
}
