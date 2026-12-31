package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.RssParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** news088 (ChameleonSI): BeInCrypto still not one page.
 *  The 650-char cap overflowed: hero + header + source
 *  + title leaves ~13 body lines, and 650 chars plus
 *  paragraph spacing ran past the fold (21-bic).
 *  Decrypt/CryptoSlate excerpts that fit are
 *  ~200-300 chars. Short read is now 400 chars in at
 *  most 4 paragraphs, summary fallback capped too;
 *  Decrypt/CryptoSlate preserved exactly. */
class News088Test {

    private fun feed(
        host: String,
        description: String,
        content: String?,
    ): String {
        val encoded = if (content == null) {
            ""
        } else {
            "<content:encoded><![CDATA[$content]]" +
                "></content:encoded>"
        }
        return """
            <rss version="2.0"
              xmlns:content="http://purl.org/rss/1.0/modules/content/">
            <channel><title>x</title>
            <item>
              <title>AMD Stock Investors May Have a Much
              Cheaper Alternative in 2027</title>
              <link>https://$host/story</link>
              <pubDate>Mon, 28 Dec 2026 17:59:32 +0000</pubDate>
              <description><![CDATA[$description]]></description>
              $encoded
            </item>
            </channel></rss>
        """.trimIndent()
    }

    // Paragraph shapes from the 21-bic capture.
    private val bicArticle = buildString {
        append("<p>Investors looking to profit from the AI ")
        append("boom in 2027 could be paying nine times more ")
        append("for every dollar of expected earnings by ")
        append("buying AMD stock instead of South Korea's ")
        append("SK hynix.</p>")
        append("<p>Both companies benefit from the billions ")
        append("of dollars pouring into AI data centers. AMD ")
        append("designs the processors, while SK hynix ")
        append("supplies the high-speed memory those ")
        append("processors need.</p>")
        append("<p>Yet AMD trades at nearly 28 times expected ")
        append("earnings, compared with just 3 times for SK ")
        append("hynix.</p>")
        append("<p>AMD stock and SK hynix price to expected ")
        append("earnings compared. Source: CompaniesMarketCap</p>")
        repeat(10) {
            append("<p>Later section paragraph $it with more ")
            append("analysis that belongs on the publisher ")
            append("page, not the one-page read.</p>")
        }
    }

    @Test
    fun capFitsOnePage() {
        assertEquals(400, RssParser.MAX_SHORT_READ_LENGTH)
        assertEquals(4, RssParser.MAX_SHORT_READ_PARAGRAPHS)
    }

    @Test
    fun beInCryptoEndsOnThePage() {
        val article = RssParser.parse(
            feed("beincrypto.com", "Excerpt.", bicArticle),
            LearnSources.beInCrypto,
        ).single()
        assertTrue(article.body.length <= 400)
        assertTrue(article.body.split("\n\n").size <= 4)
        assertTrue(article.body.contains("Investors looking"))
        assertTrue(article.body.contains("processors need."))
        // Third paragraph + caption ran past the fold.
        assertFalse(article.body.contains("28 times"))
        assertFalse(article.body.contains("CompaniesMarketCap"))
    }

    @Test
    fun newsBtcShortParagraphsBounded() {
        val manyShort = buildString {
            repeat(12) {
                append("<p>Key point $it: staked ether fell ")
                append("by a specific amount this month.</p>")
            }
        }
        val article = RssParser.parse(
            feed("www.newsbtc.com", "Excerpt.", manyShort),
            LearnSources.newsBtc,
        ).single()
        assertTrue(article.body.length <= 400)
        assertTrue(article.body.split("\n\n").size <= 4)
        assertTrue(article.body.contains("Key point 0"))
        assertFalse(article.body.contains("Key point 5"))
    }

    @Test
    fun summaryFallbackCappedForShortRead() {
        val longExcerpt = buildString {
            repeat(12) {
                append("Specific sentence $it about the story ")
                append("with the key figure included here. ")
            }
        }
        val article = RssParser.parse(
            feed("beincrypto.com", longExcerpt, null),
            LearnSources.beInCrypto,
        ).single()
        assertTrue(article.summary.length <= 400)
        assertTrue(article.summary.contains("Specific sentence 0"))
    }

    @Test
    fun decryptAndCryptoSlatePreserved() {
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
}
