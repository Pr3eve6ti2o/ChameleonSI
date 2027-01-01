package com.chameleonsi.wallet.vault

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Device wrapping key backed by the Android Keystore.
 *
 * The key is generated inside the Keystore with setUserAuthenticationRequired(true):
 * it can only be used after a fresh biometric authentication, and the raw key
 * bytes never leave the Keystore. Wrap/unwrap happen via Cipher inside the Keystore
 * (Vault calls Cipher.doFinal on the authenticated cipher directly, setting its
 * AAD first — see Vault.createWithDeviceCipher / unlockWithDeviceCipher).
 *
 * Usage with BiometricPrompt: obtain the Cipher from [wrapCipher]/[unwrapCipher],
 * pass it to BiometricPrompt.CryptoObject, and after successful authentication
 * hand the authenticated cipher to Vault's device-cipher entry points.
 */
object AndroidKeystoreProvider {
    private const val KEY_ALIAS = "chameleonsi_wallet_vault_device_key"
    // BUGFIX B4b (CORE-017/172): the StrongBox alias. A separate
    // alias (not a same-alias replacement) so an existing TEE key
    // keeps unwrapping the stored blob until a re-seal under the
    // StrongBox key has actually persisted — the prefs marker
    // below is only flipped after that persist succeeds.
    private const val STRONGBOX_ALIAS = "chameleonsi_wallet_vault_device_key_sb"
    private const val KEY_ALIAS_MARKER = "device_key_alias_sb"
    // API 30+: keys under these aliases accept strong biometrics
    // only. The two aliases above also accept the screen-lock PIN,
    // so enrolling a new fingerprint never invalidates them.
    private const val STRICT_ALIAS = "chameleonsi_wallet_vault_device_key_v2"
    private const val STRICT_STRONGBOX_ALIAS = "chameleonsi_wallet_vault_device_key_sb_v2"
    private const val CURRENT_ALIAS_PREF = "device_key_current_alias"
    // Set when a dead key is replaced: any blob still in the vault
    // was wrapped under the old key and can never open again.
    private const val DEAD_WRAP_PREF = "device_key_dead_wrap"
    // The step-up fingerprint check wraps nothing, so it has its own
    // key and never touches the one holding the stored blob.
    private const val PROOF_ALIAS = "chameleonsi_wallet_stepup_proof_key"
    // Pre-rebrand aliases, looked up only (never generated
    // under): if app data ever arrives with a device blob
    // wrapped under a legacy alias — same-package restore, or
    // a stored CURRENT_ALIAS_PREF naming one — that key must
    // still be found, or the blob can never open. A fresh
    // install under the new package has none of these and
    // generates under the current aliases above.
    private const val LEGACY_KEY_ALIAS = "chameleonkit_wallet_vault_device_key"
    private const val LEGACY_STRONGBOX_ALIAS = "chameleonkit_wallet_vault_device_key_sb"
    private const val LEGACY_STRICT_ALIAS = "chameleonkit_wallet_vault_device_key_v2"
    private const val LEGACY_STRICT_STRONGBOX_ALIAS = "chameleonkit_wallet_vault_device_key_sb_v2"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val GCM_TAG_BITS = 128

    /** Set by WalletApplication; null in tests (marker reads false). */
    @Volatile
    var prefs: SharedPreferences? = null

    private fun markerStrongBox(): Boolean =
        runCatching { prefs?.getBoolean(KEY_ALIAS_MARKER, false) }.getOrNull() == true

    private fun loadKey(alias: String): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private fun plainAlias(): String =
        if (android.os.Build.VERSION.SDK_INT >= 30) STRICT_ALIAS else KEY_ALIAS

    private fun strongBoxAlias(): String =
        if (android.os.Build.VERSION.SDK_INT >= 30) STRICT_STRONGBOX_ALIAS else STRONGBOX_ALIAS

    /** The alias the stored device blob is wrapped under. */
    private fun currentAlias(): String {
        // A stored alias is returned verbatim — including a
        // pre-rebrand one, which is exactly the migration case.
        runCatching { prefs?.getString(CURRENT_ALIAS_PREF, null) }.getOrNull()
            ?.let { return it }
        if (markerStrongBox()) {
            if (loadKey(STRONGBOX_ALIAS) != null) return STRONGBOX_ALIAS
            if (loadKey(LEGACY_STRONGBOX_ALIAS) != null) return LEGACY_STRONGBOX_ALIAS
            if (loadKey(LEGACY_STRICT_STRONGBOX_ALIAS) != null) {
                return LEGACY_STRICT_STRONGBOX_ALIAS
            }
        }
        if (loadKey(KEY_ALIAS) == null) {
            // No current key: a legacy key, if one exists, is
            // the one holding the stored blob.
            for (legacy in listOf(
                LEGACY_STRICT_ALIAS,
                LEGACY_KEY_ALIAS,
                LEGACY_STRICT_STRONGBOX_ALIAS,
                LEGACY_STRONGBOX_ALIAS,
            )) {
                if (loadKey(legacy) != null) return legacy
            }
        }
        return KEY_ALIAS
    }

