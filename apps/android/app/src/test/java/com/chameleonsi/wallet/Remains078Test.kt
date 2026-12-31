package com.chameleonsi.wallet

import com.chameleonsi.wallet.discover.NewsImageWarmPolicy
import com.chameleonsi.wallet.swap.PickerOption
import com.chameleonsi.wallet.swap.SwapPickerPolicy
import com.chameleonsi.wallet.swap.SwapTokenKey
import com.chameleonsi.wallet.ui.MoneyScreensPolicy
import com.chameleonsi.wallet.ui.NonEvmRefreshPolicy
import com.chameleonsi.wallet.ui.WalletViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** remains078: Swap canonical disabled Selected, search
 *  chain subtitle, Send SOL zero, BTC symbol, News
 *  images offline. */
class Remains078Test {

    private fun option(
        symbol: String,
        contract: String,
        verified: Boolean = true,
    ) = PickerOption(
        key = SwapTokenKey(1L, contract),
        symbol = symbol,
        name = symbol,
        decimals = 18,
        verified = verified,
    )

    @Test
    fun canonicalPepeUniDisabledSelectedNotHidden() {
        val pepe = option(
            "PEPE",
            "0x6982508145454ce325ddbe47a25d4ec3d2311933",
        )
        val uni = option(
            "UNI",
            "0x1f9840a85d5af5bf1d1762f925bdaddc4201f984",
        )
        val impostor = option(
            "PEPE",
            "0x0000000000000000000000000000000000000001",
            verified = false,
        )
        assertTrue(
            SwapPickerPolicy.isDisabledSelected(pepe, pepe.key),
        )
        assertTrue(
            SwapPickerPolicy.isDisabledSelected(uni, uni.key),
        )
        assertFalse(
            SwapPickerPolicy.isDisabledSelected(impostor, pepe.key),
        )
        assertFalse(
            SwapPickerPolicy.isDisabledSelected(pepe, null),
        )
        // Sheet renders disabled, Swap keeps the row.
        val swap = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/Swap.kt",
        ).readText()
        assertTrue(swap.contains("disabledKey ="))
        assertFalse(
            swap.contains("filter { !SwapPickerPolicy.isExcluded"),
        )
        val sheet = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/" +
                "SwapPickerSheet.kt",
        ).readText()
        assertTrue(sheet.contains("enabled = !disabledSelected"))
        assertTrue(sheet.contains("R.string.send_selected"))
        assertTrue(sheet.contains("pickerListState.scrollToItem(0)"))
    }

    @Test
    fun searchRowsNameChainInSubtitle() {
        val search = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/" +
                "GlobalSearch.kt",
        ).readText()
        assertTrue(search.contains("searchChainName(record.chainId)"))
        assertTrue(
            search.contains("searchChainName(candidate.chainId)"),
        )
        assertTrue(search.contains("searchChainName(pool.chainId)"))
    }

    @Test
    fun sendSolZeroFindableBySearch() {
        // Zero-balance SOL, searched: visible.
        assertTrue(
            MoneyScreensPolicy.sendNonEvmVisible(
                balanceKnown = true, held = false,
                queryMatches = true, queryBlank = false,
                selected = false,
            ),
        )
        // Browse lists zero rows last (partition).
        assertTrue(
            MoneyScreensPolicy.sendNonEvmVisible(
                balanceKnown = true, held = false,
                queryMatches = true, queryBlank = true,
                selected = false,
            ),
        )
        // Selected zero always shows; unknown shows as —.
        assertTrue(
            MoneyScreensPolicy.sendNonEvmVisible(
                balanceKnown = true, held = false,
                queryMatches = false, queryBlank = true,
                selected = true,
            ),
        )
        assertTrue(
            MoneyScreensPolicy.sendNonEvmVisible(
                balanceKnown = false, held = false,
                queryMatches = true, queryBlank = false,
                selected = true,
            ),
        )
    }

    @Test
    fun btcSeedUnknownOnlyWhenEmpty() {
        assertTrue(NonEvmRefreshPolicy.shouldSeed(emptyList()))
        val btc = NonEvmRefreshPolicy.nativeEntry(
            previous = null, kind = "BTC", name = "Bitcoin",
            symbol = "BTC", address = "bc1qexample",
            balanceRaw = null, decimals = 8,
            usdPrice = null, usdValue = null, changeH24 = null,
        )
        assertEquals("BTC", btc.symbol)
        assertFalse(btc.balanceKnown)
        assertFalse(
            NonEvmRefreshPolicy.shouldSeed(listOf(btc)),
        )
    }

    @Test
    fun newsImageWarmPlanDistinctCappedHostSpread() {
        val urls = listOf(
            "https://a.example/1.jpg",
            "https://a.example/2.jpg",
            "https://b.example/1.jpg",
            "https://a.example/1.jpg",
            "http://c.example/x.jpg",
            null,
            "https://b.example/2.jpg",
        )
        assertEquals(
            listOf(
                "https://a.example/1.jpg",
                "https://b.example/1.jpg",
                "https://a.example/2.jpg",
                "https://b.example/2.jpg",
            ),
            NewsImageWarmPolicy.plan(urls),
        )
        assertEquals(
            2,
            NewsImageWarmPolicy.plan(urls, cap = 2).size,
        )
        val app = File(
            "src/main/java/com/chameleonsi/wallet/" +
                "WalletApplication.kt",
        ).readText()
        assertTrue(app.contains("filesDir.resolve(\"image_cache\")"))
        assertFalse(app.contains("cacheDir.resolve(\"image_cache\")"))
    }
}
