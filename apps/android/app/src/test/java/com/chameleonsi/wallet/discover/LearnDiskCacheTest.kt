package com.chameleonsi.wallet.discover

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fix1224 P4a disk cache: seed paints with the fetcher
 *  never called; corrupt/oversize = miss, never crash. */
class LearnDiskCacheTest {

    private fun article(
        source: LearnSources.Source,
        index: Int,
        body: String = ""
    ): LiveArticle {
        val host = java.net.URI(source.feedUrl).host
        val url = "https://$host/story-$index"
        return LiveArticle(
            id = url,
            title = "${source.name} headline $index",
            summary = "Summary $index.",
            source = source.name,
            host = host,
            url = url,
            imageUrl = null,
            publishedAtMillis = 1_700_000_000_000L - index,
            category = source.category,
            body = body,
        )
    }

    @Test fun seedPaintsWithFetcherNeverCalled() = runBlocking {
        val dir = Files.createTempDirectory("learn-cache").toFile()
        try {
            val now = 1_700_000_100_000L
            val cache = LearnDiskCache(dir, clock = { now })
            val bySource = LearnSources.all.associate { source ->
                source.name to listOf(
                    article(source, 1, body = "Full body text. ".repeat(600))
                )
            }
            val stamps = LearnSources.all.associate { it.name to now }
            assertTrue(
                cache.write(
                    bySource = bySource,
                    sourceUpdatedAt = stamps,
                    updatedAt = now,
                )
            )
            // Batch D: full body retained in cache
            // (9,600 chars here — the old 8k truncation
            // silently shortened the article on restart).
            val readBack = cache.read()
            assertTrue(readBack != null)
            // news087: BeInCrypto/NewsBTC cached bodies
            // shorten to the one-page read on read;
            // every other source keeps its full body.
            assertTrue(
                readBack!!.bySource.entries.all { (name, rows) ->
                    rows.all {
                        if (name in listOf("BeInCrypto", "NewsBTC")) {
                            it.body.length <= 400
                        } else {
                            it.body.length == 9_600
                        }
                    }
                }
            )

            var fetcherCalls = 0
            val svc = LearnFeedService(
                fetcher = {
                    fetcherCalls++
                    throw RuntimeException("must not be called")
                },
                clock = { now },
            )
            svc.attachDiskCache(cache)
            assertTrue(svc.seedFromDisk())
            assertEquals(0, fetcherCalls)
            assertTrue(svc.state.value.articles.isNotEmpty())
            assertEquals(now, svc.lastUpdatedAt)
            // Fresh seed: refresh is a cache hit, still no fetch.
            assertTrue(svc.refresh().isSuccess)
            assertEquals(0, fetcherCalls)
            // Cache contains articles only: no account or
            // address-shaped keys in the file.
            val text = File(dir, "articles.json").readText()
            for (forbidden in listOf(
                "address", "account", "0x", "mnemonic", "seedPhrase",
            )) {
                assertFalse(forbidden, text.contains(forbidden))
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun cacheKeepsBodyForSearchOnlyArticles() {
        // Batch D: bodies were cached only for merged-120
        // articles; a search-found article outside the
        // merge reverted to excerpt after restart. Every
        // cached article now keeps its body whole.
        val dir = Files.createTempDirectory("learn-cache-body").toFile()
        try {
            val now = 1_700_000_100_000L
            val cache = LearnDiskCache(dir, clock = { now })
            val source = LearnSources.coinDesk
            val body = "Complete paragraph text. ".repeat(480) // 12,000
            val articles = (1..3).map { article(source, it, body = body) }
            assertTrue(
                cache.write(
                    bySource = mapOf(source.name to articles),
                    sourceUpdatedAt = mapOf(source.name to now),
                    updatedAt = now,
                )
            )
            val readBack = cache.read()!!.bySource[source.name]!!
            assertEquals(3, readBack.size)
            assertTrue(readBack.all { it.body == body })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun corruptOrOversizeCacheIsMissNotCrash() {
        val dir = Files.createTempDirectory("learn-cache-bad").toFile()
        try {
            val cache = LearnDiskCache(dir)
            val file = File(dir, "articles.json")
            // Corrupt JSON.
            file.writeText("{not json")
            assertNull(cache.read())
            assertFalse("corrupt file deleted", file.exists())
            // Wrong version.
            file.writeText(
                """{"version":99,"updatedAt":null,""" +
                    """"sourceUpdatedAt":{},"bySource":{}}"""
            )
            assertNull(cache.read())
            assertFalse(file.exists())
            // Oversize file.
            file.writeBytes(ByteArray(6_000_001) { 'x'.code.toByte() })
            assertNull(cache.read())
            assertFalse(file.exists())
            // Bound violation: unknown source.
            file.writeText(
                """{"version":1,"updatedAt":null,""" +
                    """"sourceUpdatedAt":{},"bySource":""" +
                    """{"Evil":[]}}"""
            )
            assertNull(cache.read())
            assertFalse(file.exists())
            // Missing file is a plain miss.
            assertNull(cache.read())
        } finally {
            dir.deleteRecursively()
        }
    }
}
