package com.chameleonsi.wallet.nonevm

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * SPL tokens (G22): account parsing, identity (bundled known
 * mints + Metaplex metadata), prices, associated-token addresses
 * and transfer construction. Solana stops being a one-coin stub:
 * every token the wallet's SOL address holds in either token
 * program (classic + Token-2022) is listed, priced when a source
 * exists, and sendable through the production signer.
 *
 * Identity honesty: a mint we cannot name is shown as
 * "Unknown token" with its mint address — a name is never
 * invented. Prices come from DexScreener under the B20 rule
 * (deepest-liquidity pair involving the mint; inverted when the
 * mint is the quote side).
 */
data class SplTokenAccount(
    /** The token account's own address (base58). */
    val address: String,
    val mint: String,
    val owner: String,
    val rawAmount: BigInteger,
    val decimals: Int,
    /** The token program that owns the account (classic or 2022). */
    val tokenProgram: String,
    val frozen: Boolean,
)

/**
 * DEEPTEST: a user-added SPL token (add-by-mint, e.g. a
 * pump.fun coin before/without a balance). Persisted by
 * TokenRepository under the Solana sentinel chainId; the mint
 * is case-sensitive base58 and is stored exactly as entered.
 */
data class CustomSplToken(
    val mint: String,
    val symbol: String,
    val name: String,
    val decimals: Int,
    /** False when no metadata named the mint (honest unnamed). */
    val named: Boolean,
    /**
     * The token program that owns the mint (classic or
     * Token-2022), read from the mint account at add time
     * and persisted (Room v10). A Token-2022 mint's ATA and
     * transfers live under a different program — defaulting
     * a zero-balance custom to classic derived the WRONG
     * receive address and a send the network would reject.
     * Classic is the default only for rows/callers that
     * predate the field (pre-v10 rows carry NULL).
     */
    val tokenProgram: String = SolanaPrograms.TOKEN_B58,
)

/** DEEPTEST: add-by-mint preview — identity read from chain,
 *  price attempted (null = honestly unpriced, e.g. a fresh
 *  pump.fun coin with no qualifying DexScreener pair yet). */
data class SplTokenPreview(
    val token: CustomSplToken,
    val tokenProgram: String,
    val usdPrice: BigDecimal?,
)

/** A held SPL token, resolved for display: account + identity + price. */
data class SplHolding(
    val account: SplTokenAccount,
    val symbol: String,
    val name: String,
    /** False when neither the bundled table nor on-chain metadata names the mint. */
    val named: Boolean,
    val usdPrice: BigDecimal?,
    /** DEEPTEST: true when the user added this mint by hand —
     *  the remove affordance keys on exactly this. */
    val custom: Boolean = false,
    /** Remains batch C: every token account aggregated into
     *  this holding (same mint/decimals/program/frozen).
     *  [account] is the primary (largest) account carrying
     *  the summed rawAmount; a send above the primary's own
     *  balance is planned across these sources by
     *  [SplTokens.planTransfers] (one TransferChecked leg
     *  per source, one transaction). */
    val sourceAccounts: List<SplTokenAccount> = listOf(account),
) {
    val usdValue: BigDecimal?
        get() = usdPrice?.let { price ->
            BigDecimal(account.rawAmount).movePointLeft(account.decimals) * price
        }
}

object SplTokens {

    /** Bundled identities for the majors — offline, instant, and
     *  the fallback when a metadata account cannot be read. */
    val KNOWN_MINTS: Map<String, Pair<String, String>> = mapOf(
        "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v" to ("USDC" to "USD Coin"),
        "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB" to ("USDT" to "Tether USD"),
        "So11111111111111111111111111111111111111112" to ("wSOL" to "Wrapped SOL"),
        "mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So" to ("mSOL" to "Marinade Staked SOL"),
        "J1toso1uCk3RLmjorhTtrVwY9HJ7X8V9yYac6Y7kGCPn" to ("jitoSOL" to "Jito Staked SOL"),
        "JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN" to ("JUP" to "Jupiter"),
        "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263" to ("BONK" to "Bonk"),
        "EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm" to ("WIF" to "dogwifhat"),
        "HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3" to ("PYTH" to "Pyth Network"),
        "4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R" to ("RAY" to "Raydium"),
        "orcaEKTdK7LKz57vaAYr9QeNsVEPfiu6QeMU1kektZE" to ("ORCA" to "Orca"),
    )

