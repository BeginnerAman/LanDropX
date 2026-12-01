package com.landropx.engine.protocol

import com.landropx.engine.model.LinkBand
import org.junit.Assert.assertEquals
import org.junit.Test

class AdaptiveBufferAdvisorTest {

    @Test
    fun `wifi 6 and high speed 5ghz use 256kb chunks on normal ram devices`() {
        val w6 = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_6, 1200, isLowRamDevice = false)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_HIGH_KB, w6.chunkSizeBytes)

        val w5 = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_5_GHZ, 866, isLowRamDevice = false)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_HIGH_KB, w5.chunkSizeBytes)
    }

    @Test
    fun `hotspot uses 128kb and 2_4ghz uses 64kb chunks`() {
        val hs = AdaptiveBufferAdvisor.advise(LinkBand.HOTSPOT, 0, isLowRamDevice = false)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_MED_KB, hs.chunkSizeBytes)

        val w24 = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_2_4_GHZ, 72, isLowRamDevice = false)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_LOW_KB, w24.chunkSizeBytes)
    }

    @Test
    fun `low ram device clamps buffers to 64kb regardless of wifi speed`() {
        val lowRam = AdaptiveBufferAdvisor.advise(LinkBand.WIFI_6, 2400, isLowRamDevice = true)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_LOW_KB, lowRam.chunkSizeBytes)
        assertEquals(AdaptiveBufferAdvisor.CHUNK_LOW_KB * 2, lowRam.socketBufferBytes)
    }
}
