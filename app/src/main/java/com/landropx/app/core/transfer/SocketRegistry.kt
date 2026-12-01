package com.landropx.app.core.transfer

import com.landropx.app.core.storage.TargetFileHandle
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Thread-safe owner for all active sockets, channels, file descriptors, and incomplete targets.
 * Closing on Cancel immediately unblocks blocking I/O and deletes incomplete .part/pending files;
 * closing on unexpected drop or pause preserves partial targets for byte-level resume.
 */
class SocketRegistry {
    private val closeables = ConcurrentHashMap.newKeySet<Closeable>()
    private val activeTargets = ConcurrentHashMap.newKeySet<TargetFileHandle>()
    private val cancelledFlag = AtomicBoolean(false)

    val isCancelled: Boolean
        get() = cancelledFlag.get()

    fun resetForNewSession() {
        cancelledFlag.set(false)
        closeables.clear()
        activeTargets.clear()
    }

    fun markCancelled() {
        cancelledFlag.set(true)
    }

    fun <T : Closeable> register(resource: T): T {
        if (cancelledFlag.get()) {
            runCatching { resource.close() }
            return resource
        }
        closeables.add(resource)
        return resource
    }

    fun unregister(resource: Closeable?) {
        if (resource != null) {
            closeables.remove(resource)
        }
    }

    fun registerIncompleteTarget(target: TargetFileHandle) {
        activeTargets.add(target)
    }

    fun unregisterTarget(target: TargetFileHandle) {
        activeTargets.remove(target)
    }

    fun closeQuietly(resource: Closeable?) {
        if (resource == null) return
        closeables.remove(resource)
        runCatching { resource.close() }
    }

    fun closeAllImmediately(deleteIncompleteTargets: Boolean) {
        closeAllExcept(keep = null, deleteIncompleteTargets = deleteIncompleteTargets)
    }

    fun closeAllExcept(keep: Closeable?, deleteIncompleteTargets: Boolean) {
        cancelledFlag.set(true)
        val snapshot = closeables.toList()
        for (resource in snapshot) {
            if (resource === keep) continue
            closeables.remove(resource)
            runCatching { resource.close() }
        }

        val targets = activeTargets.toList()
        activeTargets.clear()
        for (target in targets) {
            if (deleteIncompleteTargets) {
                runCatching { target.abortAndDelete() }
            } else {
                runCatching { target.closePreservingPartial() }
            }
        }
    }
}
