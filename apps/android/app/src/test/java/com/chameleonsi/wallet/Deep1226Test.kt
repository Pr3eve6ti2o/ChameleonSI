package com.chameleonsi.wallet

import com.chameleonsi.wallet.nft.MarketListing
import com.chameleonsi.wallet.nft.MarketResult
import com.chameleonsi.wallet.nft.Marketplace
import com.chameleonsi.wallet.nft.NftMarketplacePolicy
import com.chameleonsi.wallet.nft.NftMarketplaceService
import com.chameleonsi.wallet.swap.SwapRouteSources
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 26 Dec deep cross-verify fixes: NFT tile gap, Stale
 * branch, clean load states, Priced subtotal wording,
 * Listed breadth/partial-keep, unified parity, swap
 * source deadline. Structural pins so none regress.
 */
class Deep1226Test {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    private fun strings(): String {
        val a = File("src/main/res/values/strings.xml")
        val b = File("app/src/main/res/values/strings.xml")
        return (if (a.exists()) a else b).readText()
    }

    @Test
    fun nftTileHasNoReserveGap() {
        val market = read("ui/screens/NftMarketplace.kt")
        val owned = read("ui/screens/Collectibles.kt")
        // The 3-line reserve caused the huge name-to-
        // marketplace gap in ChameleonSI's recording.
        assertFalse(market.contains("lineHeight * 3"))
        assertFalse(owned.contains("lineHeight * 3"))
        // Tight like News: name real lines, xs gap, source.
        assertTrue(market.contains("Spacer(Modifier.height(Spacing.xs))"))
        assertTrue(owned.contains("Spacer(Modifier.height(Spacing.xs))"))
        // Names still never cut at 3 lines.
        assertTrue(market.contains("maxLines = 3"))
        assertTrue(owned.contains("maxLines = 3"))
    }

    @Test
    fun staleFreshnessLineGoneEverywhere() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertFalse(portfolio.contains("liveStaleText"))
        assertFalse(portfolio.contains("unifiedFreshness"))
        assertTrue(portfolio.contains("freshnessText = null"))
        assertFalse(strings().contains("Stale · As of"))
        val stats = read("ui/StatsPolicy.kt")
        assertFalse(stats.contains("badgeText"))
        assertFalse(stats.contains("Stale · As of"))
    }

    @Test
    fun cleanLoadStatesNoOpenErrorText() {
        val xml = strings()
        assertFalse(xml.contains("Couldn't load"))
        assertFalse(xml.contains("Couldn’t load"))
        assertFalse(xml.contains("Update failed"))
        assertTrue(xml.contains("Listings unavailable"))
        assertTrue(xml.contains("No data available"))
        val activity = read("history/ActivityFeed.kt")
        assertFalse(activity.contains("couldn't load"))
        assertTrue(activity.contains("not shown"))
    }

    @Test
    fun pricedSubtotalWordingGone() {
        val home = read("ui/HomePolicy.kt")
        assertFalse(home.contains("\"Priced subtotal"))
        assertTrue(home.contains("Total of priced holdings"))
    }

    @Test
    fun listedBreadthChainsAndTypes() {
        val openSea = NftMarketplaceService.OPENSEA_COLLECTIONS
        assertTrue(openSea.size >= 20)
        assertTrue(openSea.map { it.chainId }.distinct().size >= 6)
        assertTrue(
            NftMarketplaceService.MAGIC_EDEN_COLLECTIONS.size >= 9,
        )
        assertEquals(
            openSea.size, openSea.map { it.slug }.distinct().size,
        )
    }

    @Test
    fun partialResultShownButNeverCached() {
        val listing = MarketListing(
            marketplace = Marketplace.OPENSEA, chainId = 1,
            chainName = "Ethereum", name = "Ape #1",
            collectionName = null,
            imageUrl = "https://example.com/a.png",
            priceText = "1 ETH", contract = "0xabc",
            tokenId = "1", seller = null,
            buyUrl = "https://opensea.io/item/ethereum/0xabc/1",
            canConnectInApp = true,
        )
        assertTrue(
            NftMarketplacePolicy.shouldCache(
                MarketResult(listOf(listing), emptySet()),
            ),
        )
        // One collection down inside a leg: grid paints,
        // cache must not freeze the thin result.
        assertFalse(
            NftMarketplacePolicy.shouldCache(
                MarketResult(
                    listOf(listing), emptySet(), partial = true,
                ),
            ),
        )
    }

    @Test
    fun slowCollectionDoesNotDiscardCompleted() = runBlocking {
        // Magic Eden: one collection answers, the rest
        // hang past the collection budget shape — here
        // they throw, which must settle partial, not
        // discard the completed collection.
        val service = NftMarketplaceService(
            openSeaJson = { throw IllegalStateException("down") },
            getJson = { url ->
                when {
                    url.contains("okay_bears") ->
                        Json.parseToJsonElement(
                            """[{"tokenMint":"9zZG2DqMLzqx1fumuQSqk6rTWnPJ3SEZY2GSSSUzZ4iR",
                            "seller":"s","priceInfo":{"solPrice":{"rawAmount":"1000000000"}},
                            "token":{"name":"Okay Bear #1","collectionName":"Okay Bears",
                            "image":"https://arweave.net/a"}}]""",
                        )
                    url.contains("magiceden") ->
                        throw IllegalStateException("down")
                    else -> throw IllegalStateException("down")
                }
            },
        )
        val result = service.fetchListings()
        assertEquals(1, result.listings.size)
        assertEquals(
            Marketplace.MAGIC_EDEN, result.listings[0].marketplace,
        )
        assertTrue(result.partial)
        assertFalse(NftMarketplacePolicy.shouldCache(result))
    }

    @Test
    fun unifiedHostParitySections() {
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("unified-token-activity-expander"))
        assertTrue(portfolio.contains("unified-token-supply"))
        assertTrue(portfolio.contains("details = unifiedDetails"))
        assertTrue(portfolio.contains("loadEvmTokenDetails(canonicalMember.evm)"))
        // Activity expander precedes unified Market.
        val activityAt =
            portfolio.indexOf("unified-token-activity-expander")
        val marketAt = portfolio.indexOf(
            "tagPrefix = \"unified-\",", activityAt,
        )
        assertTrue(activityAt in 0 until marketAt)
    }

    @Test
    fun swapSourceDeadlineKeepsFastSource() = runBlocking {
        val slow = SwapRouteSources.timedSource(timeoutMs = 100) {
            delay(5_000)
            "slow"
        }
        assertTrue(slow.isFailure)
        val fast = SwapRouteSources.timedSource(timeoutMs = 5_000) {
            "fast"
        }
        assertEquals("fast", fast.getOrNull())
    }
}
