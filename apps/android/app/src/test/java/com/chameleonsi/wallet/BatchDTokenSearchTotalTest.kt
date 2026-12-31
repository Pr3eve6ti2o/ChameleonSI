package com.chameleonsi.wallet

import com.chameleonsi.wallet.market.Candle
import com.chameleonsi.wallet.market.ChartPoint
import com.chameleonsi.wallet.market.RangeStatsPolicy
import com.chameleonsi.wallet.ui.GlobalSearchPolicy
import com.chameleonsi.wallet.ui.HomeTotalPolicy
import com.chameleonsi.wallet.ui.ManageWalletPolicy
import com.chameleonsi.wallet.ui.NetWorthPolicy
import com.chameleonsi.wallet.ui.SettledTotal
import com.chameleonsi.wallet.ui.WalletViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Batch D (25 Dec 2026) regression pins:
 *  - CELO hero $0.0443 printed under Low $0.0476 /
 *    High $0.0549 (hero/series pool mismatch).
 *  - PEPE canonical search row stated no symbol, so a
 *    symbol-seeking tap landed on the Solana clone and
 *    its Add-token door.
 *  - Offline zero vault: Home caption "25 unpriced"
 *    for 25 unread legs; Accounts total plain $0.00
 *    with no as-of/honesty line.
 */
class BatchDTokenSearchTotalTest {

    private fun point(close: String, ts: Long) =
        ChartPoint(ts, BigDecimal(close))

    // ---- CELO Low/High coherence ----

    @Test
    fun liveHeroBelowSeriesLowWidensTheRange() {
        // The live CELO shape: series 0.0476..0.0549,
        // hero 0.0443 from the deepest stats pool.
        val extremes = RangeStatsPolicy.extremes(
            listOf(point("0.0476", 1), point("0.0549", 2), point("0.0500", 3)),
            emptyList(),
            livePrice = BigDecimal("0.0443"),
        )!!
        assertEquals(0, BigDecimal("0.0443").compareTo(extremes.low))
        assertEquals(0, BigDecimal("0.0549").compareTo(extremes.high))
    }

    @Test
    fun liveHeroAboveSeriesHighWidensTheRange() {
        val extremes = RangeStatsPolicy.extremes(
            listOf(point("10", 1), point("12", 2)),
            emptyList(),
            livePrice = BigDecimal("13.5"),
        )!!
        assertEquals(0, BigDecimal("10").compareTo(extremes.low))
        assertEquals(0, BigDecimal("13.5").compareTo(extremes.high))
    }

    @Test
    fun incoherentHeroSuppressesExtremes() {
        // Outside the factor-2 sanity band the hero and
        // the series are different markets: no Low/High
        // may sit under that hero.
        assertNull(
            RangeStatsPolicy.extremes(
                listOf(point("0.0476", 1), point("0.0549", 2)),
                emptyList(),
                livePrice = BigDecimal("0.0100"),
            ),
        )
        assertNull(
            RangeStatsPolicy.extremes(
                listOf(point("10", 1), point("12", 2)),
                emptyList(),
                livePrice = BigDecimal("100"),
            ),
        )
    }

    @Test
    fun candleExtremesAlsoWidenToTheHero() {
        val candles = listOf(
            Candle(1, BigDecimal("11"), BigDecimal("12"), BigDecimal("10"), BigDecimal("11"), null),
            Candle(2, BigDecimal("11"), BigDecimal("12"), BigDecimal("10"), BigDecimal("11"), null),
        )
        val extremes = RangeStatsPolicy.extremes(
            emptyList(), candles, livePrice = BigDecimal("9.5"),
        )!!
        assertEquals(0, BigDecimal("9.5").compareTo(extremes.low))
        assertEquals(0, BigDecimal("12").compareTo(extremes.high))
    }

    @Test
    fun noLivePriceKeepsSeriesOnlyExtremes() {
        val extremes = RangeStatsPolicy.extremes(
            listOf(point("10", 1), point("12", 2)), emptyList(),
        )!!
        assertEquals(0, BigDecimal("10").compareTo(extremes.low))
        assertEquals(0, BigDecimal("12").compareTo(extremes.high))
        // Non-positive live price judges nothing.
        val zeroLive = RangeStatsPolicy.extremes(
            listOf(point("10", 1), point("12", 2)), emptyList(),
            livePrice = BigDecimal.ZERO,
        )!!
        assertEquals(0, BigDecimal("10").compareTo(zeroLive.low))
    }

