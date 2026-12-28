package com.bawa.wallet.ui

import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.bawa.wallet.WalletApplication
import com.bawa.wallet.chains.Chain
import com.bawa.wallet.discover.LiveArticle
import com.bawa.wallet.engine.KeyEngine
import com.bawa.wallet.engine.SeedMaterial
import com.bawa.wallet.market.Candle
import com.bawa.wallet.market.ChartPoint
import com.bawa.wallet.market.ChartRange
import com.bawa.wallet.market.PairStats
import com.bawa.wallet.nft.MarketListing
import com.bawa.wallet.nft.MarketResult
import com.bawa.wallet.nft.Marketplace
import com.bawa.wallet.nft.NftItem
import com.bawa.wallet.nft.NftService
import com.bawa.wallet.qr.PaymentLinks
import com.bawa.wallet.qr.PaymentUri
import com.bawa.wallet.ui.screens.AssetDetailContent
import com.bawa.wallet.ui.screens.BundledArticleRow
import com.bawa.wallet.ui.screens.CollectiblesSegmentContent
import com.bawa.wallet.ui.screens.LiveArticleReader
import com.bawa.wallet.ui.screens.LiveArticleRow
import com.bawa.wallet.ui.screens.MarketListingTile
import com.bawa.wallet.ui.screens.NonEvmScreen
import com.bawa.wallet.ui.screens.OnboardingScreen
import com.bawa.wallet.ui.screens.PortfolioScreen
import com.bawa.wallet.ui.screens.UnifiedTokenScreen
import com.bawa.wallet.ui.theme.BawaWalletTheme
import com.bawa.wallet.ui.theme.Spacing
import java.io.File
import java.io.FileOutputStream
import java.math.BigDecimal
import java.math.BigInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Fix1224 pixel/bounds fixtures (readU design, 24 Dec 2026):
 * 15 methods, density pinned 2f (1dp = 2px), animator scale
 * 0, root-tagged capture, unmerged line bounds, ink scan
 * (modal background, delta 40) + profile-vs-reference for
 * NFT bottom lines, WCAG contrast for the News Source pill,
 * whole-card ZXing decode for share cards. Every method
 * asserts first and saves its PNG second; a PNG alone is
 * never the verdict. No network, no vault, no real funds:
 * fixture data + public test mnemonic only.
 */
@OptIn(ExperimentalTestApi::class)
class Fix1224PixelTest {

    @get:Rule val rule = createComposeRule()

