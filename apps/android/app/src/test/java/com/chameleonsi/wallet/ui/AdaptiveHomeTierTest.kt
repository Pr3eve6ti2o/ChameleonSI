package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ADAPTIVE 25 Dec 2026: central usable-height tiers.
 * Nord CE3 (1080x2400, ~411dp wide, usable ~800dp after
 * status/nav/gesture) stays REGULAR at font 1.0 — proven
 * anatomy unmoved — and steps to COMPACT at font 1.3.
 * 360x640 (usable ~532dp) is TIGHT and must show at
 * least two token rows even with the backup banner up
 * (F4: zero rows on 0.10.48). Welcome choices stay
 * bottom-anchored via the policy-owned 62% cap.
 */
class AdaptiveHomeTierTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    @Test
    fun nordCe3RegularAtFont1CompactAtFont13() {
        // 411x914 window, usable ~800 after insets/nav.
        assertEquals(
            AdaptiveLayoutPolicy.HomeTier.REGULAR,
            AdaptiveLayoutPolicy.homeTier(800, 1.0f),
        )
        assertEquals(
            AdaptiveLayoutPolicy.HomeTier.COMPACT,
            AdaptiveLayoutPolicy.homeTier(800, 1.3f),
        )
        // Display-zoom Nord: 360dp wide, usable ~700.
        assertEquals(
            AdaptiveLayoutPolicy.HomeTier.COMPACT,
            AdaptiveLayoutPolicy.homeTier(700, 1.0f),
        )
        // Regular chrome is the shipped anatomy, except
        // FIX1226-C: compact backup banner at every tier
        // (stacked form was ~35% of a short viewport).
        val regular = AdaptiveLayoutPolicy.homeChrome(
            AdaptiveLayoutPolicy.HomeTier.REGULAR,
        )
        assertEquals(112, regular.balanceCardMinDp)
        assertTrue(regular.bannerCompact)
        assertFalse(regular.quickTileCompact)
    }

    @Test
    fun small360x640ShowsAtLeastTwoRowsWithBanner() {
        assertEquals(
            AdaptiveLayoutPolicy.HomeTier.TIGHT,
            AdaptiveLayoutPolicy.homeTier(532, 1.0f),
        )
        assertTrue(
            "360x640 usable 532 must show >=2 rows with banner",
            AdaptiveLayoutPolicy.homeRowsVisible(532, 1.0f) >= 2,
        )
        // Budget proof: chrome + 2 pitches + list padding
        // fits the usable height with headroom.
        val tight = AdaptiveLayoutPolicy.homeChrome(
            AdaptiveLayoutPolicy.HomeTier.TIGHT,
        )
        assertTrue(
            tight.chromeBudgetDp +
                2 * AdaptiveLayoutPolicy.HOME_ROW_PITCH_DP + 16 <= 532,
        )
        // Nord font 1.3 (compact) also keeps >=2 rows.
        assertTrue(AdaptiveLayoutPolicy.homeRowsVisible(800, 1.3f) >= 2)
        // Landscape / split-screen usable ~300: tight tier,
        // rows may be zero under a banner — honest model,
        // list scrolls; chrome never exceeds usable by
        // more than the banner slot.
        assertEquals(
            AdaptiveLayoutPolicy.HomeTier.TIGHT,
            AdaptiveLayoutPolicy.homeTier(300, 1.0f),
        )
    }

    @Test
    fun heightAndWidthClassesMirrorMaterial() {
        assertEquals(
            AdaptiveLayoutPolicy.HeightClass.COMPACT,
            AdaptiveLayoutPolicy.heightClass(411),
        )
        assertEquals(
            AdaptiveLayoutPolicy.HeightClass.MEDIUM,
            AdaptiveLayoutPolicy.heightClass(640),
        )
        assertEquals(
            AdaptiveLayoutPolicy.HeightClass.MEDIUM,
            AdaptiveLayoutPolicy.heightClass(914 - 24),
        )
        assertEquals(
            AdaptiveLayoutPolicy.HeightClass.EXPANDED,
            AdaptiveLayoutPolicy.heightClass(900),
        )
        assertTrue(AdaptiveLayoutPolicy.isNarrowWidth(320))
        assertFalse(AdaptiveLayoutPolicy.isNarrowWidth(360))
        assertFalse(AdaptiveLayoutPolicy.isNarrowWidth(411))
    }

    @Test
    fun tabsShareRowAt360Font13StackOnlyWhenNarrowLargeFont() {
        // Content width = window - 32dp page margins.
        assertFalse(AdaptiveLayoutPolicy.homeTabsStacked(328, 1.0f))
        assertFalse(AdaptiveLayoutPolicy.homeTabsStacked(328, 1.3f))
        assertFalse(AdaptiveLayoutPolicy.homeTabsStacked(379, 1.3f))
        // 320dp window at font 2.0: labels would ellipsise.
        assertTrue(AdaptiveLayoutPolicy.homeTabsStacked(288, 2.0f))
        assertTrue(AdaptiveLayoutPolicy.homeTabsStacked(288, 1.3f))
    }

    @Test
    fun welcomeBottomAnchoredAnyHeight() {
        assertTrue(AdaptiveLayoutPolicy.welcomeRoomy(800, false))
        assertFalse(AdaptiveLayoutPolicy.welcomeRoomy(532, false))
        assertFalse(AdaptiveLayoutPolicy.welcomeRoomy(800, true))
        // Choices natural ~296dp: capped at 62% on short
        // usable heights, hero keeps the rest, so the
        // block's bottom is the screen bottom by
        // construction (weighted hero above it).
        assertEquals(296, AdaptiveLayoutPolicy.welcomeChoicesDp(800, 296))
        assertEquals(329, AdaptiveLayoutPolicy.welcomeChoicesDp(532, 450))
        assertTrue(
            AdaptiveLayoutPolicy.welcomeChoicesDp(400, 450) <= 248,
        )
    }

    @Test
    fun compactBannerKeepsWarningAndFullLineUnchanged() {
        assertTrue(
            BackupReminderPolicy.compactLine(
                BackupReminderPolicy.Level.GENTLE,
            ).contains("not backed up"),
        )
        assertTrue(
            BackupReminderPolicy.compactLine(
                BackupReminderPolicy.Level.URGENT,
            ).contains("funds at risk"),
        )
        // Regular-tier full consequence sentence untouched.
        assertTrue(
            BackupReminderPolicy.line(
                BackupReminderPolicy.Level.GENTLE,
            ).contains("can't be recovered"),
        )
    }

    @Test
    fun homeWiringReadsCentralPolicy() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("AdaptiveLayoutPolicy.homeTier("))
        assertTrue(portfolio.contains("homeChrome.bannerCompact"))
        assertTrue(portfolio.contains("AdaptiveLayoutPolicy.homeTabsStacked("))
        assertTrue(portfolio.contains("QuickTileMode.TIGHT"))
        val onboarding = read("ui/screens/Onboarding.kt")
        assertTrue(onboarding.contains("AdaptiveLayoutPolicy.welcomeRoomy("))
        assertTrue(
            onboarding.contains("WELCOME_CHOICES_MAX_FRACTION"),
        )
    }
}
