package com.chameleonsi.wallet.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.chameleonsi.wallet.WalletApplication
import com.chameleonsi.wallet.discover.LiveArticle
import com.chameleonsi.wallet.ui.screens.AdditionalFeaturesScreen
import com.chameleonsi.wallet.ui.screens.LiveArticleReader
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * ClickTour Phase C2 harness: Mini features toggles flip the
 * real VM flow both ways (restored ON after), and the News
 * reader pager (fix1224 P4a rewrite of the continuous-scroll
 * species) opens on the tapped article, swipes through the
 * next ones by article id to the up-to-date end card, with
 * the floating Source pill and no count/hint row.
 */
class ClickTourC2HarnessTest {
    @get:Rule
    val rule = createComposeRule()

    private fun vm(): WalletViewModel = WalletViewModel(
        InstrumentationRegistry.getInstrumentation().targetContext
            .applicationContext as WalletApplication,
    )

    @Test
    fun miniFeatureTogglesFlipBothWays() {
        val vm = vm()
        // Start from the shipped defaults whatever a previous
        // run left behind; restore them at the end.
        vm.setMiniSendToMany(true)
        vm.setMiniNews(true)
        vm.setMiniPositions(true)
        vm.setMiniNfts(true)
        try {
            rule.setContent {
                ChameleonSIWalletTheme {
                    Surface(Modifier.size(360.dp, 800.dp)) {
                        AdditionalFeaturesScreen(vm = vm, onBack = {})
                    }
                }
            }
            rule.onNodeWithText("Additional features").assertIsDisplayed()
            rule.onNodeWithText("Mini features").assertIsDisplayed()
            rule.onNodeWithText("Send to many").assertIsDisplayed()
            rule.onNodeWithText("News").assertIsDisplayed()
            rule.onNodeWithText("Positions").assertIsDisplayed()
            rule.onNodeWithText("NFTs").assertIsDisplayed()
            for (tag in listOf(
                "mini-send-to-many", "mini-news",
                "mini-positions", "mini-nfts",
            )) {
                rule.onNodeWithTag(tag).assertIsOn()
            }
            // Each switch off flips only its own flag.
            rule.onNodeWithTag("mini-send-to-many").performClick()
            rule.onNodeWithTag("mini-send-to-many").assertIsOff()
            assertFalse(vm.miniFeatures.value.sendToMany)
            assertTrue(vm.miniFeatures.value.news)

            rule.onNodeWithTag("mini-news").performClick()
            rule.onNodeWithTag("mini-news").assertIsOff()
            assertFalse(vm.miniFeatures.value.news)
            assertTrue(vm.miniFeatures.value.positions)

            rule.onNodeWithTag("mini-positions").performClick()
            rule.onNodeWithTag("mini-positions").assertIsOff()
            assertFalse(vm.miniFeatures.value.positions)
            assertTrue(vm.miniFeatures.value.nfts)

            rule.onNodeWithTag("mini-nfts").performClick()
            rule.onNodeWithTag("mini-nfts").assertIsOff()
            assertEquals(
                MiniFeatures(false, false, false, false),
                vm.miniFeatures.value,
            )
            // And back on again, one by one.
            for (tag in listOf(
                "mini-send-to-many", "mini-news",
                "mini-positions", "mini-nfts",
            )) {
                rule.onNodeWithTag(tag).performClick()
                rule.onNodeWithTag(tag).assertIsOn()
            }
            assertEquals(MiniFeatures(), vm.miniFeatures.value)
        } finally {
            vm.setMiniSendToMany(true)
            vm.setMiniNews(true)
            vm.setMiniPositions(true)
            vm.setMiniNfts(true)
        }
    }

    private fun article(index: Int) = LiveArticle(
        id = "c2-$index",
        title = "Headline number $index",
        summary = "Summary for article $index with enough words " +
            "to fill a card the way a real feed summary does.",
        source = "CoinDesk",
        host = "coindesk.com",
        url = "https://coindesk.com/story-$index",
        imageUrl = null,
        publishedAtMillis = System.currentTimeMillis() - 3_600_000,
        category = "News",
    )

    @Test
    fun newsReaderPagerSwipesToEnd() {
        val articles = (0 until 8).map { article(it) }
        var backed = false
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(Modifier.size(360.dp, 800.dp)) {
                    LiveArticleReader(
                        articles = articles,
                        startIndex = 1,
                        onBack = { backed = true },
                    )
                }
            }
        }
        // Opens on the tapped article, source/time visible,
        // floating Source pill present, no count/hint row.
        rule.onNodeWithText("News").assertIsDisplayed()
        rule.onNodeWithTag("learn-reader-title").assertIsDisplayed()
        rule.onNodeWithText("Headline number 1").assertIsDisplayed()
        rule.onNodeWithTag("learn-reader-source").assertIsDisplayed()
        rule.onNodeWithTag("learn-read-source").assertIsDisplayed()
        rule.onNodeWithTag("news-reels-count").assertDoesNotExist()
        rule.onNodeWithTag("news-reels-hint").assertDoesNotExist()
        // Swipe up pages to the next articles in order.
        repeat(3) {
            rule.onNodeWithTag("news-reels-pager")
                .performTouchInput { swipeUp() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Headline number 4").assertIsDisplayed()
        repeat(3) {
            rule.onNodeWithTag("news-reels-pager")
                .performTouchInput { swipeUp() }
            rule.waitForIdle()
        }
        rule.onNodeWithText("Headline number 7").assertIsDisplayed()
        // End card, then Back to News.
        rule.onNodeWithTag("news-reels-pager")
            .performTouchInput { swipeUp() }
        rule.waitForIdle()
        rule.onNodeWithTag("news-reader-end").assertIsDisplayed()
        rule.onNodeWithText("You're up to date").assertIsDisplayed()
        rule.onNodeWithTag("news-reader-back").performClick()
        assertTrue(backed)
    }
}
