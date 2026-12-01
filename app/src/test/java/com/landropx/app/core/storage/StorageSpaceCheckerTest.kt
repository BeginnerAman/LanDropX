package com.landropx.app.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSpaceCheckerTest {

    @Test
    fun `enforces 16MB minimum safety margin or 1 percent and rejects insufficient space`() {
        val provider = object : StorageSpaceProvider {
            override fun queryAvailableBytes(): Long = 100L * 1024L * 1024L
        }
        val checker = StorageSpaceChecker(provider)

        // 50 MB + 16 MB margin = 66 MB <= 100 MB -> accepted.
        val ok = checker.checkSpace(50L * 1024L * 1024L)
        assertTrue(ok.hasEnoughSpace)
        assertEquals(StorageSpaceChecker.MIN_SAFETY_MARGIN_BYTES, ok.safetyMarginBytes)

        // 90 MB + 16 MB margin = 106 MB > 100 MB -> rejected upfront.
        val fail = checker.checkSpace(90L * 1024L * 1024L)
        assertFalse(fail.hasEnoughSpace)
        assertEquals(106L * 1024L * 1024L, fail.totalNeededBytes)
        assertEquals(100L * 1024L * 1024L, fail.availableBytes)
    }

    @Test
    fun `scales safety margin to 1 percent for multi-gigabyte batches`() {
        val margin = StorageSpaceChecker.computeSafetyMargin(10L * 1024L * 1024L * 1024L)
        assertEquals((10L * 1024L * 1024L * 1024L) / 100L, margin)
    }
}
