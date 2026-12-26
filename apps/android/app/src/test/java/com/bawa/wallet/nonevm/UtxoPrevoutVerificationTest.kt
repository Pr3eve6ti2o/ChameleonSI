package com.bawa.wallet.nonevm

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B25/B15 wave 3: prevout verification for the UTXO
 * families whose explorers do not share the esplora shape.
 * BTC (and LTC, same esplora service) verify through
 * [BtcPrevouts]; DOGE/DASH read BlockCypher and BCH reads
 * Blockchair. The legacy sighash on these families does
 * not commit the input amount, so a claimed UTXO is only
 * spendable when its previous transaction proves the
 * txid, vout, value and owner — every other shape is a
 * mismatch, never a pass.
 */
class UtxoPrevoutVerificationTest {

    private val txid = "aa".repeat(32)
    private val dogeAddress = "DExampleAddressForPrevoutTest123"
    private val bchAddress = "bitcoincash:qexampleaddressforprevouttest"

    private fun utxo(vout: Int = 1, value: Long = 500_000L) =
        BtcUtxo(txid = txid, vout = vout, valueSats = value, confirmed = true)

    private fun blockCypherTx(
        hash: String = txid,
        outputs: String =
            """[{"value":12000,"addresses":["DOtherAddress"]},{"value":500000,"addresses":["$dogeAddress"]}]""",
    ) = NonEvmHttp.parse(
        """{"hash":"$hash","outputs":$outputs}""",
    ).jsonObject

    @Test
    fun blockCypherMatchingPrevoutVerifies() {
        assertTrue(
            BlockCypher.prevoutMatches(blockCypherTx(), utxo(), dogeAddress),
        )
    }

    @Test
    fun blockCypherInflatedValueIsRefused() {
        // The indexer claims more than the prevout holds:
        // signing on the claim would turn the difference
        // into fee.
        assertFalse(
            BlockCypher.prevoutMatches(
                blockCypherTx(),
                utxo(value = 900_000L),
                dogeAddress,
            ),
        )
    }

    @Test
    fun blockCypherWrongOwnerOrHashOrVoutIsRefused() {
        assertFalse(
            BlockCypher.prevoutMatches(
                blockCypherTx(),
                utxo(),
                "DSomeoneElseEntirely123456789",
            ),
        )
        assertFalse(
            BlockCypher.prevoutMatches(
                blockCypherTx(hash = "bb".repeat(32)),
                utxo(),
                dogeAddress,
            ),
        )
        assertFalse(
            BlockCypher.prevoutMatches(blockCypherTx(), utxo(vout = 7), dogeAddress),
        )
        // A multisig-shaped owner list is not our single
        // address, even when our address is in it.
        assertFalse(
            BlockCypher.prevoutMatches(
                blockCypherTx(
                    outputs =
                        """[{"value":1,"addresses":[]},{"value":500000,"addresses":["$dogeAddress","DOtherAddress"]}]""",
                ),
                utxo(),
                dogeAddress,
            ),
        )
        assertFalse(
            BlockCypher.prevoutMatches(
                NonEvmHttp.parse("""{"hash":"$txid"}""").jsonObject,
                utxo(),
                dogeAddress,
            ),
        )
    }

    private fun blockchairTx(
        key: String = txid,
        outputs: String =
            """[{"index":0,"value":12000,"recipient":"bitcoincash:qother"},{"index":1,"value":500000,"recipient":"qexampleaddressforprevouttest"}]""",
    ) = NonEvmHttp.parse(
        """{"data":{"$key":{"outputs":$outputs}}}""",
    ).jsonObject

    @Test
    fun blockchairMatchingPrevoutVerifiesAcrossPrefixForms() {
        // Blockchair drops the CashAddr prefix the app
        // carries; the normalised recipient still proves
        // ownership, and the index field (not array
        // position) names the vout.
        assertTrue(
            Blockchair.prevoutMatches(blockchairTx(), utxo(), bchAddress),
        )
    }

    @Test
    fun blockchairInflatedValueIsRefused() {
        assertFalse(
            Blockchair.prevoutMatches(
                blockchairTx(),
                utxo(value = 900_000L),
                bchAddress,
            ),
        )
    }

    @Test
    fun blockchairWrongOwnerOrKeyOrVoutIsRefused() {
        assertFalse(
            Blockchair.prevoutMatches(
                blockchairTx(),
                utxo(),
                "bitcoincash:qsomeoneelseentirely",
            ),
        )
        assertFalse(
            Blockchair.prevoutMatches(
                blockchairTx(key = "bb".repeat(32)),
                utxo(),
                bchAddress,
            ),
        )
        assertFalse(
            Blockchair.prevoutMatches(blockchairTx(), utxo(vout = 7), bchAddress),
        )
        assertFalse(
            Blockchair.prevoutMatches(
                NonEvmHttp.parse("""{"data":{}}""").jsonObject,
                utxo(),
                bchAddress,
            ),
        )
    }
}
