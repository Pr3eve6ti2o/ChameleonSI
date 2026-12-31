package com.chameleonsi.wallet.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** BUGFIX B3: money-screen plain words + grouping pins. */
class MoneyScreensPolicyTest {

    @Test
    fun feesAndApprovalsPlainStatus() {
        assertEquals("Network fees: normal", MoneyScreensPolicy.feesStatus("Typical"))
        assertEquals("Network fees: low", MoneyScreensPolicy.feesStatus("Low"))
        assertEquals("Network fees: high", MoneyScreensPolicy.feesStatus("High"))
        assertNull(MoneyScreensPolicy.feesStatus(null))
        assertEquals(
            "Approval check unfinished — tap to review",
            MoneyScreensPolicy.approvalsStatus("Check incomplete"),
        )
        assertEquals(
            "Approvals: none found",
            MoneyScreensPolicy.approvalsStatus("None in checked pairs"),
        )
        assertEquals(
            "2 unlimited approvals",
            MoneyScreensPolicy.approvalsStatus("2 unlimited detected"),
        )
    }

    @Test
    fun sendCtaNamesMissingStep() {
        // Fix1224 P3 reversal 24 Dec 2026: CTA always Next/Get quote; blocker is a reason line (null = ready).
        assertEquals("Select asset", MoneyScreensPolicy.sendBlockerReason(false, false, false))
        assertEquals("Enter recipient", MoneyScreensPolicy.sendBlockerReason(true, false, false))
        assertEquals("Enter amount", MoneyScreensPolicy.sendBlockerReason(true, true, false))
        assertNull(MoneyScreensPolicy.sendBlockerReason(true, true, true))
        assertFalse(MoneyScreensPolicy.sendCtaEnabled(true, true, false, busy = false))
        assertFalse(MoneyScreensPolicy.sendCtaEnabled(true, true, true, busy = true))
        assertTrue(MoneyScreensPolicy.sendCtaEnabled(true, true, true, busy = false))
    }

    @Test
    fun swapReceiveHintStates() {
        // Makeover round 2: hint retired (CTA reason carries it).
        assertNull(MoneyScreensPolicy.swapReceiveHint(false, false))
        assertNull(MoneyScreensPolicy.swapReceiveHint(false, true))
        assertNull(MoneyScreensPolicy.swapReceiveHint(true, true))
    }

    @Test
    fun receiveGroupsHeldRecentRestNoDuplicates() {
        fun evm(chainId: Long, held: Boolean) = ReceiveAsset.Evm(
            chainId = chainId, contract = null, symbol = "ETH",
            name = "Ethereum", networkName = "Ethereum", held = held,
        )
        val targets = listOf(evm(1, held = true), evm(8453, held = false), evm(137, held = false))
        val groups = MoneyScreensPolicy.receiveGroups(
            targets, recentKeys = listOf("evm-137-native", "evm-1-native"),
        )
        assertEquals(listOf("You hold", "Recent", "All assets"), groups.map { it.first })
        assertEquals(listOf("evm-1-native"), groups[0].second.map { it.key })
        assertEquals(listOf("evm-137-native"), groups[1].second.map { it.key })
        assertEquals(listOf("evm-8453-native"), groups[2].second.map { it.key })
        assertEquals(
            listOf("b", "a"),
            MoneyScreensPolicy.recordRecent(listOf("a", "b"), "b"),
        )
        assertEquals(
            listOf("a", "b"),
            MoneyScreensPolicy.recentKeysFromStored(
                MoneyScreensPolicy.recentKeysToStored(listOf("a", "b")),
            ),
        )
    }

    @Test
    fun tokenChartAndIdentityWords() {
        assertEquals(
            "Few price points — chart is rough",
            MoneyScreensPolicy.chartSparseLine(4),
        )
        assertNull(MoneyScreensPolicy.chartSparseLine(20))
        assertNull(MoneyScreensPolicy.chartSparseLine(1))
        assertEquals("Low \$1.00", MoneyScreensPolicy.lowLabel("\$1.00"))
        assertEquals("High \$2.00", MoneyScreensPolicy.highLabel("\$2.00"))
        assertEquals("ETH", MoneyScreensPolicy.tokenSubtitle("Ethereum", "ETH", "Ethereum"))
        assertEquals(
            "USDC · Base",
            MoneyScreensPolicy.tokenSubtitle("USD Coin", "USDC", "Base"),
        )
        assertNull(
            MoneyScreensPolicy.receiveRowSubtitle("Ethereum", "ETH", "Ethereum"),
        )
        assertEquals(
            "Base",
            MoneyScreensPolicy.receiveRowSubtitle("USD Coin", "USDC", "Base"),
        )
    }
}
