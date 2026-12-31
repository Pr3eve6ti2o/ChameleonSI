package com.chameleonsi.wallet

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.chains.RpcClient
import com.chameleonsi.wallet.dapp.DappBroadcastLine
import com.chameleonsi.wallet.dapp.DappFeeLine
import com.chameleonsi.wallet.dapp.DappRiskPolicy
import com.chameleonsi.wallet.dapp.Eip712
import com.chameleonsi.wallet.nonevm.NonEvmHistoryParses
import com.chameleonsi.wallet.send.AddressScreen
import com.chameleonsi.wallet.send.FeeTier
import com.chameleonsi.wallet.send.ScreenLevel
import com.chameleonsi.wallet.send.SendBlockedException
import com.chameleonsi.wallet.send.SendService
import com.chameleonsi.wallet.ui.AssetRow
import com.chameleonsi.wallet.ui.ClipboardClearPolicy
import com.chameleonsi.wallet.ui.DataRecipientsPolicy
import com.chameleonsi.wallet.ui.StepUpPolicy
import com.chameleonsi.wallet.ui.StepUpSettings
import com.chameleonsi.wallet.ui.screens.sendInitialAsset
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.math.BigDecimal
import java.math.BigInteger

/**
 * Patch batch 2 (Android), own-code implementations of the
 * CSV-described items: N-AT-01/02/06/07/08/09/10, X-1,
 * N-AK-2/3/4/5/7, W-08 and Android BR-18.
 */
class PatchBatch2AndroidTest {

    private val from = "0x1111111111111111111111111111111111111111"
    private val to = "0x2222222222222222222222222222222222222222"

