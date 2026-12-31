package com.chameleonsi.wallet.swap

import java.math.BigInteger

/**
 * A-T1: field-by-field decode of a same-chain LI.FI swap (the Diamond's
 * GenericSwapFacetV3 / GenericSwapFacet), mirroring the web wallet's
 * swap-calldata.ts. Only these functions are accepted; anything else,
 * or anything that does not parse, is not bound.
 */
object SameChainCalldata {

    /** Selector to "takes one SwapData, not an array". */
    private val SELECTORS: Map<String, Boolean> = mapOf(
        "4666fc80" to true, // swapTokensSingleV3ERC20ToERC20
        "733214a3" to true, // swapTokensSingleV3ERC20ToNative
        "af7060fd" to true, // swapTokensSingleV3NativeToERC20
        "5fd9ae2e" to false, // swapTokensMultipleV3ERC20ToERC20
        "2c57e884" to false, // swapTokensMultipleV3ERC20ToNative
        "736eac0b" to false, // swapTokensMultipleV3NativeToERC20
        "4630a0d8" to false, // swapTokensGeneric
    )

    private data class Swap(
        val sending: String,
        val receiving: String,
        val fromAmount: BigInteger,
        val requiresDeposit: Boolean,
    )

    private const val MAX_SWAPS = 32

    /**
     * True only when the call pays [owner] at least [quote]'s reviewed
     * minimum of its receive token, and pulls exactly its pay amount of
     * its pay token.
     */
    fun binds(quote: SwapQuote, owner: String): Boolean =
        runCatching { check(quote, owner) }.getOrDefault(false)

    private fun check(quote: SwapQuote, owner: String): Boolean {
        val hex = quote.txData.lowercase().removePrefix("0x")
        if (hex.length < 8 || hex.length % 2 != 0) return false
        val single = SELECTORS[hex.substring(0, 8)] ?: return false
        val args = hex.substring(8)

        // Every read is bounds-checked by substring; a bad offset throws.
        fun word(at: Int): BigInteger = BigInteger(args.substring(at * 2, at * 2 + 64), 16)
        fun offset(at: Int): Int {
            val value = word(at)
            require(value <= BigInteger.valueOf(args.length / 2L) && value.toInt() % 32 == 0)
            return value.toInt()
        }
        fun address(at: Int): String {
            val value = word(at)
            require(value.bitLength() <= 160)
            return "0x" + value.toString(16).padStart(40, '0')
        }
        fun bool(at: Int): Boolean {
            val value = word(at)
            require(value.bitLength() <= 1)
            return value.signum() == 1
        }
        fun swapAt(at: Int) = Swap(
            sending = address(at + 64),
            receiving = address(at + 96),
            fromAmount = word(at + 128),
            requiresDeposit = bool(at + 192),
        )

        // (bytes32 id, string, string, address receiver, uint256 minOut, SwapData[] | SwapData)
        val receiver = address(96)
        val minOut = word(128)
        val at = offset(160)
        val swaps = if (single) {
            // The single-swap entry points always pull fromAmount.
            listOf(swapAt(at).copy(requiresDeposit = true))
        } else {
            val count = word(at)
            require(count.signum() > 0 && count <= BigInteger.valueOf(MAX_SWAPS.toLong()))
            val heads = at + 32
            List(count.toInt()) { swapAt(heads + offset(heads + it * 32)) }
        }

        val deposits = swaps.filter { it.requiresDeposit }
        return receiver.equals(owner, ignoreCase = true) &&
            quote.toAmountMin.signum() > 0 &&
            minOut >= quote.toAmountMin &&
            sameToken(swaps.last().receiving, quote.toToken) &&
            swaps.first().requiresDeposit &&
            sameToken(swaps.first().sending, quote.fromToken) &&
            deposits.all { sameToken(it.sending, quote.fromToken) } &&
            deposits.fold(BigInteger.ZERO) { sum, swap -> sum + swap.fromAmount } == quote.fromAmount
    }

    private fun sameToken(a: String, b: String): Boolean =
        a.equals(b, ignoreCase = true) || (SwapService.isNative(a) && SwapService.isNative(b))
}
