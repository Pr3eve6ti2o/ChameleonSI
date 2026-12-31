package com.chameleonsi.wallet.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.nft.MarketListing
import com.chameleonsi.wallet.nft.MarketResult
import com.chameleonsi.wallet.nft.Marketplace
import com.chameleonsi.wallet.nft.NftFailures
import com.chameleonsi.wallet.nft.NftMarketplacePolicy
import com.chameleonsi.wallet.ui.theme.AlphaTokens
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing
import kotlinx.coroutines.CancellationException

/**
 * NFT marketplace section for the empty gallery (connect3h,
 * 19 Dec 2026): real listed NFTs from OpenSea (EVM,
 * per-device key), Magic Eden (Solana, keyless) and Getgems
 * (TON, keyless via TON Center), in the owned gallery's tile
 * anatomy — art square, chain badge lower-left, title below
 * — plus the price pill that makes it a listing.
 *
 * Tap a listing -> main details -> "Buy on OpenSea" opens
 * the exact item page in the in-app browser with the
 * EIP-1193 provider enabled: connect (native approval
 * sheet), buy on the site (existing gated signing), Back
 * returns here and refreshes the owned gallery so the
 * bought NFT displays. Solana/TON listings read "View on
 * X" with one honest line: this wallet injects no provider
 * for those chains yet. Rarible (key-required API) and HOT
 * Craft (NEAR; Paras/Mintbase defunct) are redirect chips,
 * never faked listings.
 */

/** Public listings, cached briefly so segment re-entry and
 *  the detail round-trip do not refetch every marketplace. */
object MarketListingsCache {
    private const val TTL_MS: Long = 5L * 60 * 1000
    @Volatile private var cached: MarketResult? = null
    @Volatile private var cachedAtMs: Long = 0L

    fun get(nowMs: Long = System.currentTimeMillis()): MarketResult? =
        cached?.takeIf { nowMs - cachedAtMs in 0..TTL_MS }

    fun put(result: MarketResult, nowMs: Long = System.currentTimeMillis()) {
        // BH-212: never cache a partial result.
        if (NftMarketplacePolicy.shouldCache(result)) {
            cached = result
            cachedAtMs = nowMs
        }
    }

    fun clear() {
        cached = null
        cachedAtMs = 0L
    }
}

data class MarketBrowse(
    val title: String,
    val url: String,
    val enableProvider: Boolean,
    /** Wave3: listing chain seeds the dApp session chain
     *  (connect sheet still approves it — never silent),
     *  and the expected listing binds the site's buy tx
     *  in the signing sheet (Seaport.binding). */
    val seedChainId: Long? = null,
    val expectedListing:
        com.chameleonsi.wallet.dapp.Seaport.ExpectedListing? = null,
)

/** Expected-listing facts for an EVM listing, or null when
 *  the listing cannot bind (non-EVM / no exact price). */
fun MarketListing.expectedListing():
    com.chameleonsi.wallet.dapp.Seaport.ExpectedListing? {
    val raw = priceRaw ?: return null
    if (chainId <= 0) return null
    return com.chameleonsi.wallet.dapp.Seaport.ExpectedListing(
        chainId = chainId,
        chainName = chainName,
        contract = contract,
        tokenId = tokenId,
        priceRaw = raw,
        priceDecimals = priceDecimals,
        priceCurrency = priceCurrency,
        paymentToken = paymentToken,
        priceText = priceText,
    )
}

/**
 * Full-screen marketplace overlay (detail / buy browser),
 * hosted ABOVE the gallery's scroll column by
 * CollectiblesSegmentContent — nesting either inside the
 * empty branch's verticalScroll would measure them with
 * infinite height. Returns true when it rendered.
 */
