package com.landropx.engine.protocol

import com.landropx.engine.model.LinkBand

data class BufferProfile(
    val chunkSizeBytes: Int,
    val socketBufferBytes: Int
)

/**
 * Pure-Kotlin adaptive I/O buffer tuner for Wi-Fi 6 / 5 GHz / 2.4 GHz / Hotspot and low-RAM devices.
 */
object AdaptiveBufferAdvisor {
    const val CHUNK_LOW_KB: Int = 64 * 1024
    const val CHUNK_24G_KB: Int = 128 * 1024
    const val CHUNK_MED_KB: Int = 256 * 1024
    const val CHUNK_HIGH_KB: Int = 512 * 1024

    fun advise(band: LinkBand, linkSpeedMbps: Int, isLowRamDevice: Boolean): BufferProfile {
        if (isLowRamDevice) {
            return BufferProfile(chunkSizeBytes = CHUNK_LOW_KB, socketBufferBytes = CHUNK_LOW_KB * 2)
        }
        return when (band) {
            LinkBand.WIFI_6,
            LinkBand.WIFI_5_GHZ -> {
                if (linkSpeedMbps > 150 || linkSpeedMbps <= 0) {
                    BufferProfile(chunkSizeBytes = CHUNK_HIGH_KB, socketBufferBytes = 2 * 1024 * 1024)
                } else {
                    BufferProfile(chunkSizeBytes = CHUNK_MED_KB, socketBufferBytes = 1024 * 1024)
                }
            }
            LinkBand.HOTSPOT -> {
                BufferProfile(chunkSizeBytes = CHUNK_MED_KB, socketBufferBytes = 1024 * 1024)
            }
            LinkBand.WIFI_2_4_GHZ -> {
                BufferProfile(chunkSizeBytes = CHUNK_24G_KB, socketBufferBytes = 512 * 1024)
            }
            LinkBand.OFFLINE -> {
                BufferProfile(chunkSizeBytes = CHUNK_LOW_KB, socketBufferBytes = CHUNK_LOW_KB * 2)
            }
        }
    }
}
