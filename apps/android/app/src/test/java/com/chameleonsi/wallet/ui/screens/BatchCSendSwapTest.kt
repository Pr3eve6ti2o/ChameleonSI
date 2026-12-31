package com.chameleonsi.wallet.ui.screens

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.ui.AssetRow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * Batch C (0.10.44 acceptance flaws): Send "Enter recipient"
 * CTA-adjacent label, compact/dead asset pill, fee placement;
 * Swap chain-row picker opening, saved-pair pick/restore,
 * unlabelled clickable containers.
 */
class BatchCSendSwapTest {

    private fun read(name: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet/ui/screens")
        val b = File("app/src/main/java/com/chameleonsi/wallet/ui/screens")
        return File(if (a.exists()) a else b, name).readText()
    }

    // ---- Saved pair: restore ----

    @Test
    fun savedUnheldCatalogueTokenRestoresBothSides() {
        // Picked from catalogue/search: neither held nor in
        // the bundled registry. The old two-field key lost it.
        val key = swapSavedKey(
            Chain.ETHEREUM.chainId,
            "0x1111111111111111111111111111111111111111",
            "CAT", "Catalogue Token", 6,
        )
        val from = swapSavedFromAsset(key, emptyList())
        assertEquals("CAT", from?.symbol)
        assertEquals(6, from?.decimals)
        assertEquals(BigInteger.ZERO, from?.rawBalance)
        val to = swapSavedToOption(key, emptyList())
        assertEquals("CAT", to?.symbol)
        assertEquals(6, to?.decimals)
        assertEquals(
            "0x1111111111111111111111111111111111111111",
            to?.key?.contract,
        )
    }

    @Test
    fun savedPairNameWithPipeRoundTripsSanitised() {
        val key = swapSavedKey(
            Chain.BASE.chainId, "0x2222222222222222222222222222222222222222",
            "PIPE", "A|B Token", 18,
        )
        assertEquals(
            "A/B Token",
            swapSavedFromAsset(key, emptyList())?.name,
        )
    }

    @Test
    fun oldTwoFieldSavedPairStillRestoresNative() {
        // Pairs saved by older builds: "chainId|contract".
        val from = swapSavedFromAsset("2741|", emptyList())
        assertEquals("ETH", from?.symbol)
        assertEquals(Chain.ABSTRACT.chainId, from?.chain?.chainId)
        val to = swapSavedToOption("1|", emptyList())
        assertEquals("ETH", to?.symbol)
        assertNull(to?.key?.contract)
    }

    @Test
    fun oldSavedUnknownContractWithoutMetadataStaysNull() {
        // No metadata, not held, not registry: never invent
        // a symbol/decimals — honest re-default instead.
        val key = "1|0x3333333333333333333333333333333333333333"
        assertNull(swapSavedFromAsset(key, emptyList()))
        assertNull(swapSavedToOption(key, emptyList()))
        assertNull(swapSavedFromAsset(null, emptyList()))
        assertNull(swapSavedToOption("garbage", emptyList()))
    }

    @Test
    fun heldRowWinsOverSavedMetadata() {
        val held = AssetRow(
            chain = Chain.ETHEREUM, token = null,
            symbol = "CAT", name = "Catalogue Token",
            contract = "0xAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
            rawBalance = BigInteger("5000000"), decimals = 6,
            usdPrice = null, usdValue = null,
        )
        val key = swapSavedKey(
            Chain.ETHEREUM.chainId,
            "0xaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
            "CAT", "Catalogue Token", 6,
        )
        assertSame(held, swapSavedFromAsset(key, listOf(held)))
    }

    @Test
    fun pickPersistsWholeVisiblePairWithMetadata() {
        val swap = read("Swap.kt")
        // Both select paths write both sides via swapSavedKey.
        val selectFrom = swap.substringAfter("fun selectFrom")
            .substringBefore("fun selectTo")
        assertTrue(selectFrom.contains("savedFromKey = swapSavedKey("))
        assertTrue(selectFrom.contains("savedToKey = swapSavedKey("))
        val selectTo = swap.substringAfter("fun selectTo")
            .substringBefore("fun flip()")
        assertTrue(selectTo.contains("savedToKey = swapSavedKey("))
        assertTrue(selectTo.contains("savedFromKey = swapSavedKey("))
        assertTrue(swap.contains("swapSavedFromAsset(savedFromKey, assets)"))
        assertTrue(swap.contains("swapSavedToOption(savedToKey, assets)"))
    }

