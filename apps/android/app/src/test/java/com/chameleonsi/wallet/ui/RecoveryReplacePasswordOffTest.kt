package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-AK-10: replacing a forgotten wallet clears its password-off state. */
class RecoveryReplacePasswordOffTest {
    private val vm =
        File("src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt").readText()

    @Test
    fun recovery_replace_clears_password_off_and_wrapped_password() {
        val at = vm.indexOf("if (recoveryReplacePending) {")
        assertTrue(at >= 0)
        val block = vm.substring(at, at + 900)
        // Fail closed, and clear before the old vault goes.
        assertTrue(block.contains("check(clearPasswordOffState())"))
        assertTrue(
            block.indexOf("clearPasswordOffState()") <
                block.indexOf("vaultFile.delete()"),
        )
    }

    @Test
    fun clear_password_off_removes_wrap_key_and_verifies() {
        val at = vm.indexOf("private fun clearPasswordOffState()")
        assertTrue(at >= 0)
        val block = vm.substring(at, at + 1600)
        assertTrue(block.contains(".remove(PASSWORD_WRAP_IV).remove(PASSWORD_WRAP_CT)"))
        assertTrue(block.contains(".putBoolean(PASSWORD_UNLOCK_PREF, true).commit()"))
        // Both the current and pre-rebrand wrap aliases are
        // deleted (loop over the pair), then verified gone.
        assertTrue(block.contains("LEGACY_PASSWORD_WRAP_ALIAS"))
        assertTrue(block.contains("deleteEntry(alias)"))
        assertTrue(block.contains("_passwordUnlockRequired.value = true"))
    }
}
