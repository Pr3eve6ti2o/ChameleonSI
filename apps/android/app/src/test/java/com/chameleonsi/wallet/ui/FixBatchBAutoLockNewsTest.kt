package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.discover.LearnDiskCache
import com.chameleonsi.wallet.discover.LearnFeedService
import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.discover.LiveArticle
import com.chameleonsi.wallet.ui.screens.learnPoolUnsettled
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch B regressions (0.10.44 acceptance):
 * 1. Auto-lock picker showed only "5 minutes" (popup
 *    clipped low in the scrolling Security screen) and
 *    re-picking 1 minute failed.
 * 2. News search cold had headlines=0: the disk seed was
 *    consumed by a cancelled caller and one invalid cached
 *    article deleted the whole cache; the Source pill's
 *    visible node measured 17.9dp.
 * Behaviour where the logic is pure/service-level; source
 * pins where the fix is Compose wiring only a device can
 * render.
 */
class FixBatchBAutoLockNewsTest {

    private fun src(relative: String): String {
        val f = listOf(
            File("app/src/main/java/com/chameleonsi/wallet/$relative"),
            File("src/main/java/com/chameleonsi/wallet/$relative"),
        ).first { it.exists() }
        return f.readText()
    }

    private fun article(
        source: LearnSources.Source,
        index: Int,
        publishedAtMillis: Long,
        title: String = "${source.name} headline $index",
    ): LiveArticle {
        val host = java.net.URI(source.feedUrl).host
        val url = "https://$host/story-$index"
        return LiveArticle(
            id = url,
            title = title,
            summary = "Summary $index.",
            source = source.name,
            host = host,
            url = url,
            imageUrl = null,
            publishedAtMillis = publishedAtMillis,
            category = source.category,
        )
    }

    // ---- 1. Auto-lock options: all present, all honoured ----



    @Test
    fun noLockingSoonPopupAnywhereInLockPath() {
        for (relative in listOf(
            "ui/screens/Settings.kt",
            "ui/WalletViewModel.kt",
        )) {
            val text = src(relative).lowercase()
            assertFalse(relative, text.contains("locking soon"))
            assertFalse(relative, text.contains("stay unlocked"))
            assertFalse(relative, text.contains("onwarning"))
        }
    }

    // ---- 2. News cold: seed survives, search works cold ----

    @Test
    fun coldPoolIsUnsettledUntilSettledFailure() {
        // Seed/first round still to land: skeleton, not a
        // failure or search no-match verdict.
        assertTrue(learnPoolUnsettled(refreshing = false, refreshFailed = false))
        assertTrue(learnPoolUnsettled(refreshing = true, refreshFailed = false))
        assertTrue(learnPoolUnsettled(refreshing = true, refreshFailed = true))
        // Settled total failure ends loading honestly.
        assertFalse(learnPoolUnsettled(refreshing = false, refreshFailed = true))
    }

