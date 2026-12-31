package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FIX1224 P1 (Home / Welcome / NFT, rows 1, 2, 3, 5, 6, 8,
 * R1, R2) pins. Tally declared before build: unit +6
 * (3858 -> 3864 predicted running, Anvil down), deletes 0.
 * Caption test is behavioural; the rest are source pins in
 * the tree's established style, scoped to the owned ranges
 * so components that legitimately survive elsewhere
 * (allocation sheet, Data details) do not false-fail.
 */
class Fix1224P1HomeTest {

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

    @Test fun captionCarriesUnpricedCountBeforeAnyTail() {
        // R2: count restored, currency/freshness tail gone.
        assertEquals("Total", HeroPolicy.caption(false, 0))
        assertEquals("Total", HeroPolicy.caption(true, 0))
        assertEquals(
            "Total · 1 unpriced",
            HeroPolicy.caption(true, 1),
        )
        assertEquals(
            "Total · 3 unpriced",
            HeroPolicy.caption(true, 3),
        )
        assertFalse(HeroPolicy.caption(true, 3).contains("USD"))
        assertFalse(HeroPolicy.caption(true, 3).contains("as of"))
        // Caller suppresses the count while masked.
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(
            portfolio.contains(
                "home-balance-card",
            ),
        )
        // R1 companion: price-first row metadata.
        assertEquals(
            "\$5.90 · 1 chain",
            HomeTotalPolicy.rowMetadata("\$5.90", "1 chain"),
        )
        assertEquals(
            "— · 1 chain",
            HomeTotalPolicy.rowMetadata(null, "1 chain"),
        )
        assertTrue(
            portfolio.contains(
                "listOfNotNull(priceText, asset.chain.name, disambiguator)",
            ),
        )
        assertTrue(
            portfolio.contains(
                "listOfNotNull(priceSpoken, asset.chain.name, disambiguator)",
            ),
        )
        assertTrue(
            portfolio.contains(
                "listOfNotNull(priceText, entry.name)",
            ),
        )
        assertTrue(
            portfolio.contains(
                "listOfNotNull(priceSpoken, entry.name)",
            ),
        )
    }

