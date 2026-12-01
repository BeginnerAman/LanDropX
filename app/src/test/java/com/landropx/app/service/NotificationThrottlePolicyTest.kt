package com.landropx.app.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationThrottlePolicyTest {

    @Test
    fun `throttles rapid progress ticks under 400ms and allows immediate state transitions`() {
        val policy = NotificationThrottlePolicy(minIntervalMs = 400L)

        assertTrue(policy.shouldEmit(nowMs = 1_000L, stateKey = "SENDER:false:1"))
        assertFalse(policy.shouldEmit(nowMs = 1_150L, stateKey = "SENDER:false:1"))
        assertFalse(policy.shouldEmit(nowMs = 1_399L, stateKey = "SENDER:false:1"))
        assertTrue(policy.shouldEmit(nowMs = 1_400L, stateKey = "SENDER:false:1"))

        // State change (e.g., paused or next file) bypasses throttle immediately.
        assertTrue(policy.shouldEmit(nowMs = 1_420L, stateKey = "SENDER:true:1"))
        assertTrue(policy.shouldEmit(nowMs = 1_430L, stateKey = "SENDER:true:1", force = true))
    }
}
