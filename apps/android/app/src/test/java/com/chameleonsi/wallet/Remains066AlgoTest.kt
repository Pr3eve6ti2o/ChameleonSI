package com.chameleonsi.wallet

import com.chameleonsi.wallet.history.NonEvmActivity
import com.chameleonsi.wallet.nonevm.NonEvmHistory
import com.chameleonsi.wallet.nonevm.NonEvmHistoryParses
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/** remains066 item 2: ALGO Activity reader parse (live shapes 27 Dec 2026). */
class Remains066AlgoTest {
    private val me = "2YKRJR4BMLHJ5M3VMHICPLPU6TXUDWDXS2IX2L24H37WJBUO7VF46XS6FQ"
    private val other = "FIJTWLYLZHZEVER7AFQFZVAY5EAFZTIFSNNTXOTTMPPHHAYWYIL3AU5LRU"

    private fun parse(json: String) = NonEvmHistoryParses.parseAlgorandTransactions(
        Json.parseToJsonElement(json).jsonObject, me,
    )

    @Test fun kindRegisteredAndExplorer() {
        assertTrue("ALGO" in NonEvmHistory.KINDS)
        assertTrue(NonEvmActivity.hasReader("ALGO"))
        assertEquals(-24L, NonEvmActivity.chainIdFor("ALGO"))
        assertEquals(
            "https://allo.info",
            NonEvmActivity.chainFor("ALGO", "Algorand", "ALGO", 6)?.explorerBase,
        )
    }

    @Test fun sentReceivedSelfInnerAndAsa() {
        val items = parse(
            """{"current-round":1,"transactions":[
            {"id":"A","sender":"$me","round-time":1798332567,"tx-type":"pay",
             "payment-transaction":{"amount":263000,"close-amount":0,"receiver":"$other"}},
            {"id":"B","sender":"$other","round-time":1798332500,"tx-type":"pay",
             "payment-transaction":{"amount":500000,"close-amount":0,"receiver":"$me"}},
            {"id":"C","sender":"$me","round-time":1798332400,"tx-type":"pay",
             "payment-transaction":{"amount":1000,"close-amount":0,"receiver":"$me"}},
            {"id":"D","sender":"$other","round-time":1798332300,"tx-type":"appl",
             "inner-txns":[{"sender":"YSJSYUOC3TLE3VJLNQV6D6PEVVZPGSR5RDQH4WDAF5WY7ZFFWQ",
               "payment-transaction":{"amount":950000,"close-amount":0,"receiver":"$me"}}]},
            {"id":"E","sender":"$me","round-time":1798275988,"tx-type":"axfer",
             "asset-transfer-transaction":{"amount":10044740,"asset-id":1185173782,
               "close-amount":0,"receiver":"$other"}},
            {"id":"F","sender":"$me","round-time":1798275900,"tx-type":"pay",
             "payment-transaction":{"amount":1000,"close-amount":999,
               "close-remainder-to":"$other","receiver":"$other"}}
            ]}""",
        )
        assertEquals(BigInteger("-263000"), items[0].amountRaw)
        assertEquals(other, items[0].counterparty)
        assertEquals(1798332567000L, items[0].timestampMillis)
        assertEquals(BigInteger("500000"), items[1].amountRaw)
        assertEquals(BigInteger.ZERO, items[2].amountRaw)
        assertEquals(BigInteger("950000"), items[3].amountRaw)
        assertNull(items[4].amountRaw) // ASA is not ALGO
        assertEquals(BigInteger("-1999"), items[5].amountRaw) // amount+close-amount
    }

    @Test fun emptyIsAttestedEmptyMalformedThrows() {
        assertTrue(parse("""{"transactions":[]}""").isEmpty())
        var threw = false
        try { parse("""{"nope":1}""") } catch (e: IllegalStateException) { threw = true }
        assertTrue(threw)
    }
}
