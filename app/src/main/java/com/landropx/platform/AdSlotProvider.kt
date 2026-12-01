package com.landropx.platform

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.landropx.engine.ads.AdCooldownPolicy
import com.landropx.platform.network.LocalNetworkManager
import com.landropx.ui.components.GlassCard
import com.landropx.ui.theme.LanColors
import com.landropx.ui.theme.LanTypography

/**
 * Isolated monetization boundary.
 * Permitted ONLY on Transfer Complete screen below action buttons; collapses to 0.dp when offline or capped.
 */
interface AdSlotProvider {
    fun recordTransferCompleted(wasPartialOrCancelled: Boolean)

    @Composable
    fun TransferCompleteAdSlot(modifier: Modifier)
}

interface AdBannerAdapter {
    fun hasFillAvailable(): Boolean

    @Composable
    fun RenderBanner(modifier: Modifier)
}

class NoOpAdBannerAdapter : AdBannerAdapter {
    override fun hasFillAvailable(): Boolean = false

    @Composable
    override fun RenderBanner(modifier: Modifier) = Unit
}

class NoOpAdSlotProvider : AdSlotProvider {
    override fun recordTransferCompleted(wasPartialOrCancelled: Boolean) = Unit

    @Composable
    override fun TransferCompleteAdSlot(modifier: Modifier) = Unit
}

/**
 * Cooldown-enforced, offline-safe ad slot wrapper.
 * Collapses cleanly to 0.dp whenever offline, capped, or when no AdBannerAdapter fill exists.
 */
class GuardedAdSlotProvider(
    private val networkManager: LocalNetworkManager,
    private val cooldownPolicy: AdCooldownPolicy = AdCooldownPolicy(),
    private val bannerAdapter: AdBannerAdapter = NoOpAdBannerAdapter()
) : AdSlotProvider {

    override fun recordTransferCompleted(wasPartialOrCancelled: Boolean) {
        cooldownPolicy.recordTransferCompleted(wasPartialOrCancelled)
    }

    @Composable
    override fun TransferCompleteAdSlot(modifier: Modifier) {
        val isAllowed = remember {
            val online = networkManager.snapshot().hasValidatedInternet
            bannerAdapter.hasFillAvailable() && cooldownPolicy.isEligible(
                isOnlineCapable = online,
                isScreenTransferComplete = true
            )
        }
        if (!isAllowed) return

        LaunchedEffect(Unit) {
            cooldownPolicy.markImpressionShown()
        }

        GlassCard(
            modifier = modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            borderColor = LanColors.GlassBorder,
            contentPadding = PaddingValues(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Sponsored",
                    style = LanTypography.labelSmall,
                    color = LanColors.TextMuted
                )
                bannerAdapter.RenderBanner(modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
