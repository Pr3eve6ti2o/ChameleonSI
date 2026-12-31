package com.chameleonsi.wallet.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import com.chameleonsi.wallet.ui.listEntrance
import com.chameleonsi.wallet.ui.houseSheetPadding
import com.chameleonsi.wallet.ui.dialogMotion
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chameleonsi.wallet.history.ActivityFeed
import com.chameleonsi.wallet.history.CsvExportShare
import com.chameleonsi.wallet.history.HistoryCsvContext
import com.chameleonsi.wallet.history.HistoryItem
import com.chameleonsi.wallet.ui.AssetRow
import com.chameleonsi.wallet.ui.Haptics
import com.chameleonsi.wallet.ui.HouseSheet
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.rememberHapticPerformer
import com.chameleonsi.wallet.ui.LocalAnimatorScale
import com.chameleonsi.wallet.ui.Motion
import com.chameleonsi.wallet.ui.NumberTweenPolicy
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.formatTokenAmount
import com.chameleonsi.wallet.ui.rememberAnimatedValue
import java.math.BigInteger
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.chameleonsi.wallet.ui.theme.Spacing
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.asFigures
import com.chameleonsi.wallet.ui.theme.asMono
import com.chameleonsi.wallet.ui.theme.segmentInactiveColor

/** Which list the portfolio shows below the hero (U10). */
enum class PortfolioSegment { ASSETS, COLLECTIBLES }

/**
 * The hide-store key for a row: its AssetFamily key when it
 * is a family member (one key on Home, detail and manage),
 * else its own member id. Old unified:/member keys migrate
 * in the ViewModel on load (AssetFamily.migrateHideKey).
 */
fun homeRowId(asset: AssetRow): String =
    com.chameleonsi.wallet.ui.AssetFamily.hideKeyFor(asset)

fun homeRowId(entry: WalletViewModel.NonEvmUi): String =
    com.chameleonsi.wallet.ui.AssetFamily.hideKeyFor(entry)

/** One home list row, either track (G3's unified sort/search/hide pipeline). */
private sealed interface HomeRow {
    data class Evm(val asset: AssetRow) : HomeRow
    data class NonEvm(val entry: WalletViewModel.NonEvmUi) : HomeRow
    // RECHECK2: one coin for multichain coins (ETH/SOL/AAVE…).
    data class Unified(
        val group: com.chameleonsi.wallet.ui.AssetFamily.Unified,
    ) : HomeRow
}

/** D6 perf: the remembered home row pipeline output. */
private data class HomePipeline(
    val visibleData: List<com.chameleonsi.wallet.ui.HomeRowData>,
    val mainRows: List<HomeRow>,
    val mainCount: Int,
)

private fun HomeRow.data(
    context: android.content.Context,
): com.chameleonsi.wallet.ui.HomeRowData = when (this) {
    is HomeRow.Evm -> com.chameleonsi.wallet.ui.HomeRowData(
        homeRowId(asset),
        asset.name.ifBlank { asset.symbol },
        asset.symbol,
        asset.chain.name,
        // B3: known-zero is $0 even unpriced, so it collapses.
        com.chameleonsi.wallet.ui.HomeListPolicy.homeRowFiat(
            asset.usdValue, asset.rawBalance.signum() == 0,
        ),
        asset.changeH24,
    )
    is HomeRow.Unified -> com.chameleonsi.wallet.ui.HomeRowData(
        group.hideKey,
        group.name,
        group.symbol,
        context.resources.getQuantityString(
            R.plurals.portfolio_chains_count, group.chainCount, group.chainCount,
        ),
        group.totalUsd,
        group.primary.evm?.changeH24 ?: group.primary.nonEvm?.changeH24,
    )
    is HomeRow.NonEvm -> com.chameleonsi.wallet.ui.HomeRowData(
        homeRowId(entry),
        entry.name,
        entry.symbol,
        entry.name,
        com.chameleonsi.wallet.ui.HomeListPolicy.homeRowFiat(
            entry.usdValue, entry.balanceKnown && entry.balanceRaw.signum() == 0,
        ),
        entry.changeH24,
    )
}

@OptIn(
    androidx.compose.foundation.ExperimentalFoundationApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)
