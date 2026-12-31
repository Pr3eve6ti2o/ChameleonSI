package com.chameleonsi.wallet

import com.chameleonsi.wallet.approvals.ApprovalsWatermark
import com.chameleonsi.wallet.data.SplJournalPolicy
import com.chameleonsi.wallet.discover.LearnFeedService
import com.chameleonsi.wallet.discover.LiveArticle
import com.chameleonsi.wallet.discover.RssParser
import com.chameleonsi.wallet.market.ChartPoint
import com.chameleonsi.wallet.market.MarketService
import com.chameleonsi.wallet.net.RoutescanGate
import com.chameleonsi.wallet.ui.NativeHeroPolicy
import java.io.File
import java.math.BigDecimal
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Remains070Test {
    private fun src(path: String) =
        File("src/main/java/com/chameleonsi/wallet/$path").readText()

    @Test fun watermarkRoundTripAndCorrupt() {
        val wm = ApprovalsWatermark(
            100, 90, 10, 1234, true,
            setOf(
                "A:0x1111111111111111111111111111111111111111:" +
                    "0x2222222222222222222222222222222222222222",
            ),
        )
        assertEquals(wm, ApprovalsWatermark.decode(wm.encode()))
        assertNull(ApprovalsWatermark.decode("v1|junk"))
        assertNull(ApprovalsWatermark.decode(null))
        assertNull(
            ApprovalsWatermark.decode(
                "v1|5|5|9|1|0|",
            ),
        )
    }

    @Test fun gateSpacingPriorityCircuit() = runBlocking {
        var now = 0L
        val sleeps = mutableListOf<Long>()
        val gate = RoutescanGate(
            nowMs = { now },
            sleep = { ms -> sleeps += ms; now += ms; delay(1) },
        )
        gate.pace()
        gate.pace()
        assertEquals(2100L, now)
        // Circuit: 3x429 opens; background refused fast.
        repeat(3) { gate.noteRateLimited(null) }
        assertTrue(gate.stateForTest().third > now)
        val refused = runCatching {
            gate.pace(RoutescanGate.Priority.BACKGROUND)
        }.exceptionOrNull()
        assertTrue(refused is com.chameleonsi.wallet.net.RoutescanCircuitOpen)
        now += 61_000
        gate.pace(RoutescanGate.Priority.FOREGROUND) // probe
        gate.noteSuccess()
        assertEquals(0L, gate.stateForTest().third)
    }

    @Test fun splResumeTruthTable() {
        val a = SplJournalPolicy.ResumeAction::class
        assertEquals(
            SplJournalPolicy.ResumeAction.MARK_CONFIRMED,
            SplJournalPolicy.resumeAction("BROADCAST", "Confirmed", 10, 5),
        )
        assertEquals(
            SplJournalPolicy.ResumeAction.WAIT_UNCONFIRMED,
            SplJournalPolicy.resumeAction("BROADCAST", "Processed", 99, 5),
        )
        assertEquals(
            SplJournalPolicy.ResumeAction.RESIGN_EXPIRED,
            SplJournalPolicy.resumeAction("BROADCAST", "NotFound", 6, 5),
        )
        assertEquals(
            SplJournalPolicy.ResumeAction.REBROADCAST_SAME,
            SplJournalPolicy.resumeAction("BROADCAST", "NotFound", 5, 5),
        )
        assertEquals(
            SplJournalPolicy.ResumeAction.SIGN_NEW,
            SplJournalPolicy.resumeAction("PLANNED", null, 0, 0),
        )
        assertTrue(a.isInstance(SplJournalPolicy.ResumeAction.MARK_FAILED))
        val vm = src("ui/WalletViewModel.kt")
        assertTrue(vm.indexOf("persist the whole") <
            vm.indexOf("sendTransaction(txBase64)"))
        assertTrue(vm.contains("signJournalChunk"))
        assertTrue(!src("data/SplSendJournal.kt").contains("signedTx"))
    }

    @Test fun nearNamedUnavailable() {
        val history = src("ui/screens/NonEvmHistory.kt")
        assertTrue(history.contains("nonevm-history-unavailable"))
        assertTrue(history.contains("history_unavailable"))
        val activity = src("ui/screens/Activity.kt")
        assertTrue(activity.contains("HistoryUnavailable"))
        assertTrue(activity.contains("unavailableSection(chain)"))
    }

    @Test fun nativeMarketFieldsAndHero() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"market_data":{"market_cap":{"usd":100},
            "total_volume":{"usd":55},"high_24h":{"usd":12},
            "low_24h":{"usd":9},
            "price_change_percentage_24h":-1.5,
            "price_change_percentage_7d":3.2,
            "price_change_percentage_30d":-8,
            "current_price":{"usd":10}}}""",
        )
        val d = MarketService.parseTokenDetails(json)
        assertEquals(BigDecimal("55"), d.volumeH24Usd)
        assertEquals(BigDecimal("-1.5"), d.change24hPct)
        assertEquals(BigDecimal("3.2"), d.change7dPct)
        assertEquals(
            BigDecimal("10"),
            NativeHeroPolicy.price(
                null, d.currentPriceUsd, BigDecimal("8"),
                listOf(ChartPoint(1, BigDecimal("7"))), emptyList(),
            ),
        )
        assertEquals(
            BigDecimal("7"),
            NativeHeroPolicy.price(
                null, null, null,
                listOf(ChartPoint(1, BigDecimal("7"))), emptyList(),
            ),
        )
        assertTrue(src("ui/screens/Portfolio.kt")
            .contains("TokenDetailsMarketSection"))
        assertTrue(src("ui/screens/NonEvm.kt")
            .contains("native-price-no-data"))
    }

    @Test fun newsDedupeChipsImagesSource() {
        fun art(source: String, title: String, url: String, at: Long) =
            LiveArticle(url, title, "", source, "example.com", url,
                null, at, "News")
        val now = 10_000_000_000L
        val merged = LearnFeedService.mergeArticles(
            listOf(
                art("A", "Bitcoin rallies", "https://a/1", now),
                art("B", "Bitcoin rallies!", "https://b/1", now - 1000),
                art("A", "Bitcoin weekly update", "https://a/2", now),
                art("A", "Bitcoin weekly update", "https://a/3",
                    now - 8L * 24 * 3600 * 1000),
            ), now,
        )
        assertEquals(1, merged.count { it.title.startsWith("Bitcoin rallies") })
        assertEquals(2, merged.count { it.title == "Bitcoin weekly update" })
        assertEquals(
            "Security",
            RssParser.classifyTopic(
                "Exchange hacked in phishing attack", "", "Markets",
            ),
        )
        assertEquals(
            "Markets",
            RssParser.classifyTopic("Quiet day ahead", "", "Markets"),
        )
        val feed = src("discover/LearnFeed.kt")
        assertTrue(feed.contains("s3-images.ctmedia.io"))
        val ui = src("ui/screens/LearnLiveUi.kt")
        assertTrue(ui.contains("source-blocked"))
        assertTrue(ui.contains("tagPrefix"))
        assertTrue(ui.contains("remember(section)"))
    }
}
