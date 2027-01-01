package com.chameleonsi.wallet

import com.chameleonsi.wallet.chains.RpcOverrides
import com.chameleonsi.wallet.vault.EncryptedBackup
import com.chameleonsi.wallet.vault.Vault
import com.chameleonsi.wallet.vault.VaultCrypto
import com.chameleonsi.wallet.vault.WalletSecrets
import java.io.File
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ChameleonSI rebrand: pre-rebrand artefacts must keep working.
 * The package rename (com.chameleonkit.wallet -> com.chameleonsi.wallet)
 * is a new install identity, so the migration path is the
 * encrypted backup / export files the old app wrote — their
 * legacy magic and AAD values are accepted on import, and a
 * vault record sealed under the legacy AAD still unlocks.
 */
class RebrandLegacyCompatTest {

    private val phrase = "abandon ".repeat(23) + "art"
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    private fun field(text: String, name: String): String =
        Regex("\"$name\":\"([^\"]*)\"").find(text)!!.groupValues[1]

    @Test
    fun legacyMagicBackupStillImports() {
        val current = EncryptedBackup.export(
            WalletSecrets(phrase),
            "backup-password".toCharArray(),
        )
        assertTrue(current.contains(EncryptedBackup.MAGIC))
        // Re-seal the same payload the way the pre-rebrand app
        // did: legacy magic, blob under the legacy AAD.
        val salt = b64d.decode(field(current, "salt"))
        val key = VaultCrypto.deriveArgon2idKey(
            "backup-password".toCharArray(),
            salt,
        )
        val payload = VaultCrypto.open(
            key,
            b64d.decode(field(current, "blob")),
            "chameleonsi-wallet-backup-v2".toByteArray(Charsets.UTF_8),
        )
        val legacyBlob = VaultCrypto.seal(
            key,
            payload,
            "chameleonkit-wallet-backup-v2".toByteArray(Charsets.UTF_8),
        )
        VaultCrypto.wipe(key)
        VaultCrypto.wipe(payload)
        val legacy = current
            .replace(EncryptedBackup.MAGIC, EncryptedBackup.LEGACY_MAGIC)
            .replace(field(current, "blob"), b64e.encodeToString(legacyBlob))
        val result = EncryptedBackup.import(
            legacy,
            "backup-password".toCharArray(),
        )
        val ok = result as EncryptedBackup.ImportResult.Ok
        assertEquals(phrase, ok.secrets.mnemonic)
    }

    @Test
    fun legacyRpcOverridesExportStillParses() {
        val current = RpcOverrides.exportJson(
            mapOf(1L to "https://example.invalid/rpc"),
        )
        val legacy = current.replace(
            RpcOverrides.EXPORT_MAGIC,
            RpcOverrides.LEGACY_EXPORT_MAGIC,
        )
        val parsed = RpcOverrides.parseImport(
            legacy,
            allowCleartextLocal = false,
        )
        val ok = parsed as RpcOverrides.ImportParse.Ok
        assertEquals(
            mapOf(1L to "https://example.invalid/rpc"),
            ok.overrides,
        )
    }

    @Test
    fun vaultSealedUnderLegacyAadStillUnlocks() {
        val dir = createTempDir("rebrand-vault")
        try {
            val file = File(dir, "vault.json")
            Vault.create(
                file,
                "vault-password".toCharArray(),
                "payload".toByteArray(),
                null,
            ).lock()
            // Re-seal the password wrap under the pre-rebrand
            // AAD, exactly as a record written before the
            // rename would look.
            val text = file.readText()
            val salt = b64d.decode(field(text, "saltB64"))
            val pwKey = VaultCrypto.deriveArgon2idKey(
                "vault-password".toCharArray(),
                salt,
            )
            val wrapped = field(text, "passwordWrappedDkB64")
            val dk = VaultCrypto.open(
                pwKey,
                b64d.decode(wrapped),
                "chameleonsi-vault/pw-wrap/v3".toByteArray(),
            )
            val legacyWrapped = VaultCrypto.seal(
                pwKey,
                dk,
                "chameleonkit-vault/pw-wrap/v3".toByteArray(),
            )
            VaultCrypto.wipe(pwKey)
            VaultCrypto.wipe(dk)
            file.writeText(
                text.replace(wrapped, b64e.encodeToString(legacyWrapped)),
            )
            val reopened = Vault.load(file)
            assertTrue(
                reopened.unlockWithPassword(
                    "vault-password".toCharArray(),
                ),
            )
            reopened.lock()
        } finally {
            dir.deleteRecursively()
        }
    }
}
