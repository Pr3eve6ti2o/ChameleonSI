package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * route084 (ChameleonSI, 28 Dec 2026): Swap route horizontal
 * again — asset, smart routing, asset — in original house
 * style. The idea is kept; the reference icon style, badge
 * and colour are not copied.
 */
class Route084Test {

    private fun read(rel: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return File(if (a.exists()) a else b, rel).readText()
    }

    @Test
    fun routeIsHorizontalWithHouseCentre() {
        val swap = read("ui/screens/Swap.kt")
        val visual = swap.substringAfter("fun SwapRouteVisual(")
            .substringBefore("fun SwapFreshnessPillLive")
        assertTrue(visual.contains("\"swap-route-horizontal\""))
        assertTrue(visual.contains("SwapRouteEndpoint("))
        assertTrue(visual.contains("SwapRouteCentre("))
        assertTrue(visual.contains("R.string.swap_smart_routing"))
        assertTrue(visual.contains("\"swap-routing-name\""))
        assertTrue(visual.contains("\"swap-quote-timer\""))
        // Horizontal order: from endpoint, centre, to endpoint.
        val from = visual.indexOf("\"swap-route-from\"")
        val centre = visual.indexOf("\"swap-route-centre\"")
        val to = visual.indexOf("\"swap-route-to\"")
        assertTrue(from in 0 until centre)
        assertTrue(centre in 0 until to)
        // Copied reference anatomy stays gone; vertical too.
        assertFalse(visual.contains("swap_best_route"))
        assertFalse(visual.contains("Best route"))
        assertFalse(visual.contains("SemanticColors.Warning"))
        assertFalse(visual.contains("SwapRouteLedger"))
        assertFalse(visual.contains("FromToArrow()"))
    }

    @Test
    fun fromToLabelsAlignChainStart() {
        val swap = read("ui/screens/Swap.kt")
        val header = swap.substringAfter("fun SwapPanelHeader(")
            .substringBefore("fun SwapFlipDisc")
        // token085: measured wider-label slot — pill closer
        // to From/To, both chain starts still aligned.
        assertTrue(header.contains("rememberTextMeasurer()"))
        assertTrue(header.contains("Modifier.width(labelWidth)"))
        assertFalse(
            header.contains(
                "SizeTokens.TouchTarget + Spacing.sm",
            ),
        )
    }
}
