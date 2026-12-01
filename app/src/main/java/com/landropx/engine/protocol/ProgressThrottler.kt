package com.landropx.engine.protocol

data class ProgressMetrics(
    val bytesTransferred: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val remainingSeconds: Long
)

/**
 * Throttles UI progress updates (>= 150ms or >= 512 KB) to prevent low-end GPU recomposition storms.
 */
class ProgressThrottler(
    private val totalBytes: Long,
    private val minIntervalMs: Long = 150L,
    private val minDeltaBytes: Long = 8L * 1024L * 1024L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val startedAtMs: Long = clockMs()
    private var lastEmitMs: Long = startedAtMs
    private var lastEmitBytes: Long = 0L

    fun onProgress(bytesTransferred: Long, force: Boolean = false): ProgressMetrics? {
        val now = clockMs()
        val elapsedSinceEmit = now - lastEmitMs
        val deltaBytes = bytesTransferred - lastEmitBytes
        val completed = totalBytes > 0L && bytesTransferred >= totalBytes

        if (!force && !completed && elapsedSinceEmit < minIntervalMs && deltaBytes < minDeltaBytes) {
            return null
        }

        lastEmitMs = now
        lastEmitBytes = bytesTransferred

        val totalElapsedMs = (now - startedAtMs).coerceAtLeast(1L)
        val speedBytesPerSec = ((bytesTransferred * 1000.0) / totalElapsedMs).toLong().coerceAtLeast(0L)
        val remainingBytes = (totalBytes - bytesTransferred).coerceAtLeast(0L)
        val remainingSeconds = if (speedBytesPerSec > 0L) {
            remainingBytes / speedBytesPerSec
        } else {
            0L
        }

        return ProgressMetrics(
            bytesTransferred = bytesTransferred,
            totalBytes = totalBytes,
            speedBytesPerSec = speedBytesPerSec,
            remainingSeconds = remainingSeconds
        )
    }

    fun elapsedSeconds(): Long = ((clockMs() - startedAtMs) / 1000L).coerceAtLeast(1L)
}
