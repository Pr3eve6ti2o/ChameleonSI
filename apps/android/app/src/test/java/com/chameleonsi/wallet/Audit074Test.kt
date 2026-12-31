package com.chameleonsi.wallet

import com.chameleonsi.wallet.history.ActivityLegGrouping
import com.chameleonsi.wallet.history.Direction
import com.chameleonsi.wallet.history.HistoryItem
import com.chameleonsi.wallet.ui.screens.BrandMark
import com.chameleonsi.wallet.ui.screens.IconSeatPolicy
import com.chameleonsi.wallet.ui.theme.DiscColors
import com.chameleonsi.wallet.ui.theme.MoneyActionColors
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** audit074: money hierarchy, leg grouping, icon seating. */
class Audit074Test {

    @Test fun moneyPairsContrast() {
        val pairs = listOf(
            MoneyActionColors.OnPrimaryLight to MoneyActionColors.PrimaryLight,
            MoneyActionColors.OnPrimaryDark to MoneyActionColors.PrimaryDark,
            MoneyActionColors.OnPrimaryNight to MoneyActionColors.PrimaryNight,
            MoneyActionColors.OnDisabledLight to MoneyActionColors.DisabledLight,
            MoneyActionColors.OnDisabledDark to MoneyActionColors.DisabledDark,
        )
        pairs.forEach { (ink, ground) ->
            assertTrue(DiscColors.contrast(ink, ground) >= 4.5)
        }
    }

    private fun leg(
        hash: String = "0xabc",
        value: String = "100",
        direction: Direction = Direction.IN,
        chainId: Long = 43114L,
        status: String = "ok",
    ) = HistoryItem(
        chainId = chainId, hash = hash, timestampMillis = 1L,
        direction = direction, counterparty = "0x123",
        valueRaw = value, feeWei = null, status = status,
        method = null, isTokenTransfer = false,
        tokenContract = null, tokenSymbol = null,
        tokenDecimals = null, pending = false,
    )

    @Test fun duplicateLegsCollapseToOneTransaction() {
        val grouped = ActivityLegGrouping.group(
            listOf(leg(), leg(), leg(value = "50")),
        )
        assertEquals(1, grouped.size)
        assertEquals("150", grouped.first().valueRaw)
    }

    @Test fun groupingBoundsNeverCross() {
        val grouped = ActivityLegGrouping.group(
            listOf(
                leg(),
                leg(hash = "0xdef"),
                leg(direction = Direction.OUT),
                leg(chainId = 1L),
                leg(status = "failed"),
            ),
        )
        assertEquals(5, grouped.size)
    }

    @Test fun iconSeating() {
        assertEquals(
            IconSeatPolicy.Ground.LIGHT_DISC,
            IconSeatPolicy.brandSeat(BrandMark.ADA).ground,
        )
        assertEquals(
            IconSeatPolicy.Ground.LIGHT_DISC,
            IconSeatPolicy.brandSeat(BrandMark.ALGO).ground,
        )
        assertTrue(IconSeatPolicy.brandSeat(BrandMark.ATOM).scale > 1f)
        assertEquals(1f, IconSeatPolicy.brandSeat(BrandMark.BTC).scale)
        // Every chain logo has an explicit seat.
        com.chameleonsi.wallet.ui.screens.ChainLogo.entries.forEach {
            IconSeatPolicy.chainSeat(it)
        }
    }

    @Test fun feedOneRowPerTransaction() {
        val chain = com.chameleonsi.wallet.chains.Chain.BUILT_INS
            .first { it.chainId == 43114L }
        fun entry(item: HistoryItem) =
            com.chameleonsi.wallet.history.FeedEntry(item, chain, null)
        val deduped = com.chameleonsi.wallet.history.ActivityFeed
            .dedupeEntries(
                listOf(
                    entry(leg(value = "0")),
                    entry(leg(value = "100")),
                    entry(leg(hash = "0xdef")),
                ),
            )
        assertEquals(2, deduped.size)
        assertEquals(1, deduped.first().legs.size)
    }

    // audit074 remains: selector slab / Swap panel
    // symmetry + one money header species.

    private fun screen(name: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet/ui/screens")
        val b = File("app/src/main/java/com/chameleonsi/wallet/ui/screens")
        return File(if (a.exists()) a else b, name).readText()
    }

