package com.chameleonsi.wallet

import com.chameleonsi.wallet.market.MarketTokenCandidate
import com.chameleonsi.wallet.ui.GlobalSearchPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** remains066 item 1: Search duplicate classes, not SOL only. */
class Remains066SearchTest {
    private fun candidate(chainId: Long, contract: String, symbol: String) =
        MarketTokenCandidate(chainId, contract, symbol, symbol, BigDecimal.ONE, null, BigDecimal.TEN)

    private val wsol = "So11111111111111111111111111111111111111112"
    private val splUsdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val splUsdt = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
    private val cloneSol = "SoL1111111111111111111111111111111111111111"

    @Test fun solFamilyRenderedDropsWsolMarketKeepsClone() {
        val keys = GlobalSearchPolicy.renderedDuplicateKeys(
            listOf("SOL"), listOf("SOL" to null),
        )
        val kept = GlobalSearchPolicy.dedupeMarket(
            keys, listOf(candidate(-2, wsol, "SOL"), candidate(-2, cloneSol, "SOL")),
        )
        assertEquals(listOf(cloneSol), kept.map { it.contract })
    }

    @Test fun usdcUsdtFamiliesDropSplMembers() {
        val keys = GlobalSearchPolicy.renderedDuplicateKeys(listOf("USDC", "USDT"), emptyList())
        val kept = GlobalSearchPolicy.dedupeMarket(
            keys,
            listOf(candidate(-2, splUsdc, "USDC"), candidate(-2, splUsdt, "USDT"),
                candidate(-2, cloneSol, "USDC")),
        )
        assertEquals(listOf(cloneSol), kept.map { it.contract })
    }

    @Test fun heldSplRenderedDropsMarketTwin() {
        val bonk = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        val keys = GlobalSearchPolicy.renderedDuplicateKeys(
            emptyList(), listOf("SPL" to bonk),
        )
        assertTrue(GlobalSearchPolicy.dedupeMarket(
            keys, listOf(candidate(-2, bonk, "BONK")),
        ).isEmpty())
    }

    @Test fun notRenderedKeepsMarketRowNoFalseEmpty() {
        val kept = GlobalSearchPolicy.dedupeMarket(
            GlobalSearchPolicy.renderedDuplicateKeys(emptyList(), emptyList()),
            listOf(candidate(-2, wsol, "SOL")),
        )
        assertEquals(1, kept.size)
    }

    @Test fun nativeSolKeyAloneDropsWsolTwin() {
        val kept = GlobalSearchPolicy.dedupeMarket(
            setOf("-2:native"), listOf(candidate(-2, wsol, "SOL")),
        )
        assertTrue(kept.isEmpty())
    }

    @Test fun duplicateLocalRecordsRenderOnceAddedWins() {
        fun rec(held: Boolean, added: Boolean) = GlobalSearchPolicy.LocalTokenRecord(
            key = GlobalSearchPolicy.tokenKey(1, "0x1111111111111111111111111111111111111111"),
            chainId = 1, contract = "0x1111111111111111111111111111111111111111",
            symbol = "PEPE", name = "Pepe", held = held,
            registryVerified = !added, added = added,
        )
        val hits = GlobalSearchPolicy.searchLocalTokens(
            listOf(rec(false, false), rec(false, true)), "PEPE",
        )
        assertEquals(1, hits.size)
        assertTrue(hits[0].added)
        assertEquals(1, GlobalSearchPolicy.pasteHits(
            listOf(rec(false, false), rec(false, true)),
            "0x1111111111111111111111111111111111111111",
        ).size)
    }
}