@Composable
fun PortfolioScreen(
    vm: WalletViewModel,
    onAssetClick: (AssetRow) -> Unit,
    onSend: () -> Unit,
    onSwap: () -> Unit,
    onReceive: () -> Unit,
    onScan: () -> Unit,
    onAddToken: () -> Unit,
    onAccounts: () -> Unit,
    onActivity: () -> Unit,
    // G2: the strip's approvals cell routes to the B23 manager.
    onApprovals: () -> Unit = {},
    // G29: the scoped DeFi positions screen (Aave v3 / Lido /
    // Uniswap v3 on Ethereum, read live from the contracts).
    onPositions: () -> Unit = {},
    // S5-1: the DApps section (the G21 Discover directory) —
    // a first-class footer entry like Positions, not only a
    // Settings detour. Defaulted so fixture call sites compile.
    onDapps: () -> Unit = {},
    // Q1 (ChameleonSI, 7 Dec 2026): the postponed-backup
    // reminder's action — routes to Settings → Security,
    // where the completion flow lives. Defaulted so fixture
    // call sites compile.
    onBackupNow: () -> Unit = {},
    // G27: opens global search (the browse landing + typed
    // sections). The G3 in-list filter behind the header toggle
    // stays — it filters this loaded list; the bar below is the
    // global surface, and its placeholder says so.
    onSearch: () -> Unit = {},
    // G27: a global-search collectible result can ask the
    // currentSegment to open on that item's detail — the same detail
    // state a gallery tap sets.
    nftDeepLink: Pair<com.chameleonsi.wallet.chains.Chain, com.chameleonsi.wallet.nft.NftItem>? = null,
    onNftDeepLinkConsumed: () -> Unit = {},
    // POLISH-1 / P-C1 (ChameleonSI, 8 Dec 2026): the global
    // search surface as an overlay slot. AppRoot supplies the
    // same GlobalSearchScreen wiring the full-screen search
    // destination uses, parameterised by a close callback;
    // this screen renders it in a popup above the list when
    // the header's search icon is tapped, and scrolling the
    // list dismisses it (HomeSearchOverlayPolicy). Null (the
    // capture fixtures) — no icon, no overlay.
    searchOverlay: (@Composable (close: () -> Unit) -> Unit)? = null,
    // Makeover V: More replaces the reference reference action; the
    // currentSegment is hoisted so More NFTs and Home tabs agree.
    onMore: () -> Unit = {},
    segment: PortfolioSegment = PortfolioSegment.ASSETS,
    onSegmentChange: (PortfolioSegment) -> Unit = {},
    // Batch 2: unified-detail actions act on the exact
    // chain member (highest held by default), never a family.
    onSendAsset: (AssetRow) -> Unit = {},
    onReceiveAsset: (AssetRow) -> Unit = {},
    onSwapAsset: (AssetRow) -> Unit = {},
    // Marketplace buy-browser occupancy (bottom-nav hiding),
    // same contract as DiscoverScreen.
    onWebViewOpenChange: (Boolean) -> Unit = {},
) {
    val assets by vm.assets.collectAsState()
    val nonEvm by vm.nonEvm.collectAsState()
    // C2: Mini features gating (NFTs tab/segment/detail/market,
    // Positions footer). Off is absent, never a dead button.
    val miniFeatures by vm.miniFeatures.collectAsState()
    val nftsOn = com.chameleonsi.wallet.ui.MiniFeaturesPolicy.showNfts(miniFeatures)
    val positionsOn =
        com.chameleonsi.wallet.ui.MiniFeaturesPolicy.showPositions(miniFeatures)
    // SA-01 batch 7: captured for the non-composable
    // lambdas (remember pipeline, semantics, snackbar)
    // that resolve Portfolio copy.
    val portfolioContext = androidx.compose.ui.platform.LocalContext.current
    // POLISH-1 / P-C1: the home list's scroll state — hoisted
    // so the search overlay can watch it — and the overlay's
    // open state. While the overlay is up, ANY scroll of the
    // list beneath it dismisses it: the effect captures the
    // position at open and applies HomeSearchOverlayPolicy
    // to every snapshot (a position change dismisses; a new
    // scroll gesture dismisses even at the top edge, where a
    // pull cannot move the offset).
    val homeListState = androidx.compose.foundation.lazy.rememberLazyListState()
    var homeSearchOpen by remember { mutableStateOf(false) }
    LaunchedEffect(homeSearchOpen) {
        if (!homeSearchOpen) return@LaunchedEffect
        // DEEP POLISH: the grace window's clock starts at the
        // open instant (monotonic — TimeSource.Monotonic is
        // the compose runtime's own clock source). Inside
        // HomeSearchOverlayPolicy.GRACE_MS a position change
        // alone (price-stream drift) cannot dismiss; a real
        // scroll gesture still can, immediately.
        val openedAt = kotlin.time.TimeSource.Monotonic.markNow()
        val openIndex = homeListState.firstVisibleItemIndex
        val openOffset = homeListState.firstVisibleItemScrollOffset
        var wasScrolling = homeListState.isScrollInProgress
        snapshotFlow {
            Triple(
                homeListState.firstVisibleItemIndex,
                homeListState.firstVisibleItemScrollOffset,
                homeListState.isScrollInProgress,
            )
        }.collect { (index, offset, scrolling) ->
            val started = scrolling && !wasScrolling
            wasScrolling = scrolling
            if (com.chameleonsi.wallet.ui.HomeSearchOverlayPolicy.shouldDismiss(
                    openIndex, openOffset, index, offset, started,
                    elapsedSinceOpenMs = openedAt.elapsedNow().inWholeMilliseconds,
                )
            ) {
                homeSearchOpen = false
            }
        }
    }
    if (homeSearchOpen) {
        // System back closes the overlay before it can leave
        // the tab (the full-screen destination's BackHandler
        // precedent is AppRoot's; the detail above uses the
        // same pattern).
        androidx.activity.compose.BackHandler { homeSearchOpen = false }
    }
    // S1/S2 hoisted above the detail takeovers (RECHECK2
    // unified detail reads them too).
    val hideBalances by vm.hideBalances.collectAsState()
    val fiatDisplay by vm.fiatDisplay.collectAsState()
    // Batch 2: refresh outcome hoisted — absent family
    // members are known-zero only after a checked refresh.
    val lastRefreshAt by vm.lastRefreshAt.collectAsState()
    val lastRefreshFailed by vm.lastRefreshFailed.collectAsState()
    val absentCheckedZero = lastRefreshAt != null && !lastRefreshFailed
    var nonEvmDetail by remember { mutableStateOf<WalletViewModel.NonEvmUi?>(null) }
    // BH-001: Send/Receive/Swap intent for the non-EVM page —
    // never erased into the market/detail page.
    var nonEvmMode by remember { mutableStateOf(NonEvmInitialMode.DETAIL) }
    // Batch 2: the detail holds only the familyId and
    // recomputes from live rows — no stale snapshot figures
    // or member row handed to Send after a refresh lands.
    var unifiedDetail by remember { mutableStateOf<String?>(null) }
    // BUG-019: consume a search deep link into NonEVM detail.
    LaunchedEffect(nonEvm) {
        vm.pendingNonEvmKind?.let { kind ->
            // BUG-023: SPL entries share kind; mint decides.
            nonEvm.firstOrNull {
                it.kind == kind && it.mint == vm.pendingNonEvmMint
            }?.let { entry ->
                nonEvmDetail = entry
                vm.pendingNonEvmKind = null
                vm.pendingNonEvmMint = null
            }
        }
    }
    // G8: system back leaves an in-screen detail before it
    // leaves the portfolio itself.
    androidx.activity.compose.BackHandler(enabled = nonEvmDetail != null) {
        nonEvmDetail = null
    }
    // Unified family detail — every chain holding, highest
    // first; tapping a chain opens that chain's own page,
    // and the action row acts on the highest held member.
    // Send/Receive/Swap only ever see an exact member.
    androidx.activity.compose.BackHandler(enabled = unifiedDetail != null) {
        unifiedDetail = null
    }
    unifiedDetail?.let { familyId ->
        val group = com.chameleonsi.wallet.ui.AssetFamily.group(
            familyId, assets, nonEvm, absentCheckedZero,
        )
        if (group == null) {
            // Account switch / rows gone: close, never render
            // the previous account's family.
            LaunchedEffect(familyId) { unifiedDetail = null }
            return
        }
        UnifiedTokenScreen(
            vm = vm,
            group = group,
            hideBalances = hideBalances,
            fiatDisplay = fiatDisplay,
            onBack = { unifiedDetail = null },
            onMember = { member ->
                unifiedDetail = null
                val evmRow = member.evm
                    ?: com.chameleonsi.wallet.ui.AssetFamily.defFor(member)
                        ?.let { com.chameleonsi.wallet.ui.AssetFamily.zeroRow(it) }
                evmRow?.let { onAssetClick(it) }
                member.nonEvm?.let {
                    nonEvmMode = NonEvmInitialMode.DETAIL
                    nonEvmDetail = it
                }
            },
            onSendMember = { member ->
                unifiedDetail = null
                // Fix1224 P3 (R6): an absent canonical action
                // member (mainnet zero, dust elsewhere) must
                // synthesise its zero row — never a dead tap.
                val evmRow = member.evm
                    ?: com.chameleonsi.wallet.ui.AssetFamily.defFor(member)
                        ?.let { com.chameleonsi.wallet.ui.AssetFamily.zeroRow(it) }
                evmRow?.let { onSendAsset(it) }
                member.nonEvm?.let {
                    nonEvmMode = NonEvmInitialMode.SEND
                    nonEvmDetail = it
                }
            },
            onReceiveMember = { member ->
                unifiedDetail = null
                val evmRow = member.evm
                    ?: com.chameleonsi.wallet.ui.AssetFamily.defFor(member)
                        ?.let { com.chameleonsi.wallet.ui.AssetFamily.zeroRow(it) }
                evmRow?.let { onReceiveAsset(it) }
                member.nonEvm?.let {
                    nonEvmMode = NonEvmInitialMode.RECEIVE
                    nonEvmDetail = it
                }
            },
            onSwapMember = { member ->
                unifiedDetail = null
                val evmRow = member.evm
                    ?: com.chameleonsi.wallet.ui.AssetFamily.defFor(member)
                        ?.let { com.chameleonsi.wallet.ui.AssetFamily.zeroRow(it) }
                evmRow?.let { onSwapAsset(it) }
                member.nonEvm?.let {
                    nonEvmMode = NonEvmInitialMode.SWAP
                    nonEvmDetail = it
                }
            },
        )
        return
    }
    nonEvmDetail?.let { entry ->
        NonEvmScreen(
            vm = vm,
            item = entry,
            initialMode = nonEvmMode,
            onBack = {
                nonEvmDetail = null
                nonEvmMode = NonEvmInitialMode.DETAIL
            },
        )
        return
    }
    // U10: currentSegment + collectibles state. The NFT filter/search are
    // hoisted here (not inside the currentSegment) so they survive the
    // round trip into an item's detail, which replaces this whole
    // content the way the non-EVM detail does.
    var currentSegment by remember { mutableStateOf(segment) }
    LaunchedEffect(segment, nftsOn) {
        currentSegment =
            if (!nftsOn && segment == PortfolioSegment.COLLECTIBLES) {
                PortfolioSegment.ASSETS
            } else {
                segment
            }
    }
    fun setSegment(value: PortfolioSegment) {
        currentSegment = value
        onSegmentChange(value)
    }
    var nftDetail by remember {
        mutableStateOf<Pair<com.chameleonsi.wallet.chains.Chain, com.chameleonsi.wallet.nft.NftItem>?>(null)
    }
    // G27: consume a collectible deep link into the same
    // currentSegment + detail state a gallery tap produces.
    // C2: with NFTs off the link is consumed and dropped —
    // no deep state can reopen the gallery.
    LaunchedEffect(nftDeepLink, nftsOn) {
        nftDeepLink?.let { target ->
            if (nftsOn) {
                setSegment(PortfolioSegment.COLLECTIBLES)
                nftDetail = target
            }
            onNftDeepLinkConsumed()
        }
    }
    // C2: toggling NFTs off closes segment + detail deep state.
    LaunchedEffect(nftsOn) {
        if (!nftsOn) {
            if (currentSegment == PortfolioSegment.COLLECTIBLES) {
                setSegment(PortfolioSegment.ASSETS)
            }
            nftDetail = null
        }
    }
    var nftQuery by remember { mutableStateOf("") }
    // G8: as above, for the collectible detail.
    // REDO MF2-05: Back from Home NFTs segment returns to Tokens, never exits.
    androidx.activity.compose.BackHandler(
        enabled = nftDetail == null &&
            currentSegment == PortfolioSegment.COLLECTIBLES,
    ) { setSegment(PortfolioSegment.ASSETS) }
    androidx.activity.compose.BackHandler(enabled = nftDetail != null) {
        vm.resetNftTransfer()
        nftDetail = null
    }
    if (nftsOn) nftDetail?.let { (chain, item) ->
        NftDetailScreen(vm, chain, item) { nftDetail = null }
        return
    }
    // Connect3h marketplace: listing detail + buy browser are
    // full-screen here, exactly like owned NFT detail — never
    // squeezed under the hero/segment chrome. Closing the
    // browser refreshes owned collectibles so a bought NFT
    // displays in the gallery on return.
    var marketSelected by remember {
        mutableStateOf<com.chameleonsi.wallet.nft.MarketListing?>(null)
    }
    var marketBrowsing by remember { mutableStateOf<MarketBrowse?>(null) }
    // C2: toggling NFTs off also closes market deep state.
    LaunchedEffect(nftsOn) {
        if (!nftsOn) {
            marketSelected = null
            marketBrowsing = null
        }
    }
    if (nftsOn && MarketOverlay(
            selected = marketSelected,
            browsing = marketBrowsing,
            onBackFromDetail = { marketSelected = null },
            onOpenBrowse = { marketBrowsing = it },
            onCloseBrowse = {
                marketBrowsing = null
                marketSelected = null
                // A just-bought listing must not reappear from
                // the 5-minute cache while indexing catches up.
                MarketListingsCache.clear()
                vm.refreshNfts()
            },
            onWebViewOpenChange = onWebViewOpenChange,
        )
    ) {
        return
    }
    val total by vm.totalUsd.collectAsState()
    val address by vm.address.collectAsState()
    val refreshing by vm.refreshing.collectAsState()
    // V4: pull-to-refresh partner state — set when a pull
    // triggers the refresh, cleared the moment the refresh
    // ends (see PullToRefreshPolicy.heroSpinnerVisible).
    var pullRefreshing by remember { mutableStateOf(false) }
    LaunchedEffect(refreshing) {
        if (!refreshing) pullRefreshing = false
    }
    val accounts by vm.accounts.collectAsState()
    val accountIndex by vm.accountIndex.collectAsState()
    // G31: the watch selection — the chip names the watch
    // account (with its badge) whenever one is active, so the
    // home screen can never present a watched address as if
    // it were one of your own accounts.
    val watching by vm.watchAccount.collectAsState()
    // S1/S2 hide-balances + fiat display: hoisted above.
    // U8: portfolio P&L line state (snapshots policy decision).
    val portfolioPnl by vm.portfolioPnl.collectAsState()
    // G1/G2: hero freshness + the status strip's sources.
    // Price resilience: prices failed, last-known figures shown.
    val pricesStale by vm.pricesStale.collectAsState()
    val pricesStaleNeutral by vm.pricesStaleNeutral.collectAsState()
    // B0-CRASH-HARDENING: local-database failure state.
    val databaseError by vm.databaseError.collectAsState()
    val pendingCount by vm.pendingCount.collectAsState()
    // PR-1 (plan 1.15): the vault's origin record — the
    // empty state's restore explainer consults it through
    // RestoreEmptyPolicy.
    val walletOrigin by vm.walletOrigin.collectAsState()
    // Q1 (ChameleonSI, 7 Dec 2026): the vault's backup record
    // and the reminder ladder's bookkeeping. The dismissal
    // count is composition state seeded from prefs (the
    // policy's own store) so a dismissal recomposes at
    // once; "this appearance" is this screen composition's
    // lifetime — plain remember, so leaving Home and
    // returning is a new appearance and a dismissed gentle
    // banner returns, exactly as the policy promises.
    val backupState by vm.backupState.collectAsState()
    val reminderPrefs = remember { vm.services().prefs }
    var reminderDismissals by remember {
        mutableStateOf(com.chameleonsi.wallet.ui.BackupReminderPolicy.dismissalCount(reminderPrefs))
    }
    var reminderDismissed by remember { mutableStateOf(false) }
    val feeSample by vm.homeFeeSample.collectAsState()
    val homeApprovals by vm.homeApprovals.collectAsState()
    // PR-5 (plan 2.1/5.3): the strip's own-life sources — the
    // activity feed, the positions state and the Solana stake
    // accounts, all exactly as loaded by their own screens.
    // Home starts no new loads for these cells: a cell exists
    // only when its data already does (the strip's conditional
    // discipline, extended — never a figure the app has not
    // read).
    val activityChains by vm.activityChains.collectAsState()
    val positionsUi by vm.positions.collectAsState()
    val stakeAccounts by vm.stakeAccounts.collectAsState()
    // G3: hidden rows + list-finish state.
    val hiddenRows by vm.hiddenHomeRows.collectAsState()
    var sortMode by remember { mutableStateOf(com.chameleonsi.wallet.ui.HomeSort.VALUE) }
    var showDataDetails by remember { mutableStateOf(false) }
    // VU3: the allocation sheet, opened from the hero total.
    var showAllocation by remember { mutableStateOf(false) }
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    // G2: entering home (or switching account) refreshes the
    // strip's sources; the ViewModel throttles the expensive one.
    LaunchedEffect(address) {
        vm.refreshHomeStatus()
        // FIX-ALL BH-707/805: returning to Home with an old
        // stamp refreshes instead of freezing the total for
        // 21 minutes with no stale indicator.
        if (com.chameleonsi.wallet.ui.HomeTotalPolicy.refreshDue(
                lastRefreshAt, System.currentTimeMillis(),
            )
        ) {
            vm.refreshAll()
        }
    }
    val currentAccount = accounts.firstOrNull { it.index == accountIndex }
    val haptics = rememberHapticPerformer()

    // V2: the hero total tweens between refreshes instead of
    // snapping. The tween target is the combined value the hero
    // has always shown (EVM total + BTC/SOL values, its own
    // formula), formatted per frame by the same S2 formatter.
    // The subject is the account address: switching accounts
    // snaps — a different wallet's money is not a change in
    // this one's total.
    val combinedTotal = total?.let { base ->
        nonEvm.fold(base) { acc, e -> acc + (e.usdValue ?: java.math.BigDecimal.ZERO) }
    }
    // FIX-ALL BH-307/610/009: ONE completeness decision.
    // Unknown/unlanded legs count as missing; incomplete
    // always carries ≥ + "Priced subtotal"; a settled
    // complete total is held while legs reload instead of
    // collapsing through partial sums.
    val completeness = com.chameleonsi.wallet.ui.HomeTotalPolicy.completeness(
        watching = watching != null,
        nonEvm = nonEvm,
        evmUnpricedNonzero = assets.count {
            it.rawBalance.signum() > 0 && it.usdValue == null
        },
    )
    // FIX1224 R8: hold the last SETTLED figure from the
    // persisted store (seeded in the ViewModel before the
    // first publish, recorded only on the settle edge) —
    // composition memory was null every process and cold
    // unlock staircased $0.01 -> settled plain. Owner-
    // checked on read: another account's seed never shows.
    val settledOwned by vm.settledTotal.collectAsState()
    val settledAddress = address
    val settled = settledOwned?.takeIf { owned ->
        settledAddress != null && owned.ownerKey ==
            com.chameleonsi.wallet.ui.SettledTotalStore.accountKey(
                if (watching != null) {
                    com.chameleonsi.wallet.ui.SettledTotalStore
                        .WATCH_ACCOUNT_INDEX
                } else {
                    accountIndex
                },
                settledAddress,
            )
    }?.total
    val displayedTotal = com.chameleonsi.wallet.ui.HomeTotalPolicy.displayTotal(
        combinedTotal, completeness.incomplete, settled?.usd,
    )
    val heldTotal = com.chameleonsi.wallet.ui.HomeTotalPolicy.isHeld(
        combinedTotal, displayedTotal, completeness.incomplete,
    )
    val animatedTotal = rememberAnimatedValue(
        displayedTotal,
        subjectKey = address,
        masked = hideBalances,
    ) ?: displayedTotal
    // G1: hero honesty (HeroPolicy) — the caption names what the
    // total actually is, and a nonzero-but-unpriced portfolio
    // renders Unavailable rather than a fabricated $0. S1: the
    // mask still wins over every state, even before any balance
    // has loaded — "—" would itself reveal that the wallet is
    // empty.
    val anyNonzero = assets.any { it.rawBalance.signum() > 0 } ||
        nonEvm.any { it.balanceRaw.signum() > 0 }
    val anyPriced = assets.any { it.rawBalance.signum() > 0 && it.usdValue != null } ||
        nonEvm.any { it.balanceRaw.signum() > 0 && it.usdValue != null }
    val unpricedCount = completeness.missingCount
    val totalText = when (
        com.chameleonsi.wallet.ui.HeroPolicy.totalState(displayedTotal, anyNonzero, anyPriced, hideBalances)
    ) {
        com.chameleonsi.wallet.ui.HeroPolicy.TotalState.MASKED ->
            com.chameleonsi.wallet.ui.BalancePrivacy.MASK
        com.chameleonsi.wallet.ui.HeroPolicy.TotalState.UNAVAILABLE ->
            stringResource(R.string.portfolio_unavailable)
        com.chameleonsi.wallet.ui.HeroPolicy.TotalState.LOADING -> "—"
        com.chameleonsi.wallet.ui.HeroPolicy.TotalState.VALUE ->
            animatedTotal?.let {
                // Spec 23 Dec: no ≥ on the price number; the
                // "Priced subtotal" caption + Data details
                // carry incompleteness one tap away.
                // QA-013: the hero total groups its thousands
                // (formatGrouped) — it was the one ungrouped
                // figure on the home, in own and watch alike.
                com.chameleonsi.wallet.ui.FiatMoney.formatGrouped(it, fiatDisplay.currency, fiatDisplay.rate)
            } ?: "—"
    }
    // PR-5: the strip's own-life inputs. The latest activity
    // is the feed's own selection over what has loaded. The
    // staked figure sums the completed reads only: the Lido
    // leg of THIS account's positions snapshot (owner-keyed —
    // a previous account's snapshot never contributes) and
    // the delegated stake of the stake accounts whose
    // withdrawer is THIS account's SOL address (the stake
    // list carries no owner tag of its own, so the accounts
    // are matched to the address they were read for — a
    // previous account's accounts never contribute either),
    // priced at the SOL entry's own price, the one the hero
    // uses. While watching, the non-EVM entries are empty, so
    // the SOL leg contributes nothing.
    val latestActivity = com.chameleonsi.wallet.ui.HomeStripPolicy.latestActivityOf(activityChains)
    val solEntry = nonEvm.firstOrNull { it.kind == "SOL" }
    val positionsSnapshot = address?.let { addr ->
        positionsUi?.takeIf { it.owner.equals(addr, ignoreCase = true) }?.snapshot
    }
    val lidoPosition = (positionsSnapshot?.lido as? com.chameleonsi.wallet.positions.ProtocolOutcome.Ok)?.value
    val stakedUsd = com.chameleonsi.wallet.ui.HomeStripPolicy.stakedFigureUsd(
        lidoUsd = lidoPosition?.valueUsd,
        lidoFailed = positionsSnapshot?.lido is com.chameleonsi.wallet.positions.ProtocolOutcome.Failed ||
            lidoPosition?.unpriced == true,
        solLamports = solEntry?.let { entry ->
            stakeAccounts
                .filter { it.info.withdrawer == entry.address }
                .sumOf { it.info.delegatedStake }
        } ?: 0L,
        solPriceUsd = solEntry?.usdPrice,
    )
    // G2: the strip model — cell conditionality and wording are
    // HomeStripPolicy's; the fee band is re-decided at render so
    // a sample ages into Unavailable on its own.
    val stripModel = com.chameleonsi.wallet.ui.HomeStripPolicy.model(
        pendingCount = pendingCount,
        feeBand = feeSample?.let {
            com.chameleonsi.wallet.ui.FeeBandPolicy.band(
                it.totals, it.sampledAtMillis, System.currentTimeMillis(),
            )
        } ?: com.chameleonsi.wallet.ui.FeeBand.UNAVAILABLE,
        feeChainName = feeSample?.chainName ?: com.chameleonsi.wallet.chains.Chain.ETHEREUM.name,
        approvals = homeApprovals,
        nowMillis = System.currentTimeMillis(),
        latestActivity = latestActivity,
        stakedFiatText = stakedUsd?.let {
            com.chameleonsi.wallet.ui.FiatMoney.formatAmount(it, fiatDisplay.currency, fiatDisplay.rate)
        },
        hideBalances = hideBalances,
        // QA2-005: any feed section still in its first load
        // reserves the Activity cell (see HomeStripPolicy).
        activityLoading = activityChains.any {
            it.status == com.chameleonsi.wallet.history.ChainLoadStatus.LOADING
        },
    )
    // VR-2: the hero's chain allocation (ChainAllocationPolicy)
    // — grouped from the snapshot this screen already holds:
    // the EVM assets by their chain, the non-EVM entries by
    // their AssetKeys sentinel (BTC -1, SOL/SPL -2). While
    // balances are hidden the policy returns an empty result,
    // so the strip, the breakdown rows and the chip's earned
    // ring all fall silent together.
    val chainAllocation = com.chameleonsi.wallet.ui.ChainAllocationPolicy.compute(
        holdings = assets.map {
            com.chameleonsi.wallet.ui.ChainAllocationPolicy.Holding(
                chainId = it.chain.chainId,
                name = it.chain.name,
                valueUsd = it.usdValue,
            )
        } + nonEvm.map { entry ->
            com.chameleonsi.wallet.ui.ChainAllocationPolicy.Holding(
                // R7: the five UTXO chains allocate under their
                // own sentinel ids; SPL keeps the Solana leg
                // (its network), as before.
                chainId = when (entry.kind) {
                    "BTC" -> com.chameleonsi.wallet.accounting.AssetKeys.BTC_CHAIN_ID
                    "SOL", "SPL" -> com.chameleonsi.wallet.accounting.AssetKeys.SOL_CHAIN_ID
                    // R1: the eight Cosmos chains allocate under
                    // their own sentinel ids.
                    "ATOM", "OSMO", "TIA", "INJ", "SEI", "RUNE", "CACAO", "NOBLE" ->
                        com.chameleonsi.wallet.nonevm.CosmosChains.chainIdFor(entry.kind)
                    // R2/R3: TON and Tron allocate under their
                    // own sentinel ids.
                    "TON" -> com.chameleonsi.wallet.nonevm.TonChains.chainIdFor(entry.kind)
                    "TRX" -> com.chameleonsi.wallet.nonevm.TronChains.chainIdFor(entry.kind)
                    // R4/R5: Sui (-19) and Aptos (-20) under their own sentinel ids.
                    "SUI" -> com.chameleonsi.wallet.nonevm.SuiChains.chainIdFor(entry.kind)
                    "APT" -> com.chameleonsi.wallet.nonevm.AptosChains.chainIdFor(entry.kind)
                    // R6: the six singles (-21…-26) under their own sentinel ids.
                    "XRP", "NEAR", "XLM", "ALGO", "DOT", "ADA" ->
                        com.chameleonsi.wallet.nonevm.SinglesChains.chainIdFor(entry.kind)
                    else -> com.chameleonsi.wallet.nonevm.UtxoChains.chainIdFor(entry.kind)
                },
                name = if (entry.kind == "SPL") stringResource(R.string.portfolio_solana) else entry.name,
                valueUsd = entry.usdValue,
            )
        },
        hideBalances = hideBalances,
    )
    // G3: the unified row pipeline — hidden filter, local search,
    // sort, small-balance partition (all HomeListPolicy).
    val effectiveSort = com.chameleonsi.wallet.ui.HomeListPolicy.effectiveSort(sortMode, hideBalances)
    // D6 perf: the row pipeline (map + data() + filter +
    // sort + partition + associate) ran on EVERY
    // recomposition — every price tick, hero animation
    // frame and scroll-adjacent state change rebuilt ~31
    // row objects and re-sorted them on the UI thread.
    // It is a pure function of these five inputs; remember
    // it. Behaviour identical: same inputs, same rows.
    val pipeline = remember(assets, nonEvm, hiddenRows, effectiveSort, hideBalances, absentCheckedZero, portfolioContext) {
        // RECHECK2 unified multichain coins: folded members
        // leave the list; one Unified row carries the group.
        val unifiedGroups = com.chameleonsi.wallet.ui.AssetFamily.groups(
            assets, nonEvm, absentCheckedZero,
        )
        val singles = nonEvm
            .filterNot {
                com.chameleonsi.wallet.ui.AssetFamily.isFolded(it, unifiedGroups)
            }
            .map { HomeRow.NonEvm(it) } + assets
            .filterNot {
                com.chameleonsi.wallet.ui.AssetFamily.isFolded(it, unifiedGroups)
            }
            .map { HomeRow.Evm(it) }
        val rowPairs = (singles + unifiedGroups.values.map { HomeRow.Unified(it) })
            .map { it.data(portfolioContext) to it }
        val visible = com.chameleonsi.wallet.ui.HomeListPolicy.sorted(
            rowPairs.map { it.first }.filter { data -> data.id !in hiddenRows },
            effectiveSort,
        )
        // Zero-balance collapsing REMOVED (ChameleonSI phone
        // verdict, 15 Dec 2026; dead plumbing removed
        // RECHECK2 RC-2): every coin displays normally in
        // one value-sorted list, like normal wallets.
        val main = visible
        val byId = rowPairs.associate { it.first.id to it.second }
        HomePipeline(
            visibleData = visible,
            mainRows = main.mapNotNull { byId[it.id] },
            mainCount = main.size,
        )
    }
    val visibleData = pipeline.visibleData
    val mainRows = pipeline.mainRows
    // Batch 13: rows must not reorder under the finger while
    // a refresh updates (batch-12 perf drive: a tap aimed at
    // one row landed on APT, then BTC, as legs landed and
    // the value sort re-ran). The display order freezes at
    // the order the refresh started with (first non-empty
    // order on a cold load); figures still update in place;
    // the true sorted order lands in one move at settle.
    // Keyed on address + effective sort, so an account
    // switch or an explicit re-sort recaptures immediately
    // instead of freezing the user into the old order.
    // Decisions are HomeRowStability's, JVM-pinned.
    var frozenRowOrder by remember(address, effectiveSort) {
        mutableStateOf<List<String>?>(null)
    }
    val sortedRowIds = visibleData.map { it.id }
    LaunchedEffect(refreshing, sortedRowIds, address, effectiveSort) {
        frozenRowOrder = com.chameleonsi.wallet.ui.HomeRowStability.nextFrozen(
            sortedRowIds, refreshing, frozenRowOrder,
        )
    }
    val displayedMainRows = run {
        val order = com.chameleonsi.wallet.ui.HomeRowStability.displayOrder(
            sortedRowIds, refreshing, frozenRowOrder,
        )
        if (order == sortedRowIds) {
            mainRows
        } else {
            val rowsById = mainRows.associateBy { it.data(portfolioContext).id }
            order.mapNotNull { rowsById[it] }
        }
    }
    // DU-1: the G3 in-list filter is retired — the global
    // search field above is the one search on this screen
    // (spec D1: duplicated actions). HomeListPolicy.matches
    // stays as a policy (its JVM pins stand); nothing on this
    // surface feeds it a query any more.
    // B3: zero balances collapse with dust behind one divider
    // (MoneyScreensPolicy); unknown-value rows never collapse.
    // (Pipeline above; D6.)
    // GPT-01 §2.6: same-name collisions on one network are
    // disambiguated in the row by the shortened contract.
    val nameCollisions = assets
        .groupBy { it.chain.chainId to it.name.lowercase() }
        .filterValues { it.size > 1 }
        .keys
    fun disambiguator(asset: AssetRow): String? =
        if (asset.contract != null &&
            (asset.chain.chainId to asset.name.lowercase()) in nameCollisions
        ) {
            com.chameleonsi.wallet.ui.AddressFormat.preview(asset.contract)
        } else {
            null
        }
    // ClickTour W1-08/W2: long-press hid a token instantly;
    // the only recovery was a short-lived Undo snackbar, lost
    // on Back/navigation. Long-press now asks first; the
    // confirmed hide still offers Undo (longer window).
    var pendingHideId by remember { mutableStateOf<String?>(null) }
    // C1: direct Undo bar state (PB-03).
    var lastHiddenId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(lastHiddenId) {
        if (lastHiddenId != null) {
            kotlinx.coroutines.delay(10_000)
            lastHiddenId = null
        }
    }
    fun hideRow(id: String) {
        pendingHideId = id
    }
    pendingHideId?.let { id ->
        HouseDialog(
            onDismissRequest = { pendingHideId = null },
            title = stringResource(R.string.portfolio_hide_token),
            text = {
                Text(stringResource(R.string.portfolio_hide_token_text))
            },
            confirmButton = {
                HousePrimaryButton(
                    label = stringResource(R.string.portfolio_hide_token),
                    fillWidth = false,
                    testTag = "home-hide-confirm",
                    onClick = {
                        pendingHideId = null
                        vm.hideHomeRow(id)
                        lastHiddenId = id
                    },
                )
            },
            dismissButton = {
                HouseTextButton(
                    label = stringResource(R.string.common_cancel),
                    onClick = { pendingHideId = null },
                )
            },
        )
    }

    // Step 4 round 2: landscape/short viewport hero compacts
    // (step3-land-home: hero ~70% of height, action discs
    // clipped to slivers). Portrait geometry unchanged.
    val heroCompact =
        androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 500
    // VA-21: the ContentMaxWidth cap + centring moved to
    // the root scaffold (AppRoot) for every screen; Home's
    // own screen-width margin would double-count inside
    // the capped column (content -> 0 on wide screens).
    // Page margin is the PageMargin token, as About.
    // BH-017: drags starting on the pinned header scroll
    // the list (and pull-refresh at the top) instead of
    // dying on a non-scrollable surface. Taps still pass:
    // the detector only claims past touch slop.
    var headerPullPx by remember { mutableStateOf(0f) }
    val headerDrag = Modifier.pointerInput(homeListState) {
        detectVerticalDragGestures(
                onDragEnd = {
                    if (headerPullPx > 120f &&
                        homeListState.firstVisibleItemIndex == 0 &&
                        homeListState.firstVisibleItemScrollOffset == 0
                    ) {
                        if (address != null) pullRefreshing = true
                        vm.refreshAll()
                    }
                    headerPullPx = 0f
                },
                onDragCancel = { headerPullPx = 0f },
            ) { change, dragAmount ->
                change.consume()
                headerPullPx += dragAmount
                homeListState.dispatchRawDelta(-dragAmount)
            }
    }
    // ADAPTIVE 25 Dec: tier from MEASURED usable height
    // (after scaffold status/nav insets), central policy.
    // REGULAR = proven anatomy unchanged (Nord CE3 font
    // 1.0); COMPACT/TIGHT compress chrome so token rows
    // reach the fold at 360x640 / Nord font 1.3.
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val homeTier = com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.homeTier(
        usableHeightDp = maxHeight.value.toInt(),
        fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale,
    )
    val homeChrome =
        com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.homeChrome(homeTier)
    val homeCompact =
        homeTier != com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.HomeTier.REGULAR
    val homeTight =
        homeTier == com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.HomeTier.TIGHT
    Column(
        modifier = Modifier.fillMaxSize().padding(
            start = SizeTokens.PageMargin,
            end = SizeTokens.PageMargin,
            // Anatomy package (VH-101/104): header -48dp
            // from the 0.10.41 live list start (419.4 ->
            // ~371dp, 40.6%): top pad lg -> xs (-12),
            // account->label lg -> sm (-8), change-line
            // dead air 42 -> 26 (-16), quick tile 88 -> 80
            // (-8), allocation->actions lg -> md (-4).
            top = if (heroCompact) Spacing.sm else Spacing.xs,
            bottom = when {
                heroCompact || homeTight -> Spacing.sm
                homeCompact -> Spacing.md
                else -> Spacing.lg
            },
        ),
    ) {
        // Anatomy (reference home): flat white ground, no
        // gradient hero card. Account pill top-left, eye
        // top-right, centred caption + huge figure below.
        Box(modifier = Modifier.fillMaxWidth().then(headerDrag)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .clip(MaterialTheme.shapes.large)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = stringResource(R.string.portfolio_switch_account),
                            ) { onAccounts() }
                            .semantics(mergeDescendants = true) {}
                            .testTag("account-chip"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            // DSGN-037: 48dp minimum interactive height.
                            modifier = Modifier
                                .heightIn(min = SizeTokens.TouchTarget)
                                .padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        ) {
                            Box(
                                modifier = Modifier.size(SizeTokens.IconGlyph)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.Tint))
                                    // VR-2 (spec section 3.1):
                                    // the earned ring — the disc
                                    // is ringed in the account's
                                    // dominant chain accent (the
                                    // largest holding's chain;
                                    // ChainAllocationPolicy),
                                    // falling back to brand
                                    // indigo when nothing is
                                    // priced — and while balances
                                    // are hidden, when the policy
                                    // names no dominant chain, so
                                    // the ring cannot leak which
                                    // chain leads a hidden
                                    // portfolio.
                                    .border(
                                        width = SizeTokens.RingStroke,
                                        color = chainAllocation.dominantChainId?.let {
                                            com.chameleonsi.wallet.ui.theme.ChainColors.forChain(it)
                                        } ?: com.chameleonsi.wallet.ui.theme.BrandColors.HeroMid,
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    // VA-16: displayName, as Manage —
                                    // a stored "Account 01" reads
                                    // "Account 1" everywhere.
                                    (currentAccount?.let {
                                        com.chameleonsi.wallet.ui.ManageWalletPolicy
                                            .displayName(it)
                                    } ?: "A").trim().take(1).uppercase(),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    // BATCH14 B14-04: the disc is a
                                    // fixed 24dp; at font_scale 2.0
                                    // labelMedium (12sp) rendered
                                    // 24sp and clipped against the
                                    // ring (batch14-font20-home).
                                    // Damped like the nav labels —
                                    // the initial is a fixed-slot
                                    // glyph, not body text.
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontSize = androidx.compose.ui.unit.TextUnit(
                                            com.chameleonsi.wallet.ui.LabelScalePolicy.cappedSp(
                                                12f,
                                                androidx.compose.ui.platform
                                                    .LocalDensity.current.fontScale,
                                            ),
                                            androidx.compose.ui.unit.TextUnitType.Sp,
                                        ),
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                )
                            }
                            Spacer(Modifier.width(Spacing.sm))
                            // DS-7 (S19): the chip's mini stack —
                            // Magic UI's Avatar Circles via the
                            // mapping: the accounts behind the
                            // current one, in the Accounts
                            // stack's cycle order
                            // (AccountStackPolicy), as small
                            // identicon discs overlapping, plus
                            // the count of the accounts no disc
                            // represents. Only when a stack
                            // exists and no watch session runs —
                            // while watching, the chip is the
                            // watch account's and the derived
                            // accounts are not its stack.
                            if (watching == null && accounts.size > 1) {
                                val minis = com.chameleonsi.wallet.ui.AccountStackPolicy
                                    .miniStack(accounts, accountIndex)
                                val moreCount = com.chameleonsi.wallet.ui.AccountStackPolicy
                                    .chipMoreCount(accounts, accountIndex)
                                if (minis.isNotEmpty()) {
                                    Box(
                                        modifier = Modifier
                                            .width((20 + (minis.size - 1) * 14).dp)
                                            .height(SizeTokens.BadgeDisc)
                                            .testTag("account-chip-stack"),
                                    ) {
                                        minis.forEachIndexed { i, account ->
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.CenterStart)
                                                    .offset(x = SizeTokens.TokenBadge * i)
                                                    .size(SizeTokens.BadgeDisc)
                                                    .clip(CircleShape)
                                                    .background(
                                                        MaterialTheme.colorScheme.primary.copy(alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.Tint),
                                                    )
                                                    .border(
                                                        1.5.dp,
                                                        MaterialTheme.colorScheme.surface,
                                                        CircleShape,
                                                    ),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                ContactIdenticon(
                                                    account.address,
                                                    size = SizeTokens.TokenBadge,
                                                )
                                            }
                                        }
                                    }
                                    if (moreCount > 0) {
                                        Spacer(Modifier.width(Spacing.xs))
                                        Text(
                                            "+$moreCount",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.labelSmall,
                                        )
                                    }
                                    Spacer(Modifier.width(Spacing.xs))
                                }
                            }
                            Column(Modifier.weight(1f, fill = false)) {
                                Text(
                                    // UI2-1: while watching, the chip
                                    // shows the watch label OR the
                                    // short address (heroChipLabel) —
                                    // the old "name · address"
                                    // composition printed the address
                                    // twice for unnamed watch accounts,
                                    // whose stored fallback name
                                    // already embeds it. The non-watch
                                    // composition is unchanged.
                                    // SA-06: let-binding snapshots
                                    // the delegated watch account.
                                    watching?.let { watched ->
                                        com.chameleonsi.wallet.ui.WatchAccountRules
                                            .heroChipLabel(watched.name, watched.address)
                                    } ?: run {
                                        currentAccount?.let {
                                            com.chameleonsi.wallet.ui.ManageWalletPolicy
                                                .displayName(it)
                                        } ?: portfolioContext.getString(R.string.portfolio_account_1)
                                    },
                                    color = MaterialTheme.colorScheme.onSurface,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (watching != null) WatchBadge()
                            }
                            Spacer(Modifier.width(Spacing.xs))
                            Icon(
                                AppIcons.ChevronDownOutline,
                                contentDescription = null, // D5: chip label
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(SizeTokens.GlyphSmall),
                            )
                        }
                    }
                    // RETEST10H loop2: no hero spinner — its
                    // 20dp arc read as a stray dot beside the
                    // eye icon; the caption's "Updating…"
                    // freshness line already states it.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = Spacing.sm),
                    ) {
                        HouseIconButton(
                            icon = if (hideBalances) AppIcons.EyeOffOutline else AppIcons.Eye,
                            contentDescription = if (hideBalances) {
                                stringResource(R.string.portfolio_show_balances)
                            } else {
                                stringResource(R.string.portfolio_hide_balances)
                            },
                            testTag = "hero-visibility-toggle",
                            onClick = {
                                vm.setHideBalances(!hideBalances)
                                haptics.perform(Haptics.Action.TOGGLE)
                            },
                        )
                    }
                }
                // NFT-TOUR D3: on Collectibles the balance hero
                // collapses (account chip + tabs stay) so the
                // unified grid gets the majority of the viewport
                // instead of ~23% under the pinned Home header.
                if (!nftsOn || currentSegment != PortfolioSegment.COLLECTIBLES) {
                // FIX1224 item 6 give-back (+4dp portrait):
                // decluttered hero breathes, net header -8dp.
                Spacer(Modifier.height(if (heroCompact) Spacing.xs else homeChrome.heroGapDp.dp))
                // FIX1224 R2 (24 Dec): caption is
                // `Balance · Total` complete, or
                // `Balance · Priced subtotal · N unpriced`
                // incomplete — the unpriced count the
                // anatomy caption dropped is restored, and
                // the currency/freshness tail is off the
                // surface (kept in Data details). Count is
                // suppressed while masked (privacy).
                // BH-013 landscape: caption line omitted so
                // token rows reach the fold (portrait
                // unchanged).
                // VH-701 (S1) as amended by the 0.10.44
                // rerun (caption leg, 320dp f1.3/2.0): one
                // line whenever it fits whole; at narrow
                // width / large font it WRAPS whole (up to
                // three lines) instead of ellipsising —
                // the one-line softWrap=false form cut the
                // unpriced count / held as-of at 320dp,
                // which is honesty text, not a tail. The
                // full text stays spoken
                // (contentDescription) and Data details
                // carry freshness visually.
                // 25 Dec: 'Balance - Priced subtotal' caption removed at ChameleonSI order; detail in Data details.
                // VU3: the total is the allocation view's door
                // (the U19 lineage — allocation on the hero). The
                // tap changes nothing about the figure itself.
                val splitTotal = buildAnnotatedString {
                    val dot = totalText.lastIndexOf('.')
                    if (dot > 0 && totalText.drop(dot + 1).all { it.isDigit() }) {
                        append(totalText.substring(0, dot))
                        withStyle(
                            SpanStyle(
                                color = segmentInactiveColor(),
                            ),
                        ) { append(totalText.substring(dot)) }
                    } else {
                        append(totalText)
                    }
                }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth().testTag("home-balance-card"),
                ) {
                Box(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = homeChrome.balanceCardMinDp.dp)
                        .padding(
                            horizontal = Spacing.lg,
                            vertical = homeChrome.balanceCardVerticalPadDp.dp,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                Text(
                    splitTotal,
                    // Connect3h visual B3: the total steps
                    // down by chars x fontScale (the token
                    // hero's HeroPricePolicy) — headlineLarge
                    // with softWrap off clipped long totals
                    // mid-figure at large fonts / narrow
                    // widths. Compact (landscape) caps at
                    // headlineMedium as before.
                    style = if (heroCompact) {
                        MaterialTheme.typography.headlineMedium
                    } else {
                        heroFigureStyle(totalText)
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        // D5 a11y: the total is a door; say so.
                        .clickable(
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = stringResource(R.string.portfolio_show_allocation_breakdown),
                        ) { showAllocation = true }
                        .semantics {
                            heading() // D5: home heading
                            contentDescription = portfolioContext.getString(
                                R.string.portfolio_total_balance_desc, totalText,
                            )
                        }
                        .testTag("hero-total")
                        .sizeIn(minWidth = SizeTokens.TouchTarget, minHeight = SizeTokens.TouchTarget)
                        .wrapContentSize(),
                    // Never clip a money figure: an extreme
                    // total wraps whole to a second line
                    // (token-hero SA-13 rule).
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                )
                }
                }
                // FIX1224 item 6 (24 Dec): PnL line and
                // allocation strip are off the hero surface
                // (extra price details ChameleonSI ordered
                // removed). Both components stay: value
                // change + allocation live in Data details
                // and the total's allocation sheet.
                } // NFT-TOUR D3 hero collapse
            }
        }
        // NFT-TOUR D3: quick actions collapse with the hero on
        // Collectibles (Deposit/Send/Swap/More stay one tab
        // away and in the bottom nav).
        if (!nftsOn || currentSegment != PortfolioSegment.COLLECTIBLES) {
        // FIX1224 item 6 give-back (+4dp portrait).
        Spacer(
            Modifier.height(
                if (heroCompact) Spacing.xs
                else (homeChrome.sectionGapDp + 4).dp,
            ),
        )
        Row(
            modifier = Modifier.fillMaxWidth().then(headerDrag).testTag("home-actions"),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            HouseQuickAction(
                icon = AppIcons.AddOutline,
                label = stringResource(R.string.home_deposit),
                onClick = onReceive, enabled = true,
                modifier = Modifier.weight(1f), testTag = "home-action-receive",
                discSize = SizeTokens.QuickTileDisc, // Anatomy: tile 80 total
                style = HouseQuickActionStyle(
                    widePill = true,
                    homePressed = true,
                    mode = when {
                        homeTight -> QuickTileMode.TIGHT
                        homeChrome.quickTileCompact ->
                            QuickTileMode.COMPACT
                        else -> QuickTileMode.REGULAR
                    },
                ),
            )
            HouseQuickAction(
                icon = AppIcons.SendOutline, label = stringResource(R.string.nav_send),
                onClick = onSend, enabled = true,
                modifier = Modifier.weight(1f), testTag = "home-action-send",
                discSize = SizeTokens.QuickTileDisc, // Anatomy: tile 80 total
                style = HouseQuickActionStyle(
                    widePill = true,
                    homePressed = true,
                    mode = when {
                        homeTight -> QuickTileMode.TIGHT
                        homeChrome.quickTileCompact ->
                            QuickTileMode.COMPACT
                        else -> QuickTileMode.REGULAR
                    },
                ),
            )
            HouseQuickAction(
                icon = AppIcons.SwapOutline, label = stringResource(R.string.nav_swap),
                onClick = onSwap, enabled = true,
                modifier = Modifier.weight(1f), testTag = "home-action-swap",
                discSize = SizeTokens.QuickTileDisc, // Anatomy: tile 80 total
                style = HouseQuickActionStyle(
                    widePill = true,
                    homePressed = true,
                    mode = when {
                        homeTight -> QuickTileMode.TIGHT
                        homeChrome.quickTileCompact ->
                            QuickTileMode.COMPACT
                        else -> QuickTileMode.REGULAR
                    },
                ),
            )
            HouseQuickAction(
                icon = AppIcons.MoreHorizOutline,
                label = stringResource(R.string.nav_more),
                onClick = onMore, enabled = true,
                modifier = Modifier.weight(1f), testTag = "home-action-more",
                discSize = SizeTokens.QuickTileDisc, // Anatomy: tile 80 total
                style = HouseQuickActionStyle(
                    widePill = true,
                    homePressed = true,
                    mode = when {
                        homeTight -> QuickTileMode.TIGHT
                        homeChrome.quickTileCompact ->
                            QuickTileMode.COMPACT
                        else -> QuickTileMode.REGULAR
                    },
                ),
            )
        }
        } // NFT-TOUR D3 actions collapse
        // G6 (GPT-06 §4): the Portfolio's top-level section
        // rhythm is one 24 dp gap (hero → strip → currentSegment);
        // internal card spacings keep their own scale.
        Spacer(
            Modifier.height(
                if (heroCompact) Spacing.xs else homeChrome.sectionGapDp.dp,
            ),
        )
        // R1 (gap #1): no Send/Receive row under the balance.
        // Receive appeared three times on home (this row, the
        // empty state, the bottom nav) and Send twice; the nav
        // is the one action layer, in thumb reach on every tab
        // (the MK-1 decision, restored by the study evidence).
        // Send/Receive stay one tap from home.
        // B0-CRASH-HARDENING: the saved balances couldn't be
        // read — plain words + Retry, instead of the old
        // crash seconds after unlock. Title-only banner; the
        // one action is Retry.
        databaseError?.let { message ->
            Column(modifier = Modifier.testTag("database-error")) {
                // RETEST10H VA-13: one banner, inline Retry.
                HouseBanner(
                    text = message,
                    tone = com.chameleonsi.wallet.send.ScreenLevel.CAUTION.toHouseBannerTone(),
                    actionLabel = stringResource(R.string.common_retry),
                    actionTestTag = "database-error-retry",
                    onAction = { vm.retryDatabaseReads() },
                )
            }
            Spacer(
                Modifier.height(
                    if (homeChrome.bannerCompact) Spacing.sm else Spacing.lg,
                ),
            )
        }
        // Step 4: refresh failure is a banner + Retry, not
        // only small hero freshness text (offline debt).
        // Honest words: a failed refresh may be RPC, not
        // offline — never claim "offline" unproven.
        if (((lastRefreshFailed || pricesStale) && !refreshing) || pricesStaleNeutral) {
            Column(modifier = Modifier.testTag("home-refresh-failed")) {
                HouseBanner(
                    text = when {
                        lastRefreshFailed && lastRefreshAt != null ->
                            stringResource(R.string.portfolio_couldnt_refresh_last_known)
                        lastRefreshFailed -> stringResource(R.string.portfolio_couldnt_refresh)
                        else -> stringResource(R.string.portfolio_couldnt_update_prices_last_known)
                    },
                    tone = if (!lastRefreshFailed && !pricesStale) {
                        HouseBannerTone.NEUTRAL
                    } else {
                        com.chameleonsi.wallet.send.ScreenLevel.CAUTION.toHouseBannerTone()
                    },
                    actionLabel = stringResource(R.string.common_retry),
                    actionTestTag = "home-refresh-retry",
                    onAction = { vm.refreshAll() },
                )
            }
            Spacer(
                Modifier.height(
                    if (homeChrome.bannerCompact) Spacing.sm else Spacing.lg,
                ),
            )
        }
        // G2: the risk & status strip — pinned with the hero
        // under V4's pinned-hero layout (recorded in the G2
        // branch file; GPT-01's scroll-away geometry assumed the
        // single-LazyColumn variant V4 did not take).
        // R1 (gap #1): the developer-status strip is off home.
        // Fees/activity/staked are context (Data details sheet,
        // Activity/Positions footer rows); only the actionable
        // — approvals needing review, pending transactions —
        // earns a chip, and a calm home shows nothing here.
        val homeChips = if (currentSegment == PortfolioSegment.ASSETS) {
            com.chameleonsi.wallet.ui.MoneyScreensPolicy.homeChips(
                approvalsText = stripModel.approvalsText,
                pendingCount = pendingCount,
                approvalsFound = (homeApprovals as?
                    com.chameleonsi.wallet.ui.ApprovalsCheck.Result)?.liveCount,
            )
        } else {
            emptyList()
        }
        if (currentSegment == PortfolioSegment.ASSETS) {
            val chips = homeChips
            if (chips.isNotEmpty()) {
                HouseChipRow(modifier = Modifier.testTag("home-status-chips")) {
                    chips.forEach { chip ->
                        HouseStatusChip(
                            label = chip.label,
                            icon = if (chip.kind ==
                                com.chameleonsi.wallet.ui.MoneyScreensPolicy.HomeChip.Kind.APPROVALS
                            ) AppIcons.ShieldCheck else AppIcons.Clock,
                            alert = chip.alert,
                            modifier = Modifier.fillMaxWidth(),
                            testTag = if (chip.kind ==
                                com.chameleonsi.wallet.ui.MoneyScreensPolicy.HomeChip.Kind.APPROVALS
                            ) "home-chip-approvals" else "home-chip-pending",
                            onClick = if (chip.kind ==
                                com.chameleonsi.wallet.ui.MoneyScreensPolicy.HomeChip.Kind.APPROVALS
                            ) onApprovals else onActivity,
                        )
                    }
                }
                Spacer(Modifier.height(Spacing.md))
            }
        }
        // Q1 (ChameleonSI, 7 Dec 2026): the postponed-backup
        // reminder, under the hero — the one home surface
        // every session lands on. BackupReminderPolicy's
        // ladder decides whether it shows and whether it
        // may be dismissed for this appearance; the record
        // it reads is the vault's own, so completing the
        // backup (Settings) removes it at the next unlock
        // parse — and a dismissal never does more than hide
        // one appearance of the gentle rung.
        val reminderLevel = com.chameleonsi.wallet.ui.BackupReminderPolicy.level(
            backupState = backupState,
            deferredAtMs = com.chameleonsi.wallet.ui.BackupReminderPolicy
                .deferredAtMs(reminderPrefs),
            dismissals = reminderDismissals,
            nowMs = System.currentTimeMillis(),
            totalUsd = total,
            snoozedUntilMs = com.chameleonsi.wallet.ui.BackupReminderPolicy
                .snoozedUntilMs(reminderPrefs),
        )
        val showBackupReminder = reminderLevel !=
            com.chameleonsi.wallet.ui.BackupReminderPolicy.Level.NONE &&
            !(reminderDismissed &&
                com.chameleonsi.wallet.ui.BackupReminderPolicy.dismissible(reminderLevel))
        if (showBackupReminder) {
            run {
                // FIX1226-C: ONE banner form at every tier.
                // The regular-tier stacked form (full
                // consequence sentence + separate button row,
                // modelled 122dp and far taller at large
                // font / narrow width — ~35% of the viewport)
                // is deleted. Title-only warning + both
                // actions in one ~64-80dp row; the full
                // consequence sentence lives in the backup
                // flow it opens. Warning/action never dropped,
                // targets stay >=48dp.
                val urgent = reminderLevel ==
                    com.chameleonsi.wallet.ui.BackupReminderPolicy.Level.URGENT
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                        .testTag("backup-reminder"),
                ) {
                    Surface(
                        onClick = onBackupNow,
                        shape = MaterialTheme.shapes.small,
                        color = if (urgent) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            com.chameleonsi.wallet.ui.theme.SemanticColors.Warning
                                .copy(
                                    alpha = com.chameleonsi.wallet.ui.theme
                                        .AlphaTokens.Tint,
                                )
                        },
                        contentColor = if (urgent) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            com.chameleonsi.wallet.ui.theme.warningColor()
                        },
                        modifier = Modifier.weight(1f)
                            .heightIn(min = SizeTokens.TouchTarget)
                            .semantics {
                                role = Role.Button
                                liveRegion =
                                    androidx.compose.ui.semantics
                                        .LiveRegionMode.Polite
                            }
                            .testTag("backup-reminder-action"),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(
                                horizontal = Spacing.lg,
                                vertical = Spacing.sm,
                            ),
                        ) {
                            Icon(
                                AppIcons.AlertOutline,
                                contentDescription = null,
                                modifier = Modifier
                                    .size(SizeTokens.GlyphSmall),
                            )
                            Spacer(Modifier.width(Spacing.md))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    com.chameleonsi.wallet.ui
                                        .BackupReminderPolicy
                                        .compactLine(reminderLevel),
                                    style = MaterialTheme.typography
                                        .bodyMedium.copy(
                                            fontWeight = androidx.compose
                                                .ui.text.font.FontWeight
                                                .Medium,
                                        ),
                                )
                                Text(
                                    com.chameleonsi.wallet.ui
                                        .BackupReminderPolicy.ACTION_LABEL,
                                    style = MaterialTheme.typography
                                        .bodyMedium.copy(
                                            fontWeight = androidx.compose
                                                .ui.text.font.FontWeight.Bold,
                                        ),
                                )
                            }
                        }
                    }
                    if (com.chameleonsi.wallet.ui.BackupReminderPolicy
                            .dismissible(reminderLevel)
                    ) {
                        HouseTextButton(
                            label = com.chameleonsi.wallet.ui
                                .BackupReminderPolicy.DISMISS_LABEL,
                            testTag = "backup-reminder-dismiss",
                            onClick = {
                                com.chameleonsi.wallet.ui.BackupReminderPolicy
                                    .recordDismissal(reminderPrefs)
                                reminderDismissals += 1
                                reminderDismissed = true
                            },
                        )
                    }
                }
                Spacer(
                    Modifier.height(
                        if (homeTight) Spacing.xs else Spacing.sm,
                    ),
                )
            }
        }
        val settledZero = !refreshing && assets.isNotEmpty() &&
            assets.all { it.rawBalance.signum() == 0 } &&
            nonEvm.all { it.balanceRaw.signum() == 0 }
        if (currentSegment == PortfolioSegment.ASSETS &&
            com.chameleonsi.wallet.ui.RestoreEmptyPolicy.showsExplainer(
                walletOrigin,
                portfolioEmpty = settledZero,
            )
        ) {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.home_deposit)) { onReceive() }
                    .semantics(mergeDescendants = true) {}
                    .testTag("home-empty-notice"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = Spacing.lg, vertical = if (heroCompact || homeCompact) Spacing.sm else Spacing.lg),
                ) {
                    if (!heroCompact && !homeCompact) Mascot(SizeTokens.EmptyArtSmall)
                    Spacer(Modifier.width(Spacing.md))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.portfolio_no_balance_yet),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        // BH-013: landscape keeps the title
                        // door only; the note returns portrait.
                        if (!heroCompact) Text(
                            com.chameleonsi.wallet.ui.RestoreEmptyPolicy.LINE,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.testTag("home-empty-restore-note"),
                        )
                    }
                    Icon(
                        AppIcons.ChevronRightOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(SizeTokens.GlyphSmall),
                    )
                }
            }
            Spacer(
                Modifier.height(
                    if (heroCompact) Spacing.xs
                    else homeChrome.sectionGapDp.dp,
                ),
            )
        }
        // Makeover VI (ChameleonSI): Held/Zero filter buttons
        // removed. One clean row: Tokens/NFTs tabs, search and
        // add-token icons at the trailing edge. Zero/small
        // balances stay reachable behind the list's own
        // expandable group header — information kept, buttons gone.
        // FIX-ALL BH-313/610: Cached chip retired — it
        // narrated loading openly and reflowed the segment.
        val cached = false
        // FIX1224 item 6 give-back (+12dp portrait; total
        // give-back +24dp against 32dp freed, net header
        // -8dp vs 0.10.43, first row target 40-43%).
        if (!heroCompact && !homeCompact) Spacer(Modifier.height(Spacing.md))
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // Reserve two readable tabs before fitting the three fixed-size tools.
            // The Cached chip is measured into the row width (batch-1 review):
            // stacking is gated on measured width, so wide/landscape screens
            // keep tabs and tools on one row even while the cache tag shows.
            // ADAPTIVE 25 Dec: central policy gate. The old
            // ThumbRowHeight x2 x fontScale reservation
            // stacked tabs at 360dp/font1.3 and pushed them
            // below the fold at 640dp height; two labels
            // need ~116dp at font 1.0 (policy-pinned).
            val stacked = nftsOn &&
                com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.homeTabsStacked(
                    contentWidthDp = maxWidth.value.toInt(),
                    fontScale = androidx.compose.ui.platform
                        .LocalDensity.current.fontScale,
                )
            Column {
                // C2: no Tokens/NFTs tabs while NFTs is off —
                // the token list header stands alone.
                if (stacked) {
                    PortfolioSegmentControl(currentSegment, { setSegment(it) }, Modifier.fillMaxWidth())
                }
                Row(
                    // Batch 10 (smallClick5 root cause): the
                    // tab/sort/search/add controls measured
                    // 28-40dp tall in hierarchy drives when
                    // the hero above was tall (Updating
                    // state) — the Column squeezed this row
                    // below the 48dp target floor. Pin the
                    // row to the floor; the weighted list
                    // below absorbs the difference.
                    // FIX1224 item 2: heightIn floor (not a
                    // required height the list can squeeze
                    // under) on a solid ground above the
                    // scrolling rows, so tabs never shrink
                    // or show rows through while scrolled.
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = SizeTokens.TouchTarget)
                        .background(MaterialTheme.colorScheme.background)
                        .zIndex(1f),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!stacked && nftsOn) {
                        PortfolioSegmentControl(currentSegment, { setSegment(it) }, Modifier.weight(1f))
                    }
                    if (!nftsOn) {
                        Spacer(Modifier.weight(1f))
                    }
                    // FIX1224 item 2: reserve the tools'
                    // width on NFTs so the segment control
                    // is exactly as wide in both segments
                    // (152dp = sort+search+add 144 + 2 gaps;
                    // the row's spacedBy adds the third).
                    // Width-stable only: the vertical move
                    // on NFTs is the by-design hero
                    // collapse (O2), recorded not fixed.
                    if (!stacked && nftsOn &&
                        currentSegment == PortfolioSegment.COLLECTIBLES
                    ) {
                        Spacer(
                            Modifier.width(
                                SizeTokens.TouchTarget * 3 + Spacing.xs * 2,
                            ).height(SizeTokens.TouchTarget)
                                .testTag("home-tools-reserve"),
                        )
                    }
                    if (currentSegment == PortfolioSegment.ASSETS) {
                        HomeListHeader(
                            count = pipeline.mainCount,
                            // FIX-ALL BH-313: no "Cached" narration
                            // chip; ≥/caption/banner carry honesty.
                            cached = false,
                            // FIX-ALL BH-705: header shows the
                            // REQUESTED sort; hiding only
                            // withdraws amount ordering.
                            sortMode = sortMode,
                            hideBalances = hideBalances,
                            // FIX1224 item 8: every pick lands
                            // at the head (re-picking the
                            // current mode included), never
                            // on the retained scroll tail.
                            onSort = {
                                sortMode = it
                                uiScope.launch {
                                    homeListState.scrollToItem(0)
                                }
                            },
                        )
                        HouseIconButton(
                            icon = AppIcons.SearchOutline,
                            contentDescription = stringResource(R.string.portfolio_search),
                            testTag = "global-search-entry",
                            homePressed = true,
                            onClick = onSearch,
                        )
                        HouseIconButton(
                            icon = AppIcons.AddOutline,
                            contentDescription = stringResource(R.string.common_add_token),
                            testTag = "home-add-token",
                            homePressed = true,
                            onClick = onAddToken,
                        )
                    }
                }
            }
        }
        // POLISH-1 / P-C1: the search popup. A Popup, not a
        // scrim dialog: the panel anchors to the top of the
        // tab area and the list below stays visible AND
        // scrollable around it — that live list is what the
        // scroll-dismiss above listens to. A tap outside the
        // panel also closes (the Popup's dismiss request);
        // a tap on a result routes exactly as the full-screen
        // search does, because AppRoot's slot wires the same
        // callbacks, each closing first.
        if (homeSearchOpen && searchOverlay != null) {
            val overlayEnter = remember {
                androidx.compose.animation.core.MutableTransitionState(false)
            }.apply { targetState = true }
            val animatorScale = com.chameleonsi.wallet.ui.LocalAnimatorScale.current
            androidx.compose.ui.window.Popup(
                alignment = Alignment.TopCenter,
                onDismissRequest = { homeSearchOpen = false },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true),
            ) {
                com.chameleonsi.wallet.ui.OverlayTouchFilter()
                androidx.compose.animation.AnimatedVisibility(
                    visibleState = overlayEnter,
                    enter = androidx.compose.animation.fadeIn(
                        androidx.compose.animation.core.tween(
                            com.chameleonsi.wallet.ui.Motion.effectiveMs(
                                com.chameleonsi.wallet.ui.Motion.OVERLAY_MS, animatorScale,
                            ),
                            easing = com.chameleonsi.wallet.ui.Motion.EnterEasing,
                        ),
                    ) + androidx.compose.animation.slideInVertically(
                        androidx.compose.animation.core.tween(
                            com.chameleonsi.wallet.ui.Motion.effectiveMs(
                                com.chameleonsi.wallet.ui.Motion.OVERLAY_MS, animatorScale,
                            ),
                            easing = com.chameleonsi.wallet.ui.Motion.EnterEasing,
                        ),
                    ) { height -> -height / 12 },
                ) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Spacing.lg)
                            .fillMaxHeight(0.86f)
                            .testTag("home-search-overlay"),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surface,
                        shadowElevation = Spacing.md,
                    ) {
                        searchOverlay?.invoke { homeSearchOpen = false }
                    }
                }
            }
        }
        if (nftsOn && currentSegment == PortfolioSegment.COLLECTIBLES) {
            Spacer(Modifier.height(Spacing.md))
            CollectiblesSegment(
                vm = vm,
                query = nftQuery,
                onQuery = { nftQuery = it },
                onOpenItem = { chain, item -> nftDetail = chain to item },
                // DU-8: the collectibles empty state's action
                // is the screen's Receive route (the Receive
                // asset list, G31d).
                onReceive = onReceive,
                onOpenMarketListing = { marketSelected = it },
                onOpenMarketBrowse = { marketBrowsing = it },
            )
            return@Column
        }
        Spacer(Modifier.height(Spacing.xs))
        if (assets.isEmpty() && nonEvm.isEmpty()) {
            if (refreshing) {
                // Skeleton rows while the first balances load —
                // the shape of what's coming, not a spinner.
                // (V7: the shared kit's asset rows — the Phase-3
                // SkeletonRows, promoted verbatim.)
                SkeletonAssetRows()
            } else {
                // G3 (H8): the empty state acts — Receive and
                // Refresh are buttons, not instructions.
                // PR-1 (plan 1.15): this branch is the
                // checked-empty outcome by construction, so
                // the restore explainer's policy is consulted
                // with portfolioEmpty = true — it fires only
                // for an imported wallet.
                HomeEmptyState(
                    onReceive = onReceive,
                    onRefresh = { vm.refreshAll() },
                    restoreExplainer = if (
                        com.chameleonsi.wallet.ui.RestoreEmptyPolicy.showsExplainer(
                            walletOrigin,
                            portfolioEmpty = true,
                        )
                    ) {
                        com.chameleonsi.wallet.ui.RestoreEmptyPolicy.LINE
                    } else {
                        null
                    },
                )
            }
        } else if (visibleData.isEmpty() && hiddenRows.isNotEmpty()) {
            // G3: everything is hidden — the way back is one tap.
            HouseStateBlock(
                heading = stringResource(R.string.portfolio_all_hidden),
                actionLabel = stringResource(R.string.portfolio_show_hidden_assets),
                actionTestTag = "home-show-hidden",
                onAction = { vm.unhideAllHomeRows() },
                art = { EmptyStateArt(EmptyScene.ASSETS) },
            )
        }
        // V4: the asset list is the pull-to-refresh surface —
        // the same refreshAll the header button triggers. The
        // hero stays pinned above the box (the spec's smaller
        // variant): today's layout is unchanged, only the list
        // region gains the gesture. The empty/loading branch
        // above has no scrollable child, so a pull does nothing
        // there — the refresh button remains the path for an
        // empty portfolio (recorded in the branch file).
        // DS-1 (X3): the asset rows' entrance registry — an
        // item enters once, on its first composition in this
        // list; refresh re-orders render at rest.
        val listEntrance = com.chameleonsi.wallet.ui.rememberListEntranceState()
        // DEEP POLISH / DP-A: the populated asset list sits
        // in a GroupCard (UiKit2) — the rung-1 raised ground
        // under the rows, their hairlines now inset inside a
        // card instead of running edge-to-edge on the page
        // (the Zerion/Rewardy group-card system, on our
        // tokens). The list itself is built once, as a local
        // composable, and invoked bare in the states that
        // have no rows to ground (loading skeleton, empty,
        // all-hidden — those states stand above it and an
        // empty card under them would read as a broken
        // panel); pull-to-refresh on an empty portfolio
        // already does nothing (see the V4 note below), so
        // the bare invocation there changes no behaviour.
        // displayedMainRows is computed with the pipeline
        // above (batch-13 stable order until settle).
        val assetList: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        // Item 6 exact fill (homeRowStretchDp): measure the
        // list viewport and share its remainder over the
        // rows that fit, so no partial last row is clipped
        // by the nav. The base row height is an upper bound
        // on row content (identity / figures / disc, each
        // single-line) floored at the ThumbRowHeight token,
        // so the enforced minimum is the real pitch.
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
        val homeFontScale =
            androidx.compose.ui.platform.LocalDensity.current.fontScale
        val homeIdentityDp = (
            MaterialTheme.typography.titleMedium.lineHeight.value +
                MaterialTheme.typography.bodySmall.lineHeight.value
            ) * homeFontScale
        val homeFiguresDp =
            MaterialTheme.typography.titleMedium.lineHeight.value *
                homeFontScale + maxOf(
                SizeTokens.BadgeDisc.value,
                MaterialTheme.typography.bodyMedium.lineHeight.value *
                    homeFontScale,
            )
        val homeBaseRowDp = maxOf(
            SizeTokens.ThumbRowHeight.value,
            maxOf(
                homeIdentityDp,
                homeFiguresDp,
                SizeTokens.TokenDisc.value,
            ) + Spacing.sm.value * 2f,
        )
        val homeRowMinHeight = (
            homeBaseRowDp + homeRowStretchDp(
                viewportDp = maxHeight.value,
                pitchDp = homeBaseRowDp + Spacing.hairline.value,
                rowCount = displayedMainRows.size,
                topPadDp = Spacing.sm.value,
            )
            ).dp
        RefreshableList(
            isRefreshing = refreshing,
            onRefresh = {
                // The flag marks a pull-triggered refresh only
                // when one can actually run — refreshAll returns
                // early with no address, and a stuck flag would
                // suppress the hero spinner until the next
                // refresh ends.
                if (address != null) pullRefreshing = true
                vm.refreshAll()
            },
            testTag = "ptr-portfolio",
            modifier = Modifier.fillMaxSize(),
        ) {
            // POLISH-1 / P-C1: the hoisted state — the search
            // overlay's scroll-dismiss watches this list.
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = homeListState,
                // DP-A: with the card as the list's ground,
                // rows and their hairlines inset inside it;
                // the vertical padding closes the card's
                // rhythm above the first and below the last
                // row. In the bare (empty-state) invocation
                // the same padding is invisible whitespace.
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    vertical = Spacing.sm,
                ),
            ) {
                itemsIndexed(displayedMainRows, key = { _, row -> row.data(portfolioContext).id },
                    contentType = { _, row -> row::class }) { index, row ->
                    Column(
                        modifier = Modifier.listEntrance(listEntrance, row.data(portfolioContext).id, index),
                    ) {
                        when (row) {
                            is HomeRow.Unified -> UnifiedRowContent(
                                group = row.group,
                                hideBalances = hideBalances,
                                fiatDisplay = fiatDisplay,
                                rowMinHeight = homeRowMinHeight,
                                onClick = { unifiedDetail = row.group.familyId },
                                onLongClick = {
                                    hideRow(row.group.hideKey)
                                },
                            )
                            is HomeRow.NonEvm -> NonEvmRowContent(
                                entry = row.entry,
                                hideBalances = hideBalances,
                                fiatDisplay = fiatDisplay,
                                rowMinHeight = homeRowMinHeight,
                                onClick = { nonEvmDetail = row.entry },
                                onLongClick = { hideRow(homeRowId(row.entry)) },
                            )
                            is HomeRow.Evm -> AssetRowContent(
                                asset = row.asset,
                                hideBalances = hideBalances,
                                fiatDisplay = fiatDisplay,
                                rowMinHeight = homeRowMinHeight,
                                onClick = { onAssetClick(row.asset) },
                                disambiguator = disambiguator(row.asset),
                                onLongClick = { hideRow(homeRowId(row.asset)) },
                            )
                        }
                        HorizontalDivider()
                    }
                }
                // U11: the wallet-level activity feed takes the
                // footer-row slot — every network's history in
                // one list, with the user's tx notes.
                item {
                    // TITLE-ONLY (8 Dec 2026): title only.
                    HouseRow(
                        title = stringResource(R.string.common_activity),
                        leading = {
                            Icon(AppIcons.Clock, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(com.chameleonsi.wallet.ui.theme.SizeTokens.IconGlyph))
                        },
                        chevron = true,
                        showDivider = true,
                        minHeight = com.chameleonsi.wallet.ui.theme.SizeTokens.TouchTarget,
                        verticalPadding = Spacing.sm,
                        testTag = "activity-open",
                        onClick = onActivity,
                    )
                }
                // G29: the scoped DeFi positions screen takes
                // the next footer-row slot — Aave v3, Lido and
                // Uniswap v3 positions on Ethereum, read live.
                // C2: absent while Positions is off.
                if (positionsOn) item {
                    HouseRow(
                        title = stringResource(R.string.common_positions),
                        leading = {
                            Icon(AppIcons.ChartBar, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(com.chameleonsi.wallet.ui.theme.SizeTokens.IconGlyph))
                        },
                        showDivider = true,
                        minHeight = com.chameleonsi.wallet.ui.theme.SizeTokens.TouchTarget,
                        verticalPadding = Spacing.sm,
                        // PR-5 figure rides the row only when the
                        // strip had no slot for it (policy-owned).
                        subtitle = com.chameleonsi.wallet.ui.HomeStripPolicy
                            .positionsFooterLine(stripModel.stakedFooterText),
                        chevron = true,
                        testTag = "positions-open",
                        onClick = onPositions,
                    )
                }
                // S5-1: the DApps section takes the next
                // footer-row slot — the reviewed directory
                // (G21) as a first-class section entry.
                item {
                    HouseRow(
                        title = stringResource(R.string.nav_browser),
                        leading = {
                            Icon(AppIcons.ExploreOutline, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(com.chameleonsi.wallet.ui.theme.SizeTokens.IconGlyph))
                        },
                        chevron = true,
                        showDivider = true,
                        minHeight = com.chameleonsi.wallet.ui.theme.SizeTokens.TouchTarget,
                        verticalPadding = Spacing.sm,
                        testTag = "dapps-open",
                        onClick = onDapps,
                    )
                }
                // G3 (GPT-01 §2.7): the one footer — the honest
                // scope disclosure where scanning ends, opening
                // the same Data details sheet as the strip.
                item {
                    // B1 loop 2: Data details is a footer row,
                    // not a floating text link.
                    HouseRow(
                        title = stringResource(R.string.portfolio_data_details),
                        leading = {
                            Icon(AppIcons.GlobeOutline, contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(com.chameleonsi.wallet.ui.theme.SizeTokens.IconGlyph))
                        },
                        chevron = true,
                        minHeight = com.chameleonsi.wallet.ui.theme.SizeTokens.TouchTarget,
                        verticalPadding = Spacing.sm,
                        testTag = "home-data-details",
                        onClick = { showDataDetails = true },
                    )
                }
            }
        }
        }
        }
        // B1: no stretched group card under the rows — the list
        // sits on the page ground (Phoenix/Rainbow pattern), so a
        // short list ends where its rows end instead of trailing
        // a dead white slab to the nav.
        assetList()
        lastHiddenId?.let { hiddenId ->
            Spacer(Modifier.height(Spacing.sm))
            HouseUndoBar(
                message = stringResource(
                    R.string.portfolio_hidden_from_portfolio,
                ),
                undoLabel = stringResource(R.string.portfolio_undo),
                onUndo = {
                    vm.unhideHomeRow(hiddenId)
                    lastHiddenId = null
                },
                testTag = "home-hide-undo",
            )
        }
    }
    } // ADAPTIVE BoxWithConstraints (usable-height tier)
    if (showDataDetails) {
        // DS-2: the house sheet container owns the rung-2
        // ground (G6's surface3 rule), scrim and detents.
        HouseSheet(onDismissRequest = { showDataDetails = false }) {
            DataDetailsContent(
                accountShort = address?.let { com.chameleonsi.wallet.ui.AddressFormat.preview(it) } ?: "—",
                networksChecked = com.chameleonsi.wallet.chains.Chain.ALL.size,
                assetsListed = assets.size + nonEvm.size,
                // Anatomy integration (Batch B leftover): the
                // Data details sheet is the one place the full
                // freshness wording lives (detailed = true);
                // the open Home surface stays quiet.
                balancesText = com.chameleonsi.wallet.ui.HeroPolicy.freshnessText(
                    lastRefreshAt, lastRefreshFailed, unpricedCount,
                    detailed = true,
                ) ?: stringResource(R.string.portfolio_not_refreshed_yet),
                feesText = stripModel.feesText?.let { band ->
                    "$band · ${feeSample?.chainName ?: com.chameleonsi.wallet.chains.Chain.ETHEREUM.name}"
                } ?: stringResource(R.string.portfolio_unavailable),
                approvalsText = stripModel.approvalsText,
                pendingCount = pendingCount,
                totalBasisText = com.chameleonsi.wallet.ui.HeroPolicy.captionDetail(
                    anyUnpricedNonzero = unpricedCount > 0,
                ),
                // VR-2: the strip's per-network breakdown rows —
                // the policy's segments, fiat-formatted here
                // (the sheet's strings-at-the-boundary pattern).
                // While balances are hidden the policy's currentSegment
                // list is empty, so no figure reaches the sheet.
                allocationRows = chainAllocation.segments.map { currentSegment ->
                    currentSegment.name to
                        "${com.chameleonsi.wallet.ui.FiatMoney.formatAmount(currentSegment.valueUsd, fiatDisplay.currency, fiatDisplay.rate)}" +
                        " · ${com.chameleonsi.wallet.ui.AllocationPolicy.sharePercentText(currentSegment.share)}"
                },
            )
        }
    }
    if (showAllocation) {
        HouseSheet(onDismissRequest = { showAllocation = false }) {
            AllocationSheetContent(
                result = com.chameleonsi.wallet.ui.AllocationPolicy.compute(
                    // Only actual holdings enter: a zero-balance
                    // row is not a holding, so the policy's
                    // unpriced count matches the hero's own
                    // notion (nonzero holdings without a price).
                    assets.filter { it.rawBalance.signum() > 0 }.map {
                        com.chameleonsi.wallet.ui.AllocationPolicy.Holding(
                            homeRowId(it),
                            com.chameleonsi.wallet.ui.AssetFamily.familyOf(it)
                                ?.let { family ->
                                    com.chameleonsi.wallet.ui.BatchGPolicy
                                        .allocationLabel(family.name, it.chain.name)
                                }
                                ?: it.name.ifBlank { it.symbol },
                            it.usdValue,
                        )
                    } + nonEvm.filter { it.balanceRaw.signum() > 0 }.map {
                        com.chameleonsi.wallet.ui.AllocationPolicy.Holding(
                            homeRowId(it),
                            com.chameleonsi.wallet.ui.AssetFamily.familyOf(it)
                                ?.let { family ->
                                    com.chameleonsi.wallet.ui.BatchGPolicy
                                        .allocationLabel(family.name, it.name)
                                }
                                ?: it.name,
                            it.usdValue,
                        )
                    },
                ),
                hideBalances = hideBalances,
                fiatDisplay = fiatDisplay,
                onToggleHide = { vm.setHideBalances(!hideBalances) },
            )
        }
    }
}

