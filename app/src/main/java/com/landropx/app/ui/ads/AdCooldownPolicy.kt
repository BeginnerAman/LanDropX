package com.landropx.app.ui.ads

/**
 * Pure JVM policy enforcing quiet non-intrusive ad eligibility:
 * - >= 2 completed transfers
 * - >= 120 seconds cooldown since last ad impression
 * - Active validated internet connectivity + loaded ad creative
 */
class AdCooldownPolicy(
    private val minCompletedTransfers: Int = MIN_COMPLETED_TRANSFERS,
    private val cooldownSeconds: Long = COOLDOWN_SECONDS,
) {
    private var completedTransfers: Int = 0
    private var lastImpressionAtMs: Long? = null

    val completedCount: Int
        get() = completedTransfers

    fun recordTransferCompleted() {
        completedTransfers++
    }

    fun recordImpressionShown(nowMs: Long) {
        lastImpressionAtMs = nowMs
    }

    fun isCooldownAndCountSatisfied(nowMs: Long): Boolean {
        if (completedTransfers < minCompletedTransfers) return false
        val lastMs = lastImpressionAtMs ?: return true
        val elapsedSeconds = (nowMs - lastMs) / 1000L
        return elapsedSeconds >= cooldownSeconds
    }

    fun shouldShowAd(
        nowMs: Long,
        hasValidatedInternet: Boolean,
        isAdLoaded: Boolean,
    ): Boolean {
        if (!hasValidatedInternet || !isAdLoaded) return false
        return isCooldownAndCountSatisfied(nowMs)
    }

    companion object {
        const val MIN_COMPLETED_TRANSFERS = 2
        const val COOLDOWN_SECONDS = 120L
    }
}
