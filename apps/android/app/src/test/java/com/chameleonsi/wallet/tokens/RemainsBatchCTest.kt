package com.chameleonsi.wallet.tokens

import com.chameleonsi.wallet.market.Candle
import com.chameleonsi.wallet.market.ChartCacheStore
import com.chameleonsi.wallet.market.ChartPoint
import com.chameleonsi.wallet.nonevm.CustomSplToken
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.nonevm.SplHolding
import com.chameleonsi.wallet.nonevm.SplTokenAccount
import com.chameleonsi.wallet.nonevm.SplTokens
import com.chameleonsi.wallet.ui.screens.AddTokenGeneration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger
import java.nio.file.Files

/**
 * Remains batch C pins: token side-cache keying/validation,
 * SPL account aggregation + parse discipline, AddToken
 * generation guard.
 */
class RemainsBatchCTest {

    private val owner = "3Cy3YNTFywCmxoxt8n7UH6hg6dLo5uACowX3CFceaSnx"
    private val usdcMint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val ata = "DVzExN61F5LA4AQ8GPucUqWs3y5MMKDuagtDvAMCHpgP"
    private val otherAccount = "J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn"

    // ---------- side-cache ----------

    @Test
    fun sideKeySeparatesViewedTokenOfSamePool() {
        val base = ChartCacheStore.sideKey("eth", "0xpool", "base")
        val quote = ChartCacheStore.sideKey("eth", "0xpool", "quote")
        val unknown = ChartCacheStore.sideKey("eth", "0xpool", null)
        val invalid = ChartCacheStore.sideKey("eth", "0xpool", "sideways")
        assertTrue(base != quote)
        assertTrue(unknown != base && unknown != quote)
        assertEquals(unknown, invalid)
        assertEquals(base, ChartCacheStore.sideKey("eth", "0xpool", "base"))
    }

