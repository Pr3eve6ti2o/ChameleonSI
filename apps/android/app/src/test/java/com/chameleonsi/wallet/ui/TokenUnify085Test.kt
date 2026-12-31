package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * token085: ChameleonSI phone findings 28 Dec 2026 — OSMO
 * Market/Retry/Supply/About wrap pills, MNT stacked zero
 * position, CELO history-unavailable spectacles. Every
 * token host renders the CELO section anatomy.
 */
class TokenUnify085Test {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    @Test
    fun noDataSectionIsLabelPlusCardNotPill() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val start = portfolio.indexOf("fun TokenNoDataSection(")
        val body = portfolio.substring(start, start + 1800)
        assertTrue(body.contains("HouseSectionLabel(label)"))
        assertTrue(body.contains("HouseGroupCard"))
        assertTrue(body.contains("Modifier.fillMaxWidth()"))
        // The wrap-content pill species is gone.
        assertFalse(body.contains("testTag + \"-button\""))
        assertFalse(body.contains("var shown by remember"))
    }

    @Test
    fun unifiedZeroPositionCompactRow() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("group.totalAmount.signum() == 0"))
        assertTrue(portfolio.contains("zeroAmountText = if ("))
    }

    @Test
    fun historyStatesUseActivityArtEveryHost() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val history = read("ui/screens/NonEvmHistory.kt")
        // EVM unavailable + empty both document/clock.
        assertTrue(
            portfolio.split("art = { EmptyStateArt(EmptyScene.ACTIVITY) }")
                .size >= 3,
        )
        // Non-EVM: unavailable/loading/failed/empty + NEAR.
        assertTrue(
            history.split("EmptyScene.ACTIVITY").size >= 6,
        )
        // Non-EVM Activity is the expander species.
        assertTrue(history.contains("HouseDetailsExpander("))
        assertFalse(
            history.contains(
                "HouseSectionLabel(stringResource(R.string.common_activity)",
            ),
        )
    }

    @Test
    fun retryInsideSectionCardNotLoosePill() {
        val nonEvm = read("ui/screens/NonEvm.kt")
        assertTrue(nonEvm.contains("retryTestTag = \"native-details-retry\""))
        assertTrue(nonEvm.contains("retryTestTag = \"spl-details-retry\""))
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("retryTestTag = \"token-stats-retry\""))
    }

    @Test
    fun allHostsStructuralSpecies() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val nonEvm = read("ui/screens/NonEvm.kt")
        // Security rows in group card like Market/Supply.
        val security = portfolio.substringAfter("fun TokenSecuritySection(")
            .substringBefore("fun TokenSecuritySignalRow")
        assertTrue(security.contains("HouseGroupCard"))
        // Native Market loading is the stats skeleton.
        assertTrue(nonEvm.contains("SkeletonStatsGrid()"))
        assertFalse(nonEvm.contains("positions_loading"))
        // Unified hero absent-price state, never vanished.
        assertTrue(portfolio.contains("unified-price-no-data"))
    }
}
