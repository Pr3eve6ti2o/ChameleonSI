package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.ui.screens.homeRowStretchDp
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fix batch A (0.10.44 rerun flaws, ChameleonSI: fix all):
 * (1) Tokens/NFTs + NFT owned/Listed selected state not
 * exposed in the live hierarchy; (2) homepage partial
 * last row + caption ellipsising at 320dp f1.3/2.0;
 * (3) NFT marketplace names first-letter crop padding.
 * Stretch math is behavioural; semantics/padding are
 * source pins in the tree's established style (the live
 * hierarchy proof is the integrator's drive).
 */
class FixBatchAHomeNftTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    private fun slice(source: String, from: String, to: String): String {
        val start = source.indexOf(from)
        assertTrue("missing anchor: $from", start >= 0)
        val end = source.indexOf(to, start)
        assertTrue("missing end anchor: $to", end > start)
        return source.substring(start, end)
    }

    @Test fun stretchFillsReferenceViewportExactly() {
        // Rerun anchor: 6 rows of 179px + 101px partial at
        // 2.625px/dp, pitch 69.33dp, top pad 8dp. The
        // viewport that produced it shares its remainder
        // over the 6 fitting rows; stretched pitch then
        // fills the viewport with no partial row.
        val pitch = 69.33f
        val viewport = 8f + 6f * pitch + 101f / 2.625f
        val extra = homeRowStretchDp(viewport, pitch, rowCount = 20, topPadDp = 8f)
        assertTrue("extra=$extra", extra > 0f)
        assertEquals(viewport, 8f + 6f * (pitch + extra), 0.01f)
    }

    @Test fun stretchZeroWhenAllRowsFitOrTooFewFit() {
        // Every row fits: natural height, footer follows.
        assertEquals(
            0f,
            homeRowStretchDp(500f, 69f, rowCount = 5, topPadDp = 8f),
            0f,
        )
        // Fewer than two rows fit: never stretch one row
        // to fill the screen.
        assertEquals(
            0f,
            homeRowStretchDp(120f, 69f, rowCount = 20, topPadDp = 8f),
            0f,
        )
        // Unbounded / degenerate viewports stay natural.
        assertEquals(
            0f,
            homeRowStretchDp(
                Float.POSITIVE_INFINITY, 69f, rowCount = 20, topPadDp = 8f,
            ),
            0f,
        )
        assertEquals(
            0f,
            homeRowStretchDp(500f, 0f, rowCount = 20, topPadDp = 8f),
            0f,
        )
    }

    @Test fun stretchExactAtLargeFontPitch() {
        // 320dp f2.0 species: pitch ~109dp, short list
        // viewport. Two whole rows fill it exactly.
        val pitch = 109f
        val viewport = 8f + 2f * pitch + 54f
        val extra = homeRowStretchDp(viewport, pitch, rowCount = 20, topPadDp = 8f)
        assertEquals(27f, extra, 0.01f)
        assertEquals(viewport, 8f + 2f * (pitch + extra), 0.01f)
    }

    @Test fun bothTabSpeciesExposeSelectedViaSelectable() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val homeTab = slice(
            portfolio,
            "private fun HomeUnderlineTab(",
            "/** Keep the identity",
        )
        assertTrue(homeTab.contains(".selectable("))
        assertTrue(homeTab.contains("selected = selected"))
        assertTrue(homeTab.contains("role = Role.Tab"))
        assertTrue(homeTab.contains("indication = null"))
        // The pair that read selected=None/False live.
        assertFalse(homeTab.contains("this.selected = selected"))
        assertTrue(
            slice(
                portfolio,
                "fun PortfolioSegmentControl(",
                "private fun HomeUnderlineTab(",
            ).contains(".selectableGroup()"),
        )
        val collectibles = read("ui/screens/Collectibles.kt")
        val nftTab = slice(
            collectibles,
            "private fun NftHeaderTab(",
            "/** The G20 Hidden view",
        )
        assertTrue(nftTab.contains(".selectable("))
        assertTrue(nftTab.contains("selected = selected"))
        assertTrue(nftTab.contains("role = Role.Tab"))
        assertTrue(nftTab.contains("indication = null"))
        assertTrue(collectibles.contains(".selectableGroup()"))
    }

    @Test fun captionWrapsWholeAtNarrowLargeFont() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertFalse(portfolio.contains("home-balance-label"))
        // ADAPTIVE 25 Dec: card min height is tier policy
        // (regular 112 = BalanceCardMinHeight token value,
        // pinned in AdaptiveHomeTierTest).
        assertTrue(portfolio.contains("homeChrome.balanceCardMinDp"))
    }

    @Test fun homeListWiresExactFillRowFloor() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("homeRowStretchDp("))
        assertTrue(portfolio.contains("rowMinHeight = homeRowMinHeight"))
        // All three row species take the raised floor;
        // the unified member row keeps the token floor.
        assertEquals(
            3,
            Regex("rowMinHeight: Dp = SizeTokens\\.ThumbRowHeight")
                .findAll(portfolio).count(),
        )
        assertEquals(
            3,
            Regex("\\.heightIn\\(min = rowMinHeight\\)")
                .findAll(portfolio).count(),
        )
    }

    @Test fun nftTileNamesClearArtCornerArc() {
        val market = read("ui/screens/NftMarketplace.kt")
        val marketTile = slice(
            market,
            "fun MarketListingTile(",
            "fun MarketListingDetail(",
        )
        assertTrue(
            marketTile.contains(
                ".padding(top = Spacing.sm, start = Spacing.sm, end = Spacing.sm)",
            ),
        )
        assertFalse(marketTile.contains("start = Spacing.xs"))
        val collectibles = read("ui/screens/Collectibles.kt")
        val ownedTile = slice(
            collectibles,
            "private fun NftTile(",
            "sealed interface NftPreflight",
        )
        assertTrue(
            ownedTile.contains(
                ".padding(top = Spacing.sm, start = Spacing.sm, end = Spacing.sm)",
            ),
        )
        assertFalse(ownedTile.contains("start = Spacing.xs"))
    }
}
