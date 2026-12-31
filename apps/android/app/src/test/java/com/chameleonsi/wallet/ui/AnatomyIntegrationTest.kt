package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.ui.screens.KeypadPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigDecimal

/**
 * Anatomy integration wiring (batches A/B/C leftovers):
 * Data-details detailed wording, settled-total hold,
 * rowColumns in the Home row, uniform NFT name box,
 * Send VH-202/203 reserved lines. Source pins + policy
 * arithmetic; live bounds are the integration gate's job.
 */
class AnatomyIntegrationTest {

    private fun read(rel: String): String {
        val a = File("src/main")
        val b = File("app/src/main")
        val r = if (a.exists()) a else b
        return File(r, "java/com/chameleonsi/wallet/$rel").readText()
    }

    @Test fun dataDetailsUsesDetailedFreshness() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val sheet = portfolio.substringAfter("DataDetailsContent(")
        assertTrue(sheet.contains("detailed = true"))
        // The open Home surface stays quiet (no detailed).
        val hero = portfolio.substringBefore("DataDetailsContent(")
        assertFalse(hero.contains("detailed = true"))
    }

    @Test fun settledTotalHoldWired() {
        val portfolio = read("ui/screens/Portfolio.kt")
        // fix1224 R8 (24 Dec 2026): persisted settled hold,
        // owner-checked; composition-memory hold deleted.
        assertTrue(portfolio.contains("vm.settledTotal"))
        assertTrue(portfolio.contains("SettledTotalStore.accountKey"))
        assertFalse(portfolio.contains("lastSettledTotal"))
        assertFalse(portfolio.contains("lastCompleteTotal"))
        fun edge(
            combined: BigDecimal?,
            jobsDrained: Boolean = true,
            refreshFailed: Boolean = false,
        ) = HomeTotalPolicy.SettleEdge(
            armed = true, jobsDrained = jobsDrained,
            ownerCurrent = true, refreshFailed = refreshFailed,
            evmLanded = true, nonEvmLandedOrWatching = true,
            nonEvmPending = false, combined = combined,
        )
        assertEquals(
            BigDecimal("1909"),
            HomeTotalPolicy.settleRecord(edge(BigDecimal("1909"))),
        )
        assertEquals(
            null,
            HomeTotalPolicy.settleRecord(edge(BigDecimal("0"), jobsDrained = false)),
        )
        assertEquals(
            null,
            HomeTotalPolicy.settleRecord(edge(BigDecimal("0"), refreshFailed = true)),
        )
        // Held settled floor beats a collapsed partial sum.
        assertEquals(
            BigDecimal("1909"),
            HomeTotalPolicy.displayTotal(
                BigDecimal("12"), true, BigDecimal("1909"),
            ),
        )
    }

    @Test fun rowColumnsWiredIntoHomeRow() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val figures = portfolio
            .substringAfter("RowScope.HomeAssetFigures")
            .substringBefore("UnifiedRowContent")
        assertTrue(figures.contains("AdaptiveLayoutPolicy.rowColumns("))
        assertTrue(figures.contains("widthIn(min = rowColumns.identityDp.dp)"))
        // 320dp window: row 288, identity keeps 96 floor.
        val at320 = AdaptiveLayoutPolicy.rowColumns(288, 44, 12)
        assertTrue(at320.identityDp >= 96)
        assertTrue(at320.amountDp <= 168)
        // 411dp window: row 379, amount cap above the 168
        // token, so the token still governs (no movement).
        val at411 = AdaptiveLayoutPolicy.rowColumns(379, 44, 12)
        assertTrue(at411.amountDp >= 168)
    }

    @Test fun nftNameBoxUniformReserveNeverCut() {
        val owned = read("ui/screens/Collectibles.kt")
        val listed = read("ui/screens/NftMarketplace.kt")
        assertFalse(owned.contains("heightIn(min = titleMinHeight)"))
        assertFalse(listed.contains("heightIn(min = titleMinHeight)"))
        // Names keep 3 lines + fitted budget; collection
        // slot reserved when suppressed.
        assertTrue(owned.contains("maxLines = 3"))
        assertTrue(owned.contains("collectionLineHeight"))
    }

    @Test fun sendDiagnosisSlotReserved() {
        val send = read("ui/screens/Send.kt")
        val slot = send.substringAfter("Anatomy integration VH-202")
            .substringBefore("oneEndMatch")
        assertTrue(slot.contains("heightIn("))
        assertTrue(slot.contains("bodyMedium"))
        assertTrue(slot.contains("send-recipient-invalid"))
    }

    @Test fun sendSecondarySlotScalesWithFont() {
        val keypad = read("ui/screens/AmountKeypad.kt")
        assertTrue(keypad.contains("secondaryLineHeight"))
        assertTrue(keypad.contains("SizeTokens.TouchTarget / 2"))
        // Keypad keys stay 48dp in every state (G8/G9).
        assertEquals(48, KeypadPolicy.keyHeightDp(915, 2.0f))
        assertEquals(48, KeypadPolicy.keyHeightDp(411, 1.0f))
    }
}