/**
 * G2: the risk & status strip (GPT-01 §2.4). DU-1 (spec
 * §5.1): the strip's grey card boxes merge into ONE StripRow
 * (vocabulary v2) — hairline-divided cells on the flat page,
 * no filled boxes, no per-cell icons. Cell conditionality and
 * every status wording are HomeStripPolicy's, unchanged; the
 * labels take the glossary's plain words ("Network fee",
 * "Approvals"). Two recorded wording moves: the fee cell no
 * longer names the sampled chain on the surface — that
 * attribution is the Data details sheet's "Network fees"
 * row ("Typical · Ethereum"), which is this cell's own tap
 * destination, one tap away per the declutter rule; and the
 * approvals cell keeps the policy's scoped wording verbatim
 * ("None in checked pairs", never "All clear" — a summary
 * may not upgrade a state, §0.2). Extracted from
 * PortfolioScreen so every cell state is capture-testable
 * with fixture models (the AssetRowContent precedent).
 *
 * PR-5: two own-life cells join the same policy — latest
 * activity (plan 2.1) and staked (plan 5.3) — inside the
 * strip's existing 1–3-cell form: HomeStripPolicy allocates
 * the slots, so this composable still renders at most three
 * cells, and the staked figure the strip had no slot for
 * rides the Positions footer row instead (never both).
 */
@Composable
fun HomeStatusStrip(
    model: com.chameleonsi.wallet.ui.HomeStripPolicy.Model,
    onTransactions: () -> Unit,
    onFees: () -> Unit,
    onApprovals: () -> Unit,
    // PR-5: the own-life cells' routes. Defaulted so the
    // fixture call sites (G2/VR-2 harnesses) compile and
    // render exactly the pre-PR-5 strip.
    onActivity: () -> Unit = {},
    onStaked: () -> Unit = {},
) {
    // SA-01 batch 7: buildList is not composable; the
    // strip labels resolve through the captured context.
    val stripContext = androidx.compose.ui.platform.LocalContext.current
    val cells = buildList {
        if (model.showTransactions) {
            add(
                StripCell(
                    label = stripContext.getString(R.string.portfolio_transactions),
                    value = model.transactionsText ?: "",
                    testTag = "home-strip-transactions",
                    onClick = onTransactions,
                    icon = AppIcons.Clock,
                ),
            )
        }
        // PR-5 (plan 2.1): the latest-activity cell — the
        // user's own most recent item, in the feed's words.
        if (model.showActivity) {
            add(
                StripCell(
                    label = stripContext.getString(R.string.common_activity),
                    value = model.activityText ?: "",
                    testTag = "home-strip-activity",
                    onClick = onActivity,
                    icon = AppIcons.ChartBar,
                ),
            )
        }
        // PR-5 (plan 5.3): the staked cell, when the strip
        // had a slot for the figure (otherwise the figure
        // rides the Positions footer row — HomeStripPolicy
        // decides, never both).
        if (model.showStaked) {
            add(
                StripCell(
                    label = stripContext.getString(R.string.portfolio_staked),
                    value = model.stakedText ?: "",
                    testTag = "home-strip-staked",
                    onClick = onStaked,
                    icon = AppIcons.WalletOutline,
                ),
            )
        }
        if (model.showFees) {
            add(
                StripCell(
                    // QA-012: the register's shortened label —
                    // "Network fee" wrapped mid-phrase in the
                    // 3-cell strip; the Data details sheet keeps
                    // the full "Fees · <chain>" wording.
                    label = com.chameleonsi.wallet.ui.MoneyScreensPolicy
                        .feesStatus(model.feesText)
                        ?: stripContext.getString(R.string.portfolio_network_fees),
                    value = "",
                    testTag = "home-strip-fees",
                    onClick = onFees,
                    icon = AppIcons.Bolt,
                ),
            )
        }
        add(
            StripCell(
                label = com.chameleonsi.wallet.ui.MoneyScreensPolicy
                    .approvalsStatus(model.approvalsText),
                value = "",
                alert = model.approvalsAlert,
                testTag = "home-strip-approvals",
                onClick = onApprovals,
                icon = AppIcons.ShieldCheck,
                // VR-2 (spec section 3.1): the disc takes the
                // success tint only in the state its wording
                // already asserts (the policy's scoped clear
                // state) — the word stays, colour follows the
                // word, never leads it.
                iconSuccess = model.approvalsClearInCheckedPairs,
            ),
        )
    }
    // QA-012: in the full 3-cell state the values take their
    // compact, break-at-the-joints form (HomeStripPolicy) so
    // no phrase wraps mid-thought.
    // B3: plain status lines are the label; no compaction.
    val displayCells = cells
    StripRow(cells = displayCells, modifier = Modifier.testTag("home-status-strip"))
}

/**
 * VR-2: the hero's allocation strip (visual redesign spec
 * section 3.1) — a thin segmented bar, one segment per chain
 * with value, widths proportional to the share of the priced
 * total, colours the chain accents (ChainColors). No labels
 * on the bar itself (figures-first; the Data-details sheet
 * carries the per-network breakdown, one tap away). Callers
 * render it only when ChainAllocationPolicy.stripVisible
 * holds, so an absent strip leaves no empty track. Extracted
 * so the strip is fixture-testable with policy-built segments
 * (the HomeStatusStrip precedent).
 */
@Composable
fun AllocationStrip(
    segments: List<com.chameleonsi.wallet.ui.ChainAllocationPolicy.Segment>,
    modifier: Modifier = Modifier,
    // VR-3: the token page's reuse of this one visual (visual
    // redesign spec section 3.3) — the page's own chain segment
    // is highlighted in the page accent and the remaining
    // segments dim, so the bar answers where this asset sits
    // in the same allocation the hero shows. Both defaulted
    // off: the hero renders exactly the VR-2 form.
    highlightChainId: Long? = null,
    highlightColor: androidx.compose.ui.graphics.Color? = null,
    segmentTestTag: String = "hero-allocation-segment",
) {
    val animatorScale = LocalAnimatorScale.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(SizeTokens.AllocationStripHeight)
            .clip(androidx.compose.foundation.shape.CircleShape),
        // D1: hairline gaps separate segments (Rainbow/
        // reference strip grammar) so adjacent shares read as
        // distinct slices, not one bar.
        horizontalArrangement = Arrangement.spacedBy(Spacing.hairline * 2),
    ) {
        segments.forEachIndexed { rank, segment ->
            // PR-3 verification fix (recorded in
            // branches/PR-3-asset-grouping.md): the policy
            // rounds shares to 6 dp, so a dust chain in a
            // large portfolio (the Binance watch account was
            // the first real case) rounds to share 0 — and
            // RowScope.weight(0) throws, crashing the home.
            // A zero-share sliver is invisible by definition;
            // it is skipped here, at the render site only —
            // the policy and the breakdown rows are unchanged.
            if (segment.share.signum() <= 0) return@forEachIndexed
            AllocationSegment(
                segment = segment,
                rank = rank,
                highlightChainId = highlightChainId,
                highlightColor = highlightColor,
                segmentTestTag = segmentTestTag,
                animatorScale = animatorScale,
            )
        }
    }
}

/**
 * DEEP POLISH / PR-E: one allocation-strip segment whose
 * width share tweens on the house number spring when the
 * allocation moves (a balance lands, prices shift the lead
 * chain), instead of the bar snapping to its new geometry.
 * The spring is the figures' own — critically damped, never
 * overshoots — so a segment can only ever show a share
 * between its old and new values, never a share the book
 * did not hold. First composition renders at the target
 * (animateFloatAsState's initial value IS the first target:
 * no entrance sweep, the figure rule), and reduced motion
 * snaps inside Motion.numberSpring. The animated weight is
 * floored at a hair above zero: a segment in this composable
 * has a positive target share by the caller's PR-3 skip, and
 * RowScope.weight(0) must stay unreachable mid-tween too.
 */
@Composable
private fun androidx.compose.foundation.layout.RowScope.AllocationSegment(
    segment: com.chameleonsi.wallet.ui.ChainAllocationPolicy.Segment,
    rank: Int = 0,
    highlightChainId: Long?,
    highlightColor: androidx.compose.ui.graphics.Color?,
    segmentTestTag: String,
    animatorScale: Float,
) {
    val animatedShare by animateFloatAsState(
        targetValue = segment.share.toFloat(),
        animationSpec = Motion.numberSpring(animatorScale),
        label = "allocation-segment-${segment.chainId}",
    )
    val chainColor = com.chameleonsi.wallet.ui.theme.ChainColors.allocationFor(segment.chainId, rank)
    Box(
        modifier = Modifier
            .weight(animatedShare.coerceAtLeast(0.0001f))
            .fillMaxHeight()
            .background(
                when {
                    highlightChainId == null -> chainColor
                    segment.chainId == highlightChainId ->
                        highlightColor ?: chainColor
                    else -> chainColor.copy(alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.Disabled)
                },
            )
            .testTag(segmentTestTag),
    )
}


/**
 * G3: the list header (GPT-01 §2.5) — `N assets`, the `Cached`
 * tag while the list is showing the local cache, and the Sort
 * menu (amount-based options withdrawn while balances are
 * hidden — HomeListPolicy.effectiveSort already fell the mode
 * back). DU-1: one quiet toolbar line — the search toggle and
 * its local filter field are deleted (the global search field
 * above the segment is the one search on this screen).
 * Extracted so the interactions are harness-testable.
 */
@Composable
fun HomeListHeader(
    count: Int,
    cached: Boolean,
    sortMode: com.chameleonsi.wallet.ui.HomeSort,
    hideBalances: Boolean,
    onSort: (com.chameleonsi.wallet.ui.HomeSort) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val sortValueLabel = stringResource(R.string.portfolio_sort_value)
    val sortNameLabel = stringResource(R.string.portfolio_sort_name)
    val sortChangeLabel = stringResource(R.string.portfolio_sort_24h_change)
    fun sortLabel(mode: com.chameleonsi.wallet.ui.HomeSort): String = when (mode) {
        com.chameleonsi.wallet.ui.HomeSort.VALUE -> sortValueLabel
        com.chameleonsi.wallet.ui.HomeSort.NAME -> sortNameLabel
        com.chameleonsi.wallet.ui.HomeSort.CHANGE -> sortChangeLabel
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (cached) {
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = MaterialTheme.colorScheme.primary
                    .copy(alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.TintSoft),
            ) {
                Text(stringResource(R.string.portfolio_cached),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                )
            }
            Spacer(Modifier.width(Spacing.sm))
        }
        Box {
            // Makeover VI loop 2: sort is an icon in the tab
            // row (the "Value" text crowded Tokens/NFTs);
            // the menu still names every mode.
            HouseIconButton(
                icon = AppIcons.FilterOutline,
                contentDescription = stringResource(R.string.portfolio_sort_desc, sortLabel(sortMode)),
                testTag = "home-sort",
                onClick = { menuOpen = true },
            )
            HouseMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
                // 25 Dec sort order: fixed comfortable width
                // so every label sits whole at any font —
                // 24h change was cropped on device.
                modifier = Modifier.width(SizeTokens.MenuSortWidth),
            ) {
                // FIX1224 item 8: no disabled "Sort by"
                // header item — first menu row is a real
                // choice (or the hidden-balances note).
                // FIX-ALL BH-705: every mode stays offered
                // and stored while hidden; the note explains
                // the temporary name ordering, unhiding
                // restores the chosen sort.
                com.chameleonsi.wallet.ui.HomeListPolicy
                    .sortHiddenNote(hideBalances, sortMode)?.let { note ->
                        HouseMenuItem(
                            text = { Text(note) },
                            onClick = { menuOpen = false },
                        )
                    }
                com.chameleonsi.wallet.ui.HomeListPolicy
                    .sortOptions(hideBalances).forEach { option ->
                    HouseMenuItem(
                        // Check in its own fixed slot: labels
                        // align whether checked or not, and
                        // never shift/crop.
                        leadingIcon = {
                            if (option == sortMode) {
                                Icon(
                                    AppIcons.CheckOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(SizeTokens.GlyphSmall),
                                )
                            } else {
                                Spacer(Modifier.size(SizeTokens.GlyphSmall))
                            }
                        },
                        text = {
                            Text(
                                sortLabel(option),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onSort(option)
                        },
                    )
                }
            }
        }
    }
}

/**
 * G3: the empty state with actions (GPT-01 §3) — the mascot, the
 * checked-scope wording, and Receive / Refresh as buttons rather
 * than instructions in prose.
 *
 * PR-1 (plan 1.15): [restoreExplainer] is the restored-empty
 * line — non-null only when RestoreEmptyPolicy fires (an
 * imported wallet at the checked-empty outcome). Defaulted
 * null so harness fixtures render the pre-PR-1 state.
 */
@Composable
fun HomeEmptyState(
    onReceive: () -> Unit,
    onRefresh: () -> Unit,
    restoreExplainer: String? = null,
) {
    // R1 (gap #1): art + 3-word heading + one action. The
    // checked-scope sentence and the second Receive are gone
    // (scope lives in Data details; Receive is the nav's).
    // [onReceive] stays in the signature for harness callers;
    // the surface no longer renders it.
    HouseStateBlock(
        heading = if (restoreExplainer != null) {
            stringResource(R.string.portfolio_no_balance_yet)
        } else {
            stringResource(R.string.portfolio_no_assets_yet)
        },
        detail = restoreExplainer,
        detailTestTag = if (restoreExplainer != null) "home-empty-restore-note" else null,
        actionLabel = stringResource(R.string.common_refresh),
        actionTestTag = "home-empty-refresh",
        onAction = onRefresh,
        art = { Mascot(SizeTokens.EmptyArtSmall) },
    )
}

/**
 * G3: the Data details sheet's content (GPT-01 §2.1, §2.7) —
 * checked scope, per-source status with timestamps, exclusions
 * and the value-change method, stated where the user can find
 * them again. Extracted so the content is fixture-testable; the
 * sheet itself is PortfolioScreen's HouseSheet (DS-2).
 */
