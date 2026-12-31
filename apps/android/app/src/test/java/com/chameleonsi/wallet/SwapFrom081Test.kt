package com.chameleonsi.wallet

import com.chameleonsi.wallet.ui.theme.SizeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** swapfrom081: ChameleonSI red From bar, Buy removal, bounded chain ripple. */
class SwapFrom081Test {
    private fun swap(): String {
        val a = File("src/main/java/com/chameleonsi/wallet/ui/screens/Swap.kt")
        val b = File("app/src/main/java/com/chameleonsi/wallet/ui/screens/Swap.kt")
        return File(if (a.exists()) a.path else b.path).readText()
    }

    @Test fun compactUnifiedHeaderTokens() {
        assertEquals(48f, SizeTokens.MoneyPanelHeaderHeight.value)
        assertEquals(SizeTokens.TouchTarget, SizeTokens.MoneyPanelHeaderHeight)
    }

    @Test fun buyRemovedAndRippleBoundedToChainSelector() {
        val src = swap()
        assertTrue(!src.contains("SwapBuyPill"))
        assertTrue(!src.contains("swap-buy-pill"))
        assertTrue(!src.contains("showBuy"))
        val header = src.substringAfter("private fun SwapPanelHeader")
            .substringBefore("private fun SwapFlipDisc")
        // One shared header species = From and To twins.
        assertEquals(3, src.split("SwapPanelHeader(").size - 1) // definition + From + To
        // Ripple clip+clickable live on inner chain row,
        // after label text and before balance text.
        assertTrue(header.indexOf("Text(\n            stringResource(labelRes)") < header.indexOf(".clip("))
        assertTrue(header.indexOf(".clip(") < header.indexOf(".clickable"))
        assertTrue(header.indexOf(".clickable") < header.indexOf("balanceText,"))
        assertTrue(header.contains(".testTag(chainTag)"))
    }
}