    private fun setCurrentAlias(alias: String) {
        runCatching {
            prefs?.edit()
                ?.putString(CURRENT_ALIAS_PREF, alias)
                ?.putBoolean(
                    KEY_ALIAS_MARKER,
                    alias == STRONGBOX_ALIAS || alias == STRICT_STRONGBOX_ALIAS ||
                        alias == LEGACY_STRONGBOX_ALIAS ||
                        alias == LEGACY_STRICT_STRONGBOX_ALIAS,
                )
                ?.commit()
        }
    }

    private fun loadKey(): SecretKey? = loadKey(currentAlias())

    /** True when the current key predates the biometric-only rule
     *  (API 30+), so a fingerprint added later can open it. */
    fun currentKeyAllowsDeviceCredential(): Boolean {
        if (android.os.Build.VERSION.SDK_INT < 30) return false
        val alias = currentAlias()
        return (
            alias == KEY_ALIAS || alias == STRONGBOX_ALIAS ||
                alias == LEGACY_KEY_ALIAS || alias == LEGACY_STRONGBOX_ALIAS
            ) && loadKey(alias) != null
    }

    /** True when a biometric enrolment change has killed the current
     *  key, or the stored blob's key has already been replaced. */
    fun isCurrentKeyInvalidated(): Boolean {
        if (runCatching { prefs?.getBoolean(DEAD_WRAP_PREF, false) }.getOrNull() == true) {
            return true
        }
        val key = loadKey() ?: return false
        return isDead(key)
    }

