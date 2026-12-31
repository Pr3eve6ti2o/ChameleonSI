package com.chameleonsi.wallet.vault

import com.chameleonsi.wallet.vault.DeviceKeyPolicy.NewVaultKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DeviceKeyPolicyTest {
    @Test
    fun a_new_vault_never_reuses_a_live_pin_capable_key() {
        assertEquals(
            NewVaultKey.REPLACE_AFTER_PERSIST,
            DeviceKeyPolicy.forNewVault(exists = true, dead = false, allowsDeviceCredential = true),
        )
        assertEquals(NewVaultKey.USE_CURRENT, DeviceKeyPolicy.forNewVault(false, false, false))
        assertEquals(NewVaultKey.USE_CURRENT, DeviceKeyPolicy.forNewVault(true, false, false))
        // Dead: wrapCipher regenerates it.
        assertEquals(NewVaultKey.USE_CURRENT, DeviceKeyPolicy.forNewVault(true, true, true))
    }

    /** Keystore calls cannot run on the JVM, so the wiring is pinned from source. */
    @Test
    fun keystore_wiring_source_pins() {
        fun src(p: String) = File("src/main/java/com/chameleonsi/wallet/$p").readText()
        val main = src("MainActivity.kt")
        assertTrue(main.contains("keystoreProvider.wrapCipherForNewVault()"))
        assertTrue(main.contains("keystoreProvider.proofCipher()"))
        assertTrue(src("ui/AppRoot.kt").contains("StepUpChallengeDialog(vm, onRequestBiometricProof)"))
        val provider = src("vault/AndroidKeystoreProvider.kt")
        assertTrue(provider.contains("catch (e: KeyPermanentlyInvalidatedException) {\n            // A dead key"))
        assertTrue(src("ui/WalletViewModel.kt").contains("provider.deleteCurrentKeyIfDead()"))
    }
}
