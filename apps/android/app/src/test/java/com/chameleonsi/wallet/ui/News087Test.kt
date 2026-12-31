package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.RssParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** news087 (ChameleonSI): News is a short one-page
 *  ~60-second read, then scroll. Decrypt/CryptoSlate
 *  display that way because their feeds carry excerpts
 *  only. BeInCrypto/NewsBTC carry the complete article
 *  in content:encoded and the reader prefers body, so
 *  those two broke the one-page read. Only those two
 *  are shortened; every other source is preserved. */
class News087Test {

    private fun feed(
        host: String,
        description: String,
        content: String?,
    ): String {
        val encoded = if (content == null) {
            ""
        } else {
            "<content:encoded><![CDATA[$content]]></content:encoded>"
        }
        return """
            <rss version="2.0"
              xmlns:content="http://purl.org/rss/1.0/modules/content/">
            <channel><title>x</title>
            <item>
              <title>Bitcoin story headline for the reader</title>
              <link>https://$host/story</link>
              <pubDate>Mon, 28 Dec 2026 17:59:32 +0000</pubDate>
              <description><![CDATA[$description]]></description>
              $encoded
            </item>
            </channel></rss>
        """.trimIndent()
    }

    private val fullArticle = buildString {
        append("<p>Opening marker: the first specific point ")
        append("of the story, with the key figure included.</p>")
        append("<p>Second paragraph adds the next specific ")
        append("detail a reader needs on the one page.</p>")
        repeat(12) {
            append("<p>Later section paragraph $it with more ")
            append("analysis, background, quotes and context ")
            append("that belongs on the publisher page.</p>")
        }
        append("<p>End marker: closing line of the article.</p>")
    }

    @Test
    fun beInCryptoAndNewsBtcAreShortOnePageReads() {
        for ((source, host) in listOf(
            LearnSources.beInCrypto to "beincrypto.com",
            LearnSources.newsBtc to "www.newsbtc.com",
        )) {
            val article = RssParser.parse(
                feed(host, "Short excerpt line.", fullArticle),
                source,
            ).single()
            assertTrue(source.name, article.body.isNotBlank())
            assertTrue(
                source.name + " body=" + article.body.length,
                article.body.length <=
                    RssParser.MAX_SHORT_READ_LENGTH,
            )
            assertTrue(article.body.contains("Opening marker"))
            assertFalse(article.body.contains("End marker"))
        }
    }

    @Test
    fun decryptAndCryptoSlateExcerptsUnchanged() {
        // Excerpt-only feeds: no content:encoded, body
        // stays empty and the summary is the display —
        // exactly the working one-page read.
        val decrypt = RssParser.parse(
            feed(
                "decrypt.co",
                "Bitcoin is struggling to reclaim the level " +
                    "as traders reduce risk before year-end.",
                null,
            ),
            LearnSources.decrypt,
        ).single()
        assertEquals("", decrypt.body)
        assertTrue(decrypt.summary.contains("struggling"))

        val slate = RssParser.parse(
            feed(
                "cryptoslate.com",
                "A move per bitcoin can mean a larger gain " +
                    "on one qualifying futures contract.",
                null,
            ),
            LearnSources.cryptoSlate,
        ).single()
        assertEquals("", slate.body)
        assertTrue(slate.summary.contains("qualifying"))
    }

    @Test
    fun otherFullBodySourcesPreserved() {
        // Preserve others: an unflagged source carrying
        // a complete article keeps its complete body.
        val article = RssParser.parse(
            feed("ambcrypto.com", "Short excerpt.", fullArticle),
            LearnSources.ambCrypto,
        ).single()
        assertTrue(article.body.contains("Opening marker"))
        assertTrue(article.body.contains("End marker"))
        assertTrue(
            article.body.length >
                RssParser.MAX_SHORT_READ_LENGTH,
        )
    }

    @Test
    fun onlyBeInCryptoAndNewsBtcFlagged() {
        assertEquals(
            listOf("BeInCrypto", "NewsBTC"),
            LearnSources.all.filter { it.shortRead }
                .map { it.name },
        )
    }
}