@Composable
fun DataDetailsContent(
    accountShort: String,
    networksChecked: Int,
    assetsListed: Int,
    balancesText: String,
    feesText: String,
    approvalsText: String,
    pendingCount: Int,
    // DU-1: what the hero total precisely is (HeroPolicy
    // .captionDetail) — the surface caption now says the plain
    // word "Total", so the precise claim lives here, one tap
    // away, per the glossary. Defaulted so existing fixture
    // callers keep compiling.
    // SA-01 batch 7: null resolves the localised
    // default inside the composable.
    totalBasisText: String? = null,
    // VR-2: the allocation strip's per-network breakdown —
    // label/value rows the caller builds from
    // ChainAllocationPolicy's segments (fiat + share). Empty
    // (the default) renders no section: the breakdown exists
    // only when the strip does, and the policy hands back no
    // segments while balances are hidden, so no per-network
    // figure can appear in that state either.
    allocationRows: List<Pair<String, String>> = emptyList(),
) {
    Column(
        // GEM-B2: tag so the instrumented sheet capture can
        // target the sheet content itself — root captures in
        // this app return the activity window, not the dialog.
        modifier = Modifier.fillMaxWidth().houseSheetPadding().testTag("data-details-sheet"),
        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        HouseSheetTitle(stringResource(R.string.portfolio_data_details))
        // DU-0: the sheet's facts render as SheetFact rows
        // (vocabulary v2) — same shape as the InfoRow rows they
        // replace, so every pinned string below is unchanged.
        HouseInfoRow(stringResource(R.string.portfolio_account), accountShort)
        HouseInfoRow(stringResource(R.string.portfolio_networks_checked), networksChecked.toString())
        HouseInfoRow(stringResource(R.string.portfolio_assets_listed), assetsListed.toString())
        HouseInfoRow(
            stringResource(R.string.common_total),
            totalBasisText ?: stringResource(R.string.portfolio_tracked_token_value),
        )
        if (allocationRows.isNotEmpty()) {
            HouseSectionLabel(stringResource(R.string.portfolio_by_network))
            allocationRows.forEach { (label, value) -> HouseInfoRow(label, value) }
        }
        HouseInfoRow(stringResource(R.string.portfolio_balances), balancesText)
        HouseInfoRow(
            stringResource(R.string.portfolio_transactions),
            if (pendingCount > 0) {
                pluralStringResource(R.plurals.portfolio_pending_count, pendingCount, pendingCount)
            } else {
                stringResource(R.string.portfolio_none_pending)
            },
        )
        HouseInfoRow(stringResource(R.string.portfolio_network_fees), feesText)
        Text(
            stringResource(R.string.portfolio_fees_band_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HouseInfoRow(stringResource(R.string.common_token_approvals), approvalsText)
        Text(
            stringResource(R.string.portfolio_approvals_scope_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HouseSectionLabel(stringResource(R.string.portfolio_value_change))
        Text(
            stringResource(R.string.portfolio_value_change_note),
            style = MaterialTheme.typography.bodyMedium,
        )
        HouseSectionLabel(stringResource(R.string.portfolio_exclusions))
        Text(
            stringResource(R.string.portfolio_exclusions_note),
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(Spacing.sm))
    }
}

/**
 * The Assets | Collectibles segmented control (U10) — the
 * token-page treatment: one surfaceVariant track, the active
 * option as a primary pill. Content-sized (not full-width) so the
 * Assets count and actions can share its row.
 */
/**
 * VU3: the allocation donut's palette — rank slots for the real
 * slices; Other takes the muted grey. Hues are chosen to stay
 * distinguishable in both themes at small arc sizes.
 */
// DSGN-039: palette values live in Theme (AllocationColors), identical.
private val AllocationPalette: List<Color>
    get() = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette

private fun allocationColor(slice: com.chameleonsi.wallet.ui.AllocationPolicy.Slice): Color =
    if (slice.isOther || slice.colorIndex !in AllocationPalette.indices) {
        com.chameleonsi.wallet.ui.theme.SemanticColors.Muted
    } else {
        AllocationPalette[slice.colorIndex]
    }

/**
 * VU3 (U19): the allocation sheet — the portfolio's mix as a
 * donut over the user's OWN priced holdings only
 * (AllocationPolicy). The centre and the legend carry the
 * figures; under S1 every figure masks whole (the U12 share
 * precedent) while the arcs — a chart, like the token page's —
 * stay drawn. Holdings without a price are excluded by the
 * policy and the exclusion is stated on the view, never
 * silently renormalised away. Extracted from PortfolioScreen
 * so it is capture-testable with a fixture result (the
 * DataDetailsContent precedent).
 */
@Composable
fun AllocationSheetContent(
    result: com.chameleonsi.wallet.ui.AllocationPolicy.Result,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    // BH-018: hide/show from inside the sheet too.
    onToggleHide: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth().houseSheetPadding(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                HouseSheetTitle(stringResource(R.string.portfolio_allocation))
            }
            if (onToggleHide != null) {
                HouseIconButton(
                    icon = if (hideBalances) AppIcons.EyeOffOutline else AppIcons.Eye,
                    contentDescription = if (hideBalances) {
                        "Show balances"
                    } else {
                        "Hide balances"
                    },
                    testTag = "allocation-hide-toggle",
                    onClick = onToggleHide,
                )
            }
        }
        Spacer(Modifier.height(Spacing.xs))
        Text(stringResource(R.string.portfolio_share_of_your_priced_holdings),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.xl))
        if (result.slices.isEmpty()) {
            Text(stringResource(R.string.portfolio_nothing_priced_to_show_yet),
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                androidx.compose.foundation.Canvas(
                    modifier = Modifier.size(180.dp).testTag("allocation-donut"),
                ) {
                    val stroke = 26.dp.toPx()
                    val inset = stroke / 2
                    val arcSize = androidx.compose.ui.geometry.Size(
                        size.width - stroke, size.height - stroke,
                    )
                    val topLeft = Offset(inset, inset)
                    var start = -90f
                    result.slices.forEach { slice ->
                        val sweep = slice.share.toFloat() * 360f
                        // A hairline gap separates slices when
                        // there is more than one; a lone slice
                        // keeps the full ring.
                        val gap = if (result.slices.size > 1) 2f else 0f
                        drawArc(
                            color = allocationColor(slice),
                            startAngle = start + gap / 2,
                            sweepAngle = (sweep - gap).coerceAtLeast(0f),
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
                        )
                        start += sweep
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (hideBalances) {
                            com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                        } else {
                            com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                                result.pricedTotalUsd, fiatDisplay.currency, fiatDisplay.rate,
                            )
                        },
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(stringResource(R.string.portfolio_priced_total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.xl))
            result.slices.forEach { slice ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.xs),
                ) {
                    Box(
                        modifier = Modifier.size(10.dp)
                            .clip(CircleShape)
                            .background(allocationColor(slice)),
                    )
                    Spacer(Modifier.width(Spacing.md))
                    Text(
                        if (slice.isOther) {
                            stringResource(R.string.portfolio_other_count, slice.memberCount)
                        } else {
                            slice.label
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        if (hideBalances) {
                            com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                        } else {
                            com.chameleonsi.wallet.ui.AllocationPolicy.sharePercentText(slice.share)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(Modifier.width(Spacing.md))
                    Text(
                        if (hideBalances) {
                            com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                        } else {
                            com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                                slice.valueUsd, fiatDisplay.currency, fiatDisplay.rate,
                            )
                        },
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                        ),
                    )
                }
            }
        }
        if (result.unpricedCount > 0) {
            Spacer(Modifier.height(Spacing.md))
            Text(
                pluralStringResource(
                    R.plurals.portfolio_unpriced_holdings,
                    result.unpricedCount, result.unpricedCount,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 0.10.44 rerun item 6: the homepage list ended in a
 * partial last row (101px of a 179px row at the reference
 * geometry) — six uniform rows plus a clipped seventh
 * read as a cropped card. The fix is exact fill: when
 * more rows exist than fit, the remainder of the list
 * viewport is shared evenly over the rows that fit, so
 * the last visible row is whole and flush with the list
 * bottom at every width/font scale, with no dead band
 * and no hidden-row ambiguity. Returns the extra dp to
 * add to each row's minimum height, or 0 when every row
 * already fits, fewer than two rows fit (stretching one
 * row to fill the screen would be grotesque), the
 * viewport is unbounded, or the share would exceed half
 * a pitch (the natural sliver stays as the scroll cue
 * in that extreme case).
 */
internal fun homeRowStretchDp(
    viewportDp: Float,
    pitchDp: Float,
    rowCount: Int,
    topPadDp: Float,
): Float {
    if (!viewportDp.isFinite() || pitchDp <= 0f) return 0f
    val usable = viewportDp - topPadDp
    if (usable <= 0f) return 0f
    val fit = kotlin.math.floor(usable / pitchDp).toInt()
    if (fit < 2 || rowCount <= fit) return 0f
    val remainder = usable - fit * pitchDp
    val extra = remainder / fit
    return if (extra > pitchDp / 2f) 0f else extra
}

@Composable
fun PortfolioSegmentControl(
    segment: PortfolioSegment,
    onSegment: (PortfolioSegment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHapticPerformer()
    // selectableGroup: the two tabs are one tab group in
    // the hierarchy (collection info), each tab carrying
    // its own Selected state via selectable() below.
    Row(modifier = modifier.selectableGroup().testTag("home-tabs")) {
        HomeUnderlineTab(
            label = stringResource(R.string.home_tokens),
            selected = segment == PortfolioSegment.ASSETS,
            testTag = "home-tab-tokens",
            modifier = Modifier.weight(1f),
        ) {
            haptics.perform(Haptics.Action.SEGMENT)
            onSegment(PortfolioSegment.ASSETS)
        }
        HomeUnderlineTab(
            label = stringResource(R.string.nav_nfts),
            selected = segment == PortfolioSegment.COLLECTIBLES,
            testTag = "home-tab-nfts",
            modifier = Modifier.weight(1f),
        ) {
            haptics.perform(Haptics.Action.SEGMENT)
            onSegment(PortfolioSegment.COLLECTIBLES)
        }
    }
}

@Composable
private fun HomeUnderlineTab(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val tabInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val tabPressed by tabInteraction.collectIsPressedAsState()
    // VH-501: per-theme pressed ground; pressed ink is
    // onSurface (inactive grey on the pressed ground
    // measured 3.53/3.69:1 in Light/Dark).
    val pressedGround = com.chameleonsi.wallet.ui.theme.homePressedColor()
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .heightIn(min = SizeTokens.TouchTarget)
            .background(if (tabPressed) pressedGround
                else androidx.compose.ui.graphics.Color.Transparent)
            // 0.10.44 rerun S4: selectable() is the one
            // modifier that puts Selected + Role.Tab +
            // OnClick on a single semantics node, which
            // is what the accessibility delegate maps to
            // AccessibilityNodeInfo.isSelected. The old
            // semantics{selected} + clickable(role=Tab)
            // pair read selected=None/False for every
            // tab in the live hierarchy. The interaction
            // source + null indication keep the pressed
            // ground above exactly as before.
            .selectable(
                selected = selected,
                interactionSource = tabInteraction,
                indication = null,
                role = Role.Tab,
            ) { onClick() }
            .testTag(testTag)
            .padding(top = Spacing.xs),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleMedium,
            color = if (selected || tabPressed) {
                MaterialTheme.colorScheme.onSurface
            } else {
                segmentInactiveColor()
            },
            maxLines = 1,
            softWrap = false,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Start,
        )
        Spacer(Modifier.height(Spacing.xs))
        Box(
            modifier = Modifier.fillMaxWidth().height(SizeTokens.RingStroke)
                .background(
                    if (selected) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.outlineVariant,
                ),
        )
    }
}

/** Keep the identity and value columns stable while prices refresh. The
 * quantity and daily change can break between figures, never at a fixed height.
 *
 * Safety rules carried from the pre-the external model EVM-row doc (batch-1 review —
 * decision record, do not delete): the fiat holding value is `—` when
 * unpriced, never 0; the fiat value and the quantity mask under
 * hide-balances, while the 24h price-change pill is the unit-price
 * change (not the holding's gain) and stays visible under masking like
 * all market data; the network and any same-name contract
 * disambiguator stay visible in the metadata alongside the public
 * unit price. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun androidx.compose.foundation.layout.RowScope.HomeAssetFigures(
    symbol: String,
    metadata: String,
    fiat: String,
    quantity: String?,
    change: java.math.BigDecimal?,
    // Accessibility: metadata with any subscript zero-count
    // price spelled out in full; null = speak metadata as-is.
    metadataSpoken: String? = null,
) {
    // Anatomy integration (Batch C VH-520/703): identity is
    // floored, figures take the squeeze. At 320dp the old
    // fixed 168dp figures cap crushed identity to ~56dp
    // (NEAR title 1.9dp in the matrix drive); rowColumns
    // caps figures at 45% of the row so identity keeps its
    // 96dp floor. At 411dp the cap is 170dp, so the 168dp
    // token still governs and nothing moves.
    val rowColumns = com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.rowColumns(
        rowWidthDp = minOf(
            androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp,
            com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy.CONTENT_MAX_WIDTH_DP,
        ) - 32,
        discDp = 44,
        gapDp = 12,
    )
    Spacer(Modifier.width(Spacing.md))
    Column(
        Modifier.weight(1f).align(Alignment.Top)
            .widthIn(min = rowColumns.identityDp.dp),
    ) {
        Text(
            symbol,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            metadata,
            // VA-20: metadata carries the unit price —
            // tabular figures so prices align row to row.
            style = MaterialTheme.typography.bodySmall.asFigures(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            // Anatomy package (VH-102): ONE row species,
            // pitch 69.1. Metadata is one line; the trust
            // fact (chain / disambiguator) is ordered first
            // at the call sites so ellipsis eats the price,
            // never the chain. The old 2-line box was the
            // tall 80.8dp species beside 72dp rows.
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = if (metadataSpoken != null && metadataSpoken != metadata) {
                Modifier.semantics { contentDescription = metadataSpoken }
            } else {
                Modifier
            },
        )
    }
    Spacer(Modifier.width(Spacing.sm))
    // COMPLETE-TEST (ChameleonSI phone verdict): figures wrap
    // content at the right edge (0.10.5 anatomy). The
    // weight(1f, fill=false) column sat after the weighted
    // identity column, so values started mid-screen with an
    // empty right half — the broken homepage.
    Column(
        // Anatomy (VH-107/703): reserved amount column,
        // capped — a long quantity ellipsises inside its
        // column instead of crushing identity to 1.9dp
        // (320dp) or wrapping the change pill to a second
        // line (the tall row species).
        modifier = Modifier.align(Alignment.Top)
            .widthIn(
                max = minOf(
                    SizeTokens.HomeFiguresMaxWidth,
                    rowColumns.amountDp.dp,
                ),
            ),
        horizontalAlignment = Alignment.End,
    ) {
        Text(
            fiat,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            // Figures-first (batch-1 review): the money figure
            // outranks the symbol — titleMedium SemiBold mono.
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            ),
            textAlign = TextAlign.End,
        )
        // FIX-ALL BH-023: reserve the quantity line so
        // held and zero rows are the same height.
        Box(
            modifier = Modifier.heightIn(min = SizeTokens.BadgeDisc),
            contentAlignment = Alignment.CenterEnd,
        ) {
        if (quantity != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    quantity,
                    // VA-20: quantity is money — tabular.
                    style = MaterialTheme.typography.bodySmall.asFigures(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                change?.let { ChangePill(it) }
            }
        }
        }
    }
}

/**
 * One EVM asset row on the portfolio. The network and any same-name
 * contract disambiguator stay visible alongside the public unit price.
 *
 * V2: the amount and the fiat value tween between refreshes
 * (rememberAnimatedValue, subject = this asset) and are
 * formatted per frame by the same formatters, so the settled
 * row is byte-identical to the pre-V2 row. The pill is a
 * sourced market figure with its own cadence and does not
 * tween.
 */
/**
 * RECHECK2 unified multichain coin row: one row, combined
 * amount + fiat, chain-count indicator. Tap opens the
 * per-chain breakdown (highest holding at top).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun UnifiedRowContent(
    group: com.chameleonsi.wallet.ui.AssetFamily.Unified,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    // Item 6 exact fill: the home list may raise the row
    // floor so whole rows fill its viewport (see
    // homeRowStretchDp); fixtures keep the token floor.
    rowMinHeight: Dp = SizeTokens.ThumbRowHeight,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val primary = group.primary
    val priceText = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceText(
        group.price, fiatDisplay.currency, fiatDisplay.rate,
    )
    val priceSpoken = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceSpoken(
        group.price, fiatDisplay.currency, fiatDisplay.rate,
    )
    val hideTokenLabel = stringResource(R.string.portfolio_hide_token)
    Row(
        modifier = Modifier.fillMaxWidth()
            // Batch 8 a11y: one TalkBack stop per row,
            // announced as a button; long-press hide is a
            // named action, not a silent gesture.
            .combinedClickable(
                indication = androidx.compose.material3.ripple(color = com.chameleonsi.wallet.ui.theme.homePressedColor()),
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) {
                    hideTokenLabel
                } else {
                    null
                },
                role = Role.Button,
            )
            .semantics(mergeDescendants = true) {}
            .heightIn(min = rowMinHeight)
            .padding(vertical = Spacing.sm)
            .testTag("unified-row-" + group.symbol),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 0.10.63: unified = multi-chain, so no primary-chain
        // badge (it named one chain for a combined row);
        // plain TokenIcon like the GlobalSearch family row.
        val homeIcon = com.chameleonsi.wallet.ui.AssetFamily
            .iconIdentityForFamily(group.familyId)
        TokenIcon(
            homeIcon?.symbol ?: group.symbol,
            homeIcon?.chainId ?: primary.chainId,
            homeIcon?.contract,
        )
        HomeAssetFigures(
            symbol = group.symbol,
            // Price first, then the family chain count; an
            // incomplete total says so instead of posing as
            // the whole (batch 2 honesty).
            // FIX-ALL BH-608: same anatomy every row —
            // price or "—", then chain count.
            metadata = com.chameleonsi.wallet.ui.HomeTotalPolicy.rowMetadata(
                priceText,
                pluralStringResource(
                    R.plurals.portfolio_chains_count, group.chainCount, group.chainCount,
                ),
            ),
            metadataSpoken = listOfNotNull(
                priceSpoken,
                pluralStringResource(
                    R.plurals.portfolio_chains_count, group.chainCount, group.chainCount,
                ),
                // Batch7: spoken row must carry the same
                // incompleteness the visible "Partial" chip
                // states — it was silently omitted.
                if (!group.pricedComplete && group.heldCount > 0 && !hideBalances) {
                    stringResource(R.string.family_total_incomplete_spoken)
                } else {
                    null
                },
            ).joinToString(" · "),
            fiat = if (hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK
            } else {
                group.totalUsd?.let {
                    
                    com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                        it, fiatDisplay.currency, fiatDisplay.rate,
                    )
                } ?: "—"
            },
            quantity = if (group.totalAmount.signum() > 0 || hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    formatTokenAmount(
                        group.totalAmount.movePointRight(18).toBigInteger(),
                        18, group.symbol,
                    ),
                    hideBalances,
                )
            } else {
                null
            },
            change = primary.evm?.changeH24 ?: primary.nonEvm?.changeH24,
        )
    }
}

/**
 * Mega token-chart: the unified page's chart section — the
 * EVM token page's chart anatomy (scrub line/candles, range
 * segment, skeleton, too-new/failed/empty states) driven by
 * the primary member's own market loader, so every token
 * tap lands on the same anatomy. The chart names its member
 * chain only through the member list below; the series is
 * the coin's market series, identical whichever member
 * page the user opens next (snapshot cache makes that open
 * instant). Live-refreshes on the shared interval.
 */
@Composable
private fun UnifiedChartSection(
    vm: WalletViewModel,
    group: com.chameleonsi.wallet.ui.AssetFamily.Unified,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    onScrubPrice: ((java.math.BigDecimal?) -> Unit)? = null,
    // fixall Batch B BH-506: report range+series so the
    // header % above can follow the selected range.
    onRangePoints: ((com.chameleonsi.wallet.market.ChartRange,
        List<com.chameleonsi.wallet.market.ChartPoint>) -> Unit)? = null,
    // Fix1224 P3 (row 7): hoist the loaded market state so
    // the host renders Low/High + Market from the same load
    // (zero new network).
    onMarketUi: ((com.chameleonsi.wallet.ui.AssetMarketUi?) -> Unit)? = null,
) {
    // Fix1224 P3 (R6): chart/market describe the chain the
    // pills act on (canonical when the top holding is dust).
    val member = com.chameleonsi.wallet.ui.FamilyActionPolicy
        .actionMember(group)
    val evmRow = member.evm
        ?: com.chameleonsi.wallet.ui.AssetFamily.defFor(member)
            ?.takeIf { it.isEvm }
            ?.let { com.chameleonsi.wallet.ui.AssetFamily.zeroRow(it) }
    // Absent non-EVM canonical has no zero row: chart falls
    // back to the primary present member for loading only
    // (pills keep the action member; named in readJ 2.2).
    val chartMember = if (evmRow == null && member.nonEvm == null) {
        group.primary
    } else {
        member
    }
    val nonEvm = chartMember.nonEvm
    val chartEvmRow = evmRow ?: chartMember.evm
    val market by vm.market.collectAsState()
    val splMarket by vm.splMarket.collectAsState()
    val nativeMarket by vm.nativeMarket.collectAsState()
    val ui = when {
        chartEvmRow != null -> market?.takeIf {
            it.assetKey ==
                "${chartEvmRow.chain.chainId}:${chartEvmRow.contract?.lowercase() ?: "native"}"
        }
        nonEvm?.kind == "SPL" && nonEvm.mint != null ->
            splMarket?.takeIf { it.assetKey == "solana:${nonEvm.mint}" }
        nonEvm != null ->
            nativeMarket?.takeIf { it.assetKey == "native:${nonEvm.kind}" }
        else -> null
    }
    val range = ui?.range ?: com.chameleonsi.wallet.market.ChartRange.H24
    fun load(r: com.chameleonsi.wallet.market.ChartRange) {
        when {
            chartEvmRow != null -> vm.loadMarket(chartEvmRow, r)
            nonEvm?.kind == "SPL" && nonEvm.mint != null ->
                vm.loadSplMarket(nonEvm.mint, r, nonEvm.usdPrice)
            nonEvm != null -> vm.loadNativeMarket(nonEvm.kind, r, nonEvm.usdPrice)
        }
    }
    val memberKey = chartMember.memberKey
    LaunchedEffect(memberKey) { load(com.chameleonsi.wallet.market.ChartRange.H24) }
    val liveRange by androidx.compose.runtime.rememberUpdatedState(range)
    LaunchedEffect(memberKey) {
        while (true) {
            kotlinx.coroutines.delay(
                com.chameleonsi.wallet.market.LiveChartPolicy.REFRESH_INTERVAL_MILLIS,
            )
            load(liveRange)
        }
    }
    val points = ui?.points ?: emptyList()
    val candles = ui?.candles ?: emptyList()
    val loading = ui?.loading ?: true
    // Fix1226 B: header range-change sees the same
    // effective series the chart draws (candles-only
    // included), not raw points alone.
    val effectivePoints = com.chameleonsi.wallet.ui
        .TokenChartSeriesPolicy.effectivePoints(points, candles)
    LaunchedEffect(range, effectivePoints) {
        onRangePoints?.invoke(range, effectivePoints)
    }
    LaunchedEffect(ui) { onMarketUi?.invoke(ui) }
    val chartStyle by vm.chartStyle.collectAsState()
    var candleMode by remember(memberKey, chartStyle) {
        mutableStateOf(chartStyle == com.chameleonsi.wallet.ui.ChartStyle.CANDLES)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        // Fix1226 B: candles-only is a series too (CELO
        // 30D held candles, no points); controls below
        // render unconditionally so an empty range can
        // never trap the user without pills.
        if (com.chameleonsi.wallet.ui.TokenChartSeriesPolicy
                .hasSeries(points, candles)
        ) {
            ScrubbableChart(
                points = com.chameleonsi.wallet.ui.TokenChartSeriesPolicy
                    .effectivePoints(points, candles),
                candles = candles,
                showCandles = candleMode && candles.size >= 2,
                range = range,
                fiatCurrency = fiatDisplay.currency,
                fxRate = fiatDisplay.rate,
                accentColor = chartEvmRow?.let {
                    com.chameleonsi.wallet.ui.TokenAccentPolicy.accentFor(
                        it.chain.chainId, it.contract,
                    )
                } ?: nonEvm?.let {
                    com.chameleonsi.wallet.ui.TokenAccentPolicy
                        .accentForKind(it.kind)
                },
                coarseSeries = ui?.chartIsFallback == true,
                onScrubPrice = onScrubPrice,
                livePrice = group.price,
            )
        } else if (loading) {
            SkeletonChart()
        } else {
            HouseStateBlock(
                compact = true,
                heading = stringResource(
                    when {
                        ui?.chartTooNew == true ->
                            R.string.portfolio_chart_too_new
                        ui?.chartFailed == true ->
                            R.string.portfolio_chart_didnt_load
                        else -> R.string.portfolio_no_chart_data
                    },
                ),
                detail = if (ui?.chartTooNew == true) {
                    stringResource(R.string.portfolio_chart_too_new_detail)
                } else {
                    null
                },
                actionLabel = if (ui?.chartFailed == true) {
                    stringResource(R.string.common_retry)
                } else {
                    null
                },
                actionTestTag = "unified-chart-retry",
                onAction = if (ui?.chartFailed == true) {
                    { load(range) }
                } else {
                    null
                },
                modifier = Modifier.testTag("unified-chart-empty"),
            )
        }
        // Fix1226 B: range pills never vanish — an empty
        // or failed range is exactly when the user needs
        // them to leave it (CELO 30D / APT 7D trap).
        TokenChartControls(
            range = range,
            onRange = { load(it) },
            candlesAvailable = candles.size >= 2,
            candleMode = candleMode,
            onToggleCandles = { candleMode = !candleMode },
            tags = TokenChartTags(
                range = "unified-chart-range-segment",
                mode = "unified-chart-mode-segment",
            ),
        )
    }
}

/**
 * RECHECK2 unified coin detail: combined header, then each
 * chain's holding as its own row, highest fiat holding at
 * top. Zero-balance chains show normally. Tapping a chain
 * opens that chain's token page — Send/Receive/Swap there
 * act on that chain only, never an ambiguous chain.
 */
@Composable
fun UnifiedTokenScreen(
    vm: WalletViewModel,
    group: com.chameleonsi.wallet.ui.AssetFamily.Unified,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    onBack: () -> Unit,
    onMember: (com.chameleonsi.wallet.ui.AssetFamily.Member) -> Unit,
    // Batch 2: direct actions on the highest held member;
    // any other chain is one tap into its own page.
    onSendMember: ((com.chameleonsi.wallet.ui.AssetFamily.Member) -> Unit)? = null,
    onReceiveMember: ((com.chameleonsi.wallet.ui.AssetFamily.Member) -> Unit)? = null,
    onSwapMember: ((com.chameleonsi.wallet.ui.AssetFamily.Member) -> Unit)? = null,
) {
    // SA-01 batch 7: for the share label inside let{}.
    val unifiedContext = androidx.compose.ui.platform.LocalContext.current
    var showIdentity by remember(group.familyId) { mutableStateOf(false) }
    var showMore by remember(group.familyId) { mutableStateOf(false) }
    var moreHidden by remember(group.familyId) { mutableStateOf(false) }
    var showSwapUnavailable by remember(group.familyId) { mutableStateOf(false) }
    var unifiedMarketUi by remember(group.familyId) {
        mutableStateOf<com.chameleonsi.wallet.ui.AssetMarketUi?>(null)
    }
    // Fix1224 P3 (R6): pills/chart act on the canonical
    // member when the top holding is dust.
    val actionMember = com.chameleonsi.wallet.ui.FamilyActionPolicy
        .actionMember(group)
    // 26 Dec unified parity: details/Supply/About/Activity
    // like the EVM host, from the CANONICAL member (never
    // a wrapped/bridged variant's coin page).
    val canonicalMember = group.sortedMembers.firstOrNull {
        it.variant ==
            com.chameleonsi.wallet.ui.AssetFamily.Variant.CANONICAL &&
            it.present
    } ?: group.sortedMembers.firstOrNull {
        it.variant ==
            com.chameleonsi.wallet.ui.AssetFamily.Variant.CANONICAL
    } ?: actionMember
    val unifiedDetailsKey = when {
        canonicalMember.evm != null ->
            "${canonicalMember.evm.chain.chainId}:" +
                (canonicalMember.evm.contract?.lowercase() ?: "native")
        canonicalMember.nonEvm?.kind == "SPL" ->
            "solana:${canonicalMember.nonEvm.mint}"
        canonicalMember.nonEvm != null ->
            "native:${canonicalMember.nonEvm.kind}"
        else -> "family:${group.familyId}"
    }
    val unifiedDetailsState by vm.tokenDetails.collectAsState()
    LaunchedEffect(unifiedDetailsKey) {
        when {
            canonicalMember.evm != null ->
                vm.loadEvmTokenDetails(canonicalMember.evm)
            canonicalMember.nonEvm?.kind == "SPL" ->
                canonicalMember.nonEvm.mint?.let {
                    vm.loadSplTokenDetails(it)
                }
            canonicalMember.nonEvm != null ->
                vm.loadNativeTokenDetails(canonicalMember.nonEvm.kind)
        }
    }
    val unifiedDetails = unifiedDetailsState
        ?.takeIf { it.assetKey == unifiedDetailsKey }?.details
    // Fix1226 B: unified parity — Holders/Security from
    // the canonical member, same loaders as its own page
    // (static audit: holders count + Security absent on
    // unified). Native canonical has no contract/mint
    // signals; its Supply rows stand alone, as on the
    // native page.
    val unifiedSecurityState by vm.tokenSecurity.collectAsState()
    val unifiedSplSecurityState by vm.splSecurity.collectAsState()
    LaunchedEffect(unifiedDetailsKey) {
        when {
            canonicalMember.evm?.contract != null ->
                vm.loadTokenSecurity(canonicalMember.evm)
            canonicalMember.nonEvm?.kind == "SPL" ->
                canonicalMember.nonEvm.mint?.let {
                    vm.loadSplSecurity(it)
                }
        }
    }
    val unifiedSecurity = when {
        canonicalMember.evm?.contract != null ->
            unifiedSecurityState?.takeIf {
                it.assetKey == unifiedDetailsKey
            }
        canonicalMember.nonEvm?.kind == "SPL" ->
            unifiedSplSecurityState?.takeIf {
                it.assetKey == canonicalMember.nonEvm.mint
            }
        else -> null
    }
    var unifiedBrowserPage by remember(group.familyId) {
        mutableStateOf<Pair<String, String>?>(null)
    }
    unifiedBrowserPage?.let { (title, url) ->
        InAppBrowserScreen(
            title = title,
            url = url,
            viewOnlyNote = null,
            onBack = { unifiedBrowserPage = null },
        )
        return
    }
    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = SizeTokens.PageMargin),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HouseIconButton(
                icon = AppIcons.ChevronLeftOutline,
                contentDescription = stringResource(R.string.common_portfolio),
                onClick = onBack,
            )
            Spacer(Modifier.width(Spacing.xs))
            TokenIdentityRow(
                name = group.name.ifBlank { group.symbol },
                symbol = group.symbol,
                chipText = pluralStringResource(
                    R.plurals.portfolio_chains_count,
                    group.chainCount, group.chainCount,
                ),
                chipChainId = null,
                statusText = null,
                statusColor = null,
                onTap = { showIdentity = true },
                tags = TokenIdentityTags(
                    row = "unified-detail-identity",
                    chip = "unified-detail-chains",
                ),
                modifier = Modifier.weight(1f),
            ) {
                val detailIcon = com.chameleonsi.wallet.ui.AssetFamily
                    .iconIdentityForFamily(group.familyId)
                TokenIcon(
                    detailIcon?.symbol ?: group.symbol,
                    detailIcon?.chainId ?: group.primary.chainId,
                    detailIcon?.contract,
                    iconSize = SizeTokens.TouchTarget,
                )
            }
        }
        if (showIdentity) {
            HouseSheet(onDismissRequest = { showIdentity = false }) {
                Column(
                    modifier = Modifier.houseSheetPadding()
                        .testTag("unified-identity-sheet"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    HouseSheetTitle(group.name.ifBlank { group.symbol })
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        group.symbol + " · " + pluralStringResource(
                            R.plurals.portfolio_chains_count,
                            group.chainCount, group.chainCount,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
            }
        }
        var unifiedScrubPrice by remember(group.familyId) {
            mutableStateOf<java.math.BigDecimal?>(null)
        }
        val primaryChange = group.primary.evm?.changeH24
            ?: group.primary.nonEvm?.changeH24
        var unifiedRange by remember(group.familyId) {
            mutableStateOf(com.chameleonsi.wallet.market.ChartRange.H24)
        }
        var unifiedPoints by remember(group.familyId) {
            mutableStateOf<List<com.chameleonsi.wallet.market.ChartPoint>>(
                emptyList(),
            )
        }
        val unifiedHeroPrice = com.chameleonsi.wallet.ui
            .NativeHeroPolicy.price(
                group.price, unifiedDetails?.currentPriceUsd,
                unifiedMarketUi?.referencePrice, unifiedPoints,
                unifiedMarketUi?.candles ?: emptyList(),
            )
        val headlinePrice = com.chameleonsi.wallet.ui.ScrubPricePolicy
            .headlinePrice(unifiedScrubPrice, unifiedHeroPrice)
        val priceText = headlinePrice?.let {
            formatTokenUnitPrice(it, fiatDisplay.currency, fiatDisplay.rate)
        }
        val unifiedRangeChange = com.chameleonsi.wallet.market
            .RangeStatsPolicy.rangeChangePct(
                unifiedPoints, unifiedRange, primaryChange,
            )
        // Fix1224 P3 (row 7): Low/High + freshness from the
        // already-loaded market state (zero new network),
        // same formatter as the hero (sub-$1 4dp, R3).
        val unifiedExtremes = com.chameleonsi.wallet.market
            .RangeStatsPolicy.extremes(
                unifiedPoints, unifiedMarketUi?.candles ?: emptyList(),
                livePrice = unifiedHeroPrice,
            )
        val unifiedLowHigh = unifiedExtremes?.let { extremes ->
            com.chameleonsi.wallet.ui.MoneyScreensPolicy.lowLabel(
                formatTokenUnitPrice(
                    extremes.low, fiatDisplay.currency, fiatDisplay.rate,
                ),
            ) + "  " + com.chameleonsi.wallet.ui.MoneyScreensPolicy.highLabel(
                formatTokenUnitPrice(
                    extremes.high, fiatDisplay.currency, fiatDisplay.rate,
                ),
            )
        }
        if (priceText != null || primaryChange != null) {
            TokenPriceHero(
                priceText = priceText,
                priceSpoken = headlinePrice?.let {
                    com.chameleonsi.wallet.ui.FiatMoney.spokenPrice(
                        it, fiatDisplay.currency, fiatDisplay.rate,
                    )
                },
                change = unifiedRangeChange ?: primaryChange,
                rangeLabel = (unifiedRangeChange ?: primaryChange)?.let {
                    com.chameleonsi.wallet.market.RangeStatsPolicy
                        .rangeChangeLabel(
                            unifiedRange, unifiedRangeChange != null,
                        )
                },
                lowHighText = null, // chart row is the one Low/High
                freshnessText = null, // 25 Dec: no Stale line
                testTag = "unified-detail-price",
            )
        } else if (unifiedMarketUi?.loading == false) {
            // token085 audit: unified hero never vanishes —
            // same no-price state as EVM/SPL/native hosts.
            HouseStateBlock(
                compact = true,
                heading = stringResource(
                    R.string.portfolio_no_reliable_price,
                ),
                modifier = Modifier.testTag("unified-price-no-data"),
            )
        } else {
            SkeletonHeroValue()
        }
        UnifiedChartSection(
            vm = vm, group = group, fiatDisplay = fiatDisplay,
            onScrubPrice = { unifiedScrubPrice = it },
            onRangePoints = { r, pts ->
                unifiedRange = r; unifiedPoints = pts
            },
            onMarketUi = { unifiedMarketUi = it },
        )
        // Fix1224 P3 (row 7): four pills unconditional. Swap:
        // EVM/SOL/TON route to the host; other non-EVM kinds
        // open the honest unavailable sheet (no venue
        // evidenced in SwapCatalogue/CrossSwap for them) —
        // never a dead pill, never a fake quote. The old
        // action-chain text line is deleted (CELO has none;
        // chain identity is the first Across row + chip).
        TokenActionPills(
            onSend = { onSendMember?.invoke(actionMember) },
            onSwap = {
                val kind = actionMember.nonEvm?.kind
                if (actionMember.evm != null || kind == "SOL" ||
                    kind == "TON" ||
                    com.chameleonsi.wallet.ui.AssetFamily
                        .defFor(actionMember)?.isEvm == true
                ) {
                    onSwapMember?.invoke(actionMember)
                } else {
                    showSwapUnavailable = true
                }
            },
            onReceive = { onReceiveMember?.invoke(actionMember) },
            onMore = { showMore = true },
            tags = TokenPillTags(
                send = "unified-detail-send",
                swap = "unified-detail-swap",
                receive = "unified-detail-receive",
                more = "unified-detail-more",
            ),
        )
        if (showSwapUnavailable) {
            HouseSheet(onDismissRequest = { showSwapUnavailable = false }) {
                Column(
                    modifier = Modifier.houseSheetPadding()
                        .testTag("unified-swap-unavailable-sheet"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    HouseSheetTitle(group.name.ifBlank { group.symbol })
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        stringResource(
                            R.string.swap_unavailable_for_token, group.symbol,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(Spacing.sm))
                }
            }
        }
        if (showMore) {
            HouseSheet(onDismissRequest = { showMore = false }) {
                Column(
                    modifier = Modifier.houseSheetPadding()
                        .testTag("unified-more-sheet"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    HouseSheetTitle(group.name.ifBlank { group.symbol })
                    Spacer(Modifier.height(Spacing.sm))
                    // Omit-if-dead: no See-all-activity host
                    // callback here, so that row is omitted.
                    com.chameleonsi.wallet.ui.TokenMorePolicy.actions(
                        hasContract = false,
                        hasExplorer = false,
                        canSetPortfolioHidden = true,
                        portfolioHidden = moreHidden,
                        canRemoveCustomToken = false,
                    ).filter {
                        it != com.chameleonsi.wallet.ui.TokenMorePolicy
                            .Action.SEE_ALL_ACTIVITY
                    }.forEach { action ->
                        com.chameleonsi.wallet.ui.HouseRow(
                            title = action.title,
                            testTag = "unified-more-" +
                                action.name.lowercase(),
                            onClick = {
                                when (action) {
                                    com.chameleonsi.wallet.ui.TokenMorePolicy
                                        .Action.TOKEN_DETAILS -> {
                                        showMore = false
                                        showIdentity = true
                                    }
                                    com.chameleonsi.wallet.ui.TokenMorePolicy
                                        .Action.HIDE_FROM_PORTFOLIO -> {
                                        vm.hideHomeRow(group.hideKey)
                                        moreHidden = true
                                    }
                                    com.chameleonsi.wallet.ui.TokenMorePolicy
                                        .Action.SHOW_IN_PORTFOLIO -> {
                                        vm.unhideHomeRow(group.hideKey)
                                        moreHidden = false
                                    }
                                    else -> showMore = false
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(Spacing.sm))
                }
            }
        }
        // Amount-first position (CELO order; was fiat-first).
        TokenPositionPanel(
            amountText = com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                formatTokenAmount(
                    group.totalAmount.movePointRight(18).toBigInteger(),
                    18, group.symbol,
                ),
                hideBalances,
            ),
            fiatText = if (hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK
            } else {
                "≈ " + (group.totalUsd?.let {
                    com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                        it, fiatDisplay.currency, fiatDisplay.rate,
                    )
                } ?: "—")
            },
            accountScope = null,
            shareText = null,
            tags = TokenPositionTags(
                panel = "unified-detail-position",
                amount = "unified-detail-amount",
                fiat = "unified-detail-total",
            ),
            // token085: compact zero row, CELO/OSMO parity
            // (MNT stacked label/amount/fiat at zero).
            zeroAmountText = if (
                group.totalAmount.signum() == 0 && !hideBalances
            ) {
                "0 ${group.symbol}"
            } else {
                null
            },
        ) {
            if (!group.pricedComplete && group.heldCount > 0 && !hideBalances) {
                Text(
                    stringResource(
                        R.string.portfolio_some_holdings_aren_t_priced_the_total_counts_priced_holdings,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("unified-detail-incomplete"),
                )
            }
            if (group.hasBridgedHeld && group.hasCanonicalHeld && !hideBalances) {
                group.bridgedUsd?.let { bridged ->
                    Text(
                        stringResource(R.string.family_bridged) + " · " +
                            com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                                bridged, fiatDisplay.currency, fiatDisplay.rate,
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("unified-detail-bridged-subtotal"),
                    )
                }
            }
        }
        HouseSectionLabel(stringResource(R.string.portfolio_across_networks))
        HouseGroupCard {
            group.sortedMembers.forEachIndexed { index, member ->
                // Absent non-EVM members have no address row to
                // open — display only, never a dead tap.
                val actionable = member.evm != null || member.nonEvm != null ||
                    com.chameleonsi.wallet.ui.AssetFamily.defFor(member)?.isEvm == true
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .then(
                            if (actionable) {
                                Modifier.clickable(role = Role.Button) { onMember(member) }
                            } else {
                                Modifier
                            },
                        )
                        // VA-19 remainder: one TalkBack stop
                        // per chain row (HouseRow pattern) —
                        // chain, share and figures spoken as
                        // one button, not five fragments.
                        .semantics(mergeDescendants = true) {}
                        .heightIn(min = SizeTokens.ThumbRowHeight)
                        .padding(vertical = Spacing.sm)
                        .testTag("unified-member-" + member.memberKey.replace(":", "-")),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val memberIcon = com.chameleonsi.wallet.ui.AssetFamily
                        .iconIdentityForMember(member)
                    TokenIconWithBadge(
                        memberIcon.symbol,
                        memberIcon.chainId,
                        memberIcon.contract,
                        dexImageUrl = member.evm?.iconUrl,
                        badgeChainId = member.chainId,
                    )
                    HomeAssetFigures(
                        // FIX1226-C: row title IS the chain name.
                        symbol = com.chameleonsi.wallet.ui.AssetFamily
                            .chainDisplayName(
                                member.chainId, member.chainName,
                            ),
                        // VA-19: share of the combined total,
                        // not the symbol repeated (it is the
                        // page title). Unpriced: symbol stays
                        // as the only honest metadata. Hidden
                        // balances: no share (it leaks the
                        // split the mask exists to hide).
                        metadata = listOfNotNull(
                            member.symbol,
                            // Bridged/Wrapped tag mandatory —
                            // the variant is never dressed as
                            // the canonical asset.
                            when (member.variant) {
                                com.chameleonsi.wallet.ui.AssetFamily.Variant.BRIDGED ->
                                    unifiedContext.getString(R.string.family_bridged)
                                com.chameleonsi.wallet.ui.AssetFamily.Variant.WRAPPED ->
                                    unifiedContext.getString(R.string.family_wrapped)
                                com.chameleonsi.wallet.ui.AssetFamily.Variant.CANONICAL -> null
                            },
                            if (!member.known) {
                                unifiedContext.getString(R.string.family_couldnt_check)
                            } else if (!hideBalances &&
                                member.amount.signum() > 0
                            ) {
                                // BH-507: a zero holding has no
                                // share — "0%" on every empty
                                // chain is noise.
                                group.sharePercent(member)?.let {
                                    unifiedContext.getString(
                                        R.string.portfolio_share_of_total, it.toString(),
                                    )
                                }
                            } else {
                                null
                            },
                        ).joinToString(" · "),
                        fiat = if (hideBalances) {
                            com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                        } else {
                            member.usdValue?.let {
                                com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                                    it, fiatDisplay.currency, fiatDisplay.rate,
                                )
                            } ?: "—"
                        },
                        quantity = if (!member.known) {
                            "—"
                        } else {
                            com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                                formatTokenAmount(
                                    member.amount.movePointRight(18).toBigInteger(),
                                    18, member.symbol,
                                ),
                                hideBalances,
                            )
                        },
                        change = member.evm?.changeH24
                            ?: member.nonEvm?.changeH24,
                    )
                }
                if (index < group.sortedMembers.lastIndex) {
                    HorizontalDivider()
                }
            }
        }
        // audit075: Activity shows ONLY transactions.
        // Was one chain-name row per family member
        // (AVAX+WAVAX both "Avalanche" — ChameleonSI circled
        // it). Merged family legs, one row per tx.
        val activitySections by vm.activityChains.collectAsState()
        LaunchedEffect(group.familyId) { vm.loadActivity() }
        HouseDetailsExpander(
            title = stringResource(R.string.common_activity),
            testTag = "unified-token-activity-expander",
            initiallyExpanded = false,
        ) {
            val memberDefs = group.members.mapNotNull {
                com.chameleonsi.wallet.ui.AssetFamily.defFor(it)
            }
            val nativeChains = memberDefs
                .filter { it.contract == null && it.isEvm }
                .map { it.chainId }.toSet()
            val contracts = memberDefs
                .mapNotNull { it.contract?.lowercase() }.toSet()
            val entries = activitySections.flatMap { section ->
                com.chameleonsi.wallet.history.ActivityLegGrouping
                    .group(section.items.filter { item ->
                        if (item.isTokenTransfer) {
                            item.tokenContract?.lowercase() in contracts
                        } else {
                            section.chain.chainId in nativeChains
                        }
                    }).map { item ->
                        com.chameleonsi.wallet.history.FeedEntry(
                            item, section.chain, null,
                        )
                    }
            }.sortedByDescending { it.item.timestampMillis ?: 0L }
                .take(20)
            if (entries.isEmpty()) {
                HouseStateBlock(
                    compact = true,
                    heading = stringResource(
                        R.string.portfolio_no_transactions_yet,
                    ),
                    modifier = Modifier.testTag(
                        "unified-token-history-empty",
                    ),
                    art = { EmptyStateArt(EmptyScene.ACTIVITY) },
                )
            } else {
                Column {
                    entries.forEach { entry ->
                        ActivityRow(
                            entry = entry,
                            note = null,
                            fiatCurrency = fiatDisplay.currency,
                            fxRate = fiatDisplay.rate,
                            explorerBase = entry.chain.explorerBase,
                        ) {}
                    }
                }
            }
        }
        val unifiedStats = unifiedMarketUi?.stats
        if (unifiedStats != null) {
            TokenMarketSection(
                stats = unifiedStats,
                chainName = actionMember.chainName,
                fiatCurrency = fiatDisplay.currency,
                fxRate = fiatDisplay.rate,
                range = unifiedRange,
                points = unifiedPoints,
                candles = unifiedMarketUi?.candles ?: emptyList(),
                details = unifiedDetails,
                tagPrefix = "unified-",
                // Fix1226 B: Market widens with the hero
                // (group) price, same as the chart.
                livePrice = group.price,
            )
        } else if (unifiedDetails != null) {
            TokenDetailsMarketSection(
                details = unifiedDetails,
                changeH24Fallback = primaryChange,
                range = unifiedRange, points = unifiedPoints,
                candles = unifiedMarketUi?.candles ?: emptyList(),
                livePrice = group.price ?: unifiedMarketUi?.referencePrice,
                fiatCurrency = fiatDisplay.currency,
                fxRate = fiatDisplay.rate, tagPrefix = "unified-",
            )
        } else if (unifiedMarketUi?.loading == false) {
            TokenNoDataSection(
                label = stringResource(R.string.portfolio_market),
                testTag = "unified-token-market-unavailable",
            )
        }
        // Fix1226 B: Supply & holders + Security parity.
        // Contract/SPL canonical: the Security section
        // (holders signal + supply rows inside, exactly
        // as its own page). Native canonical: supply
        // rows or the no-data button.
        if (unifiedSecurity != null) {
            TokenSecuritySection(
                security = unifiedSecurity,
                sectionTag = "unified-token-security",
                supplyDecimals = canonicalMember.evm?.decimals
                    ?: unifiedSecurity.supplyDecimals ?: 18,
                supplySymbol = group.symbol,
                details = unifiedDetails,
            )
        } else {
            Column(
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
                modifier = Modifier.testTag("unified-token-supply"),
            ) {
                if (unifiedDetails?.circulatingSupply == null &&
                    unifiedDetails?.totalSupply == null &&
                    unifiedDetails?.maxSupply == null
                ) {
                    TokenNoDataSection(
                        label = stringResource(
                            R.string.portfolio_supply_holders,
                        ),
                        testTag = "unified-token-supply-unavailable",
                    )
                } else {
                    HouseSectionLabel(
                        stringResource(R.string.portfolio_supply_holders),
                    )
                    HouseGroupCard {
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(Spacing.md),
                        ) {
                            TokenSupplyRows(
                                details = unifiedDetails,
                                symbol = group.symbol,
                                tagPrefix = "unified-token-supply",
                            )
                        }
                    }
                }
            }
        }
        TokenAboutSection(
            contractLabel = if (
                canonicalMember.evm?.contract != null
            ) {
                stringResource(R.string.portfolio_contract)
            } else {
                null
            },
            contractAddress = canonicalMember.evm?.contract
                ?: canonicalMember.nonEvm?.mint,
            poolAddress = unifiedStats?.pairAddress,
            explorerUrl = canonicalMember.evm?.let { evm ->
                if (evm.contract != null &&
                    evm.chain.explorerBase.isNotBlank()
                ) {
                    evm.chain.explorerBase + "/token/" + evm.contract
                } else {
                    null
                }
            },
            stats = unifiedStats,
            details = unifiedDetails,
            fiatCurrency = fiatDisplay.currency,
            fxRate = fiatDisplay.rate,
            onOpenUrl = { title, url ->
                unifiedBrowserPage = title to url
            },
            tagPrefix = "unified-",
        )
        Spacer(Modifier.height(Spacing.xl))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AssetRowContent(
    asset: AssetRow,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    // Item 6 exact fill (see UnifiedRowContent).
    rowMinHeight: Dp = SizeTokens.ThumbRowHeight,
    onClick: () -> Unit,
    // G1: shortened contract for same-name collisions on one network.
    disambiguator: String? = null,
    // G3: long-press hide (the token page carries the same action).
    onLongClick: (() -> Unit)? = null,
) {
    val subject = "${asset.chain.chainId}:${asset.contract?.lowercase() ?: "native"}"
    val animatedRaw = rememberAnimatedValue(
        java.math.BigDecimal(asset.rawBalance),
        subjectKey = subject,
        masked = hideBalances,
    ) ?: java.math.BigDecimal(asset.rawBalance)
    // QA2-008: the row's fiat figure — a known zero balance
    // is $0.00 even when no priced value arrived (see
    // HomeListPolicy.homeRowFiat).
    val heldRow = asset.rawBalance.signum() > 0
    val rowFiat = com.chameleonsi.wallet.ui.HomeListPolicy.homeRowFiat(
        asset.usdValue, asset.rawBalance.signum() == 0,
    )
    val animatedFiat = rememberAnimatedValue(
        rowFiat,
        subjectKey = subject,
        masked = hideBalances,
    ) ?: rowFiat
    // POLISH-1 / P-C2: the per-unit price, animated on the
    // same V2 tween as the row's figures so a refresh moves
    // it with them. Market data — never masked (see
    // HomeListPolicy.rowPriceText).
    val animatedPrice = rememberAnimatedValue(
        asset.usdPrice,
        subjectKey = subject,
        masked = false,
    )
    val priceText = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceText(
        animatedPrice, fiatDisplay.currency, fiatDisplay.rate,
    )
    val priceSpoken = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceSpoken(
        animatedPrice, fiatDisplay.currency, fiatDisplay.rate,
    )
    val hideTokenLabel = stringResource(R.string.portfolio_hide_token)
    Row(
        modifier = Modifier.fillMaxWidth()
            // Batch 8 a11y: one TalkBack stop per row,
            // announced as a button; long-press hide is a
            // named action, not a silent gesture.
            .combinedClickable(
                indication = androidx.compose.material3.ripple(color = com.chameleonsi.wallet.ui.theme.homePressedColor()),
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) {
                    hideTokenLabel
                } else {
                    null
                },
                role = Role.Button,
            )
            .semantics(mergeDescendants = true) {}
            // Golden+ home row: 68dp ThumbRow floor
            // (sm padding inside the floor), raised by
            // the list's exact fill when it applies.
            .heightIn(min = rowMinHeight)
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenIconWithBadge(asset.symbol, asset.chain.chainId, asset.contract, dexImageUrl = asset.iconUrl)
        HomeAssetFigures(
            symbol = asset.symbol.ifBlank { asset.name },
            // FIX1224 R1 (24 Dec): price first, then chain
            // + contract disambiguator immediately after
            // the price (SA-14 fact kept, order reverted
            // from anatomy identity-first; visible and
            // spoken agree).
            metadata = listOfNotNull(priceText, asset.chain.name, disambiguator).joinToString(" · "),
            metadataSpoken = listOfNotNull(priceSpoken, asset.chain.name, disambiguator).joinToString(" · "),
            fiat = if (hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK
            } else {
                animatedFiat?.let {
                    com.chameleonsi.wallet.ui.FiatMoney.formatAmount(it, fiatDisplay.currency, fiatDisplay.rate)
                } ?: "—"
            },
            quantity = if (heldRow || hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    formatTokenAmount(animatedRaw.toBigInteger(), asset.decimals, asset.symbol),
                    hideBalances,
                )
            } else null,
            change = asset.changeH24,
        )
    }
}

/**
 * Non-EVM assets share the same two-column layout and privacy rules.
 * V2 tween treatment as the EVM rows.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun NonEvmRowContent(
    entry: WalletViewModel.NonEvmUi,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    // Item 6 exact fill (see UnifiedRowContent).
    rowMinHeight: Dp = SizeTokens.ThumbRowHeight,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    val animatedRaw = rememberAnimatedValue(
        java.math.BigDecimal(entry.balanceRaw),
        subjectKey = entry.address,
        masked = hideBalances,
    ) ?: java.math.BigDecimal(entry.balanceRaw)
    // QA2-008: as the EVM rows — a KNOWN zero balance is
    // $0.00; an unknown balance (AUD-016) keeps the dash,
    // because balanceKnown gates the substitution.
    val rowFiat = com.chameleonsi.wallet.ui.HomeListPolicy.homeRowFiat(
        entry.usdValue, entry.balanceKnown && entry.balanceRaw.signum() == 0,
    )
    val animatedFiat = rememberAnimatedValue(
        rowFiat,
        subjectKey = entry.address,
        masked = hideBalances,
    ) ?: rowFiat
    // POLISH-1 / P-C2: as the EVM rows — the live per-unit
    // price in the trailing figure line (market data, never
    // masked; absent when unfetched).
    val animatedPrice = rememberAnimatedValue(
        entry.usdPrice,
        subjectKey = entry.address,
        masked = false,
    )
    val priceText = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceText(
        animatedPrice, fiatDisplay.currency, fiatDisplay.rate,
    )
    val priceSpoken = com.chameleonsi.wallet.ui.HomeListPolicy.rowPriceSpoken(
        animatedPrice, fiatDisplay.currency, fiatDisplay.rate,
    )
    val hideTokenLabel = stringResource(R.string.portfolio_hide_token)
    Row(
        modifier = Modifier.fillMaxWidth()
            // Batch 8 a11y: one TalkBack stop per row,
            // announced as a button; long-press hide is a
            // named action, not a silent gesture.
            .combinedClickable(
                indication = androidx.compose.material3.ripple(color = com.chameleonsi.wallet.ui.theme.homePressedColor()),
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                onClick = onClick,
                onLongClick = onLongClick,
                onLongClickLabel = if (onLongClick != null) {
                    hideTokenLabel
                } else {
                    null
                },
                role = Role.Button,
            )
            .semantics(mergeDescendants = true) {}
            // Golden+ home row: 68dp ThumbRow floor
            // (sm padding inside the floor), raised by
            // the list's exact fill when it applies.
            .heightIn(min = rowMinHeight)
            .padding(vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TokenIconWithBadge(
            entry.symbol,
            when (entry.kind) {
                "BTC" -> -1L
                // G22: SPL tokens are not SOL — initials tile with
                // a network badge (sentinel -3), mint as the icon key.
                "SPL" -> -3L
                "SOL" -> -2L
                // R7: the five UTXO chains icon under their own
                // sentinel ids (Muted initials via ChainColors'
                // fallback) — the old else-branch printed the
                // SOLANA brand mark on every one of these rows.
                // R1: the eight Cosmos chains icon under their
                // own sentinel ids (-9…-16), same fallback.
                // R2/R3: TON (-17) and Tron (-18) icon under
                // their own sentinel ids, same fallback.
                "ATOM", "OSMO", "TIA", "INJ", "SEI", "RUNE", "CACAO", "NOBLE" ->
                    com.chameleonsi.wallet.nonevm.CosmosChains.chainIdFor(entry.kind)
                "TON" -> com.chameleonsi.wallet.nonevm.TonChains.chainIdFor(entry.kind)
                "TRX" -> com.chameleonsi.wallet.nonevm.TronChains.chainIdFor(entry.kind)
                "SUI" -> com.chameleonsi.wallet.nonevm.SuiChains.chainIdFor(entry.kind)
                "APT" -> com.chameleonsi.wallet.nonevm.AptosChains.chainIdFor(entry.kind)
                // R6: the six singles (-21…-26) under their own sentinel ids.
                "XRP", "NEAR", "XLM", "ALGO", "DOT", "ADA" ->
                    com.chameleonsi.wallet.nonevm.SinglesChains.chainIdFor(entry.kind)
                else -> com.chameleonsi.wallet.nonevm.UtxoChains.chainIdFor(entry.kind)
            },
            if (entry.kind == "SPL") entry.mint else null,
        )
        HomeAssetFigures(
            symbol = entry.symbol.ifBlank { entry.name },
            // FIX1224 R1: price first (see AssetRowContent).
            metadata = listOfNotNull(priceText, entry.name).joinToString(" · "),
            metadataSpoken = listOfNotNull(priceSpoken, entry.name).joinToString(" · "),
            fiat = if (hideBalances) {
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK
            } else {
                animatedFiat?.let {
                    com.chameleonsi.wallet.ui.FiatMoney.formatAmount(it, fiatDisplay.currency, fiatDisplay.rate)
                } ?: "—"
            },
            quantity = when {
                !entry.balanceKnown -> "—"
                entry.balanceRaw.signum() > 0 || hideBalances -> com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    formatTokenAmount(animatedRaw.toBigInteger(), entry.decimals, entry.symbol),
                    hideBalances,
                )
                else -> null
            },
            change = entry.changeH24,
        )
    }
}

// DL-250: the private 3-parameter QuickAction composable that
// stood here (the retired U1 hero action) was deleted — grep
// evidence in JOB5-WAVE4B.md: every HouseQuickAction( call in this
// file passes enabled=/tinted= and resolves to UiKit2.kt's
// public QuickAction; the private overload had no call site.

@Composable
fun AssetDetailScreen(
    vm: WalletViewModel,
    asset: AssetRow,
    onBack: () -> Unit,
    onSendAsset: (AssetRow) -> Unit,
    onReceive: () -> Unit,
    onSwapAsset: (AssetRow) -> Unit,
    // U11: defaulted so any other call site compiles unchanged.
    onSeeAllActivity: () -> Unit = {},
    // PR-3: a grouped page's network switch — the host swaps
    // the detail destination to the tapped variant's row.
    // Defaulted so other call sites compile unchanged.
    onSelectVariant: (AssetRow) -> Unit = {},
) {
    val history by vm.history.collectAsState()
    val historyUnavailable by vm.historyUnavailable.collectAsState()
    val historyBoundsLabel by vm.historyBoundsLabel.collectAsState()
    // AUD-086: the page's own watch state, for the position
    // card's cannot-sign reason.
    val watching by vm.watchAccount.collectAsState()
    val market by vm.market.collectAsState()
    LaunchedEffect(asset) { vm.loadMarket(asset) }
    val key = "${asset.chain.chainId}:${asset.contract?.lowercase() ?: "native"}"
    val ui = market?.takeIf { it.assetKey == key }
    // DEEPTEST D: live price + chart while the page is open —
    // re-run the page's one loader every LiveChartPolicy
    // interval at the range on screen. The composition owns
    // the loop, so leaving the page stops it; a failed tick
    // keeps the last-good snapshot badged (loadMarket), it
    // never blanks the page.
    val liveRange by androidx.compose.runtime.rememberUpdatedState(
        ui?.range ?: com.chameleonsi.wallet.market.ChartRange.H24,
    )
    LaunchedEffect(asset) {
        while (true) {
            kotlinx.coroutines.delay(
                com.chameleonsi.wallet.market.LiveChartPolicy.REFRESH_INTERVAL_MILLIS,
            )
            vm.loadMarket(asset, liveRange)
        }
    }
    val hideBalances by vm.hideBalances.collectAsState()
    val fiatDisplay by vm.fiatDisplay.collectAsState()
    // U12: the portfolio total the hero shows — EVM total folded
    // with the BTC/SOL values, PortfolioScreen's own formula — so
    // the position card's share divides by the displayed total.
    val evmTotal by vm.totalUsd.collectAsState()
    val nonEvm by vm.nonEvm.collectAsState()
    val portfolioTotal = evmTotal?.let { base ->
        nonEvm.fold(base) { acc, e -> acc + (e.usdValue ?: java.math.BigDecimal.ZERO) }
    }
    // G9 (T8): the position card's scope + the priced-holdings
    // label switch — both read off state the screen already
    // holds, computed here so the content stays fixture-pure.
    val accounts by vm.accounts.collectAsState()
    val accountIndex by vm.accountIndex.collectAsState()
    val allAssets by vm.assets.collectAsState()
    // Batch 2: the asset's AssetFamily group — the same
    // identity Home/search/pickers use (natives, wrapped and
    // bridged members included, tagged; lookalikes never).
    // Present EVM members highest holding first; the page's
    // own asset always resolves (zero-balance page from
    // search). Non-EVM family members (SPL/Noble/Cosmos)
    // cannot render as EVM variant rows, so when one is held
    // the aggregate is labelled incomplete rather than
    // posing as the family total.
    val family = com.chameleonsi.wallet.ui.AssetFamily.familyOf(asset)
    val familyUnified = family?.let {
        com.chameleonsi.wallet.ui.AssetFamily.group(it.id, allAssets, nonEvm)
    }
    val groupRows = if (family == null) {
        emptyList()
    } else {
        val present = allAssets.filter { row ->
            com.chameleonsi.wallet.ui.AssetFamily.familyIdForEvm(
                row.chain.chainId, row.contract,
            ) == family.id
        }
        val withSelf = if (present.any { row ->
                row.chain.chainId == asset.chain.chainId &&
                    row.contract?.lowercase() == asset.contract?.lowercase()
            }
        ) {
            present
        } else {
            present + asset
        }
        // Highest holding first, unpriced held above zero.
        withSelf.sortedWith(
            compareBy<AssetRow> { row ->
                when {
                    row.rawBalance.signum() > 0 && row.usdValue != null -> 0
                    row.rawBalance.signum() > 0 -> 1
                    else -> 2
                }
            }.thenByDescending { it.usdValue ?: java.math.BigDecimal.ZERO }
                .thenByDescending { it.rawBalance }
                .thenBy { it.chain.name.lowercase() }
                .thenBy { it.symbol.lowercase() },
        ).takeIf { it.size >= 2 } ?: emptyList()
    }
    val groupIncomplete = familyUnified?.let { unified ->
        !unified.pricedComplete ||
            unified.presentMembers.any { it.nonEvm != null && it.held }
    } ?: false
    // UI2-8: the scope names the account only — the header's
    // identity line already names the chain beside the symbol,
    // and the chain is stated once per page.
    val accountScope = accounts.firstOrNull { it.index == accountIndex }?.let { acct ->
        acct.name.ifBlank {
            com.chameleonsi.wallet.ui.AddressFormat.preview(acct.address)
        }
    }
    val someHoldingsUnpriced =
        allAssets.any { it.rawBalance.signum() > 0 && it.usdValue == null } ||
            nonEvm.any { it.balanceRaw.signum() > 0 && it.usdValue == null }
    // VR-3: the position card's allocation mini-bar reads the
    // same ChainAllocationPolicy result the home hero builds
    // (PortfolioScreen's construction, over the state this
    // screen already holds — no new data path). Hidden
    // balances suppress it at the policy, as on the hero.
    val chainAllocation = com.chameleonsi.wallet.ui.ChainAllocationPolicy.compute(
        holdings = allAssets.map {
            com.chameleonsi.wallet.ui.ChainAllocationPolicy.Holding(
                chainId = it.chain.chainId,
                name = it.chain.name,
                valueUsd = it.usdValue,
            )
        } + nonEvm.map { entry ->
            com.chameleonsi.wallet.ui.ChainAllocationPolicy.Holding(
                // R7: same per-kind mapping as the home hero
                // above — the five UTXO chains allocate under
                // their own sentinel ids.
                chainId = when (entry.kind) {
                    "BTC" -> com.chameleonsi.wallet.accounting.AssetKeys.BTC_CHAIN_ID
                    "SOL", "SPL" -> com.chameleonsi.wallet.accounting.AssetKeys.SOL_CHAIN_ID
                    // R1: the eight Cosmos chains allocate under
                    // their own sentinel ids.
                    "ATOM", "OSMO", "TIA", "INJ", "SEI", "RUNE", "CACAO", "NOBLE" ->
                        com.chameleonsi.wallet.nonevm.CosmosChains.chainIdFor(entry.kind)
                    // R2/R3: TON and Tron allocate under their
                    // own sentinel ids.
                    "TON" -> com.chameleonsi.wallet.nonevm.TonChains.chainIdFor(entry.kind)
                    "TRX" -> com.chameleonsi.wallet.nonevm.TronChains.chainIdFor(entry.kind)
                    // R4/R5: Sui (-19) and Aptos (-20) under their own sentinel ids.
                    "SUI" -> com.chameleonsi.wallet.nonevm.SuiChains.chainIdFor(entry.kind)
                    "APT" -> com.chameleonsi.wallet.nonevm.AptosChains.chainIdFor(entry.kind)
                    // R6: the six singles (-21…-26) under their own sentinel ids.
                    "XRP", "NEAR", "XLM", "ALGO", "DOT", "ADA" ->
                        com.chameleonsi.wallet.nonevm.SinglesChains.chainIdFor(entry.kind)
                    else -> com.chameleonsi.wallet.nonevm.UtxoChains.chainIdFor(entry.kind)
                },
                name = if (entry.kind == "SPL") stringResource(R.string.portfolio_solana) else entry.name,
                valueUsd = entry.usdValue,
            )
        },
        hideBalances = hideBalances,
    )
    // G11: the balance section's freshness inputs — the same
    // G1 flows the home hero's freshness line reads.
    val balanceAt by vm.lastRefreshAt.collectAsState()
    val balanceFailed by vm.lastRefreshFailed.collectAsState()
    // G12: the footer's approvals scan — loaded per token +
    // account (an account switch rescans; the VM throttles).
    val tokenApprovalsState by vm.tokenApprovals.collectAsState()
    LaunchedEffect(asset, accountIndex) { vm.loadTokenApprovals(asset) }
    // G30: the position card's cost-basis report — same load
    // discipline as the approvals scan (per token + account).
    val tokenPnlState by vm.tokenPnl.collectAsState()
    LaunchedEffect(asset, accountIndex) { vm.loadCostBasis(asset) }
    // PR-2: the Security section's signals — per contract
    // asset, account-independent (see loadTokenSecurity).
    val tokenSecurityState by vm.tokenSecurity.collectAsState()
    LaunchedEffect(asset) { vm.loadTokenSecurity(asset) }
    // Batch 3: CoinGecko professional details.
    val tokenDetailsState by vm.tokenDetails.collectAsState()
    LaunchedEffect(asset) { vm.loadEvmTokenDetails(asset) }
    // DEEP-FIX (DL-020): the remove action exists only for
    // user-added custom tokens — resolved from the repository
    // (the authoritative custom set), never inferred from the
    // bundled registry.
    var isCustomToken by remember(asset) { mutableStateOf(false) }
    LaunchedEffect(asset) {
        isCustomToken = asset.contract?.let {
            vm.isCustomToken(asset.chain.chainId, it)
        } ?: false
    }
    AssetDetailContent(
        asset = asset,
        history = history,
        historyUnavailable = historyUnavailable,
        historyBoundsLabel = historyBoundsLabel,
        hideBalances = hideBalances,
        fiatCurrency = fiatDisplay.currency,
        fxRate = fiatDisplay.rate,
        stats = ui?.stats,
        points = ui?.points ?: emptyList(),
        candles = ui?.candles ?: emptyList(),
        portfolioTotalUsd = portfolioTotal,
        range = ui?.range ?: com.chameleonsi.wallet.market.ChartRange.H24,
        loading = ui?.loading ?: true,
        onRange = { vm.loadMarket(asset, it) },
        // UI2-8: the failure states' Retry and pull-to-refresh
        // re-run the same loader at the range on screen — the
        // page's one refresh, no second fetch path.
        onRefresh = {
            vm.loadMarket(asset, ui?.range ?: com.chameleonsi.wallet.market.ChartRange.H24)
        },
        onBack = onBack,
        onSend = { onSendAsset(asset) },
        onReceive = onReceive,
        onSwap = { onSwapAsset(asset) },
        onSeeAllActivity = onSeeAllActivity,
        // G3: the token page carries the home row's hide action —
        // the long-press gesture is never the only path.
        onSetPortfolioHidden = { hidden ->
            if (hidden) vm.hideHomeRow(homeRowId(asset)) else vm.unhideHomeRow(homeRowId(asset))
        },
        onRemoveCustomToken = if (isCustomToken) {
            { vm.removeCustomToken(asset) { onBack() } }
        } else {
            null
        },
        accountScope = accountScope,
        someHoldingsUnpriced = someHoldingsUnpriced,
        marketUi = ui,
        balanceAtMillis = balanceAt,
        balanceFailed = balanceFailed,
        tokenApprovals = tokenApprovalsState?.takeIf { it.assetKey == key },
        tokenPnl = tokenPnlState?.takeIf { it.assetKey == key },
        tokenSecurity = tokenSecurityState?.takeIf { it.assetKey == key },
        tokenDetails = tokenDetailsState?.takeIf { it.assetKey == key }?.details,
        watchMode = watching != null,
        allocationSegments = chainAllocation.segments,
        groupVariants = groupRows,
        groupFamilySymbol = family?.symbol,
        groupIncomplete = groupIncomplete,
        onSelectVariant = onSelectVariant,
        initialCandleMode = vm.chartStyle.collectAsState().value ==
            com.chameleonsi.wallet.ui.ChartStyle.CANDLES,
    )
}

/**
 * Fiat price with adaptive precision (sub-unit prices keep up to
 * 6 places). S2: the currency/rate parameters default to USD × 1,
 * which reproduces the original USD-only output byte-for-byte.
 */
fun formatUsdPrice(
    value: java.math.BigDecimal,
    currency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
): String = com.chameleonsi.wallet.ui.FiatMoney.formatPrice(value, currency, rate)

/**
 * DEEPTEST D: a token's UNIT price on its detail page.
 * Sub-$0.01 prices (PEPE/SHIB/BONK/pump.fun launches) take
 * TinyPricePolicy's significant-figure shape — the general
 * formatter's 6dp cap printed them rounded away or as
 * $0.00. Everything else keeps [formatUsdPrice] byte-for-byte.
 * Detail-page unit prices only; holding values keep the
 * amount shapes.
 */
fun formatTokenUnitPrice(
    value: java.math.BigDecimal,
    currency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
): String = com.chameleonsi.wallet.market.TinyPricePolicy.format(value, currency.symbol, rate)
    ?: formatUsdPrice(value, currency, rate)

/**
 * Fix1226 B: a Low/High pair at one decimal count. The
 * CELO capture printed "Low $0.0454 / High $0.057" —
 * trailing-zero trimming made the pair look like two
 * different precisions (and two different sources).
 * Plain decimal shapes pad to the wider count; tiny
 * subscript shapes and grouped figures pass through
 * unchanged (their shape already carries precision).
 */
fun formatTokenUnitPricePair(
    low: java.math.BigDecimal,
    high: java.math.BigDecimal,
    currency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
): Pair<String, String> {
    val lowText = formatTokenUnitPrice(low, currency, rate)
    val highText = formatTokenUnitPrice(high, currency, rate)
    fun decimals(text: String): Int? {
        if (text.any { it in '₀'..'₉' } || ',' in text) return null
        val dot = text.lastIndexOf('.')
        if (dot < 0) return null
        val tail = text.substring(dot + 1)
        return if (tail.all { it.isDigit() }) tail.length else null
    }
    val lowDec = decimals(lowText) ?: return lowText to highText
    val highDec = decimals(highText) ?: return lowText to highText
    val target = maxOf(lowDec, highDec)
    fun pad(text: String, dec: Int): String =
        text + "0".repeat(target - dec)
    return pad(lowText, lowDec) to pad(highText, highDec)
}

/** Compact fiat for stats: $1.23B / €45.60M / ₹789K / $12.34 (S2). */
fun formatUsdCompact(
    value: java.math.BigDecimal,
    currency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
): String = com.chameleonsi.wallet.ui.FiatMoney.formatCompact(value, currency, rate)

/**
 * G11: the stats grid's compact shape — the spec table's
 * trimmed form ("$45.6M", "$789K", "$1M"). Stats-grid call
 * sites only; everything else keeps [formatUsdCompact].
 */
fun formatUsdCompactSpec(
    value: java.math.BigDecimal,
    currency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    rate: java.math.BigDecimal = java.math.BigDecimal.ONE,
): String = com.chameleonsi.wallet.ui.FiatMoney.formatCompactSpec(value, currency, rate)

/** Signed percent change: "+2.34%" / "-0.45%". */
fun formatChange(value: java.math.BigDecimal): String {
    val sign = if (value.signum() < 0) "-" else "+"
    return sign + value.abs().setScale(2, RoundingMode.HALF_UP).toPlainString() + "%"
}

/**
 * Pill text for a 24h change: "▲ +2.34%" / "▼ -0.45%".
 * Round 3: a change that rounds to 0.00% is neutral —
 * "0.00%", no arrow, no gain/loss dress (the DAI row
 * read "▲ +0.00%" green: zero dressed as a gain).
 */
fun changePillText(change: java.math.BigDecimal): String =
    if (change.setScale(2, RoundingMode.HALF_UP).signum() == 0) {
        "0.00%"
    } else {
        (if (change.signum() < 0) "▼ " else "▲ ") + formatChange(change)
    }

/** Round 3: pill tone follows the rounded figure. */
fun changePillNeutral(change: java.math.BigDecimal): Boolean =
    change.setScale(2, RoundingMode.HALF_UP).signum() == 0

/**
 * U12: this asset's share of the portfolio total, in percent —
 * or null when no honest share exists. The share divides the
 * asset's own fiat value by the very total the portfolio hero
 * displays (same valuation, same moment — AssetDetailScreen
 * folds EVM total + BTC/SOL values exactly as PortfolioScreen
 * does), so the two figures can never disagree. Null when the
 * asset is unpriced, when the total hasn't loaded, or when the
 * total is zero (an empty portfolio has no shares). The caller
 * omits the row on null rather than dividing by a partial total
 * or printing 0%.
 */
fun positionSharePercent(
    assetUsdValue: java.math.BigDecimal?,
    portfolioTotalUsd: java.math.BigDecimal?,
): java.math.BigDecimal? {
    val value = assetUsdValue ?: return null
    val total = portfolioTotalUsd ?: return null
    if (total.signum() <= 0 || value.signum() < 0) return null
    return value.multiply(java.math.BigDecimal(100))
        .divide(total, 6, RoundingMode.HALF_UP)
}

/**
 * U12: a share as text — "36.42%", two places. A real share that
 * rounds to zero reads "<0.01%" rather than "0.00%": the holding
 * exists, and 0.00% would deny it.
 */
fun formatSharePercent(sharePercent: java.math.BigDecimal): String {
    val rounded = sharePercent.setScale(2, RoundingMode.HALF_UP)
    return if (rounded.signum() == 0 && sharePercent.signum() > 0) {
        "<0.01%"
    } else {
        rounded.toPlainString() + "%"
    }
}

/**
 * The 24h-change pill: tinted by sign with the G6 price colours
 * (gain/loss tokens at 12% alpha — price movement only, never
 * state colours). Introduced on the B20 token page; S8 reuses
 * this exact composable on the portfolio rows so there is one
 * treatment.
 */
@Composable
fun ChangePill(change: java.math.BigDecimal) {
    val tint = when {
        changePillNeutral(change) -> MaterialTheme.colorScheme.onSurfaceVariant
        change.signum() < 0 -> com.chameleonsi.wallet.ui.theme.priceLossColor()
        else -> com.chameleonsi.wallet.ui.theme.priceGainColor()
    }
    // Anatomy: plain coloured figure, no pill ground.
    Text(
        changePillText(change),
        style = MaterialTheme.typography.bodyMedium,
        color = tint,
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * U8: the P&L figure text — signed absolute change with the
 * percent in parentheses when one is defined: "+$130.49
 * (+6.52%)", "-$5.00 (-0.50%)", "+$10.00" (a zero baseline has
 * no percent — see PortfolioSnapshotPolicy). Pure, in the
 * changePillText pattern. The absolute converts through the S2
 * display like every other fiat figure.
 */
fun pnlFigureText(
    figure: com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Figure,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
): String {
    val sign = if (figure.absoluteUsd.signum() < 0) "-" else "+"
    val absolute = sign + com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
        figure.absoluteUsd.abs(), fiatDisplay.currency, fiatDisplay.rate,
    )
    return if (figure.percent != null) {
        absolute + " (" + formatChange(figure.percent) + ")"
    } else {
        absolute
    }
}

/**
 * U8: the window label for a P&L baseline — "24h" while the
 * baseline is within the day window; beyond it the label names
 * the baseline's real day ("since Tuesday" within a week,
 * "since 25 Nov" past it), so an old baseline is never dressed
 * up as a 24h figure.
 */
fun pnlWindowText(
    window: com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Window,
    baselineTsMillis: Long,
    // SA-01 batch 7: localising callers pass the resource
    // formats + locale; defaults keep the shipped
    // English the unit test pins.
    dayLabel: String = "24h",
    sinceFormat: String = "since %1\$s",
    locale: Locale = Locale.US,
): String = when (window) {
    com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Window.LAST_24H -> dayLabel
    com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Window.SINCE_WEEKDAY ->
        sinceFormat.format(SimpleDateFormat("EEEE", locale).format(Date(baselineTsMillis)))
    com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Window.SINCE_DATE ->
        sinceFormat.format(SimpleDateFormat("d MMM", locale).format(Date(baselineTsMillis)))
}

/**
 * U8: the hero's second line — the portfolio's change against
 * the app's own snapshot from ~24h ago (extracted from
 * PortfolioScreen so the exact composition is capture-testable
 * with fixture states, the AssetRowContent precedent).
 *
 * Honesty, per PortfolioSnapshotPolicy: a Ready state shows the
 * signed figure in the success/error tint at full strength (no
 * pill — the pill treatment stays on market changes) with the
 * window label beside it; Collecting shows the plain message
 * and no number; Pending shows nothing yet. The slot's height
 * is fixed across all states so the hero never jumps as the
 * line resolves. S1: unlike the S8 market pills, this line is
 * derived from the user's own balances, so hide-balances masks
 * the whole line.
 *
 * V2: the Ready figure tweens between refreshes (absolute and
 * percent together, same spec, so the pair stays consistent),
 * and a brief tint wash flashes behind it when — and only
 * when — the figure actually changes (NumberTweenPolicy
 * .figureChanged). The flash is emphasis only: the sign, the
 * word and the tint already carry the meaning. Reduced motion
 * and S1 masking suppress both the tween and the flash.
 * [subjectKey] is the account the figure belongs to (the
 * address, from PortfolioScreen): a subject change snaps and
 * never flashes. Defaulted so fixture call sites compile
 * unchanged.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PortfolioPnlLine(
    state: com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.State,
    hideBalances: Boolean,
    fiatDisplay: com.chameleonsi.wallet.ui.FiatDisplay,
    subjectKey: Any? = null,
) {
    val ready = state as? com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.State.Ready
    val figure = ready?.figure
    val animatedAbs = rememberAnimatedValue(
        figure?.absoluteUsd,
        subjectKey = subjectKey,
        masked = hideBalances,
    ) ?: figure?.absoluteUsd
    val animatedPct = rememberAnimatedValue(
        figure?.percent,
        subjectKey = subjectKey,
        masked = hideBalances,
    ) ?: figure?.percent
    val animatorScale = LocalAnimatorScale.current
    val flash = remember { Animatable(0f) }
    var lastSeen by remember {
        mutableStateOf<Pair<Any?, com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Figure?>?>(null)
    }
    LaunchedEffect(figure?.absoluteUsd, figure?.percent, subjectKey, hideBalances) {
        val previous = lastSeen
        lastSeen = subjectKey to figure
        if (figure != null && previous != null && previous.first == subjectKey &&
            !hideBalances && !Motion.isReduced(animatorScale) &&
            NumberTweenPolicy.figureChanged(previous.second, figure)
        ) {
            flash.snapTo(0.25f)
            flash.animateTo(
                0f,
                tween(
                    durationMillis = Motion.effectiveMs(
                        com.chameleonsi.wallet.ui.theme.MotionTokens.FlashMs, animatorScale,
                    ),
                    easing = Motion.EnterEasing,
                ),
            )
        }
    }
    // MK-1 (teardown move 2), restored per batch-1 review:
    // Collecting/Pending render NOTHING, but the reserved
    // 24dp slot stays — the hero never jumps when the first
    // baseline lands. The explanation survives where
    // explanations live: the Data-details sheet's
    // "Value change" section.
    Box(
        // Anatomy (VH-104): change line 22dp inside the
        // 26dp dead air (was 26-30dp slot + md spacer).
        modifier = Modifier.heightIn(min = SizeTokens.HomeChangeLineHeight),
        contentAlignment = Alignment.Center,
    ) {
        when {
            hideBalances -> Text(
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            state is com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.State.Ready -> {
                val tint = if (state.figure.absoluteUsd.signum() < 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    com.chameleonsi.wallet.ui.theme.successColor()
                }
                val shownFigure = com.chameleonsi.wallet.data.PortfolioSnapshotPolicy.Figure(
                    animatedAbs ?: state.figure.absoluteUsd,
                    animatedPct,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    // VU1: the figure sits in a pill — a resting
                    // tint the V2 change-flash pulses above
                    // (flash.value adds on top, then decays to
                    // the resting alpha). Text content unchanged.
                    Text(
                        pnlFigureText(shownFigure, fiatDisplay),
                        style = MaterialTheme.typography.bodyMedium,
                        color = tint,
                        modifier = Modifier.background(
                            tint.copy(alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.Tint + flash.value),
                            MaterialTheme.shapes.extraLarge,
                        ).padding(horizontal = Spacing.sm, vertical = Spacing.xs * 0),
                    )
                    // RETEST10H loop2: one baseline label only.
                    // "since Friday · Since 15:20" duplicated the
                    // same fact; the window text already names
                    // the baseline day/date honestly.
                    Text(
                        pnlWindowText(
                            state.window, state.baselineTsMillis,
                            dayLabel = stringResource(R.string.common_24h),
                            sinceFormat = androidx.compose.ui.platform.LocalContext.current
                                .getString(R.string.portfolio_since),
                            locale = androidx.compose.ui.platform.LocalConfiguration.current
                                .locales[0],
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            else -> Unit // Pending/Collecting: reserved slot, nothing shown yet.
        }
    }
}

/**
 * G30: the position card's cost-basis block (design §6). Renders
 * the unrealised gain over the pool's known-basis lots ONLY with
 * its coverage label and detail attached in the same visual unit
 * (the attachment rule); for NONE / NO_SOURCE it renders the
 * state's sentence in the figure's place — never a zero, never
 * an absence. Under S1 the whole block masks (figures and the
 * coverage text alike, the U8 P&L-line precedent); S2 converts
 * the figure at render like every other figure on this page.
 * A zero balance omits the block (the card's zero state already
 * speaks), as does a still-loading first rebuild.
 */
@Composable
fun CostBasisBlock(
    pnl: com.chameleonsi.wallet.ui.TokenPnlUi?,
    hideBalances: Boolean,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    zeroBalance: Boolean,
) {
    val report = pnl?.report ?: return
    if (zeroBalance) return
    val block = com.chameleonsi.wallet.ui.CostBasisWording.blockFor(report)
    Column(
        verticalArrangement = Arrangement.spacedBy(SizeTokens.RingStroke),
        modifier = Modifier.fillMaxWidth().testTag("token-pnl-block"),
    ) {
        if (hideBalances) {
            Text(
                com.chameleonsi.wallet.ui.BalancePrivacy.MASK,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        } else if (block.sentence != null) {
            Text(
                block.sentence,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        } else {
            val gain = report.unrealisedGainUsd
            if (block.showFigure && gain != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(stringResource(R.string.portfolio_unrealised_gain),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        (if (gain.signum() < 0) "-" else "+") +
                            com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                                gain.abs(), fiatCurrency, fxRate,
                            ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (gain.signum() < 0) {
                            com.chameleonsi.wallet.ui.theme.priceLossColor()
                        } else {
                            com.chameleonsi.wallet.ui.theme.priceGainColor()
                        },
                    )
                }
            }
            block.label?.let { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            block.detail?.let { detail ->
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Token page (B20): icon + name header, live price with 24h change,
 * chart with timeframe chips, market stats, position card, actions,
 * then the activity list. Extracted from AssetDetailScreen so the
 * exact composition is capture-testable with fixture market data.
 */
@OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun AssetDetailContent(
    asset: AssetRow,
    history: List<HistoryItem>,
    historyUnavailable: Boolean = false,
    // BUGFIX B4b (WB-16/CORE-293): RPC-log bounds label.
    historyBoundsLabel: String? = null,
    // S1: mask the "Your position" amount, fiat value and share.
    hideBalances: Boolean = false,
    // S2: display currency + rate (defaults reproduce USD output).
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    fxRate: java.math.BigDecimal = java.math.BigDecimal.ONE,
    stats: com.chameleonsi.wallet.market.PairStats?,
    points: List<com.chameleonsi.wallet.market.ChartPoint>,
    // U12: defaulted so B20/B23/S4/S7/U11 fixture call sites compile
    // unchanged — no candles means no toggle (line only, as before);
    // a null total means no share row (see positionSharePercent).
    candles: List<com.chameleonsi.wallet.market.Candle> = emptyList(),
    portfolioTotalUsd: java.math.BigDecimal? = null,
    range: com.chameleonsi.wallet.market.ChartRange,
    loading: Boolean,
    onRange: (com.chameleonsi.wallet.market.ChartRange) -> Unit,
    // UI2-8: the page's one refresh — the failure states'
    // Retry control and pull-to-refresh both invoke it, and
    // it re-runs the same loader page entry and range
    // switches use. Defaulted so fixture call sites compile
    // unchanged.
    onRefresh: () -> Unit = {},
    onBack: () -> Unit,
    onSend: () -> Unit,
    onReceive: () -> Unit,
    // S7: defaulted so B20/B23/S4 fixture call sites compile unchanged.
    onSwap: () -> Unit = {},
    // U11: the wallet-level feed, one tap past this page's history.
    onSeeAllActivity: () -> Unit = {},
    // G3: hide/show this asset's home row (the portfolio
    // long-press mirror). Null in fixture harnesses.
    onSetPortfolioHidden: ((Boolean) -> Unit)? = null,
    // DEEP-FIX (DL-020): remove this token from the wallet.
    // Non-null ONLY for user-added custom tokens (the screen
    // resolves custom-ness from the repository) — bundled
    // tokens and natives never receive it, so the action
    // cannot render for them.
    onRemoveCustomToken: (() -> Unit)? = null,
    // G9 (T8): the position card's scope line — the account
    // this page's position belongs to ("Main · 0x1234…cdef"),
    // preformatted by the caller. Null in fixture harnesses.
    accountScope: String? = null,
    // G9 (T8): true when some nonzero holding in the portfolio
    // has no price — the share row then reads "Share of priced
    // holdings", because the total it divides by is a subtotal.
    someHoldingsUnpriced: Boolean = false,
    // G11: the market load's outcome + fetch times (the
    // per-section freshness badges and the FAILED vs NO_DATA
    // page states) and the balance's own freshness inputs from
    // the portfolio pipeline (G1's lastRefreshAt /
    // lastRefreshFailed). Null in fixture harnesses, which keep
    // the legacy states.
    marketUi: com.chameleonsi.wallet.ui.AssetMarketUi? = null,
    balanceAtMillis: Long? = null,
    balanceFailed: Boolean = false,
    // G12: the per-token approvals scan state for the position
    // card's footer. Null in fixture harnesses (the footer then
    // rests in its checking state).
    tokenApprovals: com.chameleonsi.wallet.ui.TokenApprovalsUi? = null,
    // G30: the pool's cost-basis report for the position card's
    // PnL block. Null in fixture harnesses and while the first
    // rebuild runs (the block then renders nothing — no figure
    // without its computed coverage state, §6's attachment rule).
    tokenPnl: com.chameleonsi.wallet.ui.TokenPnlUi? = null,
    // PR-2: the Security section's signal state. Null in
    // fixture harnesses (the section then renders nothing,
    // the G30 rule); production passes the VM's per-asset
    // state from first load on.
    tokenSecurity: com.chameleonsi.wallet.ui.TokenSecurityUi? = null,
    // Batch 3: CoinGecko details (supply/ATH/links).
    tokenDetails: com.chameleonsi.wallet.market.TokenDetails? = null,
    // AUD-086: true when this page is showing a watch-only
    // account — the position card's Send then states the
    // cannot-sign reason (SendAvailability) instead of
    // offering a send the signing funnel would refuse.
    watchMode: Boolean = false,
    // VR-3: the account's chain-allocation segments (the
    // hero's ChainAllocationPolicy result, computed by the
    // screen from the snapshot it already holds) for the
    // position card's allocation mini-bar. Empty in fixture
    // harnesses and whenever the policy suppresses (hidden
    // balances, nothing priced) — the bar then renders
    // nothing, exactly as the hero strip stays absent.
    allocationSegments: List<com.chameleonsi.wallet.ui.ChainAllocationPolicy.Segment> = emptyList(),
    // PR-3: this asset's registry-group variants that carry a
    // real balance row (AssetGroupingPolicy), in registry
    // order, this page's asset among them. Empty in fixture
    // harnesses and for ungrouped assets (single-network
    // registry entries, natives, custom tokens) — the page
    // then renders exactly as before: no switcher, no
    // aggregate block. With two or more rows the header gains
    // the network switcher and the position card the
    // across-networks aggregate.
    groupVariants: List<AssetRow> = emptyList(),
    // Batch 2: family symbol for the aggregate label (a
    // bridged member may sort first) + incomplete flag when
    // the EVM aggregate cannot cover every held member.
    groupFamilySymbol: String? = null,
    groupIncomplete: Boolean = false,
    // PR-3: a switcher / breakdown tap — the host swaps the
    // page to the tapped variant's own page (every section
    // then loads for that network, PR-2's Security included).
    onSelectVariant: (AssetRow) -> Unit = {},
    // 25 Dec: Appearance chart style opens the page.
    initialCandleMode: Boolean = false,
) {
    // G7: segment switches on this page (range, Line/Candles).
    val haptics = rememberHapticPerformer()
    // V2: the subject key for this page's animated figures —
    // the same key AssetDetailScreen matches market data by.
    val assetKey = "${asset.chain.chainId}:${asset.contract?.lowercase() ?: "native"}"
    // G9 (T2/T3): identity + the one-banner slot. The registry
    // reads are pure lookups over the pinned bundled registry;
    // 0.10.65 B3: registry match makes no positive claim;
    // only the Not-verified warning renders. reportedScam stays
    // false: the app bundles no trusted risk list, so that
    // banner branch (implemented in the policy, priority
    // first) never fires rather than inventing a list.
    // DEEP POLISH / PR-B: the chart's scrub selection,
    // hoisted here so the price headline (an earlier list
    // item) and the chart (a later one) share it. Keyed on
    // the page's asset and range: a new page or range starts
    // with no selection standing.
    var scrubPrice by remember(assetKey, range) {
        mutableStateOf<java.math.BigDecimal?>(null)
    }
    // VA-07: Line/Candles state hoisted so its toggle can
    // share the range row below the chart (one control row,
    // not two segment rows sandwiching the chart).
    var candleMode by remember(assetKey, initialCandleMode) { mutableStateOf(initialCandleMode) }
    // 26 Dec: no Stale/freshness line anywhere (removed).
    val registryMatch = asset.contract?.let {
        com.chameleonsi.wallet.tokens.TokenRegistry.find(asset.chain.chainId, it)
    } != null
    val identity = com.chameleonsi.wallet.ui.TokenIdentityPolicy.identity(
        asset.chain.name, asset.contract, registryMatch,
    )
    val bannerKind = com.chameleonsi.wallet.ui.TokenBannerPolicy.banner(
        reportedScam = false,
        hasContract = asset.contract != null,
        registryVerified = registryMatch,
        sameSymbolConflict = asset.contract?.let {
            com.chameleonsi.wallet.ui.TokenBannerPolicy.sameSymbolConflict(
                asset.chain.chainId, asset.symbol, it,
                com.chameleonsi.wallet.tokens.TokenRegistry.forChain(asset.chain.chainId),
            )
        } ?: false,
    )
    var showIdentity by remember(assetKey) { mutableStateOf(false) }
    // VR-3: the page's identity colour (visual redesign spec
    // sections 2.3 and 3.3) — the token accent where a
    // registry major pins one, else the chain accent. It
    // colours the header icon ring and the chart line/fill:
    // fills and graphics, never text (accent-as-text goes
    // through ChainColors.textFor, as the network chip does).
    val pageAccent = com.chameleonsi.wallet.ui.TokenAccentPolicy.accentFor(
        asset.chain.chainId, asset.contract,
    )
    // Batch 3: About & links open in the in-app browser
    // (standing direction), never an external app.
    var browserPage by remember(assetKey) {
        mutableStateOf<Pair<String, String>?>(null)
    }
    browserPage?.let { (title, url) ->
        InAppBrowserScreen(
            title = title,
            url = url,
            viewOnlyNote = null,
            onBack = { browserPage = null },
        )
        return
    }
    // UI2-8: pull-to-refresh through the app's one PTR box
    // (V4), wired to the same onRefresh the failure states'
    // Retry calls; the indicator's refreshing state is the
    // page's own loading flag. The list below keeps its
    // existing indentation under the box.
    RefreshableList(
        isRefreshing = loading,
        onRefresh = onRefresh,
        testTag = "token-pull-refresh",
        modifier = Modifier.fillMaxSize(),
    ) {
    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        item {
            // B1: back + identity share one header row.
            Row(verticalAlignment = Alignment.CenterVertically) {
                HouseIconButton(
                    icon = AppIcons.ChevronLeftOutline,
                    contentDescription = stringResource(R.string.common_portfolio),
                    onClick = onBack,
                )
                Spacer(Modifier.width(Spacing.xs))
            // DU-2 (§5.2): the identity row is merged into the
            // header — the header IS the identity: icon, name,
            // "SYMBOL · Network" and the verified word beside
            // it. G9's separate identity line ("Base · Contract
            // 0x8335…2913") leaves the surface; the contract
            // address lives in the identity sheet (it already
            // did), one tap away on the header itself. The
            // token-identity-row tag moves with the tap target.
            TokenIdentityRow(
                name = asset.name.ifBlank { asset.symbol },
                symbol = asset.symbol,
                chipText = asset.chain.name,
                chipChainId = asset.chain.chainId,
                statusText = identity.statusText,
                statusColor = if (identity.verification ==
                    com.chameleonsi.wallet.ui.TokenIdentityPolicy.Verification.VERIFIED
                ) {
                    com.chameleonsi.wallet.ui.theme.successColor()
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                onTap = { showIdentity = true },
                tags = TokenIdentityTags(
                    row = "token-identity-row",
                    chip = "token-network-chip",
                ),
                modifier = Modifier.weight(1f),
            ) {
                Box(modifier = Modifier.size(SizeTokens.TouchTarget)) {
                    TokenIcon(asset.symbol, asset.chain.chainId, asset.contract, iconSize = SizeTokens.TouchTarget, dexImageUrl = asset.iconUrl)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .border(SizeTokens.RingStroke, pageAccent, CircleShape),
                    )
                }
            }
            }
            if (showIdentity) {
                HouseSheet(onDismissRequest = { showIdentity = false }) {
                    TokenIdentitySheetContent(asset = asset, identity = identity)
                }
            }
            // PR-3: the network switcher — registry-matched
            // variants of this asset (AssetGroupingPolicy), one
            // pill per network carrying a real balance row, in
            // the shipped segmented grammar (the range
            // control's track and pill). The viewed network is
            // the active pill; tapping another swaps the whole
            // page to that network's own page — price, chart,
            // position, security and actions all follow the
            // viewed network, VR-3's accent included. Absent
            // below two held variants: a single-network
            // asset's page is unchanged.
            if (groupVariants.size >= 2) {
                Spacer(Modifier.height(Spacing.md))
                TokenNetworkSwitcher(
                    variants = groupVariants,
                    viewed = asset,
                    onSelect = { row ->
                        haptics.perform(Haptics.Action.SEGMENT)
                        onSelectVariant(row)
                    },
                )
            }
        }
        if (bannerKind != null) {
            item {
                // G9 (T3): at most one banner, directly under
                // the identity row (TokenBannerPolicy owns the
                // priority). Same-symbol carries the route to
                // the evidence: the identity sheet.
                val scam = bannerKind ==
                    com.chameleonsi.wallet.ui.TokenBannerPolicy.Banner.REPORTED_SCAM
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (scam) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer
                    },
                    modifier = Modifier.testTag("token-banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            com.chameleonsi.wallet.ui.TokenBannerPolicy.bannerText(bannerKind),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (scam) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            },
                            modifier = Modifier.weight(1f),
                        )
                        if (!scam) {
                            HouseTextButton(
                                label = stringResource(R.string.portfolio_check_address),
                                testTag = "token-banner-check",
                                onClick = { showIdentity = true },
                            )
                        }
                    }
                }
            }
        }
        item {
            // V2: the price headline tweens between market
            // refreshes (the tween target is the USD price;
            // the S2 conversion is linear, so formatting per
            // frame converts the animated value exactly as the
            // settled one). Hoisted above the when — the hook
            // runs unconditionally for this item, with a null
            // target while stats load. The price is market
            // data: S1 does not mask it, so it is not masked
            // here either.
            // PR-B: while a chart selection stands, the
            // tween target is the selected point's close
            // (ScrubPricePolicy) - the headline and the
            // chart's readout slot print the same figure -
            // and on release the target returns to the live
            // price and the spring settles back to it.
            val headlineTarget = com.chameleonsi.wallet.ui.ScrubPricePolicy.headlinePrice(
                scrubPrice, stats?.priceUsd,
            )
            val animatedPrice = rememberAnimatedValue(
                headlineTarget,
                subjectKey = assetKey,
            ) ?: headlineTarget
            when {
                stats != null -> {
                    val priceText = formatTokenUnitPrice(
                        animatedPrice ?: stats.priceUsd, fiatCurrency, fxRate,
                    )
                    val priceSpoken = com.chameleonsi.wallet.ui.FiatMoney.spokenPrice(
                        animatedPrice ?: stats.priceUsd, fiatCurrency, fxRate,
                    )
                    val fontScale =
                        androidx.compose.ui.platform.LocalDensity.current.fontScale
                    val rangeChange = com.chameleonsi.wallet.market
                        .RangeStatsPolicy.rangeChangePct(
                            com.chameleonsi.wallet.ui.TokenChartSeriesPolicy
                                .effectivePoints(points, candles),
                            range, stats.changeH24,
                        )
                    TokenPriceHero(
                        priceText = priceText,
                        priceSpoken = priceSpoken,
                        change = rangeChange ?: stats.changeH24,
                        rangeLabel = (rangeChange ?: stats.changeH24)?.let {
                            com.chameleonsi.wallet.market.RangeStatsPolicy
                                .rangeChangeLabel(range, rangeChange != null)
                        },
                        lowHighText = null,
                        freshnessText = null, // 25 Dec: no Stale line
                        testTag = null,
                        stackChange = com.chameleonsi.wallet.ui
                            .HeroPricePolicy.stackChange(fontScale),
                        freshnessTag = "freshness-price",
                    )
                }
                // V7: the headline's own box, skeletonised —
                // no visible "Loading" text, no height change
                // when the price lands.
                loading -> SkeletonHeroValue()
                // G11: an answered empty is its own state — the
                // source was reached and holds no reliable price
                // for this token. Distinct from a failed load.
                // R2 (gap #4): answered-empty and failed-load
                // are distinct state blocks; only the failed
                // one offers Retry (re-asking an answered
                // source is not a recovery).
                marketUi?.statsOutcome == com.chameleonsi.wallet.ui.StatsOutcome.NO_DATA ->
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_no_reliable_price),
                        modifier = Modifier.testTag("token-price-no-data"),
                    )
                else -> HouseStateBlock(
                    compact = true,
                    heading = stringResource(R.string.portfolio_price_didnt_load),
                    detail = stringResource(
                        R.string.portfolio_market_data_unavailable_for_this_token,
                    ),
                    actionLabel = stringResource(R.string.common_retry),
                    actionTestTag = "token-price-retry",
                    onAction = onRefresh,
                    modifier = Modifier.testTag("token-price-error"),
                )
            }
        }
        // Fix1226 B: candles-only is a series too — CELO
        // 30D held candles (Market printed their High/Low)
        // while points were sanity-discarded, and the page
        // said "No chart data" over data it held.
        if (com.chameleonsi.wallet.ui.TokenChartSeriesPolicy
                .hasSeries(points, candles)
        ) {
            item {
                // VA-07: Line/Candles toggle merged into the
                // range row below the chart; no segment row
                // above it. Line stays the default.
                val showCandles = candleMode && candles.size >= 2
                // G10: the chart + its reserved readout slot +
                // Explore stepper live in ScrubbableChart —
                // scrubbing snaps to recorded buckets only
                // (ChartScrubPolicy), the slot's idle content is
                // the extremes row that used to sit below.
                ScrubbableChart(
                    points = com.chameleonsi.wallet.ui
                        .TokenChartSeriesPolicy
                        .effectivePoints(points, candles),
                    candles = candles,
                    showCandles = showCandles,
                    range = range,
                    fiatCurrency = fiatCurrency,
                    fxRate = fxRate,
                    // VR-3: the line chart wears the page
                    // accent (spec section 3.3); the candles
                    // keep their per-candle direction colours.
                    accentColor = pageAccent,
                    // PR-B: the headline follows the scrub.
                    onScrubPrice = { scrubPrice = it },
                    coarseSeries = marketUi?.chartIsFallback == true,
                    livePrice = stats?.priceUsd,
                )
            }
        } else if (loading) {
            item {
                // V7: while the range's points load, the chart's
                // box is already on screen at its real height —
                // the range control below doesn't jump when the
                // line lands. (Not enough data and a failed load
                // keep their own states: the branch below and
                // "Market data unavailable" above.)
                SkeletonChart()
            }
        } else if (!loading && stats != null) {
            item {
                // G11: a chart fetch that THREW is a failed
                // update, not an empty series — the badge says
                // which happened; the plain no-data line stays
                // for a series that legitimately has no rows.
                if (marketUi?.chartTooNew == true) {
                    // Batch 8: minutes-old token — one
                    // bucket of history is not a failure.
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_chart_too_new),
                        detail = stringResource(
                            R.string.portfolio_chart_too_new_detail,
                        ),
                        modifier = Modifier.testTag("token-chart-too-new"),
                    )
                } else if (marketUi?.chartUnusable == true) {
                    // QA-003: the series landed but contradicted
                    // the page's own price beyond the sanity
                    // band and was discarded — a neutral
                    // unavailability, not a failure and not
                    // no-data (the pool HAS rows; they are not
                    // this token's scale).
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_chart_unavailable),
                        detail = stringResource(
                            R.string.portfolio_chart_unavailable_for_this_token,
                        ),
                        modifier = Modifier.testTag("token-chart-unusable"),
                    )
                } else if (marketUi?.chartFailed == true) {
                    // UI2-8 + R2 (gap #4): the failed state
                    // is a state block whose Retry re-runs
                    // the page's one refresh.
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_chart_didnt_load),
                        detail = stringResource(R.string.portfolio_update_failed),
                        detailTestTag = "freshness-chart",
                        actionLabel = stringResource(R.string.common_retry),
                        actionTestTag = "token-chart-retry",
                        onAction = onRefresh,
                    )
                } else {
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_no_chart_data),
                        detail = stringResource(
                            R.string.portfolio_no_chart_data_for_this_range,
                        ),
                        modifier = Modifier.testTag("token-chart-empty"),
                    )
                }
            }
        }
        // Fix1226 B: range pills never vanish. The old
        // "no chart, no pills" rule trapped the user on
        // an empty/failed range (CELO 30D) with Retry as
        // the only door; the pills are the way back.
        item {
            val chartTypeDesc = if (candleMode) {
                stringResource(R.string.portfolio_chart_type_candles_desc)
            } else {
                stringResource(R.string.portfolio_chart_type_line_desc)
            }
            TokenChartControls(
                range = range,
                onRange = onRange,
                candlesAvailable = candles.size >= 2,
                candleMode = candleMode,
                onToggleCandles = { candleMode = !candleMode },
                tags = TokenChartTags(
                    range = "chart-range-segment",
                    mode = "chart-mode-segment",
                ),
                modeDescription = chartTypeDesc,
            )
        }
        item {
            // DU-2 (§5.2): the action row — four QuickActions,
            // one component species (the page's three stacked
            // action styles — filled/outlined pill row plus the
            // full-width Price alert button — collapse into
            // this row; D1). Send keeps the first position and
            // its G9 disabled-reason precedence (a confirmed
            // zero balance disables it, with the reason stated,
            // never a silent grey-out); the alert action keeps
            // the token-price-alert tag and G25's destination.
            val sendReason = com.chameleonsi.wallet.ui.SendAvailability.disabledReason(
                balanceKnown = true, rawBalance = asset.rawBalance,
                watchMode = watchMode,
            )
            var showMore by remember(assetKey) { mutableStateOf(false) }
            var moreHidden by remember(assetKey) { mutableStateOf(false) }
            var confirmingRemoveMore by remember(assetKey) { mutableStateOf(false) }
            TokenActionPills(
                onSend = onSend,
                onSwap = onSwap,
                onReceive = onReceive,
                onMore = { showMore = true },
                tags = TokenPillTags(
                    send = "token-send",
                    swap = "token-swap",
                    receive = "token-receive",
                    more = "token-more",
                    sendReason = "token-send-disabled-reason",
                ),
                sendEnabled = sendReason == null,
                sendDisabledReason = sendReason?.text,
            )
            if (showMore) {
                val moreContext = androidx.compose.ui.platform.LocalContext.current
                val openExplorer = com.chameleonsi.wallet.ui.rememberExplorerOpener()
                HouseSheet(onDismissRequest = { showMore = false }) {
                    Column(
                        modifier = Modifier.houseSheetPadding()
                            .testTag("token-more-sheet"),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        HouseSheetTitle(
                            asset.name.ifBlank { asset.symbol },
                        )
                        Spacer(Modifier.height(Spacing.sm))
                        com.chameleonsi.wallet.ui.TokenMorePolicy.actions(
                            hasContract = asset.contract != null,
                            hasExplorer = asset.chain.explorerBase.isNotBlank(),
                            canSetPortfolioHidden = onSetPortfolioHidden != null,
                            portfolioHidden = moreHidden,
                            canRemoveCustomToken = onRemoveCustomToken != null,
                        ).forEach { action ->
                            // RECHECK F4 (DSGN-018 scoped):
                            // token-more rows on the one
                            // HouseRow grammar (title-only).
                            com.chameleonsi.wallet.ui.HouseRow(
                                title = action.title,
                                testTag = "token-more-${action.name.lowercase()}",
                                titleColor = if (
                                    action == com.chameleonsi.wallet.ui.TokenMorePolicy.Action.REMOVE_TOKEN
                                ) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                                onClick = {
                                    when (action) {
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.TOKEN_DETAILS -> {
                                                showMore = false
                                                showIdentity = true
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.COPY_CONTRACT -> {
                                                asset.contract?.let { contract ->
                                                    com.chameleonsi.wallet.ui.ClipboardGuard
                                                        .copyPublic(moreContext, "contract", contract)
                                                }
                                                showMore = false
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.VIEW_ON_EXPLORER -> {
                                                asset.contract?.let { contract ->
                                                    openExplorer("${asset.chain.explorerBase}/token/$contract")
                                                }
                                                showMore = false
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.SEE_ALL_ACTIVITY -> {
                                                showMore = false
                                                onSeeAllActivity()
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.HIDE_FROM_PORTFOLIO -> {
                                                onSetPortfolioHidden?.invoke(true)
                                                moreHidden = true
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.SHOW_IN_PORTFOLIO -> {
                                                onSetPortfolioHidden?.invoke(false)
                                                moreHidden = false
                                            }
                                            com.chameleonsi.wallet.ui.TokenMorePolicy.Action.REMOVE_TOKEN -> {
                                                confirmingRemoveMore = true
                                            }
                                        }

                                },
                            )
                        }
                        Spacer(Modifier.height(Spacing.sm))
                    }
                }
            }
            if (confirmingRemoveMore) {
                val exit = com.chameleonsi.wallet.ui.rememberDialogExitState()
                HouseDialog(
                    onDismissRequest = { exit.requestExit { confirmingRemoveMore = false } },
                    modifier = Modifier.dialogMotion(exit),
                    title = stringResource(R.string.portfolio_remove_this_token),
                    text = {
                        Text(
                            stringResource(R.string.portfolio_remove_token_text, asset.symbol),
                        )
                    },
                    confirmButton = {
                        // B7 §38: filled destructive confirm.
                        HousePrimaryButton(
                            label = stringResource(R.string.common_remove),
                            destructive = true,
                            fillWidth = false,
                            testTag = "token-more-remove-confirm",
                            onClick = {
                                exit.requestExit {
                                    confirmingRemoveMore = false
                                    showMore = false
                                    onRemoveCustomToken?.invoke()
                                }
                            },
                        )
                    },
                    dismissButton = {
                        HouseTextButton(label = stringResource(R.string.common_cancel), onClick = { exit.requestExit { confirmingRemoveMore = false } })
                    },
                )
            }
        }
        item {
            // U12: "Your balance" becomes "Your position" — amount,
            // fiat value, and share of the portfolio total. NO PnL
            // figure and no average-buy/invested line: the app
            // holds no cost basis, and deriving one from partial
            // swap history would fabricate precision (the report
            // records this as a deliberate omission; revisit only
            // under a separately approved cost-basis design).
            // V2: all three figures tween between refreshes like
            // the portfolio rows' (same helper, same subject);
            // the share tweens as a percent value and formats
            // through formatSharePercent per frame, so its
            // "<0.01%" honesty rule applies at every frame.
            val animatedRaw = rememberAnimatedValue(
                java.math.BigDecimal(asset.rawBalance),
                subjectKey = assetKey,
                masked = hideBalances,
            ) ?: java.math.BigDecimal(asset.rawBalance)
            val animatedFiat = rememberAnimatedValue(
                asset.usdValue,
                subjectKey = assetKey,
                masked = hideBalances,
            ) ?: asset.usdValue
            val shareTarget = positionSharePercent(asset.usdValue, portfolioTotalUsd)
            val animatedShare = rememberAnimatedValue(
                shareTarget,
                subjectKey = assetKey,
                masked = hideBalances,
            ) ?: shareTarget
            // G9 (T8): a confirmed zero balance is its own
            // state — no fiat estimate, no share (both would
            // dress up an absence as a figure).
            val zeroBalance = asset.rawBalance.signum() == 0
            // DU-2 (§5.2, §4.1): the position is the page's one
            // raised widget — depth ladder rung 1 (surface +
            // hairline). Its contents are unchanged (balance,
            // fiat, share, freshness, the G30 cost-basis block
            // verbatim); the action row and the approvals
            // footer move out to their own rows below the
            // chart, per the spec's layout.
            // B1: position is a filled panel (no outline
            // pill), figure-first.
            // Anatomy loop 3: grey panel, no shadow/outline.
            // RETEST10H loop2: position panel was oversized
            // (28dp radius + lg padding); medium radius +
            // md vertical padding, figures unchanged.
            TokenPositionPanel(
                amountText = com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    formatTokenAmount(animatedRaw.toBigInteger(), asset.decimals, asset.symbol),
                    hideBalances,
                ),
                fiatText = when {
                    zeroBalance && hideBalances ->
                        com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                    zeroBalance ->
                        stringResource(R.string.portfolio_you_don_t_hold_this_token)
                    hideBalances ->
                        com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                    else -> animatedFiat?.let {
                        "≈ " + com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                            it, fiatCurrency, fxRate,
                        )
                    } ?: ""
                },
                accountScope = accountScope,
                shareText = null,
                tags = TokenPositionTags(panel = null),
                zeroAmountText = if (zeroBalance && !hideBalances) {
                    "0 ${asset.symbol}"
                } else {
                    null
                },
            ) {
                val shareText = when {
                    zeroBalance && !hideBalances -> null
                    hideBalances -> com.chameleonsi.wallet.ui.BalancePrivacy.MASK
                    animatedShare != null -> formatSharePercent(animatedShare)
                    else -> null
                }
                shareText?.let { text ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            // G9 (T8): when part of the portfolio
                            // is unpriced, the total this share
                            // divides by is a priced subtotal —
                            // the label says so.
                            if (someHoldingsUnpriced) {
                                stringResource(R.string.portfolio_share_of_priced_holdings)
                            } else {
                                stringResource(R.string.portfolio_share_of_portfolio)
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        // VA-20: share percent is a figure.
                        Text(text, style = MaterialTheme.typography.bodyMedium.asFigures())
                    }
                }
                // VR-3 (spec section 3.3): the share figure's
                // allocation mini-bar — the hero's one visual
                // (AllocationStrip over ChainAllocationPolicy's
                // segments) reused at card scale, this chain's
                // segment highlighted in the page accent. It
                // derives only from figures already on screen:
                // it renders only beside a real share figure,
                // never under the S1 mask (the policy already
                // suppresses the segments then; the flag is
                // rechecked here so no caller can leak a
                // proportion through this card), and only when
                // the allocation has at least two chains and
                // this asset's chain is one of them.
                if (!hideBalances && shareText != null &&
                    allocationSegments.size >= 2 &&
                    allocationSegments.any { it.chainId == asset.chain.chainId }
                ) {
                    AllocationStrip(
                        segments = allocationSegments,
                        highlightChainId = asset.chain.chainId,
                        highlightColor = pageAccent,
                        segmentTestTag = "token-allocation-segment",
                        modifier = Modifier
                            .padding(top = Spacing.xs)
                            .testTag("token-allocation-strip"),
                    )
                }
                // 25 Dec: no Stale/freshness badge in position.
                // G30: the cost-basis PnL block — the unrealised
                // gain over known-basis lots, rendered ONLY with
                // its coverage state attached (§6's attachment
                // rule), or the state's sentence in its place.
                CostBasisBlock(
                    pnl = tokenPnl,
                    hideBalances = hideBalances,
                    fiatCurrency = fiatCurrency,
                    fxRate = fxRate,
                    zeroBalance = zeroBalance,
                )
                // PR-3: the across-networks aggregate — a
                // display total over the group's real
                // per-chain positions (AssetGroupingPolicy),
                // with the breakdown inside the card: every
                // network's own amount and value, exact, and
                // each row a route to that network's page.
                // Nothing is merged: the viewed network's
                // position above stands as its own figure,
                // and no variant's balance is ever added to
                // another's — the total is the sum of the
                // rows below it, each priced on its own chain
                // (RP2F) before summing.
                if (groupVariants.size >= 2) {
                    GroupedPositionBlock(
                        variants = groupVariants,
                        viewed = asset,
                        familySymbol = groupFamilySymbol,
                        incomplete = groupIncomplete,
                        hideBalances = hideBalances,
                        fiatCurrency = fiatCurrency,
                        fxRate = fxRate,
                        onSelectVariant = onSelectVariant,
                    )
                }
            }
        }
        // G12 (§6): the approvals footer — ERC-20s only,
        // including at zero balance (an approval outlives
        // the balance it was granted against). The row
        // states the first applicable scan outcome
        // (ApprovalsFooterPolicy); the tap opens a
        // read-only sheet — revoking lives in the
        // Approvals manager, never on this page. (DU-2: the
        // footer is its own row under the action row, per
        // §5.2's layout; content unchanged.)
        if (asset.contract != null) {
            item {
                val footer = com.chameleonsi.wallet.ui.ApprovalsFooterPolicy.footer(
                    checking = tokenApprovals?.checking ?: true,
                    scan = tokenApprovals?.scan,
                )
                var showApprovals by remember(assetKey) { mutableStateOf(false) }
                Row(
                    modifier = Modifier.fillMaxWidth()
                        .heightIn(min = SizeTokens.TouchTarget)
                        .clickable(role = Role.Button) { showApprovals = true }
                        .semantics(mergeDescendants = true) {}
                        .testTag("token-approvals-footer"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        com.chameleonsi.wallet.ui.ApprovalsFooterPolicy.footerText(footer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (
                            footer is com.chameleonsi.wallet.ui.ApprovalsFooterPolicy.Footer.Unlimited ||
                            footer is com.chameleonsi.wallet.ui.ApprovalsFooterPolicy.Footer.Flagged
                        ) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        AppIcons.ChevronRightOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
                if (showApprovals) {
                    HouseSheet(onDismissRequest = { showApprovals = false }) {
                        TokenApprovalsSheetContent(
                            scan = tokenApprovals?.scan,
                            symbol = asset.symbol,
                            decimals = asset.decimals,
                        )
                    }
                }
            }
        }
        // 25 Dec: Activity sits at the top of Market,
        // open/close like Details — removed from below.
        item {
            val context = androidx.compose.ui.platform.LocalContext.current
            HouseDetailsExpander(
                title = stringResource(R.string.common_activity),
                testTag = "token-activity-expander",
                initiallyExpanded = false,
            ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                if (historyBoundsLabel != null) {
                    Text(
                        historyBoundsLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("history-bounds-label"),
                    )
                }
                // R2 (gap #4): unavailable vs empty are
                // distinct state blocks, copy verbatim.
                if (historyUnavailable) {
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_history_unavailable),
                        detail = stringResource(
                            R.string.portfolio_history_isn_t_available_on_this_network_yet_use_the_block_ex,
                        ),
                        modifier = Modifier.testTag("token-history-unavailable"),
                        // token085: document+clock, same art
                        // as empty Activity (was spectacles).
                        art = { EmptyStateArt(EmptyScene.ACTIVITY) },
                    )
                } else if (history.isEmpty()) {
                    HouseStateBlock(
                        compact = true,
                        heading = stringResource(R.string.portfolio_no_transactions_yet),
                        modifier = Modifier.testTag("token-history-empty"),
                        art = { EmptyStateArt(EmptyScene.ACTIVITY) },
                    )
                } else {
                    Text(stringResource(R.string.portfolio_exports_the_transactions_currently_loaded),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    // Anatomy loop 4: export is a quiet
                    // text door, not a full-width slab.
                    HouseTextButton(
                        label = stringResource(R.string.portfolio_export_csv),
                        pill = true,
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "history-export-csv",
                        onClick = {
                            CsvExportShare.shareHistory(
                                context = context,
                                items = history,
                                exportContext = HistoryCsvContext(
                                    chain = asset.chain,
                                    assetContract = asset.contract,
                                    assetSymbol = asset.symbol,
                                    assetDecimals = asset.decimals,
                                    assetUsdPrice = asset.usdPrice,
                                    fiatCurrency = fiatCurrency,
                                    fiatRate = fxRate,
                                ),
                            )
                        },
                    )
                }
            com.chameleonsi.wallet.history.ActivityLegGrouping.group(history).take(20).forEach { entry ->
                HistoryRow(entry, asset, fiatCurrency, fxRate)
            }
            HouseTextButton(
                label = stringResource(R.string.portfolio_see_all_activity),
                pill = true,
                testTag = "history-see-all",
                onClick = onSeeAllActivity,
            )
            }
            }
        }
        if (stats != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                    // Batch 3: shared professional Market
                    // section (windows/trades/composition/
                    // ratios), same pool chip + freshness.
                    TokenMarketSection(
                        stats = stats,
                        chainName = stats.chartChainId
                            ?.let {
                                com.chameleonsi.wallet.chains.Chain
                                    .byIdOrNull(it)?.name
                            } ?: asset.chain.name,
                        fiatCurrency = fiatCurrency,
                        fxRate = fxRate,
                        volumeDeltaH24 = marketUi?.volumeDeltaH24,
                        range = range,
                        points = points,
                        candles = candles,
                        details = tokenDetails,
                        showPoolMcapFdv = asset.contract != null,
                    )
                    // 25 Dec: no Stale/freshness badge under Market.
                }
            }
        } else if (loading) {
            item {
                // V7: the Market grid's shape while stats load,
                // so the position card below doesn't jump up
                // when they land. A failed load keeps the
                // headline's "Market data unavailable" state —
                // no skeleton stands in for an error.
                SkeletonStatsGrid()
            }
        // Makeover round 2: NO_DATA renders nothing here —
        // the headline's "No reliable price" is the one verdict.
        } else if (marketUi?.statsOutcome == com.chameleonsi.wallet.ui.StatsOutcome.FAILED) {
            item {
                // G11/UI2-8: failed stats load, Retry re-runs
                // the page's one refresh. token085: same
                // label+card anatomy as every other host's
                // unavailable Market (was a text+Retry row).
                TokenNoDataSection(
                    label = stringResource(R.string.portfolio_market),
                    testTag = "token-market-unavailable",
                    detail = stringResource(R.string.portfolio_update_failed),
                    detailTestTag = "freshness-stats",
                    onRetry = onRefresh,
                    retryTestTag = "token-stats-retry",
                )
            }
        } else if (!loading) {
            // 25 Dec: unavailable Market still shows its
            // button; tap reveals "No data available".
            item {
                TokenNoDataSection(
                    label = stringResource(R.string.portfolio_market),
                    testTag = "token-market-unavailable",
                )
            }
        }
        // PR-2: the Security section — contract assets only
        // (a native asset has no contract whose signals could
        // be read, the same rule that keeps it off the BTC
        // page), placed after the Market stats so the DU-2
        // order (price → chart → position) and the VR-3
        // treatment above are untouched. Renders only once
        // the VM's per-asset state exists — the G30 null rule
        // fixture harnesses rely on.
        if (asset.contract != null && tokenSecurity != null) {
            item {
                TokenSecuritySection(
                    security = tokenSecurity,
                    supplyDecimals = asset.decimals,
                    supplySymbol = asset.symbol,
                    details = tokenDetails,
                )
            }
        } else if (asset.contract == null) {
            // Native asset: no contract security signals,
            // but supply is a professional fact row set.
            item {
                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    modifier = Modifier.testTag("token-supply"),
                ) {
                    if (tokenDetails?.circulatingSupply == null &&
                        tokenDetails?.totalSupply == null &&
                        tokenDetails?.maxSupply == null
                    ) {
                        TokenNoDataSection(
                            label = stringResource(
                                R.string.portfolio_supply_holders,
                            ),
                            testTag = "token-supply-unavailable",
                        )
                    } else {
                        HouseSectionLabel(
                            stringResource(R.string.portfolio_supply_holders),
                        )
                        HouseGroupCard {
                            Column(
                                verticalArrangement = Arrangement
                                    .spacedBy(Spacing.md),
                            ) {
                                TokenSupplyRows(
                                    details = tokenDetails,
                                    symbol = asset.symbol,
                                    tagPrefix = "token-supply",
                                )
                            }
                        }
                    }
                }
            }
        }
        // Batch 3: About & links — contract/pool copy,
        // explorer/website/socials in-app, ATH/ATL, rank.
        item {
            TokenAboutSection(
                contractLabel = if (asset.contract != null) {
                    stringResource(R.string.portfolio_contract)
                } else {
                    null
                },
                contractAddress = asset.contract,
                poolAddress = stats?.pairAddress,
                explorerUrl = if (asset.contract != null &&
                    asset.chain.explorerBase.isNotBlank()
                ) {
                    asset.chain.explorerBase + "/token/" + asset.contract
                } else {
                    null
                },
                stats = stats,
                details = tokenDetails,
                fiatCurrency = fiatCurrency,
                fxRate = fxRate,
                onOpenUrl = { title, url -> browserPage = title to url },
            )
        }
    }
    } // UI2-8: RefreshableList (pull-to-refresh) around the list above.
}

