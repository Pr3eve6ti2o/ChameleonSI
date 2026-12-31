package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.market.Candle
import com.chameleonsi.wallet.market.ChartPoint
import com.chameleonsi.wallet.market.ChartRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal

/**
 * Fix1224 P3 (rows 7/10/11, R3–R6): candles keep-prior +
 * split-half sanity, saved-pair write/restore decisions,
 * token-anatomy / Swap affordance source pins.
 */
class Fix1224P3TokenSendSwapTest {

    private fun candle(epoch: Long, close: String) = Candle(
        epochSeconds = epoch,
        open = BigDecimal(close),
        high = BigDecimal(close),
        low = BigDecimal(close),
        close = BigDecimal(close),
        volume = null,
    )

    private fun prior(key: String, candles: List<Candle>) = AssetMarketUi(
        assetKey = key,
        stats = null,
        points = listOf(ChartPoint(1, BigDecimal("100"))),
        range = ChartRange.H24,
        loading = false,
        candles = candles,
    )

    @Test
    fun fallbackPublishKeepsPriorCandlesEvm() {
        val candles = listOf(candle(1, "100"), candle(2, "101"))
        val kept = MarketRefreshPolicy.keepPriorCandles(
            prior("42220:native", candles), "42220:native",
            ChartRange.H24, emptyList(),
        )
        assertEquals(candles, kept)
        // Failed-refresh publish with landed fallback points
        // and no candles keeps them too.
        val state = MarketRefreshPolicy.failedRefreshState(
            prior = prior("42220:native", candles),
            points = listOf(ChartPoint(3, BigDecimal("100"))),
            candles = emptyList(),
            chartLanded = true,
            chartAttemptFailed = false,
            fetchedAtMillis = 10L,
            chartIsFallback = true,
        )
        assertEquals(candles, state.candles)
    }

    @Test
    fun keepPriorCandlesSplAndRangeGuard() {
        val candles = listOf(candle(1, "100"), candle(2, "101"))
        assertEquals(
            candles,
            MarketRefreshPolicy.keepPriorCandles(
                prior("solana:mint", candles), "solana:mint",
                ChartRange.H24, emptyList(),
            ),
        )
        // A different range never inherits candles.
        assertTrue(
            MarketRefreshPolicy.keepPriorCandles(
                prior("solana:mint", candles), "solana:mint",
                ChartRange.D7, emptyList(),
            ).isEmpty(),
        )
        // A real new series wins over the prior.
        val fresh = listOf(candle(5, "99"), candle(6, "98"))
        assertEquals(
            fresh,
            MarketRefreshPolicy.keepPriorCandles(
                prior("solana:mint", candles), "solana:mint",
                ChartRange.H24, fresh,
            ),
        )
    }

    @Test
    fun sanityKeepsTheSaneHalf() {
        val points = listOf(
            ChartPoint(1, BigDecimal("100")),
            ChartPoint(2, BigDecimal("101")),
        )
        val wrongScale = listOf(candle(1, "1"), candle(2, "1"))
        val (keptPoints, keptCandles) = MarketRefreshPolicy.saneSeries(
            BigDecimal("100"), points, wrongScale,
        )
        assertEquals(points, keptPoints)
        assertTrue(keptCandles.isEmpty())
        val (noPoints, saneCandles) = MarketRefreshPolicy.saneSeries(
            BigDecimal("100"),
            listOf(ChartPoint(1, BigDecimal("1"))),
            listOf(candle(1, "100"), candle(2, "101")),
        )
        assertTrue(noPoints.isEmpty())
        assertEquals(2, saneCandles.size)
    }

    @Test
    fun tooNewPublishKeepsPriorCandles() {
        // ChartTooNew carries no series; the keep-prior rule
        // is what the loader applies before publish.
        val candles = listOf(candle(1, "100"), candle(2, "101"))
        val state = MarketRefreshPolicy.failedRefreshState(
            prior = prior("1:native", candles),
            points = emptyList(),
            candles = emptyList(),
            chartLanded = false,
            chartAttemptFailed = false,
            fetchedAtMillis = 10L,
            chartTooNew = true,
        )
        assertEquals(candles, state.candles)
    }

