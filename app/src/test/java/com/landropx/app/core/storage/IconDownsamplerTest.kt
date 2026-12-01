package com.landropx.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class IconDownsamplerTest {

    @Test
    fun `cache keys encode target pixel dimension deterministically`() {
        assertEquals("apk:com.example.app@120", IconDownsampler.appCacheKey("com.example.app", 120))
        assertEquals("media:/storage/pic.jpg@96", IconDownsampler.mediaCacheKey("/storage/pic.jpg", 96))
        assertEquals("apk:pkg@1", IconDownsampler.appCacheKey("pkg", 0))
    }

    @Test
    fun `computeInSampleSize returns power-of-two downsampling factor without upsampling`() {
        // 4000x3000 -> half=2000x1500; /8=250x187 (>=120) -> 16 (/16=125x93 stops loop, keeping height >= 120)
        assertEquals(16, IconDownsampler.computeInSampleSize(4000, 3000, 120))
        // 4096x4096 -> half=2048; /16=128 (>=120) -> steps to 32 (4096 / 32 = 128 >= 120)
        assertEquals(32, IconDownsampler.computeInSampleSize(4096, 4096, 120))
        assertEquals(1, IconDownsampler.computeInSampleSize(100, 100, 120))
        assertEquals(1, IconDownsampler.computeInSampleSize(0, 0, 120))
    }

    @Test
    fun `computeFitDimensions preserves aspect ratio and avoids scaling small bitmaps up`() {
        assertEquals(80 to 60, IconDownsampler.computeFitDimensions(80, 60, 120))
        assertEquals(120 to 90, IconDownsampler.computeFitDimensions(400, 300, 120))
        assertEquals(60 to 120, IconDownsampler.computeFitDimensions(500, 1000, 120))
        assertEquals(120 to 120, IconDownsampler.computeFitDimensions(0, -5, 120))
    }

    @Test
    fun `estimateBitmapKb returns accurate ARGB_8888 kilobyte estimate with 1 KB floor`() {
        // 120 * 120 * 4 = 57600 bytes -> ceil(57600 / 1024) = 57 KB
        assertEquals(57, IconDownsampler.estimateBitmapKb(120, 120))
        // 16 * 16 * 4 = 1024 -> 1 KB
        assertEquals(1, IconDownsampler.estimateBitmapKb(16, 16))
        assertEquals(1, IconDownsampler.estimateBitmapKb(0, 0))
    }
}
