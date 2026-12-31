package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 26 Dec 2026 phone verdict: "create and import wallet is
 * still at middle and not in bottom" (0.10.57, CE3 bounds:
 * Create button top ~72.6%, Import ~79.9%, hero title
 * centred ~43%). Trust 8.41.2 Welcome at the same geometry:
 * Create top ~76.9%, Import ~84.4%, art/headline directly
 * above the buttons. Fix: Welcome hero content anchors to
 * the bottom of its field and the choices block compacts
 * (top pad + Watch row + page bottom pad) so Create/Import
 * drop into bottom thumb reach at every geometry/font —
 * the weighted hero + 62% choices cap already guarantee
 * the block itself stays bottom-anchored.
 */
class WelcomeBottomAnchorTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    @Test
    fun welcomeHeroBottomAlignedChoicesCompact() {
        val src = File(root(), "ui/screens/Onboarding.kt").readText()
        assertTrue(
            "Welcome hero must bottom-align its content",
            src.contains("contentAlignment = Alignment.BottomCenter"),
        )
        assertTrue(
            "DoorwayHero alignment must be a parameter " +
                "(Unlock/Ready keep centred default)",
            src.contains("contentAlignment: Alignment = Alignment.Center"),
        )
        assertTrue(
            "choices top pad compacted",
            src.contains(".padding(top = Spacing.sm)"),
        )
        assertTrue(
            "Watch row vertical pad compacted",
            src.contains(
                "Modifier.padding(horizontal = Spacing.lg, vertical = Spacing.sm)",
            ),
        )
        // Bottom anchoring machinery stays: weighted hero +
        // policy cap, so short heights/fonts scroll inside
        // the cap instead of pushing choices to the middle.
        assertTrue(src.contains("Modifier.weight(1f)"))
        assertTrue(src.contains("WELCOME_CHOICES_MAX_FRACTION"))
    }
}
