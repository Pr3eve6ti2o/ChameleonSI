package com.chameleonsi.wallet

import com.chameleonsi.wallet.approvals.ApprovalsService
import com.chameleonsi.wallet.net.RoutescanPace
import com.chameleonsi.wallet.nonevm.SolService
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** news068: News label, Approvals retry/pace, SPL typed outcome. */
class Remains068Test {

    @Test fun newsLabelNeverLearnVisible() {
        val res = listOf(
            File("src/main/res"), File("app/src/main/res"),
        ).first { it.exists() }
        val strings = File(res, "values/strings.xml").readText()
        assertTrue(strings.contains(
            "<string name=\"discover_news\">News</string>",
        ))
        assertTrue(strings.contains("<string name=\"discover_learn\">Learn</string>"))
        assertTrue(!strings.contains("Showing Learn"))
        assertTrue(strings.contains("Couldn\\'t load articles."))
        val discover = listOf(
            File("src/main/java/com/chameleonsi/wallet/ui/screens/Discover.kt"),
            File("app/src/main/java/com/chameleonsi/wallet/ui/screens/Discover.kt"),
        ).first { it.exists() }.readText()
        assertTrue(discover.contains("ArticleSection.NEWS"))
        assertTrue(discover.contains("ArticleSection.LEARN"))
    }

    @Test fun retryAfterParsedAndCapped() {
        val svc = ApprovalsService()
        assertEquals(5_000L, svc.parseRetryAfterMs("5"))
        assertEquals(60_000L, svc.parseRetryAfterMs("9999"))
        assertNull(svc.parseRetryAfterMs(null))
        assertNull(svc.parseRetryAfterMs("soon"))
        assertNull(svc.parseRetryAfterMs("-3"))
        // Base backoff when no hint.
        assertEquals(
            1_500L,
            svc.retryDelayMs(IllegalStateException("x"), 0),
        )
        assertEquals(
            4_000L,
            svc.retryDelayMs(IllegalStateException("x"), 1),
        )
    }

    @Test fun sharedRoutescanPaceInterval() {
        assertEquals(2_100L, RoutescanPace.MIN_INTERVAL_MS)
        val root = listOf(
            File("src/main/java/com/chameleonsi/wallet"),
            File("app/src/main/java/com/chameleonsi/wallet"),
        ).first { it.exists() }
        // Every Routescan consumer paces through the shared
        // budget — no unpaced burst leg returns.
        for (rel in listOf(
            "approvals/ApprovalsService.kt",
            "history/HistoryService.kt",
            "nft/NftService.kt",
        )) {
            assertTrue(
                rel,
                File(root, rel).readText()
                    .contains("RoutescanPace.pace("),
            )
        }
    }

    @Test fun signatureOutcomeTyped() {
        val svc = SolService()
        fun parse(json: String) = svc.parseSignatureStatus(
            Json.parseToJsonElement(json),
        )
        assertEquals(
            SolService.SignatureOutcome.NotFound,
            parse("null"),
        )
        assertEquals(
            SolService.SignatureOutcome.Confirmed,
            parse("""{"err":null,"confirmationStatus":"confirmed"}"""),
        )
        assertEquals(
            SolService.SignatureOutcome.Confirmed,
            parse("""{"err":null,"confirmationStatus":"finalized"}"""),
        )
        assertEquals(
            SolService.SignatureOutcome.Processed,
            parse("""{"err":null,"confirmationStatus":"processed"}"""),
        )
        val failed = parse(
            """{"err":{"InstructionError":[0,"Custom"]},""" +
                """"confirmationStatus":"confirmed"}""",
        )
        assertTrue(
            failed is SolService.SignatureOutcome.FailedOnChain,
        )
    }

    @Test fun tokenCardRemovedDetailsAlways() {
        val root = listOf(
            File("src/main/java/com/chameleonsi/wallet"),
            File("app/src/main/java/com/chameleonsi/wallet"),
        ).first { it.exists() }
        val nonEvm = File(root, "ui/screens/NonEvm.kt").readText()
        // Price+chart flat on native AND SPL (CELO anatomy).
        assertEquals(
            2,
            nonEvm.split("no card — flat CELO anatomy").size - 1,
        )
        // Details sections unconditional + Retry.
        assertTrue(nonEvm.contains("native-market-details"))
        assertTrue(nonEvm.contains("native-details-retry"))
        assertTrue(nonEvm.contains("portfolio_supply_holders"))
        assertTrue(nonEvm.contains("explorerFor(item.kind)"))
        assertEquals(
            "https://allo.info",
            com.chameleonsi.wallet.history.NonEvmActivity
                .explorerFor("ALGO"),
        )
        // Transient details failure never 1h-cached.
        val market = File(root, "market/MarketService.kt").readText()
        assertTrue(market.contains("KeylessPriority.HIGH"))
        assertTrue(market.contains("parsed != null || notFound"))
    }

    @Test fun splUnconfirmedNeverRestNotSent() {
        val root = listOf(
            File("src/main/java/com/chameleonsi/wallet"),
            File("app/src/main/java/com/chameleonsi/wallet"),
        ).first { it.exists() }
        val vm = File(root, "ui/WalletViewModel.kt").readText()
        assertTrue(vm.contains("Part may still go"))
        assertTrue(vm.contains("awaitSignatureOutcome"))
        assertTrue(vm.contains("splSendMutex"))
        assertTrue(vm.contains("Not enough SOL for fees"))
    }
}
