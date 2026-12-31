package com.chameleonsi.wallet.ui.screens

import com.chameleonsi.wallet.tokens.TokenRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * RP2-1/RP2-2/RP2-3: the icon URL boundary. For every bundled
 * registry entry, feeding url() the DB's LOWERCASED contract
 * (what every DB-fed surface hands it) must produce the
 * checksummed Trust Wallet path — the registry's own string —
 * under the measured folder for the chain. Before the fix,
 * 20 of the 23 built URLs 404'd on exactly this casing, and
 * the six B25 chains built no URL at all.
 */
class TokenIconsUrlTest {

    private val folders = mapOf(
        1L to "ethereum", 8453L to "base", 42161L to "arbitrum",
        10L to "optimism", 137L to "polygon", 56L to "smartchain",
        43114L to "avalanchec", 59144L to "linea", 324L to "zksync",
        534352L to "scroll", 5000L to "mantle", 100L to "xdai",
        // Batch 6 registry chains with a serving folder.
        1329L to "sei", 42220L to "celo", 146L to "sonic",
        143L to "monad", 9745L to "plasma", 204L to "opbnb",
        5042L to "arc", 999L to "hyperevm", 4663L to "robinhoodchain",
    )

    // Batch 6 registry chains with NO serving Trust Wallet
    // folder (Widgets.kt F3 probe): url() is null and the
    // Smol/Dex/avatar chain serves the row — never invented.
    private val noFolder = setOf(480L, 130L, 57073L, 2741L, 196L, 988L, 4217L)

    @Test
    fun everyRegistryTokenGetsItsChecksummedUrlFromLowercaseInput() {
        assertEquals(116, TokenRegistry.BUNDLED.size) // fixall Batch B: +PEPE/SHIB canonical
        for (info in TokenRegistry.BUNDLED) {
            if (info.chainId in noFolder) {
                assertNull(
                    "no-folder chain ${info.chainId} must build no URL",
                    TokenIcons.url(info.chainId, info.contract.lowercase()),
                )
                continue
            }
            val folder = folders[info.chainId]
            assertTrue("no folder expectation for chain ${info.chainId}", folder != null)
            val expected = "https://raw.githubusercontent.com/trustwallet/assets/${TokenIcons.TRUST_WALLET_PIN}/" +
                "blockchains/$folder/assets/${com.chameleonsi.wallet.chains.Eip55.checksum(info.contract)}/logo.png"
            assertEquals(
                "url for ${info.symbol} on ${info.chainId}",
                expected,
                TokenIcons.url(info.chainId, info.contract.lowercase()),
            )
            // Registry-fed surfaces hand the checksummed string
            // itself: the boundary is idempotent for them.
            assertEquals(expected, TokenIcons.url(info.chainId, info.contract))
        }
    }

    @Test
    fun nativeUrlsExistForAllTwelveChains() {
        for ((chainId, folder) in folders) {
            assertEquals(
                "https://raw.githubusercontent.com/trustwallet/assets/${TokenIcons.TRUST_WALLET_PIN}/" +
                    "blockchains/$folder/info/logo.png",
                TokenIcons.url(chainId, null),
            )
        }
    }

    @Test
    fun unmappedChainsBuildNoUrl() {
        assertNull(TokenIcons.url(31337L, "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48"))
        assertNull(TokenIcons.url(999999L, null))
    }

    @Test
    fun fallbackChainOrdersTrustWalletThenSmolThenDexThenAvatar() {
        val tw = TokenIcons.url(1L, "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48")
        val smol = TokenIcons.smolUrl(1L, "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48")
        assertEquals(
            "https://raw.githubusercontent.com/smoldapp/tokenAssets/${TokenIcons.SMOL_PIN}" +
                "/tokens/1/0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48/logo-128.png",
            smol,
        )
        val candidates = TokenIconPolicy.candidates(1L, "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48", "https://cdn.example/usdc.png")
        // 0.10.52: DexScreener CDN by contract is the last
        // remote candidate before the avatar.
        val dexCdn = TokenIconPolicy.dexCdnUrl(1L, "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48")
        assertEquals(listOf(tw, smol, "https://cdn.example/usdc.png", dexCdn), candidates)
        assertEquals(1, TokenIconPolicy.nextStage(0, candidates.size))
        assertEquals(2, TokenIconPolicy.nextStage(1, candidates.size))
        assertEquals(3, TokenIconPolicy.nextStage(2, candidates.size))
        assertEquals(-1, TokenIconPolicy.nextStage(3, candidates.size))
        // A blank Dex URL is not a candidate; CDN still is.
        assertEquals(listOf(tw, smol, dexCdn), TokenIconPolicy.candidates(1L, "0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48", "  "))
        // No mutable branch ever reaches the network.
        assertTrue(candidates.none { it!!.contains("/master/") || it.contains("/main/") })
        // No TW path (custom chain) + a Dex image: the Dex image is the only candidate.
        assertEquals(
            listOf("https://cdn.example/x.png"),
            TokenIconPolicy.candidates(31337L, "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", "https://cdn.example/x.png"),
        )
        // Neither source: avatar only.
        assertTrue(TokenIconPolicy.candidates(31337L, "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", null).isEmpty())
        assertEquals(-1, TokenIconPolicy.nextStage(0, 0))
    }

