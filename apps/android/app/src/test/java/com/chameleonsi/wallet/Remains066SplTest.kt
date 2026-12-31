package com.chameleonsi.wallet

import com.chameleonsi.wallet.nonevm.SolanaMessageCompiler
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.nonevm.SplTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/** remains066 item 5: SPL leg cap exact-size + confirmation honesty. */
class Remains066SplTest {
    private fun key(seed: Int) = ByteArray(32) { (seed + it).toByte() }

    private fun compiledSize(legs: Int, createAta: Boolean): Int {
        val owner = key(1); val mint = key(50); val dest = key(90)
        val instructions = mutableListOf<com.chameleonsi.wallet.nonevm.SolanaInstruction>()
        if (createAta) {
            instructions += SplTokens.createAtaIdempotentInstruction(
                owner, dest, key(130), mint, SolanaPrograms.TOKEN,
            )
        }
        repeat(legs) { i ->
            instructions += SplTokens.transferCheckedInstruction(
                key(170 + i), mint, dest, owner, BigInteger.ONE, 6,
                SolanaPrograms.TOKEN,
            )
        }
        val compiled = SolanaMessageCompiler.compile(owner, instructions, key(220))
        // 1-byte signature count + one 64-byte signature.
        return 65 + compiled.bytes.size
    }

    @Test fun capIsExactAtomicMaximum() {
        assertEquals(18, SplTokens.MAX_SEND_SOURCE_ACCOUNTS)
        for (create in listOf(true, false)) {
            for (legs in listOf(1, 12, 18, 19)) {
                assertEquals(
                    SplTokens.sendTxSizeBytes(legs, create),
                    compiledSize(legs, create),
                )
            }
        }
        assertTrue(compiledSize(18, true) <= 1232)
        assertTrue(compiledSize(19, true) > 1232)
    }

    @Test fun confirmationTimeoutThrowsNotFalse() {
        val src = listOf(
            File("src/main/java/com/chameleonsi/wallet/nonevm/NonEvmService.kt"),
            File("app/src/main/java/com/chameleonsi/wallet/nonevm/NonEvmService.kt"),
        ).first { it.exists() }.readText()
        val fn = src.substringAfter("suspend fun awaitSignature")
            .substringBefore("\n    // ----------")
        assertTrue("confirmation timed out" in fn)
        assertTrue("return false" !in fn)
    }
}
