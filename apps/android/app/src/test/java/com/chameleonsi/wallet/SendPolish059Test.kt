package com.chameleonsi.wallet

import com.chameleonsi.wallet.market.MarketService
import com.chameleonsi.wallet.market.MarketTokenCandidate
import java.math.BigDecimal
import com.chameleonsi.wallet.ui.AssetFamily
import com.chameleonsi.wallet.ui.GlobalSearchPolicy
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SendPolish059Test {
    @Test
    fun celoExactBeatsChainNameFamilyMatch() {
        assertEquals(0, GlobalSearchPolicy.tokenRank("CELO", "Celo", "CELO"))
        val link = AssetFamily.family("LINK")!!
        val rank = GlobalSearchPolicy.familyRank(link, "CELO")
        assertTrue("chain-only rank $rank must trail exact", rank == null || rank > 4)
    }

    @Test
    fun celoNativeTwinDedupedFromMarket() {
        val c = MarketTokenCandidate(
            chainId = 42220L,
            contract = "0x471ece3750da237f93b8e339c536989b8978a438",
            symbol = "CELO", name = "Celo native asset",
            priceUsd = BigDecimal("0.0513"), changeH24 = null,
            liquidityUsd = BigDecimal.TEN,
        )
        assertTrue(
            GlobalSearchPolicy.dedupeMarket(
                setOf("42220:native"), listOf(c),
            ).isEmpty(),
        )
    }

    @Test
    fun gtTokenInfoParsesDescriptionAndLinks() {
        val root = Json.parseToJsonElement(
            """{"data":{"attributes":{"description":"A <b>token</b>  here",
            "websites":["https://example.org"],
            "twitter_handle":"example","telegram_handle":null}}}""",
        )
        val d = MarketService.parseGtTokenInfo(root)
        assertEquals("A token here", d.description)
        assertEquals(listOf("Website", "X"), d.links.map { it.label })
    }
}
