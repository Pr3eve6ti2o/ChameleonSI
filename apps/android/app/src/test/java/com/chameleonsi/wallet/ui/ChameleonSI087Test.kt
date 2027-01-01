package com.chameleonsi.wallet.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** news087 + ChameleonSI rebrand: app name ChameleonSI,
 *  package com.chameleonsi.wallet (a new install identity —
 *  no upgrade/data carry-over from the pre-rebrand package;
 *  migration is via recovery phrase / encrypted backup).
 *  Swap chain pill opens chains only; token picker is that
 *  chain's tokens only. */
class ChameleonSI087Test {

    private fun root(): File = listOf(
        File("src/main/java/com/chameleonsi/wallet"),
        File("app/src/main/java/com/chameleonsi/wallet"),
    ).first { it.exists() }

    @Test
    fun appNameIsChameleonSIWithChameleonSIPackage() {
        assertEquals("ChameleonSI", AboutPolicy.APP_NAME)
        val strings = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml"),
        ).first { it.exists() }.readText()
        assertTrue(
            strings.contains(
                "<string name=\"app_name\">ChameleonSI</string>",
            ),
        )
        val gradle = listOf(
            File("build.gradle.kts"),
            File("app/build.gradle.kts"),
        ).first { it.exists() }.readText()
        assertTrue(
            gradle.contains(
                "applicationId = \"com.chameleonsi.wallet\"",
            ),
        )
    }

    @Test
    fun noLegacyNameReferencesInShippedSource() {
        // The only files allowed to name the pre-rebrand
        // brand are the legacy-compat alias holders: backup /
        // vault AAD, export magic, Keystore aliases and the
        // legacy database filename, all import/lookup-only.
        val legacyCompat = setOf(
            "EncryptedBackup.kt",
            "Vault.kt",
            "RpcOverrides.kt",
            "AndroidKeystoreProvider.kt",
            "OpenSeaKeyStorage.kt",
            "WalletViewModel.kt",
            "AppDatabase.kt",
        )
        val offenders = root().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.name !in legacyCompat }
            .filter { it.readText().contains("chameleonkit", ignoreCase = true) }
            .map { it.name }
            .toList()
        assertEquals(emptyList<String>(), offenders)
    }

    @Test
    fun chainPillOpensChainsOnlyPickerChainTokensOnly() {
        val swap = File(
            root(), "ui/screens/Swap.kt",
        ).readText()
        assertTrue(
            swap.contains(
                "onChainClick = { chainPickerSide = SwapSide.FROM }",
            ),
        )
        assertTrue(
            swap.contains(
                "onChainClick = { chainPickerSide = SwapSide.TO }",
            ),
        )
        // Token list built from this chain alone.
        assertTrue(swap.contains("val options = localScoped"))
        assertFalse(
            swap.contains("localScoped + toOptions"),
        )
        val sheet = File(
            root(), "ui/screens/SwapPickerSheet.kt",
        ).readText()
        assertTrue(sheet.contains("Chain.BUILT_INS.forEach"))
        assertTrue(
            sheet.contains(
                "rows.filter { it.key.chainId == chainFilter }",
            ),
        )
    }
}
