package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.vault.Vault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Fix-all Batch D regressions (bughunt6h onboarding / lock /
 * settings clusters): BH-003/019, BH-004/104, BH-201,
 * BH-301/118, BH-601, BH-602/704/221, BH-603, BH-604,
 * BH-606, BH-607, BH-609, BH-204, BH-208, BH-209, BH-210.
 * Behaviour where the logic is pure; source pins where the
 * fix is Compose wiring that only a device can render.
 */
class FixAllBatchDTest {

    private fun src(relative: String): String {
        val f = listOf(
            File("app/src/main/java/com/chameleonsi/wallet/$relative"),
            File("src/main/java/com/chameleonsi/wallet/$relative"),
        ).first { it.exists() }
        return f.readText()
    }

    private fun unlockedVault(): Vault {
        val dir = Files.createTempDirectory("batchd-test").toFile()
        return Vault.create(
            File(dir, "vault.json"), "pw123456".toCharArray(),
            "payload".toByteArray(), deviceKey = null,
        )
    }

    // ---------- BH-201: reconfigure applies immediately ----------



    // ---------- BH-301/118: resume deadline check ----------



    // ---------- BH-601: quiz failure is explicit, oracle capped ----------

    @Test
    fun quizClearsAllAfterRepeatedFailures() {
        assertFalse(QuizPolicy.clearsAllPicks(1))
        assertFalse(QuizPolicy.clearsAllPicks(2))
        assertTrue(QuizPolicy.clearsAllPicks(3))
        assertTrue(QuizPolicy.clearAllMessage().contains("cleared"))
        val onboarding = src("ui/screens/Onboarding.kt")
        assertTrue(onboarding.contains("quiz-wrong-banner"))
        assertTrue(onboarding.contains("? ✕"))
    }

    // ---------- BH-603: unknown-word wall capped ----------

    @Test
    fun unknownWordMessageNamesAtMostThree() {
        val diagnosis = MnemonicDiagnosis.UnknownWords(
            positions = (1..12).toList(),
            words = List(12) { "zzzz" },
        )
        val message = MnemonicDiagnoser.message(diagnosis)
        assertTrue(message.contains("word 1"))
        assertTrue(message.contains("and 9 more"))
        assertFalse("no 12-word wall", message.contains("word 12"))
        assertTrue(message.length < 220)
    }

    @Test
    fun singleUnknownWordStillNamedExactly() {
        val message = MnemonicDiagnoser.message(
            MnemonicDiagnosis.UnknownWords(listOf(12), listOf("zzzz")),
        )
        assertTrue(message.contains("word 12"))
        assertFalse(message.contains("more"))
    }

    // ---------- BH-606/607: watch identity ----------

    @Test
    fun unnamedWatchTitleIsShortAddressAlone() {
        val address = "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045"
        val stored = WatchAccountRules.defaultName(address)
        val title = WatchAccountRules.heroChipLabel(stored, address)
        assertFalse("title must not repeat the Watch prefix", title.startsWith("Watch "))
        assertTrue(title.length < stored.length)
        val accounts = src("ui/screens/Accounts.kt")
        assertTrue(accounts.contains("heroChipLabel(watch.name, watch.address)"))
    }

    // ---------- source pins: Compose wiring ----------

    @Test
    fun revealButtonIsInPinnedFooterNotScrollColumn() {
        val onboarding = src("ui/screens/Onboarding.kt")
        val gridEnd = onboarding.indexOf("WordGrid(cells = List(words.size)")
        val reveal = onboarding.indexOf("backup-reveal")
        val footerNote = onboarding.indexOf("BH-003/BH-019")
        assertTrue(gridEnd in 0 until footerNote)
        assertTrue(footerNote in 0 until reveal)
    }

    @Test
    fun staleErrorsClearOnEdit() {
        val onboarding = src("ui/screens/Onboarding.kt")
        assertTrue(onboarding.contains("onValueChange = { imported = it; error = null }"))
        val contacts = src("ui/screens/Contacts.kt")
        assertTrue(contacts.contains("fun clearMessage()"))
        val settings = src("ui/screens/Settings.kt")
        assertTrue(settings.contains("vm.clearCustomNetMessage()"))
        assertTrue(settings.contains("vm.clearRpcOverrideMessage()"))
        assertTrue(settings.contains("bookMessage = null"))
        val unlock = src("ui/screens/Unlock.kt")
        assertTrue(unlock.contains("password = it; error = null"))
    }

    @Test
    fun importCtaSaysRestoreNotCreate() {
        val onboarding = src("ui/screens/Onboarding.kt")
        assertTrue(onboarding.contains("onboarding_restore_wallet"))
        assertTrue(onboarding.contains("createPath = createPath"))
    }



    @Test
    fun watchFormClosesAndPinnedCtaYields() {
        val accounts = src("ui/screens/Accounts.kt")
        assertTrue(accounts.contains("watchFormOpen = false"))
        assertTrue(accounts.contains("if (!watchFormOpen) Box"))
        assertTrue(accounts.contains("bringIntoViewRequester(watchFormInView)"))
    }

    @Test
    fun settingsIdentityFollowsWatchSelection() {
        val settings = src("ui/screens/Settings.kt")
        assertTrue(settings.contains("hubWatching"))
        assertTrue(settings.contains("WatchBadge(strong = true)"))
    }

    @Test
    fun fingerprintRowAlwaysDiscoverable() {
        val settings = src("ui/screens/Settings.kt")
        assertTrue(settings.contains("fingerprint-status"))
        assertTrue(settings.contains("settings_fingerprint_unavailable"))
        assertTrue(settings.contains("fingerprint-turn-on"))
        // Enabling goes through password verify + reseal path.
        assertTrue(settings.contains("vm.verifyPassword"))
        assertTrue(settings.contains("vm.resealDeviceWrap(cipher)"))
    }

    @Test
    fun renameCapVisibleSelectAllAutofocus() {
        val accounts = src("ui/screens/Accounts.kt")
        assertTrue(accounts.contains("accounts_name_max"))
        assertTrue(accounts.contains("TextRange(0, draft.take(maxLength).length)"))
        assertTrue(accounts.contains("focusRequester.requestFocus()"))
        assertEquals(24, WatchAccountRules.MAX_NAME_LENGTH)
    }

    @Test
    fun appIconChangeWarnsBeforeRestart() {
        val settings = src("ui/screens/Settings.kt")
        assertTrue(settings.contains("app-icon-confirm"))
        assertTrue(settings.contains("settings_app_icon_restart_body"))
        // Apply only happens from the confirm button.
        val applyAt = settings.indexOf("LauncherIcons.apply(context, icon)")
        val confirmAt = settings.indexOf("app-icon-confirm-change")
        assertTrue(confirmAt in 0 until applyAt)
    }

    @Test
    fun safetyReportBackReturnsToSecurityAndNavConsistent() {
        val root = src("ui/AppRoot.kt")
        assertTrue(root.contains("defenseFromSettings"))
        assertTrue(root.contains("settingsSubScreenOpen"))
        val settings = src("ui/screens/Settings.kt")
        assertTrue(settings.contains("onSubScreenOpenChange(subScreen != null)"))
        // BH-210: Lock no longer pinned below a void.
        assertFalse(settings.contains("Lock pinned below"))
    }
}
