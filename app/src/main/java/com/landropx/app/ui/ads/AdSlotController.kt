package com.landropx.app.ui.ads

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.gms.ads.AdListener
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.landropx.app.BuildConfig

data class AdSlotUiState(
    val isEligible: Boolean = false,
    val bannerUnitId: String = BuildConfig.ADMOB_BANNER_ID,
)

interface AdSlotController {
    fun onTransferCompleted()
    fun currentUiState(nowMs: Long = System.currentTimeMillis()): AdSlotUiState
    fun hasValidatedInternet(): Boolean
    fun onAdImpressionDisplayed(nowMs: Long = System.currentTimeMillis())
}

/**
 * Isolated Google Mobile Ads controller.
 * Never initializes or requests ads when offline or before eligibility thresholds are met.
 * Note: ONLY this controller inspects NET_CAPABILITY_VALIDATED; offline transfers never do.
 */
class AdMobAdSlotController(
    context: Context,
    private val policy: AdCooldownPolicy = AdCooldownPolicy(),
) : AdSlotController {
    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager

    @Volatile
    private var sdkInitialized = false

    override fun onTransferCompleted() {
        policy.recordTransferCompleted()
    }

    override fun hasValidatedInternet(): Boolean {
        val cm = connectivityManager ?: return false
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    override fun currentUiState(nowMs: Long): AdSlotUiState {
        val online = hasValidatedInternet()
        val eligible = online && policy.isCooldownAndCountSatisfied(nowMs)
        if (eligible && !sdkInitialized) {
            sdkInitialized = true
            runCatching { MobileAds.initialize(appContext) }
        }
        return AdSlotUiState(
            isEligible = eligible,
            bannerUnitId = BuildConfig.ADMOB_BANNER_ID,
        )
    }

    override fun onAdImpressionDisplayed(nowMs: Long) {
        policy.recordImpressionShown(nowMs)
    }
}

/**
 * Renders the quiet Transfer Complete ad slot strictly >= 24.dp below primary actions.
 * Collapses cleanly to 0.dp (zero layout footprint) when offline, ineligible, or failed to load.
 */
@Composable
fun QuietTransferCompleteAdSlot(
    controller: AdSlotController,
    sessionKey: String,
) {
    val context = LocalContext.current
    val slotState = remember(sessionKey) { controller.currentUiState() }
    if (!slotState.isEligible) {
        // Strictly 0.dp height collapse when offline or under cooldown/count cap.
        return
    }

    var adLoaded by remember(sessionKey) { mutableStateOf(false) }
    var adFailed by remember(sessionKey) { mutableStateOf(false) }

    if (adFailed) {
        return
    }

    val adView = remember(sessionKey) {
        AdView(context).apply {
            setAdSize(AdSize.BANNER)
            adUnitId = slotState.bannerUnitId
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            adListener = object : AdListener() {
                override fun onAdLoaded() {
                    if (controller.hasValidatedInternet()) {
                        adLoaded = true
                        controller.onAdImpressionDisplayed()
                    } else {
                        adFailed = true
                    }
                }

                override fun onAdFailedToLoad(error: LoadAdError) {
                    adFailed = true
                }
            }
        }
    }

    LaunchedEffect(adView) {
        runCatching {
            adView.loadAd(AdRequest.Builder().build())
        }.onFailure {
            adFailed = true
        }
    }

    DisposableEffect(adView) {
        onDispose {
            runCatching { adView.destroy() }
        }
    }

    if (adLoaded) {
        Spacer(modifier = Modifier.height(24.dp))
    }

    AndroidView(
        factory = { adView },
        modifier = if (adLoaded) {
            Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        } else {
            // Keep height strictly 0.dp until creative loads cleanly.
            Modifier
                .fillMaxWidth()
                .height(0.dp)
        },
        update = { view ->
            view.visibility = if (adLoaded) View.VISIBLE else View.GONE
        },
    )
}
