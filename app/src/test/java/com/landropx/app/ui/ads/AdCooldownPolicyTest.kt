package com.landropx.app.ui.ads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdCooldownPolicyTest {

    @Test
    fun `blocks ad before 2 completed transfers and when offline or unloaded`() {
        val policy = AdCooldownPolicy(minCompletedTransfers = 2, cooldownSeconds = 120L)

        // 0 or 1 completed transfers -> strictly hidden.
        assertFalse(policy.shouldShowAd(nowMs = 1_000L, hasValidatedInternet = true, isAdLoaded = true))
        policy.recordTransferCompleted()
        assertFalse(policy.shouldShowAd(nowMs = 2_000L, hasValidatedInternet = true, isAdLoaded = true))

        // 2nd transfer completed, but offline -> collapses cleanly (false).
        policy.recordTransferCompleted()
        assertFalse(policy.shouldShowAd(nowMs = 3_000L, hasValidatedInternet = false, isAdLoaded = true))
        assertFalse(policy.shouldShowAd(nowMs = 3_000L, hasValidatedInternet = true, isAdLoaded = false))

        // Online + loaded + >= 2 transfers -> eligible.
        assertTrue(policy.shouldShowAd(nowMs = 3_000L, hasValidatedInternet = true, isAdLoaded = true))
    }

    @Test
    fun `enforces 120s cooldown after impression shown`() {
        val policy = AdCooldownPolicy(minCompletedTransfers = 2, cooldownSeconds = 120L)
        policy.recordTransferCompleted()
        policy.recordTransferCompleted()

        policy.recordImpressionShown(nowMs = 10_000L)
        assertFalse(policy.shouldShowAd(nowMs = 129_000L, hasValidatedInternet = true, isAdLoaded = true))
        assertTrue(policy.shouldShowAd(nowMs = 130_000L, hasValidatedInternet = true, isAdLoaded = true))
    }
}