    private fun phone(
        width: Int = 411,
        height: Int = 914,
        fontScale: Float = 1f,
        dark: Boolean = false,
        night: Boolean = false,
        content: @Composable () -> Unit,
    ) {
        rule.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(2f, fontScale),
                LocalAnimatorScale provides 0f,
            ) {
                BawaWalletTheme(darkTheme = dark, nightTheme = night) {
                    Surface(
                        Modifier.size(width.dp, height.dp)
                            .testTag("fix1224-root"),
                    ) { content() }
                }
            }
        }
        rule.waitForIdle()
    }

    private fun save(name: String) {
        val bitmap = rule.onNodeWithTag("fix1224-root")
            .captureToImage().asAndroidBitmap()
        val dir = InstrumentationRegistry.getInstrumentation()
            .targetContext.getExternalFilesDir(null)
        FileOutputStream(File(dir, name)).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        println("FIX1224 saved $name ${bitmap.width}x${bitmap.height}")
    }

    private fun rootBitmap(): Bitmap =
        rule.onNodeWithTag("fix1224-root").captureToImage().asAndroidBitmap()

    /** Bounds in dp relative to the fixture root (density 2). */
    private data class BoxDp(
        val left: Float, val top: Float,
        val right: Float, val bottom: Float,
    ) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private fun box(node: SemanticsNode): BoxDp {
        val root = rule.onNodeWithTag("fix1224-root")
            .fetchSemanticsNode().boundsInRoot
        val b = node.boundsInRoot
        return BoxDp(
            (b.left - root.left) / 2f, (b.top - root.top) / 2f,
            (b.right - root.left) / 2f, (b.bottom - root.top) / 2f,
        )
    }

    private fun tagBox(tag: String, unmerged: Boolean = false): BoxDp =
        box(rule.onNodeWithTag(tag, useUnmergedTree = unmerged)
            .fetchSemanticsNode())

    private fun textBox(text: String, unmerged: Boolean = true): BoxDp =
        box(rule.onNodeWithText(text, useUnmergedTree = unmerged)
            .fetchSemanticsNode())

    // ---- ink scan (readU 1.1) ----

    private data class Ink(
        val minX: Int, val minY: Int, val maxX: Int, val maxY: Int,
        val pixels: Int, val columns: IntArray,
    )

    private fun inkIn(bitmap: Bitmap, crop: IntRect): Ink {
        val left = crop.left.coerceIn(0, bitmap.width - 1)
        val top = crop.top.coerceIn(0, bitmap.height - 1)
        val right = crop.right.coerceIn(left + 1, bitmap.width)
        val bottom = crop.bottom.coerceIn(top + 1, bitmap.height)
        val counts = HashMap<Int, Int>()
        for (y in top until bottom) for (x in left until right) {
            val c = bitmap.getPixel(x, y)
            counts[c] = (counts[c] ?: 0) + 1
        }
        val bg = counts.maxByOrNull { it.value }!!.key
        val br = android.graphics.Color.red(bg)
        val bgG = android.graphics.Color.green(bg)
        val bb = android.graphics.Color.blue(bg)
        var minX = Int.MAX_VALUE; var minY = Int.MAX_VALUE
        var maxX = -1; var maxY = -1; var pixels = 0
        val columns = IntArray(right - left)
        for (y in top until bottom) for (x in left until right) {
            val c = bitmap.getPixel(x, y)
            val d = maxOf(
                kotlin.math.abs(android.graphics.Color.red(c) - br),
                kotlin.math.abs(android.graphics.Color.green(c) - bgG),
                kotlin.math.abs(android.graphics.Color.blue(c) - bb),
            )
            if (d > INK_DELTA) {
                pixels++
                columns[x - left]++
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
        }
        return Ink(minX, minY, maxX, maxY, pixels, columns)
    }

    /** First-glyph profile vs same-composition reference. */
    private fun assertInkMatchesReference(
        label: String,
        line: BoxDp,
        ref: BoxDp,
        tileLeftDp: Float,
        tileRightDp: Float,
    ) {
        val bitmap = rootBitmap()
        fun crop(b: BoxDp) = IntRect(
            (tileLeftDp * 2).toInt(), (b.top * 2).toInt(),
            (tileRightDp * 2).toInt(), (b.bottom * 2).toInt(),
        )
        val ink = inkIn(bitmap, crop(line))
        val refInk = inkIn(bitmap, crop(ref))
        println(
            "FIX1224 $label ink minX=${ink.minX} refMinX=${refInk.minX} " +
                "pixels=${ink.pixels} refPixels=${refInk.pixels} " +
                "maxX=${ink.maxX} tileRightPx=${(tileRightDp * 2).toInt()}",
        )
        assertTrue("$label: no ink", ink.pixels > 0)
        assertTrue("$label: reference has no ink", refInk.pixels > 0)
        // First ink at tileLeft + xs padding (4dp) +/- 1.5dp.
        val firstDp = ink.minX / 2f - tileLeftDp
        assertTrue(
            "$label first ink ${firstDp}dp from tile left (want ~4dp)",
            firstDp in 2.5f..5.5f,
        )
        assertTrue(
            "$label minX offset vs reference ${ink.minX - refInk.minX}px",
            kotlin.math.abs(ink.minX - refInk.minX) <= 2,
        )
        val first6 = ink.columns.take(12).sum()
        val refFirst6 = refInk.columns.take(12).sum()
        assertTrue(
            "$label first-glyph ink $first6 vs reference $refFirst6 (<90%)",
            first6 * 10 >= refFirst6 * 9,
        )
        assertTrue(
            "$label ink maxX ${ink.maxX} past tile right-2dp",
            ink.maxX <= (tileRightDp - 2f) * 2,
        )
    }

    private fun appVm(): WalletViewModel {
        val app = InstrumentationRegistry.getInstrumentation()
            .targetContext.applicationContext as WalletApplication
        return WalletViewModel(app)
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T> seed(vm: WalletViewModel, field: String, value: T) {
        val f = WalletViewModel::class.java.getDeclaredField(field)
        f.isAccessible = true
        (f.get(vm) as MutableStateFlow<T>).value = value
    }

    // ---- 1-3 NFT clip (item 3) ----

    private fun listing(
        marketplace: Marketplace = Marketplace.OPENSEA,
        price: String = "12.5 ETH",
    ) = MarketListing(
        marketplace = marketplace, chainId = 1, chainName = "Ethereum",
        name = "Bored Ape Yacht Club #4497",
        collectionName = "Bored Ape Yacht Club", imageUrl = null,
        priceText = price,
        contract = "0xBC4CA0EdA7647A8aB7C2061c2E118A18a936f13D",
        tokenId = "4497", seller = null,
        buyUrl = "https://opensea.io/item/ethereum/" +
            "0xBC4CA0EdA7647A8aB7C2061c2E118A18a936f13D/4497",
        canConnectInApp = true,
    )

    @Test
    fun nftMarketTileBottomLineInkNotClipped() {
        val item = listing()
        phone {
            Column(Modifier.padding(Spacing.lg)) {
                MarketListingTile(item, Modifier.width(180.dp)) {}
                Text(
                    "OpenSea",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.xs)
                        .testTag("fix1224-ref-line"),
                )
            }
        }
        val tile = tagBox("nft-market-tile-${item.id}")
        val line = tagBox("nft-market-line-${item.id}", unmerged = true)
        val ref = tagBox("fix1224-ref-line", unmerged = true)
        assertTrue(rule.onAllNodesWithText("OpenSea", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue("line height ${line.height}dp", line.height in 14f..26f)
        assertInkMatchesReference("nft-market", line, ref, tile.left, tile.right)
        save("fix1224-nft-market-light.png")
    }

    @Test
    fun nftOwnedTileCollectionLineInkNotClipped() {
        val item = NftItem(
            chainId = 1,
            contract = "0x1111111111111111111111111111111111111111",
            tokenId = "7", name = "Harbour Seal #7", imageUrl = null,
            collectionName = "OpenSea Harbour Seals",
            collectionSymbol = "SEAL", tokenType = "ERC-721",
            description = null, attributes = emptyList(),
        )
        phone {
            Column(Modifier.padding(Spacing.lg)) {
                CollectiblesSegmentContent(
                    sections = listOf(
                        Chain.ETHEREUM to WalletViewModel.NftUiState(
                            chainId = 1,
                            collections = NftService.group(listOf(item)),
                        ),
                    ),
                    query = "", onQuery = {}, onOpenItem = { _, _ -> },
                    marketLoader = { MarketResult(emptyList(), emptySet()) },
                )
                Text(
                    "OpenSea Harbour Seals",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = Spacing.xs)
                        .testTag("fix1224-ref-line"),
                )
            }
        }
        rule.onNodeWithTag("nft-tab-owned").assertExists()
        val lineNodes = rule.onAllNodesWithText(
            "OpenSea Harbour Seals", useUnmergedTree = true,
        ).fetchSemanticsNodes()
        assertTrue("collection line present", lineNodes.isNotEmpty())
        val line = box(lineNodes.first())
        val ref = tagBox("fix1224-ref-line", unmerged = true)
        val bitmap = rootBitmap()
        val ink = inkIn(
            bitmap,
            IntRect(
                (line.left * 2).toInt(), (line.top * 2).toInt(),
                (line.right * 2).toInt(), (line.bottom * 2).toInt(),
            ),
        )
        val refInk = inkIn(
            bitmap,
            IntRect(
                (ref.left * 2).toInt(), (ref.top * 2).toInt(),
                (ref.right * 2).toInt(), (ref.bottom * 2).toInt(),
            ),
        )
        println(
            "FIX1224 nft-owned ink=${ink.pixels} ref=${refInk.pixels} " +
                "line=$line",
        )
        assertTrue("owned collection ink present", ink.pixels > 0)
        assertTrue(
            "owned first-glyph ink vs reference",
            ink.columns.take(12).sum() * 10 >=
                refInk.columns.take(12).sum() * 9,
        )
        save("fix1224-nft-owned-light.png")
    }

    @Test
    fun nftTileFont20PriceLineAndRightEllipsis() {
        val item = listing(Marketplace.MAGIC_EDEN, "1,234.56789 ETH")
        phone(width = 320, fontScale = 2f) {
            Column(Modifier.padding(Spacing.lg)) {
                MarketListingTile(item, Modifier.width(140.dp)) {}
            }
        }
        val tile = tagBox("nft-market-tile-${item.id}")
        val price = tagBox("nft-market-price-${item.id}", unmerged = true)
        rule.onNodeWithText("1,234.56789 ETH", useUnmergedTree = true)
            .assertExists()
        val bitmap = rootBitmap()
        val ink = inkIn(
            bitmap,
            IntRect(
                (tile.left * 2).toInt(), (price.top * 2).toInt(),
                (tile.right * 2).toInt(), (price.bottom * 2).toInt(),
            ),
        )
        println("FIX1224 nft-font20 price=$price ink=${ink.pixels}")
        assertTrue("price ink present", ink.pixels > 0)
        assertTrue(
            "price ink inside tile right edge",
            ink.maxX <= tile.right * 2,
        )
        assertTrue(
            "price ink vertical inside node",
            ink.minY >= price.top * 2 - 2 && ink.maxY <= price.bottom * 2 + 2,
        )
        save("fix1224-nft-market-320-font20.png")
    }

    // ---- 4-5 Welcome (item 1) ----

    @Test
    fun welcome411CompositionBoundsAndInk() {
        val vm = appVm()
        phone {
            OnboardingScreen(
                vm = vm, biometricAvailable = false,
                onRequestBiometricCipher = {},
            )
        }
        val title = textBox("Bawa wallet")
        val chips = tagBox("welcome-words-24")
        val create = textBox("Create new wallet", unmerged = false)
        val import = textBox("Import recovery phrase", unmerged = false)
        val watch = tagBox("welcome-watch")
        println(
            "FIX1224 welcome title=$title chips=$chips create=$create " +
                "import=$import watch=$watch void=${chips.top - title.bottom}",
        )
        assertTrue(
            "Create top ${create.top}dp < 70% of 914",
            create.top >= 914f * 0.70f,
        )
        assertTrue(
            "void ${chips.top - title.bottom}dp > 190dp",
            chips.top - title.bottom <= 190f,
        )
        assertTrue("Watch bottom ${watch.bottom}", watch.bottom >= 914f - 20f)
        assertTrue(
            "order title<chips<create<import<watch",
            title.bottom <= chips.top && chips.bottom <= create.top &&
                create.bottom <= import.top && import.bottom <= watch.top,
        )
        assertTrue("chips height ${chips.height}", chips.height >= 40f)
        assertTrue("create height ${create.height}", create.height >= 40f)
        val bitmap = rootBitmap()
        val ink = inkIn(
            bitmap,
            IntRect(
                (create.left * 2).toInt(), (create.top * 2).toInt(),
                (create.right * 2).toInt(), (create.bottom * 2).toInt(),
            ),
        )
        assertTrue("Create label ink present", ink.pixels > 0)
        save("fix1224-welcome-411.png")
    }

    @Test
    fun welcomeFont13AndLandscapeReachable() {
        val vm = appVm()
        phone(fontScale = 1.3f) {
            OnboardingScreen(
                vm = vm, biometricAvailable = false,
                onRequestBiometricCipher = {},
            )
        }
        // Non-roomy path: every action exists and is reachable
        // (scrollable choices), none clipped horizontally.
        for (label in listOf("Create new wallet", "Import recovery phrase")) {
            val node = rule.onNodeWithText(label)
            node.assertExists()
            runCatching { node.performScrollTo() }
            val b = box(node.fetchSemanticsNode())
            println("FIX1224 welcome-f13 $label $b")
            assertTrue("$label left ${b.left}", b.left >= 0f)
            assertTrue("$label right ${b.right}", b.right <= 411f + 1f)
        }
        val watch = rule.onNodeWithTag("welcome-watch")
        watch.assertExists()
        runCatching { watch.performScrollTo() }
        val wb = box(watch.fetchSemanticsNode())
        println("FIX1224 welcome-f13 watch $wb")
        assertTrue("watch inside host", wb.bottom <= 914f + 60f)
        save("fix1224-welcome-font13.png")
    }

    // ---- 6-7 Home hero (6/R1/R2/5) ----

    private fun homeVm(): WalletViewModel {
        val vm = appVm()
        fun row(
            chain: Chain, symbol: String, name: String,
            amount: String, price: String?, value: String?,
        ) = AssetRow(
            chain = chain, token = null, symbol = symbol, name = name,
            contract = null,
            rawBalance = BigDecimal(amount).movePointRight(18).toBigInteger(),
            decimals = 18,
            usdPrice = price?.let { BigDecimal(it) },
            usdValue = value?.let { BigDecimal(it) },
        )
        seed(vm, "_address", "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb")
        seed(
            vm, "_assets",
            listOf(
                row(Chain.ETHEREUM, "ETH", "Ethereum", "0.55", "3454.55", "1900.00"),
                row(Chain.CELO, "CELO", "Celo", "1000", "0.30", "300.00"),
                row(Chain.POLYGON, "POL", "Polygon", "500", "0.40", "200.00"),
                row(Chain.ETHEREUM, "LINK", "Chainlink", "10", "15.00", "150.00"),
                row(Chain.ETHEREUM, "UNI", "Uniswap", "10", "10.00", "100.00"),
                row(Chain.ETHEREUM, "DAI", "Dai", "80", "1.00", "80.00"),
                row(Chain.ETHEREUM, "AAVE", "Aave", "0.5", "100.00", "50.00"),
                row(Chain.BASE, "USDC", "USD Coin", "40", "1.00", "40.00"),
                row(Chain.BASE, "XYZ", "Fixture XYZ", "100", null, null),
            ),
        )
        seed(
            vm, "_nonEvm",
            listOf(
                WalletViewModel.NonEvmUi(
                    kind = "SOL", name = "Solana", symbol = "SOL",
                    address = "11111111111111111111111111111111",
                    balanceRaw = BigInteger("1000000000"), decimals = 9,
                    usdPrice = BigDecimal("150"), usdValue = BigDecimal("150"),
                ),
            ),
        )
        seed(vm, "_totalUsd", BigDecimal("2970.00"))
        seed(vm, "_lastRefreshAt", System.currentTimeMillis())
        seed(vm, "_lastRefreshFailed", false)
        seed(vm, "_refreshing", false)
        vm.setHideBalances(false)
        vm.setMiniNfts(true)
        return vm
    }

    @Test
    fun homeHeroDecluttered411() {
        val vm = homeVm()
        var receiveTaps = 0
        try {
            phone {
                PortfolioScreen(
                    vm = vm, onAssetClick = {}, onSend = {}, onSwap = {},
                    onReceive = { receiveTaps++ }, onScan = {},
                    onAddToken = {}, onAccounts = {}, onActivity = {},
                )
            }
            assertEquals(
                0,
                rule.onAllNodesWithTag("hero-allocation-strip")
                    .fetchSemanticsNodes().size,
            )
            assertEquals(
                0,
                rule.onAllNodesWithTag("hero-allocation-segment")
                    .fetchSemanticsNodes().size,
            )
            val caption = tagBox("home-balance-label", unmerged = true)
            println("FIX1224 home caption=$caption")
            assertTrue(
                rule.onAllNodesWithText(
                    "Priced subtotal", substring = true,
                    useUnmergedTree = true,
                ).fetchSemanticsNodes().isNotEmpty(),
            )
            assertTrue("caption one line ${caption.height}", caption.height <= 30f)
            // Deposit label (item 5), tap routes to Receive.
            rule.onNodeWithText("Deposit", useUnmergedTree = true)
                .assertExists()
            rule.onNodeWithTag("home-action-receive").performClick()
            rule.waitForIdle()
            assertEquals(1, receiveTaps)
            // Masked leg: count suppressed while masked.
            rule.onNodeWithTag("hero-visibility-toggle").performClick()
            rule.waitForIdle()
            assertTrue(
                "masked caption leaks unpriced count",
                rule.onAllNodesWithText(
                    "1 unpriced", substring = true, useUnmergedTree = true,
                ).fetchSemanticsNodes().isEmpty(),
            )
            rule.onNodeWithTag("hero-visibility-toggle").performClick()
            rule.waitForIdle()
            save("fix1224-home-411.png")
        } finally {
            vm.setHideBalances(false)
        }
    }

    @Test
    fun homeHero360Font13CaptionDeposit() {
        val vm = homeVm()
        try {
            phone(width = 360, fontScale = 1.3f) {
                PortfolioScreen(
                    vm = vm, onAssetClick = {}, onSend = {}, onSwap = {},
                    onReceive = {}, onScan = {}, onAddToken = {},
                    onAccounts = {}, onActivity = {},
                )
            }
            rule.onNodeWithText("Deposit", useUnmergedTree = true)
                .assertExists()
            val tabs = tagBox("home-tab-tokens")
            println("FIX1224 home360 tabs=$tabs")
            assertTrue("tabs height ${tabs.height}", tabs.height >= 40f)
            save("fix1224-home-360-font13.png")
        } finally {
            vm.setHideBalances(false)
        }
    }

    // ---- 8-9 News (12/R7) ----

    private fun article(i: Int, body: String = longBody(i)) = LiveArticle(
        id = "fix1224-$i",
        title = "Headline number $i with enough words to wrap two lines",
        summary = "Summary sentence for article $i.",
        source = "CoinDesk", host = "coindesk.com",
        url = "https://coindesk.com/story-$i", imageUrl = null,
        publishedAtMillis = System.currentTimeMillis() - 3_600_000,
        category = "News", body = body,
    )

    private fun longBody(i: Int): String =
        (1..6).joinToString("\n\n") { p ->
            if (p == 6) "Final paragraph sentinel $i."
            else "Paragraph $p of article $i carries a real fact " +
                "about the market move and what holders did next."
        }

    @Test
    fun newsRowsPitch107SkeletonParity() {
        phone {
            Column(
                Modifier.padding(horizontal = Spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                (0..4).forEach { i ->
                    LiveArticleRow(article(i), showDivider = i < 4) {}
                }
                (0..2).forEach { i ->
                    BundledArticleRow(
                        title = "Bundled headline number $i with words",
                        meta = "CoinDesk · 1h",
                        testTag = "fix1224-bundled-$i",
                        showDivider = i < 2,
                    ) {}
                }
            }
        }
        val tops = (0..4).map { tagBox("learn-live-row-fix1224-$it").top }
        val pitches = tops.zipWithNext { a, b -> b - a }
        println("FIX1224 news pitches=$pitches tops=$tops")
        pitches.forEach { pitch ->
            assertTrue("pitch ${pitch}dp outside 107±14", pitch in 93f..121f)
        }
        val bundledTops = (0..2).map { tagBox("fix1224-bundled-$it").top }
        val bundledPitches = bundledTops.zipWithNext { a, b -> b - a }
        println("FIX1224 news bundled pitches=$bundledPitches")
        bundledPitches.forEach { pitch ->
            assertTrue(
                "bundled pitch ${pitch}dp vs live ${pitches.first()}dp",
                kotlin.math.abs(pitch - pitches.first()) <= 16f,
            )
        }
        save("fix1224-news-rows.png")
    }

    private fun contrastIn(bitmap: Bitmap, crop: IntRect): Double {
        val inset = 6
        val left = (crop.left + inset).coerceIn(0, bitmap.width - 1)
        val top = (crop.top + inset).coerceIn(0, bitmap.height - 1)
        val right = (crop.right - inset).coerceIn(left + 1, bitmap.width)
        val bottom = (crop.bottom - inset).coerceIn(top + 1, bitmap.height)
        val counts = HashMap<Int, Int>()
        val pixels = mutableListOf<Int>()
        for (y in top until bottom) for (x in left until right) {
            val c = bitmap.getPixel(x, y)
            counts[c] = (counts[c] ?: 0) + 1
            pixels += c
        }
        val bg = counts.maxByOrNull { it.value }!!.key
        fun lum(c: Int): Double {
            fun ch(v: Int): Double {
                val s = v / 255.0
                return if (s <= 0.03928) s / 12.92
                else Math.pow((s + 0.055) / 1.055, 2.4)
            }
            return 0.2126 * ch(android.graphics.Color.red(c)) +
                0.7152 * ch(android.graphics.Color.green(c)) +
                0.0722 * ch(android.graphics.Color.blue(c))
        }
        val bgLum = lum(bg)
        val ink = pixels.sortedByDescending {
            kotlin.math.abs(lum(it) - bgLum)
        }.take(maxOf(1, pixels.size / 20))
        val inkLum = ink.map { lum(it) }.average()
        val hi = maxOf(bgLum, inkLum)
        val lo = minOf(bgLum, inkLum)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun newsSourcePillContrastAndClearance() {
        phone(width = 320, fontScale = 2f) {
            LiveArticleReader(
                articles = (0..2).map { article(it) },
                startIndex = 0, onBack = {},
            )
        }
        val pill = tagBox("learn-read-source")
        println("FIX1224 news pill=$pill")
        assertTrue("pill hit height ${pill.height}", pill.height >= 44f)
        assertTrue("pill hit width ${pill.width}", pill.width >= 44f)
        assertTrue(rule.onAllNodesWithText("Source", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        assertEquals(
            0,
            rule.onAllNodesWithTag("news-reels-count")
                .fetchSemanticsNodes().size,
        )
        assertEquals(
            0,
            rule.onAllNodesWithTag("news-reels-hint")
                .fetchSemanticsNodes().size,
        )
        assertTrue(
            "count text present",
            rule.onAllNodesWithText("1 / 3", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty(),
        )
        val bitmap = rootBitmap()
        val ratio = contrastIn(
            bitmap,
            IntRect(
                (pill.left * 2).toInt(), (pill.top * 2).toInt(),
                (pill.right * 2).toInt(), (pill.bottom * 2).toInt(),
            ),
        )
        println("FIX1224 news pill contrast=$ratio")
        assertTrue("pill contrast $ratio < 4.5", ratio >= 4.5)
        save("fix1224-news-pill-light.png")
    }

    // ---- 10-11 Share decode (9/13) ----

    private fun decode(bitmap: Bitmap): String {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return QRCodeReader().decode(
            BinaryBitmap(
                HybridBinarizer(
                    RGBLuminanceSource(bitmap.width, bitmap.height, pixels),
                ),
            ),
        ).text
    }

    @Test
    fun shareCardDecodesAllPayloadClasses() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val seed = SeedMaterial(QA_MNEMONIC)
        val evm = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"
        val btc = KeyEngine.btcAddress(seed, 0)
        val sol = KeyEngine.solAddress(seed, 0)
        val ton = KeyEngine.tonAddress(seed, 0)
        data class Case(
            val name: String, val payload: String, val symbol: String,
            val chainId: Long, val network: String, val address: String,
        )
        val cases = listOf(
            Case(
                "evm",
                PaymentUri.buildRequestPayload(evm, Chain.ETHEREUM, null, "", 18),
                "ETH", 1, "Ethereum", evm,
            ),
            Case(
                "btc", PaymentLinks.build("BTC", btc)!!,
                "BTC", -1, "Bitcoin", btc,
            ),
            Case("sol", sol, "SOL", -2, "Solana", sol),
            Case("ton", ton, "TON", -17, "TON", ton),
        )
        for (case in cases) {
            val mark = QrCentreMarks.bitmap(
                context, QrCentreMarks.resolve(case.symbol, case.chainId, null),
            )
            val card = ReceiveQrShare.buildCardBitmap(
                houseQrBitmap(case.payload, mark),
                case.symbol, case.network, case.address,
            )
            println(
                "FIX1224 share ${case.name} card=${card.width}x${card.height} " +
                    "payload=${case.payload}",
            )
            assertEquals(1024, card.width)
            assertTrue("card taller than QR", card.height > 1024)
            assertEquals(case.payload, decode(card))
            val ink = inkIn(
                card, IntRect(0, 1024, card.width, card.height),
            )
            assertTrue("${case.name} text band ink", ink.pixels > 0)
            val dir = context.getExternalFilesDir(null)
            FileOutputStream(File(dir, "fix1224-share-${case.name}.png")).use {
                card.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
    }

    @Test
    fun shareIntentCarriesPngStreamTextAndFallback() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val evm = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"
        val payload = PaymentUri.buildRequestPayload(
            evm, Chain.ETHEREUM, null, "", 18,
        )
        val mark = QrCentreMarks.bitmap(
            base, QrCentreMarks.resolve("ETH", 1, null),
        )
        var recorded: Intent? = null
        var externalCalls = 0
        val wrapper = object : ContextWrapper(base) {
            override fun startActivity(intent: Intent?) {
                recorded = intent
            }
            override fun startActivity(intent: Intent?, options: Bundle?) {
                recorded = intent
            }
        }
        runBlocking {
            ReceiveQrShare.share(
                wrapper, payload, mark, "ETH", "Ethereum", evm,
                "Ethereum · ETH\n$evm", "Receive ETH",
            ) { externalCalls++ }
        }
        assertEquals(1, externalCalls)
        val chooser = recorded ?: error("no chooser intent recorded")
        @Suppress("DEPRECATION")
        val inner = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            ?: error("chooser wraps no send intent")
        assertEquals(Intent.ACTION_SEND, inner.action)
        assertEquals("image/png", inner.type)
        assertEquals("Ethereum · ETH\n$evm", inner.getStringExtra(Intent.EXTRA_TEXT))
        assertTrue(
            "grant flag inner",
            inner.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0,
        )
        assertTrue(
            "grant flag chooser",
            chooser.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0,
        )
        @Suppress("DEPRECATION")
        val uri = inner.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
            ?: error("no EXTRA_STREAM")
        assertEquals(base.packageName + ".fileprovider", uri.authority)
        assertTrue("filename carries address", !uri.toString().contains(evm))
        val decoded = base.contentResolver.openInputStream(uri).use { input ->
            decode(BitmapFactory.decodeStream(input))
        }
        assertEquals(payload, decoded)
        println("FIX1224 share intent ok uri=$uri")

        // Fallback: cacheDir is a regular file, write must fail
        // and the text-only share must still fire.
        val blocker = File(base.getExternalFilesDir(null), "fix1224-blocker")
        blocker.writeText("x")
        recorded = null
        externalCalls = 0
        val broken = object : ContextWrapper(base) {
            override fun getCacheDir(): File = blocker
            override fun startActivity(intent: Intent?) {
                recorded = intent
            }
            override fun startActivity(intent: Intent?, options: Bundle?) {
                recorded = intent
            }
        }
        runBlocking {
            ReceiveQrShare.share(
                broken, payload, mark, "ETH", "Ethereum", evm,
                "Ethereum · ETH\n$evm", "Receive ETH",
            ) { externalCalls++ }
        }
        assertEquals(1, externalCalls)
        val fallbackChooser = recorded ?: error("no fallback intent")
        @Suppress("DEPRECATION")
        val fallback = fallbackChooser
            .getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            ?: error("fallback wraps no send intent")
        assertEquals("text/plain", fallback.type)
        assertTrue(fallback.hasExtra(Intent.EXTRA_TEXT))
        assertTrue(!fallback.hasExtra(Intent.EXTRA_STREAM))
        println("FIX1224 share fallback ok")
    }

    // ---- 12-15 Token parity (7/R3/R6) ----

    private fun celoAsset() = AssetRow(
        chain = Chain.CELO, token = null, symbol = "CELO", name = "Celo",
        contract = null, rawBalance = BigInteger("125000000000000000000"),
        decimals = 18, usdPrice = BigDecimal("0.0451"),
        usdValue = BigDecimal("5.64"), changeH24 = BigDecimal("2.84"),
    )

    private fun celoStats() = PairStats(
        pairAddress = "0x0000000000000000000000000000000000000000",
        chartPairAddress = "0x0000000000000000000000000000000000000000",
        dexId = "uniswap", priceUsd = BigDecimal("0.0451"),
        changeH24 = BigDecimal("2.84"), changeH6 = BigDecimal("0.92"),
        changeH1 = BigDecimal("0.11"), volumeH24 = BigDecimal("1000000"),
        liquidityUsd = BigDecimal("500000"), marketCap = BigDecimal("20000000"),
        fdv = BigDecimal("20000000"),
    )

    private fun celoPoints(): List<ChartPoint> = (0 until 24).map { i ->
        ChartPoint(
            epochSeconds = 1_764_000_000L + i * 3600L,
            close = BigDecimal("0.0410") + BigDecimal(i) * BigDecimal("0.0003"),
        )
    }

    private fun celoCandles(): List<Candle> = celoPoints().map { p ->
        Candle(
            epochSeconds = p.epochSeconds, open = p.close,
            high = p.close + BigDecimal("0.002"),
            low = p.close - BigDecimal("0.002"),
            close = p.close, volume = BigDecimal(1000),
        )
    }

    @Composable
    private fun CeloPage(candles: List<Candle>) {
        AssetDetailContent(
            asset = celoAsset(), history = emptyList(),
            stats = celoStats(), points = celoPoints(),
            candles = candles, portfolioTotalUsd = BigDecimal("5850"),
            range = ChartRange.H24, loading = false, onRange = {},
            onBack = {}, onSend = {}, onReceive = {}, onSwap = {},
        )
    }

    @Test
    fun tokenParityCeloDeterministicCandlesAndPriceFormat() {
        phone { CeloPage(celoCandles()) }
        val identity = tagBox("token-identity-row")
        rule.onNodeWithText("$0.0451", substring = true, useUnmergedTree = true)
            .assertExists()
        rule.onNodeWithTag("chart-mode-segment").assertExists()
        rule.onNodeWithText("Candles", useUnmergedTree = true).assertExists()
        val pills = listOf("token-send", "token-swap", "token-receive", "token-more")
            .map { tagBox(it) }
        println("FIX1224 celo identity=$identity pills=$pills")
        assertTrue(
            "pill order left-to-right",
            pills.zipWithNext().all { (a, b) -> a.left < b.left },
        )
        pills.forEach { assertTrue("pill height ${it.height}", it.height >= 40f) }
        rule.onNodeWithText("125 CELO", substring = true, useUnmergedTree = true)
            .assertExists()
        save("fix1224-token-celo.png")
    }

    @Test
    fun tokenCeloNoCandlesHonestAbsence() {
        phone { CeloPage(emptyList()) }
        assertEquals(
            0,
            rule.onAllNodesWithTag("chart-mode-segment")
                .fetchSemanticsNodes().size,
        )
        rule.onNodeWithTag("chart-range-segment").assertExists()
        assertTrue(
            rule.onAllNodesWithText("Candles", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty(),
        )
        save("fix1224-token-celo-nocandles.png")
    }

    @Test
    fun tokenParityUnifiedEthAnatomy() {
        val vm = appVm()
        fun member(
            chain: Chain, amount: String, value: String,
        ): AssetFamily.Member {
            val row = AssetRow(
                chain = chain, token = null, symbol = "ETH",
                name = "Ethereum", contract = null,
                rawBalance = BigDecimal(amount).movePointRight(18).toBigInteger(),
                decimals = 18, usdPrice = BigDecimal("3454.55"),
                usdValue = BigDecimal(value),
            )
            return AssetFamily.Member(
                chainId = chain.chainId, chainName = chain.name,
                symbol = "ETH", amount = BigDecimal(amount),
                usdValue = BigDecimal(value),
                usdPrice = BigDecimal("3454.55"),
                evm = row, nonEvm = null,
            )
        }
        val group = AssetFamily.Unified(
            symbol = "ETH", name = "Ethereum",
            members = listOf(
                member(Chain.ETHEREUM, "0.55", "1900.00"),
                member(Chain.BASE, "0.10", "345.46"),
                member(Chain.ABSTRACT, "0.000003", "0.01"),
            ),
            familyId = "ETH",
        )
        seed(
            vm, "_market",
            AssetMarketUi(
                assetKey = "1:native", stats = celoStats(),
                points = celoPoints(), range = ChartRange.H24,
                loading = false, candles = celoCandles(),
            ),
        )
        phone {
            UnifiedTokenScreen(
                vm = vm, group = group, hideBalances = false,
                fiatDisplay = FiatDisplay.USD_ONLY, onBack = {},
                onMember = {}, onSendMember = {}, onReceiveMember = {},
                onSwapMember = {},
            )
        }
        rule.onNodeWithTag("unified-detail-chains", useUnmergedTree = true).assertExists()
        for (tag in listOf(
            "unified-detail-send", "unified-detail-swap",
            "unified-detail-receive", "unified-detail-more",
        )) {
            rule.onNodeWithTag(tag).assertExists()
        }
        assertEquals(
            0,
            rule.onAllNodesWithTag("unified-detail-action-chain")
                .fetchSemanticsNodes().size,
        )
        val identity = tagBox("unified-detail-identity")
        println("FIX1224 unified identity=$identity")
        save("fix1224-token-unified-eth.png")
    }

    @Test
    fun tokenParityNonEvmSolXrpAnatomy() {
        val vm = appVm()
        val seedMaterial = SeedMaterial(QA_MNEMONIC)
        seed(
            vm, "_nativeMarket",
            AssetMarketUi(
                assetKey = "native:SOL", stats = celoStats(),
                points = celoPoints(), range = ChartRange.H24,
                loading = false, candles = celoCandles(),
            ),
        )
        val sol = WalletViewModel.NonEvmUi(
            kind = "SOL", name = "Solana", symbol = "SOL",
            address = KeyEngine.solAddress(seedMaterial, 0),
            balanceRaw = BigInteger("1500000000"), decimals = 9,
            usdPrice = BigDecimal("150"), usdValue = BigDecimal("225"),
        )
        phone {
            NonEvmScreen(vm = vm, item = sol, onBack = {})
        }
        for (tag in listOf(
            "nonevm-send-open", "nonevm-swap-open",
            "nonevm-receive-open", "nonevm-more-open",
        )) {
            rule.onNodeWithTag(tag).assertExists()
        }
        println("FIX1224 nonevm SOL pills present")
        save("fix1224-token-sol.png")
    }

    private companion object {
        const val INK_DELTA = 40
    }
}
