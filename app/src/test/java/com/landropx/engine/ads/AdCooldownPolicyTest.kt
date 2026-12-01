package com.landropx.engine.ads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdCooldownPolicyTest {

    @Test
    fun `enforces minimum completed transfers offline guard and 120s cooldown`() {
        var now = 10_000L
        val policy = AdCooldownPolicy(
            minCooldownMs = 120_000L,
            minCompletedTransfersBeforeFirstAd = 2,
            clockMs = { now }
        )

        // Zero or 1 completed transfers -> not eligible
        assertFalse(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))
        policy.recordTransferCompleted(wasPartialOrCancelled = false)
        assertFalse(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))

        // Partial/cancelled transfers do not count toward threshold
        policy.recordTransferCompleted(wasPartialOrCancelled = true)
        assertFalse(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))

        // Second clean completion unlocks eligibility only when online and on Transfer Complete
        policy.recordTransferCompleted(wasPartialOrCancelled = false)
        assertFalse(policy.isEligible(isOnlineCapable = false, isScreenTransferComplete = true))
        assertFalse(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = false))
        assertTrue(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))

        // Showing an impression starts 120s cooldown
        policy.markImpressionShown()
        now += 119_000L
        assertFalse(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))

        now += 1_000L
        assertTrue(policy.isEligible(isOnlineCapable = true, isScreenTransferComplete = true))
    }
}