    /**
     * Pure parse of a `getTokenAccountsByOwner` result requested
     * with encoding jsonParsed. Malformed entries are skipped, not
     * guessed at; zero-balance accounts are kept (the UI decides
     * what to show — a zero balance is a fact, not an error).
     */
    fun parseTokenAccounts(result: JsonElement): List<SplTokenAccount> {
        val values = result.jsonObject["value"]?.jsonArray ?: return emptyList()
        val seenAddresses = mutableSetOf<String>()
        return values.mapNotNull { entry ->
            runCatching {
                val obj = entry.jsonObject
                val address = obj["pubkey"]?.jsonPrimitive?.content ?: return@mapNotNull null
                val account = obj["account"]?.jsonObject ?: return@mapNotNull null
                val program = account["owner"]?.jsonPrimitive?.content ?: return@mapNotNull null
                // Remains batch C: the RPC reply is untrusted.
                // Only the two token programs may own a token
                // account (a foreign program id would later be
                // handed to ATA/transfer construction), every
                // address must be a canonical 32-byte pubkey,
                // the amount must be a real u64 (a negative or
                // over-u64 amount used to parse and then poison
                // totals/usdValue), decimals must be in the
                // range the rest of the wallet accepts (a
                // decimals of 999 or -1 mis-scales every figure
                // derived from the row), and only an initialized
                // or frozen account is a holding. A duplicated
                // account entry counts once — the same account
                // listed twice double-counted the balance.
                if (program != SolanaPrograms.TOKEN_B58 &&
                    program != SolanaPrograms.TOKEN_2022_B58
                ) {
                    return@mapNotNull null
                }
                if (!Base58.isValidPubkey(address)) return@mapNotNull null
                val info = account["data"]?.jsonObject?.get("parsed")?.jsonObject
                    ?.get("info")?.jsonObject ?: return@mapNotNull null
                val mint = info["mint"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                val owner = info["owner"]?.jsonPrimitive?.content
                    ?: return@mapNotNull null
                if (!isValidMint(mint) || !Base58.isValidPubkey(owner)) {
                    return@mapNotNull null
                }
                val state = info["state"]?.jsonPrimitive?.content
                if (state != "initialized" && state != "frozen") {
                    return@mapNotNull null
                }
                val amount = info["tokenAmount"]?.jsonObject ?: return@mapNotNull null
                val rawAmount = amount["amount"]?.jsonPrimitive?.content
                    ?.toBigIntegerOrNull() ?: return@mapNotNull null
                if (rawAmount.signum() < 0 || rawAmount > U64_MAX) {
                    return@mapNotNull null
                }
                val decimals = amount["decimals"]?.jsonPrimitive?.content
                    ?.toIntOrNull() ?: return@mapNotNull null
                if (decimals !in 0..18) return@mapNotNull null
                if (!seenAddresses.add(address)) return@mapNotNull null
                SplTokenAccount(
                    address = address,
                    mint = mint,
                    owner = owner,
                    rawAmount = rawAmount,
                    decimals = decimals,
                    tokenProgram = program,
                    frozen = state == "frozen",
                )
            }.getOrNull()
        }
    }

    private val U64_MAX: BigInteger = BigInteger("18446744073709551615")

    /** The associated token address for (owner, mint) under [tokenProgram]. */
    fun ataAddress(owner: String, mint: String, tokenProgram: String): String {
        val (address, _) = ProgramAddress.findProgramAddress(
            listOf(
                Base58.decode(owner),
                Base58.decode(tokenProgram),
                Base58.decode(mint),
            ),
            SolanaPrograms.ASSOCIATED_TOKEN,
        )
        return Base58.encode(address)
    }

    /**
     * Metaplex metadata PDA contents → (name, symbol). Layout:
     * key(1) ‖ updateAuthority(32) ‖ mint(32) ‖ name ‖ symbol ‖ …
     * where each string is a u32-LE length prefix + bytes, legacy
     * accounts padded with NULs to their fixed maxima — trimmed.
     * Returns null when the bytes do not parse; never a guess.
     */
    fun parseMetadata(data: ByteArray): Pair<String, String>? = runCatching {
        if (data.size < 65) return null
        var cursor = 65
        fun readString(): String {
            require(cursor + 4 <= data.size) { "metadata truncated" }
            val length = (data[cursor].toInt() and 0xff) or
                ((data[cursor + 1].toInt() and 0xff) shl 8) or
                ((data[cursor + 2].toInt() and 0xff) shl 16) or
                ((data[cursor + 3].toInt() and 0xff) shl 24)
            cursor += 4
            require(length in 0..1000 && cursor + length <= data.size) { "metadata string overruns" }
            val text = String(data, cursor, length, Charsets.UTF_8)
            cursor += length
            return text.trimEnd('\u0000', ' ').trim()
        }
        val name = readString()
        val symbol = readString()
        // Remains batch C: metadata is mint-controlled text
        // that gets rendered in rows and persisted for custom
        // tokens — the same control/bidi discipline the EVM
        // metadata path applies. A symbol that is only spoof
        // characters names nothing: null, never a guess.
        val cleanName = cleanTokenText(name).take(64).trim()
        val cleanSymbol = cleanTokenText(symbol).trim()
        if (cleanName.isEmpty() || cleanSymbol.isEmpty() ||
            cleanSymbol.length > 20 ||
            cleanSymbol.any { it.isWhitespace() }
        ) {
            null
        } else {
            cleanName to cleanSymbol
        }
    }.getOrNull()

    /** Strip ISO-control / bidi-override / zero-width spoof
     *  characters from mint/contract-controlled display text. */
    internal fun cleanTokenText(text: String): String = text.filterNot {
        it.isISOControl() || it.code in 0x202A..0x202E ||
            it.code in 0x2066..0x2069 ||
            it.code == 0x200B || it.code == 0xFEFF
    }

    /** An SPL mint's two authorities (PR-2): a null field is
     *  an EXACT read — the mint account itself says no such
     *  authority exists (a revoked mint authority means the
     *  supply is fixed; a missing freeze authority means
     *  balances cannot be frozen). */
    data class MintAuthorities(
        val mintAuthority: String?,
        val freezeAuthority: String?,
    )

    /**
     * PR-2: pure parse of an SPL mint account's raw data (the
     * base mint layout, identical for Token and Token-2022
     * before any extensions): mint-authority COption at 0
     * (u32-LE tag + 32-byte key), supply at 36, decimals at
     * 44, isInitialized at 45, freeze-authority COption at
     * 46. Returns null on anything that does not parse
     * exactly — short data, an uninitialised mint, a COption
     * tag other than 0/1 — never a partial guess.
     */
    fun parseMintAuthorities(data: ByteArray): MintAuthorities? {
        if (data.size < 82) return null
        if (data[45].toInt() != 1) return null // isInitialized
        fun coption(tagOffset: Int, keyOffset: Int): Pair<Boolean, String?> {
            val tag = (data[tagOffset].toInt() and 0xff) or
                ((data[tagOffset + 1].toInt() and 0xff) shl 8) or
                ((data[tagOffset + 2].toInt() and 0xff) shl 16) or
                ((data[tagOffset + 3].toInt() and 0xff) shl 24)
            return when (tag) {
                0 -> true to null
                1 -> true to Base58.encode(data.copyOfRange(keyOffset, keyOffset + 32))
                else -> false to null
            }
        }
        val (mintOk, mintAuthority) = coption(0, 4)
        if (!mintOk) return null
        val (freezeOk, freezeAuthority) = coption(46, 50)
        if (!freezeOk) return null
        return MintAuthorities(mintAuthority, freezeAuthority)
    }

    /** The metadata program address for a mint (for the account read). */
    fun metadataAddress(mint: String): String {
        val program = Base58.decode(METADATA_PROGRAM_B58)
        val (address, _) = ProgramAddress.findProgramAddress(
            listOf(
                "metadata".toByteArray(Charsets.US_ASCII),
                program,
                Base58.decode(mint),
            ),
            program,
        )
        return Base58.encode(address)
    }

    const val METADATA_PROGRAM_B58 = "metaqbxxUerdq28cj1RbAWkYQm3ybzjb6a8bt518x1s"

    /**
     * DexScreener tokens-endpoint price for a mint: the deepest
     * solana pair involving the mint. Base side → priceUsd
     * directly; quote side → derived from the base token's USD
     * price and priceNative. Null when no pair qualifies — the
     * holding then shows no figure rather than a stale one.
     */
    fun parseDexPrice(root: JsonObject, mint: String): BigDecimal? {
        val pairs = root["pairs"]?.jsonArray ?: return null
        var bestBase: Pair<BigDecimal, BigDecimal>? = null // liquidity -> price
        var bestQuote: Triple<BigDecimal, BigDecimal, BigDecimal>? = null // liquidity, baseUsd, priceNative
        for (el in pairs) {
            val pair = runCatching { el.jsonObject }.getOrNull() ?: continue
            if (pair["chainId"]?.jsonPrimitive?.content != "solana") continue
            val liquidity = pair["liquidity"]?.jsonObject?.get("usd")?.jsonPrimitive?.content
                ?.toBigDecimalOrNull()?.takeIf { it.signum() >= 0 }
                ?: BigDecimal.ZERO
            val baseAddress = pair["baseToken"]?.jsonObject?.get("address")
                ?.jsonPrimitive?.content
            val quoteAddress = pair["quoteToken"]?.jsonObject?.get("address")
                ?.jsonPrimitive?.content
            val priceUsd = pair["priceUsd"]?.jsonPrimitive?.content
                ?.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            // A self-pair (mint on both sides) prices nothing.
            if (baseAddress != null && baseAddress == quoteAddress) continue
            when (mint) {
                baseAddress -> if (priceUsd != null) {
                    // SA-06: local snapshot, no force-unwrap.
                    val currentBest = bestBase
                    if (currentBest == null || liquidity > currentBest.first) {
                        bestBase = liquidity to priceUsd
                    }
                }
                quoteAddress -> {
                    val priceNative = pair["priceNative"]?.jsonPrimitive?.content
                        ?.toBigDecimalOrNull()
                    if (priceUsd != null && priceNative != null && priceNative.signum() > 0) {
                        val currentBest = bestQuote
                        if (currentBest == null || liquidity > currentBest.first) {
                            bestQuote = Triple(liquidity, priceUsd, priceNative)
                        }
                    }
                }
            }
        }
        // Remains batch C: the deepest pair involving the mint
        // prices it (the B20 rule in the header) — a shallow
        // base-side pool used to beat a deep quote-side pool
        // purely for being base-side. Tie keeps base (direct
        // price, no division). The quote derivation keeps
        // significant digits, not a fixed scale: scale-12
        // division rounded a sub-1e-12 memecoin price to
        // exactly zero, which then rendered as a real $0.
        val base = bestBase
        val quote = bestQuote
        return when {
            base != null && (quote == null || base.first >= quote.first) ->
                base.second
            quote != null -> quote.second.divide(
                quote.third,
                java.math.MathContext(18, RoundingMode.HALF_UP),
            )
            else -> null
        }
    }

    // ---------- Multi-source send planning ----------

    /** One TransferChecked leg of a multi-source send. */
    data class TransferLeg(
        val source: SplTokenAccount,
        val rawAmount: BigInteger,
    )

    /** Cap on source accounts per send transaction.
     *  remains066 exact size: a legacy transaction is
     *  1232 bytes; worst case (recipient-ATA create +
     *  N TransferChecked legs, all source keys distinct)
     *  is 336 + 49N bytes, so 18 legs = 1218 bytes fit
     *  atomically and 19 = 1267 do not. The old cap of
     *  12 refused sends one transaction could carry.
     *  Beyond 18 the send still refuses cleanly —
     *  multi-transaction chunking is not wired (it needs
     *  non-atomic disclosure + resume, see remains066
     *  report), never a partial silent send. */
    const val MAX_SEND_SOURCE_ACCOUNTS: Int = 18

    /**
     * remains067: multi-transaction chunking behind
     * gates. One send may span up to [MAX_SEND_CHUNKS]
     * sequential transactions of at most
     * [MAX_SEND_SOURCE_ACCOUNTS] legs each; beyond that
     * it still refuses cleanly. Chunked sends are NOT
     * atomic — the form states that and requires an
     * acknowledgement before arming, each chunk is
     * confirmed before the next is signed, and a
     * mid-send failure reports exactly how much landed.
     */
    const val MAX_SEND_CHUNKS: Int = 8
    const val MAX_SEND_LEGS: Int =
        MAX_SEND_SOURCE_ACCOUNTS * MAX_SEND_CHUNKS

    /** Exact worst-case legacy tx size for [legs] legs. */
    fun sendTxSizeBytes(legs: Int, createAta: Boolean): Int =
        (if (createAta) 336 else 230) + 49 * legs

    /** Why a send cannot proceed, judged BEFORE the tap. */
    enum class SendPreflight {
        OK, FROZEN, UNSAFE_SOURCE, INSUFFICIENT, TOO_MANY_SOURCES,
    }

    /**
     * The send form's preflight: the same refusals
     * [planTransfers] would throw after the tap (frozen,
     * mismatched/frozen source, amount above the spendable
     * total, more legs than one transaction carries),
     * judged up front so the form can disable + banner
     * instead of arming a button that only fails inside
     * splSend. A null/non-positive [rawAmount] is not a
     * refusal — the form already disables on no amount,
     * and no banner nags before the user types — except
     * the amount-independent FROZEN/UNSAFE_SOURCE states,
     * which refuse at any amount. Pure; planTransfers
     * remains the signing-path authority.
     */
    fun sendPreflight(
        holding: SplHolding,
        rawAmount: BigInteger?,
    ): SendPreflight {
        val primary = holding.account
        if (primary.frozen) return SendPreflight.FROZEN
        val sources = holding.sourceAccounts
            .distinctBy { it.address }
            .filter { it.rawAmount.signum() > 0 }
        if (sources.any { source ->
                source.mint != primary.mint ||
                    source.decimals != primary.decimals ||
                    source.tokenProgram != primary.tokenProgram ||
                    source.owner != primary.owner ||
                    source.frozen
            }
        ) {
            return SendPreflight.UNSAFE_SOURCE
        }
        if (rawAmount == null || rawAmount.signum() <= 0) {
            return SendPreflight.OK
        }
        val total = sources.fold(BigInteger.ZERO) { acc, s ->
            acc + s.rawAmount
        }
        if (rawAmount > total) return SendPreflight.INSUFFICIENT
        var remaining = rawAmount
        var legs = 0
        for (source in sources.sortedWith(
            compareByDescending<SplTokenAccount> { it.rawAmount }
                .thenBy { it.address },
        )) {
            if (remaining.signum() == 0) break
            remaining -= minOf(source.rawAmount, remaining)
            legs++
        }
        if (legs > MAX_SEND_LEGS) {
            return SendPreflight.TOO_MANY_SOURCES
        }
        return SendPreflight.OK
    }

    /** Transactions a send of [rawAmount] needs (1 = atomic). */
    fun sendChunkCount(
        holding: SplHolding,
        rawAmount: BigInteger?,
    ): Int {
        if (rawAmount == null || rawAmount.signum() <= 0) return 1
        val sources = holding.sourceAccounts
            .distinctBy { it.address }
            .filter { it.rawAmount.signum() > 0 }
            .sortedWith(
                compareByDescending<SplTokenAccount> { it.rawAmount }
                    .thenBy { it.address },
            )
        var remaining = rawAmount
        var legs = 0
        for (source in sources) {
            if (remaining.signum() == 0) break
            remaining -= minOf(source.rawAmount, remaining)
            legs++
        }
        if (remaining.signum() > 0) return 1
        return maxOf(
            1,
            (legs + MAX_SEND_SOURCE_ACCOUNTS - 1) /
                MAX_SEND_SOURCE_ACCOUNTS,
        )
    }

    /**
     * Plan a send of [rawAmount] across [holding]'s source
     * accounts (largest first, fewest legs). Every source
     * must be the same mint/decimals/program/owner as the
     * holding and unfrozen — a mismatched or frozen source
     * is never silently spent from; duplicate account
     * entries count once. Refusals are clean authored
     * lines (the send error presentation passes them
     * through), never a partial plan.
     */
    fun planTransfers(
        holding: SplHolding,
        rawAmount: BigInteger,
    ): List<TransferLeg> {
        val legs = planLegs(holding, rawAmount)
        if (legs.size > MAX_SEND_SOURCE_ACCOUNTS) {
            throw IllegalStateException(
                "This balance is spread across too many " +
                    "accounts to send at once. Send a smaller " +
                    "amount first.",
            )
        }
        return legs
    }

    /**
     * remains067: the chunked plan — legs grouped into
     * sequential transactions of at most
     * [MAX_SEND_SOURCE_ACCOUNTS], at most
     * [MAX_SEND_CHUNKS] transactions. Same validation
     * and refusals as [planTransfers]; the caller must
     * confirm each chunk before signing the next and
     * must have disclosed non-atomicity (the form's
     * acknowledgement gate).
     */
    fun planChunkedTransfers(
        holding: SplHolding,
        rawAmount: BigInteger,
    ): List<List<TransferLeg>> {
        val legs = planLegs(holding, rawAmount)
        if (legs.size > MAX_SEND_LEGS) {
            throw IllegalStateException(
                "This balance is spread across too many " +
                    "accounts to send at once. Send a smaller " +
                    "amount first.",
            )
        }
        return legs.chunked(MAX_SEND_SOURCE_ACCOUNTS)
    }

    private fun planLegs(
        holding: SplHolding,
        rawAmount: BigInteger,
    ): List<TransferLeg> {
        require(rawAmount.signum() > 0) { "Amount must be above zero." }
        val primary = holding.account
        if (primary.frozen) {
            throw IllegalStateException(
                "This balance is frozen and can't be sent.",
            )
        }
        val sources = holding.sourceAccounts
            .distinctBy { it.address }
            .filter { it.rawAmount.signum() > 0 }
        for (source in sources) {
            require(
                source.mint == primary.mint &&
                    source.decimals == primary.decimals &&
                    source.tokenProgram == primary.tokenProgram &&
                    source.owner == primary.owner &&
                    !source.frozen,
            ) {
                "This balance can't be sent safely right now. " +
                    "Refresh and try again."
            }
        }
        val total = sources.fold(BigInteger.ZERO) { acc, s ->
            acc + s.rawAmount
        }
        if (rawAmount > total) {
            throw IllegalStateException(
                "This balance is lower than the amount to send.",
            )
        }
        val legs = mutableListOf<TransferLeg>()
        var remaining = rawAmount
        for (source in sources.sortedWith(
            compareByDescending<SplTokenAccount> { it.rawAmount }
                .thenBy { it.address },
        )) {
            if (remaining.signum() == 0) break
            val take = minOf(source.rawAmount, remaining)
            legs += TransferLeg(source, take)
            remaining -= take
        }
        check(remaining.signum() == 0) { "send plan incomplete" }
        return legs
    }

    // ---------- Instructions ----------

    /** Create the recipient's ATA if it does not exist yet (idempotent). */
    fun createAtaIdempotentInstruction(
        payer: ByteArray,
        ata: ByteArray,
        owner: ByteArray,
        mint: ByteArray,
        tokenProgram: ByteArray,
    ): SolanaInstruction = SolanaInstruction(
        programId = SolanaPrograms.ASSOCIATED_TOKEN,
        accounts = listOf(
            AccountMeta(payer, isSigner = true, isWritable = true),
            AccountMeta(ata, isSigner = false, isWritable = true),
            AccountMeta(owner, isSigner = false, isWritable = false),
            AccountMeta(mint, isSigner = false, isWritable = false),
            AccountMeta(SolanaPrograms.SYSTEM, isSigner = false, isWritable = false),
            AccountMeta(tokenProgram, isSigner = false, isWritable = false),
        ),
        data = byteArrayOf(1),
    )

    /** SPL TransferChecked: moves [rawAmount] of [mint] source → destination. */
    fun transferCheckedInstruction(
        source: ByteArray,
        mint: ByteArray,
        destination: ByteArray,
        owner: ByteArray,
        rawAmount: BigInteger,
        decimals: Int,
        tokenProgram: ByteArray,
    ): SolanaInstruction {
        require(rawAmount.signum() > 0) { "transfer amount must be positive" }
        require(rawAmount <= BigInteger("18446744073709551615")) { "amount exceeds u64" }
        return SolanaInstruction(
            programId = tokenProgram,
            accounts = listOf(
                AccountMeta(source, isSigner = false, isWritable = true),
                AccountMeta(mint, isSigner = false, isWritable = false),
                AccountMeta(destination, isSigner = false, isWritable = true),
                AccountMeta(owner, isSigner = true, isWritable = false),
            ),
            data = byteArrayOf(12) + LeWriter.u64(rawAmount.toLong()) + byteArrayOf(decimals.toByte()),
        )
    }

    /** Display label for an unnamed mint: "Token · EPjF…t1v". */
    fun unnamedLabel(mint: String): String =
        "Token · ${mint.take(4)}…${mint.takeLast(4)}"

    /** BH-702: the honest symbol for an unnamed mint.
     *  Never the mint prefix dressed as a ticker
     *  ("DTCI" for DtcicPCK…pump — an invented identity
     *  the wallet then used everywhere). */
    const val UNKNOWN_SYMBOL: String = "Unknown"

    // ---------- DEEPTEST: add-by-mint ----------

    /**
     * A mint address is canonical base58 for exactly 32 bytes.
     * Re-encoding must reproduce the input — that rejects
     * non-canonical padding variants of the same key, and the
     * length bound rejects EVM hex pasted into the mint field.
     */
    fun isValidMint(text: String): Boolean {
        val mint = text.trim()
        if (mint.length !in 32..44) return false
        val decoded = runCatching { Base58.decode(mint) }.getOrNull() ?: return false
        return decoded.size == 32 && Base58.encode(decoded) == mint
    }

    /** What a mint account read proves: decimals + token program. */
    data class MintInfo(val decimals: Int, val tokenProgram: String)

    /**
     * Pure parse of a jsonParsed getAccountInfo `value` for a
     * mint. Null unless the account is owned by a token
     * program (classic or Token-2022), parses as type "mint",
     * is initialized, and carries sane decimals — a wallet
     * address or a token ACCOUNT pasted as a "mint" refuses
     * here instead of being added as a fake token.
     */
    fun parseMintInfo(value: JsonElement?): MintInfo? {
        val obj = runCatching { value?.jsonObject }.getOrNull() ?: return null
        val owner = obj["owner"]?.jsonPrimitive?.content ?: return null
        if (owner != SolanaPrograms.TOKEN_B58 && owner != SolanaPrograms.TOKEN_2022_B58) {
            return null
        }
        val parsed = obj["data"]?.jsonObject?.get("parsed")?.jsonObject ?: return null
        if (parsed["type"]?.jsonPrimitive?.content != "mint") return null
        val info = parsed["info"]?.jsonObject ?: return null
        if (info["isInitialized"]?.jsonPrimitive?.content == "false") return null
        val decimals = info["decimals"]?.jsonPrimitive?.content?.toIntOrNull()
            ?: return null
        if (decimals !in 0..18) return null
        return MintInfo(decimals, owner)
    }

    /**
     * Remains batch C: one holding per mint. The same mint
     * held in several token accounts (ATA + a non-ATA account
     * an airdrop created, a second account from another app)
     * used to list as duplicate partial rows — split balance,
     * split value, and a send capped at whichever row was
     * tapped. Accounts aggregate only when summing is exact
     * and honest: same mint, same decimals (a decimals
     * disagreement is never summed mis-scaled), same token
     * program (the send source's program), and same frozen
     * state (frozen funds are not spendable and must not
     * inflate the spendable row). The primary account is the
     * largest; identity prefers a named member, price prefers
     * the primary's then any member's. A singleton group is
     * returned untouched. Order follows first appearance.
     */
    fun aggregateHoldings(discovered: List<SplHolding>): List<SplHolding> {
        if (discovered.size < 2) return discovered
        val groups = LinkedHashMap<List<Any>, MutableList<SplHolding>>()
        for (holding in discovered) {
            val a = holding.account
            val key = listOf<Any>(a.mint, a.decimals, a.tokenProgram, a.frozen)
            groups.getOrPut(key) { mutableListOf() } += holding
        }
        return groups.values.map { group ->
            if (group.size == 1) {
                group.single()
            } else {
                val primary = group.maxWithOrNull(
                    compareBy<SplHolding> { it.account.rawAmount }
                        .thenBy { it.account.address },
                ) ?: group.first()
                val total = group.fold(BigInteger.ZERO) { acc, h ->
                    acc + h.account.rawAmount
                }
                val namedMember = group.firstOrNull { it.named }
                primary.copy(
                    account = primary.account.copy(rawAmount = total),
                    symbol = namedMember?.symbol ?: primary.symbol,
                    name = namedMember?.name ?: primary.name,
                    named = namedMember != null,
                    usdPrice = primary.usdPrice
                        ?: group.firstNotNullOfOrNull { it.usdPrice },
                    custom = group.any { it.custom },
                    sourceAccounts = group.map { it.account },
                )
            }
        }
    }

    /**
     * Merge user-added mints into the discovered holdings:
     * a custom mint already held keeps its real account (and
     * is flagged custom so it can be removed); a custom mint
     * with no token account yet appears as an honest zero
     * holding — balance 0 is a fact, price may be null
     * (unpriced, never a fake $0.00-as-real). [priceFor] is
     * consulted only for the zero holdings.
     *
     * Remains batch C: discovered holdings aggregate per
     * mint first (see [aggregateHoldings]) — including when
     * there are no customs, which previously returned the
     * duplicate rows untouched — and duplicate custom rows
     * for one mint collapse to the first, so a corrupt or
     * double-saved custom can never mint a second zero row.
     */
    fun mergeCustomHoldings(
        discovered: List<SplHolding>,
        customs: List<CustomSplToken>,
        owner: String,
        priceFor: (String) -> BigDecimal?,
    ): List<SplHolding> {
        val aggregated = aggregateHoldings(discovered)
        if (customs.isEmpty()) return aggregated
        val uniqueCustoms = customs.distinctBy { it.mint }
        val customMints = uniqueCustoms.map { it.mint }.toSet()
        val flagged = aggregated.map {
            if (it.account.mint in customMints) it.copy(custom = true) else it
        }
        val heldMints = aggregated.map { it.account.mint }.toSet()
        val zeroHoldings = uniqueCustoms.filter { it.mint !in heldMints }.map { token ->
            // The mint's own program (persisted at add time):
            // a Token-2022 custom's ATA is derived under
            // Token-2022, never classic. A corrupt/foreign
            // stored program falls back to classic rather
            // than deriving an address under a program that
            // does not own the mint.
            val program = token.tokenProgram.takeIf {
                it == SolanaPrograms.TOKEN_B58 ||
                    it == SolanaPrograms.TOKEN_2022_B58
            } ?: SolanaPrograms.TOKEN_B58
            SplHolding(
                account = SplTokenAccount(
                    // No token account exists yet; the ATA is
                    // where a balance would land, so it is the
                    // honest address to show/receive to.
                    address = runCatching {
                        ataAddress(owner, token.mint, program)
                    }.getOrDefault(token.mint),
                    mint = token.mint,
                    owner = owner,
                    rawAmount = BigInteger.ZERO,
                    decimals = token.decimals,
                    tokenProgram = program,
                    frozen = false,
                ),
                symbol = token.symbol,
                name = token.name,
                named = token.named,
                usdPrice = priceFor(token.mint),
                custom = true,
            )
        }
        return flagged + zeroHoldings
    }
}
