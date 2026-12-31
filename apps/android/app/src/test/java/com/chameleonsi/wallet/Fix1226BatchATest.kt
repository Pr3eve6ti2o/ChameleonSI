package com.chameleonsi.wallet

import com.chameleonsi.wallet.market.MarketService
import com.chameleonsi.wallet.market.MarketTokenCandidate
import com.chameleonsi.wallet.nonevm.CosmosChains
import com.chameleonsi.wallet.nonevm.SinglesChains
import com.chameleonsi.wallet.nonevm.SpotPrices
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * FIX1226 Batch A (crossverify050, 0.10.50):
 *  - Home BTC "— · 2 chains", ALGO/APT/BCH/TIA/ADA name-only:
 *    Binance (the only non-EVM spot source) answers HTTP 451
 *    from restricted regions, singles hit the same host, and
 *    a partial batch returned with pairs missing. SpotPrices
 *    now tiers Binance → CoinGecko ids-only → DefiLlama.
 *  - Search "zxqwv" returned the dead ZXQWV8392 pool instead
 *    of the honest empty state. Dead non-exact rows drop in
 *    mergeSearchCandidates; exact/name/contract/canonical
 *    and actively-traded rows never do.
 */
class Fix1226BatchATest {

    private val json = Json { ignoreUnknownKeys = true }
    private val now = 1_800_000_000_000L

    // ---------- spot fallback identity ----------

    @Test
    fun everyPairHomeAsksAboutHasAFallbackId() {
        // The WalletViewModel spotPairs + changes list shape.
        val asked = listOf(
            "BTCUSDT", "SOLUSDT", "BCHUSDT", "LTCUSDT",
            "DOGEUSDT", "DASHUSDT", "ZECUSDT",
            "TONUSDT", "TRXUSDT", "SUIUSDT", "APTUSDT",
        ) + CosmosChains.ALL.mapNotNull { it.binancePair } +
            SinglesChains.ALL.map { it.binancePair }
        for (pair in asked.distinct()) {
            assertTrue(
                "no CoinGecko fallback id for $pair",
                SpotPrices.PAIR_COIN_GECKO_IDS.containsKey(pair),
            )
        }
        // The six rows crossverify050 named, explicitly.
        assertEquals("bitcoin", SpotPrices.PAIR_COIN_GECKO_IDS["BTCUSDT"])
        assertEquals("algorand", SpotPrices.PAIR_COIN_GECKO_IDS["ALGOUSDT"])
        assertEquals("aptos", SpotPrices.PAIR_COIN_GECKO_IDS["APTUSDT"])
        assertEquals("bitcoin-cash", SpotPrices.PAIR_COIN_GECKO_IDS["BCHUSDT"])
        assertEquals("celestia", SpotPrices.PAIR_COIN_GECKO_IDS["TIAUSDT"])
        assertEquals("cardano", SpotPrices.PAIR_COIN_GECKO_IDS["ADAUSDT"])
    }

    @Test
    fun hostRefusalSkipsSinglesOnlyFor403And451() {
        assertTrue(SpotPrices.binanceHostRefused(451))
        assertTrue(SpotPrices.binanceHostRefused(403))
        // A delisted pair 400s the batch; singles isolate it.
        assertFalse(SpotPrices.binanceHostRefused(400))
        assertFalse(SpotPrices.binanceHostRefused(429))
        assertFalse(SpotPrices.binanceHostRefused(500))
        assertFalse(SpotPrices.binanceHostRefused(null))
    }

    @Test
    fun fillMissingKeepsPrimaryAndFillsGapsOnly() {
        val merged = SpotPrices.fillMissing(
            mapOf("BTCUSDT" to BigDecimal("100")),
            mapOf(
                "BTCUSDT" to BigDecimal("999"),
                "ALGOUSDT" to BigDecimal("0.10"),
            ),
            mapOf(
                "ALGOUSDT" to BigDecimal("0.20"),
                "ADAUSDT" to BigDecimal.ZERO,
            ),
        )
        assertEquals(0, BigDecimal("100").compareTo(merged["BTCUSDT"]))
        assertEquals(0, BigDecimal("0.10").compareTo(merged["ALGOUSDT"]))
        // Non-positive is not a price.
        assertFalse(merged.containsKey("ADAUSDT"))
    }

