package com.chameleonsi.wallet.ui

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.ui.screens.NonEvmReceiveContent
import com.chameleonsi.wallet.ui.screens.ReceiveContent
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

/**
 * fix1224 P2 census (items 9/13, 24 Dec 2026): unified
 * Receive is QR + one ungrouped address + Copy/Share only —
 * no warning, Set amount, Which address or Copy payment
 * link — for EVM, BTC, SOL and TON, across 320/360/412dp
 * widths and font 1.0/1.3/2.0. Share-intent/PNG-decode legs
 * are the integrator pixel piece #10-11 + acc07 live drive;
 * this census is the hierarchy leg.
 */
class Fix1224P2ReceiveShareTest {

    @get:Rule
    val rule = createComposeRule()

    private val evmAddress = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"

    private fun nonEvmItem(kind: String, name: String, address: String) =
        WalletViewModel.NonEvmUi(
            kind = kind,
            name = name,
            symbol = kind,
            address = address,
            balanceRaw = BigInteger.ZERO,
            decimals = 8,
            usdPrice = BigDecimal.ZERO,
            usdValue = BigDecimal.ZERO,
        )

    private fun assertCensus(address: String) {
        rule.onNodeWithText(address, useUnmergedTree = true).assertExists()
        rule.onNodeWithTag("receive-copy").assertExists()
        rule.onNodeWithTag("receive-share").assertExists()
        for (tag in listOf(
            "receive-network-warning",
            "nonevm-network-warning",
            "receive-set-amount",
            "receive-index-toggle",
            "receive-copy-payment-link",
            "nonevm-copy-payment-link",
        )) {
            assertEquals(
                "$tag must be absent",
                0,
                rule.onAllNodesWithTag(tag).fetchSemanticsNodes().size,
            )
        }
    }

    @Test
    fun receiveCensusEvmBtcSolTonUngroupedNoExtras() {
        val btc = nonEvmItem(
            "BTC", "Bitcoin", "bc1qxy2kgdygjrsqtzq2n0yrf2493p83kkfjhx0wlh",
        )
        val sol = nonEvmItem(
            "SOL", "Solana", "7xKXtg2CW87d97TXJSDpbD5jBkheTqA83TZRuJosgAsU",
        )
        val ton = nonEvmItem(
            "TON", "Toncoin",
            "EQCD39VS5jcptHL8vMjEXrzGaRcCVYto7HUn4bpAOg8xqB2N",
        )
        // (widthDp, fontScale, address) per case; state-driven
        // recomposition inside one composition (UI2 pattern).
        var case by mutableStateOf(0)
        val cases = listOf(
            Triple(320, 1.0f, evmAddress),
            Triple(360, 1.3f, evmAddress),
            Triple(412, 2.0f, evmAddress),
            Triple(360, 1.0f, btc.address),
            Triple(360, 1.0f, sol.address),
            Triple(320, 1.3f, ton.address),
        )
        rule.setContent {
            val (width, fontScale, _) = cases[case]
            val density = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(density.density, fontScale),
            ) {
                ChameleonSIWalletTheme {
                    Surface(modifier = Modifier.size(width.dp, 1400.dp)) {
                        when (case) {
                            0, 1, 2 -> ReceiveContent(
                                address = evmAddress,
                                chain = Chain.ETHEREUM,
                                onChainChange = {},
                                symbol = "ETH",
                                decimals = 18,
                                tokenContract = null,
                                preselected = true,
                                onBack = {},
                                accountLabel = "Account 1",
                            )
                            3 -> NonEvmReceiveContent(item = btc, onBack = {})
                            4 -> NonEvmReceiveContent(item = sol, onBack = {})
                            else -> NonEvmReceiveContent(item = ton, onBack = {})
                        }
                    }
                }
            }
        }
        for (index in cases.indices) {
            case = index
            rule.waitForIdle()
            assertCensus(cases[index].third)
            rule.onNodeWithTag("address-block").assertIsDisplayed()
        }
    }
}