    @Test fun heroSurfaceHasNoPnlOrAllocationCall() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val hero = slice(portfolio, "home-balance-card", "home-actions")
        assertFalse(hero.contains("PortfolioPnlLine("))
        assertFalse(hero.contains("AllocationStrip("))
        assertFalse(hero.contains("stripVisible"))
        assertFalse(hero.contains("hero-allocation-strip"))
        // Components survive for Data details / allocation
        // sheet / fixtures: exactly the definition (PnL)
        // and definition + sheet call (allocation strip).
        assertEquals(
            1,
            Regex("PortfolioPnlLine\\(").findAll(portfolio).count(),
        )
        assertEquals(
            2,
            Regex("AllocationStrip\\(").findAll(portfolio).count(),
        )
        assertTrue(portfolio.contains("fun PortfolioPnlLine("))
        assertTrue(portfolio.contains("fun AllocationStrip("))
    }

    @Test fun segmentTabsUseSelectableSemantics() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val tab = slice(
            portfolio,
            "private fun HomeUnderlineTab(",
            "/** Keep the identity",
        )
        // S4 (0.10.44 rerun): selectable() exposes
        // Selected to uiautomator; the old semantics+
        // clickable pair read selected=None/False on
        // every tab. Both tab species now selectable.
        assertTrue(tab.contains(".selectable("))
        assertTrue(tab.contains("selected = selected"))
        assertTrue(tab.contains("role = Role.Tab"))
        assertFalse(tab.contains("this.selected = selected"))
        assertTrue(portfolio.contains(".selectableGroup()"))
        assertTrue(tab.contains(".padding(top = Spacing.xs)"))
        val collectibles = read("ui/screens/Collectibles.kt")
        val nftTab = slice(
            collectibles,
            "private fun NftHeaderTab(",
            "/** The G20 Hidden view",
        )
        assertTrue(nftTab.contains(".selectable("))
        assertTrue(nftTab.contains("selected = selected"))
        assertTrue(nftTab.contains("role = Role.Tab"))
        assertTrue(collectibles.contains(".selectableGroup()"))
        assertTrue(nftTab.contains(".padding(top = Spacing.xs"))
        // Width reserve + row floor/ground/z-order.
        assertTrue(portfolio.contains("testTag(\"home-tools-reserve\")"))
        assertTrue(
            portfolio.contains(
                "SizeTokens.TouchTarget * 3 + Spacing.xs * 2",
            ),
        )
        assertTrue(
            portfolio.contains(".heightIn(min = SizeTokens.TouchTarget)"),
        )
        assertTrue(
            portfolio.contains(
                ".background(MaterialTheme.colorScheme.background)",
            ),
        )
        assertTrue(portfolio.contains(".zIndex(1f)"))
        assertFalse(portfolio.contains("requiredHeight"))
    }

    @Test fun sortMenuHasNoDisabledHeaderAndPickScrollsTop() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertFalse(portfolio.contains("portfolio_sort_by"))
        val header = slice(
            portfolio,
            "fun HomeListHeader(",
            "/**\n * G3: the empty state",
        )
        assertFalse(header.contains("enabled = false"))
        assertTrue(header.contains("sortOptions(hideBalances)"))
        // Every pick (incl. re-pick) scrolls to item 0.
        assertTrue(portfolio.contains("homeListState.scrollToItem(0)"))
        val onSort = slice(portfolio, "onSort = {", "HouseIconButton(")
        assertTrue(onSort.contains("sortMode = it"))
        assertTrue(onSort.contains("scrollToItem(0)"))
    }

    @Test fun nftTilesHaveNoColumnClipArtClipKept() {
        val market = read("ui/screens/NftMarketplace.kt")
        val marketTile = slice(
            market,
            "fun MarketListingTile(",
            "fun MarketListingDetail(",
        )
        // Exactly one panel clip left: the art Box.
        assertEquals(
            1,
            Regex("clip\\(MaterialTheme\\.shapes\\.large\\)")
                .findAll(marketTile).count(),
        )
        assertTrue(
            marketTile.indexOf(".semantics(mergeDescendants = true)") in
                0 until marketTile.indexOf(".clickable("),
        )
        // Rerun follow-up: side padding xs -> sm so the
        // first glyph clears the art corner arc
        // (first-letter crop), both tile species.
        assertTrue(
            marketTile.contains(
                ".padding(top = Spacing.sm, start = Spacing.sm, end = Spacing.sm)",
            ),
        )
        assertTrue(
            marketTile.contains(".padding(horizontal = Spacing.sm)"),
        )
        assertFalse(marketTile.contains("Spacing.xs, end = Spacing.xs"))
        val collectibles = read("ui/screens/Collectibles.kt")
        val ownedTile = slice(
            collectibles,
            "private fun NftTile(",
            "sealed interface NftPreflight",
        )
        assertEquals(
            1,
            Regex("clip\\(MaterialTheme\\.shapes\\.large\\)")
                .findAll(ownedTile).count(),
        )
        assertTrue(
            ownedTile.indexOf(".semantics(mergeDescendants = true)") in
                0 until ownedTile.indexOf(".combinedClickable("),
        )
        // Title modifier order aligned with market tile.
        val title = slice(
            ownedTile,
            "NftTileText.fitted(item.displayName)",
            "collectionLine(",
        )
        assertTrue(title.contains(".padding(top = Spacing.sm"))
        assertFalse(title.contains("titleMinHeight"))
        assertTrue(
            ownedTile.contains(
                ".padding(top = Spacing.sm, start = Spacing.sm, end = Spacing.sm)",
            ),
        )
        assertTrue(
            ownedTile.contains(".padding(horizontal = Spacing.sm)"),
        )
    }

    @Test fun welcomeRoomyGateCoversMeasuredChoicesBlock() {
        val onboarding = read("ui/screens/Onboarding.kt")
        // ADAPTIVE 25 Dec: gate moved to central policy
        // (WELCOME_ROOMY_MIN_HEIGHT_DP = 620, pinned in
        // AdaptiveHomeTierTest); measured usable height.
        assertTrue(onboarding.contains("AdaptiveLayoutPolicy.welcomeRoomy("))
        assertTrue(onboarding.contains("hasError = lifecycleError != null"))
        assertFalse(onboarding.contains("fontScale <= 1f && lifecycleError")) // 25 Dec phone: bottom-anchor any font
        assertFalse(onboarding.contains("fillMaxHeight(0.52f)"))
        assertTrue(onboarding.contains("scrollable = !roomy"))
        assertTrue(onboarding.contains("scrollable: Boolean"))
        assertTrue(
            onboarding.contains(
                "var wordCount by rememberSaveable { mutableStateOf(24) }",
            ),
        )
        assertTrue(
            onboarding.contains("mascotSize = SizeTokens.HeroMarkWelcome"),
        )
        val hero = slice(
            onboarding,
            "title = stringResource(R.string.app_name)",
            "WelcomeChoices(",
        )
        assertTrue(hero.contains("modifier = Modifier.weight(1f)"))
    }
}
