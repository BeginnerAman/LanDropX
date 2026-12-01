package com.landropx.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Isolated monetization boundary.
 * Active only on Transfer Complete screen in Phase 4; collapses to 0.dp when disabled/offline.
 */
interface AdSlotProvider {
    @Composable
    fun TransferCompleteAdSlot(modifier: Modifier)
}

class NoOpAdSlotProvider : AdSlotProvider {
    @Composable
    override fun TransferCompleteAdSlot(modifier: Modifier) {
        // Intentionally renders 0.dp during Phases 1-3 and when offline/capped.
    }
}