/**
 * PR-3: the grouped token page's network switcher — the
 * shipped segmented grammar (the range control's surface
 * track, the active pill filled) widened to a scrollable row,
 * because a group can span more networks than a fixed row
 * holds (USDC's group is eleven). One pill per held variant,
 * registry order; the viewed network is the active pill and
 * is not clickable. Switching is a page swap, not a state
 * tweak: the host re-enters the detail destination with the
 * tapped variant's row, so every loader on the page (market,
 * approvals, cost basis, PR-2 security) re-runs for the
 * viewed network by the page's existing asset-keyed effects.
 */
@Composable
private fun TokenNetworkSwitcher(
    variants: List<AssetRow>,
    viewed: AssetRow,
    onSelect: (AssetRow) -> Unit,
) {
    // DS-1 (X1): the shared sliding segmented control in its
    // scrollable form — the pill travels to the viewed network
    // and scrolls with the row. Pills, tags and the page-swap
    // selection are as shipped (PR-3).
    com.chameleonsi.wallet.ui.SlidingSegmentedControl(
        items = variants,
        selected = variants.firstOrNull {
            it.chain.chainId == viewed.chain.chainId &&
                it.contract?.lowercase() == viewed.contract?.lowercase()
        } ?: variants.first(),
        onSelect = onSelect,
        modifier = Modifier.fillMaxWidth().testTag("token-network-switcher"),
        scrollable = true,
        itemModifier = { variant -> Modifier.testTag("token-network-${variant.chain.chainId}-${variant.contract?.lowercase() ?: "native"}") },
    ) { variant, active ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.sm),
        ) {
            ChainDot(variant.chain.chainId)
            Spacer(Modifier.width(Spacing.xs))
            Text(
                // Native + wrapped share a chain (ETH/WETH):
                // the member symbol disambiguates the pill.
                if (variants.count { it.chain.chainId == variant.chain.chainId } > 1) {
                    variant.chain.name + " · " + variant.symbol
                } else {
                    variant.chain.name
                },
                style = MaterialTheme.typography.labelLarge,
                // VA-15: active label from the token pair.
                color = if (active) {
                    com.chameleonsi.wallet.ui.theme.SegmentColors.OnActivePill
                } else {
                    segmentInactiveColor()
                },
            )
        }
    }
}

