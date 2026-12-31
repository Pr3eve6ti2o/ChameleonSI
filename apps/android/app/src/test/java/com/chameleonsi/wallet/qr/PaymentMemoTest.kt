package com.chameleonsi.wallet.qr

import com.chameleonsi.wallet.nonevm.Base58
import com.chameleonsi.wallet.nonevm.ExternalTransactionSigner
import com.chameleonsi.wallet.nonevm.SolanaKeys
import com.chameleonsi.wallet.nonevm.SolanaPayTransfer
import com.chameleonsi.wallet.nonevm.Shortvec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N-AT-03 / N-AT-05: memos and references reach the send, or the link is refused. */
class PaymentMemoTest {

    private val seed = ByteArray(32) { 7 }
    private fun key(n: Int) = Base58.encode(ByteArray(32) { n.toByte() })

    @Test
    fun solanaPayMemoIsSecondToLastAndReferencesAreReadOnlyOnTheTransfer() {
        val refs = listOf(key(9), key(3))
        val tx = SolanaPayTransfer.sign(seed, key(2), 1_000L, key(5), "INV123", refs)
        val parsed = ExternalTransactionSigner.parse(tx)
        val keys = parsed.staticKeys.map { Base58.encode(it) }
        val message = tx.copyOfRange(parsed.messageOffset, tx.size)
        assertTrue(SolanaKeys.verify(SolanaKeys.publicKey(seed), message, tx.copyOfRange(1, 65)))
        assertEquals(1, parsed.requiredSignatures)
        // Read-only non-signers are the tail: both references, System and Memo.
        assertEquals(4, message[2].toInt())
        assertTrue(keys.takeLast(4).containsAll(refs))
        var at = 3 + Shortvec.decode(message, 3).second + keys.size * 32 + 32
        assertEquals(2, message[at++].toInt())
        assertEquals(SolanaPayTransfer.MEMO_PROGRAM_B58, keys[message[at++].toInt()])
        assertEquals(0, message[at++].toInt())
        val memoLength = message[at++].toInt()
        assertArrayEquals("INV123".toByteArray(), message.copyOfRange(at, at + memoLength))
        at += memoLength
        assertEquals("11111111111111111111111111111111", keys[message[at++].toInt()])
        val count = message[at++].toInt()
        val accounts = (0 until count).map { keys[message[at + it].toInt()] }
        assertEquals(listOf(key(2)) + refs, accounts.drop(1))
    }

    @Test
    fun linksCarryTheirMemo() {
        val ton = "0:" + "ab".repeat(32)
        val link = PaymentLinks.parse("ton://transfer/$ton?amount=5&text=dep%20991")
        assertEquals("dep 991", (link as PaymentLinks.Parsed.Ok).memo)
        val solana = ScanRouting.classify("solana:${key(2)}?amount=1&memo=INV123&reference=${key(9)}")
        assertEquals("INV123", (solana as ScanRoute.SolanaPay).memo)
        assertNotNull(solana.references.single())
    }

    @Test
    fun memosThatCannotBeSignedAsShownRefuseTheLink() {
        val ton = "0:" + "ab".repeat(32)
        assertTrue(PaymentLinks.parse("ton://transfer/$ton?text=${"a".repeat(121)}") is PaymentLinks.Parsed.Fail)
        assertTrue(PaymentLinks.parse("ton://transfer/$ton?text=a%0Ab") is PaymentLinks.Parsed.Fail)
        assertTrue(PaymentLinks.parse("tron:TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t?memo=1") is PaymentLinks.Parsed.Fail)
    }
}
