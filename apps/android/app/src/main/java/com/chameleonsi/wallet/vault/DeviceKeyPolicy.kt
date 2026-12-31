package com.chameleonsi.wallet.vault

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

    /** What a successful password unlock does about the device key. */
    enum class AfterPasswordUnlock {
        /** Nothing: no wrap, or a healthy biometric-only key. */
        NONE,

        /** Live PIN-capable key: offer the one-tap re-seal update. */
        OFFER_RESEAL,

        /**
         * N-AK-11: the key was killed by a biometric enrolment
         * change (Android 8–10 keys are invalidated the same way,
         * and below API 30 there is no biometric-strong-only key
         * type to migrate to). Clear the dead wrap AND offer the
         * re-seal in the same unlock, so fingerprint unlock is
         * restored with one check instead of silently staying
         * off until the user finds the Settings toggle.
         */
        CLEAR_AND_OFFER_RESEAL,
    }

    fun afterPasswordUnlock(
        hasDeviceWrap: Boolean,
        keyInvalidated: Boolean,
        allowsDeviceCredential: Boolean,
    ): AfterPasswordUnlock = when {
        !hasDeviceWrap -> AfterPasswordUnlock.NONE
        keyInvalidated -> AfterPasswordUnlock.CLEAR_AND_OFFER_RESEAL
        allowsDeviceCredential -> AfterPasswordUnlock.OFFER_RESEAL
        else -> AfterPasswordUnlock.NONE
    }
}
