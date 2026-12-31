package com.chameleonsi.wallet.discover

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Learn is educational material only (ChameleonSI
 * 27 Dec 2026: blog announcements are not learning
 * material). Guards keep announcement feeds and
 * listing/product posts out of the catalogue.
 */
class LearnCatalogTest {

    private val articles = LearnCatalog.articles

    @Test fun catalogueIsEducationalSourcesOnly() {
        val allowed = setOf(
            "Coinbase Learn", "Kraken Learn",
            "Gemini Cryptopedia", "Binance Academy",
            "Ethereum.org", "Bitcoin.org", "Solana Learn",
            "Ledger Academy", "MetaMask Learn",
            "Uniswap Docs", "Chainlink Education",
        )
        assertTrue(articles.isNotEmpty())
        assertTrue(articles.all { it.source in allowed })
        // Blog/news feed names must never be Learn sources.
        val banned = setOf(
            "Kraken", "Gemini", "Ethereum Foundation",
            "Bitcoin Core", "Bankless", "CoinDesk",
            "Cointelegraph", "NewsBTC",
        )
        assertTrue(articles.none { it.source in banned })
    }

    @Test fun noAnnouncementTitles() {
        val banned = listOf(
            "available for trading", "coming soon",
            "now live", "launches", "listing",
            "apy", "earn up to", "introducing",
        )
        articles.forEach { article ->
            val title = article.title.lowercase()
            banned.forEach { phrase ->
                assertFalse(
                    "${article.title} contains '$phrase'",
                    phrase in title,
                )
            }
        }
    }

    @Test fun directHttpsLinksUniqueAndHostMatched() {
        assertEquals(
            articles.size,
            articles.map { it.id }.distinct().size,
        )
        assertEquals(
            articles.size,
            articles.map { it.url }.distinct().size,
        )
        assertEquals(
            articles.size,
            articles.map { it.title }.distinct().size,
        )
        articles.forEach { article ->
            val uri = URI(article.url)
            assertEquals("https", uri.scheme)
            assertEquals(article.host, uri.host)
            assertTrue(article.summary.isNotBlank())
            assertTrue(article.body.isNotBlank())
            assertTrue(article.category.isNotBlank())
            // Evergreen: no fake freshness date.
            assertEquals(0L, article.publishedAtMillis)
            assertTrue(article.imageUrl!!.startsWith("https://"))
        }
    }

    @Test fun categoriesCoverWalletUse() {
        val categories = articles.map { it.category }.toSet()
        assertTrue(
            categories.containsAll(
                setOf(
                    "Wallets", "Security", "Trading",
                    "DeFi", "Networks", "Staking",
                ),
            ),
        )
    }
}
