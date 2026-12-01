package com.landropx.app.core.transfer

import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveChunkSizerTest {

    private val fourGb = 4L * 1024L * 1024L * 1024L
    private val twoGb = 2L * 1024L * 1024L * 1024L

    @Test
    fun `selects 64KB on low RAM or 2_4GHz band`() {
        assertEquals(
            AdaptiveChunkSizer.CHUNK_64_KB,
            AdaptiveChunkSizer.selectChunkBytes(isLowRamDevice = true, totalRamBytes = fourGb, frequencyMhz = 5180),
        )
        assertEquals(
            AdaptiveChunkSizer.CHUNK_64_KB,
            AdaptiveChunkSizer.selectChunkBytes(isLowRamDevice = false, totalRamBytes = twoGb, frequencyMhz = 5180),
        )
        assertEquals(
            AdaptiveChunkSizer.CHUNK_64_KB,
            AdaptiveChunkSizer.selectChunkBytes(isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 2412),
        )
    }

    @Test
    fun `selects 256KB on 5GHz or Wi-Fi 6 with sufficient RAM and 128KB default`() {
        assertEquals(
            AdaptiveChunkSizer.CHUNK_256_KB,
            AdaptiveChunkSizer.selectChunkBytes(isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 5180),
        )
        assertEquals(
            AdaptiveChunkSizer.CHUNK_128_KB,
            AdaptiveChunkSizer.selectChunkBytes(isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = null),
        )
    }

    @Test
    fun `selects 1 stream for single file and 2 to 4 streams for multi-file batches`() {
        assertEquals(1, AdaptiveChunkSizer.selectStreamCount(1, isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 5180))
        assertEquals(2, AdaptiveChunkSizer.selectStreamCount(12, isLowRamDevice = true, totalRamBytes = fourGb, frequencyMhz = 5180))
        assertEquals(2, AdaptiveChunkSizer.selectStreamCount(12, isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 2412))
        assertEquals(3, AdaptiveChunkSizer.selectStreamCount(4, isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 5180))
        assertEquals(4, AdaptiveChunkSizer.selectStreamCount(25, isLowRamDevice = false, totalRamBytes = fourGb, frequencyMhz = 5180))
    }
}
