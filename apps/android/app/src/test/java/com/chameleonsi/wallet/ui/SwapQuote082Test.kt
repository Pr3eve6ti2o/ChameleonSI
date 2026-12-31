package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * route083 (ChameleonSI, 28 Dec 2026): horizontal
 * house route + routing name + timer, minimum-received
 * display removed, device warning banner removed, one
 * single Get quote -> Swipe to swap button, auto re-quote
 * on timer expiry.
 */
class SwapQuote082Test {

    private fun read(rel: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return File(if (a.exists()) a else b, rel).readText()
    }

    @Test
    fun routeVisualWithTimerAndNoMinimumBlock() {
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("SwapRouteVisual("))
        assertTrue(swap.contains("\"swap-route-visual\""))
        assertTrue(swap.contains("\"swap-quote-timer\""))
        assertTrue(swap.contains("R.string.swap_smart_routing"))
        assertFalse(swap.contains("R.string.swap_best_route"))
        assertTrue(swap.contains("SwapRouteCentre"))
        assertTrue(swap.contains("\"swap-route-horizontal\""))
        assertFalse(swap.contains("FromToArrow()"))
        assertFalse(swap.contains("SemanticColors.Warning"))
        assertTrue(swap.contains("\"swap-routing-name\""))
        assertFalse(swap.contains("swap-min-received-block"))
        assertFalse(swap.contains("SwapQuoteMinReceived(minReceivedText, estimateOnly"))
        assertFalse(swap.contains("DeviceTrustBanner("))
    }

    @Test
    fun oneSingleButtonGetQuoteBecomesSwipe() {
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("R.string.swap_get_quote"))
        assertTrue(swap.contains("R.string.swap_swipe_to_swap"))
        assertFalse(swap.contains("R.string.swap_confirm_swap"))
        assertFalse(swap.contains("R.string.swap_retry_quote"))
        assertFalse(swap.contains("R.string.swap_new_quote)"))
    }

    @Test
    fun autoRequoteOnExpiryWithRetryLoop() {
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("LaunchedEffect(quoteExpired, busy, requoteFailed)"))
        assertTrue(swap.contains("fetchQuote(isRequote = true)"))
    }

    @Test
    fun activityEmptyArtIsDocumentClock() {
        val widgets = read("ui/screens/Widgets.kt")
        assertTrue(widgets.contains("fun ActivityEmptyArt"))
        assertTrue(widgets.contains("drawActivityDocumentClock"))
        assertTrue(widgets.contains("\"activity-empty-art\""))
        assertFalse(widgets.contains("AppIcons.Clock"))
    }

    @Test
    fun nftEmptyArtIsImageBlock() {
        val widgets = read("ui/screens/Widgets.kt")
        assertTrue(widgets.contains("fun NftEmptyArt"))
        assertTrue(widgets.contains("drawNftImageBlock"))
        assertTrue(widgets.contains("\"nft-empty-art\""))
    }

    @Test
    fun twinsHaveNoMinimumOrDuplicateConfirm() {
        val sol = read("ui/screens/SolanaExtras.kt")
        assertFalse(sol.contains("solana_minimum_received"))
        assertFalse(sol.contains("jupiter-confirm"))
        val ton = read("ui/screens/NonEvmHistory.kt")
        assertFalse(ton.contains("swap_minimum_received"))
        assertFalse(ton.contains("ton-swap-confirm"))
    }
}