    // ---- Clickable containers carry labels ----

    @Test
    fun everyClickableContainerIsLabelledBeforeClickable() {
        for (name in listOf("Send.kt", "Swap.kt", "SwapPickerSheet.kt")) {
            val src = read(name)
            // The merge-after-clickable species that left
            // clickable containers unlabelled is gone.
            assertFalse(name, src.contains("mergeDescendants"))
            var idx = 0
            while (true) {
                val click = listOf(
                    src.indexOf(".clickable", idx),
                    src.indexOf(".selectable", idx),
                ).filter { it >= 0 }.minOrNull() ?: break
                val lineStart = src.lastIndexOf('\n', click) + 1
                if (src.substring(lineStart, click)
                        .trimStart().startsWith("import")
                ) {
                    idx = click + 1
                    continue
                }
                val before = src.substring(
                    maxOf(0, click - 500), click,
                )
                assertTrue(
                    "$name clickable at $click has no label semantics",
                    before.contains("contentDescription"),
                )
                idx = click + 1
            }
        }
    }

    @Test
    fun swapChainRowWholeHeaderOpensPicker() {
        val swap = read("Swap.kt")
        val header = swap.substringAfter("private fun SwapPanelHeader")
            .substringBefore("private fun SwapFlipDisc")
        // swapfrom081: clickable + tag bounded to chain
        // selector only; label/balance plain, Buy removed.
        assertTrue(header.contains("headerDescription"))
        assertTrue(header.contains(".clip(MaterialTheme.shapes.extraLarge)"))
        assertTrue(!swap.contains("SwapBuyPill"))
        assertTrue(!swap.contains("swap-buy-pill"))
        // audit074: header floor is the named
        // MoneyPanelHeaderHeight token (= TouchTarget, swapfrom081).
        assertTrue(header.contains("SizeTokens.MoneyPanelHeaderHeight"))
        assertTrue(
            read("../theme/Theme.kt").contains(
                "val MoneyPanelHeaderHeight = TouchTarget",
            ),
        )
        // news087: both panels wire the chain pill to
        // the chains-only selector, not the token picker.
        assertTrue(swap.contains("onChainClick = { chainPickerSide = SwapSide.FROM }"))
        assertTrue(swap.contains("onChainClick = { chainPickerSide = SwapSide.TO }"))
        // Token selector rows open the same picker.
        assertTrue(swap.contains("tag = \"swap-from-selector\""))
        assertTrue(swap.contains("tag = \"swap-to-selector\""))
    }

    // ---- Send ----

    @Test
    fun sendBlockerMergesIntoNextDisabledState() {
        val send = read("Send.kt")
        // No CTA-adjacent blocker label node at all.
        assertFalse(send.contains("send-cta-reason"))
        assertTrue(send.contains("label = stringResource(R.string.send_next)"))
        assertTrue(send.contains("stateDescription = it"))
        assertTrue(send.contains("sendBlockerReason"))
    }

    @Test
    fun sendAssetPillIsWholeRowButtonHeightTarget() {
        val send = read("Send.kt")
        val selector = send.substringAfter("fun SendAssetSelector")
        val pill = selector.substringBefore("if (expanded)")
        assertTrue(pill.contains(".fillMaxWidth()"))
        // audit074: slab stands at MoneySelectorHeight.
        assertTrue(pill.contains("SizeTokens.MoneySelectorHeight"))
        assertTrue(
            pill.indexOf("contentDescription = pillDescription") <
                pill.indexOf(".clickable"),
        )
        assertTrue(pill.contains("expanded = true"))
        assertTrue(pill.contains("\"send-asset-selector\""))
    }

    @Test
    fun sendFeeOnlyOnReviewScreen() {
        val send = read("Send.kt")
        val form = send.substringAfter("when (val s = stage)")
            .substringBefore("is SendStage.Review ->")
        assertFalse(form.contains("SendFeeLine("))
        assertFalse(form.contains("send_network_fee"))
        assertFalse(form.contains("Network fee"))
        // Review carries the fee row + tier sheet.
        val review = send.substringAfter("is SendStage.Review ->")
        assertTrue(review.contains("onFeeClick = { showFeeSheet = true }"))
        assertTrue(send.contains("R.string.send_network_fee_max"))
    }
}