/**
 * PR-3: the position card's across-networks block — the
 * aggregate total (AssetGroupingPolicy over the variants'
 * real rows) above the per-network breakdown. Each breakdown
 * row is the network's own position, exact in its own
 * decimals and its own chain-scoped price, and (except the
 * viewed network, which is weighted and unclickable) a route
 * to that network's page. Figures mask under S1 exactly as
 * the card above does. An unpriced held variant never
 * silently joins the total: the policy marks the total
 * incomplete and the block says the total counts priced
 * holdings only; with nothing priced the total-value row
 * is absent — the amount total and the breakdown remain.
 */
@Composable
private fun GroupedPositionBlock(
    variants: List<AssetRow>,
    viewed: AssetRow,
    familySymbol: String? = null,
    incomplete: Boolean = false,
    hideBalances: Boolean,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    onSelectVariant: (AssetRow) -> Unit,
) {
    val aggregate = com.chameleonsi.wallet.ui.AssetGroupingPolicy.aggregate(
        variants.map { variant ->
            com.chameleonsi.wallet.ui.AssetGroupingPolicy.VariantPosition(
                chainId = variant.chain.chainId,
                rawBalance = variant.rawBalance,
                decimals = variant.decimals,
                usdValue = variant.usdValue,
            )
        },
    )
    Spacer(Modifier.height(Spacing.sm))
    HouseSectionLabel(stringResource(R.string.portfolio_across_networks))
    if (!aggregate.pricedComplete || incomplete) {
        Text(stringResource(R.string.portfolio_some_holdings_aren_t_priced_the_total_counts_priced_holdings),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    // The totals, in the card's own order (amount, then
    // value): the amount is the exact cross-chain sum (each
    // chain normalised by its own decimals in the policy);
    // the value row appears only when a priced total exists.
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(R.string.common_total),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                aggregate.totalAmount.stripTrailingZeros().toPlainString() +
                    " " + (familySymbol ?: variants.first().symbol),
                hideBalances,
            ),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    aggregate.totalUsd?.let { total ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(stringResource(R.string.portfolio_total_value),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    "≈ " + com.chameleonsi.wallet.ui.FiatMoney.formatAmount(total, fiatCurrency, fxRate),
                    hideBalances,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
    variants.forEach { variant ->
        val isViewed = variant.chain.chainId == viewed.chain.chainId &&
            variant.contract?.lowercase() == viewed.contract?.lowercase()
        Row(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = SizeTokens.TouchTarget)
                .then(
                    if (isViewed) {
                        Modifier
                    } else {
                        Modifier.clickable(role = Role.Button) { onSelectVariant(variant) }
                    },
                )
                .semantics(mergeDescendants = true) {}
                .testTag("token-position-network-${variant.chain.chainId}-${variant.contract?.lowercase() ?: "native"}"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChainDot(variant.chain.chainId)
            Spacer(Modifier.width(Spacing.sm))
            Text(
                // FIX1226-C: chain name first, never unnamed.
                com.chameleonsi.wallet.ui.AssetFamily.chainDisplayName(
                    variant.chain.chainId, variant.chain.name,
                ) + " · " + variant.symbol +
                    (com.chameleonsi.wallet.ui.AssetFamily.variantTagForEvm(
                        variant.chain.chainId, variant.contract,
                    )?.let { tag ->
                        " · " + if (tag == "Bridged") {
                            stringResource(R.string.family_bridged)
                        } else {
                            stringResource(R.string.family_wrapped)
                        }
                    } ?: ""),
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (isViewed) {
                        androidx.compose.ui.text.font.FontWeight.SemiBold
                    } else {
                        androidx.compose.ui.text.font.FontWeight.Normal
                    },
                ),
                color = if (isViewed) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            Text(
                com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                    formatTokenAmount(variant.rawBalance, variant.decimals, variant.symbol),
                    hideBalances,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            variant.usdValue?.let { value ->
                Spacer(Modifier.width(Spacing.sm))
                Text(
                    com.chameleonsi.wallet.ui.BalancePrivacy.mask(
                        "≈ " + com.chameleonsi.wallet.ui.FiatMoney.formatAmount(value, fiatCurrency, fxRate),
                        hideBalances,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/**
 * Batch 3 (minor12h item 5): professional token details —
 * shared by the EVM token page, the SPL page and the
 * non-EVM native page. Title-only label/value rows
 * (HouseInfoRow), rows omitted when the source does not
 * state the figure (never a "—" wall), source named on the
 * pool chip, remote strings sanitised, links https-only
 * opening in the in-app browser, copy via ClipboardGuard.
 * Order on every page stays price → chart → position;
 * these sections live below the position.
 */

/** Compact supply figure: 420.69T / 120.5M / 21,000,000. */
fun formatSupplyUnits(value: java.math.BigDecimal): String {
    val abs = value.abs()
    val (divisor, suffix) = when {
        abs >= java.math.BigDecimal("1000000000000") ->
            java.math.BigDecimal("1000000000000") to "T"
        abs >= java.math.BigDecimal("1000000000") ->
            java.math.BigDecimal("1000000000") to "B"
        abs >= java.math.BigDecimal("1000000") ->
            java.math.BigDecimal("1000000") to "M"
        abs >= java.math.BigDecimal("1000") ->
            java.math.BigDecimal("1000") to "K"
        else -> java.math.BigDecimal.ONE to ""
    }
    if (suffix.isEmpty()) {
        return java.text.NumberFormat.getNumberInstance(java.util.Locale.US)
            .apply { maximumFractionDigits = 4 }
            .format(value)
    }
    val scaled = value.divide(divisor, 2, java.math.RoundingMode.HALF_UP)
        .stripTrailingZeros()
    return scaled.toPlainString() + suffix
}

private fun ratioText(
    numerator: java.math.BigDecimal?,
    denominator: java.math.BigDecimal?,
): String? {
    if (numerator == null || denominator == null ||
        denominator.signum() <= 0 || numerator.signum() < 0
    ) {
        return null
    }
    val ratio = numerator.divide(
        denominator, 4, java.math.RoundingMode.HALF_UP,
    )
    return ratio.stripTrailingZeros().toPlainString() + "×"
}

private fun percentOfText(
    numerator: java.math.BigDecimal?,
    denominator: java.math.BigDecimal?,
): String? {
    if (numerator == null || denominator == null ||
        denominator.signum() <= 0 || numerator.signum() < 0
    ) {
        return null
    }
    val pct = numerator.multiply(java.math.BigDecimal(100)).divide(
        denominator, 2, java.math.RoundingMode.HALF_UP,
    )
    return pct.stripTrailingZeros().toPlainString() + "%"
}


/**
 * 25 Dec token orders: an unavailable section never
 * silently disappears. token085 (ChameleonSI phone, OSMO):
 * it renders in the CELO section anatomy — section label
 * + full-width group card — not a wrap-content pill whose
 * width changed with the label. Retry, when the host can
 * re-run the read, is full-width inside the same card.
 */
@Composable
fun TokenNoDataSection(
    label: String,
    testTag: String,
    detail: String? = null,
    detailTestTag: String? = null,
    onRetry: (() -> Unit)? = null,
    retryTestTag: String? = null,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.fillMaxWidth().testTag(testTag),
    ) {
        HouseSectionLabel(label)
        HouseGroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                Text(
                    detail ?: stringResource(
                        R.string.portfolio_no_data_available,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag(
                        detailTestTag ?: (testTag + "-text"),
                    ),
                )
                if (onRetry != null) {
                    HouseSecondaryButton(
                        label = stringResource(R.string.common_retry),
                        modifier = Modifier.fillMaxWidth(),
                        testTag = retryTestTag,
                        onClick = onRetry,
                    )
                }
            }
        }
    }
}

/**
 * 26 Dec exact gate: pool figures describe the pool's BASE
 * token. They render only when parse proved the base
 * ADDRESS is the viewed token (poolBaseIsToken == true).
 * Symbol equality and null/unknown never pass — a
 * same-symbol impostor base or a nameless GT pool cannot
 * wear this token's Market.
 */
internal fun poolDescribesToken(
    stats: com.chameleonsi.wallet.market.PairStats,
): Boolean = stats.poolBaseIsToken == true

@Composable
fun TokenMarketSection(
    stats: com.chameleonsi.wallet.market.PairStats,
    chainName: String,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    volumeDeltaH24: java.math.BigDecimal? = null,
    range: com.chameleonsi.wallet.market.ChartRange =
        com.chameleonsi.wallet.market.ChartRange.H24,
    points: List<com.chameleonsi.wallet.market.ChartPoint> = emptyList(),
    candles: List<com.chameleonsi.wallet.market.Candle> = emptyList(),
    // Native pages: the wrapped pair's mcap/FDV are the
    // wrapper's, so CoinGecko's native figures stand in.
    details: com.chameleonsi.wallet.market.TokenDetails? = null,
    showPoolMcapFdv: Boolean = true,
    tagPrefix: String = "",
    // Fix1226 B: the hero's live price — the SAME figure
    // the chart readout widens its Low/High with. The
    // unified page's hero is the group price while
    // stats.priceUsd is the pool's; widening Market with
    // the pool price and the chart with the hero price
    // printed two different Lows on one screen (CELO
    // header $0.0454 vs Market $0.0482). Null keeps the
    // stats price (EVM/SPL hosts, where hero == stats).
    livePrice: java.math.BigDecimal? = null,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val intFormat = java.text.NumberFormat.getIntegerInstance(java.util.Locale.US)
    val poolIsToken = poolDescribesToken(stats)
    // CoinGecko describes the token itself; pool mcap/FDV
    // only stand in when the pool base IS this token.
    val marketCap = details?.marketCapUsd
        ?: if (showPoolMcapFdv && poolIsToken) stats.marketCap else null
    val fdv = details?.fdvUsd
        ?: if (showPoolMcapFdv && poolIsToken) stats.fdv else null
    // Connect3h visual B3: facts grouped with hairlines.
    // Wave2 finer-details-only: surface keeps the important
    // figures (cap, FDV, liquidity, volume 24h, change 24h,
    // range high/low); finer rows (ratios, pool composition,
    // sub-day windows, trades, pool age) live one tap deeper
    // in the Details expander — same values/order, none deleted.
    val groups = mutableListOf<List<Pair<String, String>>>()
    val finerGroups = mutableListOf<List<Pair<String, String>>>()
    fun group(block: MutableList<Pair<String, String>>.() -> Unit) {
        val cells = mutableListOf<Pair<String, String>>()
        cells.block()
        if (cells.isNotEmpty()) groups += cells
    }
    fun finerGroup(block: MutableList<Pair<String, String>>.() -> Unit) {
        val cells = mutableListOf<Pair<String, String>>()
        cells.block()
        if (cells.isNotEmpty()) finerGroups += cells
    }
    group {
        marketCap?.let {
            add(context.getString(R.string.portfolio_market_cap) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
        fdv?.let {
            add(context.getString(R.string.portfolio_fdv) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
    }
    finerGroup {
        ratioText(fdv, marketCap)?.let {
            add(context.getString(R.string.portfolio_fdv_mcap) to it)
        }
    }
    group {
        if (poolIsToken) stats.liquidityUsd?.let {
            add(context.getString(R.string.portfolio_pool_liquidity) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
    }
    finerGroup {
        if (poolIsToken) percentOfText(stats.liquidityUsd, marketCap)?.let {
            add(context.getString(R.string.portfolio_liquidity_mcap) to it)
        }
        if (poolIsToken && stats.liquidityBase != null && stats.liquidityQuote != null &&
            stats.pairBaseSymbol != null && stats.pairQuoteSymbol != null
        ) {
            add(
                context.getString(R.string.portfolio_pool_composition) to
                    formatSupplyUnits(stats.liquidityBase) + " " +
                    com.chameleonsi.wallet.ui.TokenText.sanitize(stats.pairBaseSymbol) +
                    " / " + formatSupplyUnits(stats.liquidityQuote) + " " +
                    com.chameleonsi.wallet.ui.TokenText.sanitize(stats.pairQuoteSymbol),
            )
        }
    }
    group {
        if (poolIsToken) stats.volumeH24?.let {
            add(context.getString(R.string.portfolio_pool_volume_24h) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
    }
    finerGroup {
        if (poolIsToken) volumeDeltaH24?.let {
            add(context.getString(R.string.portfolio_volume_change_prior_24h) to
                formatChange(it))
        }
        if (poolIsToken) stats.volumeH6?.let {
            add(context.getString(R.string.portfolio_volume_6h) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
        if (poolIsToken) stats.volumeH1?.let {
            add(context.getString(R.string.portfolio_volume_1h) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
        if (poolIsToken) stats.volumeM5?.let {
            add(context.getString(R.string.portfolio_volume_5m) to
                formatUsdCompactSpec(it, fiatCurrency, fxRate))
        }
        if (poolIsToken) ratioText(stats.volumeH24, stats.liquidityUsd)?.let {
            add(context.getString(R.string.portfolio_volume_liquidity) to it)
        }
    }
    finerGroup {
        fun tradesRow(
            window: String,
            trades: Int?,
            buys: Int?,
            sells: Int?,
        ) {
            if (trades != null) {
                add(
                    context.getString(R.string.portfolio_trades_window, window) to
                        intFormat.format(trades.toLong()),
                )
            }
            if (buys != null && sells != null) {
                add(
                    context.getString(
                        R.string.portfolio_buys_sells_window, window,
                    ) to intFormat.format(buys.toLong()) + " / " +
                        intFormat.format(sells.toLong()),
                )
            }
        }
        if (poolIsToken) {
            tradesRow("24h", stats.tradesH24, stats.buysH24, stats.sellsH24)
        tradesRow("6h", stats.tradesH6, stats.buysH6, stats.sellsH6)
        tradesRow("1h", stats.tradesH1, stats.buysH1, stats.sellsH1)
            tradesRow("5m", stats.tradesM5, stats.buysM5, stats.sellsM5)
        }
    }
    finerGroup {
        stats.changeM5?.let {
            add(context.getString(R.string.portfolio_change_5m) to formatChange(it))
        }
        stats.changeH1?.let {
            add(context.getString(R.string.portfolio_change_1h) to formatChange(it))
        }
        stats.changeH6?.let {
            add(context.getString(R.string.portfolio_change_6h) to formatChange(it))
        }
    }
    group {
        stats.changeH24?.let {
            add(context.getString(R.string.portfolio_change_24h) to formatChange(it))
        }
        // Hero and Market print the same extremes: one
        // series source, no chart-pair gate (25 Dec).
        // Fix1226 B: and one live price (the hero's) —
        // see livePrice above.
        run {
            com.chameleonsi.wallet.market.RangeStatsPolicy
                .extremes(
                    points, candles,
                    livePrice = livePrice ?: stats.priceUsd,
                )?.let { extremes ->
                    val rangeName = com.chameleonsi.wallet.market
                        .RangeStatsPolicy.rangeLabel(range)
                    val (lowText, highText) =
                        formatTokenUnitPricePair(
                            extremes.low, extremes.high,
                            fiatCurrency, fxRate,
                        )
                    add(
                        context.getString(R.string.portfolio_high_range, rangeName) to
                            highText,
                    )
                    add(
                        context.getString(R.string.portfolio_low_range, rangeName) to
                            lowText,
                    )
                }
        }
    }
    finerGroup {
        if (poolIsToken) stats.pairCreatedAtMillis?.let { created ->
            com.chameleonsi.wallet.ui.PoolAge.format(created, System.currentTimeMillis())
                ?.let { age ->
                    add(context.getString(R.string.portfolio_pool_age) to age)
                }
        }
    }
    MarketGroups(groups, finerGroups, tagPrefix)
}

@Composable
internal fun MarketGroups(
    groups: List<List<Pair<String, String>>>,
    finerGroups: List<List<Pair<String, String>>>,
    tagPrefix: String,
) {
    if (groups.isEmpty() && finerGroups.isEmpty()) {
        TokenNoDataSection(
            label = stringResource(R.string.portfolio_market),
            testTag = tagPrefix + "token-market-unavailable",
        )
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.testTag(tagPrefix + "token-market"),
    ) {
        HouseSectionLabel(stringResource(R.string.portfolio_market))
        HouseGroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                groups.forEachIndexed { index, cells ->
                    if (index > 0) HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        cells.forEach { (label, value) ->
                            HouseInfoRow(label = label, value = value)
                        }
                    }
                }
            }
        }
        if (finerGroups.isNotEmpty()) {
            HouseDetailsExpander(testTag = tagPrefix + "token-market-details") {
                HouseGroupCard {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                        finerGroups.forEachIndexed { index, cells ->
                            if (index > 0) HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                                cells.forEach { (label, value) ->
                                    HouseInfoRow(label = label, value = value)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** remains070: native Market from CoinGecko details, same anatomy. */
@Composable
fun TokenDetailsMarketSection(
    details: com.chameleonsi.wallet.market.TokenDetails?,
    changeH24Fallback: java.math.BigDecimal?,
    range: com.chameleonsi.wallet.market.ChartRange,
    points: List<com.chameleonsi.wallet.market.ChartPoint>,
    candles: List<com.chameleonsi.wallet.market.Candle>,
    livePrice: java.math.BigDecimal?,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    tagPrefix: String = "",
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val groups = mutableListOf<List<Pair<String, String>>>()
    val finer = mutableListOf<List<Pair<String, String>>>()
    fun g(block: MutableList<Pair<String,String>>.()->Unit) {
        val c=mutableListOf<Pair<String,String>>(); c.block()
        if(c.isNotEmpty()) groups+=c
    }
    fun f(block: MutableList<Pair<String,String>>.()->Unit) {
        val c=mutableListOf<Pair<String,String>>(); c.block()
        if(c.isNotEmpty()) finer+=c
    }
    g {
        details?.marketCapUsd?.let { add(context.getString(R.string.portfolio_market_cap) to formatUsdCompactSpec(it,fiatCurrency,fxRate)) }
        details?.fdvUsd?.let { add(context.getString(R.string.portfolio_fdv) to formatUsdCompactSpec(it,fiatCurrency,fxRate)) }
    }
    f { ratioText(details?.fdvUsd, details?.marketCapUsd)?.let { add(context.getString(R.string.portfolio_fdv_mcap) to it) } }
    g { details?.volumeH24Usd?.let { add(context.getString(R.string.portfolio_volume_24h) to formatUsdCompactSpec(it,fiatCurrency,fxRate)) } }
    g {
        (changeH24Fallback ?: details?.change24hPct)?.let {
            add(context.getString(R.string.portfolio_change_24h) to formatChange(it))
        }
        val extremes = com.chameleonsi.wallet.market.RangeStatsPolicy.extremes(
            points, candles, livePrice = livePrice ?: details?.currentPriceUsd,
        )
        if (extremes != null) {
            val rangeName = com.chameleonsi.wallet.market.RangeStatsPolicy.rangeLabel(range)
            val (lowText, highText) = formatTokenUnitPricePair(extremes.low, extremes.high, fiatCurrency, fxRate)
            add(context.getString(R.string.portfolio_high_range, rangeName) to highText)
            add(context.getString(R.string.portfolio_low_range, rangeName) to lowText)
        } else if (range == com.chameleonsi.wallet.market.ChartRange.H24 &&
            details?.high24hUsd != null && details.low24hUsd != null) {
            val (lowText, highText) = formatTokenUnitPricePair(details.low24hUsd, details.high24hUsd, fiatCurrency, fxRate)
            add(context.getString(R.string.portfolio_high_range, "24h") to highText)
            add(context.getString(R.string.portfolio_low_range, "24h") to lowText)
        }
    }
    f {
        details?.change7dPct?.let { add(context.getString(R.string.portfolio_change_7d) to formatChange(it)) }
        details?.change30dPct?.let { add(context.getString(R.string.portfolio_change_30d) to formatChange(it)) }
    }
    MarketGroups(groups, finer, tagPrefix)
}

/** Supply fact rows from CoinGecko details (+ on-chain total). */
@Composable
fun TokenSupplyRows(
    details: com.chameleonsi.wallet.market.TokenDetails?,
    symbol: String,
    onChainTotalRaw: java.math.BigInteger? = null,
    supplyDecimals: Int = 18,
    tagPrefix: String = "token-security",
    // 25 Dec: holders where the source states a count.
    holdersCount: Long? = null,
) {
    val suffix = if (symbol.isBlank()) "" else " $symbol"
    details?.circulatingSupply?.let {
        HouseInfoRow(
            label = stringResource(R.string.portfolio_circulating_supply),
            value = formatSupplyUnits(it) + suffix,
            modifier = Modifier.testTag("$tagPrefix-circulating-supply"),
        )
    }
    // On-chain total wins; CoinGecko total is the fallback
    // (never both — two totals would read as a disagreement).
    val onChain = onChainTotalRaw?.let { raw ->
        com.chameleonsi.wallet.ui.TokenSecurityPolicy
            .formatSupply(raw, supplyDecimals)
    }
    when {
        onChain != null -> HouseInfoRow(
            label = stringResource(R.string.portfolio_total_supply),
            value = onChain + suffix,
            modifier = Modifier.testTag("$tagPrefix-total-supply"),
        )
        details?.totalSupply != null -> HouseInfoRow(
            label = stringResource(R.string.portfolio_total_supply),
            value = formatSupplyUnits(details.totalSupply) + suffix,
            modifier = Modifier.testTag("$tagPrefix-total-supply"),
        )
    }
    details?.maxSupply?.let {
        HouseInfoRow(
            label = stringResource(R.string.portfolio_max_supply),
            value = formatSupplyUnits(it) + suffix,
            modifier = Modifier.testTag("$tagPrefix-max-supply"),
        )
    }
    holdersCount?.let { count ->
        HouseInfoRow(
            label = stringResource(R.string.portfolio_holders),
            value = java.text.NumberFormat
                .getIntegerInstance(java.util.Locale.US).format(count),
            modifier = Modifier.testTag("$tagPrefix-holders"),
        )
    }
}

@Composable
private fun TokenLinkRow(
    label: String,
    value: String,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .heightIn(min = SizeTokens.TouchTarget)
            .clickable(role = Role.Button) { onClick() }
            .semantics(mergeDescendants = true) {}
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(end = Spacing.lg),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Icon(
            AppIcons.ChevronRightOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private fun athAtlText(
    priceUsd: java.math.BigDecimal?,
    changePct: java.math.BigDecimal?,
    dateMillis: Long?,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
): String? {
    if (priceUsd == null) return null
    val parts = mutableListOf(formatTokenUnitPrice(priceUsd, fiatCurrency, fxRate))
    changePct?.let { parts += formatChange(it) }
    // 25 Dec: ATH/ATL highs/lows carry no date.
    return parts.joinToString(" · ")
}

/**
 * About & links: contract/mint + pool copy, explorer,
 * website/socials (DexScreener base-side + CoinGecko,
 * deduped), DexScreener pair, ATH/ATL, rank, description.
 * Renders nothing when there is nothing honest to show.
 */
@Suppress("LongMethod") // one About section, rows only
@Composable
fun TokenAboutSection(
    contractLabel: String?,
    contractAddress: String?,
    poolAddress: String?,
    explorerUrl: String?,
    stats: com.chameleonsi.wallet.market.PairStats?,
    details: com.chameleonsi.wallet.market.TokenDetails?,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    onOpenUrl: (String, String) -> Unit,
    tagPrefix: String = "",
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberHapticPerformer()
    val links = ((stats?.links ?: emptyList()) + (details?.links ?: emptyList()))
        .distinctBy { it.url }
        .distinctBy { it.label.lowercase() }
        .take(4)
    val ath = athAtlText(
        details?.athUsd, details?.athChangePct, details?.athDateMillis,
        fiatCurrency, fxRate,
    )
    val atl = athAtlText(
        details?.atlUsd, details?.atlChangePct, details?.atlDateMillis,
        fiatCurrency, fxRate,
    )
    val hasRows = contractAddress != null ||
        explorerUrl != null || links.isNotEmpty() ||
        ath != null || atl != null ||
        details?.marketCapRank != null || !details?.description.isNullOrBlank()
    if (!hasRows) {
        TokenNoDataSection(
            label = stringResource(R.string.portfolio_about_links),
            testTag = tagPrefix + "token-about-unavailable",
        )
        return
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.testTag(tagPrefix + "token-about"),
    ) {
        // 25 Dec: About & links opens/closes with the same
        // arrow as Details, unified every token.
        HouseDetailsExpander(
            title = stringResource(R.string.portfolio_about_links),
            testTag = tagPrefix + "token-about-expander",
            initiallyExpanded = true,
        ) {
        HouseGroupCard {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                if (contractAddress != null && contractLabel != null) {
                    // 26 Dec 2026 (ChameleonSI): contract in
                    // full at normal size, never shortened
                    // to a preview. Tap copies the whole
                    // address.
                    Column(
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = SizeTokens.TouchTarget)
                            .clickable(role = Role.Button) {
                                com.chameleonsi.wallet.ui.ClipboardGuard.copyPublic(
                                    context, "contract address", contractAddress,
                                )
                                haptics.perform(Haptics.Action.COPY)
                            }
                            .semantics(mergeDescendants = true) {}
                            .testTag(tagPrefix + "token-about-contract"),
                        verticalArrangement = Arrangement.spacedBy(Spacing.xs),
                    ) {
                        Text(
                            contractLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            contractAddress,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontFamily = com.chameleonsi.wallet.ui.theme.MonoFamily,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = Int.MAX_VALUE,
                            softWrap = true,
                        )
                    }
                }
                // 25 Dec trim: pool row removed (excess).
                if (explorerUrl != null) {
                    TokenLinkRow(
                        label = stringResource(R.string.portfolio_explorer),
                        value = com.chameleonsi.wallet.ui.TokenText.sanitize(
                            explorerUrl.removePrefix("https://")
                                .substringBefore('/'),
                        ),
                        tag = tagPrefix + "token-about-explorer",
                    ) { onOpenUrl("Explorer", explorerUrl) }
                }
                links.forEach { link ->
                    val label = com.chameleonsi.wallet.ui.TokenText
                        .sanitize(link.label)
                    TokenLinkRow(
                        label = label,
                        value = com.chameleonsi.wallet.ui.TokenText.sanitize(
                            link.url.removePrefix("https://")
                                .substringBefore('/'),
                        ),
                        tag = tagPrefix + "token-about-link-" +
                            label.lowercase().replace(' ', '-'),
                    ) { onOpenUrl(label, link.url) }
                }
                // 25 Dec trim: DexScreener pair row removed.
                ath?.let {
                    HouseInfoRow(
                        label = stringResource(R.string.portfolio_all_time_high),
                        value = it,
                        modifier = Modifier.testTag(tagPrefix + "token-about-ath"),
                    )
                }
                atl?.let {
                    HouseInfoRow(
                        label = stringResource(R.string.portfolio_all_time_low),
                        value = it,
                        modifier = Modifier.testTag(tagPrefix + "token-about-atl"),
                    )
                }
                details?.marketCapRank?.let { rank ->
                    HouseInfoRow(
                        label = stringResource(R.string.portfolio_market_cap_rank),
                        value = "#$rank",
                        modifier = Modifier.testTag(tagPrefix + "token-about-rank"),
                    )
                }
                details?.description?.takeIf { it.isNotBlank() }?.let { text ->
                    Text(
                        com.chameleonsi.wallet.ui.TokenText.sanitize(text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        // 25 Dec: description never cropped.
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.testTag(
                            tagPrefix + "token-about-description",
                        ),
                    )
                }
            }
        }
        }
    }
}

/**
 * PR-2: the token page Security section — TokenSecurityPolicy's
 * worded signals as SheetFact rows, one per signal, in the
 * policy's order. A CHECKED signal is a fact row; a
 * COULDNT_CHECK signal is the same row carrying the VU7 chip
 * instead of a value — the section never renders a guessed
 * figure or an unchecked signal as safe. While the first
 * reads run, the section is its label plus the checking line
 * (the G12 footer's grammar); a settled load always lands on
 * rows, because the VM's fallback facts settle every signal
 * into a word or a chip.
 */
@Composable
fun TokenSecuritySection(
    security: com.chameleonsi.wallet.ui.TokenSecurityUi?,
    // SA-01 batch 7: null resolves the localised
    // default inside the composable (SolanaExtras
    // passes its own label, unchanged).
    label: String? = null,
    sectionTag: String = "token-security",
    // SIMP (token-detail enrichment): the viewed asset's
    // decimals + symbol, for the total-supply fact row.
    // Defaulted so the SPL host (SolanaExtras) composes
    // unchanged — its state never carries the raw facts,
    // so no row renders there either way.
    supplyDecimals: Int = 18,
    supplySymbol: String = "",
    // Batch 3: CoinGecko supply rows (circulating/max).
    details: com.chameleonsi.wallet.market.TokenDetails? = null,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
        modifier = Modifier.testTag(sectionTag),
    ) {
        HouseSectionLabel(label ?: stringResource(R.string.portfolio_security))
        val signals = security?.signals
        // token085 audit: Security rows live in the same
        // group card as Market/Supply/About on every host
        // (contract tokens showed flat rows, natives cards).
        HouseGroupCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        if (signals == null) {
            Text(stringResource(R.string.common_checking),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("$sectionTag-loading"),
            )
        } else {
            signals.forEach { signal -> TokenSecuritySignalRow(signal, sectionTag) }
            // SIMP: the raw facts behind the signals, as
            // plain rows under them — the total supply the
            // holder read parsed (the top-10 row's own
            // denominator) and, when the owner is held, the
            // owner's address in the app's short form (the
            // explorer's token page, one tap from the
            // identity sheet, carries it in full). Facts,
            // not verdicts: no chip, no tick; absent reads
            // render no row.
            TokenSupplyRows(
                details = details,
                symbol = supplySymbol,
                onChainTotalRaw = security?.totalSupplyRaw,
                supplyDecimals = security?.supplyDecimals ?: supplyDecimals,
                tagPrefix = sectionTag,
                holdersCount = security?.holdersCount,
            )
            security?.ownerAddress?.let { owner ->
                HouseInfoRow(
                    label = stringResource(R.string.portfolio_owner_address),
                    value = com.chameleonsi.wallet.ui.AddressFormat.preview(owner),
                    modifier = Modifier.testTag("$sectionTag-owner-address"),
                )
            }
        }
        }
        }
    }
}

/** PR-2: one security signal row (see TokenSecuritySection). */
@Composable
fun TokenSecuritySignalRow(
    signal: com.chameleonsi.wallet.ui.TokenSecurityPolicy.Signal,
    sectionTag: String = "token-security",
) {
    if (signal.state == com.chameleonsi.wallet.ui.TokenSecurityPolicy.State.CHECKED) {
        HouseInfoRow(
            label = signal.label,
            value = signal.value ?: "",
            modifier = Modifier.testTag("$sectionTag-${signal.key}"),
        )
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().testTag("$sectionTag-${signal.key}"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                signal.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(end = Spacing.lg),
            )
            HouseStatusPill(text = com.chameleonsi.wallet.ui.TokenSecurityPolicy.COULDNT_CHECK)
        }
    }
}

/**
 * G9 (T2): the Token identity sheet — the full evidence behind
 * the identity row: network, chain ID, the complete contract
 * address (wraps, never truncated; Copy takes the FULL string),
 * the verification state and its source, and the standing
 * caution that an address match is not a safety verdict.
 * Extracted so harness tests can capture it directly.
 */
@Composable
fun TokenIdentitySheetContent(
    asset: AssetRow,
    identity: com.chameleonsi.wallet.ui.TokenIdentityPolicy.Identity,
) {
    val haptics = rememberHapticPerformer()
    val clipboard = LocalClipboardManager.current
    val sheetContext = androidx.compose.ui.platform.LocalContext.current
    val openExplorer = com.chameleonsi.wallet.ui.rememberExplorerOpener()
    Column(
        modifier = Modifier.houseSheetPadding()
            .testTag("token-identity-sheet"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            com.chameleonsi.wallet.ui.TokenText.sanitize(asset.name.ifBlank { asset.symbol }),
            style = MaterialTheme.typography.titleLarge,
        )
        HouseInfoRow(stringResource(R.string.portfolio_network), asset.chain.name)
        HouseInfoRow(stringResource(R.string.portfolio_chain_id), asset.chain.chainId.toString())
        val contract = asset.contract
        if (contract != null) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(stringResource(R.string.common_contract_address),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // B13-02: grouped mono, the house address
                // grammar — the identity sheet is where the
                // contract is compared against an explorer.
                Text(
                    com.chameleonsi.wallet.ui.AddressFormat.grouped(contract),
                    style = MaterialTheme.typography.bodyMedium.asMono(),
                )
            }
            HouseSecondaryButton(
                label = stringResource(R.string.common_copy_address),
                testTag = "token-identity-copy",
                onClick = {
                    com.chameleonsi.wallet.ui.ClipboardGuard.copyPublic(sheetContext, "contract address", contract)
                    haptics.perform(Haptics.Action.COPY)
                },
            )
            // SIMP (token-detail enrichment): the contract's
            // page on the chain's own explorer — the same
            // explorerBase every Activity row already links
            // through, at its /token/ path (the NFT detail's
            // form). Rendered only when the chain names an
            // explorer; the link leaves the app, like every
            // explorer link in it.
            if (asset.chain.explorerBase.isNotBlank()) {
                HouseSecondaryButton(
                    label = stringResource(R.string.common_view_on_explorer),
                    testTag = "token-identity-explorer",
                    onClick = {
                        openExplorer("${asset.chain.explorerBase}/token/$contract")
                    },
                )
            }
            identity.statusText?.let { status ->
                HouseInfoRow(stringResource(R.string.portfolio_verification), status)
            }
        } else {
            HouseInfoRow(
                stringResource(R.string.portfolio_asset_type),
                stringResource(R.string.portfolio_native_asset),
            )
            // DSGN-307: native price provenance in the
            // identity sheet — Mantle's MNT names its proven
            // WMNT parity; other natives name their wrapped
            // pair (PriceService.nativePriceSourceLabel).
            HouseInfoRow(
                stringResource(R.string.portfolio_price_source),
                com.chameleonsi.wallet.prices.PriceService
                    .nativePriceSourceLabel(asset.chain.chainId),
            )
        }
        HouseInfoRow(
            stringResource(R.string.portfolio_source),
            com.chameleonsi.wallet.ui.TokenIdentityPolicy.sourceText(identity.verification),
        )
        Text(
            com.chameleonsi.wallet.ui.TokenIdentityPolicy.SAFETY_NOTE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
    }
}

/**
 * G10: the token page's scrubbable chart — the plot and a readout
 * slot RESERVED above it (fixed height, so scrubbing never
 * shifts the layout).
 *
 * Gesture contract (spec §3): a 220 ms hold, or a horizontal-
 * dominant drag past touch slop, captures the gesture;
 * vertical-dominant movement yields to the page scroll and a
 * second pointer cancels. While scrubbing, the series is
 * FROZEN (refreshes queue behind the gesture instead of moving
 * the point under the finger) and the selection snaps to
 * recorded buckets only — ChartScrubPolicy decides Selected vs
 * Gap; a gap reads "No quote", never the nearest point dressed
 * up. Release clears the readout; the price headline is never
 * overwritten (recorded adaptation: V2's tween owns it).
 * Explore mode is the non-touch path to the same readout:
 * the plot's TalkBack custom actions (First/Previous/Next/
 * Latest) step the selection through the recorded points.
 * There are no visible stepper buttons (batch 3).
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ScrubbableChart(
    points: List<com.chameleonsi.wallet.market.ChartPoint>,
    candles: List<com.chameleonsi.wallet.market.Candle>,
    showCandles: Boolean,
    range: com.chameleonsi.wallet.market.ChartRange,
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency,
    fxRate: java.math.BigDecimal,
    // VR-3: the line chart's accent (the token page passes
    // its page accent); null keeps the direction colour.
    accentColor: androidx.compose.ui.graphics.Color? = null,
    // DEEP POLISH / PR-B: the scrub-selection report - the
    // selected point's close while a selection stands, null
    // when it clears. Defaulted null so fixture call sites
    // compile unchanged; the token page passes it to drive
    // its headline (ScrubPricePolicy).
    onScrubPrice: ((java.math.BigDecimal?) -> Unit)? = null,
    // RECHECK F1: points are the QA2-003 checkpoint fallback —
    // no hourly gap-breaking, nearest-checkpoint scrub.
    coarseSeries: Boolean = false,
    livePrice: java.math.BigDecimal? = null,
) {
    val haptics = rememberHapticPerformer()
    val policy = com.chameleonsi.wallet.market.ChartScrubPolicy
    // The gesture coroutine outlives individual compositions:
    // it reads the series through these updated-state holders
    // (and the frozen state below), never a captured snapshot.
    val currentPoints by androidx.compose.runtime.rememberUpdatedState(points)
    val currentCandles by androidx.compose.runtime.rememberUpdatedState(candles)
    var frozenPoints by remember { mutableStateOf<List<com.chameleonsi.wallet.market.ChartPoint>?>(null) }
    var frozenCandles by remember { mutableStateOf<List<com.chameleonsi.wallet.market.Candle>?>(null) }
    val livePoints = frozenPoints ?: points
    val liveCandles = frozenCandles ?: candles
    var linePick by remember(range, showCandles) {
        mutableStateOf<com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick?>(null)
    }
    var candlePick by remember(range, showCandles) {
        mutableStateOf<com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick?>(null)
    }
    var scrubbing by remember { mutableStateOf(false) }
    var exploreIndex by remember(range, showCandles) { mutableStateOf<Int?>(null) }
    // DS-6: the tooltip bubble's measured geometry — the plot's
    // own size and the bubble's, feeding ChartTooltipPolicy's
    // placement (the bubble follows the scrub point, not just
    // the plot's top edge).
    var plotSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var bubbleSize by remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    val seriesSize = if (showCandles) liveCandles.size else livePoints.size
    // SA-06: one snapshot of the delegated Explore index for
    // every readout below, so each null check smart-casts
    // and the branches can never disagree mid-composition.
    val exploreSnapshot = exploreIndex
    // The selection the readout + markers show: an active scrub
    // pick wins; Explore's stepped index is the resting one.
    val selectedLineIndex: Int? = when {
        scrubbing -> (linePick as? com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Selected)?.index
        exploreSnapshot != null && !showCandles -> exploreSnapshot
        else -> null
    }
    val selectedCandleIndex: Int? = when {
        scrubbing -> (candlePick as? com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Selected)?.index
        exploreSnapshot != null && showCandles -> exploreSnapshot
        else -> null
    }
    // PR-B: report the selection's close to the host. The
    // indices above are null whenever no selection stands
    // (not scrubbing, no Explore step), so the report is the
    // close while scrubbing/exploring and null on release -
    // the host's headline target follows (ScrubPricePolicy)
    // and the spring settles back to the live price. A gap
    // pick selects no index, so it reports null: the
    // headline never shows a price for a bucket that has no
    // quote.
    val scrubClose: java.math.BigDecimal? = when {
        selectedLineIndex != null && livePoints.isNotEmpty() ->
            livePoints[selectedLineIndex.coerceIn(livePoints.indices)].close
        selectedCandleIndex != null && liveCandles.isNotEmpty() ->
            liveCandles[selectedCandleIndex.coerceIn(liveCandles.indices)].close
        else -> null
    }
    LaunchedEffect(scrubClose) { onScrubPrice?.invoke(scrubClose) }

    Column {
        // The reserved readout slot: idle extremes, scrub
        // readout, or Explore readout — same height throughout.
        Box(
            modifier = Modifier.fillMaxWidth().height(SizeTokens.ThemeGlyph)
                .testTag("chart-readout")
                // BUGFIX B4b (CORE-380): scrub/Explore readout
                // is announced as it changes.
                .semantics { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.CenterStart,
        ) {
            when {
                scrubbing && !showCandles -> when (val pick = linePick) {
                    is com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Selected -> {
                        val p = livePoints[pick.index]
                        val ret = com.chameleonsi.wallet.market.ChartScrubPolicy.formatReturn(
                            com.chameleonsi.wallet.market.ChartScrubPolicy.returnVsFirst(
                                livePoints.first().close, p.close,
                            ),
                        )
                        Text(
                            policy.formatTimestamp(p.epochSeconds) + " · " +
                                formatTokenUnitPrice(p.close, fiatCurrency, fxRate) +
                                (ret?.let { " · $it" } ?: ""),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Gap ->
                        Text(
                            stringResource(
                                R.string.portfolio_no_quote_at,
                                policy.formatTimestamp(pick.atSeconds),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    else -> Unit
                }
                scrubbing && showCandles -> when (val pick = candlePick) {
                    is com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Selected -> {
                        val c = liveCandles[pick.index]
                        Text(
                            stringResource(
                                if (pick.forming) {
                                    R.string.portfolio_candle_readout_last
                                } else {
                                    R.string.portfolio_candle_readout_close
                                },
                                policy.formatBucket(c.epochSeconds, range),
                                formatTokenUnitPrice(c.open, fiatCurrency, fxRate),
                                formatTokenUnitPrice(c.high, fiatCurrency, fxRate),
                                formatTokenUnitPrice(c.low, fiatCurrency, fxRate),
                                formatTokenUnitPrice(c.close, fiatCurrency, fxRate),
                                c.volume?.let { formatUsdCompact(it, fiatCurrency, fxRate) } ?: "—",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    is com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Gap ->
                        Text(
                            stringResource(
                                R.string.portfolio_no_quote_at,
                                policy.formatTimestamp(pick.atSeconds),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    else -> Unit
                }
                exploreSnapshot != null && !showCandles && livePoints.isNotEmpty() -> {
                    val p = livePoints[exploreSnapshot.coerceIn(livePoints.indices)]
                    val ret = com.chameleonsi.wallet.market.ChartScrubPolicy.formatReturn(
                        com.chameleonsi.wallet.market.ChartScrubPolicy.returnVsFirst(
                            livePoints.first().close, p.close,
                        ),
                    )
                    Text(
                        policy.formatTimestamp(p.epochSeconds) + " · " +
                            formatTokenUnitPrice(p.close, fiatCurrency, fxRate) +
                            (ret?.let { " · $it" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                exploreSnapshot != null && showCandles && liveCandles.isNotEmpty() -> {
                    val idx = exploreSnapshot.coerceIn(liveCandles.indices)
                    val c = liveCandles[idx]
                    Text(
                        stringResource(
                            if (idx == liveCandles.lastIndex) {
                                R.string.portfolio_candle_readout_last
                            } else {
                                R.string.portfolio_candle_readout_close
                            },
                            policy.formatBucket(c.epochSeconds, range),
                            formatTokenUnitPrice(c.open, fiatCurrency, fxRate),
                            formatTokenUnitPrice(c.high, fiatCurrency, fxRate),
                            formatTokenUnitPrice(c.low, fiatCurrency, fxRate),
                            formatTokenUnitPrice(c.close, fiatCurrency, fxRate),
                            c.volume?.let { formatUsdCompact(it, fiatCurrency, fxRate) } ?: "—",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                else -> {
                    // Idle extremes: true traded extremes
                    // (candles when held) in BOTH styles, so
                    // hero Low/High always match Market
                    // High/Low — one source (25 Dec).
                    val extremes = com.chameleonsi.wallet.market
                        .RangeStatsPolicy.extremes(
                            livePoints,
                            liveCandles,
                            livePrice = livePrice,
                        )?.let { it.low to it.high }
                    if (extremes != null) {
                        // Fix1226 B: one decimal count for
                        // the pair (Low $0.0454 / High
                        // $0.0570, never $0.057).
                        val (lowText, highText) =
                            formatTokenUnitPricePair(
                                extremes.first, extremes.second,
                                fiatCurrency, fxRate,
                            )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                com.chameleonsi.wallet.ui.MoneyScreensPolicy.lowLabel(
                                    lowText,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                com.chameleonsi.wallet.ui.MoneyScreensPolicy.highLabel(
                                    highText,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        com.chameleonsi.wallet.ui.MoneyScreensPolicy.chartSparseLine(seriesSize)?.let { line ->
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("chart-sparse-note"),
            )
        }
        // MK-2 (teardown move 8): the scrub tooltip bubble's
        // content — the selected point's price + time, computed
        // from the same selection the readout shows. The bubble
        // itself is drawn inside the plot below with its
        // semantics CLEARED: it is a visual supplement only, and
        // the readout slot above remains the one accessible
        // representation (G10's contract, unchanged).
        // DS-6: the bubble's third component is the selected
        // point's vertical anchor — its position on the chart's
        // own scale (ChartTooltipPolicy replicates the
        // renderers' scales over the same recorded points), so
        // the bubble can sit beside the point. A gap pick has
        // no point: its anchor is null and the bubble keeps
        // the shipped top placement.
        val bubble: Triple<String, Float, Float?>? = run {
            if (showCandles) {
                val span = policy.candleSpanSeconds(liveCandles, range)
                when {
                    scrubbing && candlePick is com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Gap -> {
                        val at = (candlePick as com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Gap).atSeconds
                        if (span > 0L && liveCandles.isNotEmpty()) {
                            Triple(
                                policy.formatTimestamp(at),
                                ((at - liveCandles.first().epochSeconds).toFloat() / span.toFloat()),
                                null,
                            )
                        } else {
                            null
                        }
                    }
                    selectedCandleIndex != null && liveCandles.isNotEmpty() && span > 0L -> {
                        val c = liveCandles[selectedCandleIndex.coerceIn(liveCandles.indices)]
                        val anchor = com.chameleonsi.wallet.market.ChartTooltipPolicy
                            .candleScale(liveCandles)?.let { (min, max, area) ->
                                com.chameleonsi.wallet.market.ChartTooltipPolicy
                                    .yFraction(c.close.toFloat(), min, max) * area
                            }
                        Triple(
                            formatTokenUnitPrice(c.close, fiatCurrency, fxRate) + " · " +
                                policy.formatBucket(c.epochSeconds, range),
                            ((c.epochSeconds - liveCandles.first().epochSeconds).toFloat() / span.toFloat()),
                            anchor,
                        )
                    }
                    else -> null
                }
            } else {
                val span = policy.lineSpanSeconds(livePoints, range)
                when {
                    scrubbing && linePick is com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Gap -> {
                        val at = (linePick as com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Gap).atSeconds
                        if (span > 0L && livePoints.isNotEmpty()) {
                            Triple(
                                policy.formatTimestamp(at),
                                ((at - livePoints.first().epochSeconds).toFloat() / span.toFloat()),
                                null,
                            )
                        } else {
                            null
                        }
                    }
                    selectedLineIndex != null && livePoints.isNotEmpty() && span > 0L -> {
                        val p = livePoints[selectedLineIndex.coerceIn(livePoints.indices)]
                        val anchor = com.chameleonsi.wallet.market.ChartTooltipPolicy
                            .lineScale(livePoints.map { it.close })?.let { (min, max) ->
                                com.chameleonsi.wallet.market.ChartTooltipPolicy
                                    .yFraction(p.close.toFloat(), min, max)
                            }
                        Triple(
                            formatTokenUnitPrice(p.close, fiatCurrency, fxRate) + " · " +
                                policy.formatTimestamp(p.epochSeconds),
                            ((p.epochSeconds - livePoints.first().epochSeconds).toFloat() / span.toFloat()),
                            anchor,
                        )
                    }
                    else -> null
                }
            }
        }
        // BUGFIX B4b (CORE-380/RSRCH-270): the plot itself is
        // one accessible element — summary description plus
        // Previous/Next/First/Latest custom actions driving
        // the same Explore selection as the stepper buttons,
        // so TalkBack scrubbing needs no long-press gesture.
        val exploreReadout: String? = when {
            exploreSnapshot != null && !showCandles && livePoints.isNotEmpty() -> {
                val p = livePoints[exploreSnapshot.coerceIn(livePoints.indices)]
                policy.formatTimestamp(p.epochSeconds) + " · " +
                    formatTokenUnitPrice(p.close, fiatCurrency, fxRate)
            }
            exploreSnapshot != null && showCandles && liveCandles.isNotEmpty() -> {
                val c = liveCandles[exploreSnapshot.coerceIn(liveCandles.indices)]
                policy.formatBucket(c.epochSeconds, range) + " · " +
                    formatTokenUnitPrice(c.close, fiatCurrency, fxRate)
            }
            else -> null
        }
        // SA-01 batch 7: resolved here; the semantics
        // lambdas below are not composable.
        val previousPointLabel = stringResource(R.string.portfolio_previous_point)
        val nextPointLabel = stringResource(R.string.portfolio_next_point)
        val firstPointLabel = stringResource(R.string.portfolio_first_point)
        val latestPointLabel = stringResource(R.string.portfolio_latest_point)
        Box(
            modifier = Modifier.fillMaxWidth()
                .testTag("chart-plot")
                .semantics {
                    contentDescription = policy.chartDescription(
                        seriesSize, exploreIndex, exploreReadout,
                    )
                    stateDescription = policy.positionLabel(
                        exploreIndex, seriesSize,
                    )
                    customActions = listOf(
                        CustomAccessibilityAction(previousPointLabel) {
                            exploreIndex = policy.steppedIndex(
                                exploreIndex, -1, seriesSize,
                            )
                            exploreIndex != null
                        },
                        CustomAccessibilityAction(nextPointLabel) {
                            exploreIndex = policy.steppedIndex(
                                exploreIndex, 1, seriesSize,
                            )
                            exploreIndex != null
                        },
                        CustomAccessibilityAction(firstPointLabel) {
                            if (seriesSize > 0) exploreIndex = 0
                            seriesSize > 0
                        },
                        CustomAccessibilityAction(latestPointLabel) {
                            if (seriesSize > 0) {
                                exploreIndex = seriesSize - 1
                            }
                            seriesSize > 0
                        },
                    )
                }
                .onSizeChanged { plotSize = it }
                .pointerInput(range, showCandles) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val slop = viewConfiguration.touchSlop
                        var captured = false
                        var lastTickAt = 0L
                        fun handleMove(pos: Offset) {
                            if (size.width <= 0) return
                            val fraction = (pos.x / size.width).coerceIn(0f, 1f)
                            val pts = frozenPoints ?: currentPoints
                            val cds = frozenCandles ?: currentCandles
                            if (showCandles) {
                                val span = policy.candleSpanSeconds(cds, range)
                                if (span <= 0L || cds.isEmpty()) return
                                val target = policy.timeAtFraction(cds.first().epochSeconds, span, fraction)
                                val pick = policy.pickCandle(cds, range, target)
                                val changed = pick != candlePick
                                candlePick = pick
                                if (changed && pick is com.chameleonsi.wallet.market.ChartScrubPolicy.CandlePick.Selected) {
                                    val now = System.currentTimeMillis()
                                    if (policy.shouldTick(lastTickAt, now)) {
                                        lastTickAt = now
                                        haptics.perform(Haptics.Action.SCRUB_TICK)
                                    }
                                }
                            } else {
                                val span = policy.lineSpanSeconds(pts, range)
                                if (span <= 0L || pts.isEmpty()) return
                                val target = policy.timeAtFraction(pts.first().epochSeconds, span, fraction)
                                val pick = if (coarseSeries) {
                                    policy.pickCoarseLine(pts, target)
                                } else {
                                    policy.pickLine(pts, range, target)
                                }
                                val changed = pick != linePick
                                linePick = pick
                                if (changed && pick is com.chameleonsi.wallet.market.ChartScrubPolicy.LinePick.Selected) {
                                    val now = System.currentTimeMillis()
                                    if (policy.shouldTick(lastTickAt, now)) {
                                        lastTickAt = now
                                        haptics.perform(Haptics.Action.SCRUB_TICK)
                                    }
                                }
                            }
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            if (event.changes.size > 1) break // second pointer cancels
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (change.changedToUp()) break
                            val dx = change.position.x - down.position.x
                            val dy = change.position.y - down.position.y
                            if (!captured) {
                                val heldMs = change.uptimeMillis - down.uptimeMillis
                                when {
                                    heldMs >= 220L && kotlin.math.abs(dx) < slop && kotlin.math.abs(dy) < slop -> {
                                        captured = true
                                        frozenPoints = currentPoints
                                        frozenCandles = currentCandles
                                        scrubbing = true
                                        change.consume()
                                        handleMove(change.position)
                                    }
                                    kotlin.math.abs(dx) > slop && kotlin.math.abs(dx) > kotlin.math.abs(dy) -> {
                                        captured = true
                                        frozenPoints = currentPoints
                                        frozenCandles = currentCandles
                                        scrubbing = true
                                        change.consume()
                                        handleMove(change.position)
                                    }
                                    kotlin.math.abs(dy) > slop && kotlin.math.abs(dy) >= kotlin.math.abs(dx) -> break // scroll wins
                                }
                            } else {
                                change.consume()
                                handleMove(change.position)
                            }
                        }
                        if (captured) {
                            // Release: readout clears, the frozen
                            // series thaws, live updates resume.
                            scrubbing = false
                            linePick = null
                            candlePick = null
                            frozenPoints = null
                            frozenCandles = null
                        }
                    }
                },
        ) {
            if (showCandles) {
                CandleChart(
                    candles = liveCandles,
                    timeWeighted = true,
                    // Mega token-chart: renderer step = the
                    // series' effective step, the same step
                    // scrub picks judge gaps by.
                    bucketStepSeconds = policy.effectiveStepSeconds(
                        liveCandles.map { it.epochSeconds }, range,
                    ),
                    spanSeconds = policy.candleSpanSeconds(liveCandles, range),
                    selectedIndex = selectedCandleIndex,
                    selectedColor = MaterialTheme.colorScheme.onSurface,
                )
            } else {
                PriceChart(
                    points = livePoints,
                    timeWeighted = true,
                    // RECHECK F1: gap-breaking is for bucketed
                    // OHLCV; the checkpoint fallback connects
                    // its checkpoints (its whole series).
                    gapAware = !coarseSeries,
                    bucketStepSeconds = policy.effectiveStepSeconds(
                        livePoints.map { it.epochSeconds }, range,
                    ),
                    spanSeconds = policy.lineSpanSeconds(livePoints, range),
                    selectedIndex = selectedLineIndex,
                    markerColor = MaterialTheme.colorScheme.onSurface,
                    lineColor = accentColor,
                )
            }
            // MK-2: the tooltip bubble, riding the top of the
            // plot at the selection's time fraction. The tag
            // sits on the wrapper; the bubble's own semantics
            // are cleared so no text node ever duplicates the
            // readout (see the computation above).
            bubble?.let { (text, fraction, anchor) ->
                val f = fraction.coerceIn(0.03f, 0.97f)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = Spacing.xs, vertical = Spacing.xs)
                        .offset {
                            androidx.compose.ui.unit.IntOffset(
                                0,
                                com.chameleonsi.wallet.market.ChartTooltipPolicy.bubbleTopPx(
                                    anchorYFraction = anchor,
                                    plotHeightPx = plotSize.height,
                                    bubbleHeightPx = bubbleSize.height,
                                    gapPx = Spacing.sm.roundToPx(),
                                ),
                            )
                        }
                        .testTag("chart-tooltip"),
                    verticalAlignment = Alignment.Top,
                ) {
                    Spacer(Modifier.weight(f))
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.clearAndSetSemantics {}
                            .onSizeChanged { bubbleSize = it },
                    ) {
                        Text(
                            text,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.xs),
                        )
                    }
                    Spacer(Modifier.weight(1f - f))
                }
            }
        }
        // Batch 3 (minor12h item 4): the visible Explore
        // stepper discs below the plot are removed at
        // ChameleonSI's direction. The non-touch path survives
        // as the plot's TalkBack custom actions
        // (Previous/Next/First/Latest) driving exploreIndex;
        // scrub-by-drag is unchanged.
    }
}

/**
 * G12: the approvals footer's read-only sheet — every active
 * spender for this token with its full address and its live
 * allowance ("Unlimited" for a max allowance). Read-only by
 * design: revoking lives in the Approvals manager, and this
 * page never offers a signing path.
 */
@Composable
fun TokenApprovalsSheetContent(
    scan: com.chameleonsi.wallet.approvals.TokenApprovalScan?,
    symbol: String,
    decimals: Int,
) {
    Column(
        modifier = Modifier.houseSheetPadding()
            .testTag("token-approvals-sheet"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        HouseSheetTitle(stringResource(R.string.portfolio_approvals_for, symbol))
        when (scan) {
            is com.chameleonsi.wallet.approvals.TokenApprovalScan.Ok -> {
                if (scan.active.isEmpty()) {
                    Text(
                        pluralStringResource(
                            R.plurals.portfolio_no_active_approvals,
                            scan.observedSpenders, scan.observedSpenders,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    scan.active.forEach { entry ->
                        Column(verticalArrangement = Arrangement.spacedBy(SizeTokens.RingStroke)) {
                            Text(
                                entry.spenderLabel ?: entry.spender,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (entry.spenderLabel != null) {
                                Text(
                                    entry.spender,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                if (entry.unlimited) {
                                    stringResource(R.string.portfolio_unlimited)
                                } else {
                                    stringResource(
                                        R.string.portfolio_allowance,
                                        formatTokenAmount(entry.allowance, decimals, symbol),
                                    )
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (entry.unlimited) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                        }
                    }
                    Text(
                        pluralStringResource(
                            R.plurals.portfolio_spenders_checked,
                            scan.observedSpenders, scan.observedSpenders,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            is com.chameleonsi.wallet.approvals.TokenApprovalScan.Failed -> Text(stringResource(R.string.portfolio_approvals_unavailable_the_check_could_not_be_completed),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            null -> Text(stringResource(R.string.common_checking),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Text(stringResource(R.string.portfolio_to_revoke_an_approval_use_the_approvals_manager_this_page_ne),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.sm))
    }
}

/**
 * History row v2 (B23): what actually happened, in money terms —
 * signed amount, fiat value when the price is known, a real status
 * word, and the counterparty. Tap opens the transaction in the
 * chain's block explorer.
 *
 * P5 (closing-critique F3): the row is FLAT — DU-3's row grammar
 * (content row + the hairline), not the tinted Card it shipped
 * with; DU-3 flattened the Activity feed and left this row, so
 * the token page was the last surface speaking the card dialect.
 * Content, strings and tap behaviour are B23's, unchanged.
 */
@Composable
private fun HistoryRow(
    item: HistoryItem,
    asset: AssetRow,
    // S2: display currency + rate (defaults reproduce USD output).
    fiatCurrency: com.chameleonsi.wallet.ui.FiatCurrency = com.chameleonsi.wallet.ui.FiatCurrency.USD,
    fxRate: java.math.BigDecimal = java.math.BigDecimal.ONE,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val openExplorer = com.chameleonsi.wallet.ui.rememberExplorerOpener()
    // AUD-050: an undated item says so (the feed's label) —
    // never an epoch date.
    val date = item.timestampMillis?.let {
        SimpleDateFormat("MMM d yyyy, HH:mm", Locale.US).format(Date(it))
    } ?: ActivityFeed.UNKNOWN_DATE_LABEL
    val decimals = if (item.isTokenTransfer) {
        item.tokenDecimals ?: asset.decimals
    } else {
        asset.chain.nativeDecimals
    }
    val symbol = if (item.isTokenTransfer) {
        item.tokenSymbol ?: asset.symbol
    } else {
        asset.chain.nativeSymbol
    }
    val amount = runCatching { BigInteger(item.valueRaw) }.getOrDefault(BigInteger.ZERO)
    val outgoing = item.direction == com.chameleonsi.wallet.history.Direction.OUT ||
        item.direction == com.chameleonsi.wallet.history.Direction.SELF
    val verb = when (item.direction) {
        com.chameleonsi.wallet.history.Direction.IN -> stringResource(R.string.portfolio_received)
        com.chameleonsi.wallet.history.Direction.OUT -> stringResource(R.string.portfolio_sent)
        com.chameleonsi.wallet.history.Direction.SELF -> stringResource(R.string.portfolio_sent_to_self)
    }
    val failed = !item.pending && !item.status.equals("ok", ignoreCase = true)
    val amountText = (if (failed) "" else if (outgoing) "−" else "+") +
        formatTokenAmount(amount, decimals, symbol)
    // The page's price belongs to the page's asset: use it only when
    // this item IS that asset (history is chain-level, so a USDC page
    // also lists native transfers — pricing those at $1 would lie).
    val priced = if (item.isTokenTransfer) {
        asset.contract != null && item.tokenContract.equals(asset.contract, ignoreCase = true)
    } else {
        asset.contract == null
    }
    val usdText = if (priced) {
        asset.usdPrice?.let { price ->
            val whole = java.math.BigDecimal(amount).movePointLeft(decimals)
            "≈ " + formatUsdPrice(whole.multiply(price), fiatCurrency, fxRate)
        }
    } else {
        null
    }
    val (statusText, statusColor) = when {
        item.pending -> stringResource(R.string.portfolio_pending) to com.chameleonsi.wallet.ui.theme.warningColor() // VA-05: text-safe warning
        item.status.equals("ok", ignoreCase = true) ->
            stringResource(R.string.portfolio_confirmed) to com.chameleonsi.wallet.ui.theme.successColor() // MK-3 muted success
        else -> stringResource(R.string.portfolio_failed) to MaterialTheme.colorScheme.error
    }
    Column(
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) {
            if (asset.chain.explorerBase.isNotBlank()) {
                openExplorer("${asset.chain.explorerBase}/tx/${item.hash}")
            }
        }.semantics(mergeDescendants = true) {},
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.md),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("$verb $symbol", style = MaterialTheme.typography.titleMedium)
                Text(
                    buildString {
                        append(date)
                        item.counterparty?.let { append(" · ${it.take(8)}…${it.takeLast(6)}") }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    amountText,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (failed) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else if (outgoing) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        com.chameleonsi.wallet.ui.theme.successColor()
                    },
                )
                Row {
                    usdText?.let {
                        Text(
                            "$it · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = statusColor,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}