    @Test
    fun flatSeriesMovedByLivePriceIsARange() {
        val extremes = RangeStatsPolicy.extremes(
            listOf(point("1.00", 1), point("1.00", 2)), emptyList(),
            livePrice = BigDecimal("0.98"),
        )!!
        assertEquals(0, BigDecimal("0.98").compareTo(extremes.low))
        assertEquals(0, BigDecimal("1.00").compareTo(extremes.high))
        // Flat and unmoved stays omitted (BH-507).
        assertNull(
            RangeStatsPolicy.extremes(
                listOf(point("1.00", 1), point("1.00", 2)), emptyList(),
                livePrice = BigDecimal("1.00"),
            ),
        )
    }

    // ---- PEPE search row identity ----

    @Test
    fun canonicalRowSubtitleStatesTheSymbol() {
        assertEquals(
            "PEPE · Ethereum",
            GlobalSearchPolicy.tokenRowSubtitle("Pepe", "PEPE", "Ethereum"),
        )
        assertEquals(
            "USDC · Base",
            GlobalSearchPolicy.tokenRowSubtitle("USD Coin", "USDC", "Base"),
        )
    }

    @Test
    fun rowSubtitleDedupesTrueRepeatsOnly() {
        // Native row: name == network, symbol survives.
        assertEquals(
            "ETH",
            GlobalSearchPolicy.tokenRowSubtitle("Ethereum", "ETH", "Ethereum"),
        )
        // Name == symbol: network survives, no "PEPE · PEPE".
        assertEquals(
            "Solana",
            GlobalSearchPolicy.tokenRowSubtitle("PEPE", "PEPE", "Solana"),
        )
        assertNull(GlobalSearchPolicy.tokenRowSubtitle("PEPE", "PEPE", "PEPE"))
    }

    // ---- offline total honesty ----

    private fun entry(
        kind: String,
        known: Boolean,
        raw: BigInteger = BigInteger.ZERO,
        value: BigDecimal? = null,
    ) = WalletViewModel.NonEvmUi(
        kind, kind, kind, "addr-$kind", raw, 6, null, value,
        balanceKnown = known,
    )

    @Test
    fun unreadLegsAreUnknownNotUnpriced() {
        // Offline zero vault: 25 unread non-EVM legs.
        val c = HomeTotalPolicy.completeness(
            watching = false,
            nonEvm = (1..25).map { entry("K$it", known = false) },
            evmUnpricedNonzero = 0,
        )
        assertTrue(c.incomplete)
        assertEquals(0, c.missingCount)
        assertEquals(25, c.unknownCount)
    }

    @Test
    fun trueUnpricedHoldingsStillCount() {
        val c = HomeTotalPolicy.completeness(
            watching = false,
            nonEvm = listOf(
                entry("XRP", known = true, raw = BigInteger("100"), value = null),
                entry("SOL", known = false),
            ),
            evmUnpricedNonzero = 2,
        )
        assertTrue(c.incomplete)
        assertEquals(3, c.missingCount)
        assertEquals(1, c.unknownCount)
    }

    private fun combinedZero() = NetWorthPolicy.Combined(
        rows = emptyList(),
        combinedUsd = BigDecimal.ZERO,
        includedAccounts = 1,
        totalAccounts = 1,
        unpricedHoldings = 0,
        includesCurrentNonEvm = true,
        watchExcluded = false,
    )

    @Test
    fun failedRefreshHoldsSettledWithAsOf() {
        val seed = SettledTotal(BigDecimal.ZERO, 1_700_000_000_000L)
        val held = ManageWalletPolicy.totalState(
            combinedZero(), 1, seed, refreshFailed = true,
        )
        assertTrue(held.held)
        assertTrue(held.partial)
        assertEquals(BigDecimal.ZERO, held.figureUsd)
        assertTrue(
            ManageWalletPolicy.heldAsOfLine(held, hideBalances = false)!!
                .startsWith("As of "),
        )
        // No seed: dash, never plain cached $0.00.
        val dash = ManageWalletPolicy.totalState(
            combinedZero(), 1, null, refreshFailed = true,
        )
        assertNull(dash.figureUsd)
        // Successful refresh: live figure, no hold.
        val live = ManageWalletPolicy.totalState(
            combinedZero(), 1, seed, refreshFailed = false,
        )
        assertFalse(live.held)
        assertEquals(BigDecimal.ZERO, live.figureUsd)
    }

    @Test
    fun failedRefreshNeverRecordsAsSettled() {
        assertFalse(
            ManageWalletPolicy.combinedRecordable(
                combinedZero(), refreshFailed = true,
            ),
        )
        assertTrue(
            ManageWalletPolicy.combinedRecordable(
                combinedZero(), refreshFailed = false,
            ),
        )
    }
}
