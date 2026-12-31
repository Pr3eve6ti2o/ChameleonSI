package com.chameleonsi.wallet.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import com.chameleonsi.wallet.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import kotlin.math.abs

/**
 * FIX1224 P1 live legs (items 2 + 8). Android tally
 * declared before build: net +9 for P1 = these 2 tests +
 * integrator pixel piece #1-7; deletes 0.
 *
 * Width stability is asserted on x-bounds only: the
 * vertical move on NFTs is the by-design hero collapse
 * (O2, ~203dp), recorded in delivery, not claimed fixed.
 * Colour/pressed state is FLAG_SECURE cannot-judge live
 * and is not asserted here.
 */
@OptIn(ExperimentalTestApi::class)
class Fix1224P1HomeLiveTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun unlockToHome() {
        // Locked (Welcome back) or already on Home.
        rule.waitUntil(20_000) {
            rule.onAllNodesWithTag("home-sort")
                .fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithText("Welcome back")
                    .fetchSemanticsNodes().isNotEmpty()
        }
        if (rule.onAllNodesWithTag("home-sort")
                .fetchSemanticsNodes().isEmpty()
        ) {
            rule.onNodeWithText("Password")
                .performTextInput("test-password-1")
            rule.onNodeWithText("Unlock").performClick()
        }
        rule.waitUntilExactlyOneExists(hasTestTag("home-sort"), 20_000)
        rule.waitUntilExactlyOneExists(hasTestTag("home-tab-tokens"), 20_000)
        rule.waitUntilExactlyOneExists(hasTestTag("home-tab-nfts"), 20_000)
    }

    private fun bounds(tag: String): Rect {
        val node = rule.onAllNodesWithTag(tag)
            .fetchSemanticsNodes().firstOrNull()
        assertTrue("$tag missing", node != null)
        return node!!.boundsInRoot
    }

    private fun assertTab(tag: String) {
        val node = rule.onAllNodesWithTag(tag)
            .fetchSemanticsNodes().firstOrNull()
        assertTrue("$tag missing", node != null)
        // Selected and unselected tabs both expose OnClick
        // (semantics before clickable, item 2).
        assertTrue(
            "$tag has no OnClick action",
            node!!.config.contains(SemanticsActions.OnClick),
        )
        assertTrue(
            "$tag height ${node.boundsInRoot.height} below floor",
            node.boundsInRoot.height >= 100f,
        )
    }

    private fun assertSameX(tag: String, expected: Rect, actual: Rect) {
        assertTrue(
            "$tag left moved ${expected.left} -> ${actual.left}",
            abs(expected.left - actual.left) <= 2f,
        )
        assertTrue(
            "$tag right moved ${expected.right} -> ${actual.right}",
            abs(expected.right - actual.right) <= 2f,
        )
    }

    @Test
    fun segmentSwitchBothWaysWidthStable() {
        unlockToHome()
        assertTab("home-tab-tokens")
        assertTab("home-tab-nfts")
        val tokensOnTokens = bounds("home-tab-tokens")
        val nftsOnTokens = bounds("home-tab-nfts")

        rule.onNodeWithTag("home-tab-nfts").performClick()
        // Non-stacked row reserves the tools' width on NFTs.
        rule.waitUntilExactlyOneExists(
            hasTestTag("home-tools-reserve"), 10_000,
        )
        assertTab("home-tab-tokens")
        assertTab("home-tab-nfts")
        assertSameX(
            "home-tab-tokens", tokensOnTokens, bounds("home-tab-tokens"),
        )
        assertSameX(
            "home-tab-nfts", nftsOnTokens, bounds("home-tab-nfts"),
        )

        rule.onNodeWithTag("home-tab-tokens").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("home-sort"), 10_000)
        assertTab("home-tab-tokens")
        assertTab("home-tab-nfts")
        assertSameX(
            "home-tab-tokens", tokensOnTokens, bounds("home-tab-tokens"),
        )
        assertSameX(
            "home-tab-nfts", nftsOnTokens, bounds("home-tab-nfts"),
        )
    }

    @Test
    fun sortNameAndValueLandAtTop() {
        unlockToHome()
        // Checked option renders with a tick prefix.
        for (labels in listOf(
            listOf("Name", "✓ Name"),
            listOf("Value", "✓ Value"),
        )) {
            // Scroll away from the head first: the defect
            // was landing on the retained tail.
            repeat(2) {
                rule.onNodeWithTag("ptr-portfolio")
                    .performTouchInput { swipeUp() }
            }
            rule.waitForIdle()
            val footerWasVisible = rule
                .onAllNodesWithTag("home-data-details")
                .fetchSemanticsNodes().isNotEmpty() ||
                rule.onAllNodesWithTag("activity-open")
                    .fetchSemanticsNodes().isNotEmpty()
            rule.onNodeWithTag("home-sort").performClick()
            // No disabled "Sort by" header item (item 8).
            assertEquals(
                0,
                rule.onAllNodesWithText("Sort by")
                    .fetchSemanticsNodes().size,
            )
            val label = labels.firstOrNull {
                rule.onAllNodesWithText(it)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            assertTrue("sort option $labels missing", label != null)
            rule.onNodeWithText(label!!).performClick()
            rule.waitForIdle()
            rule.waitUntilExactlyOneExists(hasTestTag("home-sort"), 10_000)
            if (footerWasVisible) {
                // Landed at the head: the list footer that
                // the tail landing showed is gone again.
                rule.waitUntil(10_000) {
                    rule.onAllNodesWithTag("home-data-details")
                        .fetchSemanticsNodes().isEmpty() &&
                        rule.onAllNodesWithTag("activity-open")
                            .fetchSemanticsNodes().isEmpty()
                }
            }
            // Segment row still present and tappable at top.
            assertTab("home-tab-tokens")
            assertTrue(
                rule.onAllNodes(hasText("Tokens"))
                    .fetchSemanticsNodes().isNotEmpty(),
            )
        }
    }
}