@Composable
fun MarketOverlay(
    selected: MarketListing?,
    browsing: MarketBrowse?,
    onBackFromDetail: () -> Unit,
    onOpenBrowse: (MarketBrowse) -> Unit,
    onCloseBrowse: () -> Unit,
    // Marketplace buy browser occupancy: AppRoot hides the
    // bottom nav + lifts the content cap while it is up,
    // exactly as Discover's DApp browser does.
    onWebViewOpenChange: (Boolean) -> Unit = {},
): Boolean {
    LaunchedEffect(browsing != null) {
        onWebViewOpenChange(browsing != null)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onWebViewOpenChange(false) }
    }
    androidx.activity.compose.BackHandler(
        enabled = browsing != null || selected != null,
    ) {
        if (browsing != null) onCloseBrowse() else onBackFromDetail()
    }
    browsing?.let { browse ->
        InAppBrowserScreen(
            title = browse.title,
            url = browse.url,
            viewOnlyNote = if (browse.enableProvider) {
                stringResource(R.string.discover_view_only_not_connected)
            } else {
                null
            },
            onBack = onCloseBrowse,
            enableProvider = browse.enableProvider,
            seedChainId = browse.seedChainId,
            expectedListing = browse.expectedListing,
        )
        return true
    }
    selected?.let { listing ->
        MarketListingDetail(
            listing = listing,
            onBack = onBackFromDetail,
            onOpen = { title, url, connect ->
                if (NftMarketplacePolicy.allowedBuyUrl(url)) {
                    onOpenBrowse(
                        MarketBrowse(
                            title, url, connect,
                            seedChainId = if (connect && listing.chainId > 0) {
                                listing.chainId
                            } else {
                                null
                            },
                            expectedListing = if (connect) {
                                listing.expectedListing()
                            } else {
                                null
                            },
                        ),
                    )
                }
            },
        )
        return true
    }
    return false
}

/**
 * Listed-for-sale section shown only when the merged owned
 * gallery is empty (or a search matches no owned item).
 * Detail and browser are deliberately not rendered here:
 * [MarketOverlay] hosts them above the gallery scroll.
 */
