package com.chameleonsi.wallet

import com.chameleonsi.wallet.discover.LearnSources
import com.chameleonsi.wallet.swap.SwapCatalogueService
import com.chameleonsi.wallet.swap.SwapTokenKey
import com.chameleonsi.wallet.tokens.BundledTokenIcons
import com.chameleonsi.wallet.ui.GlobalSearchPolicy
import com.chameleonsi.wallet.ui.TokenIdentityPolicy
import com.chameleonsi.wallet.ui.screens.NativeIconPolicy
import com.chameleonsi.wallet.ui.screens.TokenIconPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.10.65 regression-proof guards: every audit flaw class
 * gets a structural pin so it cannot recur silently.
 */
class Regression065Test {
    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }
    private fun read(rel: String) = File(root(), rel).readText()
    private fun resRoot(): File {
        val a = File("src/main/res")
        val b = File("app/src/main/res")
        return if (a.exists()) a else b
    }

    @Test fun learnRealArticlesOnly() {
        // regression065 expansion: bundled articles
        // removed; News = real live articles incl. learning
        // articles, name News only (never Learn/Reference/Basics).
        assertFalse(
            File(root(), "discover/LearnArticles.kt").exists(),
        )
        val strings = File(resRoot(), "values/strings.xml").readText()
        assertTrue(strings.contains(
            "<string name=\"discover_news\">News</string>",
        ))
        assertFalse(strings.contains(">Guides</string>"))
        assertFalse(strings.contains("Showing guides"))
        // 27 Dec 2026: News label restored everywhere
        // user-visible; learning articles live inside News.
        assertTrue(strings.contains("<string name=\"discover_learn\">Learn</string>"))
        assertFalse(strings.contains("Showing Learn"))
        val recipients = read("ui/DataRecipientsPolicy.kt")
        assertTrue(recipients.contains("\"News and Learn articles\""))
        assertFalse(recipients.contains("\"Learn articles\""))
        // Exchange + media breadth, all https keyless.
        val names = LearnSources.all.map { it.name }
        listOf(
            "Kraken", "Gemini", "CoinDesk", "Cointelegraph",
            "CryptoSlate", "BeInCrypto", "NewsBTC",
            "AMBCrypto", "Bitcoin.com", "Protos", "U.Today",
        ).forEach { assertTrue(it, it in names) }
        assertTrue(LearnSources.all.all {
            it.feedUrl.startsWith("https://")
        })
        assertTrue(LearnSources.all.any {
            it.category == "Exchanges"
        })
        val ui = File(
            root(), "ui/screens/LearnLiveUi.kt",
        ).readText()
        assertFalse(ui.contains("LearnArticles"))
        assertFalse(ui.contains("BundledArticleRow"))
    }

    @Test fun tokenPageAnatomyOrderUnified() {
        // Every host: price/chart -> actions -> position
        // -> activity -> market/details -> about.
        val nonevm = File(
            root(), "ui/screens/NonEvm.kt",
        ).readText()
        val order = listOf(
            "TokenMarketPart.PRICE_CHART",
            "TokenActionPills(",
            "TokenPositionPanel(",
            "NonEvmHistorySection(",
            "TokenMarketPart.DETAILS",
        ).map { nonevm.indexOf(it) }
        assertTrue(order.toString(), order.zipWithNext()
            .all { (a, b) -> a in 0 until b })
        // Compact zero position, CELO-identical.
        assertTrue(nonevm.contains("zeroAmountText = if ("))
        assertFalse(nonevm.contains("nonevm_no_balance_yet"))
        val portfolio = File(
            root(), "ui/screens/Portfolio.kt",
        ).readText()
        // EVM detail host order (second TokenPositionPanel).
        val evm = portfolio.substring(
            portfolio.indexOf("fun AssetDetailContent"),
        )
        val evmOrder = listOf(
            "TokenPriceHero(", "TokenActionPills(",
            "TokenPositionPanel(", "TokenMarketSection(",
            "TokenAboutSection(",
        ).map { evm.indexOf(it) }
        assertTrue(evmOrder.toString(), evmOrder.zipWithNext()
            .all { (a, b) -> a in 0 until b })
    }

    @Test fun verifiedTagCallSitesAllowlist() {
        // VerifiedTag may render ONLY in AddToken preview
        // (not-added) and Search rows (not-added). Any new
        // call site must be a deliberate allowlist change.
        val allowed = setOf("AddToken.kt", "GlobalSearch.kt", "Widgets.kt")
        root().walkTopDown().filter { it.extension == "kt" }
            .forEach { file ->
                if (file.readText().contains("VerifiedTag()")) {
                    assertTrue(
                        "VerifiedTag in ${file.name}",
                        file.name in allowed,
                    )
                }
            }
        val search = read("ui/screens/GlobalSearch.kt")
        // B1 trending held/custom: Added, no Verified.
        assertTrue(search.contains("trendingAdded"))
        assertTrue(search.contains("verified = !trendingAdded"))
        // B5 family custom-only added definition.
        assertTrue(search.contains("familyAdded"))
        assertTrue(search.contains("it.record.added"))
        // B4 AddToken unknown suppresses Verified/Add.
        val add = read("ui/screens/AddToken.kt")
        assertTrue(add.contains("mutableStateOf<Boolean?>(null)"))
        assertTrue(add.contains("alreadyAdded == false"))
        // B3 token page: no positive claim, warning stays.
        assertNull(
            TokenIdentityPolicy.identity("Base", "0x833589fCD6eDb6E08f4c7C32D4f71b54bdA02913", true).statusText,
        )
        assertEquals(
            "Not verified",
            TokenIdentityPolicy.identity("Base", "0x1111111111111111111111111111111111111111", false).statusText,
        )
    }

    @Test fun pickerChevronOptOutChainPickersNoArrow() {
        val house = read("ui/screens/HouseKit.kt")
        assertTrue(house.contains("showChevron: Boolean = true"))
        assertTrue(house.contains("showChevron = showChevron"))
        for (f in listOf("AddToken.kt", "Contacts.kt", "Receive.kt")) {
            assertTrue(f, read("ui/screens/$f").contains("showChevron = false"))
        }
        // B6: Swap selector row has no chevron.
        val swap = read("ui/screens/Swap.kt")
        val selector = swap.substringAfter("private fun SwapSelectorRow")
        assertFalse(selector.contains("ChevronDownOutline"))
    }

    @Test fun iconIdentityExactAndBoundary() {
        // H1 UTXO kinds own sentinels, never SPL/SOL.
        val receive = read("ui/screens/Receive.kt")
        assertTrue(receive.contains("\"BCH\", \"LTC\", \"DOGE\", \"DASH\", \"ZEC\""))
        assertTrue(read("ui/screens/NonEvm.kt").contains("\"SPL\" -> -3L"))
        // H2 wrapped-native impostors get no bundled mark.
        assertNull(BundledTokenIcons.bundledChainLogoFor(
            "WETH", 1, "0x1111111111111111111111111111111111111111"))
        assertNull(BundledTokenIcons.bundledChainLogoFor(
            "WBNB", 56, "0x1111111111111111111111111111111111111111"))
        assertNull(BundledTokenIcons.bundledChainLogoFor("WETH", 8453, null))
        assertEquals(1L, BundledTokenIcons.bundledChainLogoFor(
            "WETH", 8453, "0x4200000000000000000000000000000000000006"))
        assertEquals(56L, BundledTokenIcons.bundledChainLogoFor(
            "WBNB", 56, "0xbb4CdB9CBd36B01bD1cBaEBF2De08d9173bc095c"))
        // H3 contract=null symbol mismatch -> initials.
        assertEquals(NativeIconPolicy.Kind.INITIALS,
            NativeIconPolicy.kind("?", 1))
        assertEquals(NativeIconPolicy.Kind.INITIALS,
            NativeIconPolicy.kind("USDC", 1))
        assertEquals(NativeIconPolicy.Kind.INITIALS,
            NativeIconPolicy.kind("BCH", -3))
        assertEquals(NativeIconPolicy.Kind.BRAND,
            NativeIconPolicy.kind("BCH", -4))
        assertEquals(NativeIconPolicy.Kind.CHAIN,
            NativeIconPolicy.kind("ETH", 8453))
        // Network rows: chain mark, not stable token mark.
        assertEquals(NativeIconPolicy.Kind.CHAIN,
            NativeIconPolicy.kind("Arc", 5042))
        assertEquals(NativeIconPolicy.Kind.FAMILY,
            NativeIconPolicy.kind("USDC", 5042))
        assertEquals(NativeIconPolicy.Kind.CHAIN,
            NativeIconPolicy.kind("Stable", 988))
        assertEquals(NativeIconPolicy.Kind.FAMILY,
            NativeIconPolicy.kind("USDT", 988))
        // Badge suppression/duplication guard present.
        val widgets = read("ui/screens/Widgets.kt")
        assertTrue(widgets.contains("bundledChainLogoFor(symbol, chainId, contract) == badgeChainId"))
    }

    @Test fun caseSensitiveSplTonKeys() {
        val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
        assertFalse(SwapTokenKey(-2, mint).sameToken(
            SwapTokenKey(-2, mint.lowercase())))
        assertFalse(SwapTokenKey(-17, "EQAbC").sameToken(
            SwapTokenKey(-17, "EQabc")))
        assertTrue(SwapTokenKey(1, "0xABC").sameToken(
            SwapTokenKey(1, "0xabc")))
        assertTrue(GlobalSearchPolicy.tokenKey(-3, mint).endsWith(mint))
        assertTrue(GlobalSearchPolicy.tokenKey(-17, "EQAbC").endsWith("EQAbC"))
    }

    @Test fun safeIconUrlValidation() {
        assertEquals("https://example.com/x.png", SwapCatalogueService.safeIconUrl("http://example.com/x.png"))
        assertNull(SwapCatalogueService.safeIconUrl("https://127.0.0.1/x.png"))
        assertNull(SwapCatalogueService.safeIconUrl("https://user@example.com/x.png"))
        assertNull(SwapCatalogueService.safeIconUrl("https://example.com/x y.png"))
        assertEquals(
            "https://cdn.example.com/x.png",
            SwapCatalogueService.safeIconUrl("https://cdn.example.com/x.png"),
        )
        // Payload candidates drop unsafe payload URLs.
        val candidates = TokenIconPolicy.candidates(
            1, "0x1111111111111111111111111111111111111111",
            "https://192.168.1.1/evil.png",
        )
        assertTrue(candidates.none { it.contains("192.168") })
    }

    /** Minimal PNG decoder (unit classpath has no ImageIO):
     *  8-bit gray/RGB/palette/RGBA, standard unfiltering. */
    private fun pngWhiteFraction(file: File): Double {
        val bytes = file.readBytes()
        var pos = 8
        var width = 0; var height = 0; var colorType = 6
        var palette = ByteArray(0); var trns = ByteArray(0)
        val idat = java.io.ByteArrayOutputStream()
        fun u32(at: Int): Int =
            (bytes[at].toInt() and 0xFF shl 24) or
                (bytes[at + 1].toInt() and 0xFF shl 16) or
                (bytes[at + 2].toInt() and 0xFF shl 8) or
                (bytes[at + 3].toInt() and 0xFF)
        while (pos + 8 <= bytes.size) {
            val length = u32(pos)
            val type = String(bytes, pos + 4, 4)
            val dataAt = pos + 8
            when (type) {
                "IHDR" -> {
                    width = u32(dataAt); height = u32(dataAt + 4)
                    colorType = bytes[dataAt + 9].toInt()
                }
                "PLTE" -> palette = bytes.copyOfRange(dataAt, dataAt + length)
                "tRNS" -> trns = bytes.copyOfRange(dataAt, dataAt + length)
                "IDAT" -> idat.write(bytes, dataAt, length)
                "IEND" -> break
            }
            pos = dataAt + length + 4
        }
        val channels = when (colorType) {
            0 -> 1; 2 -> 3; 3 -> 1; 4 -> 2; else -> 4
        }
        val inflater = java.util.zip.Inflater()
        inflater.setInput(idat.toByteArray())
        val raw = ByteArray(height * (1 + width * channels))
        var filled = 0
        while (filled < raw.size) {
            val n = inflater.inflate(raw, filled, raw.size - filled)
            if (n == 0) break
            filled += n
        }
        inflater.end()
        val stride = width * channels
        var white = 0
        var prior = ByteArray(stride)
        for (y in 0 until height) {
            val rowAt = y * (1 + stride)
            val filter = raw[rowAt].toInt()
            val row = ByteArray(stride)
            for (i in 0 until stride) {
                val left = if (i >= channels) row[i - channels].toInt() and 0xFF else 0
                val up = prior[i].toInt() and 0xFF
                val upLeft = if (i >= channels) prior[i - channels].toInt() and 0xFF else 0
                val predictor = when (filter) {
                    1 -> left
                    2 -> up
                    3 -> (left + up) / 2
                    4 -> {
                        val pa = kotlin.math.abs(up - upLeft)
                        val pb = kotlin.math.abs(left - upLeft)
                        val pc = kotlin.math.abs(left + up - 2 * upLeft)
                        when {
                            pa <= pb && pa <= pc -> left
                            pb <= pc -> up
                            else -> upLeft
                        }
                    }
                    else -> 0
                }
                row[i] = ((raw[rowAt + 1 + i].toInt() and 0xFF) + predictor).toByte()
            }
            for (x in 0 until width) {
                val at = x * channels
                val (r, g, b, a) = when (colorType) {
                    0 -> {
                        val v = row[at].toInt() and 0xFF
                        listOf(v, v, v, 255)
                    }
                    2 -> listOf(
                        row[at].toInt() and 0xFF,
                        row[at + 1].toInt() and 0xFF,
                        row[at + 2].toInt() and 0xFF, 255,
                    )
                    3 -> {
                        val index = row[at].toInt() and 0xFF
                        listOf(
                            palette[index * 3].toInt() and 0xFF,
                            palette[index * 3 + 1].toInt() and 0xFF,
                            palette[index * 3 + 2].toInt() and 0xFF,
                            if (index < trns.size) trns[index].toInt() and 0xFF else 255,
                        )
                    }
                    4 -> {
                        val v = row[at].toInt() and 0xFF
                        listOf(v, v, v, row[at + 1].toInt() and 0xFF)
                    }
                    else -> listOf(
                        row[at].toInt() and 0xFF,
                        row[at + 1].toInt() and 0xFF,
                        row[at + 2].toInt() and 0xFF,
                        row[at + 3].toInt() and 0xFF,
                    )
                }
                if (a > 200 && r > 235 && g > 235 && b > 235) white++
            }
            prior = row
        }
        return white.toDouble() / (width * height)
    }

    @Test fun pngWhiteGroundLint() {
        val dir = File(resRoot(), "drawable-nodpi")
        val flooded = listOf(
            "ic_chain_ethereum.png", "ic_chain_polygon.png",
            "ic_brand_algo.png", "ic_brand_xlm.png",
            "ic_brand_wbtc.png",
        )
        val whiteGlyphAllowlist = setOf(
            "ic_chain_sonic.png", "ic_chain_sei.png",
            "ic_brand_sei.png", "ic_chain_ink.png",
        )
        dir.listFiles { f -> f.extension == "png" }!!.forEach { file ->
            val fraction = pngWhiteFraction(file)
            if (file.name in flooded) {
                assertTrue("${file.name} white=$fraction", fraction < 0.05)
            }
            if (file.name !in whiteGlyphAllowlist) {
                assertTrue(
                    "${file.name} baked-white fraction=$fraction",
                    fraction < 0.40,
                )
            }
        }
    }

    @Test fun proCopyBannedPhrases() {
        val strings = File(resRoot(), "values/strings.xml").readText()
        val banned = listOf(
            "Check your connection", "just now", "Oops",
            "Hang tight", "something went wrong", "don't worry",
            "beginner", "easy peasy",
        )
        for (phrase in banned) {
            assertFalse(
                "banned phrase in strings: $phrase",
                strings.contains(phrase, ignoreCase = true),
            )
        }
        // Bundled bodies removed with the articles;
        // beginner analogies must not return in strings.
        for (phrase in listOf(
            "help desk", "favourite tool", "open door",
            "signing and hoping",
        )) {
            assertFalse(phrase, strings.contains(
                phrase, ignoreCase = true,
            ))
        }
    }

    @Test fun coverageMapsHonestAbsence() {
        // X Layer/Tempo Dex slugs unverified: absent, not
        // guessed (documented in DexChainIds).
        assertFalse(
            com.chameleonsi.wallet.market.DexChainIds.BY_CHAIN
                .containsKey(196L),
        )
        assertFalse(
            com.chameleonsi.wallet.market.DexChainIds.BY_CHAIN
                .containsKey(4217L),
        )
    }
}
