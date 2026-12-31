package com.chameleonsi.wallet.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Test

/** Makeover V deepening: token, send review, unlock.
 *  (fix1224: receive-amount section deleted with Set amount.) */
@OptIn(ExperimentalTestApi::class)
class Makeover5DeepenCaptureTest : Makeover3CaptureBase() {

    @Test
    fun tour() {
        rule.waitUntilExactlyOneExists(hasText("Create new wallet"), 30_000)
        importWallet()
        log("DEEPEN imported")

        section("token") {
            clickTag("nav-home"); Thread.sleep(3_000)
            val rows = rule.onAllNodesWithText("XRP")
            rows[0].performScrollTo(); rows[0].performClick()
            Thread.sleep(3_000)
            save("deepen-token.png")
            backKey(); Thread.sleep(1_000)
        }
        section("send-review") {
            clickTag("nav-send"); Thread.sleep(2_000); passGate()
            rule.onNode(hasSetTextAction())
                .performTextInput("0x000000000000000000000000000000000000dEaD")
            Thread.sleep(1_000)
            // tiny amount under any dust balance path: use MAX chip state shot instead
            save("deepen-send-filled.png")
        }
        section("unlock") {
            clickTag("nav-more"); Thread.sleep(1_000)
            clickTag("more-settings"); Thread.sleep(1_500)
            val lock = rule.onAllNodesWithText("Lock wallet now")
            lock[0].performScrollTo(); lock[0].performClick()
            Thread.sleep(2_500)
            save("deepen-unlock.png")
        }
        log("DEEPEN DONE")
    }
}