@Composable
fun NftMarketplaceSection(
    query: String,
    loader: suspend ((MarketResult) -> Unit) -> MarketResult,
    onOpenListing: (MarketListing) -> Unit = {},
    onOpenBrowse: (MarketBrowse) -> Unit = {},
    // Fixture/capture seam: render this result, no fetch.
    initialResult: MarketResult? = null,
    // C1: the Listed tab header already says "Listed for
    // sale" top-right — no duplicate heading in the body.
    showHeading: Boolean = true,
    onClearQuery: () -> Unit = {},
) {
    var filter by remember { mutableStateOf<Marketplace?>(null) }
    val cached = remember(initialResult) {
        initialResult ?: MarketListingsCache.get()
    }
    var result by remember(initialResult) { mutableStateOf(cached) }
    var loading by remember(initialResult) {
        mutableStateOf(cached == null)
    }
    var loadFailed by remember(initialResult) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    // Batch D: typed failure clock + bounded auto-retry
    // budget for this visit (see NftFailures).
    var nowMs by remember {
        mutableLongStateOf(System.currentTimeMillis())
    }
    var autoRetries by remember { mutableIntStateOf(0) }
    // 26 Dec breadth: page the fetched grid instead of
    // rendering every tile (art joins) at once.
    var visibleCount by remember(filter, query, attempt) {
        mutableIntStateOf(24)
    }

    LaunchedEffect(initialResult, attempt) {
        if (initialResult != null) {
            result = initialResult
            loading = false
            loadFailed = false
            return@LaunchedEffect
        }
        // A fresh cache entry is enough for segment re-entry;
        // Retry (attempt > 0) always re-reads the marketplaces.
        if (attempt == 0 && result != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        loadFailed = false
        try {
            // 25 Dec NFT speed: paint each marketplace leg
            // as it lands; the slowest leg no longer gates
            // the first tiles (was all-or-nothing, 25s cap).
            val fresh = loader { partial -> result = partial }
            result = fresh
            MarketListingsCache.put(fresh)
            loadFailed = fresh.listings.isEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }

    // C1: only displayable listings reach the grid.
    val all = NftMarketplacePolicy.displayable(
        result?.listings ?: emptyList(),
    )
    val searched = NftMarketplacePolicy.filter(all, query)
    val shown = if (filter == null) {
        searched
    } else {
        searched.filter { it.marketplace == filter }
    }
    // Batch D clean UI: one typed failure drives the
    // retry surface — "Retry in N min" while a rate/
    // cooldown window runs, no Retry button to hammer
    // with, and at most MAX_AUTO_RETRIES automatic
    // retries when the window expires. No raw error,
    // host or code ever reaches this surface.
    val marketFailure = result?.failures?.values
        ?.let { NftFailures.mostActionable(it.toList()) }
    val retryWaitMinutes = marketFailure?.retryInMinutes(nowMs)
    val canRetry = marketFailure?.manualRetryAllowed(nowMs) ?: true
    val retryDetail = retryWaitMinutes?.let {
        stringResource(R.string.collectibles_notice_retry_in, it)
    }
    LaunchedEffect(marketFailure?.retryAtMs, attempt) {
        if (initialResult != null) return@LaunchedEffect
        val failure = marketFailure ?: return@LaunchedEffect
        val delayMs = NftFailures.autoRetryDelayMs(
            failure, System.currentTimeMillis(), autoRetries,
        )
        if (delayMs == null) {
            // Budget spent or wait unbounded: still flip
            // the clock at the deadline so manual Retry
            // appears exactly when it becomes sensible.
            val at = failure.retryAtMs
            val wait = (at ?: 0L) - System.currentTimeMillis()
            if (failure.waitsForRetryAt && wait in 1..NftFailures.MAX_RETRY_WAIT_MS) {
                kotlinx.coroutines.delay(wait + 250)
                nowMs = System.currentTimeMillis()
            }
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(delayMs + 250)
        nowMs = System.currentTimeMillis()
        autoRetries++
        attempt++
    }
    // C1: search is per-tab — a Listed search with no
    // matches says so here with Clear, never a blank tab.
    if (!loading && query.isNotBlank() && searched.isEmpty()) {
        Column(
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
            modifier = Modifier.fillMaxWidth().testTag("nft-marketplace"),
        ) {
            HouseStateBlock(
                heading = stringResource(
                    R.string.collectibles_no_listings_match, query.trim(),
                ),
                compact = true,
                // BH-212: a search miss while a leg is down
                // is not proof nothing matches — name it.
                detail = result?.failed?.takeIf { it.isNotEmpty() }?.let { failed ->
                    stringResource(
                        R.string.collectibles_market_unavailable,
                        failed.joinToString(", ") { it.displayName },
                    )
                },
                actionLabel = when {
                    result?.failed?.isNotEmpty() == true && canRetry ->
                        stringResource(R.string.common_retry)
                    result?.failed?.isNotEmpty() == true -> null
                    else -> stringResource(
                        R.string.collectibles_clear_search,
                    )
                },
                actionTestTag = "nft-market-clear-search",
                onAction = when {
                    result?.failed?.isNotEmpty() == true && canRetry ->
                        ({ attempt += 1 })
                    result?.failed?.isNotEmpty() == true -> null
                    else -> onClearQuery
                },
            )
        }
        return
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.fillMaxWidth().testTag("nft-marketplace"),
    ) {
        if (showHeading) Text(
            stringResource(R.string.collectibles_listed_for_sale),
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
            // Wave41: listed heading identity uncapped.
            maxLines = Int.MAX_VALUE,
        )
        when {
            loading && all.isEmpty() -> SkeletonTileGrid()
            loadFailed && all.isEmpty() -> HouseStateBlock(
                heading = stringResource(
                    R.string.collectibles_couldnt_load_listings,
                ),
                compact = true,
                detail = retryDetail,
                actionLabel = if (canRetry) {
                    stringResource(R.string.common_retry)
                } else {
                    null
                },
                actionTestTag = "nft-market-retry",
                onAction = if (canRetry) ({ attempt++ }) else null,
            )
            else -> {
                // BH-212: chips are the supported
                // marketplaces, always — a failed leg keeps
                // its chip instead of vanishing.
                val markets = NftMarketplacePolicy.chipMarkets()
                run {
                    // Wave41: market chip row align first line at large font.
                    Row(
                        verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) androidx.compose.ui.Alignment.Top else androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                        modifier = Modifier.fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                    ) {
                        HouseSelectChip(
                            label = stringResource(
                                R.string.collectibles_market_all,
                            ),
                            wrapLabel = true,
                            selected = filter == null,
                            testTag = "nft-market-chip-all",
                            onClick = { filter = null },
                        )
                        markets.forEach { market ->
                            HouseSelectChip(
                                label = market.displayName,
                                // Wave21: market identity chip wraps whole.
                                wrapLabel = true,
                                selected = filter == market,
                                testTag = "nft-market-chip-${market.name}",
                                onClick = { filter = market },
                            )
                        }
                        // Trailing room: the last chip scrolls
                        // clear of the edge instead of clipping
                        // flush against it.
                        Spacer(Modifier.size(Spacing.xs))
                    }
                }
                // FIX1226-C: no partial-error row above the
                // listings. BH-212 named the failed leg there
                // so it could not be missed, but it pushed
                // the grid down and duplicated the state
                // block when the failed market was selected
                // or nothing showed. Clean reposition: the
                // quiet named line + Retry sits BELOW the
                // grid (else branch); empty/selected-failed
                // states already name it in their block.
                when {
                    filter != null && filter in (result?.failed ?: emptySet()) ->
                        HouseStateBlock(
                            heading = stringResource(
                                R.string.collectibles_market_unavailable,
                                filter!!.displayName,
                            ),
                            compact = true,
                            detail = retryDetail,
                            actionLabel = if (canRetry) {
                                stringResource(R.string.common_retry)
                            } else {
                                null
                            },
                            actionTestTag = "nft-market-retry-selected",
                            onAction = if (canRetry) {
                                ({ attempt++ })
                            } else {
                                null
                            },
                        )
                    shown.isEmpty() && !loading -> HouseStateBlock(
                        heading = stringResource(
                            R.string.collectibles_couldnt_load_listings,
                        ),
                        compact = true,
                        detail = retryDetail,
                        actionLabel = if (canRetry) {
                            stringResource(R.string.common_retry)
                        } else {
                            null
                        },
                        actionTestTag = "nft-market-retry-empty",
                        onAction = if (canRetry) {
                            ({ attempt++ })
                        } else {
                            null
                        },
                    )
                    else -> Column(
                        verticalArrangement =
                            Arrangement.spacedBy(Spacing.md),
                    ) {
                        MarketListingGrid(
                            listings = shown.take(visibleCount),
                            onOpen = onOpenListing,
                        )
                        if (shown.size > visibleCount) {
                            HouseSecondaryButton(
                                label = stringResource(
                                    R.string.common_load_more,
                                ),
                                testTag = "nft-market-load-more",
                                onClick = { visibleCount += 24 },
                            )
                        }
                        // FIX1226-C: failed leg named quietly
                        // below the listings, never above them
                        // and never silent (BH-212 honesty).
                        result?.failed?.takeIf {
                            it.isNotEmpty()
                        }?.let { failed ->
                            Row(
                                verticalAlignment =
                                    Alignment.CenterVertically,
                                horizontalArrangement =
                                    Arrangement.spacedBy(Spacing.sm),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    stringResource(
                                        R.string
                                            .collectibles_market_unavailable,
                                        failed.joinToString(", ") {
                                            it.displayName
                                        },
                                    ) + (retryDetail?.let { " · $it" } ?: ""),
                                    style = MaterialTheme.typography
                                        .bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                        .testTag("nft-market-partial"),
                                    maxLines = Int.MAX_VALUE,
                                )
                                if (canRetry) HouseTextButton(
                                    label = stringResource(
                                        R.string.common_retry,
                                    ),
                                    testTag = "nft-market-retry-leg",
                                    onClick = { attempt++ },
                                )
                            }
                        }
                    }
                }
            }
        }
        // C1: no redirect chips for marketplaces/chains whose
        // NFTs cannot display here (Rarible/NEAR doors read as
        // listings from undisplayable chains). The listing
        // detail's own buy redirect is unchanged.
    }
}


@Composable
private fun MarketListingGrid(
    listings: List<MarketListing>,
    onOpen: (MarketListing) -> Unit,
) {
    BoxWithConstraints {
        val columns = when {
            maxWidth < Spacing.xl * 20 -> 2
            maxWidth < Spacing.xl * 30 -> 3
            else -> 4
        }
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            listings.chunked(columns).forEach { row ->
                // Wave41: listing grid row align first line at large font.
                Row(
                    verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) androidx.compose.ui.Alignment.Top else androidx.compose.ui.Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    row.forEach { listing ->
                        MarketListingTile(
                            listing = listing,
                            modifier = Modifier.weight(1f),
                            onClick = { onOpen(listing) },
                        )
                    }
                    repeat(columns - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** Listing tile: the owned gallery's anatomy (art, chain
 *  badge lower-left, title below) + price pill on the art
 *  and the marketplace line under the title. */
@Composable
fun MarketListingTile(
    listing: MarketListing,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    var loadFailed by remember(listing.id, listing.imageUrl) {
        mutableStateOf(false)
    }
    var imageLoaded by remember(listing.id, listing.imageUrl) {
        mutableStateOf(false)
    }
    // Wave3: at very large font scales the on-art price
    // pill covers the chain badge and breaks mid-number
    // (320dp/font2.0 capture); there the price moves to a
    // line under the subtitle, whole.
    val priceFontScale =
        androidx.compose.ui.platform.LocalDensity.current.fontScale
    val priceOnArt = priceFontScale <= 1.6f
    Column(
        modifier = modifier
            .testTag("nft-market-tile-${listing.id}")
            // FIX1224 item 3 (24 Dec): no clip on the
            // tile Column — the 28dp panel arc sliced
            // the bottom line's first/last glyph. Art
            // Box clip below stays; ripple is
            // rectangular, accepted. Semantics before
            // clickable so the tile exposes OnClick.
            .semantics(mergeDescendants = true) {}
            .clickable(
                interactionSource = null,
                indication = androidx.compose.material3.ripple(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                role = Role.Button, onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(MaterialTheme.shapes.large)
                // C1: neutral placeholder, no random gradient.
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            // Wave30: Box ground content ink explicit.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides com.chameleonsi.wallet.ui.theme.OverlayColors.OnImage,
            ) {
            if (!imageLoaded || loadFailed) {
                Box(
                    modifier = Modifier.fillMaxSize().padding(Spacing.md),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        (listing.collectionName ?: listing.name)
                            .trim().take(1).uppercase().ifBlank { "?" },
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            if (listing.imageUrl != null && !loadFailed) {
                RemoteArtwork(
                    imageUrl = listing.imageUrl, maxSizePx = 512,
                    contentScale = ContentScale.Crop,
                    onLoaded = { imageLoaded = true },
                    onFailed = { loadFailed = true },
                    modifier = Modifier.matchParentSize(),
                )
            }
            // Chain badge, lower-left — same slot as owned.
            val badgeLogo = ChainIcons.logoFor(listing.chainId)
            val badgeBrand = if (badgeLogo == null) {
                BrandIcons.markFor(listing.chainId)
            } else {
                null
            }
            if (badgeLogo != null || badgeBrand != null) {
                // 25 Dec NFT orders: even smaller (24dp) and
                // clipped circular — SOL's square black art
                // must read as a disc like ETH/TON.
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(
                        if (badgeLogo != null) {
                            chainResource(badgeLogo)
                        } else {
                            brandResource(badgeBrand!!)
                        },
                    ),
                    contentDescription = listing.chainName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(Spacing.sm)
                        .size(SizeTokens.NftChainBadge)
                        .clip(CircleShape)
                        .testTag("nft-market-badge-${listing.id}"),
                )
            } else {
                // Unknown chains have no bundled logo: the
                // chain word is the badge, same corner.
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = com.chameleonsi.wallet.ui.theme.OverlayColors
                        .ImageScrim.copy(alpha = AlphaTokens.ImageScrim),
                    // Wave29: chain word surface content ink explicit.
                    contentColor = com.chameleonsi.wallet.ui.theme.OverlayColors
                        .OnImage,
                    modifier = Modifier.align(Alignment.BottomStart)
                        .padding(Spacing.sm)
                        .testTag("nft-market-badge-${listing.id}"),
                ) {
                    Text(
                        listing.chainName,
                        // Wave17: chain badge labelLarge.
                        style = MaterialTheme.typography.labelLarge,
                        color = com.chameleonsi.wallet.ui.theme.OverlayColors
                            .OnImage,
                        modifier = Modifier.padding(
                            horizontal = Spacing.sm, vertical = Spacing.xs,
                        ),
                    )
                }
            }
            // Price pill, lower-right on the art. Wave3:
            // the price is the tile's primary figure — it
            // never ellipsises its currency (360dp/font1.3
            // rendered "12.5 E…"). Step the label down at
            // large font scales / long figures and let the
            // pill wrap to two lines before it truncates.
            if (priceOnArt) Surface(
                shape = MaterialTheme.shapes.small,
                color = com.chameleonsi.wallet.ui.theme.OverlayColors
                    .ImageScrim.copy(alpha = AlphaTokens.ImageScrim),
                // Wave29: price pill surface content ink explicit.
                contentColor = com.chameleonsi.wallet.ui.theme.OverlayColors
                    .OnImage,
                modifier = Modifier.align(Alignment.BottomEnd)
                    .padding(Spacing.sm)
                    .widthIn(max = Spacing.xxl * 3 + Spacing.md)
                    .testTag("nft-market-price-${listing.id}"),
            ) {
                Text(
                    listing.priceText,
                    style = if (
                        priceFontScale > 1.15f ||
                        listing.priceText.length > 9
                    ) {
                        MaterialTheme.typography.labelMedium
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                    // Wave19: price figure wraps whole
                    // uncapped, never clips at
                    // font2.0/long price (Clip kept:
                    // currency never ellipsises, wave3).
                    maxLines = Int.MAX_VALUE,
                    overflow = TextOverflow.Clip,
                    color = com.chameleonsi.wallet.ui.theme.OverlayColors
                        .OnImage,
                    modifier = Modifier.padding(
                        horizontal = Spacing.sm, vertical = Spacing.xs,
                    ),
                )
            }
            }
        }
        // REDO C6 fitted; tile identity steps down at
        // large font. 26 Dec recording verdict: huge gap
        // name and marketplace name (3-line reserve under a
        // 1-line name). Match News: headline at its real
        // line count (max 3, never cut), source/marketplace
        // tight under it with Spacing.xs. Name tops stay
        // same level across the row (same art height).
            Text(
            com.chameleonsi.wallet.ui.NftTileText.fitted(listing.name),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth()
                .padding(top = Spacing.sm, start = Spacing.sm, end = Spacing.sm),
        )
        Spacer(Modifier.height(Spacing.xs))
        // Marketplace only: the chain is already the badge
        // on the art (and a chip on detail) — repeating it
        // here truncated both words at large font scales.
        Text(
            listing.marketplace.displayName,
            // Wave13: marketplace identity two lines full
            // ink — 1-line grey ellipsis hid the seller
            // venue at large font (tile title grammar).
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // sm, aligned with the title inset above.
            modifier = Modifier.padding(horizontal = Spacing.sm)
                .testTag("nft-market-line-${listing.id}"),
        )
        if (!priceOnArt) {
            Text(
                listing.priceText,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                // Wave20: tile price money uncapped.
                maxLines = Int.MAX_VALUE,
                // sm, aligned with the title inset above.
                modifier = Modifier.padding(horizontal = Spacing.sm)
                    .testTag(
                        "nft-market-price-${listing.id}",
                    ),
            )
        }
    }
}

/** Main details for one listing + the redirect button. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun MarketListingDetail(
    listing: MarketListing,
    onBack: () -> Unit,
    onOpen: (title: String, url: String, connect: Boolean) -> Unit,
) {
    var loadFailed by remember(listing.id, listing.imageUrl) {
        mutableStateOf(false)
    }
    var imageLoaded by remember(listing.id, listing.imageUrl) {
        mutableStateOf(false)
    }
    // REMAINS053: refused buy link says so, never a dead tap.
    var buyRefused by remember(listing.id) { mutableStateOf(false) }
    val buyConnect = com.chameleonsi.wallet.nft.NftMarketplacePolicy
        .buyKind(listing) ==
        com.chameleonsi.wallet.nft.NftMarketplacePolicy.BuyKind.BUY_CONNECT
    Box(modifier = Modifier.fillMaxSize()) {
    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.lg)
            .verticalScroll(rememberScrollState())
            .testTag("nft-market-detail"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        HouseTopBar(title = listing.name, onBack = onBack)
        Box(
            modifier = Modifier.fillMaxWidth()
                .aspectRatio(if (listing.imageUrl == null) 16f / 10f else 1f)
                .clip(MaterialTheme.shapes.large)
                // C1: neutral placeholder, no random gradient.
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            // Wave30: Box ground content ink explicit.
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides com.chameleonsi.wallet.ui.theme.OverlayColors.OnImage,
            ) {
            if (!imageLoaded || loadFailed) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(Spacing.md),
                ) {
                    Text(
                        (listing.collectionName ?: listing.name)
                            .trim().take(1).uppercase().ifBlank { "?" },
                        style = MaterialTheme.typography.headlineLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // Wave3: initial only — the collection
                    // chip below names it once (was art text
                    // + chip + provenance duplication).
                }
            }
            if (listing.imageUrl != null && !loadFailed) {
                RemoteArtwork(
                    imageUrl = listing.imageUrl, maxSizePx = 2048,
                    contentScale = ContentScale.Fit,
                    onLoaded = { imageLoaded = true },
                    onFailed = { loadFailed = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            }
        }
        // Price figure-first, then where it is listed.
        Text(
            listing.priceText,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            // Wave20: detail price money uncapped.
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.testTag("nft-market-detail-price"),
        )
        HouseChipRow {
            HouseStatusPill(
                text = listing.marketplace.displayName,
                tone = ChipTone.NEUTRAL, wrapLabel = true,
            )
            HouseStatusPill(
                text = listing.chainName,
                tone = ChipTone.NEUTRAL, wrapLabel = true,
            )
            listing.collectionName?.takeIf {
                it.isNotBlank() && !listing.name.contains(it)
            }?.let {
                HouseStatusPill(
                    text = it, tone = ChipTone.NEUTRAL, wrapLabel = true,
                )
            }
        }
        // 25 Dec NFT orders: ONE marketplace button only —
        // the venue the NFT is listed on (pinned below).
        // No alternate-venue button (was Buy on Rarible on
        // an OpenSea listing).
        HouseSectionLabel(
            stringResource(R.string.collectibles_provenance),
        )
        HouseGroupCard {
            // Wave3 finer-details: price + marketplace are
            // the hero + chips above; provenance carries
            // only what is not already on the surface.
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Text(
                    stringResource(R.string.collectibles_contract),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // 25 Dec NFT orders: provenance addresses in
                // one piece — no grouped chunk spaces.
                AddressBlock(
                    address = listing.contract,
                    testTag = "nft-market-contract",
                    grouped = false,
                )
                if (listing.tokenId != listing.contract) {
                    HouseInfoRow(
                        stringResource(R.string.collectibles_token_id),
                        listing.tokenId, valueMono = true, reflow = true,
                    )
                }
                listing.seller?.let { seller ->
                    Text(
                        stringResource(R.string.collectibles_seller),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    AddressBlock(
                        address = seller,
                        testTag = "nft-market-seller",
                        grouped = false,
                    )
                }
            }
        }
        listing.description?.takeIf { it.isNotBlank() }?.let {
            // Wave23: description explicit full ink.
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        if (listing.attributes.isNotEmpty()) {
            HouseSectionLabel(
                stringResource(R.string.collectibles_attributes),
            )
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                listing.attributes.forEach { attr ->
                    HouseStatusPill(
                        text = "${attr.traitType}: ${attr.value}",
                        tone = ChipTone.NEUTRAL,
                        wrapLabel = true,
                    )
                }
            }
        }
        // Clearance for the pinned buy bar below.
        Spacer(Modifier.height(Spacing.xxl * 4))
    }
    // Primary action pinned in thumb reach: art + price +
    // chips can push it below the fold on small/font-scaled
    // phones, and buying is this screen's one job.
    Surface(
        color = MaterialTheme.colorScheme.background,
        // Wave29: buy bar surface content ink explicit.
        contentColor = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.align(Alignment.BottomCenter)
            .fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            HousePrimaryButton(
                label = if (buyConnect) {
                    stringResource(
                        R.string.collectibles_buy_on,
                        listing.marketplace.displayName,
                    )
                } else {
                    stringResource(
                        R.string.collectibles_view_on_market,
                        listing.marketplace.displayName,
                    )
                },
                testTag = "nft-market-buy",
                onClick = {
                    if (com.chameleonsi.wallet.nft.NftMarketplacePolicy
                            .allowedBuyUrl(listing.buyUrl)
                    ) {
                        buyRefused = false
                        onOpen(
                            listing.marketplace.displayName,
                            listing.buyUrl,
                            buyConnect,
                        )
                    } else {
                        buyRefused = true
                    }
                },
            )
            if (buyRefused) {
                Text(
                    stringResource(
                        R.string.collectibles_market_link_unavailable,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("nft-market-buy-refused"),
                )
            }
            // 25 Dec NFT orders: no note under Buy — the
            // button verb (Buy/View on X) says it alone.
        }
    }
    }
}
