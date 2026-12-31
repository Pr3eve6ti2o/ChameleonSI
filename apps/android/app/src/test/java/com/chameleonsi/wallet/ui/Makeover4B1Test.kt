package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MAKEOVER IV B1 money-path pins (Home §7, Send §9,
 * Receive §11, Swap §13, Token §8): composition mechanisms
 * so the F0 clutter cannot relapse. Safety gates, tags and
 * strings are unchanged; these assert presentation only.
 */
class Makeover4B1Test {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    @Test fun homeHeroPanelAndActionRow() {
        val home = read("ui/screens/Portfolio.kt")
        // Anatomy steer: flat ground, centred balance,
        // money action row (no gradient hero card).
        assertTrue(home.contains("Anatomy (reference home)"))
        assertTrue(home.contains("\"home-actions\""))
        assertTrue(home.contains("\"home-action-send\""))
        assertTrue(home.contains("\"home-action-receive\""))
        assertTrue(home.contains("\"home-action-swap\""))
        assertTrue(home.contains("\"home-action-more\"")) // Makeover V: Scan moved to More
        // Empty state no longer repeats Receive.
        assertFalse(home.contains("\"home-empty-receive\""))
        // Sort/search/add share the segment row.
        assertTrue(home.contains("contentDescription = stringResource(R.string.common_add_token)"))
    }

    @Test fun approvalsChipIsCautionNotPink() {
        val kit = read("ui/screens/HouseKit.kt")
        val chip = kit.substringAfter("fun HouseStatusChip")
            .substringBefore("fun HouseChipRow")
        assertFalse(chip.contains("errorContainer"))
        // Anatomy loop 3: grey banner panel, warning
        // icon+words carry caution (not beige/pink).
        assertTrue(chip.contains("grey banner panel"))
        assertTrue(chip.contains("warningColor()"))
        // Anatomy steer: wide grey pill, ink glyph.
        val action = kit.substringAfter("fun HouseQuickAction")
            .substringBefore("// ---------------------------------------------------------------- strip")
        assertTrue(action.contains("colorScheme.surfaceVariant"))
        assertTrue(action.contains("colorScheme.onSurface"))
        assertFalse(action.contains("TokenActionDiscPolicy.disc"))
    }

    @Test fun sendSelectorSymbolOnceAndFeeChip() {
        val send = read("ui/screens/Send.kt")
        // fix1224 P3: asset pill under title, symbol once.
        assertTrue(send.contains("\"send-asset-selector\""))
        assertFalse(send.contains("\"${'$'}{it.symbol} · ${'$'}{it.balanceText}\""))
        // Fix1224 P3 reversal 24 Dec 2026: fee tag in review.
        assertTrue(send.contains("\"send-fee-line\""))
        assertTrue(
            send.indexOf("\"send-fee-line\"") >
                send.indexOf("fun SendReviewContent("),
        )
        val keypad = read("ui/screens/AmountKeypad.kt")
        // Flat keys: no shadow tiles outweighing the amount.
        assertFalse(keypad.contains("shadowElevation"))
        assertTrue(keypad.contains("Color.Transparent"))
    }

    @Test fun receiveSelectorTitleOnlyAndShareBesideCopy() {
        val receive = read("ui/screens/Receive.kt")
        assertTrue(receive.contains("ReceiveSelectorSheet")) // RETEST10H VA-21 sheet picker
        assertFalse(receive.contains("\"Send on ${'$'}{chain.name} only\""))
        // Copy + Share one row; QR renderer untouched.
        assertTrue(receive.contains("\"receive-copy\""))
        assertTrue(receive.contains("\"receive-share\""))
        assertTrue(receive.contains("HouseQr("))
        // fix1224 item 9: QR size bound by QrDisplay token,
        // applied via qrSize (height-capped on short screens).
        assertTrue(receive.contains("SizeTokens.QrDisplay"))
        assertTrue(receive.contains("Modifier.size(qrSize)"))
    }

    @Test fun swapPanelsFilledAndFigureNotDuplicated() {
        val swap = read("ui/screens/Swap.kt")
        val panel = swap.substringAfter("private fun SwapPanel")
            .substringBefore("private fun SwapPanelHeader")
        assertFalse(panel.contains("BorderStroke"))
        assertTrue(swap.contains(".substringBeforeLast(' ')"))
        assertTrue(swap.contains("\"swap-flip\""))
        assertTrue(swap.contains("\"swap-slippage-row\""))
    }

    @Test fun tokenPositionFilledPanel() {
        val home = read("ui/screens/Portfolio.kt")
        val token = home.substringAfter("fun AssetDetailContent")
        assertTrue(token.contains("position is a filled panel"))
        assertFalse(
            token.substringBefore("item {")
                .contains("BorderStroke(SizeTokens.Hairline"),
        )
    }
}
