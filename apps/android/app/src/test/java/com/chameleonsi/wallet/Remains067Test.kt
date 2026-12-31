package com.chameleonsi.wallet

import com.chameleonsi.wallet.approvals.ApprovalsService
import com.chameleonsi.wallet.history.NonEvmActivity
import com.chameleonsi.wallet.nonevm.NonEvmHistory
import com.chameleonsi.wallet.nonevm.NonEvmHistoryParses
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.nonevm.SplHolding
import com.chameleonsi.wallet.nonevm.SplTokenAccount
import com.chameleonsi.wallet.nonevm.SplTokens
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * remains067: Approvals Routescan leg, SPL chunking,
 * NEAR/XLM/DOT Activity readers (live shapes probed
 * from the VM 27 Dec 2026).
 */
class Remains067Test {

    // ---------- NEAR / XLM / DOT readers ----------

    @Test fun kindsRegistered() {
        for (kind in listOf("XLM", "DOT")) {
            assertTrue(kind in NonEvmHistory.KINDS)
            assertTrue(NonEvmActivity.hasReader(kind))
        }
        assertEquals(-22L, NonEvmActivity.chainIdFor("NEAR"))
        assertEquals(-23L, NonEvmActivity.chainIdFor("XLM"))
        assertEquals(-25L, NonEvmActivity.chainIdFor("DOT"))
        assertEquals(
            "https://stellar.expert/explorer/public",
            NonEvmActivity.chainFor("XLM", "Stellar", "XLM", 7)
                ?.explorerBase,
        )
        assertEquals(
            "https://assethub-polkadot.subscan.io",
            NonEvmActivity.chainFor("DOT", "Polkadot", "DOT", 10)
                ?.explorerBase,
        )
        // NEAR: no keyless reader (NearBlocks quota /
        // FastNEAR key) — named unavailable, not faked.
        assertTrue("NEAR" !in NonEvmHistory.KINDS)
        assertTrue(!NonEvmActivity.hasReader("NEAR"))
    }

    @Test fun stellarNativeOnlyExactStroops() {
        val me = "GAAZI4TCR3TY5OJHCTJC2A4QSY6CJWJH5IAJTGKIN2ER7LBNVKOCCWN7"
        val other = "GBXYJ5NGQOTMZR3V4LDHVLUGBDMII4XJ2XSRUAZSTSTLFQLZBMZG5QJC"
        val items = NonEvmHistoryParses.parseStellarPayments(
            Json.parseToJsonElement(
                """{"_embedded":{"records":[
                {"transaction_hash":"A","type":"payment","asset_type":"native",
                 "from":"$other","to":"$me","amount":"12.5000000",
                 "created_at":"2026-12-21T05:08:29Z","transaction_successful":true},
                {"transaction_hash":"B","type":"payment","asset_type":"credit_alphanum4",
                 "from":"$me","to":"$other","amount":"5.0000000",
                 "created_at":"2026-12-21T05:08:29Z","transaction_successful":true},
                {"transaction_hash":"C","type":"create_account",
                 "funder":"$other","account":"$me","starting_balance":"2.0000000",
                 "created_at":"2026-12-21T05:08:29Z","transaction_successful":false}
                ]}}""",
            ).jsonObject,
            me,
        )
        assertEquals(BigInteger("125000000"), items[0].amountRaw)
        assertEquals(other, items[0].counterparty)
        assertNull(items[1].amountRaw) // issued asset is not XLM
        assertEquals(BigInteger("20000000"), items[2].amountRaw)
        assertEquals("Failed", items[2].status)
    }

    @Test fun statescanMergedNativeOnly() {
        val me = "15oF4uVJwmo4TdGW7VfQxNLavjCXviqxT9S1MgbjMNHr6Sp5"
        val other = "12n9ACHJcqggWVNCXCkbQ3D3GwVqW27Bh4FsALVX758NQjn7"
        val items = NonEvmHistoryParses.parseStatescanMerged(
            Json.parseToJsonElement(
                """{"items":[
                {"indexer":{"blockHeight":28136419,"blockTime":1760101992000,
                  "extrinsicIndex":2},"from":"$me","to":"$other",
                 "balance":"9210801951","isNativeAsset":true},
                {"indexer":{"blockHeight":28136420,"blockTime":1760101993000,
                  "extrinsicIndex":0},"from":"$other","to":"$me",
                 "balance":"100","isNativeAsset":false}
                ],"page":0,"pageSize":20,"total":2}""",
            ).jsonObject,
            Json.parseToJsonElement(
                """{"items":[
                {"indexer":{"blockHeight":28136419,"blockTime":1760101992000,
                  "extrinsicIndex":2},"hash":"0xabc","isSuccess":true},
                {"indexer":{"blockHeight":28136421,"blockTime":1760101994000,
                  "extrinsicIndex":1},"hash":"0xdef","isSuccess":false}
                ],"page":0,"pageSize":20,"total":2}""",
            ).jsonObject,
            me,
        )
        // Newest first: failed extrinsic-only, then
        // non-native transfer, then merged native send.
        assertEquals("0xdef", items[0].hash)
        assertEquals("Failed", items[0].status)
        assertNull(items[0].amountRaw)
        assertEquals("28136420-0", items[1].hash)
        assertNull(items[1].amountRaw) // non-native asset
        assertEquals("0xabc", items[2].hash)
        assertEquals(BigInteger("-9210801951"), items[2].amountRaw)
        assertEquals(other, items[2].counterparty)
        assertEquals(1760101992000L, items[2].timestampMillis)
    }

