package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.engine.SeedMaterial

import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.chameleonsi.wallet.WalletApplication
import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.engine.KeyEngine
import com.chameleonsi.wallet.qr.ScanRoute
import com.chameleonsi.wallet.ui.screens.NonEvmScreen
import com.chameleonsi.wallet.ui.screens.ReceiveContent
import com.chameleonsi.wallet.ui.screens.ScanScreen
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.math.BigInteger

/**
 * G15: Receive hardening and Scan routing states,
 * harness-level — fix1224 items 9/13 removed the banner,
 * grouped address and request-amount legs (asserted absent
 * below); scan routing unchanged.
 * ReceiveContent / ScanScreen / NonEvmScreen rendered directly,
 * no camera involved (the paste path is the same classifier the
 * camera feeds). Assumes the test device has NOT pre-granted
 * the camera permission, so ScanScreen shows its permission
 * state and the manual paste field below it.
 */
@OptIn(ExperimentalTestApi::class)
class G15ReceiveScanTest {

    @get:Rule
    val rule = createComposeRule()

    private fun save(name: String) = saveRootCapture(rule, name)

    private val address = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"
    private val mnemonic = List(23) { "abandon" }.joinToString(" ") + " art"

    // The QR's content description is "Receive QR code. Tap
    // to enlarge." — every lookup below is a substring match.
    private fun receive() {
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 1200.dp)) {
                    var chain by remember { mutableStateOf(Chain.ETHEREUM) }
                    ReceiveContent(
                        address = address,
                        chain = chain,
                        onChainChange = { chain = it },
                        symbol = chain.nativeSymbol,
                        decimals = 18,
                        tokenContract = null,
                        preselected = false,
                        onBack = {},
                    )
                }
            }
        }
    }

    @Test
    fun receiveShowsUngroupedAddressAndQrNoWarning() {
        // fix1224 items 9/13 (24 Dec 2026): reverses the G15
        // banner/grouped pins — no warning, one ungrouped
        // address string, QR/Copy/Share only.
        receive()
        assertEquals(
            0,
            rule.onAllNodesWithTag("receive-network-warning").fetchSemanticsNodes().size,
        )
        assertEquals(
            0,
            rule.onAllNodesWithTag("receive-set-amount").fetchSemanticsNodes().size,
        )
        rule.onNodeWithText(address, useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithContentDescription("Receive QR code", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("receive-copy").assertIsDisplayed()
        rule.onNodeWithTag("receive-share").assertIsDisplayed()
        save("g15-receive.png")
    }

    // ---------- Scan paste routing (the camera's classifier) ----------

    @Test
    fun pastedWebLinkIsRefusedByName() {
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 900.dp)) {
                    ScanScreen(onScanned = {}, onBack = {})
                }
            }
        }
        rule.onNodeWithTag("scan-manual").performTextInput("https://example.com/pay")
        rule.onNodeWithText("Use pasted value").performClick()
        rule.onNodeWithText("Web link not supported").assertIsDisplayed()
    }

    @Test
    fun pastedBitcoinRequestRoutesWithExactSats() {
        var captured: ScanRoute? = null
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 900.dp)) {
                    ScanScreen(
                        onScanned = {}, onBack = {},
                        onNonEvmRequest = { captured = it },
                    )
                }
            }
        }
        rule.onNodeWithTag("scan-manual")
            .performTextInput("bitcoin:bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh?amount=0.25")
        rule.onNodeWithText("Use pasted value").performClick()
        val bitcoin = captured as ScanRoute.Bitcoin
        assertEquals(25_000_000L, bitcoin.amountSats)
        assertTrue(bitcoin.recipientLocked)
        assertTrue(bitcoin.amountLocked)
    }

    @Test
    fun pastedPairingUriRefusesByName() {
        var scanned = false
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 900.dp)) {
                    ScanScreen(
                        onScanned = { scanned = true }, onBack = {},
                    )
                }
            }
        }
        val uri = "wc:abc123@2?relay-protocol=irn&symKey=deadbeef"
        rule.onNodeWithTag("scan-manual").performTextInput(uri)
        rule.onNodeWithText("Use pasted value").performClick()
        // Honest refusal in the scan error banner; nothing
        // routes onward and no success latch fires.
        rule.onNodeWithTag("scan-error").assertExists()
        rule.onNodeWithText(
            "WalletConnect codes aren't supported in this wallet.",
        ).assertExists()
        assertEquals(false, scanned)
    }

    // ---------- NonEvm detail (no warning, fix1224) + locked import ----------

    private fun vm(): WalletViewModel = WalletViewModel(
        InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
            as WalletApplication,
    )

    private fun nonEvmItem(kind: String): WalletViewModel.NonEvmUi {
        val isBtc = kind == "BTC"
        return WalletViewModel.NonEvmUi(
            kind = kind,
            name = if (isBtc) "Bitcoin" else "Solana",
            symbol = kind,
            address = if (isBtc) {
                KeyEngine.btcAddress(SeedMaterial(mnemonic), 0)
            } else {
                KeyEngine.solAddress(SeedMaterial(mnemonic), 0)
            },
            balanceRaw = BigInteger("250000000"),
            decimals = if (isBtc) 8 else 9,
            usdPrice = BigDecimal("100.00"),
            usdValue = BigDecimal("250.00"),
        )
    }

    @Test
    fun bitcoinDetailHasNoNetworkWarning() {
        val item = nonEvmItem("BTC")
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 1200.dp)) {
                    NonEvmScreen(vm(), item, onBack = {})
                }
            }
        }
        // fix1224 item 9: warning banner removed; QR card +
        // Copy only in the detail cluster.
        assertEquals(
            0,
            rule.onAllNodesWithTag("nonevm-network-warning").fetchSemanticsNodes().size,
        )
        assertTrue(
            rule.onAllNodesWithText("Copy address").fetchSemanticsNodes().isNotEmpty(),
        )
        save("g15-nonevm-btc.png")
    }

    @Test
    fun solanaDetailHasNoNetworkWarning() {
        val item = nonEvmItem("SOL")
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 1200.dp)) {
                    NonEvmScreen(vm(), item, onBack = {})
                }
            }
        }
        assertEquals(
            0,
            rule.onAllNodesWithTag("nonevm-network-warning").fetchSemanticsNodes().size,
        )
        assertTrue(
            rule.onAllNodesWithText("Copy address").fetchSemanticsNodes().isNotEmpty(),
        )
    }

    @Test
    fun scannedSolanaImportLocksFieldsUntilManualSend() {
        val item = nonEvmItem("SOL")
        val recipient = KeyEngine.solAddress(SeedMaterial(mnemonic), 1)
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface(modifier = Modifier.size(360.dp, 1200.dp)) {
                    NonEvmScreen(
                        vm(), item, onBack = {},
                        initialRecipient = recipient,
                        initialAmountText = "1.5",
                        importedLocked = true,
                    )
                }
            }
        }
        // The import opens the send form directly, fields filled.
        rule.onNodeWithText(recipient, substring = true).assertExists()
        rule.onNodeWithText("Start manual send").assertIsDisplayed()
        // Discarding the import clears the imported values.
        rule.onNodeWithText("Start manual send").performClick()
        assertEquals(
            0,
            rule.onAllNodesWithText(recipient).fetchSemanticsNodes().size,
        )
        save("g15-nonevm-import.png")
    }
}