    /** Fake JSON-RPC endpoint answering by method name. */
    private class FakeRpc(
        private val chainId: Long,
        private val estimateGasHex: String = "0x5208",
        private val nonceHex: String = "0x7",
    ) {
        val bodies = mutableListOf<String>()
        val server = MockWebServer()

        fun start(): String {
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val body = request.body.readUtf8()
                    synchronized(bodies) { bodies += body }
                    val result = when {
                        "\"eth_chainId\"" in body ->
                            "\"0x${chainId.toString(16)}\""
                        "\"eth_feeHistory\"" in body ->
                            return MockResponse().setBody(
                                """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"unsupported"}}""",
                            )
                        "\"eth_gasPrice\"" in body -> "\"0x3b9aca00\""
                        "\"eth_getBalance\"" in body -> "\"0xde0b6b3a7640000\""
                        "\"eth_estimateGas\"" in body -> "\"$estimateGasHex\""
                        "\"eth_getTransactionCount\"" in body -> "\"$nonceHex\""
                        else -> "\"0x0\""
                    }
                    return MockResponse().setBody(
                        """{"jsonrpc":"2.0","id":1,"result":$result}""",
                    )
                }
            }
            server.start()
            return server.url("/").toString()
        }

        fun stop() = server.shutdown()
    }

    // ---- N-AT-01: pending nonce for new sends ----

    @Test
    fun newSendTakesThePendingNonce() = runBlocking {
        val rpc = FakeRpc(chainId = 42161)
        val url = rpc.start()
        try {
            val chain = Chain.ARBITRUM.copy(rpcUrls = listOf(url))
            val service = SendService { RpcClient(it) }
            val intent = service.prepare(
                chain, from, to, BigInteger.valueOf(1_000),
            )
            assertEquals(BigInteger.valueOf(7), intent.nonce)
            assertTrue(
                rpc.bodies.any {
                    "\"eth_getTransactionCount\"" in it && "\"pending\"" in it
                },
            )
            // Replacement eligibility still reads mined.
            val mined = RpcClient(chain).getMinedTransactionCount(from)
            assertEquals(BigInteger.valueOf(7), mined)
            assertTrue(
                rpc.bodies.any {
                    "\"eth_getTransactionCount\"" in it && "\"latest\"" in it
                },
            )
        } finally {
            rpc.stop()
        }
    }

    // ---- N-AT-02: MAX reserves the estimate (+20% above 21k) ----

    @Test
    fun maxOnArbitrumLeavesRoomForTheEstimatedGas() = runBlocking {
        val rpc = FakeRpc(chainId = 42161, estimateGasHex = "0x186a0") // 100,000
        val url = rpc.start()
        try {
            val chain = Chain.ARBITRUM.copy(rpcUrls = listOf(url))
            val service = SendService { RpcClient(it) }
            val max = service.maxSendableNative(chain, from, FeeTier.NORMAL, to = to)
            // 1 ETH − 120,000 × 1 gwei.
            assertEquals(
                BigInteger("1000000000000000000") -
                    BigInteger.valueOf(120_000) * BigInteger("1000000000"),
                max,
            )
            // The typed recipient went into the estimate.
            assertTrue(
                rpc.bodies.any {
                    "\"eth_estimateGas\"" in it && to in it
                },
            )
        } finally {
            rpc.stop()
        }
    }

    @Test
    fun maxKeepsExactly21000WhereThatIsTheEstimate() {
        assertEquals(
            BigInteger.valueOf(21_000),
            SendService.maxGasReserve(BigInteger.valueOf(21_000)),
        )
        assertEquals(
            BigInteger.valueOf(120_000),
            SendService.maxGasReserve(BigInteger.valueOf(100_000)),
        )
    }

    // ---- N-AT-08: Tempo receive-only ----

    @Test
    fun tempoIsRefusedWithAPlainReasonBeforeAnyRpc() = runBlocking {
        val service = SendService {
            throw AssertionError("RPC must not be touched for Tempo")
        }
        try {
            service.prepare(
                Chain.TEMPO, from, to, BigInteger.valueOf(1_000),
            )
            fail("Tempo prepare must refuse")
        } catch (e: SendBlockedException) {
            assertTrue(e.message!!.contains("receive-only"))
        }
        assertTrue(Chain.TEMPO.isReceiveOnly)
        assertFalse(Chain.ETHEREUM.isReceiveOnly)
    }

    @Test
    fun tempoIsNeverTheDefaultSendAsset() {
        fun row(chain: Chain, balance: Long) = AssetRow(
            chain = chain, token = null, symbol = chain.nativeSymbol,
            name = chain.name, contract = null,
            rawBalance = BigInteger.valueOf(balance),
            decimals = chain.nativeDecimals,
            usdPrice = BigDecimal.ONE,
            usdValue = BigDecimal(balance),
        )
        val tempo = row(Chain.TEMPO, 1_000_000)
        val eth = row(Chain.ETHEREUM, 1)
        assertEquals(eth, sendInitialAsset(null, listOf(tempo, eth)))
        // Explicit preselection still opens the form.
        assertEquals(tempo, sendInitialAsset(tempo, listOf(tempo, eth)))
    }

    // ---- N-AT-09 / N-AT-10: dApp failure + fee lines ----

    @Test
    fun dappFailedSendIsClassifiedLikeNativeSend() {
        assertEquals(
            "It may have been sent — check Activity before retrying.",
            DappBroadcastLine.line("timeout", "ETH"),
        )
        assertEquals(
            "It may have been sent — check Activity before retrying.",
            DappBroadcastLine.line("already known", "ETH"),
        )
        assertTrue(
            DappBroadcastLine.line("insufficient funds", "ETH")
                .startsWith("Not enough ETH"),
        )
        assertTrue(
            DappBroadcastLine.line("execution reverted", "ETH")
                .contains("would revert"),
        )
    }

    @Test
    fun dappFeeIncludesKnownL1FeeAndLabelsUnknown() {
        val gas = BigInteger.valueOf(21_000)
        val price = BigInteger("1000000000")
        val l1 = BigInteger("5000000000000")
        assertEquals(gas * price + l1, DappFeeLine.total(gas, price, l1))
        assertEquals("", DappFeeLine.suffix(l1))
        assertEquals(gas * price, DappFeeLine.total(gas, price, null))
        assertEquals(" + L1 fee (unknown)", DappFeeLine.suffix(null))
    }

    // ---- N-AT-06 / N-AT-07: typed data ----

    private fun typed(json: String): Eip712.TypedData =
        Eip712.parse(Json.parseToJsonElement(json).jsonObject)

    @Test
    fun unsignedExtrasAreNotShownAndNoSignedFieldIsHiddenOrCut() {
        val longValue = "x".repeat(200)
        val fields = (1..30).joinToString(",") {
            """{"name":"f$it","type":"uint256"}"""
        }
        val values = (1..30).joinToString(",") { "\"f$it\":$it" }
        val data = typed(
            """
            {"types":{
              "EIP712Domain":[{"name":"chainId","type":"uint256"},
                              {"name":"salt","type":"bytes32"}],
              "Bulk":[$fields,{"name":"note","type":"string"}]},
             "primaryType":"Bulk",
             "domain":{"name":"Unsigned Name","chainId":1,
                       "salt":"0x${"ab".repeat(32)}"},
             "message":{$values,"note":"$longValue","extra":"not signed"}}
            """,
        )
        val lines = DappRiskPolicy.typedDataLines(data)
        assertNotNull(lines)
        assertEquals(31, lines!!.size)
        assertTrue(lines.none { it.first == "extra" })
        assertEquals(longValue, lines.first { it.first == "note" }.second)
        val domainLines = DappRiskPolicy.typedDataDomainLines(data)
        assertTrue(domainLines.none { it.second == "Unsigned Name" })
        assertTrue(domainLines.any { it.first == "Domain salt" })
    }

    @Test
    fun typedDataTooLargeToShowWholeIsBlocked() {
        val items = (1..501).joinToString(",") { it.toString() }
        val many = typed(
            """
            {"types":{"EIP712Domain":[{"name":"chainId","type":"uint256"}],
                      "Bulk":[{"name":"values","type":"uint256[]"}]},
             "primaryType":"Bulk","domain":{"chainId":1},
             "message":{"values":[$items]}}
            """,
        )
        assertNull(DappRiskPolicy.typedDataLines(many))
        val huge = typed(
            """
            {"types":{"EIP712Domain":[{"name":"chainId","type":"uint256"}],
                      "Note":[{"name":"text","type":"string"}]},
             "primaryType":"Note","domain":{"chainId":1},
             "message":{"text":"${"y".repeat(60_001)}"}}
            """,
        )
        assertNull(DappRiskPolicy.typedDataLines(huge))
    }

    @Test
    fun permit2TransfersAreGrantsThatNeedATick() {
        val spender = "0x3333333333333333333333333333333333333333"
        val token = "0x4444444444444444444444444444444444444444"
        fun permit2(primary: String, extraTypes: String, message: String) = typed(
            """
            {"types":{
              "EIP712Domain":[{"name":"chainId","type":"uint256"},
                {"name":"verifyingContract","type":"address"}],
              "TokenPermissions":[{"name":"token","type":"address"},
                                  {"name":"amount","type":"uint256"}],
              $extraTypes},
             "primaryType":"$primary",
             "domain":{"chainId":1,
               "verifyingContract":"${DappRiskPolicy.PERMIT2_ADDRESS}"},
             "message":$message}
            """,
        )
        val transfer = permit2(
            "PermitTransferFrom",
            """"PermitTransferFrom":[
                 {"name":"permitted","type":"TokenPermissions"},
                 {"name":"spender","type":"address"},
                 {"name":"nonce","type":"uint256"},
                 {"name":"deadline","type":"uint256"}]""",
            """{"permitted":{"token":"$token","amount":"12345"},
                "spender":"$spender","nonce":1,"deadline":9999999999}""",
        )
        val risks = DappRiskPolicy.typedDataRisks(transfer, 1)
        val grant = risks.first { it.title.contains("Permit2") }
        assertTrue(grant.requiresAck)
        assertTrue(grant.detail.contains("12345"))
        assertTrue(grant.detail.contains(spender.take(10)))
        assertTrue(grant.detail.contains(token.take(10)))

        // Unrecognised type verified by Permit2 also ticks.
        val unknown = permit2(
            "SomethingElse",
            """"SomethingElse":[{"name":"value","type":"uint256"}]""",
            """{"value":1}""",
        )
        assertTrue(
            DappRiskPolicy.typedDataRisks(unknown, 1)
                .any { it.requiresAck && it.title.contains("Permit2") },
        )
    }

    // ---- X-1: GoPlus flat address_security ----

    @Test
    fun usesTheAddressPathAndReadsTheFlatResult() {
        val root = Json.parseToJsonElement(
            """{"code":1,"message":"OK","result":{
                 "sanctioned":"1","stealing_attack":"0",
                 "mixer":"1","gas_abuse":"1"}}""",
        ).jsonObject
        val entry = AddressScreen.parseEnvelope(root)
        assertNotNull(entry)
        val result = AddressScreen.evaluate(entry!!)
        assertEquals(ScreenLevel.DANGER, result.level)
        assertTrue(result.flags.contains("mixer user"))
        assertTrue(result.flags.contains("gas abuse"))
        // Unusable envelopes never read as safe.
        assertNull(
            AddressScreen.parseEnvelope(
                Json.parseToJsonElement(
                    """{"code":5006,"result":{}}""",
                ).jsonObject,
            ),
        )
        assertNull(
            AddressScreen.parseEnvelope(
                Json.parseToJsonElement(
                    """{"code":1,"result":{"sanctioned":"0"}}""",
                ).jsonObject,
            ),
        )
        val source = File(
            "src/main/java/com/chameleonsi/wallet/send/AddressScreen.kt",
        ).readText()
        assertTrue(source.contains("address_security/"))
        assertTrue(source.contains("?chain_id="))
    }

    // ---- N-AK-2: step-up loosening ----

    @Test
    fun everyLooseningOfTheStepUpSettingsIsDetected() {
        val base = StepUpSettings(
            enabled = true,
            thresholdUsd = BigDecimal("1000"),
            everySend = true,
            dailyCapEnabled = true,
            dailyCapUsd = BigDecimal("2000"),
        )
        assertTrue(StepUpPolicy.isLoosening(base, base.copy(enabled = false)))
        assertTrue(StepUpPolicy.isLoosening(base, base.copy(everySend = false)))
        assertTrue(
            StepUpPolicy.isLoosening(
                base, base.copy(thresholdUsd = BigDecimal("5000")),
            ),
        )
        assertTrue(
            StepUpPolicy.isLoosening(base, base.copy(dailyCapEnabled = false)),
        )
        assertTrue(
            StepUpPolicy.isLoosening(
                base, base.copy(dailyCapUsd = BigDecimal("5000")),
            ),
        )
        // Stricter or equal saves at once.
        assertFalse(StepUpPolicy.isLoosening(base, base))
        assertFalse(
            StepUpPolicy.isLoosening(
                base, base.copy(thresholdUsd = BigDecimal("500")),
            ),
        )
        val off = base.copy(enabled = false, everySend = false)
        assertFalse(StepUpPolicy.isLoosening(off, base))
        // Raising a limit while its check is off still loosens.
        assertTrue(
            StepUpPolicy.isLoosening(
                off, off.copy(thresholdUsd = BigDecimal("5000")),
            ),
        )
    }

    @Test
    fun settingsScreenCannotSaveStepUpSettingsDirectly() {
        val settings = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/Settings.kt",
        ).readText()
        assertFalse(settings.contains("StepUpPolicy.save"))
        assertTrue(settings.contains("requestStepUpSettingsChange"))
    }

    // ---- N-AK-3 / N-AK-4: source contracts ----

    @Test
    fun nftTransferPassesThroughStepUpBeforePreparing() {
        val vm = File(
            "src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt",
        ).readText()
        val transfer = vm.substringAfter("fun transferNft(")
        val stepUpAt = transfer.indexOf(
            "requireStepUp(\"send\", StepUpValue.Unpriceable)",
        )
        val prepareAt = transfer.indexOf("app.sendService.prepare(")
        assertTrue(stepUpAt >= 0)
        assertTrue(prepareAt > stepUpAt)
    }

    @Test
    fun recoveryPhraseFieldUsesAPrivateKeyboard() {
        val onboarding = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/Onboarding.kt",
        ).readText()
        assertTrue(onboarding.contains("privateKeyboard = true"))
        val field = File(
            "src/main/java/com/chameleonsi/wallet/ui/FieldComposition.kt",
        ).readText()
        assertTrue(field.contains("KeyboardType.Password"))
        assertTrue(field.contains("autoCorrectEnabled = false"))
        assertTrue(field.contains("KeyboardCapitalization.None"))
    }

    // ---- N-AK-5: clipboard ----

    @Test
    fun anUnreadableClipboardIsCleared() {
        assertTrue(ClipboardClearPolicy.shouldClear(null, "phrase"))
        assertTrue(ClipboardClearPolicy.shouldClear("phrase", "phrase"))
        assertFalse(ClipboardClearPolicy.shouldClear("other", "phrase"))
        assertTrue(ClipboardClearPolicy.clearDue(1_000L, 1_000L))
        assertFalse(ClipboardClearPolicy.clearDue(1_000L, 999L))
        assertFalse(ClipboardClearPolicy.clearDue(null, Long.MAX_VALUE))
        val guard = File(
            "src/main/java/com/chameleonsi/wallet/ui/ClipboardGuard.kt",
        ).readText()
        assertTrue(guard.contains("fun onAppForeground"))
        val main = File(
            "src/main/java/com/chameleonsi/wallet/MainActivity.kt",
        ).readText()
        assertTrue(main.contains("ClipboardGuard.onAppForeground"))
    }

    // ---- N-AK-7: ML Kit disclosure ----

    @Test
    fun theScannerDiagnosticsAreDisclosed() {
        assertTrue(
            DataRecipientsPolicy.RECIPIENTS.any {
                it.title.contains("Google") && it.detail.contains("ML Kit")
            },
        )
        for (doc in listOf(
            "README.md", "ARCHITECTURE.md", "SPEC.md",
            "CODEBASE-GUIDE.md", "DEPENDENCY-LICENCES.md",
        )) {
            val text = File("../$doc").readText()
            assertFalse("$doc still claims no analytics", text.contains("no analytics"))
            assertFalse(
                "$doc still claims no data leaves",
                text.contains("no data leaves"),
            )
        }
    }

    // ---- W-08: overlay protection ----

    @Test
    fun overlayWindowsAreHiddenAndTouchesFiltered() {
        val main = File(
            "src/main/java/com/chameleonsi/wallet/MainActivity.kt",
        ).readText()
        assertTrue(main.contains("setHideOverlayWindows(true)"))
        assertTrue(main.contains("filterTouchesWhenObscured = true"))
        val manifest = File("src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("HIDE_OVERLAY_WINDOWS"))
    }

    // ---- BR-18 (Android): BlockCypher pending first ----

    @Test
    fun unconfirmedEntriesArePendingAndListedFirst() {
        val confirmed = (1..3).joinToString(",") { i ->
            """{"tx_hash":"hash$i","tx_output_n":0,"tx_input_n":-1,
                "value":100,"confirmations":5,
                "confirmed":"2026-12-0${i}T00:00:00Z"}"""
        }
        val root = Json.parseToJsonElement(
            """{"address":"DExample","txrefs":[$confirmed],
                "unconfirmed_txrefs":[
                  {"tx_hash":"pendinghash","tx_output_n":0,
                   "tx_input_n":-1,"value":250,"confirmations":0}]}""",
        ).jsonObject
        val items = NonEvmHistoryParses.parseBlockCypher(root)
        assertEquals(4, items.size)
        assertEquals("pendinghash", items.first().hash)
        assertEquals("Pending", items.first().status)
        assertEquals(BigInteger.valueOf(250), items.first().amountRaw)
        assertTrue(items.drop(1).all { it.status == "Confirmed" })
    }
}
