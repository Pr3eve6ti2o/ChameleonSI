package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.discover.LearnFeedService
import com.chameleonsi.wallet.discover.LiveArticle
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** token085 News: complete body wins dedupe; offline
 *  banner is total failure only, Retry can clear it. */
class News085Test {

    private fun article(
        source: String, published: Long, body: String,
    ) = LiveArticle(
        id = "https://example.com/$source",
        title = "Bitcoin ETF inflows hit record high today",
        summary = "excerpt",
        source = source,
        host = "example.com",
        url = "https://example.com/$source",
        imageUrl = null,
        publishedAtMillis = published,
        category = "Bitcoin",
        body = body,
    )

    @Test
    fun fullerBodyWinsSameStory() {
        val excerpt = article("CryptoSlate", 2_000L, "")
        val full = article("BeInCrypto", 1_000L, "x".repeat(3_000))
        val merged = LearnFeedService.mergeArticles(
            listOf(excerpt, full), nowMillis = 3_000L,
        )
        assertEquals(1, merged.size)
        assertEquals("BeInCrypto", merged[0].source)
        assertEquals(3_000, merged[0].body.length)
        // Excerpt never replaces a complete copy.
        val merged2 = LearnFeedService.mergeArticles(
            listOf(full.copy(publishedAtMillis = 2_000L), excerpt),
            nowMillis = 3_000L,
        )
        assertEquals(1, merged2.size)
        assertEquals(3_000, merged2[0].body.length)
    }

    @Test
    fun offlineBannerTotalFailureOnly() {
        val root = listOf(
            File("src/main/java/com/chameleonsi/wallet"),
            File("app/src/main/java/com/chameleonsi/wallet"),
        ).first { it.exists() }
        val ui = File(root, "ui/screens/LearnLiveUi.kt").readText()
        assertTrue(ui.contains("state.offline = serviceState.refreshFailed"))
        assertFalse(
            ui.contains("state.offline = serviceState.failedSources"),
        )
        val cache = File(root, "discover/LearnDiskCache.kt").readText()
        assertTrue(cache.contains("sortedBy { it.publishedAtMillis }"))
    }
}
