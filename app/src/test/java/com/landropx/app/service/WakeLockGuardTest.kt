package com.landropx.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeLockGuardTest {

    @Test
    fun `acquires bounded timeout, renews after threshold, and guarantees release`() {
        val acquiredTimeouts = mutableListOf<Long>()
        var releaseCount = 0

        val fakeHandle = object : WakeLockHandle {
            override var isHeld: Boolean = false
            override fun acquire(timeoutMs: Long) {
                isHeld = true
                acquiredTimeouts.add(timeoutMs)
            }

            override fun release() {
                if (isHeld) {
                    isHeld = false
                    releaseCount++
                }
            }
        }

        val guard = WakeLockGuard(
            handle = fakeHandle,
            maxTimeoutMs = 30 * 60 * 1000L,
            renewThresholdMs = 5 * 60 * 1000L,
        )

        guard.ensureActive(nowMs = 1_000L)
        assertTrue(guard.isActive)
        assertEquals(listOf(30 * 60 * 1000L), acquiredTimeouts)

        // Within renew threshold -> does not re-acquire unnecessarily.
        guard.ensureActive(nowMs = 60_000L)
        assertEquals(1, acquiredTimeouts.size)

        // Past renew threshold -> renews bounded timeout.
        guard.ensureActive(nowMs = 400_000L)
        assertEquals(2, acquiredTimeouts.size)

        // Guaranteed release & idempotency.
        guard.releaseSafely()
        guard.releaseSafely()
        assertFalse(guard.isActive)
        assertEquals(1, releaseCount)
    }
}
