package com.chameleonsi.wallet.ui

/**
 * Fixture protocol (F5, DL-210): REAL-APP class. It assumes
 * the starting state its first wait/assert names (vault-less
 * Welcome for import/create drives, an existing vault for
 * unlock/watch drives). Run it after `pm clear` unless the
 * class KDoc records a paired-class protocol; running it
 * after a class that leaves a different vault state fails
 * at the first wait, by design — that failure is fixture
 * mismatch, not necessarily a product regression.
 */

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.chameleonsi.wallet.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * DU-5 (real app): unified Receive as shipped — entered from
 * Home's Deposit action (bottom nav is Home/Send/Swap/
 * Browser/More; there is no Receive nav item — skill-test
 * fix, 15 Dec 2026), it opens QR-first on the default asset
 * (Ethereum native for an empty wallet) with the in-place
 * asset selector row instead of the old list-first frame,
 * the one ungrouped address inside the card (fix1224
 * items 9/13: warning strip, Set amount, Which address and
 * Copy payment link removed), and the BTC variant reached
 * through the
 * same selector in the same frame. Light + dark captures
 * from the app's own flows (dark via More → Settings →
 * Appearance, restored to System at the end).
 */
@OptIn(ExperimentalTestApi::class)
class DU5ReceiveTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val mnemonic = List(23) { "abandon" }.joinToString(" ") + " art"
    private val address = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"

    private fun save(name: String) = saveRootCapture(rule, name)

    private fun importWallet() {
        rule.waitUntilExactlyOneExists(hasText("Create new wallet"), 30_000)
        rule.onNodeWithText("Import recovery phrase").performClick()
        rule.waitUntilExactlyOneExists(hasSetTextAction(), 10_000)
        rule.onAllNodes(hasSetTextAction())[0].performTextInput(mnemonic)
        rule.onNodeWithText("Continue").performClick()
        rule.waitUntilExactlyOneExists(hasText("Create wallet"), 10_000)
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("test-password-1")
        fields[1].performTextInput("test-password-1")
        rule.onNodeWithText("Create wallet").performClick()
        // PR-1 adaptation (recorded in
        // branches/PR-1-onboarding-completion.md): vault
        // creation now ends on the ready step — Skip
        // dismisses it into the app this drive expects.
        rule.waitUntilExactlyOneExists(hasTestTag("ready-skip"), 10_000)
        rule.onNodeWithTag("ready-skip").performClick()
        // Shipped home sentinel (the old "Total · USD"
        // caption is retired; see DU1HomeTest).
        rule.waitUntilExactlyOneExists(hasTestTag("hero-total"), 20_000)
        rule.waitUntilExactlyOneExists(hasTestTag("home-action-receive"), 10_000)
    }

    /** Home Deposit → unified Receive, QR-first on ETH. */
    private fun openEthReceive() {
        rule.onNodeWithTag("home-action-receive").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("receive-asset-selector-row"), 15_000)
        // Default asset is Ethereum native (not whichever
        // family happened to load first).
        rule.waitUntilAtLeastOneExists(hasText("ETH · Ethereum", substring = true), 15_000)
        // fix1224: no warning strip; the ungrouped address
        // lands with the QR payload.
        rule.waitUntilExactlyOneExists(hasTestTag("address-block"), 15_000)
        assertTrue(
            rule.onAllNodes(hasTestTag("receive-network-warning"))
                .fetchSemanticsNodes().isEmpty(),
        )
    }

    /** More → Settings → Appearance; pick [modeTag], prove it selected. */
    private fun pickAppearance(modeTag: String) {
        rule.onNodeWithTag("nav-more").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("more-settings"), 10_000)
        rule.onNodeWithTag("more-settings").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("settings-hub-appearance"), 10_000)
        rule.onNodeWithTag("settings-hub-appearance").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag(modeTag), 10_000)
        rule.onNodeWithTag(modeTag).performScrollTo().performClick()
        rule.onNodeWithTag(modeTag).assertIsSelected()
    }

    @Test
    fun receiveFrameLightDarkAndBtc() {
        importWallet()
        openEthReceive()
        save("du5-receive-light.png")

        // The card's contents: selector (the shipped
        // replacement for the network chip on the unified
        // path), one ungrouped address, Copy/Share only.
        rule.onNodeWithTag("receive-asset-selector-row").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(address, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("receive-copy").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("receive-share").performScrollTo().assertIsDisplayed()
        // fix1224 item 9: the same-address warning is gone.
        assertEquals(
            0,
            rule.onAllNodesWithText(
                "same address on every supported EVM network",
                substring = true,
            ).fetchSemanticsNodes().size,
        )
        assertTrue(
            rule.onAllNodesWithText(
                "Same address on every EVM chain — the network above is encoded in the QR.",
            ).fetchSemanticsNodes().isEmpty(),
        )
        assertTrue(
            rule.onAllNodesWithText(
                "The token and amount are encoded in the QR — any wallet that understands payment requests pre-fills them.",
            ).fetchSemanticsNodes().isEmpty(),
        )

        // BTC through the same in-place selector: expand it,
        // scroll the BTC row into view inside the selector
        // list, tap it — the same frame, no warning strip.
        rule.onNodeWithTag("receive-asset-selector-row").performScrollTo().performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("receive-selector-sheet"), 10_000)
        // Two scrollables are live (page + selector list);
        // scroll inside the selector sheet specifically.
        rule.onNodeWithTag("receive-selector-search").performTextInput("Bitcoin")
        rule.waitUntilExactlyOneExists(hasTestTag("receive-asset-nonevm-btc"), 30_000)
        rule.onNodeWithTag("receive-asset-nonevm-btc").performClick()
        rule.waitUntilAtLeastOneExists(
            hasText("BTC ·", substring = true),
            10_000,
        )
        assertTrue(
            rule.onAllNodes(hasTestTag("receive-network-warning"))
                .fetchSemanticsNodes().isEmpty(),
        )
        rule.onNodeWithTag("receive-copy").performScrollTo().assertIsDisplayed()
        save("du5-receive-btc-light.png")

        // Dark via More → Settings → Appearance; restore System.
        pickAppearance("appearance-mode-dark")
        rule.onNodeWithTag("nav-home").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("home-action-receive"), 10_000)
        openEthReceive()
        rule.onNodeWithText(address, useUnmergedTree = true)
            .performScrollTo().assertIsDisplayed()
        save("du5-receive-dark.png")
        pickAppearance("appearance-mode-system")
    }
}
