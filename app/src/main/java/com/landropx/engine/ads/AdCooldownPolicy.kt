package com.landropx.engine.ads

/**
 * Pure-Kotlin frequency & cooldown guard for Transfer Complete ad placement.
 * Ensures zero ads during active transfers, onboarding, offline usage, or rapid back-to-back sends.
 */
class AdCooldownPolicy(
    private val minCooldownMs: Long = 120_000L,
    private val minCompletedTransfersBeforeFirstAd: Int = 2,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private var completedTransferCount: Int = 0
    private var lastImpressionAtMs: Long = Long.MIN_VALUE

    fun recordTransferCompleted(wasPartialOrCancelled: Boolean) {
        if (!wasPartialOrCancelled) {
            completedTransferCount++
        }
    }

    fun isEligible(isOnlineCapable: Boolean, isScreenTransferComplete: Boolean): Boolean {
        if (!isOnlineCapable || !isScreenTransferComplete) return false
        if (completedTransferCount < minCompletedTransfersBeforeFirstAd) return false
        if (lastImpressionAtMs == Long.MIN_VALUE) return true
        val elapsed = clockMs() - lastImpressionAtMs
        return elapsed >= minCooldownMs
    }

    fun markImpressionShown() {
        lastImpressionAtMs = clockMs()
    }
}
