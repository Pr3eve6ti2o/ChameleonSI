package com.chameleonsi.wallet.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** ChameleonSI 25 Dec 2026: Allow screenshots toggle, OFF by
 *  default; phrase/unlock secure regardless. */
class ScreenProtectionPolicyTest {

    @Test
    fun defaultOffEverySurfaceSecure() {
        for (surface in AppSurface.entries) {
            assertTrue("$surface", ScreenProtectionPolicy.flagSecure(surface))
            assertTrue("$surface", ScreenProtectionPolicy.flagSecure(surface, false))
        }
        assertTrue(ScreenProtectionPolicy.windowFlagSecure())
        assertFalse(MiniFeatures().allowScreenshots)
        assertEquals("mini_allow_screenshots", MiniFeaturesPolicy.KEY_ALLOW_SCREENSHOTS)
    }

    @Test
    fun toggleOnClearsOrdinaryOnly() {
        assertFalse(ScreenProtectionPolicy.flagSecure(AppSurface.WALLET, true))
        assertFalse(ScreenProtectionPolicy.flagSecure(AppSurface.OVERLAY, true))
        assertTrue(ScreenProtectionPolicy.flagSecure(AppSurface.ONBOARDING, true))
        assertTrue(ScreenProtectionPolicy.flagSecure(AppSurface.UNLOCK, true))
        assertFalse(ScreenProtectionPolicy.windowFlagSecure(allowScreenshots = true))
    }

    @Test
    fun sensitiveVisibleForcesSecureEvenWhenAllowed() {
        assertTrue(
            ScreenProtectionPolicy.windowFlagSecure(
                allowScreenshots = true, sensitiveVisible = true,
            ),
        )
    }

    @Test
    fun theSurfaceSetIsTheClosedFour() {
        assertEquals(
            listOf("ONBOARDING", "UNLOCK", "WALLET", "OVERLAY"),
            AppSurface.entries.map { it.name },
        )
    }

    @Test
    fun theSettingsStatementNamesTheConsequence() {
        assertTrue(ScreenProtectionPolicy.SETTINGS_LINE.contains("blocked by default"))
        assertTrue(ScreenProtectionPolicy.SETTINGS_LINE.contains("Privacy"))
        assertTrue(ScreenProtectionPolicy.SETTINGS_LINE.contains("recovery phrase"))
    }
}
