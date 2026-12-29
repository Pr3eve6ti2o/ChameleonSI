package com.bawa.wallet.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** news087 (Bawa): rename to Bawa Wallet — every
 *  current-name reference, package preserved so the
 *  upgrade keeps app data. Swap chain pill opens
 *  chains only; token picker is that chain's tokens
 *  only. */
class Bawa087Test {

    private fun root(): File = listOf(
        File("src/main/java/com/bawa/wallet"),
        File("app/src/main/java/com/bawa/wallet"),
    ).first { it.exists() }

    @Test
    fun appNameIsBawaWalletPackagePreserved() {
        assertEquals("Bawa Wallet", AboutPolicy.APP_NAME)
        val strings = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml"),
        ).first { it.exists() }.readText()
        assertTrue(
            strings.contains(
                "<string name=\"app_name\">Bawa Wallet</string>",
            ),
        )
        val gradle = listOf(
            File("build.gradle.kts"),
            File("app/build.gradle.kts"),
        ).first { it.exists() }.readText()
        assertTrue(
            gradle.contains(
                "applicationId = \"com.bawa.wallet\"",
            ),
        )
    }

    @Test
    fun noCurrentNameReferencesInShippedSource() {
        val offenders = root().walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter {
                val text = it.readText()
                text.contains("Bawa wallet") ||
                    text.contains("BawaWallet")
            }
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
