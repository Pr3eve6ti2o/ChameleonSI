package com.chameleonsi.wallet.discover

import java.io.File
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fix1224 P4a: progressive publish fake-fetcher proofs.
 * The hung-source leg is the speed proof — emulator
 * network timing proves nothing (readJ §3.7).
 */
class LearnProgressiveTest {

    private fun feedFor(source: LearnSources.Source): String {
        val host = java.net.URI(source.feedUrl).host
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0"><channel><title>${source.name}</title>
            <item><title>${source.name} headline today</title>
            <link>https://$host/story-1</link>
            <description>Summary from ${source.name}.</description>
            <pubDate>Tue, 15 Dec 2026 10:00:00 GMT</pubDate></item>
            </channel></rss>
        """.trimIndent()
    }

    private fun sourceOf(url: String): LearnSources.Source =
        LearnSources.all.first { it.feedUrl == url }

    @Test fun hungSourceOthersPublishBeforeRoundEnds() = runBlocking {
        val svc = LearnFeedService(
            fetcher = { url ->
                if (url.contains("cointelegraph")) {
                    delay(30_000)
                    throw RuntimeException("never")
                }
                feedFor(sourceOf(url))
            },
            softDeadlineMillis = 2_000,
        )
        val started = System.nanoTime()
        val round = async { svc.refresh() }
        // First success paints while the hung source is
        // still outstanding — well under the deadline.
        withTimeout(1_000) {
            while (svc.state.value.articles.isEmpty()) delay(5)
        }
        val paintMillis = (System.nanoTime() - started) / 1_000_000
        assertTrue("paint=${paintMillis}ms", paintMillis < 1_000)
        assertTrue(svc.state.value.refreshing)
        val result = withTimeout(5_000) { round.await() }
        assertTrue(result.isSuccess)
        // bic086: past-deadline is not failed — the hung
        // source may still land and publish late; it is
        // only recorded as timed out at round end.
        assertEquals(
            emptySet<String>(), svc.state.value.failedSources,
        )
        assertEquals(
            setOf("Cointelegraph"), svc.lastTimedOutSources,
        )
        assertTrue(svc.state.value.articles.isNotEmpty())
    }

    @Test fun softDeadlineExcludesAndCountsError() = runBlocking {
        val svc = LearnFeedService(
            fetcher = { url ->
                if (url.contains("theblock")) {
                    delay(30_000)
                    throw RuntimeException("never")
                }
                feedFor(sourceOf(url))
            },
            softDeadlineMillis = 300,
        )
        val started = System.nanoTime()
        val result = withTimeout(5_000) { svc.refresh() }
        val elapsed = (System.nanoTime() - started) / 1_000_000
        assertTrue(result.isSuccess)
        // Round ends at the deadline, not the 30s hang.
        assertTrue("elapsed=${elapsed}ms", elapsed < 3_000)
        // bic086: no error is counted at the deadline —
        // the source is timed out, not failed, and may
        // still publish late (News086Test).
        assertEquals(null, svc.lastError)
        assertEquals(emptySet<String>(), svc.state.value.failedSources)
        assertEquals(setOf("The Block"), svc.lastTimedOutSources)
        assertTrue(
            svc.cachedArticles.none { it.source == "The Block" }
        )
    }

    @Test fun partialRoundStaysStaleStampHeldRefetchOnlyFailed() =
        runBlocking {
            var now = 1_000_000L
            var blockDown = false
            val calls = mutableListOf<String>()
            val svc = LearnFeedService(
                fetcher = { url ->
                    calls += url
                    if (blockDown && url.contains("theblock")) {
                        throw RuntimeException("down")
                    }
                    feedFor(sourceOf(url))
                },
                clock = { now },
            )
            assertTrue(svc.refresh().isSuccess)
            assertFalse(svc.isStale)
            val stampAfterFull = svc.lastUpdatedAt
            assertEquals(now, stampAfterFull)

            // Past TTL, one source fails: partial round
            // stays stale and the display stamp does not
            // advance on the ten successes alone (F-N1).
            now += LearnFeedService.TTL_MILLIS + 60_000
            blockDown = true
            calls.clear()
            assertTrue(svc.refresh().isSuccess)
            assertTrue(svc.isStale)
            assertEquals(stampAfterFull, svc.lastUpdatedAt)
            assertEquals(
                setOf("The Block"), svc.state.value.failedSources,
            )

            // Next refresh refetches only the failed source;
            // once it lands the round is fresh and the stamp
            // advances to the oldest contributing success.
            blockDown = false
            calls.clear()
            val recoveredAt = now + 5_000
            now = recoveredAt
            assertTrue(svc.refresh().isSuccess)
            assertEquals(1, calls.size)
            assertTrue(calls.single().contains("theblock"))
            assertFalse(svc.isStale)
            assertTrue(
                (svc.lastUpdatedAt ?: 0L) > (stampAfterFull ?: 0L)
            )
        }

    @Test fun forceDuringHungRoundCancelsGeneration() = runBlocking {
        var hang = true
        val svc = LearnFeedService(
            fetcher = { url ->
                if (hang) {
                    delay(30_000)
                    throw RuntimeException("never")
                }
                feedFor(sourceOf(url))
            },
            softDeadlineMillis = 30_000,
        )
        val first = async { runCatching { svc.refresh() } }
        delay(100)
        hang = false
        // F-N3: forced refresh must not queue behind the
        // hung round or return its result.
        val forced = withTimeout(5_000) { svc.refresh(force = true) }
        assertTrue(forced.isSuccess)
        assertTrue(forced.getOrThrow().isNotEmpty())
        assertTrue(svc.state.value.failedSources.isEmpty())
        first.cancel()
    }

    @Test fun pillAndAbsenceSourcePins() {
        val main = listOf(File("src/main"), File("app/src/main"))
            .first { it.exists() }
        val learn = File(
            main,
            "java/com/chameleonsi/wallet/ui/screens/LearnLiveUi.kt",
        ).readText()
        // Count/hint/key-points/opens-inside gone everywhere
        // in the reader; policy file deleted.
        for (gone in listOf(
            "news_page_count", "news_swipe_hint",
            "news_key_points", "learn_opens_inside",
            "news-reels-count", "news-reels-hint",
            "NewsReelsPolicy", "HousePrimaryButton",
        )) {
            assertFalse(gone, learn.contains(gone))
        }
        assertFalse(
            File(
                main,
                "java/com/chameleonsi/wallet/ui/NewsReelsPolicy.kt",
            ).exists()
        )
        // Pill: label string, tonal pair, 48dp visual +
        // hit area (Batch B: was 42dp visual, visible node
        // measured 17.9dp), kept testTag, TalkBack reuse.
        assertTrue(learn.contains("R.string.learn_source_pill"))
        assertTrue(learn.contains("primaryContainer"))
        assertTrue(learn.contains("onPrimaryContainer"))
        assertTrue(learn.contains("heightIn(min = SizeTokens.TouchTarget)"))
        assertTrue(learn.contains("widthIn(min = SizeTokens.TouchTarget)"))
        assertTrue(learn.contains("read-source"))
        assertTrue(learn.contains("R.string.learn_read_at_source"))
        assertFalse(learn.contains("42.dp"))
        // R7 pitch + hero prefetch/no-crossfade + body.
        assertTrue(
            learn.contains(
                "verticalArrangement = Arrangement.spacedBy(Spacing.md)"
            )
        )
        assertEquals(
            2, // regression065 bundled row removed
            Regex("""\.padding\(vertical = Spacing\.md\)""")
                .findAll(learn).count(),
        )
        // Pager hero + prefetch: no crossfade (list thumbs
        // keep theirs, readJ §3.4 minor).
        assertEquals(
            2, Regex("""crossfade\(false\)""").findAll(learn).count(),
        )
        assertTrue(learn.contains("article.body"))
        // Contrast fixture values (Theme.kt pairs) >= 4.5:1
        // in Light/Dark/Night for the pill token pair.
        fun luminance(hex: Int): Double {
            fun channel(v: Int): Double {
                val c = v / 255.0
                return if (c <= 0.03928) c / 12.92
                else Math.pow((c + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * channel((hex shr 16) and 0xFF) +
                0.7152 * channel((hex shr 8) and 0xFF) +
                0.0722 * channel(hex and 0xFF)
        }
        fun contrast(a: Int, b: Int): Double {
            val (hi, lo) = listOf(luminance(a), luminance(b))
                .sortedDescending()
            return (hi + 0.05) / (lo + 0.05)
        }
        // Light #E9E9E9/#111111, Dark #2A2A2A/#FFFFFF,
        // Night #1A1A1A/#FFFFFF (Theme.kt:48-49/87-88/131-132).
        assertTrue(contrast(0xE9E9E9, 0x111111) >= 4.5)
        assertTrue(contrast(0x2A2A2A, 0xFFFFFF) >= 4.5)
        assertTrue(contrast(0x1A1A1A, 0xFFFFFF) >= 4.5)
    }
}
