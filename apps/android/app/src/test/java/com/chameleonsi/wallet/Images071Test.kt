package com.chameleonsi.wallet

import com.chameleonsi.wallet.discover.LearnCatalog
import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.RssParser
import com.chameleonsi.wallet.discover.ogImageUrl
import com.chameleonsi.wallet.nft.NftMedia
import com.chameleonsi.wallet.nft.NftMediaPolicy
import com.chameleonsi.wallet.nft.NftMediaState
import com.chameleonsi.wallet.swap.SwapCatalogueService
import com.chameleonsi.wallet.ui.screens.TokenIconPolicy
import org.junit.Assert.*
import org.junit.Test

class Images071Test {
    @Test fun learnEveryArticleHasHttpsImage() {
        assertEquals(24, LearnCatalog.articles.size)
        LearnCatalog.articles.forEach {
            assertNotNull(it.id, it.imageUrl)
            assertTrue(it.id, it.imageUrl!!.startsWith("https://"))
            assertFalse(it.id, it.imageUrl!!.endsWith(".avif"))
        }
    }
    @Test fun blockworksEnclosureAndDecryptHostsParse() {
        val bw = """<feed xmlns="http://www.w3.org/2005/Atom"><entry><title>T</title><link href="https://blockworks.com/news/x"/><id>1</id><updated>2026-12-27T00:00:00Z</updated><summary>S</summary><link rel="enclosure" href="https://blockworks-co.imgix.net/a.png" type="image/png"/></entry></feed>"""
        assertEquals("https://blockworks-co.imgix.net/a.png",
            RssParser.parse(bw, LearnSources.blockworks).first().imageUrl)
        val dc = """<rss><channel><item><title>T</title><link>https://decrypt.co/1</link><description><![CDATA[<img data-src="https://img.decrypt.co/a.jpg">S]]></description><pubDate>Sat, 27 Dec 2026 00:00:00 GMT</pubDate></item></channel></rss>"""
        assertEquals("https://img.decrypt.co/a.jpg",
            RssParser.parse(dc, LearnSources.decrypt).first().imageUrl)
    }
    @Test fun ogImageParsed() {
        assertEquals("https://ambcrypto.com/a.jpg",
            ogImageUrl("""<meta property="og:image" content="https://ambcrypto.com/a.jpg">"""))
        assertNull(ogImageUrl("<html></html>"))
    }
    @Test fun svgRemoteIsRenderable() {
        assertEquals(NftMediaState.REMOTE,
            NftMediaPolicy.classify("https://example.com/a.svg"))
    }
    @Test fun tokenPayloadIpfsAndHttpResolve() {
        val c = TokenIconPolicy.candidates(1, "0x1111111111111111111111111111111111111111",
            "ipfs://bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi/logo.png")
        assertTrue(c.any { it.contains("/ipfs/bafy") })
        assertEquals("https://example.com/a.png",
            SwapCatalogueService.safeIconUrl("http://example.com/a.png"))
        assertNotNull(SwapCatalogueService.safeIconUrl(
            "ipfs://bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi/a.png"))
    }
    @Test fun ipfsQueryAndGatewayForms() {
        val urls = NftMedia.fallbackUrls(
            "https://gateway.example/ipfs/bafybeigdyrzt5sfp7udm7hu76uh7y26nf3efuylqabf3oclgtqy55fbzdi/a%20b.png?x=1")
        assertTrue(urls.size > 1)
        assertTrue(urls.all { it.contains("?x=1") })
        assertTrue(urls.none { it.contains("%2520") })
    }
}
