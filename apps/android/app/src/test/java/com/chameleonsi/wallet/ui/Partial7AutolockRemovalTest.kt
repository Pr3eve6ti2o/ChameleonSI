package com.chameleonsi.wallet.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 25 Dec 2026 ChameleonSI: remove autolock entirely; partial-7
 * re-verify; unified token display. Source pins for wiring
 * only a device renders; live drives carry the rest.
 */
class Partial7AutolockRemovalTest {
    private fun src(relative: String): String {
        val f = listOf(
            File("app/src/main/java/com/chameleonsi/wallet/$relative"),
            File("src/main/java/com/chameleonsi/wallet/$relative"),
        ).first { it.exists() }
        return f.readText()
    }
    private fun mainFile(relative: String): File = listOf(
        File("app/src/main/java/com/chameleonsi/wallet/$relative"),
        File("src/main/java/com/chameleonsi/wallet/$relative"),
    ).firstOrNull { it.exists() } ?: File(relative)

    @Test fun autolockTimerClassGone() {
        assertFalse(mainFile("vault/AutoLock.kt").exists())
    }
    @Test fun noAutolockSettingOrPicker() {
        val settings = src("ui/screens/Settings.kt")
        assertFalse(settings.contains("AutoLockPicker"))
        assertFalse(settings.contains("settings_auto_lock"))
        assertFalse(settings.contains("Lock after inactivity"))
    }
    @Test fun noAutolockSearchEntry() {
        assertFalse(src("ui/GlobalSearchPolicy.kt").contains("settings-autolock"))
        assertFalse(src("ui/SettingsHub.kt").contains("\"auto-lock\""))
    }
    @Test fun manualLockAndPasswordOnOpenRemain() {
        val vm = src("ui/WalletViewModel.kt")
        assertTrue(vm.contains("fun lockNow()"))
        assertTrue(vm.contains("clearLegacyAutoLockPrefs"))
    }
    @Test fun noActivityOrBackgroundLockHooks() {
        val main = src("MainActivity.kt")
        assertFalse(main.contains("onUserActivity"))
        assertFalse(main.contains("onAppBackgrounded"))
        assertFalse(main.contains("dispatchTouchEvent"))
    }
    @Test fun tokenNftTabsExposeSelectedState() {
        val home = src("ui/screens/Portfolio.kt")
        assertTrue(home.contains("selectableGroup()"))
        assertTrue(home.contains(".selectable("))
    }
    @Test fun unifiedTokenAnatomyShared() {
        val anatomy = src("ui/screens/TokenPageAnatomy.kt")
        for (fn in listOf("TokenIdentityRow","TokenPriceHero","TokenActionPills","TokenPositionPanel","TokenChartControls")) {
            assertTrue(fn, anatomy.contains("fun $fn"))
        }
    }
    @Test fun welcomeChoicesBottomAnchoredAtAnyFontScale() {
        val onboarding = src("ui/screens/Onboarding.kt")
        assertTrue(onboarding.contains("AdaptiveLayoutPolicy.welcomeRoomy(")) // ADAPTIVE 25 Dec: policy gate, any font
        assertFalse(onboarding.contains("fontScale <= 1f && lifecycleError"))
    }
    @Test fun tokenPillsAlwaysFourInCeloOrder() {
        val anatomy = src("ui/screens/TokenPageAnatomy.kt")
        val send = anatomy.indexOf("R.string.nav_send")
        val swap = anatomy.indexOf("R.string.nav_swap")
        val receive = anatomy.indexOf("R.string.common_receive")
        assertTrue(send in 0 until swap && swap < receive)
    }
    @Test fun homeCaptionRemovedAndCardBigger() {
        val home = src("ui/screens/Portfolio.kt")
        assertFalse(home.contains("home-balance-label"))
        assertTrue(home.contains("home-balance-card"))
        assertTrue(home.contains("homeChrome.balanceCardMinDp")) // ADAPTIVE: regular tier 112 pinned in AdaptiveHomeTierTest
    }
    @Test fun searchShowsAddedNotChain() {
        val search = src("ui/screens/GlobalSearch.kt")
        assertTrue(search.contains("search_not_added"))
        assertTrue(search.contains("addtoken_added"))
    }
    @Test fun nftNoTitleReserveOrDarkDisc() {
        for (f in listOf("ui/screens/Collectibles.kt","ui/screens/NftMarketplace.kt")) {
            val t = src(f)
            assertFalse(f, t.contains("heightIn(min = titleMinHeight)"))
            assertTrue(f, t.contains("SizeTokens.NftChainBadge")) // 25 Dec: 24dp circular badge
        }
    }
}
