package com.chameleonsi.wallet

import com.chameleonsi.wallet.approvals.ApprovalsScan
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** remains066 item 3: approvals incomplete root causes. */
class Remains066ApprovalsTest {
    private fun source(rel: String): String =
        listOf(
            File("src/main/java/com/chameleonsi/wallet/$rel"),
            File("app/src/main/java/com/chameleonsi/wallet/$rel"),
        ).first { it.exists() }.readText()

    @Test fun windowBoundAloneIsReadCompleteNotAbsolute() {
        val scan = ApprovalsScan(emptyList(), emptyList(), windowTruncated = true)
        assertTrue(scan.readComplete)
        assertFalse(scan.complete)
    }
    @Test fun failedLegsAreNotReadComplete() {
        assertFalse(ApprovalsScan(emptyList(), listOf("USDC")).readComplete)
        assertFalse(
            ApprovalsScan(emptyList(), emptyList(), discoveryFailed = true).readComplete,
        )
        assertTrue(ApprovalsScan(emptyList(), emptyList()).complete)
    }
    @Test fun scanUsesChainWideSupersetQuery() {
        val src = source("approvals/ApprovalsService.kt")
        val scan = src.substringAfter("suspend fun scan(chain: Chain")
        // Superset query precedes the per-token fallback.
        assertTrue(
            scan.indexOf("rpc, null, APPROVAL_TOPIC, owner,") in
                0 until scan.indexOf(
                    "preFetchedTokenCandidates = chainWide.candidates",
                ),
        )
        assertTrue("preFetchedTokenCandidates = chainWide.candidates" in scan)
    }
    @Test fun homeUsesReadComplete() {
        val src = source("ui/WalletViewModel.kt")
        assertTrue("if (!scan.readComplete) complete = false" in src)
    }
}
