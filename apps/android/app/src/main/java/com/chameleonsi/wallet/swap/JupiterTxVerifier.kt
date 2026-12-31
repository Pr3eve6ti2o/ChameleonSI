package com.chameleonsi.wallet.swap

import com.chameleonsi.wallet.nonevm.Base58
import com.chameleonsi.wallet.nonevm.ProgramAddress
import com.chameleonsi.wallet.nonevm.Shortvec
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import java.math.BigInteger

/**
 * N-AT-12: a Jupiter-built swap transaction is checked against
 * the reviewed quote before it is signed — it used to be signed
 * as-is, so a compromised or substituted /swap response could
 * drain the wallet while the review showed the honest quote.
 *
 * The message is parsed (legacy and v0) and every instruction
 * must be one a Jupiter swap legitimately contains:
 *
 *  - ComputeBudget limit/price only;
 *  - AssociatedToken create/create-idempotent for the owner;
 *  - System transfer only as the wSOL wrap: owner → owner's own
 *    wSOL associated account, no more than the quoted input
 *    when the input is SOL, and none at all otherwise;
 *  - Token/Token-2022 syncNative/closeAccount only on the
 *    owner's wSOL account (unwrap) — a top-level transfer,
 *    approve or close of anything else is refused, because
 *    the route's token moves happen inside the Jupiter
 *    program by CPI, never as top-level instructions;
 *  - the Jupiter aggregator program, whose route instruction
 *    tail (inAmount, quotedOutAmount, slippageBps) must equal
 *    the reviewed quote exactly.
 *
 * Anything else — an unknown program, an unknown Jupiter
 * instruction, a second signer, a fee payer who is not the
 * owner, an account that only exists in an address lookup
 * table where a drain check needs it resolved — refuses.
 * Refusal is a plain reason string; null means verified.
 */
object JupiterTxVerifier {

    const val JUPITER_PROGRAM = "JUP6LkbZbjS1jKKwapdHNy74zcZ3tLUZoi5QNyVTaV4"
    const val COMPUTE_BUDGET_PROGRAM = "ComputeBudget111111111111111111111111111111"
    const val WSOL_MINT = "So11111111111111111111111111111111111111112"

    // Anchor discriminators: sha256("global:<name>")[0..8].
    private val ROUTE_DISCRIMINATORS: List<ByteArray> = listOf(
        byteArrayOf(229.toByte(), 23, 203.toByte(), 151.toByte(), 122, 227.toByte(), 173.toByte(), 42),
        byteArrayOf(193.toByte(), 32, 155.toByte(), 51, 65, 214.toByte(), 156.toByte(), 129.toByte()),
    )

    private data class Instruction(
        val programIndex: Int,
        val accountIndexes: List<Int>,
        val data: ByteArray,
    )

    private class Reader(val bytes: ByteArray, var cursor: Int) {
        fun u8(): Int {
            require(cursor < bytes.size) { "truncated" }
            return bytes[cursor++].toInt() and 0xff
        }

        fun take(count: Int): ByteArray {
            require(count >= 0 && cursor + count <= bytes.size) { "truncated" }
            val out = bytes.copyOfRange(cursor, cursor + count)
            cursor += count
            return out
        }

        fun shortvec(): Int {
            val (value, length) = Shortvec.decode(bytes, cursor)
            cursor += length
            return value
        }
    }

    /**
     * Null when [transaction] is exactly a Jupiter swap for
     * [quote] by [owner]; otherwise the plain refusal reason.
     */
    fun verify(
        transaction: ByteArray,
        quote: JupiterClient.Quote,
        owner: String,
    ): String? {
        val ownerBytes = runCatching { Base58.decode(owner) }.getOrNull()
            ?.takeIf { it.size == 32 }
            ?: return "The swap owner address is not valid. Nothing was signed."
        return try {
            verifyParsed(transaction, quote, ownerBytes)
        } catch (e: Exception) {
            "This swap transaction could not be checked against the quote. Nothing was signed."
        }
    }

