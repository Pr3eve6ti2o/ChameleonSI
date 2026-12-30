package com.bawa.wallet.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-AK-10: replacing a forgotten wallet clears its password-off state. */
class RecoveryReplacePasswordOffTest {
    @Test
    fun recovery_replace_clears_password_off_and_wrapped_password() {
        val vm = File("src/main/java/com/bawa/wallet/ui/WalletViewModel.kt").readText()
        val at = vm.indexOf("if (recoveryReplacePending) {")
        assertTrue(at >= 0)
        val block = vm.substring(at, at + 700)
        assertTrue(block.contains(".remove(PASSWORD_WRAP_IV).remove(PASSWORD_WRAP_CT)"))
        assertTrue(block.contains(".putBoolean(PASSWORD_UNLOCK_PREF, true)"))
        assertTrue(block.contains("_passwordUnlockRequired.value = true"))
    }
}
