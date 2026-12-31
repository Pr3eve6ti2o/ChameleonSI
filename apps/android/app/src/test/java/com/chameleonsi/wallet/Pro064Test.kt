package com.chameleonsi.wallet

import com.chameleonsi.wallet.tokens.BundledTokenIcons
import com.chameleonsi.wallet.ui.AssetFamily
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.10.64: verified only pre-add, no chain arrows/white ring, icon identity, pro copy. */
class Pro064Test {
    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }
    private fun read(rel: String) = File(root(), rel).readText()

    @Test fun familyIconIdentityNeverCrossPairs() {
        assertEquals(AssetFamily.IconIdentity("BTC", -1L, null), AssetFamily.iconIdentityForFamily("BTC"))
        val usdc = AssetFamily.iconIdentityForFamily("USDC")!!
        assertEquals(1L, usdc.chainId); assertTrue(usdc.contract!!.startsWith("0xA0b8"))
        val usdt = AssetFamily.iconIdentityForFamily("USDT")!!
        assertEquals(1L, usdt.chainId); assertTrue(usdt.contract != null)
        assertEquals(-2L, AssetFamily.iconIdentityForFamily("SOL")!!.chainId)
        assertNull(AssetFamily.iconIdentityForFamily("NOPE"))
    }

    @Test fun nativeStableFamilyMarks() {
        assertEquals(BundledTokenIcons.TokenFamily.USDC, BundledTokenIcons.familyFor(5042L, null))
        assertEquals(BundledTokenIcons.TokenFamily.USDC, BundledTokenIcons.familyFor(-16L, null))
        assertEquals(BundledTokenIcons.TokenFamily.USDT, BundledTokenIcons.familyFor(988L, null))
        assertNull(BundledTokenIcons.familyFor(1L, "0x0000000000000000000000000000000000000001"))
    }

    @Test fun verifiedOnlyAddingOrNotAdded() {
        assertTrue(read("ui/screens/AddToken.kt").contains("alreadyAdded == false &&"))
        val search = read("ui/screens/GlobalSearch.kt")
        assertTrue(search.contains("verified = !familyAdded"))
        assertTrue(search.contains("record.registryVerified && !record.added"))
        for (f in listOf("Receive.kt", "Send.kt", "SwapPickerSheet.kt", "HouseKit.kt")) {
            assertFalse(f, read("ui/screens/$f").contains("VerifiedTag()"))
        }
    }

    @Test fun noWhiteBadgeRingOrChainArrows() {
        val widgets = read("ui/screens/Widgets.kt")
        val badge = widgets.substringAfter("fun TokenIconWithBadge").substringBefore("fun VerifiedTag")
        assertFalse(badge.contains("background(MaterialTheme.colorScheme.surface)"))
        assertFalse(badge.contains("RingStroke"))
        val portfolio = read("ui/screens/Portfolio.kt")
        val unified = portfolio.substringAfter("HouseSectionLabel(stringResource(R.string.portfolio_across_networks))")
            .substringBefore("val unifiedStats")
        assertFalse(unified.contains("ChevronRightOutline"))
    }

    @Test fun proCopyNoBeginnerGuides() {
        // Superseded 0.10.65: bundled articles removed,
        // Learn is real live articles named Learn only.
        assertFalse(
            java.io.File(
                "app/src/main/java/com/chameleonsi/wallet/" +
                    "discover/LearnArticles.kt",
            ).exists(),
        )
    }
}
