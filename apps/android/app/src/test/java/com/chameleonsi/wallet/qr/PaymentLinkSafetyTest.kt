package com.chameleonsi.wallet.qr

import org.junit.Assert.assertTrue
import org.junit.Test

/** N-AT-04: a link this wallet cannot honour in full is refused, never read as a native payment. */
class PaymentLinkSafetyTest {

    private val ton = "0:" + "ab".repeat(32)

    private fun refused(link: String) =
        assertTrue(link, PaymentLinks.parse(link) is PaymentLinks.Parsed.Fail)

    @Test
    fun tonJettonAndPayloadLinksAreRefused() {
        refused("ton://transfer/$ton?jetton=$ton&amount=100000000000")
        refused("ton://transfer/$ton?amount=1&bin=te6cc")
        refused("ton://transfer/$ton?amount=1&init=te6cc")
        refused("ton://transfer/$ton?amount=1&nft=$ton")
        refused("ton://transfer/$ton?amount=1&fee-amount=5")
        refused("ton:$ton?jetton=$ton&amount=1")
        refused("ton://transfer/$ton?JETTON=$ton&amount=1")
    }

    @Test
    fun tokenParamsOnOtherChainsAreRefused() {
        refused("tron:TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t?amount=1&token=TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t")
        refused("sui:0x" + "11".repeat(32) + "?amount=1&coinType=0x2::usdc::USDC")
    }

    @Test
    fun plainTonLinksStillParse() {
        assertTrue(PaymentLinks.parse("ton://transfer/$ton?amount=5&utm_source=x") is PaymentLinks.Parsed.Ok)
    }
}