    @Test
    fun cancelledSeedCallerDoesNotConsumeColdSeed() = runBlocking {
        val dir = Files.createTempDirectory("learn-cache-batchb").toFile()
        try {
            val now = 1_700_000_100_000L
            val cache = LearnDiskCache(dir, clock = { now })
            val bySource = LearnSources.all.associate { source ->
                source.name to listOf(
                    article(
                        source, 1, now - 60_000L,
                        title = "${source.name} zebra headline",
                    ),
                )
            }
            assertTrue(
                cache.write(
                    bySource = bySource,
                    sourceUpdatedAt = LearnSources.all.associate {
                        it.name to now
                    },
                    updatedAt = now,
                ),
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
            // The Browser-block caller starts the seed and is
            // disposed (tapping News) before it settles. The
            // service-owned job must still publish, and the
            // News screen's own call must find the pool.
            val first = launch(Dispatchers.Default) { svc.seedFromDisk() }
            first.cancel()
            first.join()
            svc.seedFromDisk()
            assertEquals(0, fetcherCalls)
            assertTrue(svc.state.value.articles.isNotEmpty())
            assertTrue(svc.state.value.searchable.isNotEmpty())
            // Cold search over the seeded pool, no network.
            val hits = svc.search(svc.state.value.searchable, "zebra")
            assertTrue(hits.isNotEmpty())
            assertTrue(hits.all { it.title.contains("zebra") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun concurrentSeedCallersShareOnePublish() = runBlocking {
        val dir = Files.createTempDirectory("learn-cache-batchb2").toFile()
        try {
            val now = 1_700_000_100_000L
            val cache = LearnDiskCache(dir, clock = { now })
            val source = LearnSources.coinDesk
            val articles = listOf(article(source, 1, now - 60_000L))
            assertTrue(
                cache.write(
                    bySource = mapOf(source.name to articles),
                    sourceUpdatedAt = mapOf(source.name to now),
                    updatedAt = now,
                ),
            )
            val svc = LearnFeedService(
                fetcher = { throw RuntimeException("offline") },
                clock = { now },
            )
            svc.attachDiskCache(cache)
            val a = async(Dispatchers.Default) { svc.seedFromDisk() }
            val b = async(Dispatchers.Default) { svc.seedFromDisk() }
            a.await()
            b.await()
            assertEquals(1, svc.state.value.articles.size)
            assertEquals(1, svc.state.value.searchable.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun oneInvalidCachedArticleDoesNotDeleteWholeSeed() {
        val dir = Files.createTempDirectory("learn-cache-batchb3").toFile()
        try {
            val now = 1_700_000_100_000L
            val cache = LearnDiskCache(dir, clock = { now })
            val source = LearnSources.coinDesk
            val good = article(source, 1, now - 60_000L)
            // One future-dated headline: the old
            // all-or-nothing validation deleted the cache.
            val future = article(source, 2, now + 3_600_000L)
            assertTrue(
                cache.write(
                    bySource = mapOf(source.name to listOf(good, future)),
                    // An out-of-range stamp drops only itself.
                    sourceUpdatedAt = mapOf(source.name to now + 3_600_000L),
                    updatedAt = now + 3_600_000L,
                ),
            )
            val readBack = cache.read()
            assertNotNull(readBack)
            assertEquals(
                listOf(good.id),
                readBack!!.bySource[source.name]?.map { it.id },
            )
            assertTrue(readBack.sourceUpdatedAt.isEmpty())
            assertEquals(null, readBack.updatedAt)
            assertTrue(File(dir, "articles.json").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sourcePillVisualIsFullTouchTargetAndMergedOuter() {
        val learn = src("ui/screens/LearnLiveUi.kt")
        val start = learn.indexOf("private fun SourcePill")
        assertTrue(start >= 0)
        val pill = learn.substring(
            start,
            learn.indexOf("private fun LiveArticleCard", start),
        )
        // Visual pill itself is 48dp (no 42dp visual, no
        // dp literal), light tonal pair kept, tag kept.
        assertFalse(pill.contains("42.dp"))
        assertTrue(
            Regex("heightIn\\(min = SizeTokens\\.TouchTarget\\)")
                .findAll(pill).count() >= 2,
        )
        assertTrue(pill.contains("widthIn(min = SizeTokens.TouchTarget)"))
        assertTrue(pill.contains("primaryContainer"))
        assertTrue(pill.contains("onPrimaryContainer"))
        assertTrue(pill.contains("read-source"))
        assertTrue(pill.contains("R.string.learn_read_at_source"))
        // Merged semantics wrap the clickable, so reported
        // bounds are the pill's, not the 17.9dp text node's.
        assertTrue(
            pill.indexOf("semantics(mergeDescendants = true)") in
                0 until pill.indexOf(".clickable("),
        )
    }

    @Test
    fun newsReaderHasNoCounterOrSwipeHintText() {
        val learn = src("ui/screens/LearnLiveUi.kt")
        for (gone in listOf(
            "news_page_count", "news_swipe_hint",
            "news-reels-count", "news-reels-hint",
        )) {
            assertFalse(gone, learn.contains(gone))
        }
        // Cold search starts the load itself and the cold
        // first frame is loading, not failure/no-match.
        assertTrue(learn.contains("state.ensureLoadedAction()"))
        assertTrue(learn.contains("var loading by mutableStateOf(true)"))
        assertTrue(learn.contains("learnPoolUnsettled("))
    }
}