    private fun verifyParsed(
        transaction: ByteArray,
        quote: JupiterClient.Quote,
        ownerBytes: ByteArray,
    ): String? {
        val (sigCount, sigLen) = Shortvec.decode(transaction, 0)
        val reader = Reader(transaction, sigLen + sigCount * 64)
        require(reader.cursor < transaction.size) { "no message" }
        var versioned = false
        if (transaction[reader.cursor].toInt() and 0x80 != 0) {
            require(transaction[reader.cursor].toInt() and 0x7f == 0) { "version" }
            versioned = true
            reader.cursor++
        }
        val requiredSignatures = reader.u8()
        reader.u8() // readonly signed
        reader.u8() // readonly unsigned
        val keyCount = reader.shortvec()
        require(keyCount in 1..256) { "key count" }
        val keys = List(keyCount) { reader.take(32) }
        reader.take(32) // recent blockhash
        val instructionCount = reader.shortvec()
        require(instructionCount in 1..64) { "instruction count" }
        val instructions = List(instructionCount) {
            val programIndex = reader.u8()
            val accountCount = reader.shortvec()
            require(accountCount <= 64) { "account count" }
            val accounts = List(accountCount) { reader.u8() }
            val dataLength = reader.shortvec()
            require(dataLength <= 1232) { "data length" }
            Instruction(programIndex, accounts, reader.take(dataLength))
        }
        if (versioned) {
            // Address lookup tables: the accounts they name are
            // not resolvable offline, so drain-sensitive checks
            // below refuse any instruction that references one.
            val lookupCount = reader.shortvec()
            require(lookupCount <= 16) { "lookup count" }
            repeat(lookupCount) {
                reader.take(32)
                val writable = reader.shortvec()
                reader.take(writable)
                val readonly = reader.shortvec()
                reader.take(readonly)
            }
        }
        require(reader.cursor == transaction.size) { "trailing bytes" }
        require(sigCount >= requiredSignatures) { "signature block" }

        fun refuse(what: String): String =
            "This swap transaction does not match the reviewed quote ($what). Nothing was signed."

        if (requiredSignatures != 1) return refuse("more than one signer")
        if (!keys[0].contentEquals(ownerBytes)) return refuse("the fee payer is not you")

        val jupiter = Base58.decode(JUPITER_PROGRAM)
        val computeBudget = Base58.decode(COMPUTE_BUDGET_PROGRAM)
        val wsolAta = ProgramAddress.findProgramAddress(
            listOf(ownerBytes, SolanaPrograms.TOKEN, Base58.decode(WSOL_MINT)),
            SolanaPrograms.ASSOCIATED_TOKEN,
        ).first

        fun keyAt(index: Int): ByteArray? = keys.getOrNull(index)
        fun accountKey(instruction: Instruction, position: Int): ByteArray? =
            instruction.accountIndexes.getOrNull(position)?.let { keyAt(it) }

        var routeInstructions = 0
        for (instruction in instructions) {
            val program = keyAt(instruction.programIndex)
                ?: return refuse("an instruction program is not in the transaction")
            when {
                program.contentEquals(computeBudget) -> {
                    // SetComputeUnitLimit (2) / SetComputeUnitPrice (3) only.
                    val kind = instruction.data.firstOrNull()?.toInt()?.and(0xff)
                    if (kind != 2 && kind != 3) return refuse("a compute-budget instruction")
                }
                program.contentEquals(SolanaPrograms.ASSOCIATED_TOKEN) -> {
                    // Create (0) / CreateIdempotent (1): payer and
                    // owner must both be the wallet owner.
                    val kind = instruction.data.firstOrNull()?.toInt()?.and(0xff) ?: 0
                    if (kind != 0 && kind != 1) return refuse("an associated-token instruction")
                    val payer = accountKey(instruction, 0)
                    val ataOwner = accountKey(instruction, 2)
                    if (payer == null || !payer.contentEquals(ownerBytes) ||
                        ataOwner == null || !ataOwner.contentEquals(ownerBytes)
                    ) {
                        return refuse("a token account for someone else")
                    }
                }
                program.contentEquals(SolanaPrograms.SYSTEM) -> {
                    // Only the wSOL wrap transfer.
                    if (instruction.data.size != 12 ||
                        leU32(instruction.data, 0) != 2L
                    ) {
                        return refuse("a system instruction that is not the SOL wrap")
                    }
                    val from = accountKey(instruction, 0)
                    val to = accountKey(instruction, 1)
                    if (from == null || !from.contentEquals(ownerBytes) ||
                        to == null || !to.contentEquals(wsolAta)
                    ) {
                        return refuse("a SOL transfer that is not the wrap")
                    }
                    if (quote.inputMint != WSOL_MINT) {
                        return refuse("a SOL wrap the quote does not need")
                    }
                    val lamports = leU64(instruction.data, 4)
                    if (lamports > quote.inAmount) {
                        return refuse("a SOL wrap larger than the quoted input")
                    }
                }
                program.contentEquals(SolanaPrograms.TOKEN) ||
                    program.contentEquals(SolanaPrograms.TOKEN_2022) -> {
                    // SyncNative (17) / CloseAccount (9) on the
                    // owner's wSOL account only (wrap/unwrap).
                    val kind = instruction.data.firstOrNull()?.toInt()?.and(0xff)
                    if (kind != 17 && kind != 9) {
                        return refuse("a token instruction outside the swap route")
                    }
                    val account = accountKey(instruction, 0)
                    if (account == null || !account.contentEquals(wsolAta)) {
                        return refuse("a token account that is not your wrapped SOL")
                    }
                    if (kind == 9) {
                        val destination = accountKey(instruction, 1)
                        val authority = accountKey(instruction, 2)
                        if (destination == null ||
                            !destination.contentEquals(ownerBytes) ||
                            authority == null ||
                            !authority.contentEquals(ownerBytes)
                        ) {
                            return refuse("a wrapped-SOL close to someone else")
                        }
                    }
                }
                program.contentEquals(jupiter) -> {
                    routeInstructions++
                    val data = instruction.data
                    val known = ROUTE_DISCRIMINATORS.any { discriminator ->
                        data.size >= discriminator.size &&
                            data.copyOfRange(0, discriminator.size)
                                .contentEquals(discriminator)
                    }
                    if (!known) return refuse("an unknown Jupiter instruction")
                    // Tail: inAmount u64 ‖ quotedOutAmount u64 ‖
                    // slippageBps u16 ‖ platformFeeBps u8.
                    if (data.size < 8 + 19) return refuse("a short Jupiter route")
                    val tail = data.size - 19
                    if (leU64(data, tail) != quote.inAmount ||
                        leU64(data, tail + 8) != quote.outAmount ||
                        leU16(data, tail + 16) != quote.slippageBps
                    ) {
                        return refuse("route amounts that differ from the quote")
                    }
                }
                else -> return refuse("an instruction for another program")
            }
        }
        if (routeInstructions == 0) return refuse("no Jupiter route instruction")
        return null
    }

    private fun leU16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xff) or
            ((data[offset + 1].toInt() and 0xff) shl 8)

    private fun leU32(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) {
            value = value or ((data[offset + i].toLong() and 0xff) shl (8 * i))
        }
        return value
    }

    private fun leU64(data: ByteArray, offset: Int): BigInteger {
        var value = BigInteger.ZERO
        for (i in 7 downTo 0) {
            value = value.shiftLeft(8)
                .or(BigInteger.valueOf(data[offset + i].toLong() and 0xff))
        }
        return value
    }
}
