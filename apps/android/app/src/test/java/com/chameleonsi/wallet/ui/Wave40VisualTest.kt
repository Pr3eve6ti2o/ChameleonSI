package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wave40 visual (mega 18h, floor 06:27 IST 20 Dec 2026):
 * Receive/LearnLiveUi/Send/Onboarding/NonEvm
 * identity-row top-align + explicit uncapped.
 * Homepage default + frozen + strings untouched, no
 * new strings, autoroutes files untouched.
 * Visual proof: Wave40CaptureTest wave40-*.
 */
class Wave40VisualTest {
    private fun read(rel: String): String {
        val a = File("src/main/java/com/chameleonsi/wallet/$rel")
        val b = File("app/src/main/java/com/chameleonsi/wallet/$rel")
        return (if (a.exists()) a else b).readText()
    }
    private fun screen(name: String) = read("ui/screens/$name")
    @Test fun receiveAlign() {
        val a = screen("Receive.kt")
        assertFalse(a.contains("ChevronRightOutline"))
        assertTrue(a.contains("settle glyph/verb align"))
        assertFalse(a.contains("fold label/chevron align")) // fix1224 item 9: folds removed 24 Dec
        assertTrue(a.contains("receive-network-chip"))
        assertTrue(a.contains("target.name"))
        assertTrue(a.contains("settle verb uncapped"))
        assertTrue(a.contains("fontScale > 1.15f"))
    }
    @Test fun learnAlign() {
        val a = screen("LearnLiveUi.kt")
        assertTrue(a.contains("header/Search align"))
        assertTrue(a.contains("skeleton thumb align"))
        assertTrue(a.contains("search/refresh align"))
        assertTrue(a.contains("updated stamp disclosure uncapped"))
        // fix1224 item 12: only the floating Source pill
        // row centres vertically; header/rows stay Top-gated.
        assertEquals(1, a.split(
            "verticalAlignment = Alignment.CenterVertically").size - 1)
    }
    @Test fun sendAlign() {
        val a = screen("Send.kt")
        assertTrue(a.contains("simulation label/verdict align"))
        assertTrue(a.contains("network label/name align"))
        assertTrue(a.contains("contact disc/name align"))
        assertTrue(a.contains("SendFeeLine(")) // Fix1224 P3 24 Dec 2026: fee component, review row
        assertTrue(a.contains("SendFeeLine("))
        assertTrue(a.contains("approx money uncapped"))
        assertTrue(a.contains("fontScale > 1.15f"))
    }
    @Test fun onboardingAlign() {
        val a = screen("Onboarding.kt")
        assertTrue(a.contains("watch doorway align"))
        assertTrue(a.contains("progress step/stage align"))
        assertTrue(a.contains("watch title identity uncapped"))
        assertTrue(a.contains("view-only badge disclosure uncapped"))
        assertTrue(a.contains("ack safety disclosure uncapped"))
        // BH-022 strength meter row is the one centred row.
        assertTrue(a.contains("password-strength"))
    }
    @Test fun nonEvmAlignAndAutoroutesUntouched() {
        val a = screen("NonEvm.kt")
        assertTrue(a.contains("header disc/name align"))
        // fix1224: price/pill + segment/mode anatomy in
        // TokenPageAnatomy (one row species each).
        val anatomy = screen("TokenPageAnatomy.kt")
        assertTrue(anatomy.contains("fun TokenPriceHero("))
        assertTrue(anatomy.contains("fun TokenChartControls("))
        assertTrue(a.contains("bonding label/figure align"))
        assertTrue(anatomy.contains("maxLines = 2"))
        assertTrue(a.contains("status disclosure uncapped"))
        assertTrue(a.contains("fontScale > 1.15f"))
        assertTrue(screen("HouseKit.kt")
            .contains("titleMaxLines: Int = 2"))
        for (f in listOf("Swap.kt", "Activity.kt",
            "SolanaExtras.kt", "NonEvmHistory.kt",
            "SwapPickerSheet.kt", "Portfolio.kt",
            "Defense.kt")) {
            assertFalse(f, screen(f).contains("Wave40"))
        }
        assertFalse(read("ui/WalletViewModel.kt")
            .contains("Wave40"))
    }
}
