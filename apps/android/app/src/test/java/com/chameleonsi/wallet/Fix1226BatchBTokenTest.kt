package com.chameleonsi.wallet

import androidx.compose.ui.graphics.Color
import com.chameleonsi.wallet.market.Candle
import com.chameleonsi.wallet.market.ChartPoint
import com.chameleonsi.wallet.market.MarketService
import com.chameleonsi.wallet.market.RangeStatsPolicy
import com.chameleonsi.wallet.market.TokenSecurityService
import com.chameleonsi.wallet.ui.TokenAccentPolicy
import com.chameleonsi.wallet.ui.TokenChartSeriesPolicy
import com.chameleonsi.wallet.ui.TokenSecurityPolicy
import com.chameleonsi.wallet.ui.screens.formatTokenUnitPricePair
import com.chameleonsi.wallet.ui.theme.SemanticColors
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal

/**
 * Fix1226 Batch B (26 Dec 2026): token page unified —
 * CELO 30D / APT 7D empty-range pill trap, XRP Candles +
 * History order, PEPE Holders couldn't-check, CELO grey
 * chart, CELO Low header-vs-Market contradiction.
 * Adjacent variants pinned: every host, every series
 * shape, unknown chains/kinds, tiny prices, uncovered
 * holder chains.
 */
class Fix1226BatchBTokenTest {

    private fun mainRoot(): File {
        val a = File("src/main")
        val b = File("app/src/main")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String =
        File(mainRoot(), "java/com/chameleonsi/wallet/$rel").readText()

    private fun candle(t: Long, close: String) = Candle(
        t, BigDecimal(close), BigDecimal(close),
        BigDecimal(close), BigDecimal(close), null,
    )

    // ---- series shapes (CELO 30D candles-only) ----

    @Test
    fun candlesOnlyIsASeriesAndLineIsRecordedCloses() {
        val candles = listOf(candle(100, "0.05"), candle(200, "0.06"))
        assertTrue(TokenChartSeriesPolicy.hasSeries(emptyList(), candles))
        assertTrue(TokenChartSeriesPolicy.candlesAvailable(candles))
        val line = TokenChartSeriesPolicy.effectivePoints(emptyList(), candles)
        assertEquals(listOf(100L, 200L), line.map { it.epochSeconds })
        assertEquals(
            listOf(BigDecimal("0.05"), BigDecimal("0.06")),
            line.map { it.close },
        )
    }

    @Test
    fun pointsOnlyAndNeitherShape() {
        val points = listOf(
            ChartPoint(100, BigDecimal("1")),
            ChartPoint(200, BigDecimal("2")),
        )
        assertTrue(TokenChartSeriesPolicy.hasSeries(points, emptyList()))
        assertFalse(TokenChartSeriesPolicy.candlesAvailable(emptyList()))
        assertEquals(
            points,
            TokenChartSeriesPolicy.effectivePoints(points, emptyList()),
        )
        assertFalse(TokenChartSeriesPolicy.hasSeries(emptyList(), emptyList()))
        assertFalse(
            TokenChartSeriesPolicy.hasSeries(
                listOf(points.first()), listOf(candle(100, "1")),
            ),
        )
    }

    // ---- range pills never vanish (all hosts) ----

    @Test
    fun noHostGatesRangePillsOnPoints() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val nonevm = read("ui/screens/NonEvm.kt")
        assertFalse(portfolio.contains("points.size >= 2 || loading"))
        assertFalse(nonevm.contains("points.size >= 2 || loading"))
        // All three hosts judge the series by the one policy.
        assertTrue(portfolio.contains("TokenChartSeriesPolicy"))
        assertTrue(nonevm.contains("TokenChartSeriesPolicy"))
    }

    // ---- XRP Candles: native reference rescue ----

    @Test
    fun nativeLoaderRescuesReferenceForExchangeSeries() {
        val vm = read("ui/WalletViewModel.kt")
        val native = vm.substringAfter("fun loadNativeMarket")
            .substringBefore("fun loadTokenSecurity")
        // Reference order: row, CG chart close, CG details price.
        assertTrue(native.contains("cgPoints.lastOrNull()?.close"))
        assertTrue(native.contains("currentPriceUsd"))
        assertTrue(native.contains("publishable("))
    }

    @Test
    fun tokenDetailsParsesCurrentPrice() {
        val root = Json.parseToJsonElement(
            """{"market_data":{"current_price":{"usd":0.35},
               "market_cap":{"usd":1000}}}""",
        )
        val details = MarketService.parseTokenDetails(root)
        assertEquals(BigDecimal("0.35"), details.currentPriceUsd)
    }

    // ---- Activity above Market (non-EVM) ----

    @Test
    fun nonEvmActivitySitsAboveMarketDetails() {
        val nonevm = read("ui/screens/NonEvm.kt")
        val history = nonevm.indexOf("NonEvmHistorySection(item, vm)")
        val details = nonevm.indexOf("TokenMarketPart.DETAILS")
        assertTrue(history >= 0 && details > history)
        val historyFile = read("ui/screens/NonEvmHistory.kt")
        assertTrue(historyFile.contains("R.string.common_activity"))
    }

    // ---- per-token colour (CELO grey) ----

