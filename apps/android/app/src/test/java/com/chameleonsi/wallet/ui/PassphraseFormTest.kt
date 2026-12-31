package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.engine.PassphraseForm
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PassphraseFormTest {
    private val composed = "caf\u00e9"
    private val decomposed = "cafe\u0301"

    @Test
    fun new_wallets_store_the_standard_form() {
        assertEquals(decomposed, PassphraseForm.forStorage(composed, olderAndroid = false))
        assertEquals(decomposed, PassphraseForm.forStorage(decomposed, olderAndroid = false))
        assertEquals("Plain word ", PassphraseForm.forStorage("Plain word ", olderAndroid = false))
    }

    @Test
    fun older_form_keeps_the_exact_text() {
        assertEquals(composed, PassphraseForm.forStorage(composed, olderAndroid = true))
        assertTrue(PassphraseForm.differs(composed))
        assertFalse(PassphraseForm.differs(decomposed))
    }

    @Test
    fun wallet_creation_normalises_but_derivation_does_not() {
        val vm = File("src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt").readText()
        assertTrue(vm.contains(".forStorage(passphrase, olderExtraWordForm)"))
        val engine = File("src/main/java/com/chameleonsi/wallet/engine/KeyEngine.kt").readText()
        assertTrue(engine.contains("HDWallet(mnemonic.mnemonic, mnemonic.passphrase)"))
    }
}
