package com.chameleonsi.wallet.ui.screens

import com.chameleonsi.wallet.discover.LearnCatalog
import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.LiveArticle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * recheck076 guard: News = all 20 live RSS sources as
 * before (0.10.68 hid Ethereum Foundation, Bitcoin
 * Core, Bankless, Kraken, Gemini from News while Learn
 * no longer contained them — fetched but invisible).
 * Learn = educational catalogue only.
 */
class NewsLearnSeparationTest {

    private fun fixture(source: String) = LiveArticle(
        id = "fixture-$source",
        title = "Fixture $source",
        summary = "s",
        source = source,
        host = "example.com",
        url = "https://example.com/",
        imageUrl = null,
        publishedAtMillis = 1L,
        category = "News",
    )

    @Test fun newsKeepsEveryLiveSource() {
        val pool = LearnSources.all.map { fixture(it.name) }
        assertEquals(20, pool.size)
        val news = pool.forSection(ArticleSection.NEWS)
        assertEquals(pool, news)
        assertTrue(
            news.map { it.source }.containsAll(
                setOf(
                    "Ethereum Foundation", "Bitcoin Core",
                    "Bankless", "Kraken", "Gemini",
                ),
            ),
        )
    }

    @Test fun learnIsCatalogueOnlyNoNewsFeeds() {
        val pool = LearnSources.all.map { fixture(it.name) }
        val learn = pool.forSection(ArticleSection.LEARN)
        assertEquals(LearnCatalog.articles, learn)
        val newsNames = LearnSources.all.map { it.name }.toSet()
        assertTrue(learn.none { it.source in newsNames })
    }

    @Test fun learnImagesDecodableFormatsOnly() {
        LearnCatalog.articles.forEach { article ->
            val image = article.imageUrl.orEmpty().lowercase()
            assertTrue(article.title, image.startsWith("https://"))
            assertTrue(article.title, !image.contains(".ico"))
            assertTrue(article.title, !image.contains(".avif"))
        }
    }
}
