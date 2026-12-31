package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * route083 (ChameleonSI, 28 Dec 2026): Swap route visual is an
 * horizontal route in house style, idea kept,
 * icon style and colour not copied from the reference; Activity Retry reruns every network.
 */
class Route083Test {

    private fun read(rel: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return File(if (a.exists()) a else b, rel).readText()
    }

    @Test
    fun swapRouteIsHorizontalHouseStyle() {
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("SwapRouteEndpoint"))
        assertTrue(swap.contains("SwapRouteCentre"))
        assertTrue(swap.contains("\"swap-route-horizontal\""))
        assertTrue(swap.contains("R.string.swap_smart_routing"))
        assertTrue(swap.contains("\"swap-quote-timer\""))
        // The copied reference anatomy stays gone.
        assertFalse(swap.contains("R.string.swap_best_route"))
        assertFalse(swap.contains("FromToArrow()"))
        assertFalse(swap.contains("SemanticColors.Warning"))
    }

    @Test
    fun feesRouteAndRelayRemovedDetailsOnly() {
        val swap = read("ui/screens/Swap.kt")
        assertFalse(swap.contains("swap-fees-route"))
        assertFalse(swap.contains("swap-fees-sheet"))
        assertFalse(swap.contains("swap_fees_and_route"))
        assertFalse(swap.contains("swap-relay-comparison"))
        assertFalse(swap.contains("swap_relay_comparison"))
        // Details carries estimate fee, impact, route, rate,
        // slippage.
        assertTrue(swap.contains("\"swap-details-estimate-fee\""))
        assertTrue(swap.contains("\"swap-details-impact\""))
        assertTrue(swap.contains("R.string.swap_estimate_fee"))
        assertTrue(swap.contains("HouseDetailsExpander"))
    }

    @Test
    fun activityRetryRerunsEveryNetwork() {
        val activity = read("ui/screens/Activity.kt")
        assertTrue(activity.contains("activityRetryNonce"))
        assertTrue(activity.contains("activityRetryNonce++"))
        assertTrue(activity.contains("Semaphore(4)"))
        assertTrue(activity.contains("withTimeoutOrNull(20_000)"))
        val vm = read("ui/WalletViewModel.kt")
        assertTrue(vm.contains("activityJobs.forEach { it.cancel() }"))
        assertTrue(vm.contains("activityJobs += viewModelScope.launch"))
    }
}