    // ---------- Approvals Routescan leg ----------

    @Test fun routescanParseAndUrl() {
        val (parsed, next) = ApprovalsService.parseRoutescanApprovals(
            Json.parseToJsonElement(
                """{"items":[
                {"tokenAddress":"0xff37B4eE7981aF82669B2fd0E998f0b5649DCEDD",
                 "spender":{"id":"0xE592427A0AEce92De3Edee1F18E0157C05861564"},
                 "allowance":"100","currentAllowance":"100"},
                {"tokenAddress":"not-an-address",
                 "spender":{"id":"0xE592427A0AEce92De3Edee1F18E0157C05861564"}},
                {"tokenAddress":"0xff37B4eE7981aF82669B2fd0E998f0b5649DCEDD",
                 "spender":{"id":"0xE592427A0AEce92De3Edee1F18E0157C05861564"}}
                ],"link":{"nextToken":"tok123"}}""",
            ).jsonObject,
        )!!
        // Duplicate pair dedupes; malformed counted.
        assertEquals(1, parsed.candidates.size)
        assertEquals(1, parsed.skippedMalformed)
        assertEquals("tok123", next)
        assertTrue(1L in ApprovalsService.ROUTESCAN_APPROVAL_CHAINS)
        assertTrue(8453L !in ApprovalsService.ROUTESCAN_APPROVAL_CHAINS)
        val url = ApprovalsService.routescanApprovalsUrl(
            1L, "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb", "a+b",
        )
        assertTrue(url.contains("/evm/1/address/0xF278"))
        assertTrue(url.contains("status=all"))
        assertTrue(url.contains("next=a%2Bb"))
        assertNull(
            ApprovalsService.parseRoutescanApprovals(
                Json.parseToJsonElement("""{"nope":[]}""").jsonObject,
            ),
        )
    }

    // ---------- SPL chunking ----------

    private val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val owner = "11111111111111111111111111111111"

    private fun holdingOf(count: Int, each: Long = 10): SplHolding {
        val sources = (1..count).map {
            SplTokenAccount(
                address = "acct$it", mint = mint, owner = owner,
                rawAmount = BigInteger.valueOf(each), decimals = 6,
                tokenProgram = SolanaPrograms.TOKEN_B58, frozen = false,
            )
        }
        val total = sources.fold(BigInteger.ZERO) { a, s -> a + s.rawAmount }
        return SplHolding(
            account = sources.first().copy(rawAmount = total),
            symbol = "USDC", name = "USD Coin", named = true,
            usdPrice = null, sourceAccounts = sources,
        )
    }

    @Test fun routescanLogsUrlShape() {
        // Etherscan-compat getLogs on Routescan serves
        // ApprovalForAll discovery (100k range cap).
        val url = ApprovalsService.indexerLogsUrl(
            "https://api.routescan.io/v2/network/mainnet/evm/1/etherscan",
            null,
            ApprovalsService.APPROVAL_FOR_ALL_TOPIC,
            "0x000000000000000000000000000000000000dEaD",
            23_900_000L,
            23_999_999L,
        )
        assertTrue(url.contains("/evm/1/etherscan/api?module=logs"))
        assertTrue(url.contains("fromBlock=23900000"))
        assertTrue(url.contains("toBlock=23999999"))
        assertTrue(url.contains("topic0_1_opr=and"))
    }

    @Test fun splChunkBoundaries() {
        // 18 legs: one atomic transaction.
        val h18 = holdingOf(18)
        assertEquals(
            1,
            SplTokens.planChunkedTransfers(
                h18, BigInteger.valueOf(180),
            ).size,
        )
        assertEquals(
            1, SplTokens.sendChunkCount(h18, BigInteger.valueOf(180)),
        )
        // 19 legs: two chunks, 18 + 1, sum exact.
        val h19 = holdingOf(19)
        val chunks = SplTokens.planChunkedTransfers(
            h19, BigInteger.valueOf(190),
        )
        assertEquals(2, chunks.size)
        assertEquals(18, chunks[0].size)
        assertEquals(1, chunks[1].size)
        assertEquals(
            BigInteger.valueOf(190),
            chunks.flatten().fold(BigInteger.ZERO) { a, l -> a + l.rawAmount },
        )
        assertEquals(
            2, SplTokens.sendChunkCount(h19, BigInteger.valueOf(190)),
        )
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(h19, BigInteger.valueOf(190)),
        )
        // 144 legs: 8 chunks, still allowed.
        val h144 = holdingOf(144)
        assertEquals(
            8,
            SplTokens.planChunkedTransfers(
                h144, BigInteger.valueOf(1440),
            ).size,
        )
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(h144, BigInteger.valueOf(1440)),
        )
        // 145 legs: clean refusal everywhere.
        val h145 = holdingOf(145)
        assertThrows(IllegalStateException::class.java) {
            SplTokens.planChunkedTransfers(
                h145, BigInteger.valueOf(1450),
            )
        }
        assertEquals(
            SplTokens.SendPreflight.TOO_MANY_SOURCES,
            SplTokens.sendPreflight(h145, BigInteger.valueOf(1450)),
        )
        // Single-transaction planner keeps its old cap.
        assertThrows(IllegalStateException::class.java) {
            SplTokens.planTransfers(h19, BigInteger.valueOf(190))
        }
    }
}