    @Test fun moneySelectorSymmetryTokens() {
        assertEquals(48f, SizeTokens.MoneyHeaderHeight.value)
        assertEquals(68f, SizeTokens.MoneySelectorHeight.value)
        assertEquals(20f, SizeTokens.MoneySelectorRadius.value) // nochips079 smaller brackets
        assertEquals(52f, SizeTokens.MoneySelectorIconDisc.value)
        assertEquals(48f, SizeTokens.MoneyPanelHeaderHeight.value) // swapfrom081 compact header
        assertEquals(24f, SizeTokens.MoneyPanelReservedLine.value)
        // Selector height is exactly icon seat + sm padding
        // top/bottom; radius is the Swap panel radius.
        assertEquals(
            SizeTokens.MoneySelectorIconDisc + Spacing.sm * 2,
            SizeTokens.MoneySelectorHeight,
        )
        assertEquals(
            SizeTokens.SwapCardRadius,
            SizeTokens.MoneySelectorRadius,
        )
        // Every interactive money surface clears 48dp.
        assertTrue(SizeTokens.MoneyHeaderHeight >= SizeTokens.TouchTarget)
        assertTrue(SizeTokens.MoneySelectorHeight >= SizeTokens.TouchTarget)
        assertTrue(
            SizeTokens.MoneyPanelHeaderHeight >= SizeTokens.TouchTarget,
        )
    }

    @Test fun moneyHeaderSpeciesSharedBySendAndSwap() {
        val kit = screen("HouseKit.kt")
        val header = kit.substringAfter("fun HouseMoneyHeader")
            .substringBefore("fun heroFigureStyle")
        assertTrue(header.contains("SizeTokens.MoneyHeaderHeight"))
        assertTrue(header.contains("headlineSmall"))
        assertTrue(header.contains("TextAlign.Center"))
        assertTrue(header.contains("AppIcons.ChevronLeftOutline"))
        assertTrue(header.contains("R.string.common_back"))
        for (f in listOf("Send.kt", "Swap.kt")) {
            val src = screen(f)
            // Main screen + takeover stage, same species.
            assertEquals(
                f, 2, src.split("HouseMoneyHeader(").size - 1,
            )
            assertTrue(f, !src.contains("HouseBigTitleHeader"))
        }
    }

    @Test fun selectorSlabAndSwapPanelsSymmetric() {
        val send = screen("Send.kt")
        val slab = send.substringAfter("fun SendAssetSelector")
            .substringBefore("if (expanded)")
        val swap = screen("Swap.kt")
        val selector = swap.substringAfter("private fun SwapSelectorRow")
            .substringBefore("private fun SwapShortcuts")
        // nochips079: Swap selector bracket shrunk to the
        // 48dp floor; Send slab keeps MoneySelectorHeight.
        assertTrue(slab.contains("SizeTokens.MoneySelectorHeight"))
        assertTrue(selector.contains("SizeTokens.TouchTarget"))
        for (species in listOf(slab, selector)) {
            assertTrue(species.contains("SizeTokens.MoneySelectorRadius"))
            assertTrue(
                species.contains("SizeTokens.MoneySelectorIconDisc"),
            )
            assertTrue(
                species.contains("horizontal = Spacing.lg, vertical = Spacing.sm") ||
                    species.contains("horizontal = Spacing.md, vertical = Spacing.xs"),
            )
            assertTrue(species.contains("AppIcons.ChevronRightOutline"))
            assertTrue(species.contains("SizeTokens.GlyphSmall"))
            assertTrue(species.contains("titleMedium"))
        }
        // Slab ground is the Swap panel ground.
        assertTrue(slab.contains("moneyPanelColor()"))
        assertTrue(swap.contains("moneyPanelColor()"))
        // Both panels reserve the same sub-figure line and
        // share the one panel/header definitions.
        assertEquals(
            2,
            swap.split("SizeTokens.MoneyPanelReservedLine").size - 1,
        )
        assertEquals(
            2, swap.split("SwapPanel {").size - 1,
        )
        // Two call sites + the one shared definition.
        assertEquals(
            3, swap.split("SwapPanelHeader(").size - 1,
        )
    }
}
