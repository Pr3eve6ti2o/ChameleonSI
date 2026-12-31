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
 * fix1224 P2 (items 4, 10b, 9, 13; 24 Dec 2026): lock /
 * Receive / address. Source pins where the fix is Compose
 * wiring only a device can render; behaviour against a real
 * Vault + AutoLock for the external-flow grace harness (the
 * ViewModel flag semantics mirrored exactly, with the VM
 * wiring itself source-pinned in the same test).
 */
class Fix1224P2LockReceiveTest {

    private fun src(relative: String): String {
        val f = listOf(
            File("app/src/main/java/com/chameleonsi/wallet/$relative"),
            File("src/main/java/com/chameleonsi/wallet/$relative"),
        ).first { it.exists() }
        return f.readText()
    }

    private fun unlockedVault(): Vault {
        val dir = Files.createTempDirectory("fix1224-p2-test").toFile()
        return Vault.create(
            File(dir, "vault.json"), "pw123456".toCharArray(),
            "payload".toByteArray(), deviceKey = null,
        )
    }

    @Test
    fun noLockingSoonOrWarningPlumbingInSource() {
        // Item 10b: banner + plumbing deleted end-to-end.
        val appRoot = src("ui/AppRoot.kt")
        val vm = src("ui/WalletViewModel.kt")
        for ((name, text) in listOf(
            "AppRoot" to appRoot, "WalletViewModel" to vm,
        )) {
            assertFalse("$name still shows Locking soon", text.contains("Locking soon"))
            assertFalse("$name still carries lock-warning", text.contains("lock-warning"))
            assertFalse("$name still carries lockWarningDeadline", text.contains("lockWarningDeadline"))
        }
        // 25 Dec: auto-lock removed; legacy prefs cleaned.
        assertTrue(vm.contains("clearLegacyAutoLockPrefs"))
    }

    @Test
    fun receiveSurfacesHaveNoRemovedTags() {
        // Item 9: warning / set-amount / which-address /
        // copy-payment-link gone from both Receive surfaces
        // and the non-EVM detail cluster.
        val receive = src("ui/screens/Receive.kt")
        val nonEvm = src("ui/screens/NonEvm.kt")
        for (tag in listOf(
            "receive-network-warning", "nonevm-network-warning",
            "receive-set-amount", "receive-amount",
            "receive-index", "copy-payment-link",
        )) {
            assertFalse("Receive still carries $tag", receive.contains(tag))
            assertFalse("NonEvm still carries $tag", nonEvm.contains(tag))
        }
        assertFalse(receive.contains("ReceiveIndexUi"))
        assertFalse(nonEvm.contains("nonEvmReceiveWarning"))
        // Share is the QR image + text, payload byte-unchanged.
        assertTrue(receive.contains("ReceiveQrShare.share("))
        assertTrue(
            receive.contains(
                "PaymentUri.buildRequestPayload(it, chain, tokenContract, \"\", decimals)",
            ),
        )
        val share = src("ui/ReceiveQrShare.kt")
        assertTrue(share.contains("type = \"image/png\""))
        assertTrue(share.contains("Intent.EXTRA_STREAM"))
        assertTrue(share.contains("Intent.EXTRA_TEXT"))
        assertTrue(share.contains("Dispatchers.IO"))
    }


    @Test
    fun addressBlockDefaultsGroupedReceiveUngrouped() {
        // Item 13: grouped grammar stays the default (signing
        // surfaces chunk-compare); Receive's four sites opt out.
        val block = src("ui/screens/AddressBlock.kt")
        assertTrue(block.contains("grouped: Boolean = true"))
        assertTrue(block.contains("AddressFormat.grouped(address)"))
        val receive = src("ui/screens/Receive.kt")
        val nonEvm = src("ui/screens/NonEvm.kt")
        assertEquals(3, receive.split("grouped = false").size - 1)
        assertEquals(1, nonEvm.split("grouped = false").size - 1)
        val send = src("ui/screens/Send.kt")
        assertFalse("Send review stays grouped", send.contains("grouped = false"))
    }
}
