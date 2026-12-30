package com.bawa.wallet.vault

/** Which Keystore key a new vault's device wrap may use. */
object DeviceKeyPolicy {
    enum class NewVaultKey {
        /** No key yet, a dead key (regenerated on use) or a biometric-only one. */
        USE_CURRENT,

        /** A live PIN-capable key: a new alias, retired only after persist. */
        REPLACE_AFTER_PERSIST,
    }

    fun forNewVault(exists: Boolean, dead: Boolean, allowsDeviceCredential: Boolean): NewVaultKey =
        if (exists && !dead && allowsDeviceCredential) {
            NewVaultKey.REPLACE_AFTER_PERSIST
        } else {
            NewVaultKey.USE_CURRENT
        }
}
