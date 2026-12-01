package com.landropx.app.core.smarttext

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

@Immutable
data class SmartTextEntry(
    val id: String,
    val text: String,
    val sourceLabel: String,
    val timestampMs: Long,
    val entities: List<SmartTextEntity>,
)

sealed interface TextPublishOutcome {
    data class Published(val entry: SmartTextEntry) : TextPublishOutcome
    data object EmptyText : TextPublishOutcome
    data object PayloadTooLarge : TextPublishOutcome
}

/**
 * Shared thread-safe state holder for Smart Text synced across Phone-to-Phone TCP
 * (0x50 TEXT_SYNC) and Laptop HTTP (/api/text). Strictly bounded <= 16 KB UTF-8.
 */
class SmartTextSyncManager(
    private val maxHistory: Int = 30,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
    private val _entries = MutableStateFlow<List<SmartTextEntry>>(emptyList())
    val entries: StateFlow<List<SmartTextEntry>> = _entries.asStateFlow()

    @Volatile
    private var tcpSenderHook: ((String) -> Boolean)? = null

    fun attachTcpSender(hook: ((String) -> Boolean)?) {
        tcpSenderHook = hook
    }

    fun latestEntry(): SmartTextEntry? = _entries.value.firstOrNull()

    fun publishLocalText(
        rawText: String,
        sourceLabel: String = "This phone",
    ): Pair<TextPublishOutcome, Boolean> {
        val outcome = addValidatedEntry(rawText, sourceLabel)
        val forwardedOverTcp = if (outcome is TextPublishOutcome.Published) {
            tcpSenderHook?.invoke(outcome.entry.text) ?: false
        } else {
            false
        }
        return outcome to forwardedOverTcp
    }

    fun onRemoteTextReceived(
        rawText: String,
        sourceLabel: String,
    ): TextPublishOutcome = addValidatedEntry(rawText, sourceLabel)

    fun clearAll() {
        _entries.value = emptyList()
    }

    private fun addValidatedEntry(rawText: String, sourceLabel: String): TextPublishOutcome {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return TextPublishOutcome.EmptyText
        if (!SmartTextEntityDetector.isWithinByteLimit(trimmed)) {
            return TextPublishOutcome.PayloadTooLarge
        }

        val entry = SmartTextEntry(
            id = UUID.randomUUID().toString(),
            text = trimmed,
            sourceLabel = sourceLabel.ifBlank { "Peer" },
            timestampMs = clockMs(),
            entities = SmartTextEntityDetector.detect(trimmed),
        )
        _entries.update { current ->
            val deduplicated = if (current.firstOrNull()?.text == entry.text) {
                current.drop(1)
            } else {
                current
            }
            (listOf(entry) + deduplicated).take(maxHistory)
        }
        return TextPublishOutcome.Published(entry)
    }
}