    @Test
    fun nonRegistryTokenWalksPayloadImageFirst() {
        // Search-icon fix: a market/memecoin contract the
        // pinned Trust/Smol snapshots do not hold must not
        // burn two sequential 404s before the payload image
        // already in hand — that was search rows sitting on
        // initials while a real icon waited third in line.
        val contract = "0x1111111111111111111111111111111111111111"
        val candidates = TokenIconPolicy.candidates(
            1L, contract, "https://cdn.example/meme.png",
        )
        assertEquals("https://cdn.example/meme.png", candidates[0])
        assertEquals(
            "https://cdn.dexscreener.com/tokens/ethereum/$contract.png",
            candidates[1],
        )
        assertEquals(TokenIcons.url(1L, contract), candidates[2])
        assertEquals(TokenIcons.smolUrl(1L, contract), candidates[3])
        // No payload image: Dex CDN leads, Trust/Smol remain.
        assertEquals(
            candidates.drop(1),
            TokenIconPolicy.candidates(1L, contract, null),
        )
    }

    @Test
    fun solanaTokenGetsDexAndTrustCandidatesCasePreserved() {
        // BONK mint: base58 case is identity — never lowered.
        val mint = "DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263"
        for (sentinel in listOf(-2L, -3L)) {
            assertEquals(
                "https://cdn.dexscreener.com/tokens/solana/$mint.png",
                TokenIconPolicy.dexCdnUrl(sentinel, mint),
            )
            assertEquals(
                "https://raw.githubusercontent.com/trustwallet/assets/" +
                    "${TokenIcons.TRUST_WALLET_PIN}/blockchains/solana/" +
                    "assets/$mint/logo.png",
                TokenIcons.url(sentinel, mint),
            )
            // No payload image (home/add/token-page SPL rows
            // pass none): real candidates exist, not avatar-only.
            assertEquals(
                listOf(
                    TokenIconPolicy.dexCdnUrl(sentinel, mint),
                    TokenIcons.url(sentinel, mint),
                ),
                TokenIconPolicy.candidates(sentinel, mint, null),
            )
        }
        // Native SOL still builds the chain logo URL.
        assertTrue(TokenIcons.url(-2L, null)!!.endsWith("solana/info/logo.png"))
        // A non-EVM token never wears its chain's native logo.
        assertNull(TokenIcons.url(-17L, "EQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAM9c"))
        assertTrue(TokenIcons.url(-17L, null)!!.endsWith("ton/info/logo.png"))
        assertNull(TokenIconPolicy.dexCdnUrl(-17L, "EQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAM9c"))
    }

    @Test
    fun splStableMintsResolveToBundledFamily() {
        val bundled = com.chameleonsi.wallet.tokens.BundledTokenIcons
        for (sentinel in listOf(-2L, -3L)) {
            assertEquals(
                com.chameleonsi.wallet.tokens.BundledTokenIcons.TokenFamily.USDC,
                bundled.familyFor(
                    sentinel,
                    "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
                ),
            )
            assertEquals(
                com.chameleonsi.wallet.tokens.BundledTokenIcons.TokenFamily.USDT,
                bundled.familyFor(
                    sentinel,
                    "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB",
                ),
            )
        }
        // Unknown mint: no family mark, candidate chain serves it.
        assertNull(bundled.familyFor(-3L, "11111111111111111111111111111111"))
    }