    @Test
    fun sideRoundTripAndGarbageMiss() {
        val dir = Files.createTempDirectory("sidecache").toFile()
        try {
            val store = ChartCacheStore(dir)
            val baseKey = ChartCacheStore.sideKey("eth", "0xpool", "base")
            val quoteKey = ChartCacheStore.sideKey("eth", "0xpool", "quote")
            store.putSide(baseKey, "quote")
            assertEquals("quote", store.getSide(baseKey))
            // The other token of the same pool has its own entry.
            assertNull(store.getSide(quoteKey))
            store.putSide(quoteKey, "base")
            assertEquals("quote", store.getSide(baseKey))
            assertEquals("base", store.getSide(quoteKey))
            store.putSide(baseKey, "sideways")
            assertEquals("quote", store.getSide(baseKey))
            // No temp files left behind by atomic writes.
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".tmp") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun seriesRoundTripAndPoisonRejectedWhole() {
        val dir = Files.createTempDirectory("seriescache").toFile()
        try {
            val store = ChartCacheStore(dir)
            val now = System.currentTimeMillis()
            val points = listOf(
                ChartPoint(1_700_000_000L, BigDecimal("1.5")),
                ChartPoint(1_700_003_600L, BigDecimal("1.6")),
            )
            store.put("k", now, points, emptyList())
            assertEquals(points, store.get("k")?.points)

            // Non-positive / non-increasing series never persist.
            store.put(
                "bad", now,
                listOf(ChartPoint(2L, BigDecimal("-1"))), emptyList(),
            )
            assertNull(store.get("bad"))
            store.put(
                "bad2", now,
                listOf(
                    ChartPoint(5L, BigDecimal.ONE),
                    ChartPoint(5L, BigDecimal.ONE),
                ),
                emptyList(),
            )
            assertNull(store.get("bad2"))
            // Future stamp never persists.
            store.put("future", now + 3_600_000L, points, emptyList())
            assertNull(store.get("future"))

            // A poisoned file on disk is a miss, not a partial
            // series: one malformed line rejects the entry.
            val candles = listOf(
                Candle(
                    1_700_000_000L, BigDecimal("2"), BigDecimal("3"),
                    BigDecimal("1"), BigDecimal("2.5"), BigDecimal("10"),
                ),
                Candle(
                    1_700_003_600L, BigDecimal("2.5"), BigDecimal("2.4"),
                    BigDecimal("2"), BigDecimal("2.45"), null,
                ),
            )
            // Second candle high < open: invalid shape.
            store.put("candles", now, emptyList(), candles)
            assertNull(store.get("candles"))
            val goodCandles = listOf(candles[0], candles[1].copy(high = BigDecimal("2.6")))
            store.put("candles", now, emptyList(), goodCandles)
            assertEquals(goodCandles, store.get("candles")?.candles)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun pruneStaleBoundsInMemoryCache() {
        val cache = mutableMapOf<String, Pair<Long, Int>>()
        for (i in 0 until 300) cache["k$i"] = (1_000L + i) to i
        // All stale at now=1_000_000 with 60s TTL.
        ChartCacheStore.pruneStale(cache, 1_000_000L, 60_000L, maxEntries = 256)
        assertTrue(cache.isEmpty())
        for (i in 0 until 300) cache["k$i"] = (999_000L + i) to i
        ChartCacheStore.pruneStale(cache, 1_000_000L, 60_000L, maxEntries = 256)
        assertEquals(256, cache.size)
        // Oldest went first.
        assertFalse(cache.containsKey("k0"))
        assertTrue(cache.containsKey("k299"))
    }

    // ---------- SPL parse ----------

    private fun accountJson(
        pubkey: String = ata,
        program: String = SolanaPrograms.TOKEN_B58,
        mint: String = usdcMint,
        amount: String = "1500000",
        decimals: Int = 6,
        state: String = "initialized",
    ): String =
        """{"pubkey":"$pubkey","account":{"owner":"$program","data":{"parsed":{"info":{
            "mint":"$mint","owner":"$owner","state":"$state",
            "tokenAmount":{"amount":"$amount","decimals":$decimals}
        },"type":"account"}}}}"""

    private fun parse(vararg entries: String): List<SplTokenAccount> =
        SplTokens.parseTokenAccounts(
            Json.parseToJsonElement(
                """{"value":[${entries.joinToString(",")}]}""",
            ),
        )

    @Test
    fun parseRejectsPoisonAndDuplicates() {
        assertEquals(1, parse(accountJson()).size)
        // Duplicate account entry counts once.
        assertEquals(1, parse(accountJson(), accountJson()).size)
        // Negative / over-u64 amount.
        assertTrue(parse(accountJson(amount = "-5")).isEmpty())
        assertTrue(
            parse(accountJson(amount = "18446744073709551616")).isEmpty(),
        )
        // Out-of-range decimals.
        assertTrue(parse(accountJson(decimals = 99)).isEmpty())
        assertTrue(parse(accountJson(decimals = -1)).isEmpty())
        // Foreign program, uninitialized state, bad mint.
        assertTrue(parse(accountJson(program = owner)).isEmpty())
        assertTrue(parse(accountJson(state = "uninitialized")).isEmpty())
        assertTrue(parse(accountJson(mint = "not-a-mint")).isEmpty())
        assertTrue(parse(accountJson(pubkey = "not-base58!!")).isEmpty())
        // Frozen is a real holding state.
        assertTrue(parse(accountJson(state = "frozen")).single().frozen)
    }

    // ---------- SPL aggregation ----------

    private fun holding(
        address: String,
        raw: String,
        decimals: Int = 6,
        frozen: Boolean = false,
        program: String = SolanaPrograms.TOKEN_B58,
        named: Boolean = true,
        price: String? = "1.00",
        mint: String = usdcMint,
    ): SplHolding = SplHolding(
        account = SplTokenAccount(
            address = address, mint = mint, owner = owner,
            rawAmount = BigInteger(raw), decimals = decimals,
            tokenProgram = program, frozen = frozen,
        ),
        symbol = if (named) "USDC" else SplTokens.UNKNOWN_SYMBOL,
        name = if (named) "USD Coin" else SplTokens.unnamedLabel(mint),
        named = named,
        usdPrice = price?.let { BigDecimal(it) },
    )

    @Test
    fun aggregateSumsSameMintAccounts() {
        val a = holding(ata, "1500000")
        val b = holding(otherAccount, "500000", named = false, price = null)
        val merged = SplTokens.aggregateHoldings(listOf(b, a))
        assertEquals(1, merged.size)
        assertEquals(BigInteger("2000000"), merged[0].account.rawAmount)
        // Primary is the largest account; all sources carried.
        assertEquals(ata, merged[0].account.address)
        assertEquals(2, merged[0].sourceAccounts.size)
        assertTrue(merged[0].named)
        assertEquals(0, BigDecimal("2.00").compareTo(merged[0].usdValue!!))
    }

    @Test
    fun aggregateNeverSumsAcrossFrozenDecimalsOrProgram() {
        val base = holding(ata, "100")
        val frozen = holding(otherAccount, "50", frozen = true)
        val otherDecimals = holding(otherAccount, "50", decimals = 9)
        val otherProgram = holding(
            otherAccount, "50", program = SolanaPrograms.TOKEN_2022_B58,
        )
        assertEquals(
            2, SplTokens.aggregateHoldings(listOf(base, frozen)).size,
        )
        assertEquals(
            2, SplTokens.aggregateHoldings(listOf(base, otherDecimals)).size,
        )
        assertEquals(
            2, SplTokens.aggregateHoldings(listOf(base, otherProgram)).size,
        )
        // Singleton untouched (identity).
        assertSame(base, SplTokens.aggregateHoldings(listOf(base)).single())
    }

    @Test
    fun mergeAggregatesWithoutCustomsAndDedupesCustoms() {
        val a = holding(ata, "100")
        val b = holding(otherAccount, "50")
        val noCustoms = SplTokens.mergeCustomHoldings(
            listOf(a, b), emptyList(), owner,
        ) { null }
        assertEquals(1, noCustoms.size)
        assertEquals(BigInteger("150"), noCustoms[0].account.rawAmount)

        val custom = CustomSplToken(usdcMint, "USDC", "USD Coin", 6, named = true)
        val merged = SplTokens.mergeCustomHoldings(
            listOf(a), listOf(custom, custom), owner,
        ) { null }
        // Held custom flagged once, no duplicate zero row.
        assertEquals(1, merged.size)
        assertTrue(merged[0].custom)
    }

    // ---------- Dex price ----------

    @Test
    fun dexPriceDeepestSideWinsAndTinyPriceSurvives() {
        val sol = "So11111111111111111111111111111111111111112"
        // Shallow base pool ($2) vs deep quote pool (implies $0.75).
        val json = """
        {"pairs":[
          {"chainId":"solana","liquidity":{"usd":100},"priceUsd":"2",
           "baseToken":{"address":"$usdcMint"},"quoteToken":{"address":"$sol"}},
          {"chainId":"solana","liquidity":{"usd":900000},"priceUsd":"150","priceNative":"200",
           "baseToken":{"address":"$sol"},"quoteToken":{"address":"$usdcMint"}}
        ]}""".trimIndent()
        val root = Json.parseToJsonElement(json) as JsonObject
        assertEquals(
            0, BigDecimal("0.75").compareTo(SplTokens.parseDexPrice(root, usdcMint)),
        )
        // Negative price never prices a holding.
        val negative = """
        {"pairs":[{"chainId":"solana","liquidity":{"usd":1000},"priceUsd":"-3",
          "baseToken":{"address":"$usdcMint"},"quoteToken":{"address":"$sol"}}]}
        """.trimIndent()
        assertNull(
            SplTokens.parseDexPrice(
                Json.parseToJsonElement(negative) as JsonObject, usdcMint,
            ),
        )
        // Sub-1e-12 quote-derived price does not round to zero.
        val tiny = """
        {"pairs":[{"chainId":"solana","liquidity":{"usd":1000},
          "priceUsd":"0.000000001","priceNative":"1000000",
          "baseToken":{"address":"$sol"},"quoteToken":{"address":"$usdcMint"}}]}
        """.trimIndent()
        val tinyPrice = SplTokens.parseDexPrice(
            Json.parseToJsonElement(tiny) as JsonObject, usdcMint,
        )
        assertTrue(tinyPrice != null && tinyPrice.signum() > 0)
    }

    // ---------- metadata sanitize ----------

    @Test
    fun metadataStripsSpoofCharacters() {
        val bytes = mutableListOf<Byte>()
        bytes.add(4)
        ByteArray(32) { 1 }.forEach { bytes.add(it) }
        ByteArray(32) { 2 }.forEach { bytes.add(it) }
        fun pushString(text: String) {
            val raw = text.toByteArray(Charsets.UTF_8)
            bytes.add((raw.size and 0xff).toByte())
            bytes.add(((raw.size ushr 8) and 0xff).toByte())
            bytes.add(0); bytes.add(0)
            raw.forEach { bytes.add(it) }
        }
        pushString("USD\u202ECoin")
        pushString("US\u200BDC")
        assertEquals(
            "USDCoin" to "USDC",
            SplTokens.parseMetadata(bytes.toByteArray()),
        )
    }

    // ---------- AddToken generation ----------

    @Test
    fun generationGuardStalesOnInvalidateAndNewLeg() {
        val generation = AddTokenGeneration()
        val first = generation.begin()
        assertTrue(generation.isCurrent(first))
        // Input change stales the in-flight leg.
        generation.invalidate()
        assertFalse(generation.isCurrent(first))
        // A newer leg stales the older one.
        val second = generation.begin()
        val third = generation.begin()
        assertFalse(generation.isCurrent(second))
        assertTrue(generation.isCurrent(third))
    }

    @Test
    fun tempDirHelperSanity() {
        val dir: File = Files.createTempDirectory("batchc").toFile()
        assertTrue(dir.isDirectory)
        dir.deleteRecursively()
    }
}
