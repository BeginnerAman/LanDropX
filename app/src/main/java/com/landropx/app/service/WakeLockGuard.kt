package com.landropx.app.service

import android.content.Context
import android.os.PowerManager

interface WakeLockHandle {
    val isHeld: Boolean
    fun acquire(timeoutMs: Long)
    fun release()
}

class AndroidWakeLockHandle(
    context: Context,
    tag: String = "LanDropX:TransferLock",
) : WakeLockHandle {
    private val powerManager = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val wakeLock: PowerManager.WakeLock? = powerManager?.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK,
        tag,
    )?.apply {
        setReferenceCounted(false)
    }

    override val isHeld: Boolean
        get() = runCatching { wakeLock?.isHeld == true }.getOrDefault(false)

    override fun acquire(timeoutMs: Long) {
        runCatching {
            wakeLock?.acquire(timeoutMs)
        }
    }

    override fun release() {
        runCatching {
            if (wakeLock?.isHeld == true) {
                wakeLock.release()
            }
        }
    }
}

/**
 * Manages a bounded PARTIAL_WAKE_LOCK so screen-off local Wi-Fi transfers stay at full speed
 * while guaranteeing release on pause, completion, cancel, or service destruction.
 */
class WakeLockGuard(
    private val handle: WakeLockHandle,
    private val maxTimeoutMs: Long = MAX_WAKE_LOCK_TIMEOUT_MS,
    private val renewThresholdMs: Long = RENEW_INTERVAL_MS,
) {
    private var lastAcquireAtMs: Long = 0L

    val isActive: Boolean
        get() = handle.isHeld

    fun ensureActive(nowMs: Long = System.currentTimeMillis()) {
        if (!handle.isHeld || nowMs - lastAcquireAtMs >= renewThresholdMs) {
            lastAcquireAtMs = nowMs
            handle.acquire(maxTimeoutMs)
        }
    }

    fun releaseSafely() {
        lastAcquireAtMs = 0L
        handle.release()
    }

    companion object {
        const val MAX_WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
        const val RENEW_INTERVAL_MS = 5L * 60L * 1000L
    }
}
