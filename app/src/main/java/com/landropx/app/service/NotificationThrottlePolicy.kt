package com.landropx.app.service

class NotificationThrottlePolicy(
    private val minIntervalMs: Long = DEFAULT_MIN_INTERVAL_MS,
) {
    private var lastDispatchedAtMs: Long = Long.MIN_VALUE
    private var lastKey: String? = null

    fun shouldEmit(
        nowMs: Long,
        stateKey: String,
        force: Boolean = false,
    ): Boolean {
        if (force || stateKey != lastKey || lastDispatchedAtMs == Long.MIN_VALUE) {
            lastDispatchedAtMs = nowMs
            lastKey = stateKey
            return true
        }
        if (nowMs - lastDispatchedAtMs >= minIntervalMs) {
            lastDispatchedAtMs = nowMs
            return true
        }
        return false
    }

    fun reset() {
        lastDispatchedAtMs = Long.MIN_VALUE
        lastKey = null
    }

    companion object {
        const val DEFAULT_MIN_INTERVAL_MS = 400L
    }
}
