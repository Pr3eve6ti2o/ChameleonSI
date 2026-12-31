package com.chameleonsi.wallet.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.10.60 remains batch B: Settings duplicates, the
 * fingerprint-off state/path, and More/Settings
 * organisation grammar. Policy truth tables plus source
 * pins in the house style, so a duplicate home or a
 * second disclosure cannot creep back unnoticed.
 */
class SettingsMoreOrganisationTest {

    private fun read(path: String): String {
        val roots = listOf(
            File("app/src/main/java/com/chameleonsi/wallet"),
            File("src/main/java/com/chameleonsi/wallet"),
            File("../app/src/main/java/com/chameleonsi/wallet"),
        )
        return File(roots.first { it.isDirectory }, path).readText()
    }

    private val settings get() = read("ui/screens/Settings.kt")
    private val more get() = read("ui/screens/More.kt")

    @Test
    fun fingerprintStateTruthTable() {
        assertEquals(
            FingerprintUnlockState.ON,
            FingerprintUnlockPolicy.state(enrolled = true, biometricAvailable = true),
        )
        assertEquals(
            FingerprintUnlockState.ON_UNAVAILABLE,
            FingerprintUnlockPolicy.state(enrolled = true, biometricAvailable = false),
        )
        assertEquals(
            FingerprintUnlockState.OFF,
            FingerprintUnlockPolicy.state(enrolled = false, biometricAvailable = true),
        )
        assertEquals(
            FingerprintUnlockState.UNAVAILABLE,
            FingerprintUnlockPolicy.state(enrolled = false, biometricAvailable = false),
        )
    }

    @Test
    fun fingerprintTurnOnOnlyWhereItCanFinish() {
        // The form shows only off + prompt can run. Enrolled
        // (either availability) and unavailable get no form:
        // a re-seal needs a prompt the device cannot run, and
        // there is no turn-off path to offer instead.
        assertTrue(FingerprintUnlockPolicy.canTurnOn(FingerprintUnlockState.OFF))
        for (state in FingerprintUnlockState.entries - FingerprintUnlockState.OFF) {
            assertFalse(state.name, FingerprintUnlockPolicy.canTurnOn(state))
        }
        // Only ON may claim fingerprint unlock works today.
        assertTrue(FingerprintUnlockPolicy.claimsUsable(FingerprintUnlockState.ON))
        for (state in FingerprintUnlockState.entries - FingerprintUnlockState.ON) {
            assertFalse(state.name, FingerprintUnlockPolicy.claimsUsable(state))
        }
    }

    @Test
    fun fingerprintSectionNamesPasswordOff() {
        assertTrue(FingerprintUnlockPolicy.passwordOffNoteNeeded(false))
        assertFalse(FingerprintUnlockPolicy.passwordOffNoteNeeded(true))
        // The section reads the same flow More's switch edits
        // and shows the password-off consequence beside the
        // fingerprint state.
        assertTrue(settings.contains("vm.passwordUnlockRequired.collectAsState()"))
        assertTrue(settings.contains("\"fingerprint-password-off-note\""))
        assertTrue(settings.contains("R.string.more_password_off_body"))
    }

    @Test
    fun fingerprintPathIsSinglePromptAndPlainCopy() {
        // Busy guard: field and button stand down while the
        // system prompt is open, so prompts cannot stack.
        assertTrue(settings.contains("fingerprintBusy"))
        assertTrue(settings.contains("enabled = !fingerprintBusy"))
        assertTrue(settings.contains("working = fingerprintBusy"))
        // Wrong password here is not the phrase-reveal line.
        val fingerprint = settings
            .substringAfter("settings_fingerprint_unlock")
            .substringBefore("settings_privacy")
        assertTrue(fingerprint.contains("R.string.more_wrong_password_try_again"))
        assertFalse(fingerprint.contains("settings_wrong_password_phrase_hidden"))
        // The outcome announces itself.
        assertTrue(fingerprint.contains("LiveRegionMode.Assertive"))
    }

    @Test
    fun hubPolicyMatchesRenderedRows() {
        // Every policy key renders exactly one hub row, and
        // no wallet destination renders as a hub row.
        for (key in SettingsHubPolicy.HUB_KEYS) {
            assertEquals(
                key,
                1,
                Regex("\"settings-hub-$key\"").findAll(settings).count(),
            )
        }
        for (key in listOf("accounts", "approvals", "discover", "contacts")) {
            assertFalse(key, settings.contains("\"settings-hub-$key\""))
        }
        // Adjacent hub discs differ, Lock included: Advanced
        // is Palette[0], Lock must not repeat it. Slice the
        // Lock row itself — Advanced's discColor follows its
        // testTag in the same call, so slicing from the tag
        // would read Advanced's own disc as Lock's.
        val advanced = settings.substringAfter("\"settings-hub-advanced\"")
            .substringBefore("\"settings-lock\"")
        assertTrue(advanced.contains("Palette[0]"))
        val lock = settings.substringBefore("\"settings-lock\"")
            .substringAfterLast("SettingsHubRow(")
        assertTrue(lock.contains("Palette[3]"))
        assertFalse(lock.contains("Palette[0]"))
    }

    @Test
    fun noDuplicateContactsDoorOrConnectionDisclosure() {
        // More > Contacts is the one full-list home; the
        // Settings address book carries no door to it above
        // its own list.
        assertFalse(settings.contains("settings-open-contacts"))
        // One "How your connection is used" expander, both
        // notes preserved inside it.
        assertEquals(
            1,
            Regex("settings_how_your_connection_is_used")
                .findAll(settings).count(),
        )
        assertTrue(settings.contains("R.string.settings_network_trust_note"))
        assertTrue(settings.contains("R.string.settings_rpc_connection_note"))
        // Dead override-catalogue state stays removed.
        assertFalse(settings.contains("expandedChainId"))
    }

    @Test
    fun moreGroupsShareOneGrammar() {
        // Adjacent More discs differ (Settings/Additional
        // were both SLATE).
        val tints = Regex("HubTint\\.(\\w+)").findAll(more)
            .map { it.groupValues[1] }.toList()
        assertTrue(tints.size >= 8)
        for (i in 1 until tints.size) {
            assertTrue(
                "adjacent discs $i: ${tints[i - 1]} then ${tints[i]}",
                tints[i] != tints[i - 1],
            )
        }
        // Password row is the Security group's last row: no
        // divider duplicating the next section label.
        val passwordRow = more.substringAfter("more-password-unlock")
        assertTrue(passwordRow.substringBefore(") { on ->").contains("divider = false") ||
            more.substringBefore("more-password-unlock")
                .substringAfterLast("DefenseToggleRow(").contains("divider = false"))
    }

    @Test
    fun morePasswordDialogClosesClean() {
        // One close path clears password and error on every
        // exit, error clears on edit, empty cannot submit.
        assertTrue(more.contains("fun closeDialog()"))
        assertTrue(more.contains("onDismissRequest = { closeDialog() }"))
        assertTrue(more.contains("onValueChange = { password = it; error = null }"))
        assertTrue(more.contains("enabled = password.isNotEmpty()"))
    }

    @Test
    fun passwordPrimariesDisabledWhileEmpty() {
        // One grammar across Security's password forms and
        // the fingerprint form.
        assertTrue(settings.contains("enabled = backupPassword.isNotEmpty()"))
        assertTrue(settings.contains("enabled = revealPassword.isNotEmpty()"))
        assertTrue(settings.contains("enabled = currentPassword.isNotEmpty()"))
        assertTrue(settings.contains("enabled = fingerprintPassword.isNotEmpty()"))
    }
}