    @Test
    fun coinGeckoSpotsParsePriceAndChangePerPair() {
        // Real simple/price shape, live-probed 26 Dec 2026.
        val root = json.parseToJsonElement(
            """{"bitcoin":{"usd":49359,"usd_24h_change":2.0236},
                "algorand":{"usd":0.107737,"usd_24h_change":-2.9083},
                "cardano":{"usd":0,"usd_24h_change":0.8006}}""",
        ).jsonObject
        val spots = SpotPrices.parseCoinGeckoSpots(
            root, listOf("BTCUSDT", "ALGOUSDT", "ADAUSDT", "TIAUSDT"),
        )
        assertEquals(
            0, BigDecimal("49359").compareTo(spots["BTCUSDT"]?.priceUsd),
        )
        assertEquals(
            0, BigDecimal("-2.9083").compareTo(spots["ALGOUSDT"]?.changeH24),
        )
        // Zero price contributes no price; the change still reads.
        assertEquals(null, spots["ADAUSDT"]?.priceUsd)
        assertEquals(
            0, BigDecimal("0.8006").compareTo(spots["ADAUSDT"]?.changeH24),
        )
        // Absent id = absent pair, never a guess.
        assertFalse(spots.containsKey("TIAUSDT"))
    }

    @Test
    fun defiLlamaSpotsParsePerPair() {
        // Real coins.llama.fi shape, live-probed 26 Dec 2026.
        val root = json.parseToJsonElement(
            """{"coins":{
                "coingecko:bitcoin":{"price":49402.788539,"symbol":"BTC"},
                "coingecko:aptos":{"price":0.3507613945,"symbol":"APT"},
                "coingecko:celestia":{"price":-1,"symbol":"TIA"}}}""",
        ).jsonObject
        val spots = SpotPrices.parseDefiLlamaSpots(
            root, listOf("BTCUSDT", "APTUSDT", "TIAUSDT", "BCHUSDT"),
        )
        assertEquals(
            0, BigDecimal("49402.788539").compareTo(spots["BTCUSDT"]),
        )
        assertEquals(
            0, BigDecimal("0.3507613945").compareTo(spots["APTUSDT"]),
        )
        assertFalse(spots.containsKey("TIAUSDT"))
        assertFalse(spots.containsKey("BCHUSDT"))
    }

    // ---------- dead search rows ----------

    private fun candidate(
        symbol: String,
        name: String = symbol,
        chainId: Long = 8453,
        contract: String = "0x7b915be0740293ef44b2c9d510db1f461020eba3",
        volume: String? = "0.0",
        trades: Int? = 0,
        canonicalRank: Int? = null,
    ) = MarketTokenCandidate(
        chainId = chainId,
        contract = contract,
        symbol = symbol,
        name = name,
        priceUsd = BigDecimal("0.0000001517654109"),
        changeH24 = BigDecimal.ZERO,
        liquidityUsd = BigDecimal("15698.7171"),
        volumeUsdH24 = volume?.let { BigDecimal(it) },
        pairCreatedAtMillis = now - 300L * 86_400_000L,
        canonicalRank = canonicalRank,
        tradesH24 = trades,
    )

    @Test
    fun gibberishDeadPoolReachesHonestEmpty() {
        // The live ZXQWV8392 row: prefix match, $0 volume,
        // 0 trades, claimed reserve, no proven identity.
        val merged = MarketService.mergeSearchCandidates(
            listOf(candidate("ZXQWV8392")), "zxqwv", now,
        )
        assertTrue(merged.isEmpty())
        assertTrue(
            MarketService.isDeadMarketRow(
                candidate("ZXQWV8392"), "zxqwv",
            ),
        )
    }

    @Test
    fun exactDormantTickerStaysListed() {
        val merged = MarketService.mergeSearchCandidates(
            listOf(candidate("ZXQWV8392")), "ZXQWV8392", now,
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun exactNameDormantTokenStaysListed() {
        val merged = MarketService.mergeSearchCandidates(
            listOf(candidate("WIF", name = "dogwifhat")),
            "dogwifhat", now,
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun activelyTradedPrefixMatchStaysListed() {
        // A newest memecoin prefix-matching the query with
        // real trades is a result, never filtered.
        val merged = MarketService.mergeSearchCandidates(
            listOf(
                candidate(
                    "ZXQWV8392", volume = "1200", trades = 14,
                ),
            ),
            "zxqwv", now,
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun unknownActivityIsNotEvidenceOfDeath() {
        val merged = MarketService.mergeSearchCandidates(
            listOf(
                candidate(
                    "ZXQWV8392", volume = null, trades = null,
                ),
            ),
            "zxqwv", now,
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun canonicalDeadRowStaysListed() {
        val merged = MarketService.mergeSearchCandidates(
            listOf(candidate("ZXQWV8392", canonicalRank = 42)),
            "zxqwv", now,
        )
        assertEquals(1, merged.size)
    }

    @Test
    fun pastedContractDeadRowStaysListed() {
        val contract = "0x7b915be0740293ef44b2c9d510db1f461020eba3"
        val merged = MarketService.mergeSearchCandidates(
            listOf(candidate("ZXQWV8392", contract = contract)),
            contract, now,
        )
        assertEquals(1, merged.size)
    }
}
