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
}