    @Test
    fun celoChartIsGreenNeverGrey() {
        assertEquals(
            Color(0xFF35D07F),
            TokenAccentPolicy.accentFor(42220L, null),
        )
        assertNotEquals(
            SemanticColors.Muted,
            TokenAccentPolicy.accentFor(42220L, null),
        )
    }

    @Test
    fun unknownChainAndKindGetStableNonGreySlots() {
        val a = TokenAccentPolicy.accentFor(999999L, null)
        assertEquals(a, TokenAccentPolicy.accentFor(999999L, null))
        assertNotEquals(SemanticColors.Muted, a)
        // Adjacent bundled chains without brand accents.
        for (chainId in listOf(1329L, 480L, 146L, 130L, 143L, 57073L)) {
            assertNotEquals(
                SemanticColors.Muted,
                TokenAccentPolicy.accentFor(chainId, null),
            )
        }
        assertNotEquals(
            TokenAccentPolicy.accentForKind("XRP"),
            TokenAccentPolicy.accentForKind("APT"),
        )
        assertNotEquals(
            SemanticColors.Muted,
            TokenAccentPolicy.accentForKind("XRP"),
        )
        assertEquals(
            TokenAccentPolicy.accentForKind("WHATEVER"),
            TokenAccentPolicy.accentForKind("whatever"),
        )
    }

    // ---- Low/High one source, one precision ----

    @Test
    fun extremesAgreeWhenLivePriceIsOneFigure() {
        val points = listOf(
            ChartPoint(100, BigDecimal("0.0482")),
            ChartPoint(200, BigDecimal("0.0570")),
        )
        val hero = BigDecimal("0.0454")
        val chart = RangeStatsPolicy.extremes(points, emptyList(), hero)
        val market = RangeStatsPolicy.extremes(points, emptyList(), hero)
        assertEquals(chart, market)
        assertEquals(BigDecimal("0.0454"), chart!!.low)
        // The old divergence: pool price widening gives a
        // different Low — hosts must pass the hero price.
        val pool = RangeStatsPolicy.extremes(
            points, emptyList(), BigDecimal("0.0520"),
        )
        assertNotEquals(chart.low, pool!!.low)
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("livePrice = group.price"))
    }

    @Test
    fun lowHighPairSharesDecimalCount() {
        val (low, high) = formatTokenUnitPricePair(
            BigDecimal("0.0454"), BigDecimal("0.0570"),
        )
        assertEquals("$0.0454", low)
        assertEquals("$0.0570", high)
        val (low2, high2) = formatTokenUnitPricePair(
            BigDecimal("1.5"), BigDecimal("2.25"),
        )
        assertEquals("$1.50", low2)
        assertEquals("$2.25", high2)
    }

    // ---- PEPE Holders ----

    @Test
    fun failedHoldersReadIsNotCacheableOnCoveredChain() {
        val chip = TokenSecurityPolicy.evmSignals(
            TokenSecurityPolicy.EvmFacts(
                blockscoutCovered = true,
                holdersCount = null,
                top10SharePct = null,
                owner = TokenSecurityPolicy.OwnerRead.RENOUNCED,
            ),
        )
        assertFalse(TokenSecurityPolicy.cacheable(chip, covered = true))
        // Uncovered chain chips by construction: cacheable.
        assertTrue(TokenSecurityPolicy.cacheable(chip, covered = false))
        val checked = TokenSecurityPolicy.evmSignals(
            TokenSecurityPolicy.EvmFacts(
                blockscoutCovered = true,
                holdersCount = 350_000,
                top10SharePct = BigDecimal("10"),
                owner = TokenSecurityPolicy.OwnerRead.RENOUNCED,
            ),
        )
        assertTrue(TokenSecurityPolicy.cacheable(checked, covered = true))
        assertFalse(TokenSecurityPolicy.cacheable(null, covered = true))
    }

    @Test
    fun blockscoutHoldersFieldVariantsParse() {
        val a = TokenSecurityService.parseTokenInfo(
            Json.parseToJsonElement(
                """{"holders_count":"350000","total_supply":"1000"}""",
            ),
        )
        assertEquals(350_000L, a.holdersCount)
        val b = TokenSecurityService.parseTokenInfo(
            Json.parseToJsonElement(
                """{"holders":350000,"total_supply":"1000"}""",
            ),
        )
        assertEquals(350_000L, b.holdersCount)
    }

    @Test
    fun holdersLegsRunAtPagePriorityWithRetry() {
        val service = read("market/TokenSecurityService.kt")
        assertTrue(service.contains("KeylessPriority.HIGH"))
        assertFalse(
            service.substringAfter("private suspend fun gtHolders")
                .substringBefore("suspend fun evmFacts")
                .contains("KeylessPriority.LOW"),
        )
        // Blockscout token-info leg retries once.
        assertEquals(
            2,
            service.split("/api/v2/tokens/\$contract\"").size - 1,
        )
    }

    // ---- unified parity ----

    @Test
    fun unifiedPageLoadsCanonicalSecurity() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val unified = portfolio.substringAfter("fun UnifiedTokenScreen")
            .substringBefore("fun AssetRowContent")
        assertTrue(unified.contains("loadTokenSecurity(canonicalMember.evm)"))
        assertTrue(unified.contains("loadSplSecurity(it)"))
        assertTrue(unified.contains("unified-token-security"))
    }
}