    @Test
    fun monogramScalesToItsBadge() {
        // QA-020: the standard 40 dp badge keeps the shipped
        // 11 sp for every symbol length…
        assertEquals(14f, TokenIconPolicy.monogramSp("ETH", 40f), 0.01f) // B3 two-char monogram
        assertEquals(14f, TokenIconPolicy.monogramSp("USDC", 40f), 0.01f)
        // …and smaller badges shrink the glyphs so the string
        // fits inside the circle instead of clipping: the
        // fitted width (chars × 0.62 em) stays within 82% of
        // the badge.
        val small = TokenIconPolicy.monogramSp("USDC", 28f)
        assertTrue(small <= 14f)
        assertTrue(2 * 0.62f * small <= 28f * 0.82f + 0.01f)
        val tiny = TokenIconPolicy.monogramSp("USDC", 18f)
        assertTrue(tiny < small)
        // Longer symbols shrink further at the same size.
        assertTrue(
            TokenIconPolicy.monogramSp("WETH", 28f) <=
                TokenIconPolicy.monogramSp("ETH", 28f),
        )
    }

    @Test
    fun discPaletteIndexIsStableAndInRange() {
        // Makeover round 2: fallback discs differ by token.
        for (symbol in listOf("ETH", "USDC", "MO", "WETH", "")) {
            val i = TokenIconPolicy.discPaletteIndex(symbol, 7)
            assertTrue(i in 0 until 7)
            assertEquals(i, TokenIconPolicy.discPaletteIndex(symbol.lowercase(), 7))
        }
        assertEquals(0, TokenIconPolicy.discPaletteIndex("ETH", 0))
    }

    @Test
    fun trc20UrlValidated() {
        // TRON sentinel -18: native TRX gets the chain logo;
        // a TRC-20 contract (USDT) must NEVER wear it — no
        // contract-keyed Trust path is evidenced for Tron,
        // so url() refuses and the row takes the payload /
        // initials chain. Garbage contracts refuse the same
        // way (nothing is interpolated into a URL).
        assertTrue(
            TokenIcons.url(-18L, null)!!.endsWith("tron/info/logo.png"),
        )
        val usdtTrc20 = "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t"
        assertNull(TokenIcons.url(-18L, usdtTrc20))
        assertNull(TokenIcons.url(-18L, "../../etc/passwd"))
        assertNull(TokenIcons.url(-18L, ""))
        assertNull(TokenIconPolicy.dexCdnUrl(-18L, usdtTrc20))
        assertEquals(
            emptyList<String>(),
            TokenIconPolicy.candidates(-18L, usdtTrc20, null),
        )
        // A payload image, when a surface carries one, is
        // still served for the TRC-20 row.
        assertEquals(
            listOf("https://cdn.example/usdt.png"),
            TokenIconPolicy.candidates(
                -18L, usdtTrc20, "https://cdn.example/usdt.png",
            ),
        )
    }

    @Test
    fun suiAptosUrlsValidated() {
        // 0.10.63 live probe: pinned Trust sui/aptos
        // info/logo.png both HTTP 200; bundled ic_brand_sui/
        // ic_brand_apt are the same marks (visual compare,
        // recompressed bytes) and render offline for the
        // natives. A Sui/Aptos token contract must NEVER wear
        // the native logo: no contract-keyed Trust path is
        // evidenced, Dex CDN refuses the sentinel (422 on the
        // constructed coin-type path), so candidates are
        // payload-image-first or honest initials.
        assertTrue(
            TokenIcons.url(-19L, null)!!.endsWith("sui/info/logo.png"),
        )
        assertTrue(
            TokenIcons.url(-20L, null)!!
                .endsWith("aptos/info/logo.png"),
        )
        assertNull(TokenIcons.url(-19L, "0x2::sui::SUI"))
        assertNull(TokenIcons.url(-20L, "0x1::aptos_coin::AptosCoin"))
        assertNull(TokenIconPolicy.dexCdnUrl(-19L, "0x2::sui::SUI"))
        assertNull(
            TokenIconPolicy.dexCdnUrl(
                -20L, "0x1::aptos_coin::AptosCoin",
            ),
        )
        assertEquals(
            emptyList<String>(),
            TokenIconPolicy.candidates(-19L, "0x2::sui::SUI", null),
        )
        assertEquals(
            listOf("https://cdn.example/sui-token.png"),
            TokenIconPolicy.candidates(
                -19L, "0x2::sui::SUI",
                "https://cdn.example/sui-token.png",
            ),
        )
        assertEquals(
            listOf("https://cdn.example/apt-token.png"),
            TokenIconPolicy.candidates(
                -20L, "0x1::aptos_coin::AptosCoin",
                "https://cdn.example/apt-token.png",
            ),
        )
    }
}
