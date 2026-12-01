package com.landropx.app.core.transfer

object AdaptiveChunkSizer {
    const val CHUNK_64_KB = 64 * 1024
    const val CHUNK_128_KB = 128 * 1024
    const val CHUNK_256_KB = 256 * 1024
    private const val THREE_GB_BYTES = 3L * 1024L * 1024L * 1024L

    fun selectChunkBytes(
        isLowRamDevice: Boolean,
        totalRamBytes: Long,
        frequencyMhz: Int?,
    ): Int {
        if (isLowRamDevice || totalRamBytes < THREE_GB_BYTES) {
            return CHUNK_64_KB
        }
        if (frequencyMhz != null && frequencyMhz in 1 until 3000) {
            return CHUNK_64_KB
        }
        if (frequencyMhz != null && frequencyMhz >= 4900) {
            return CHUNK_256_KB
        }
        return CHUNK_128_KB
    }

    fun selectMaxSupportedStreams(
        isLowRamDevice: Boolean,
        totalRamBytes: Long,
        frequencyMhz: Int?,
    ): Int {
        if (isLowRamDevice || totalRamBytes < THREE_GB_BYTES) {
            return 2
        }
        if (frequencyMhz != null && frequencyMhz in 1 until 3000) {
            return 2
        }
        return 4
    }

    fun selectStreamCount(
        totalFiles: Int,
        isLowRamDevice: Boolean,
        totalRamBytes: Long,
        frequencyMhz: Int?,
    ): Int {
        if (totalFiles <= 1) return 1
        val cap = selectMaxSupportedStreams(isLowRamDevice, totalRamBytes, frequencyMhz)
        return when {
            cap <= 2 -> 2
            totalFiles <= 6 -> 3
            else -> 4
        }.coerceIn(2, cap)
    }
}
