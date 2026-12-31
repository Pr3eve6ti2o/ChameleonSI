package com.chameleonsi.wallet.tokens

/**
 * CORE-065: bundled top-token icons + cache-first loading.
 *
 * What is bundled today, with provenance: the twelve chain
 * logos and the BTC/SOL brand marks (byte-for-byte Trust
 * Wallet assets, CHAIN-LOGO-MAPPING.md). Wrapped-native
 * tokens (WETH/WBNB/…) resolve to their chain's bundled
 * mark — the same mark the native row shows.
 *
 * What is NOT bundled, honestly: USDC/USDT/DAI-class token
 * PNGs. Bundling them requires the same provenance process
 * as the chain logos (byte-for-byte from the Trust Wallet
 * assets repo, hashes recorded) — copying artwork from a
 * research clone or redrawing a brand mark would break the
 * no-invented-logo rule. [TOP_TOKENS] is the exact manifest
 * to fetch; until then those tokens load cache-first
 * (below) and work offline after first fetch.
 *
 * Cache-first order ([candidates]): bundled mark, then the
 * Coil disk/memory cache (explicit ENABLED policies in the
 * TokenIcon request — a cached icon never revalidates over
 * the network), then the Trust Wallet CDN, then the
 * DexScreener image, then the initials avatar. The avatar
 * is the honest fallback, never a fabricated logo.
 */
object BundledTokenIcons {

    /** Manifest of top tokens to bundle once provenance-verified. */
    val TOP_TOKENS: List<String> = listOf(
        "USDC", "USDT", "DAI", "WETH", "WBTC", "ARB", "OP", "WPOL",
    )

    /** Wrapped-native symbol -> chainId whose bundled logo it shares. */
    private val WRAPPED_NATIVE: Map<String, Long> = mapOf(
        "WETH" to 1L, "WBNB" to 56L, "WPOL" to 137L,
        "WAVAX" to 43114L, "WMNT" to 5000L, "WXDAI" to 100L,
    )

    /**
     * 0.10.65 H2: wrapped natives outside the registry
     * (PriceService.EXTRA_WRAPPED_NATIVES, same verified
     * contracts): chainId -> (symbol, exact contract).
     * Identity is the contract, never the symbol text.
     */
    private val EXTRA_WRAPPED: Map<Long, Pair<String, String>> = mapOf(
        1329L to ("WSEI" to "0xE30feDd158A2e3b13e9badaeABaFc5516e95e8C7"),
        42220L to ("CELO" to "0x471EcE3750Da237f93B8E339c536989b8978a438"),
        480L to ("WETH" to "0x4200000000000000000000000000000000000006"),
        146L to ("wS" to "0x039e2fB66102314Ce7b64Ce5Ce3E5183bc94aD38"),
        9745L to ("WXPL" to "0x6100E367285b01F48D07953803A2d8dCA5D19873"),
        169L to ("WETH" to "0x0Dc808adcE2099A9F62AA87D9670745AbA741746"),
        143L to ("WMON" to "0x3bd359C1119dA7Da1D913D1C4D2B7c461115433A"),
        999L to ("WHYPE" to "0x5555555555555555555555555555555555555555"),
        196L to ("WOKB" to "0xe538905cf8410324e03a5a23c1c177a474d59b2b"),
    )

    /**
     * The bundled chain-logo chainId for an EXACT wrapped-
     * native identity, or null. 0.10.65 H2: symbol text
     * alone never earns a chain mark — a scam contract
     * calling itself WETH/WBNB on any chain gets the
     * candidate/avatar chain, not the Ethereum/BNB logo.
     * Exact means: the bundled registry entry for
     * (chainId, contract) carries the wrapped symbol, or
     * the contract is the verified extra wrapped native
     * for this chain. No contract = no wrapped claim.
     */
    fun bundledChainLogoFor(
        symbol: String,
        chainId: Long,
        contract: String? = null,
    ): Long? {
        val c = contract?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val registry = TokenRegistry.find(chainId, c)
        if (registry != null && registry.symbol.equals(symbol, true)) {
            WRAPPED_NATIVE[registry.symbol.uppercase()]?.let { return it }
        }
        val extra = EXTRA_WRAPPED[chainId]
        if (extra != null && extra.first.equals(symbol, true) &&
            extra.second.equals(c, true)
        ) {
            return WRAPPED_NATIVE[extra.first.uppercase()] ?: chainId
        }
        return null
    }

    /**
     * Canonical registry-token families with one bundled logo
     * each (Makeover V, token-icons-research.md). Resolved by
     * (chainId, contract) through the verified registry —
     * never by runtime symbol, so a scam token calling itself
     * USDC gets the avatar, not the USDC mark. Bridged
     * variants map to their family mark; row text carries the
     * variant.
     */
    enum class TokenFamily { USDC, USDT, DAI, WBTC, ARB, OP }

    fun familyFor(chainId: Long, contract: String?): TokenFamily? {
        // 0.10.64: native-stable chains are exact canonical
        // identities (Arc USDC, Stable USDT, Noble USDC) —
        // token mark, never the chain brand. Sentinel/chain
        // id only, never symbol text.
        if (contract == null) return when (chainId) {
            5042L, -16L -> TokenFamily.USDC
            988L -> TokenFamily.USDT
            else -> null
        }
        // Search-icon fix (26 Dec 2026): known SPL mints
        // (-2 family sentinel / -3 SPL disc) resolve through
        // the bundled known-mint identity table, exact mint
        // only — SPL USDC/USDT get their bundled family mark
        // offline instead of initials, and a scam mint calling
        // itself USDC still gets the avatar/candidate chain.
        if (chainId == -2L || chainId == -3L) {
            val symbol = com.chameleonsi.wallet.nonevm.SplTokens
                .KNOWN_MINTS[contract.trim()]?.first ?: return null
            return when (symbol) {
                "USDC" -> TokenFamily.USDC
                "USDT" -> TokenFamily.USDT
                else -> null
            }
        }
        val info = TokenRegistry.find(chainId, contract) ?: return null
        return when (info.symbol) {
            "USDC", "USDC.e" -> TokenFamily.USDC
            "USDT", "USDT0", "USD₮0", "USDT.e", "USDt", "USD₮" -> TokenFamily.USDT
            "DAI" -> TokenFamily.DAI
            "WBTC" -> TokenFamily.WBTC
            "ARB" -> TokenFamily.ARB
            "OP" -> TokenFamily.OP
            else -> null
        }
    }

    enum class Source { BUNDLED, CACHE, CDN, DEX, AVATAR }

    /** The cache-first source order for one token row. */
    fun candidates(
        symbol: String,
        chainId: Long,
        contract: String?,
        cdnUrl: String?,
        dexImageUrl: String?,
    ): List<Source> = buildList {
        if (contract == null || bundledChainLogoFor(symbol, chainId, contract) != null || familyFor(chainId, contract) != null) add(Source.BUNDLED)
        add(Source.CACHE)
        if (!cdnUrl.isNullOrBlank()) add(Source.CDN)
        if (!dexImageUrl.isNullOrBlank()) add(Source.DEX)
        add(Source.AVATAR)
    }

    /** Whether [symbol] is on the to-bundle manifest but not yet bundled. */
    fun awaitingBundledAsset(symbol: String): Boolean =
        symbol.uppercase() in TOP_TOKENS && symbol.uppercase() !in WRAPPED_NATIVE
}
