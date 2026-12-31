package com.chameleonsi.wallet.ui

/**
 * REMAINS054: when Home shows the stale-prices banner.
 *
 * 0.10.53 latched the neutral banner only inside the
 * price-fetch catch, but nothing triggered a refresh when
 * connectivity was lost (no ConnectivityManager anywhere,
 * no periodic Home refresh), and refreshAll runs balances
 * (~55s fan-out) before prices — so airplane mode on Home
 * showed no banner after 10s, zero holdings or not.
 *
 * Connectivity loss is itself the evidence: figures on
 * screen become last-known the moment the network drops.
 * Caution (yellow) stays reserved for a nonzero holding
 * with no price at all; everything else with displayed
 * figures is the neutral "Showing last known prices."
 * Coming back online never clears the banner by itself —
 * only a price fetch that actually lands does.
 */
object StaleBannerPolicy {

    data class Decision(val caution: Boolean, val neutral: Boolean)

    /** Network lost while figures are on screen. */
    fun onConnectivityLost(
        hasDisplayedPrices: Boolean,
        hasUnpricedNonzero: Boolean,
        cautionAlreadyLatched: Boolean,
    ): Decision = when {
        hasUnpricedNonzero || cautionAlreadyLatched ->
            Decision(caution = true, neutral = false)
        hasDisplayedPrices ->
            Decision(caution = false, neutral = true)
        else -> Decision(caution = false, neutral = false)
    }

    /**
     * A price fetch failed. Zero holdings with displayed
     * (cached/previous) figures still get the neutral
     * banner even when the merged map came back empty —
     * the figures on screen are what is stale.
     */
    fun onPriceFetchFailed(
        cautionStale: Boolean,
        mergedEmpty: Boolean,
        hasDisplayedPrices: Boolean,
    ): Decision = when {
        cautionStale -> Decision(caution = true, neutral = false)
        !mergedEmpty || hasDisplayedPrices ->
            Decision(caution = false, neutral = true)
        else -> Decision(caution = false, neutral = false)
    }
}
