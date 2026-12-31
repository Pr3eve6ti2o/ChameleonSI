package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.discover.LearnDiskCache
import com.chameleonsi.wallet.discover.LearnFeedService
import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.RssParser
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** bic086 (ChameleonSI: BeInCrypto still same/incomplete
 *  after 0.10.85): the feed carries the complete article
 *  in content:encoded — beginning, middle and end must
 *  all survive parsing; and the pre-085 disk cache (v3,
 *  bodies dropped longest-first = excerpt-only rows)
 *  must not seed the upgraded app. */
class News086Test {

    @Test
    fun beInCryptoShapedFeedIsShortOnePageRead() {
        // news087 supersedes the 086 complete-article
        // expectation: ChameleonSI wants the short one-page
        // read Decrypt/CryptoSlate already display, so
        // BeInCrypto keeps its opening only.
        val paras = buildString {
            append("<p><strong>Beginning marker: investors could ")
            append("be paying nine times more for earnings.</strong></p>")
            append("<p>Both companies benefit from data centers.</p>")
            append("<h2>Middle heading marker</h2>")
            append("<p>Middle marker: revenue jumped last quarter, ")
            append("analysts expect earnings to more than double, ")
            append("and profits may not be sustainable at record ")
            append("levels for another year of growth.</p>")
            append("<blockquote><p>Embedded post text.</p></blockquote>")
            repeat(8) {
                append("<p>Filler analysis paragraph with ")
                append("background, quotes and context that ")
                append("belongs on the publisher page.</p>")
            }
            append("<p>End marker: the cheaper stock still has ")
            append("considerably more growth to deliver.</p>")
            append("<p>The post appeared first on BeInCrypto.</p>")
        }
        val feed = """
            <rss version="2.0"
              xmlns:content="http://purl.org/rss/1.0/modules/content/">
            <channel><title>BeInCrypto</title>
            <item>
              <title>AMD Stock Investors May Have a Much Cheaper Alternative in 2027</title>
              <link>https://beincrypto.com/amd-stock-alternative-2027-jpmorgan-sk-hynix/</link>
              <pubDate>Mon, 28 Dec 2026 17:59:32 +0000</pubDate>
              <description><![CDATA[AMD stock costs 28 times expected profit.]]></description>
              <content:encoded><![CDATA[$paras]]></content:encoded>
            </item>
            </channel></rss>
        """.trimIndent()
        val article = RssParser.parse(feed, LearnSources.beInCrypto).single()
        assertTrue(article.body.contains("Beginning marker"))
        assertTrue(
            article.body.length <=
                RssParser.MAX_SHORT_READ_LENGTH,
        )
        assertFalse(article.body.contains("End marker"))
        assertFalse(article.body.contains("<p>"))
    }

    @Test
    fun sourceLandingPastSoftDeadlineStillPublishes() = runBlocking {
        // bic086 root cause: BeInCrypto landed past the
        // 7s soft deadline under 20-feed contention and
        // was cancelled + marked failed every round, so
        // it never appeared in News/search at all.
        fun feed(host: String, title: String) = """
            <rss version="2.0"><channel><title>x</title>
            <item><title>$title</title>
            <link>https://$host/story</link>
            <pubDate>Mon, 28 Dec 2026 17:59:32 +0000</pubDate>
            <description>Summary text here.</description>
            </item></channel></rss>
        """.trimIndent()
        val svc = LearnFeedService(
            fetcher = { url ->
                if (url.contains("beincrypto")) {
                    delay(600)
                    feed(
                        "beincrypto.com",
                        "AMD Stock Investors Alternative",
                    )
                } else {
                    feed("www.coindesk.com", "CoinDesk headline")
                }
            },
            sources = listOf(
                LearnSources.coinDesk, LearnSources.beInCrypto,
            ),
            softDeadlineMillis = 100,
        )
        val first = svc.refresh()
        assertTrue(first.isSuccess)
        // Late source publishes without another refresh.
        var landed = false
        repeat(50) {
            if (svc.state.value.articles.any {
                    it.source == "BeInCrypto"
                }
            ) {
                landed = true
                return@repeat
            }
            delay(100)
        }
        assertTrue("late BeInCrypto article published", landed)
        assertTrue(
            svc.search(svc.state.value.searchable, "AMD")
                .any { it.source == "BeInCrypto" },
        )
    }

    @Test
    fun pre085ExcerptCacheDoesNotSeedUpgradedApp() {
        val dir = Files.createTempDirectory("learn-cache-v3").toFile()
        try {
            val file = File(dir, "articles.json")
            // v3 cache as written before 0.10.85: the
            // BeInCrypto row is excerpt-only (body dropped).
            file.writeText(
                """{"version":3,"updatedAt":null,""" +
                    """"sourceUpdatedAt":{},"bySource":{}}""",
            )
            assertNull(LearnDiskCache(dir).read())
            assertFalse("stale cache deleted", file.exists())
            assertEquals(false, file.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