    private fun isDead(key: SecretKey): Boolean =
        try {
            Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.ENCRYPT_MODE, key)
            false
        } catch (e: KeyPermanentlyInvalidatedException) {
            true
        }

    private fun setDeadWrap(dead: Boolean) {
        runCatching { prefs?.edit()?.putBoolean(DEAD_WRAP_PREF, dead)?.commit() }
    }

    /** Removes the current key only if it can no longer open anything. */
    fun deleteCurrentKeyIfDead() {
        val key = loadKey() ?: return
        if (isDead(key)) deleteKey(currentAlias())
    }

    private fun deleteKey(alias: String) {
        runCatching {
            KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(alias)
        }
    }

    /**
     * BUGFIX B4b (CORE-017/172): is the current device key
     * StrongBox-backed? Read from the key's own KeyInfo
     * (security level on API 31+, inside-secure-hardware below);
     * any failure reads false — never claimed without evidence.
     */
    fun isStrongBoxBacked(): Boolean {
        val key = loadKey() ?: return false
        return runCatching {
            val factory = javax.crypto.SecretKeyFactory.getInstance(key.algorithm, KEYSTORE)
            val info = factory.getKeySpec(key, KeyInfo::class.java) as KeyInfo
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX
            } else {
                @Suppress("DEPRECATION") info.isInsideSecureHardware &&
                    markerStrongBox()
            }
        }.getOrDefault(false)
    }

    private fun generateKey(alias: String, strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        // Strong biometrics only, valid for this one cipher use. With the
        // device credential also allowed, Android would not invalidate
        // the key on new enrolment. The wallet password is the fallback.
        // setUserAuthenticationParameters needs API 30; below that the default
        // (auth required for every key use) already gives per-use behaviour.
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            builder.setUserAuthenticationParameters(
                0,
                KeyProperties.AUTH_BIOMETRIC_STRONG,
            )
        }
        // BUGFIX B4b (CORE-017/172): StrongBox when asked for and
        // the platform supports it (API 28+); the caller catches
        // StrongBoxUnavailableException and falls back.
        if (strongBox && android.os.Build.VERSION.SDK_INT >= 28) {
            builder.setIsStrongBoxBacked(true)
        }
        val spec = builder.build()
        generator.init(spec)
        return generator.generateKey()
    }

    /**
     * The current device key, creating it on first use.
     * BUGFIX B4b: a NEW key is StrongBox-backed where the device
     * offers StrongBox, with a plain Keystore (TEE/software)
     * fallback when it does not — the fallback is the shipped
     * behaviour, never a failure to create.
     */
    private fun getOrCreateKey(): SecretKey {
        loadKey()?.let { return it }
        val strongBox = strongBoxAlias()
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            try {
                val key = generateKey(strongBox, strongBox = true)
                setCurrentAlias(strongBox)
                return key
            } catch (e: StrongBoxUnavailableException) {
                deleteKey(strongBox)
                // Fall through to the plain Keystore key.
            } catch (e: Exception) {
                // Some OEMs throw a wrapped ProviderException for
                // no-StrongBox; only fall back when no key landed.
                if (loadKey(strongBox) == null) {
                    deleteKey(strongBox)
                } else {
                    throw e
                }
            }
        }
        val key = generateKey(plainAlias(), strongBox = false)
        setCurrentAlias(plainAlias())
        return key
    }

    /** A replacement key generated but not yet holding the stored blob. */
    private var pendingAlias: String? = null

    private fun pendingCipher(alias: String, strongBox: Boolean): Cipher? =
        try {
            deleteKey(alias)
            val key = generateKey(alias, strongBox)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            pendingAlias = alias
            cipher
        } catch (e: Exception) {
            deleteKey(alias)
            null
        }

    /**
     * BUGFIX B4b (CORE-017/172 + OP-DEVICE-CIPHER): the wrap
     * cipher for a device-blob re-seal. When the current key also
     * accepts the device credential, or is not StrongBox-backed
     * on a device that offers StrongBox, a pending key is created
     * under another alias and the cipher wraps under it; the
     * caller MUST then call [commitStrongBoxMigration] after the
     * re-sealed blob has persisted, or
     * [discardPendingStrongBoxKey] on any failure or cancel.
     * Until commit, unwrapping still uses the old key, so an
     * interrupted migration strands nothing. An invalidated key
     * can open nothing, so it is simply replaced.
     */
    fun wrapCipherForReseal(): Cipher {
        discardPendingStrongBoxKey()
        val current = currentAlias()
        if (loadKey(current) == null) return wrapCipher()
        if (isCurrentKeyInvalidated()) {
            setDeadWrap(true)
            deleteKey(current)
            return wrapCipher()
        }
        val stale = currentKeyAllowsDeviceCredential()
        if (android.os.Build.VERSION.SDK_INT >= 28 && current != strongBoxAlias() &&
            (stale || !isStrongBoxBacked())
        ) {
            pendingCipher(strongBoxAlias(), strongBox = true)?.let { return it }
        }
        if (stale) {
            // Never wrap afresh under the PIN-capable key.
            return pendingCipher(plainAlias(), strongBox = false)
                ?: error("no biometric-only device key could be created")
        }
        return wrapCipher()
    }

    /**
     * The wrap cipher for a new vault (onboarding or recovery). A
     * PIN-capable key is not reused: a pending key takes its place,
     * and the old one stays until the new vault has persisted
     * ([commitStrongBoxMigration]), so a cancel strands nothing.
     */
    fun wrapCipherForNewVault(): Cipher {
        discardPendingStrongBoxKey()
        val key = loadKey()
        return when (
            DeviceKeyPolicy.forNewVault(
                exists = key != null,
                dead = key != null && isDead(key),
                allowsDeviceCredential = key != null && currentKeyAllowsDeviceCredential(),
            )
        ) {
            DeviceKeyPolicy.NewVaultKey.USE_CURRENT -> wrapCipher()
            DeviceKeyPolicy.NewVaultKey.REPLACE_AFTER_PERSIST ->
                pendingCipher(strongBoxAlias(), strongBox = true)
                    ?: pendingCipher(plainAlias(), strongBox = false)
                    ?: error("no biometric-only device key could be created")
        }
    }

    /** A cipher for a biometric check that wraps nothing (step-up). */
    fun proofCipher(): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val key = loadKey(PROOF_ALIAS) ?: generateKey(PROOF_ALIAS, strongBox = false)
        try {
            cipher.init(Cipher.ENCRYPT_MODE, key)
        } catch (e: KeyPermanentlyInvalidatedException) {
            deleteKey(PROOF_ALIAS)
            cipher.init(Cipher.ENCRYPT_MODE, generateKey(PROOF_ALIAS, strongBox = false))
        }
        return cipher
    }

    /** After a re-seal (or a new vault's wrap) persisted. */
    fun commitStrongBoxMigration() {
        setDeadWrap(false)
        val pending = pendingAlias ?: return
        val old = currentAlias()
        setCurrentAlias(pending)
        pendingAlias = null
        if (old != pending) deleteKey(old)
    }

    /** A re-seal that did not persist: drop the pending key. */
    fun discardPendingStrongBoxKey() {
        pendingAlias?.let { if (it != currentAlias()) deleteKey(it) }
        pendingAlias = null
    }

    /** Cipher for wrapping the vault data key; hand to BiometricPrompt.CryptoObject. */
    fun wrapCipher(): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        try {
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        } catch (e: KeyPermanentlyInvalidatedException) {
            // A dead key opens nothing, so it is safe to replace.
            setDeadWrap(true)
            deleteKey(currentAlias())
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        }
        return cipher
    }

    /** Cipher for unwrapping; [iv] must be the IV stored alongside the wrapped blob. */
    fun unwrapCipher(iv: ByteArray): Cipher {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher
    }

    // DL-267: deleteKey() was removed — it had no caller in
    // the tree (the wipe flow never called it), and a future
    // caller reaching for it by name would have assumed a
    // vault-wipe step that does not exist.
}