    @Test
    fun savedPairWritesOnlyOnPickOrFlip() {
        assertTrue(
            SwapSavedPairPolicy.shouldWrite(
                SwapSavedPairPolicy.Origin.PICK,
            ),
        )
        assertTrue(
            SwapSavedPairPolicy.shouldWrite(
                SwapSavedPairPolicy.Origin.FLIP,
            ),
        )
        assertFalse(
            SwapSavedPairPolicy.shouldWrite(
                SwapSavedPairPolicy.Origin.AUTO_DEFAULT,
            ),
        )
        assertFalse(
            SwapSavedPairPolicy.shouldWrite(
                SwapSavedPairPolicy.Origin.PRESELECTION,
            ),
        )
        assertFalse(
            SwapSavedPairPolicy.shouldWrite(
                SwapSavedPairPolicy.Origin.RESTORE,
            ),
        )
    }

    @Test
    fun savedPairEncodeDecodeRoundTrips() {
        assertEquals("2741|", SwapSavedPairPolicy.encode(2741, null))
        assertEquals(
            "1|0xabc", SwapSavedPairPolicy.encode(1, "0xabc"),
        )
        assertEquals(2741L, SwapSavedPairPolicy.decodeChainId("2741|"))
        assertEquals(null, SwapSavedPairPolicy.decodeContract("2741|"))
        assertEquals("0xabc", SwapSavedPairPolicy.decodeContract("1|0xabc"))
        assertEquals(null, SwapSavedPairPolicy.decodeChainId(null))
    }

    @Test
    fun savedPairRestoreGuardsPickAndPreselection() {
        // Late saved-To may replace an early auto-default…
        assertTrue(
            SwapSavedPairPolicy.mayRestore(
                userPicked = false, hasPreselection = false,
            ),
        )
        // …but never a pick or a preselection visit. Account
        // switch keeps the prefs pair; only the amount draft
        // clears (VM applyAccountSwitch, source-pinned in
        // GoldenPlusIntegrationTest).
        assertFalse(
            SwapSavedPairPolicy.mayRestore(
                userPicked = true, hasPreselection = false,
            ),
        )
        assertFalse(
            SwapSavedPairPolicy.mayRestore(
                userPicked = false, hasPreselection = true,
            ),
        )
    }

    private fun read(rel: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return File(if (a.exists()) a else b, rel).readText()
    }

    @Test
    fun tokenPagesShareAnatomyAndSwapPillIsUnconditional() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val nonEvm = read("ui/screens/NonEvm.kt")
        assertTrue(portfolio.contains("TokenActionPills("))
        assertTrue(portfolio.contains("TokenIdentityRow("))
        assertTrue(portfolio.contains("unified-detail-chains"))
        assertTrue(portfolio.contains("unified-token-market-unavailable"))
        assertFalse(portfolio.contains("unified-detail-action-chain"))
        assertTrue(nonEvm.contains("TokenActionPills("))
        assertTrue(nonEvm.contains("TokenIdentityRow("))
        assertTrue(nonEvm.contains("nonevm-swap-unavailable-sheet"))
        // Inline detail receive cluster deleted; the
        // receiving-mode cluster remains (one call site).
        assertEquals(
            1,
            nonEvm.split("NonEvmReceiveCluster(item)").size - 1,
        )
    }

    @Test
    fun swapChainRowAmountAreaAndShortcutReasonPins() {
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("\"swap-from-chain\""))
        assertTrue(swap.contains("\"swap-to-chain\""))
        assertTrue(swap.contains("\"swap-amount-area\""))
        // nochips079: numeric pad removed from Swap.
        assertFalse(swap.contains("showKeypad"))
        assertTrue(swap.contains("AmountEntryPolicy.setText"))
        assertTrue(swap.contains("R.string.swap_shortcut_reason"))
        assertFalse(swap.contains("\"swap-cta-reason\"")) // REMAINS053: reason is CTA stateDescription
        assertTrue(swap.contains("stateDescription = swapBlocker"))
        assertTrue(swap.contains("SwapSavedPairPolicy.KEY_FROM"))
        assertFalse(swap.contains("preservedSwapFromKey"))
    }
}
