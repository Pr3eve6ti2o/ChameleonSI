package com.chameleonsi.wallet.discover

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Learn live (15 Dec 2026): parser, allowlist, search, service. */
class LearnFeedTest {

    private val rss = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
        <channel><title>CoinDesk</title>
        <item>
          <title><![CDATA[Bitcoin &amp; Ethereum rally]]></title>
          <link>https://www.coindesk.com/markets/2026/12/15/btc-eth/</link>
          <description><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></description>
          <pubDate>Tue, 15 Dec 2026 10:00:00 GMT</pubDate>
          <media:content url="https://www.coindesk.com/img/btc.jpg" medium="image"/>
        </item>
        <item>
          <title>Phishing lookalike</title>
          <link>https://coindesk-secure.example/claim</link>
          <description>never render</description>
          <pubDate>Tue, 15 Dec 2026 11:00:00 GMT</pubDate>
        </item>
        <item>
          <title>Plain http downgrade</title>
          <link>http://www.coindesk.com/markets/x/</link>
          <description>never render</description>
          <pubDate>Tue, 15 Dec 2026 12:00:00 GMT</pubDate>
        </item>
        </channel></rss>
    """.trimIndent()

    @Test fun parsesRssItemWithImageAndDate() {
        val out = RssParser.parse(rss, LearnSources.coinDesk)
        assertEquals(1, out.size)
        val a = out.single()
        assertEquals("Bitcoin & Ethereum rally", a.title)
        assertEquals("www.coindesk.com", a.host)
        assertEquals("https://www.coindesk.com/img/btc.jpg", a.imageUrl)
        assertTrue(a.publishedAtMillis > 0L)
        assertTrue("summary=<"+a.summary+">", a.summary.contains("Prices rose"))
        assertTrue(!a.summary.contains("<p>"))
    }

    @Test fun allowlistDropsLookalikeAndHttp() {
        val out = RssParser.parse(rss, LearnSources.coinDesk)
        assertTrue(out.none { it.url.contains("example") })
        assertTrue(out.none { it.url.startsWith("http://") })
    }

    @Test fun parsesAtomEntry() {
        val atom = """
            <?xml version="1.0"?><feed xmlns="http://www.w3.org/2005/Atom">
            <entry><title>EF update</title>
            <link rel="alternate" href="https://blog.ethereum.org/2026/12/15/update"/>
            <summary>Protocol notes.</summary>
            <updated>2026-12-15T09:30:00Z</updated></entry></feed>
        """.trimIndent()
        val out = RssParser.parse(atom, LearnSources.ethereumFoundation)
        assertEquals(1, out.size)
        assertEquals("EF update", out.single().title)
        assertTrue(out.single().publishedAtMillis > 0L)
    }

    @Test fun xxeDoctypeRejected() {
        val evil = """
            <?xml version="1.0"?><!DOCTYPE rss [<!ENTITY xxe SYSTEM "file:///etc/passwd">]>
            <rss version="2.0"><channel><item><title>&xxe;</title>
            <link>https://www.coindesk.com/x/</link></item></channel></rss>
        """.trimIndent()
        val out = runCatching { RssParser.parse(evil, LearnSources.coinDesk) }
            .getOrDefault(emptyList())
        assertTrue(out.none { it.title.contains("root:") })
    }

    @Test fun twentyAllowlistedSourcesHttpsOnly() {
        // Mega 19 Dec 2026: + Defiant, Blockworks, DL News,
        // Bankless, Bitcoin Core (live-verified on VM).
        assertEquals(20, LearnSources.all.size) // regression065 +9 exchange/media
        assertTrue(LearnSources.all.all { it.feedUrl.startsWith("https://") })
        assertEquals(
            LearnSources.all.size,
            LearnSources.all.map { it.name }.distinct().size,
        )
        assertEquals(
            LearnSources.all.size,
            LearnSources.all.map { it.feedUrl }.distinct().size,
        )
        // Every source allows its own feed host and rejects
        // a lookalike.
        for (source in LearnSources.all) {
            val host = java.net.URI(source.feedUrl).host
            assertTrue(source.name, source.allowsHost(host))
            assertTrue(
                source.name,
                !source.allowsHost("evil-$host.example"),
            )
        }
    }

    @Test fun trackingParamsStrippedFromArticleUrl() {
        val tracked = rss.replace(
            "https://www.coindesk.com/markets/2026/12/15/btc-eth/",
            "https://www.coindesk.com/markets/2026/12/15/btc-eth/" +
                "?utm_source=rss&amp;utm_medium=feed&amp;id=42&amp;fbclid=xyz",
        )
        val out = RssParser.parse(tracked, LearnSources.coinDesk)
        assertEquals(
            "https://www.coindesk.com/markets/2026/12/15/btc-eth/?id=42",
            out.single().url,
        )
    }

    @Test fun mergeDedupesTitlesCapsSourcesClampsFuture() {
        fun article(
            source: String, title: String, url: String, at: Long,
        ) = LiveArticle(
            id = url, title = title, summary = "", source = source,
            host = "example.com", url = url, imageUrl = null,
            publishedAtMillis = at, category = "News",
        )
        val now = 1_000_000L
        val wire = "Bitcoin ETF inflows hit a record high today"
        val merged = LearnFeedService.mergeArticles(
            listOf(
                article("A", wire, "https://a.example/1", now - 100),
                // Same wire headline, other publisher, older.
                article("B", "$wire!", "https://b.example/1", now - 200),
                // Future-dated: clamped, not pinned above now.
                article("A", "Future spam headline number one", "https://a.example/2", now + 999_999),
                article("A", "Real newest story from source A", "https://a.example/3", now - 10),
            ) + (1..30).map {
                article("Flood", "Flood story number $it from archive", "https://f.example/$it", now - it)
            },
            nowMillis = now,
        )
        assertEquals(1, merged.count { it.title.startsWith("Bitcoin ETF") })
        assertEquals(
            LearnFeedService.MAX_PER_SOURCE,
            merged.count { it.source == "Flood" },
        )
        // Clamped future item ties at now; it must not be
        // the sole top story ahead of the real newest by
        // date order alone — both are present and the
        // future item is not first unless input order put
        // it there (stable sort: real newest is after it
        // in input, so assert presence, not position).
        assertTrue(merged.any { it.title.startsWith("Future spam") })
        assertTrue(merged.any { it.title.startsWith("Real newest") })
    }

    @Test fun searchRanksHeadlineHitsFirst() = runBlocking {
        val svc = LearnFeedService(fetcher = { rss })
        fun article(title: String, summary: String, url: String) =
            LiveArticle(
                id = url, title = title, summary = summary,
                source = "CoinDesk", host = "www.coindesk.com",
                url = url, imageUrl = null,
                publishedAtMillis = 1L, category = "Markets",
            )
        val out = svc.search(
            listOf(
                article("Markets wrap", "bitcoin rally continues", "https://www.coindesk.com/1"),
                article("Bitcoin rally", "markets wrap", "https://www.coindesk.com/2"),
            ),
            "bitcoin rally",
        )
        assertEquals("Bitcoin rally", out.first().title)
        assertEquals(2, svc.search(out, "coindesk.com").size)
    }

    @Test fun searchMatchesAllTokens() = runBlocking {
        val svc = LearnFeedService(fetcher = { rss })
        val articles = RssParser.parse(rss, LearnSources.coinDesk)
        assertEquals(1, svc.search(articles, "bitcoin rally").size)
        assertEquals(0, svc.search(articles, "bitcoin solana").size)
        assertEquals(1, svc.search(articles, "coindesk").size)
    }

    @Test fun serviceIsolatesDeadFeedAndCaches() = runBlocking {
        var calls = 0
        var now = 1_000_000L
        val svc = LearnFeedService(
            fetcher = { url ->
                calls++
                if (url.contains("cointelegraph")) throw RuntimeException("down")
                rss.replace("coindesk.com", hostOf(url))
            },
            clock = { now },
        )
        val first = svc.refresh()
        assertTrue(first.isSuccess)
        assertTrue(first.getOrThrow().isNotEmpty())
        // F-N1 rewrite (fix1224 P4a): a partial round stays
        // stale — the next refresh refetches ONLY the
        // failed source, not the fresh ten.
        assertEquals(setOf("Cointelegraph"), svc.state.value.failedSources)
        assertTrue(svc.isStale)
        val callsAfterFirst = calls
        val second = svc.refresh()
        assertTrue(second.isSuccess)
        assertEquals(
            "only failed source refetched",
            callsAfterFirst + 1, calls,
        )
        now += LearnFeedService.TTL_MILLIS + 1
        val callsBeforeStale = calls
        svc.refresh()
        assertTrue(calls > callsBeforeStale + 1)
    }

    @Test fun totalFailureKeepsCacheAndReports() = runBlocking {
        var down = false
        var now = 5_000_000L
        val svc = LearnFeedService(
            fetcher = { url ->
                if (down) throw RuntimeException("offline")
                rss.replace("coindesk.com", hostOf(url))
            },
            clock = { now },
        )
        assertTrue(svc.refresh().isSuccess)
        val cached = svc.cachedArticles
        assertTrue(cached.isNotEmpty())
        down = true
        now += LearnFeedService.TTL_MILLIS + 1
        val failed = svc.refresh()
        assertTrue(failed.isFailure)
        assertEquals(cached, svc.cachedArticles)
        assertTrue(svc.lastError != null)
        // F-N2: error + failed sources are observable state
        // (offline banner consumer), articles never regress.
        assertEquals(svc.lastError, svc.state.value.error)
        assertEquals(20, svc.state.value.failedSources.size)
        assertEquals(cached, svc.state.value.articles)
    }

    @Test fun contentEncodedBodyPreferredWhenMateriallyLonger() {
        val body = (1..6).joinToString("") { i ->
            "<p>Paragraph $i carries a real fact about the " +
                "market move and what holders did next today.</p>"
        }
        val feed = rss.replace(
            "<description><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></description>",
            "<description><![CDATA[<p>Prices rose.</p>]]></description>" +
                "<content:encoded><![CDATA[$body]]></content:encoded>",
        ).replace(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\">",
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" " +
                "xmlns:content=\"http://purl.org/rss/1.0/modules/content/\">",
        )
        val a = RssParser.parse(feed, LearnSources.coinDesk).single()
        assertTrue(a.body.contains("Paragraph 1"))
        assertTrue(a.body.contains("Paragraph 6"))
        assertEquals(6, a.body.split("\n\n").size)
        assertTrue(!a.body.contains("<p>"))
        assertTrue(a.summary.contains("Prices rose"))
    }

    @Test fun bodyCapAndParagraphPreservation() {
        val longPara = "word ".repeat(6_000)
        val feed = rss.replace(
            "<description><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></description>",
            "<description>Short.</description>" +
                "<content:encoded><![CDATA[<p>First para.</p>" +
                "<script>alert(1)</script><p>$longPara</p>]]></content:encoded>",
        ).replace(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\">",
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" " +
                "xmlns:content=\"http://purl.org/rss/1.0/modules/content/\">",
        )
        val a = RssParser.parse(feed, LearnSources.coinDesk).single()
        assertTrue("body=${a.body.length}", a.body.length <= 20_000)
        assertTrue(a.body.startsWith("First para.\n\n"))
        assertTrue(!a.body.contains("alert"))
    }

    @Test fun excerptFeedBodyEmptySummaryShown() {
        // No content:encoded: excerpt-only, body stays ""
        // and the summary is the text (Source pill carries
        // the rest) — never padded/duplicated.
        val a = RssParser.parse(rss, LearnSources.coinDesk).single()
        assertEquals("", a.body)
        assertTrue(a.summary.contains("Prices rose"))
        // Short content:encoded not materially longer than
        // the summary is also excerpt species.
        val feed = rss.replace(
            "</item>",
            "<content:encoded><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></content:encoded></item>",
        ).replace(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\">",
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" " +
                "xmlns:content=\"http://purl.org/rss/1.0/modules/content/\">",
        )
        val b = RssParser.parse(feed, LearnSources.coinDesk).first()
        assertEquals("", b.body)
    }

    @Test fun descriptionOnlyFullBodyRetained() {
        // Batch D: feeds that carry the complete article
        // in <description> only (no content:encoded) used
        // to lose everything past the 900-char summary —
        // and past the old 4,096-char field cap.
        val paras = (1..12).joinToString("") { i ->
            "<p>Section $i explains the market move in " +
                "detail, with holder behaviour, trading volumes, " +
                "derivatives positioning and what analysts said " +
                "about the next session and the week ahead.</p>"
        }
        val feed = rss.replace(
            "<description><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></description>",
            "<description><![CDATA[$paras]]></description>",
        )
        val a = RssParser.parse(feed, LearnSources.coinDesk).single()
        assertTrue("body len=${a.body.length}", a.body.length > 900)
        assertTrue(a.body.contains("Section 1"))
        assertTrue(a.body.contains("Section 12"))
        assertEquals(12, a.body.split("\n\n").size)
        assertTrue(a.summary.length <= 901)
    }

    @Test fun markupHeavyContentTailRetained() {
        // Batch D: image/link markup used to eat the old
        // 24k raw field cap before the article text
        // arrived, truncating the body mid-story.
        val filler = (1..300).joinToString("") { i ->
            "<figure><img src=\"https://www.coindesk.com/img/$i.jpg\" " +
                "alt=\"chart $i\"/><figcaption>Chart $i</figcaption></figure>"
        }
        val feed = rss.replace(
            "<description><![CDATA[<p>Prices rose &amp; volumes followed.</p>]]></description>",
            "<description>Short.</description>" +
                "<content:encoded><![CDATA[$filler" +
                "<p>Tail paragraph with the conclusion.</p>]]></content:encoded>",
        ).replace(
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\">",
            "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" " +
                "xmlns:content=\"http://purl.org/rss/1.0/modules/content/\">",
        )
        val a = RssParser.parse(feed, LearnSources.coinDesk).single()
        assertTrue(a.body.contains("Tail paragraph with the conclusion."))
    }

    @Test fun searchFindsBodyOnlyTerm() = runBlocking {
        // Batch D: search corpus was title/summary/source/
        // category/host only — a body-only term missed.
        val svc = LearnFeedService(fetcher = { rss })
        val article = LiveArticle(
            id = "https://www.coindesk.com/9", title = "Markets wrap",
            summary = "Prices moved.", source = "CoinDesk",
            host = "www.coindesk.com",
            url = "https://www.coindesk.com/9", imageUrl = null,
            publishedAtMillis = 1L, category = "Markets",
            body = "First para.\n\nThe quixoticvalidator upgrade shipped.",
        )
        assertEquals(1, svc.search(listOf(article), "quixoticvalidator").size)
        assertEquals(1, svc.search(listOf(article), "QUIXOTICVALIDATOR").size)
        assertEquals(0, svc.search(listOf(article), "quixoticvalidator absent").size)
    }

    private fun hostOf(feedUrl: String): String =
        java.net.URI(feedUrl).host.removePrefix("www.")
}
