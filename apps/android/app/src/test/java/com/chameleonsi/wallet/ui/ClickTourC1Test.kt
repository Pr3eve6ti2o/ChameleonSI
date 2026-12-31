package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.ui.screens.NftTab
import com.chameleonsi.wallet.ui.screens.nftDefaultTab
import com.chameleonsi.wallet.ui.screens.nftIsDisplayableChain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ClickTour Phase C1 (20 Dec 2026): NFT owned/listed tabs,
 * pressed indication, swap picker, Send gas primary view,
 * PB quick wins — policy + wiring pins.
 */
class ClickTourC1Test {

    private fun read(rel: String): String {
        val candidates = listOf(
            File("app/src/main/java/com/chameleonsi/wallet/$rel"),
            File("src/main/java/com/chameleonsi/wallet/$rel"),
        )
        return candidates.first { it.isFile }.readText()
    }

    @Test
    fun nftDefaultTabByHoldings() {
        // Holder -> Owned.
        assertEquals(
            NftTab.OWNED,
            nftDefaultTab(386, settled = true, cleanEmpty = false,
                listingsAvailable = true, userChose = null),
        )
        // Settled empty -> Listed first.
        assertEquals(
            NftTab.LISTED,
            nftDefaultTab(0, settled = true, cleanEmpty = true,
                listingsAvailable = true, userChose = null),
        )
        // Still checking: Owned, no wrong-tab flash.
        assertEquals(
            NftTab.OWNED,
            nftDefaultTab(0, settled = false, cleanEmpty = true,
                listingsAvailable = true, userChose = null),
        )
        // Failed read is not empty: stays Owned.
        assertEquals(
            NftTab.OWNED,
            nftDefaultTab(0, settled = true, cleanEmpty = false,
                listingsAvailable = true, userChose = null),
        )
        // Manual choice wins both ways.
        assertEquals(
            NftTab.LISTED,
            nftDefaultTab(5, settled = true, cleanEmpty = false,
                listingsAvailable = true, userChose = NftTab.LISTED),
        )
        assertEquals(
            NftTab.OWNED,
            nftDefaultTab(0, settled = true, cleanEmpty = true,
                listingsAvailable = true, userChose = NftTab.OWNED),
        )
        // No listings loader (fixture): never default Listed.
        assertEquals(
            NftTab.OWNED,
            nftDefaultTab(0, settled = true, cleanEmpty = true,
                listingsAvailable = false, userChose = null),
        )
    }

    @Test
    fun nftDisplayableChainsOnly() {
        assertTrue(nftIsDisplayableChain(Chain.ETHEREUM))
        assertTrue(
            nftIsDisplayableChain(
                com.chameleonsi.wallet.nft.NftService.SOLANA_CHAIN,
            ),
        )
        // Linea has no keyless NFT route: named in the
        // partial notice, never tiled.
        val linea = Chain.ALL.first { it.name.contains("Linea") }
        assertFalse(nftIsDisplayableChain(linea))
    }

    @Test
    fun nftHeaderTabsWiring() {
        val collectibles = read("ui/screens/Collectibles.kt")
        assertTrue(collectibles.contains("\"nft-tab-owned\""))
        assertTrue(collectibles.contains("\"nft-tab-listed\""))
        assertTrue(collectibles.contains("R.string.collectibles_nft_owned"))
        assertTrue(collectibles.contains("rememberSaveable(accountKey)"))
        // 25 Dec NFT orders: proper NFT picture icon in the
        // owned empty state (was spectacles default).
        assertTrue(collectibles.contains("EmptyScene.COLLECTIBLES"))
        // Count is a bare figure, never "1 collectibles".
        assertFalse(
            collectibles.contains("collectibles_toolbar_count"),
        )
        val market = read("ui/screens/NftMarketplace.kt")
        assertTrue(market.contains("showHeading = false") ||
            market.contains("showHeading: Boolean"))
        // No redirect chips for undisplayable chains.
        assertFalse(market.contains("nft-market-redirect-"))
        assertTrue(market.contains("NftMarketplacePolicy.displayable("))
    }

    @Test
    fun swapPickerTokensDisplayWiring() {
        val picker = read("ui/screens/SwapPickerSheet.kt")
        // Full detent, count, selected check, visible
        // empty state with clear. nochips079: no network
        // chips row — chain has its own Swap section.
        assertTrue(picker.contains("SheetKind.FORM"))
        assertFalse(picker.contains("swap-picker-chips"))
        assertFalse(picker.contains("PickerChainChip"))
        assertFalse(picker.contains("All networks"))
        assertFalse(picker.contains("FlowRow("))
        assertTrue(picker.contains("\"swap-picker-count\""))
        assertTrue(picker.contains("\"swap-picker-empty\""))
        assertTrue(picker.contains("\"swap-picker-selected-check\""))
        assertTrue(picker.contains("WindowInsets.ime"))
        val swap = read("ui/screens/Swap.kt")
        assertTrue(swap.contains("selectedKey = if (side == SwapSide.FROM)"))
    }

    @Test
    fun pressedIndicationStaysOnPill() {
        val kit = read("ui/screens/HouseKit.kt")
        val quick = kit.substringAfter("fun HouseQuickAction(")
            .substringBefore("fun HouseCompactSegment(")
        // Outer column: no scale, no ripple over the label.
        assertTrue(quick.contains("indication = null"))
        assertEquals(1, quick.split(".pressScale(press)").size - 1)
        assertTrue(quick.contains("-pill\""))
        // Compact segment: pill tint, no touch-box ripple.
        val segment = kit.substringAfter("fun HouseCompactSegment(")
            .substringBefore("data class StripCell(")
        assertTrue(segment.contains("indication = null"))
    }

    @Test
    fun sendGasInPrimaryView() {
        val send = read("ui/screens/Send.kt")
        // Fix1224 P3 reversal 24 Dec 2026: fee row is in
        // review (tappable, opens the tier sheet); the form
        // shows balance only.
        assertEquals(0, send.split("SendFeeLine(tier = tier").size - 1)
        assertTrue(send.contains("onFeeClick = { showFeeSheet = true }"))
        assertTrue(
            send.indexOf("\"send-fee-line\"") >
                send.indexOf("fun SendReviewContent("),
        )
        val keypad = read("ui/screens/AmountKeypad.kt")
        assertTrue(keypad.contains("feeContent"))
        // Batch fee figure in the edit view.
        val batch = read("ui/screens/BatchSend.kt")
        assertTrue(batch.contains("draftFeeByTier"))
        assertTrue(batch.contains("batch_fee_each"))
    }

    @Test
    fun pbQuickWinsWiring() {
        // Direct Undo, not snackbar-result.
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("HouseUndoBar("))
        assertTrue(portfolio.contains("\"home-hide-undo\""))
        assertFalse(portfolio.contains("showSnackbar"))
        // Receive: no bottom toast popup over the nav.
        val receive = read("ui/screens/Receive.kt")
        assertFalse(receive.contains("PopupProperties"))
        // Ready/address sheet: top close clear of the
        // clipboard preview.
        val address = read("ui/screens/AddressBlock.kt")
        assertTrue(address.contains("\"address-sheet-close-top\""))
        // Back from Browser tab root returns Home.
        val root = read("ui/AppRoot.kt")
        assertTrue(root.contains("NavPolicy.tabBackReturnsHome("))
        assertTrue(NavPolicy.tabBackReturnsHome(tabIsHome = false))
        assertFalse(NavPolicy.tabBackReturnsHome(tabIsHome = true))
    }
}
