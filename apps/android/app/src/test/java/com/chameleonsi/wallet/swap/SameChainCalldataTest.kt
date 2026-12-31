package com.chameleonsi.wallet.swap

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.send.SendBlockedException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** A-T1: same-chain LI.FI calldata bound field by field. Fixtures are the web wallet's captures. */
class SameChainCalldataTest {
    private val service = SwapService()
    private val fixtures = Json.parseToJsonElement(
        javaClass.getResourceAsStream("/swap-calldata.fixtures.json")!!
            .bufferedReader().readText(),
    ).jsonObject

    private fun fixture(name: String): Pair<SwapQuote, String> {
        val f = fixtures.getValue(name).jsonObject
        fun s(key: String) = f.getValue(key).jsonPrimitive.content
        val quote = SwapQuoteFixtures.quote(txData = s("data")).copy(
            fromChainId = s("fromChainId").toLong(),
            toChainId = s("toChainId").toLong(),
            fromToken = s("fromToken"),
            toToken = s("toToken"),
            fromAmount = BigInteger(s("fromAmount")),
            toAmount = BigInteger(s("toAmountMin")),
            toAmountMin = BigInteger(s("toAmountMin")),
            txTo = SwapService.LIFI_DIAMOND,
            approvalAddress = SwapService.LIFI_DIAMOND,
            source = SwapQuote.SOURCE_LIFI,
        )
        return quote to s("recipient")
    }

    private val names = listOf("sushiswapNativeToToken", "nordsternTokenToNative")

    private fun refused(quote: SwapQuote, owner: String) =
        assertThrows(SendBlockedException::class.java) { service.verifySameChain(quote, owner) }

    @Test
    fun capturedSwapsBind() {
        names.forEach { name ->
            val (q, owner) = fixture(name)
            service.verifySameChain(q, owner)
        }
    }

    @Test
    fun amountMinimumReceiverAndTokensAreAllBound() {
        names.forEach { name ->
            val (q, owner) = fixture(name)
            refused(q.copy(fromAmount = q.fromAmount - BigInteger.ONE), owner)
            refused(q.copy(fromAmount = q.fromAmount + BigInteger.ONE), owner)
            refused(q.copy(toAmountMin = q.toAmountMin * BigInteger.TWO), owner)
            refused(q.copy(toToken = q.fromToken), owner)
            refused(q.copy(fromToken = q.toToken), owner)
            assertFalse(SameChainCalldata.binds(q, "0x70997970C51812dc3A010C7d01b50e0d17dc79C8"))
        }
    }

    @Test
    fun receiverSwappedWhileOwnerStillAppearsIsRefused() {
        val (q, owner) = fixture(names[0])
        // Replace only the receiver argument (fourth word); append the
        // owner so a presence check alone would still pass.
        val data = q.txData.substring(0, 10 + 3 * 64) + "0".repeat(24) +
            "70997970c51812dc3a010c7d01b50e0d17dc79c8" + q.txData.substring(10 + 4 * 64) +
            "0".repeat(24) + owner.removePrefix("0x").lowercase()
        service.verifyCalldata(q.copy(txData = data), owner)
        refused(q.copy(txData = data), owner)
    }

    @Test
    fun unknownSelectorTruncationAndOtherTargetsAreRefused() {
        val (q, owner) = fixture(names[0])
        refused(q.copy(txData = "0x12345678" + q.txData.substring(10)), owner)
        refused(q.copy(txData = q.txData.substring(0, 10 + 5 * 64)), owner)
        refused(q.copy(txTo = KyberClient.ROUTER), owner)
        val intents = fixture("lifiIntents")
        refused(intents.first, intents.second)
    }

    @Test
    fun swapIntentAlwaysRunsTheCheck() {
        val (q, owner) = fixture(names[0])
        val bad = q.copy(
            toAmount = q.toAmount * BigInteger.TWO,
            toAmountMin = q.toAmountMin * BigInteger.TWO,
            txValue = q.fromAmount,
        )
        val e = assertThrows(SendBlockedException::class.java) {
            runBlocking { service.swapIntent(Chain.ETHEREUM, bad, owner) }
        }
        assertTrue(e.message!!.contains("don't match what you reviewed"))
    }
}
