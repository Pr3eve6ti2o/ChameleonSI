package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.ui.screens.poolDescribesToken
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 25 Dec 2026 token/sort orders: smooth unified chart,
 * red texts and pool chip removed, pool-identity data
 * gate, About expander, Activity above Market, no-data
 * button, Appearance chart style, sort menu whole labels.
 */
class TokenPageOrdersTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    @Test
    fun poolGateExactAddressOnly() {
        fun stats(baseIsToken: Boolean?, baseSymbol: String?) =
            com.chameleonsi.wallet.market.PairStats(
                pairAddress = "0xpool", chartPairAddress = null,
                dexId = "uniswap",
                priceUsd = java.math.BigDecimal.ONE,
                changeH24 = null, changeH6 = null, changeH1 = null,
                volumeH24 = null, liquidityUsd = null,
                marketCap = null, fdv = null,
                pairBaseSymbol = baseSymbol,
                poolBaseIsToken = baseIsToken,
            )
        // Exact base address proved at parse: renders.
        assertTrue(poolDescribesToken(stats(true, "CELO")))
        // Quote-side (stCELO/CELO): never CELO's Market.
        assertFalse(poolDescribesToken(stats(false, "stCELO")))
        // Same-symbol impostor base: symbol never passes.
        assertFalse(poolDescribesToken(stats(false, "CELO")))
        // Unknown/null identity: never passes.
        assertFalse(poolDescribesToken(stats(null, "CELO")))
        assertFalse(poolDescribesToken(stats(null, null)))
    }

    @Test
    fun chartStyleStoredRoundTrip() {
        assertEquals(
            ChartStyle.CANDLES,
            ChartStylePolicy.fromStored(
                ChartStylePolicy.storedValue(ChartStyle.CANDLES),
            ),
        )
        assertEquals(ChartStyle.SMOOTH, ChartStylePolicy.fromStored(null))
        assertEquals(ChartStyle.SMOOTH, ChartStylePolicy.fromStored("junk"))
    }

    @Test
    fun redTextsAndPoolChipGone() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val anatomy = read("ui/screens/TokenPageAnatomy.kt")
        assertFalse(portfolio.contains("stats-pool-context"))
        assertFalse(portfolio.contains("freshness-balance"))
        assertFalse(anatomy.contains("reason,"))
        assertTrue(portfolio.contains("freshnessText = null"))
        assertTrue(portfolio.contains("poolDescribesToken"))
        assertTrue(portfolio.contains("TokenNoDataSection"))
        assertTrue(portfolio.contains("token-activity-expander"))
        assertTrue(portfolio.contains("token-about-expander"))
        // Activity expander precedes the Market section item.
        assertTrue(
            portfolio.indexOf("token-activity-expander") <
                portfolio.indexOf("TokenMarketSection(\n                        stats = stats,"),
        )
    }

    @Test
    fun smoothChartNoDashNoSparseDots() {
        val chart = read("ui/screens/PriceChart.kt")
        assertTrue(chart.contains("smoothLinePath"))
        assertFalse(chart.contains("dashPathEffect"))
        assertFalse(chart.contains("ChartPointRadius"))
    }

    @Test
    fun sortMenuWholeLabelsAndCheckSlot() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("MenuSortWidth"))
        assertTrue(portfolio.contains("AppIcons.CheckOutline"))
        assertFalse(portfolio.contains("\"✓ \""))
    }

    @Test
    fun appearanceChartStyleSwitchWired() {
        val settings = read("ui/screens/Settings.kt")
        assertTrue(settings.contains("appearance-chart-style"))
        assertTrue(settings.contains("setChartStyle"))
        val vm = read("ui/WalletViewModel.kt")
        assertTrue(vm.contains("ChartStylePolicy.PREF_KEY"))
    }

    @Test
    fun athAtlNoDateDescriptionFull() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertFalse(portfolio.contains("MMM yyyy"))
        assertTrue(portfolio.contains("description never cropped"))
        assertFalse(portfolio.contains("token-about-pool"))
        assertFalse(portfolio.contains("token-about-dexscreener"))
    }
}
