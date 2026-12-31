// balance figure full ink (REDO header)
package com.chameleonsi.wallet.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import androidx.compose.runtime.getValue
import com.chameleonsi.wallet.ui.icons.AppIcons

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.layout.Layout
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.asFigures
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.chains.Hex
import com.chameleonsi.wallet.chains.RpcClient
import com.chameleonsi.wallet.send.FeeTier
import com.chameleonsi.wallet.send.SendBlockedException
import com.chameleonsi.wallet.swap.PickerOption
import com.chameleonsi.wallet.swap.QuoteDiffPolicy
import com.chameleonsi.wallet.swap.QuoteFieldDiff
import com.chameleonsi.wallet.swap.SlippagePolicy
import com.chameleonsi.wallet.swap.SwapFlipPolicy
import com.chameleonsi.wallet.swap.SwapPickerPolicy
import com.chameleonsi.wallet.swap.SwapQuote
import com.chameleonsi.wallet.swap.SwapShortcutPolicy
import com.chameleonsi.wallet.swap.SwapTokenKey
import com.chameleonsi.wallet.tokens.TokenMetadata
import com.chameleonsi.wallet.tokens.TokenRegistry
import com.chameleonsi.wallet.ui.AmountEntryPolicy
import com.chameleonsi.wallet.ui.houseSheetPadding
import com.chameleonsi.wallet.ui.AmountEntryState
import com.chameleonsi.wallet.ui.AmountMode
import com.chameleonsi.wallet.ui.AssetRow
import com.chameleonsi.wallet.ui.Haptics
import com.chameleonsi.wallet.ui.HouseField
import com.chameleonsi.wallet.ui.HouseSheet
import com.chameleonsi.wallet.ui.SheetContainerPolicy
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.formatTokenAmount
import com.chameleonsi.wallet.ui.rememberHapticPerformer
import kotlinx.coroutines.launch
import java.math.BigInteger
import com.chameleonsi.wallet.ui.theme.Spacing

/**
 * Batch C (saved pair): a saved side carries its display
 * metadata — "chainId|contract|symbol|decimals|name" — so a
 * picked catalogue/search token that is neither held nor in
 * the bundled registry still restores verbatim instead of
 * silently re-defaulting (the old two-field key could only
 * resolve held/registry rows). The first two fields keep
 * SwapSavedPairPolicy's format, so pairs saved by older
 * builds still decode; they resolve via held/registry/native
 * exactly as before. Extracted from SwapScreen (register
 * pressure) and pure for unit tests.
 */
internal fun swapSavedKey(
    chainId: Long,
    contract: String?,
    symbol: String,
    name: String,
    decimals: Int,
    // 0.10.65: payload icon survives save/restore.
    iconUrl: String? = null,
): String = com.chameleonsi.wallet.ui.SwapSavedPairPolicy
    .encode(chainId, contract) +
    "|" + symbol.replace("|", "/") +
    "|" + decimals +
    "|" + name.replace("|", "/") +
    (iconUrl?.takeIf { it.isNotBlank() }
        ?.let { "|icon=" + it.replace("|", "%7C") } ?: "")

private data class SwapSavedSide(
    val chainId: Long,
    val contract: String?,
    val symbol: String?,
    val decimals: Int?,
    val name: String?,
    val iconUrl: String? = null,
)

private fun decodeSwapSavedSide(encoded: String?): SwapSavedSide? {
    val parts = encoded?.split("|") ?: return null
    val chainId = parts.getOrNull(0)?.toLongOrNull() ?: return null
    val tail = parts.drop(4)
    val iconPart = tail.lastOrNull { it.startsWith("icon=") }
    return SwapSavedSide(
        chainId = chainId,
        contract = parts.getOrNull(1)?.takeIf { it.isNotEmpty() },
        symbol = parts.getOrNull(2)?.takeIf { it.isNotEmpty() },
        decimals = parts.getOrNull(3)?.toIntOrNull(),
        name = tail.filter { it !== iconPart }.joinToString("|")
            .takeIf { it.isNotEmpty() },
        iconUrl = iconPart?.removePrefix("icon=")
            ?.replace("%7C", "|")?.takeIf { it.isNotEmpty() },
    )
}

private fun SwapSavedSide.matches(chainId: Long, contract: String?): Boolean =
    this.chainId == chainId &&
        (this.contract == null && contract == null ||
            this.contract != null &&
            contract.equals(this.contract, ignoreCase = true))

/** The saved From asset: the live held row when published,
 *  else a zero-balance reconstruction (native/registry, or
 *  the saved metadata) — never an invented symbol/decimals. */
internal fun swapSavedFromAsset(
    encoded: String?,
    assets: List<AssetRow>,
): AssetRow? {
    val side = decodeSwapSavedSide(encoded) ?: return null
    assets.firstOrNull { side.matches(it.chain.chainId, it.contract) }
        ?.let { return it }
    val chain = Chain.ALL.firstOrNull { it.chainId == side.chainId }
        ?: return null
    val registry = side.contract?.let {
        TokenRegistry.find(side.chainId, it)
    }
    val symbol = side.symbol ?: registry?.symbol
        ?: if (side.contract == null) chain.nativeSymbol else null
    val decimals = side.decimals ?: registry?.decimals
        ?: if (side.contract == null) chain.nativeDecimals else null
    if (symbol == null || decimals == null) return null
    return AssetRow(
        chain = chain, token = registry,
        symbol = symbol,
        name = side.name ?: registry?.name ?: chain.name,
        contract = side.contract,
        rawBalance = BigInteger.ZERO,
        decimals = decimals,
        usdPrice = null, usdValue = null,
        iconUrl = side.iconUrl,
    )
}

/** The saved To option, same resolution order as From. */
internal fun swapSavedToOption(
    encoded: String?,
    assets: List<AssetRow>,
): PickerOption? {
    val side = decodeSwapSavedSide(encoded) ?: return null
    val chain = Chain.ALL.firstOrNull { it.chainId == side.chainId }
        ?: return null
    buildToOptions(chain, assets)
        .firstOrNull { side.matches(it.key.chainId, it.key.contract) }
        ?.let { return it }
    val symbol = side.symbol ?: return null
    val decimals = side.decimals ?: return null
    return PickerOption(
        key = SwapTokenKey(side.chainId, side.contract),
        symbol = symbol,
        name = side.name ?: symbol,
        decimals = decimals,
        verified = side.contract == null ||
            com.chameleonsi.wallet.tokens.TokenRegistry.find(side.chainId, side.contract) != null ||
            side.contract in com.chameleonsi.wallet.nonevm.SplTokens.KNOWN_MINTS,
        iconUrl = side.iconUrl,
    )
}

/**
 * S7: the swap form's initial From asset. A token page's
 * preselection wins over the portfolio-order default — the same
 * rule SendScreen applies to its initialAsset. The page asset is
 * used directly, not looked up in [assets]: it is by construction
 * a held asset (the From list is the held assets), and using it
 * directly keeps the preselection intact even before balances
 * finish loading. Pure and pinned by SwapPreselectionTest.
 */
/** Anatomy B (VH-704): a chain whose swap venue is NOT_YET
 *  (Abstract/Manta/opBNB — "Swap not available yet") may be
 *  picked explicitly, but must never be the DEFAULT or a
 *  restored saved pair: the form opened on Abstract ETH→LINK
 *  and could not swap at all. */
fun swapChainUsableByDefault(chainId: Long): Boolean =
    com.chameleonsi.wallet.swap.SwapCataloguePolicy.venue(chainId) ==
        com.chameleonsi.wallet.swap.SwapCataloguePolicy.Venue.EXECUTABLE

fun swapInitialFromAsset(preselected: AssetRow?, assets: List<AssetRow>): AssetRow? {
    // An explicit token-page preselection wins even on a
    // not-yet chain — the user asked for that token and the
    // picker states the venue honestly.
    if (preselected != null) return preselected
    // BH-005/101 + VH-704: default From is the highest-value
    // held asset ON A USABLE CHAIN, never zero-balance ETH
    // while another is held, and never dust on a chain that
    // cannot swap. With nothing held on a usable chain the
    // default is Ethereum's native asset (usable, catalogue
    // full), then any usable-chain asset.
    val usable = assets.filter { swapChainUsableByDefault(it.chain.chainId) }
    return usable
        .filter { it.rawBalance.signum() > 0 }
        .maxWithOrNull(
            compareBy<AssetRow> { it.usdValue ?: java.math.BigDecimal.ZERO }
                .thenBy { it.rawBalance },
        )
        ?: usable.firstOrNull {
            it.chain.chainId == Chain.ETHEREUM.chainId && it.contract == null
        }
        ?: usable.firstOrNull()
        ?: assets.firstOrNull()
}

/** Anatomy B (VH-706): flip preserves the typed amount and
 *  the pair (swapped). The quote still dies and the
 *  over-balance/shortfall gates re-evaluate against the new
 *  From asset, so a preserved amount can never ride a stale
 *  quote or skip the insufficient-balance blocker. */
fun swapEntryAfterFlip(
    entry: com.chameleonsi.wallet.ui.AmountEntryState,
): com.chameleonsi.wallet.ui.AmountEntryState = entry

/** BH-101: SOL/TON picker options from live holdings —
 *  native SOL (sentinel -2) + held SPL, native TON
 *  (sentinel -3). Catalogue rows merge in the picker sheet. */
fun nonEvmSwapOptions(
    entries: List<WalletViewModel.NonEvmUi>,
    splHoldings: List<com.chameleonsi.wallet.nonevm.SplHolding>,
): List<PickerOption> = buildList {
    entries.firstOrNull { it.kind == "SOL" }?.let { sol ->
        add(
            PickerOption(
                key = SwapTokenKey(-2L, null),
                symbol = "SOL",
                name = "Solana",
                decimals = sol.decimals,
                verified = true,
                heldRaw = sol.balanceRaw,
                usdValue = sol.usdValue,
                source = com.chameleonsi.wallet.swap.SwapCatalogueService.SOURCE_SOL,
            ),
        )
    }
    splHoldings.filter { it.account.rawAmount.signum() > 0 }.forEach { holding ->
        add(
            PickerOption(
                key = SwapTokenKey(-2L, holding.account.mint),
                symbol = holding.symbol,
                name = holding.name,
                decimals = holding.account.decimals,
                verified = holding.account.mint in com.chameleonsi.wallet.nonevm.SplTokens.KNOWN_MINTS,
                heldRaw = holding.account.rawAmount,
                usdValue = holding.usdValue,
                source = com.chameleonsi.wallet.swap.SwapCatalogueService.SOURCE_SOL,
            ),
        )
    }
    entries.firstOrNull { it.kind == "TON" }?.let { ton ->
        add(
            PickerOption(
                key = SwapTokenKey(-17L, null),
                symbol = "TON",
                name = "TON",
                decimals = ton.decimals,
                verified = true,
                heldRaw = ton.balanceRaw,
                usdValue = ton.usdValue,
                source = com.chameleonsi.wallet.swap.SwapCatalogueService.SOURCE_TON,
            ),
        )
    }
}

/**
 * DU-6 (§5.4) built the quote's one-line summary here —
 * `quoteSummaryLine(rateText, feeText)`: the rate line, plus
 * " · Fee <fee>" when a fee figure existed. BF4 stopped
 * rendering the line (the minimum + freshness are the
 * surface now; the rate and fee live in the details).
 * AUD-104: the dead function and its pin test are removed;
 * this note is the record of the DU-6 line, per the
 * re-audit's direction that the record live in prose, not
 * in production code.
 */

/**
 * G4: a broadcast swap, carried into the shared result screen —
 * the reviewed intent's match fields plus the display details.
 */
private data class SwapResultUi(
    val hash: String,
    val chain: Chain,
    val amountText: String,
    val recipientText: String,
    val feeText: String?,
    val expectedTo: String,
    val expectedValue: BigInteger,
    val expectedDataHex: String,
    val startedAtMillis: Long,
    // Wave3 two-leg result: non-null destination = cross-chain.
    val destinationName: String? = null,
    val destinationMinText: String? = null,
    val provider: String =
        com.chameleonsi.wallet.swap.SwapQuote.SOURCE_LIFI,
)

/** G17: the inputs a held quote was fetched for. A re-quote
 *  whose inputs match the held quote's goes through the
 *  worse-quote diff gate; anything else replaces directly
 *  (in practice input changes invalidate the held quote at
 *  edit time, so the gate is exactly the re-quote path). */
private data class QuoteInputs(
    val fromKey: SwapTokenKey,
    val toKey: SwapTokenKey,
    val raw: BigInteger,
    val slippageFraction: Double,
)

/** G17: a worse replacement quote awaiting the user's decision.
 *  B5: [routes] is the ranked route list the replacement came
 *  from — accepting the diff installs it alongside the quote,
 *  so the route list on screen always matches the held quote. */
private data class PendingDiff(
    val newQuote: SwapQuote,
    val inputs: QuoteInputs,
    val diffs: List<QuoteFieldDiff>,
    val routes: List<SwapQuote> = emptyList(),
    val fetchedAtMillis: Long = 0L,
    val comparisons: List<com.chameleonsi.wallet.swap.CrossQuote> =
        emptyList(),
    val failures: List<String> = emptyList(),
)

private enum class SwapSide { FROM, TO }

private fun AssetRow.swapKey(): SwapTokenKey = SwapTokenKey(chain.chainId, contract)

private fun AssetRow.toPickerOption(): PickerOption = PickerOption(
    key = swapKey(),
    symbol = symbol,
    // Batch 2: variant tag rides the display name; symbol
    // and key stay the exact member's (signing identity).
    name = name + (com.chameleonsi.wallet.ui.AssetFamily.variantTagForEvm(
        chain.chainId, contract,
    )?.let { tag -> " · $tag" } ?: ""),
    decimals = decimals,
    // SA-06: let-binding instead of force-unwrap; a native
    // asset (no contract) stays verified.
    verified = contract?.let {
        TokenRegistry.find(chain.chainId, it) != null
    } ?: true,
    heldRaw = rawBalance,
    usdValue = usdValue,
    iconUrl = iconUrl,
)

/** The receive list for one chain: the native asset, every
 *  bundled-registry token, and any held token the registry
 *  does not carry (labelled unverified in the picker). */
private fun buildToOptions(forChain: Chain, assets: List<AssetRow>): List<PickerOption> {
    val held = assets.filter { it.chain.chainId == forChain.chainId }
    val out = mutableListOf<PickerOption>()
    val nativeHeld = held.firstOrNull { it.contract == null }
    out += PickerOption(
        key = SwapTokenKey(forChain.chainId, null),
        symbol = nativeHeld?.symbol ?: forChain.nativeSymbol,
        name = nativeHeld?.name ?: forChain.name,
        decimals = forChain.nativeDecimals,
        verified = true,
        heldRaw = nativeHeld?.rawBalance,
        usdValue = nativeHeld?.usdValue,
        iconUrl = nativeHeld?.iconUrl,
    )
    TokenRegistry.forChain(forChain.chainId).forEach { info ->
        val heldRow = held.firstOrNull { it.contract?.equals(info.contract, ignoreCase = true) == true }
        out += PickerOption(
            key = SwapTokenKey(forChain.chainId, info.contract),
            symbol = info.symbol,
            name = info.name + (com.chameleonsi.wallet.ui.AssetFamily.variantTagForEvm(
                forChain.chainId, info.contract,
            )?.let { tag -> " · $tag" } ?: ""),
            decimals = info.decimals,
            verified = true,
            heldRaw = heldRow?.rawBalance,
            usdValue = heldRow?.usdValue,
            iconUrl = heldRow?.iconUrl,
        )
    }
    held.filter { row ->
        row.contract?.let {
            TokenRegistry.find(forChain.chainId, it) == null
        } ?: false
    }
        .forEach { row ->
            out += PickerOption(
                key = row.swapKey(),
                symbol = row.symbol,
                name = row.name,
                decimals = row.decimals,
                verified = false,
                heldRaw = row.rawBalance,
                usdValue = row.usdValue,
                iconUrl = row.iconUrl,
            )
        }
    return out
}

/** The shipped default receive token (first USDC in the
 *  registry, else the first registry token), as an option. */
private fun defaultToOption(
    forChain: Chain,
    assets: List<AssetRow>,
    exclude: SwapTokenKey?,
): PickerOption? =
    buildToOptions(forChain, assets)
        .filter { exclude == null || !it.key.sameToken(exclude) }
        .firstOrNull { it.key.contract != null && it.symbol.contains("USDC") }
        ?: buildToOptions(forChain, assets)
            .firstOrNull { exclude == null || !it.key.sameToken(exclude) }

private fun BigInteger.toPlainDecimalText(decimals: Int): String =
    java.math.BigDecimal(this).movePointLeft(decimals)
        .stripTrailingZeros().toPlainString()

@OptIn(
    ExperimentalLayoutApi::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)
@Composable
fun SwapScreen(
    vm: WalletViewModel,
    onBack: () -> Unit,
    preselectedAsset: AssetRow? = null,
    // QA2-007: true when AppRoot hosts this screen AS a tab
    // root — the root "← Back" is then not rendered: there
    // is no screen beneath a tab root to go back to.
    isTabRoot: Boolean = false,
    onReceiveAsset: (AssetRow?) -> Unit = {},
) {
    val assets by vm.assets.collectAsState()
    val nonEvmEntries by vm.nonEvm.collectAsState()
    val splHoldings by vm.splHoldings.collectAsState()
    // G31: watch mode replaces this surface with the
    // explanatory state (the signing funnels refuse anyway).
    val watching by vm.watchAccount.collectAsState()
    // S2: display currency + rate (fallback-resolved by the VM).
    val fiatDisplay by vm.fiatDisplay.collectAsState()
    val scope = rememberCoroutineScope()
    // SA-01: derived/callback copy resolves through resources.
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = vm.services()
    val haptics = rememberHapticPerformer()
    // DS-1: the flip motion reads the house animator scale
    // here, in composition — the AnimatedContent transition
    // specs below capture this value (a transition-spec
    // lambda cannot read a composition local itself).
    val animatorScale = com.chameleonsi.wallet.ui.LocalAnimatorScale.current

    var fromAsset by remember(preselectedAsset) {
        mutableStateOf(swapInitialFromAsset(preselectedAsset, assets))
    }
    var chain by remember(preselectedAsset) { mutableStateOf(fromAsset?.chain ?: Chain.BASE) }
    var toOption by remember { mutableStateOf<PickerOption?>(null) }
    // DS-1: the flip's motion state — each flip turns the
    // flip icon another half-turn (the rotation accumulates,
    // so the icon always turns the same way, conveying the
    // exchange of sides) and the panels' selector faces
    // crossfade on the turn count's change.
    var flipTurns by remember { mutableStateOf(0) }
    // G16: the amount lives in the shared entry policy (the
    // G13 keypad + denomination toggle), not a text field.
    // BH-004: amount draft restored from in-memory VM
    // state after a lock; quote is never restored.
    var entry by androidx.compose.runtime.saveable.rememberSaveable(stateSaver = com.chameleonsi.wallet.ui.AmountEntrySaver) {
        mutableStateOf(vm.preservedSwapAmount ?: AmountEntryState())
    }
    var quote by remember { mutableStateOf<SwapQuote?>(null) }
    // swapquote082: when a quote lands, bring the route
    // visual fully into view on each new quote.
    val routeBringIntoView = remember { BringIntoViewRequester() }
    LaunchedEffect(quote?.id) {
        if (quote != null) routeBringIntoView.bringIntoView()
    }
    // B5 (R8): the ranked route list the held quote was
    // picked from — more than one entry only when LI.FI's
    // routes surface returned real alternatives.
    var routes by remember { mutableStateOf<List<SwapQuote>>(emptyList()) }
    // Mega cross-swap: Relay comparison quote for the same
    // pair/amount (net-of-gas, comparison-only — its
    // same-chain calldata embeds approvals the gate blocks,
    // so it is never selectable). Null until a manual
    // fetch answers; auto re-quotes never burn Relay's
    // throttled keyless quota.
    var relayComparison by remember {
        mutableStateOf<com.chameleonsi.wallet.swap.CrossQuote?>(null)
    }
    // Executable-autoroutes: cross-chain comparison rows
    // (non-executable ranked quotes) + clean source
    // failure lines from the concurrent autoroute fetch.
    var crossComparisons by remember {
        mutableStateOf<List<com.chameleonsi.wallet.swap.CrossQuote>>(emptyList())
    }
    var sourceFailures by remember {
        mutableStateOf<List<String>>(emptyList())
    }
    var ackEstimate by remember { mutableStateOf(false) }
    var quoteInputs by remember { mutableStateOf<QuoteInputs?>(null) }
    var pendingDiff by remember { mutableStateOf<PendingDiff?>(null) }
    // G17: once a worse re-quote has been presented (or kept
    // away from), the auto re-quote stays silent for the held
    // quote — otherwise dismissing the diff would re-present
    // it in a loop. Manual fetch and input changes re-arm it.
    var diffSuppressed by remember { mutableStateOf(false) }
    var slippage by remember { mutableStateOf<SlippagePolicy.Choice>(SlippagePolicy.Choice.Auto) }
    var showSlippage by remember { mutableStateOf(false) }
    // nochips079: no in-app numeric pad on Swap — the
    // amount is a decimal text field (system keyboard).
    var pickerSide by remember { mutableStateOf<SwapSide?>(null) }
    // news087 (ChameleonSI): the Ethereum pill is a chain
    // selector — chains only. It opened the token
    // picker before, so only tokens were displayed.
    var chainPickerSide by remember { mutableStateOf<SwapSide?>(null) }
    // BH-101: SOL/TON pick (or held default) opens the
    // existing Jupiter/STON.fi surface as a takeover.
    var nonEvmSwap by remember {
        mutableStateOf<WalletViewModel.NonEvmUi?>(null)
    }
    var userPickedFrom by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf(false) }
    var userPickedTo by androidx.compose.runtime.saveable
        .rememberSaveable { mutableStateOf(false) }
    // BH-114: selection survives rotation/recreation — the
    // amount entry was already saveable, the pair was not,
    // so a recreated screen re-defaulted and cleared it.
    // Fix1224 P3 (row 11): saved pair in prefs, written
    // only by pick/flip (SwapSavedPairPolicy). Account
    // switch keeps the pair; the amount draft clears in
    // the VM as before.
    var savedFromKey by androidx.compose.runtime.saveable
        .rememberSaveable {
            mutableStateOf(
                app.prefs.getString(
                    com.chameleonsi.wallet.ui.SwapSavedPairPolicy.KEY_FROM, null,
                ),
            )
        }
    var savedToKey by androidx.compose.runtime.saveable
        .rememberSaveable {
            mutableStateOf(
                app.prefs.getString(
                    com.chameleonsi.wallet.ui.SwapSavedPairPolicy.KEY_TO, null,
                ),
            )
        }
    LaunchedEffect(entry) {
        vm.preservedSwapAmount = entry
    }
    // swaprow080: the USD denomination button is removed, so
    // the amount always displays in token terms. A draft
    // restored in fiat display mode (pre-removal build) is
    // switched to token display; its authoritative buffer is
    // untouched, so the entered amount is preserved exactly
    // and the hero shows its token equivalent until edited.
    LaunchedEffect(Unit) {
        if (entry.mode != AmountMode.TOKEN) {
            entry = entry.copy(mode = AmountMode.TOKEN)
        }
    }
    fun persistSavedPair() {
        if (!com.chameleonsi.wallet.ui.SwapSavedPairPolicy.shouldWrite(
                com.chameleonsi.wallet.ui.SwapSavedPairPolicy.Origin.PICK,
            )
        ) return
        app.prefs.edit()
            .putString(
                com.chameleonsi.wallet.ui.SwapSavedPairPolicy.KEY_FROM,
                savedFromKey,
            )
            .putString(
                com.chameleonsi.wallet.ui.SwapSavedPairPolicy.KEY_TO,
                savedToKey,
            )
            .apply()
    }
    var unverifiedSide by remember { mutableStateOf<SwapSide?>(null) }
    var unverifiedCandidate by remember { mutableStateOf<PickerOption?>(null) }
    var addressCandidate by remember { mutableStateOf<Pair<Chain, String>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    // G4: a broadcast swap moves to the shared result screen.
    var result by remember { mutableStateOf<SwapResultUi?>(null) }
    var busy by remember { mutableStateOf(false) }
    var executing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // G16: the native pay asset's gas-aware maximum (Send's
    // figure), the base for its percentage shortcuts. Null
    // while unknown — the shortcuts stay disabled rather than
    // guessing a reserve (GPT-04 §1.1).
    var nativeMax by remember { mutableStateOf<BigInteger?>(null) }
    var nativeMaxFailed by remember { mutableStateOf(false) }
    // B17: first-use scam gate (once ever) + Defense calldata toggle.
    var gatePassed by remember { mutableStateOf(app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_GATE_SWAP, false)) }
    // B15/B18: quote freshness (30 s state machine) + the user's
    // own price-impact ceiling from Settings.
    var quoteAtMillis by remember { mutableStateOf(0L) }
    // RETEST10H SA-33: the 1s ticker is a State object the
    // screen body never reads directly — freshness and the
    // countdown text are derived states, so the whole Swap
    // screen no longer recomposes every second while a
    // quote is held. Only the freshness pill leaf reads the
    // per-second text; the body recomposes when the
    // freshness STATE changes (fresh/buffer/expired).
    val nowMillisState = remember {
        mutableStateOf(System.currentTimeMillis())
    }
    var ackSevere by remember { mutableStateOf(false) }
    var requoteFailed by remember { mutableStateOf(false) }
    val ceilingPct = app.prefs.getInt(
        com.chameleonsi.wallet.send.DefenseSettings.KEY_IMPACT_CEILING,
        com.chameleonsi.wallet.send.DefenseSettings.DEFAULT_IMPACT_CEILING,
    )
    LaunchedEffect(quote) {
        if (quote != null) {
            // RETEST10H SA-12: quoteAtMillis is stamped at
            // fetch START in fetchQuote, not at UI receipt.
            ackSevere = false
            ackEstimate = false
            requoteFailed = false
            while (true) {
                nowMillisState.value = System.currentTimeMillis()
                kotlinx.coroutines.delay(1000)
            }
        }
    }
    val quoteState = androidx.compose.runtime.rememberUpdatedState(quote)
    val quoteAtState =
        androidx.compose.runtime.rememberUpdatedState(quoteAtMillis)
    val requoteFailedState =
        androidx.compose.runtime.rememberUpdatedState(requoteFailed)
    val freshness by remember {
        androidx.compose.runtime.derivedStateOf {
            if (quoteState.value == null) {
                com.chameleonsi.wallet.swap.QuoteFreshness.State.FRESH
            } else {
                com.chameleonsi.wallet.swap.QuoteFreshness.state(
                    nowMillisState.value - quoteAtState.value,
                )
            }
        }
    }
    // SA-33: per-second countdown text as a derived state
    // only the pill leaf reads (SwapFreshnessPillLive).
    val freshnessTextState = remember {
        androidx.compose.runtime.derivedStateOf {
            val left = if (quoteState.value == null) {
                0
            } else {
                com.chameleonsi.wallet.swap.QuoteFreshness.secondsLeft(
                    nowMillisState.value - quoteAtState.value,
                )
            }
            when (freshness) {
                com.chameleonsi.wallet.swap.QuoteFreshness.State.EXPIRED ->
                    if (requoteFailedState.value) {
                        context.getString(R.string.swap_quote_expired_requote_failed)
                    } else {
                        context.getString(R.string.swap_quote_expired_requoting)
                    }
                com.chameleonsi.wallet.swap.QuoteFreshness.State.BUFFER ->
                    context.getString(R.string.swap_quote_expiring_seconds, left)
                else -> context.getString(
                    R.string.swap_quote_fresh_for, left.toString().padStart(2, '0'),
                )
            }
        }
    }
    // swapquote082: short timer for the route visual's
    // corner pill (0:22), re-quoting state on expiry. The
    // quote (and its minimum) auto-updates on expiry via
    // the B18 auto re-quote below.
    val quoteTimerTextState = remember {
        androidx.compose.runtime.derivedStateOf {
            val left = if (quoteState.value == null) {
                0
            } else {
                com.chameleonsi.wallet.swap.QuoteFreshness.secondsLeft(
                    nowMillisState.value - quoteAtState.value,
                )
            }
            when (freshness) {
                com.chameleonsi.wallet.swap.QuoteFreshness.State.EXPIRED ->
                    context.getString(R.string.swap_quote_requoting_short)
                else -> context.getString(
                    R.string.swap_quote_timer,
                    left.toString().padStart(2, '0'),
                )
            }
        }
    }
    val quoteExpired = freshness == com.chameleonsi.wallet.swap.QuoteFreshness.State.EXPIRED

    // Late-arriving balances: adopt the default From / To once,
    // only while the user has not picked anything themselves.
    LaunchedEffect(assets, nonEvmEntries) {
        // BH-114: restore the saved pair before defaulting.
        // Batch C: resolution lives in swapSavedFromAsset —
        // held row, else native/registry/saved-metadata
        // reconstruction, so an unheld picked token returns
        // instead of re-defaulting.
        val savedFrom = swapSavedFromAsset(savedFromKey, assets)
        // Fix1224 P3 (row 11): a saved pair restores
        // verbatim — including Abstract; the venue honesty
        // path states availability. VH-704 governs only
        // the auto-default when no saved pair exists.
        // Explicit picks / preselection are never
        // overridden (the saved-From race fix).
        val mayRestoreFrom = com.chameleonsi.wallet.ui
            .SwapSavedPairPolicy.mayRestore(
                userPickedFrom, preselectedAsset != null,
            )
        if (mayRestoreFrom && savedFrom != null &&
            fromAsset != savedFrom
        ) {
            // Freshest row for the saved token (a zero-balance
            // reconstruction upgrades to the held row with
            // balance/price once assets publish).
            fromAsset = savedFrom
            chain = savedFrom.chain
        } else if (fromAsset == null ||
            (!userPickedFrom && preselectedAsset == null &&
                fromAsset?.let { !swapChainUsableByDefault(it.chain.chainId) } == true) ||
            (!userPickedFrom && preselectedAsset == null &&
                entry.buffer(entry.authoritative).isEmpty())
        ) {
            swapInitialFromAsset(preselectedAsset, assets)?.let { picked ->
                if (fromAsset?.swapKey()?.sameToken(picked.swapKey()) != true) {
                    fromAsset = picked
                    chain = picked.chain
                }
            }
        }
        // Fix1224 P3: saved To restores verbatim and is
        // reconsidered when it resolves late (assets
        // arriving after an early auto-default), while the
        // user has not picked To and no preselection owns
        // the visit.
        val mayRestoreTo = com.chameleonsi.wallet.ui
            .SwapSavedPairPolicy.mayRestore(
                userPickedTo, preselectedAsset != null,
            )
        val savedTo = if (mayRestoreTo) {
            swapSavedToOption(savedToKey, assets)
        } else {
            null
        }
        if (savedTo != null && toOption != savedTo) {
            toOption = savedTo
        } else if (toOption == null || (!userPickedTo && preselectedAsset == null &&
                savedTo == null &&
                toOption?.let { !swapChainUsableByDefault(it.key.chainId) } == true)
        ) {
            toOption = defaultToOption(chain, assets, fromAsset?.swapKey())
        }
        // BH-101: held SOL/TON with no EVM balance opens its
        // swap surface by default — never zero-ETH From.
        if (!userPickedFrom && preselectedAsset == null &&
            entry.buffer(entry.authoritative).isEmpty() &&
            assets.none { it.rawBalance.signum() > 0 }
        ) {
            val held = nonEvmEntries
                .filter {
                    (it.kind == "SOL" || it.kind == "TON") &&
                        it.balanceKnown && it.balanceRaw.signum() > 0
                }
                .maxByOrNull { it.usdValue ?: java.math.BigDecimal.ZERO }
            if (held != null && nonEvmSwap == null) {
                nonEvmSwap = held
                vm.preservedNonEvmSwapKey = vm.nonEvmDraftKey(held)
            }
        }
    }
    // BH-004 residual: restore the SOL/TON swap takeover
    // after a lock (in-memory key only; quote/review are
    // never restored). A deliberate Back/close clears
    // the key, so the EVM surface the user chose stands.
    LaunchedEffect(nonEvmEntries) {
        val key = vm.preservedNonEvmSwapKey
        if (key != null && nonEvmSwap == null) {
            nonEvmEntries.firstOrNull {
                (it.kind == "SOL" || it.kind == "TON") &&
                    vm.nonEvmDraftKey(it) == key
            }?.let { nonEvmSwap = it }
        }
    }
    // Fix1224 P3: no auto-save effect — the saved pair is
    // written only in selectFrom/selectTo/flip.
    // The native maximum for the shortcut base, refreshed when
    // the pay asset (or its chain) changes.
    LaunchedEffect(fromAsset?.swapKey(), chain) {
        // Fix1224 P3 (R5): reset before fetch and guard by
        // the requesting asset key — a slow answer for the
        // previous asset must never land on the new one.
        nativeMax = null
        nativeMaxFailed = false
        val from = fromAsset
        val requestKey = from?.swapKey()
        if (from != null && from.contract == null) {
            val owner = vm.address.value
            if (owner != null) {
                runCatching {
                    app.sendService.maxSendableNative(from.chain, owner, FeeTier.NORMAL)
                }.onSuccess {
                    if (fromAsset?.swapKey() == requestKey) {
                        nativeMax = it; nativeMaxFailed = false
                    }
                }.onFailure {
                    if (fromAsset?.swapKey() == requestKey) {
                        nativeMax = null; nativeMaxFailed = true
                    }
                }
            }
        }
    }

    LaunchedEffect(chain.chainId, toOption?.key?.chainId) {
        com.chameleonsi.wallet.swap.SwapCatalogueService.init(context.filesDir)
        com.chameleonsi.wallet.swap.SwapCatalogueService.prefetch(scope,
            listOf(chain.chainId, toOption?.key?.chainId ?: chain.chainId))
    }
    val fromOptions = remember(assets, nonEvmEntries, splHoldings) {
        assets.map { it.toPickerOption() } +
            nonEvmSwapOptions(nonEvmEntries, splHoldings)
    }
    // Wave3: receive side spans every built-in network —
    // picking a token on another network is the cross-chain
    // request. The picker already carries search + chain
    // filter chips; origin chain stays `chain` (from side).
    val toOptions = remember(assets, nonEvmEntries, splHoldings) {
        (Chain.BUILT_INS.flatMap { buildToOptions(it, assets) } +
            nonEvmSwapOptions(nonEvmEntries, splHoldings))
            .distinctBy { it.key.chainId to it.key.contract?.lowercase() }
    }
    val fromKey = fromAsset?.swapKey()
    val raw = fromAsset?.let {
        AmountEntryPolicy.submissionRaw(entry, it.decimals, it.usdPrice, fiatDisplay.rate)
    }
    val amountEntered = entry.buffer(entry.authoritative).isNotEmpty()
    val amountValid = raw != null && raw.signum() > 0
    // SA-06: snapshot the delegated state; no force-unwrap.
    val overBalance = raw != null &&
        fromAsset?.let { raw > it.rawBalance } == true

    /** Any change to what would be quoted invalidates the held
     *  quote immediately (GPT-04 §1.4) — a stale quote for a
     *  different pair or amount is never left on screen. */
    fun invalidateQuote() {
        quote = null
        routes = emptyList()
        relayComparison = null
        crossComparisons = emptyList()
        sourceFailures = emptyList()
        ackEstimate = false
        quoteInputs = null
        pendingDiff = null
        diffSuppressed = false
        ackSevere = false
        requoteFailed = false
    }

    /** The G17 diff lines between two quotes for the current
     *  pair, in the review's own formatting — shared by the
     *  re-quote gate in fetchQuote and the B5 route pick. */
    fun diffsBetween(old: SwapQuote, new: SwapQuote): List<QuoteFieldDiff> {
        val to = toOption ?: return emptyList()
        return QuoteDiffPolicy.diffs(
            old = old,
            new = new,
            formatAmount = { formatTokenAmount(it, to.decimals, to.symbol) },
            formatFee = {
                context.getString(R.string.swap_approx_amount, usdText(it, fiatDisplay))
            },
            formatImpact = { pct ->
                pct?.let {
                    it.setScale(1, java.math.RoundingMode.HALF_UP)
                        .toPlainString() + "%"
                } ?: "—"
            },
        )
    }

    // nochips079: smart routing auto — no route picking.

    fun selectFrom(asset: AssetRow) {
        userPickedFrom = true
        fromAsset = asset
        chain = asset.chain
        savedFromKey = swapSavedKey(
            asset.chain.chainId, asset.contract,
            asset.symbol, asset.name, asset.decimals, asset.iconUrl,
        )
        // Wave3: a cross-chain destination survives an origin
        // change; only an exact token collision resets it.
        if (toOption?.key?.sameToken(asset.swapKey()) == true) {
            toOption = defaultToOption(asset.chain, assets, asset.swapKey())
        }
        // Batch C: persist the WHOLE visible pair, not just
        // the picked side — a first pick of one side used to
        // leave the other side unsaved/stale, so the pair
        // that returned after relaunch was not the pair shown.
        toOption?.let {
            savedToKey = swapSavedKey(
                it.key.chainId, it.key.contract,
                it.symbol, it.name, it.decimals, it.iconUrl,
            )
        }
        persistSavedPair()
        // The typed amount was denominated in the old asset;
        // carrying its digits across would reinterpret them.
        entry = AmountEntryState()
        invalidateQuote()
    }

    fun selectTo(option: PickerOption) {
        // Wave3: destination selection never moves the origin
        // — a token on another network is a cross-chain
        // request, executed via LI.FI admitted bridges.
        toOption = option
        userPickedTo = true
        savedToKey = swapSavedKey(
            option.key.chainId, option.key.contract,
            option.symbol, option.name, option.decimals, option.iconUrl,
        )
        // Batch C: whole visible pair (see selectFrom).
        fromAsset?.let {
            savedFromKey = swapSavedKey(
                it.chain.chainId, it.contract,
                it.symbol, it.name, it.decimals, it.iconUrl,
            )
        }
        persistSavedPair()
        // The pay amount keeps its denomination (it is in From
        // units); only the quote is invalidated.
        invalidateQuote()
    }

    fun flip() {
        // BH-105: flip's universe is BOTH sides' options —
        // the picker lets an unheld/catalogue token sit on
        // either side, so flip must never delete it. An
        // unheld From reconstructs as a zero-balance row
        // (the picker's own unverified-path shape).
        val oldFrom = fromAsset
        val oldTo = toOption
        val fromKeys = (fromOptions.map { it.key } + toOptions.map { it.key } +
            listOfNotNull(fromKey, toOption?.key)).toSet()
        val toKeys = fromKeys
        val (newFromKey, newToKey) = SwapFlipPolicy.flip(fromKey, toOption?.key, fromKeys, toKeys)
        fromAsset = newFromKey?.let { key ->
            assets.firstOrNull { it.swapKey().sameToken(key) }
                ?: oldTo?.takeIf { it.key.sameToken(key) }?.let { opt ->
                    Chain.ALL.firstOrNull { it.chainId == key.chainId }
                        ?.let { optChain ->
                            AssetRow(
                                chain = optChain, token = null,
                                symbol = opt.symbol, name = opt.name,
                                contract = opt.key.contract,
                                rawBalance = java.math.BigInteger.ZERO,
                                decimals = opt.decimals,
                                usdPrice = null, usdValue = null,
                                iconUrl = opt.iconUrl,
                            )
                        }
                }
        }
        toOption = newToKey?.let { key ->
            toOptions.firstOrNull { it.key.sameToken(key) }
                ?: oldFrom?.takeIf { it.swapKey().sameToken(key) }
                    ?.toPickerOption()
                ?: buildToOptions(
                    Chain.ALL.firstOrNull { it.chainId == key.chainId } ?: chain, assets,
                ).firstOrNull { it.key.sameToken(key) }
        }
        userPickedFrom = true
        userPickedTo = true
        savedFromKey = fromAsset?.let {
            swapSavedKey(
                it.chain.chainId, it.contract,
                it.symbol, it.name, it.decimals, it.iconUrl,
            )
        } ?: savedFromKey
        savedToKey = toOption?.let {
            swapSavedKey(
                it.key.chainId, it.key.contract,
                it.symbol, it.name, it.decimals, it.iconUrl,
            )
        } ?: savedToKey
        persistSavedPair()
        if (newFromKey != null) {
            chain = Chain.ALL.firstOrNull { it.chainId == newFromKey.chainId } ?: chain
        }
        // VH-706 (ChameleonSI, anatomy B): flip preserves the
        // typed amount and the pair. The quote dies with the
        // flip and every gate (over-balance shortfall, CTA
        // blocker, fresh quote + review) re-evaluates against
        // the new From asset before anything can execute.
        entry = swapEntryAfterFlip(entry)
        invalidateQuote()
        // DS-1: the turn that carries the flip's motion (the
        // SEGMENT tick below is the shipped G7 feedback — the
        // motion adds no haptic row).
        flipTurns++
        haptics.perform(Haptics.Action.SEGMENT)
    }

    fun applyShortcut(percent: Int?) {
        val from = fromAsset ?: return
        val base = if (from.contract == null) nativeMax else from.rawBalance
        if (base == null) return
        val part = if (percent == null) {
            base
        } else {
            SwapShortcutPolicy.percentOf(base, percent)
        }
        entry = AmountEntryPolicy.setMax(entry, part.toPlainDecimalText(from.decimals))
        invalidateQuote()
    }

    // One fetch path for the manual button, the B18 auto re-quote
    // and the manual retry — same pair, same amount, same
    // validation. G17: a re-quote for unchanged inputs passes
    // through the worse-quote diff gate before it may replace
    // the held quote.
    fun fetchQuote(isRequote: Boolean) {
        if (busy) return // B5 double-submit guard
        val from = fromAsset ?: return
        val to = toOption ?: return
        // CV054: snapshot every input at fetch start — the
        // launch must never read live chain/raw/slippage
        // after an edit, and install is guarded below.
        val fetchChain = chain
        val fetchRaw = raw
        val fetchSlippage = slippage
        busy = true; error = null; if (!isRequote) status = null
        val fetchStartedAt = System.currentTimeMillis()
        scope.launch {
            try {
                if (Chain.BUILT_INS.none { it.chainId == fetchChain.chainId }) {
                    throw IllegalStateException("Swaps aren't available on custom networks.")
                }
                val rawAmount = fetchRaw ?: throw IllegalStateException("Enter a valid amount.")
                if (rawAmount.signum() <= 0) throw IllegalStateException("Enter a valid amount.")
                val owner = vm.address.value ?: throw IllegalStateException("Wallet locked.")
                val fraction = SlippagePolicy.effectiveFraction(fetchSlippage)
                // Wave3: cross-chain request, bound to what
                // the user picked; recipient is always owner.
                val crossRequest = if (to.key.chainId != fetchChain.chainId) {
                    com.chameleonsi.wallet.swap.CrossUserRequest(
                        fromChainId = fetchChain.chainId,
                        toChainId = to.key.chainId,
                        fromToken = from.contract
                            ?: "0x0000000000000000000000000000000000000000",
                        toToken = to.key.contract
                            ?: "0x0000000000000000000000000000000000000000",
                        fromAmount = rawAmount,
                        recipient = owner,
                    )
                } else {
                    null
                }
                // B5 (R8) + CMP-02: the merged multi-source
                // fetch — LI.FI's routes and, on evidenced
                // chains, KyberSwap's, ranked net-of-gas.
                // One source failing never fails the fetch
                // while the other answered (LI.FI's keyless
                // 429 included); every route still passes
                // the same per-route gates below.
                var crossResult: com.chameleonsi.wallet.swap
                    .CrossSwapQuotes.Result? = null
                val fetched = if (crossRequest != null) {
                    // Executable autoroutes: LI.FI admitted
                    // bridges + Relay sealed deposit + gas.zip
                    // native refuel, concurrent, failure-
                    // isolated, ranked net-of-gas. Best
                    // executable is first; route list selectable.
                    val result = com.chameleonsi.wallet.swap
                        .CrossSwapQuotes.evm(
                            fromChainId = fetchChain.chainId,
                            toChainId = to.key.chainId,
                            fromToken = crossRequest.fromToken,
                            toToken = crossRequest.toToken,
                            fromAmount = rawAmount,
                            fromAddress = owner,
                            fromNetwork = fetchChain.name,
                            toNetwork = Chain.BUILT_INS.firstOrNull {
                                it.chainId == to.key.chainId
                            }?.name ?: fetchChain.name,
                            fromSymbol = from.symbol,
                            toSymbol = to.symbol,
                            slippage = fraction,
                            topupGas = to.key.contract != null,
                            fromNativeUsdPrice = from.usdPrice,
                            fromAmountUsd = from.usdPrice?.let { price ->
                                java.math.BigDecimal(rawAmount)
                                    .movePointLeft(from.decimals)
                                    .multiply(price)
                            },
                        )
                    crossResult = result
                    result.executable
                } else {
                    com.chameleonsi.wallet.swap.SwapRouteSources.getQuotes(
                        chainId = fetchChain.chainId,
                        fromToken = from.contract ?: "0x0000000000000000000000000000000000000000",
                        toToken = to.key.contract ?: "0x0000000000000000000000000000000000000000",
                        fromAmount = rawAmount,
                        fromAddress = owner,
                        slippage = fraction,
                    )
                }
                // Every route is held to the single quote's
                // standard: the integrity match + contract
                // policy in validateQuote, and the calldata
                // check when toggled on. A route failing any
                // gate is dropped individually; if none
                // survive, the first failure speaks (the
                // shipped error surface).
                var firstFailure: Exception? = null
                val valid = fetched.filter { candidate ->
                    try {
                        if (crossRequest != null) {
                            // Full request-bound gate incl.
                            // calldata decode — not toggleable.
                            com.chameleonsi.wallet.swap.CrossExecution
                                .validate(fetchChain, candidate, crossRequest)
                        } else {
                            app.swapService.validateQuote(
                                candidate,
                                from.contract ?: "0x0000000000000000000000000000000000000000",
                                rawAmount,
                                to.key.contract ?: "0x0000000000000000000000000000000000000000",
                                fetchChain.chainId,
                            )
                            // A-T1: the calldata check always runs.
                            if (crossRequest == null) app.swapService.verifySameChain(candidate, owner)
                        }
                        true
                    } catch (e: Exception) {
                        if (firstFailure == null) firstFailure = e
                        false
                    }
                }
                if (valid.isEmpty()) {
                    throw firstFailure ?: IllegalStateException("No route could be quoted.")
                }
                val q = valid.first()
                val inputs = QuoteInputs(from.swapKey(), to.key, rawAmount, fraction)
                // CV054 stale-quote guard: inputs edited
                // during the fetch — never install a quote
                // for the old pair/amount.
                val stillCurrent = fromAsset?.swapKey() == inputs.fromKey &&
                    toOption?.key == inputs.toKey && raw == rawAmount &&
                    SlippagePolicy.effectiveFraction(slippage) == fraction &&
                    chain.chainId == fetchChain.chainId
                if (!stillCurrent) return@launch
                val held = quote
                if (held != null && quoteInputs == inputs && QuoteDiffPolicy.isWorse(held, q)) {
                    pendingDiff = PendingDiff(
                        newQuote = q,
                        inputs = inputs,
                        diffs = diffsBetween(held, q),
                        routes = valid,
                        fetchedAtMillis = fetchStartedAt,
                        comparisons = crossResult?.ranked
                            ?.filter { !it.executable }
                            ?: emptyList(),
                        failures = crossResult?.failures
                            ?.values?.toList() ?: emptyList(),
                    )
                    diffSuppressed = true
                } else {
                    quote = q
                    quoteAtMillis = fetchStartedAt
                    // nochips079: duplicate routes (same tool,
                    // same via, same receive) collapse to the
                    // best-ranked one.
                    routes = valid.distinctBy { route ->
                        (route.toolDisplayName.ifEmpty { route.tool })
                            .lowercase() + "|" +
                            (com.chameleonsi.wallet.swap.RouteDisplayPolicy
                                .viaLine(route.routeSteps) ?: "") +
                            "|" + route.toAmount
                    }
                    quoteInputs = inputs
                    pendingDiff = null
                    diffSuppressed = false
                    crossComparisons = crossResult?.ranked
                        ?.filter { !it.executable } ?: emptyList()
                    sourceFailures = crossResult?.failures
                        ?.values?.toList() ?: emptyList()
                    if (!isRequote && crossRequest == null) {
                        // Mega: Relay price check beside the
                        // executable routes. Failure (429
                        // throttle included) is silent — the
                        // executable offer stands alone.
                        relayComparison = null
                        scope.launch {
                            val comparison = runCatching {
                                com.chameleonsi.wallet.swap.RelayClient.getQuote(
                                    com.chameleonsi.wallet.swap.RelayClient.QuoteRequest(
                                        user = owner,
                                        originChainId = fetchChain.chainId,
                                        destinationChainId = to.key.chainId,
                                        originCurrency = com.chameleonsi.wallet.swap
                                            .CrossSwapQuotes.relayCurrency(
                                                from.contract
                                                    ?: "0x0000000000000000000000000000000000000000",
                                            ),
                                        destinationCurrency = com.chameleonsi.wallet.swap
                                            .CrossSwapQuotes.relayCurrency(
                                                to.key.contract
                                                    ?: "0x0000000000000000000000000000000000000000",
                                            ),
                                        amount = rawAmount,
                                        recipient = owner,
                                        fromNetwork = fetchChain.name,
                                        toNetwork = Chain.BUILT_INS.firstOrNull {
                                            it.chainId == to.key.chainId
                                        }?.name ?: fetchChain.name,
                                        fromSymbol = from.symbol,
                                        toSymbol = to.symbol,
                                    ),
                                ).cross
                            }.getOrNull()
                            // Stale guard: a pair/amount change
                            // (invalidateQuote) or a newer quote
                            // must not inherit this comparison.
                            if (quoteInputs == inputs) {
                                relayComparison = comparison
                            }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isRequote) {
                    // Keep the stale quote on screen, visibly expired.
                    requoteFailed = true
                } else {
                    // F-03 / QA-002 family: a quote fetch is a
                    // preparation failure — the classified prepare
                    // line speaks, raw route/RPC text to the log.
                    android.util.Log.w("Swap", "quote fetch failed: ${e.javaClass.simpleName}")
                    error = com.chameleonsi.wallet.send.SendErrorPresentation.prepareLine(
                        e.message, fetchChain.nativeSymbol,
                    ).resolve(context)
                }
            } finally {
                busy = false
            }
        }
    }

    // B18 auto re-quote: an expired quote re-quotes itself; a
    // failed attempt stops the loop and offers a manual retry.
    // G17: a presented/kept diff also stops it (see diffSuppressed).
    LaunchedEffect(quoteExpired, busy, requoteFailed) {
        if (quoteExpired && !busy && gatePassed &&
            pendingDiff == null && !diffSuppressed
        ) {
            if (requoteFailed) {
                // swapquote082: no Retry button anymore — the
                // quote auto-updates; a failed re-quote retries
                // itself after a short pause.
                kotlinx.coroutines.delay(5000)
                requoteFailed = false
            }
            fetchQuote(isRequote = true)
        }
    }

    // G4 (verification fix, 3 Dec 2026): the result screen is a
    // full-screen takeover, as in Send — TxResultContent owns a
    // verticalScroll and must never nest inside this screen's
    // scrolling form column (infinite-height crash).
    result?.let { r ->
        val lifiStatuses by vm.lifiSwapStatuses.collectAsState()
        TxResultScreen(
            vm = vm,
            chain = r.chain,
            hash = r.hash,
            amountLabel = stringResource(R.string.swap_intended_amount),
            amountText = r.amountText,
            recipientLabel = stringResource(R.string.swap_to_your_wallet),
            recipientText = r.recipientText,
            feeText = r.feeText,
            expectedTo = r.expectedTo,
            expectedValue = r.expectedValue,
            expectedDataHex = r.expectedDataHex,
            startedAtMillis = r.startedAtMillis,
            onDone = onBack,
            // GP-B (§3.12): the proven-failed retry clears the
            // result back to this screen's form — its state
            // (assets, amount) sits above the takeover, so the
            // draft survives; re-review fetches a fresh quote
            // and prepares fresh, never reusing a signed payload.
            onRetry = { result = null },
            onConfirmed = { vm.refreshAll() },
            swapStatusText = lifiStatuses[r.hash.lowercase()]?.label(),
            crossDestinationName = r.destinationName,
            crossMinText = r.destinationMinText,
            crossStatus = lifiStatuses[r.hash.lowercase()],
            crossProvider = r.provider,
        )
        return
    }

    // BH-101: SOL/TON swap takeover (Jupiter/STON.fi surface,
    // its own gates/review/swipe unchanged).
    val swapNonEvm = nonEvmSwap
    if (swapNonEvm != null && gatePassed && watching == null) {
        Column(
            modifier = Modifier.fillMaxSize()
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        ) {
            HouseMoneyHeader(
                title = stringResource(R.string.nav_swap),
                onBack = {
                    nonEvmSwap = null
                    vm.preservedNonEvmSwapKey = null
                    userPickedFrom = true
                },
            )
            Column(
                modifier = Modifier.weight(1f)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (swapNonEvm.kind == "SOL") {
                    SolanaSwapSection(vm, swapNonEvm) {
                        nonEvmSwap = null
                        vm.preservedNonEvmSwapKey = null
                        userPickedFrom = true
                    }
                } else {
                    TonSwapSection(vm, swapNonEvm) {
                        nonEvmSwap = null
                        vm.preservedNonEvmSwapKey = null
                        userPickedFrom = true
                    }
                }
            }
        }
        return
    }

    // B3: pinned CTA above the nav (Get quote pre-quote;
    // Confirm+swipe stay together in the quote card).
    Column(
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm).imePadding(),
    ) {
    Column(
        modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
        // Centre only where content provably fits (tall
        // viewport, normal font, no quote, keypad hidden);
        // scroll+Center would clip the top otherwise.
        // 26 Dec 2026: top-anchored like Send/Home —
        // Centre left a void above the title on tall
        // phones (live capture 114-swap).
        verticalArrangement = Arrangement.Top,
    ) {
        // QA2-007: no back affordance at a tab root.
        // audit074: shared HouseMoneyHeader species (Send
        // renders the identical header).
        HouseMoneyHeader(
            title = stringResource(R.string.nav_swap),
            onBack = if (!isTabRoot) onBack else null,
        )
        // BF4: the Routes-by-LI.FI header subtitle is gone —
        // a presentation label, not a fact the review needs:
        // the quote's own route and tool lines render in the
        // quote details, and LI.FI stays named where it is
        // operative (the LI.FI Diamond spender label, its
        // own error text on a failed quote).
        // R2 (gap #4): with no quote held the error is the
        // No-quote state block below; with a quote held
        // (execute failure) it stays at the top, beside
        // the quote it belongs to.
        if (quote != null) {
            error?.takeIf { amountEntered || it != "Enter a valid amount." }
                ?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        // D5 a11y: execute errors announce.
                        modifier = Modifier.semantics {
                            liveRegion =
                                androidx.compose.ui.semantics.LiveRegionMode.Assertive
                        },
                    )
                }
        }
        status?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                // D5 a11y: progress status announces politely.
                modifier = Modifier.semantics {
                    liveRegion =
                        androidx.compose.ui.semantics.LiveRegionMode.Polite
                },
            )
        }

        // G31: the watch-only explanatory state — before the
        // scam gate, because this account cannot swap at all.
        val watchedAccount = watching
        if (watchedAccount != null) {
            Spacer(Modifier.height(Spacing.md))
            WatchOnlyNoticeContent(watchedAccount.name)
            return@Column
        }

        if (!gatePassed) {
            // B17 first-use scam gate: no way past except the checkbox.
            ScamGateContent(
                surface = "swap",
                onConfirm = {
                    app.prefs.edit().putBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_GATE_SWAP, true).apply()
                    gatePassed = true
                },
            )
            return@Column
        }

        // (A broadcast swap's result screen is a full-screen
        // takeover rendered above this column — see the hoisted
        // block before the Column.)

        // ---- YOU PAY panel (G16 / W1) ----
        Spacer(Modifier.height(Spacing.sm))
        SwapPanel {
            SwapPanelHeader(
                labelRes = R.string.swap_from,
                chain = chain,
                balanceText = fromAsset?.balanceText ?: "",
                chainTag = "swap-from-chain",
                onChainClick = { chainPickerSide = SwapSide.FROM },
)
            val from = fromAsset
            val (heroText, heroSecondary) = if (from != null) {
                amountDisplayTexts(
                    state = entry,
                    decimals = from.decimals,
                    usdPrice = from.usdPrice,
                    fxRate = fiatDisplay.rate,
                    symbol = from.symbol,
                    fiatFormat = { usdText(it, fiatDisplay) },
                    fiatExactFormat = {
                        com.chameleonsi.wallet.ui.FiatMoney.formatAmount(
                            it, fiatDisplay.currency, java.math.BigDecimal.ONE,
                        )
                    },
                )
            } else {
                "" to null
            }
            SwapAmountRow(amount = {
                // swaprow080: token denomination only (USD
                // button removed); the selector identifies it.
                val payUnit = from?.symbol.orEmpty()
                val payDescription = if (payUnit.isEmpty()) {
                    stringResource(R.string.swap_you_pay_amount, heroText.ifEmpty { "0" })
                } else {
                    stringResource(
                        R.string.swap_you_pay_amount_unit, heroText.ifEmpty { "0" }, payUnit,
                    )
                }
                // nochips079: amount edits in place with the
                // system decimal keyboard — no numeric pad.
                Box(
                    modifier = Modifier.fillMaxWidth().testTag("swap-amount-area")
                        .heightIn(min = SizeTokens.TouchTarget)
                        .semantics {
                            contentDescription = payDescription
                            liveRegion =
                                androidx.compose.ui.semantics.LiveRegionMode.Polite
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                BasicTextField(
                    value = heroText,
                    onValueChange = { typed ->
                        entry = AmountEntryPolicy.setText(entry, typed)
                        invalidateQuote()
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                    ),
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = androidx.compose.ui.unit.TextUnit(
                            26f, androidx.compose.ui.unit.TextUnitType.Sp,
                        ),
                        lineHeight = androidx.compose.ui.unit.TextUnit(
                            32f, androidx.compose.ui.unit.TextUnitType.Sp,
                        ),
                        color = if (heroText.isEmpty()) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        textAlign = TextAlign.End,
                    ),
                    cursorBrush = SolidColor(
                        MaterialTheme.colorScheme.primary,
                    ),
                    modifier = Modifier.fillMaxWidth()
                        .testTag("swap-amount-hero"),
                    decorationBox = { inner ->
                        Box(
                            Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            if (heroText.isEmpty()) {
                                Text(
                                    "0",
                                    style = MaterialTheme.typography
                                        .headlineMedium.copy(
                                            fontSize = androidx.compose.ui
                                                .unit.TextUnit(
                                                    26f,
                                                    androidx.compose.ui
                                                        .unit.TextUnitType.Sp,
                                                ),
                                        ),
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant,
                                    textAlign = TextAlign.End,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            inner()
                        }
                    },
                )
                }
            }) {
                AnimatedContent(
                    targetState = SwapSelectorFace(
                        symbol = fromAsset?.symbol ?: "?",
                        chainId = fromAsset?.chain?.chainId ?: chain.chainId,
                        contract = fromAsset?.contract,
                        title = fromAsset?.symbol ?: stringResource(R.string.swap_select_source_asset),
                        subtitle = fromAsset?.chain?.name ?: "",
                        dexImageUrl = fromAsset?.iconUrl,
                    ),
                    transitionSpec = { com.chameleonsi.wallet.ui.Motion.crossfade(animatorScale) },
                ) { face ->
                    SwapSelectorRow(
                        symbol = face.symbol,
                        chainId = face.chainId,
                        contract = face.contract,
                        title = face.title,
                        subtitle = face.subtitle,
                        dexImageUrl = face.dexImageUrl,
                        tag = "swap-from-selector",
                    ) { pickerSide = SwapSide.FROM }
                }
            }
            // BH-107 + VH-706: ONE reserved line — fiat,
            // shortfall and no-price compete for the same
            // slot (shortfall, the safety line, wins), so
            // entering an amount or flipping can never grow
            // the card and shift the To card/chips below.
            Box(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = SizeTokens.MoneyPanelReservedLine),
                contentAlignment = Alignment.CenterStart,
            ) {
            when {
                // SA-06: raw/from are local vals, so the null
                // checks smart-cast; overBalance alone relied
                // on state read earlier in the composition.
                overBalance && raw != null && from != null -> Text(
                    com.chameleonsi.wallet.ui.MoneyScreensPolicy.shortfallLine(
                        raw, from.rawBalance, from.decimals, from.symbol,
                    ) ?: stringResource(R.string.swap_not_enough_symbol, from.symbol),
                    // Wave14: shortfall warning body strength.
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 1,
                    modifier = Modifier.testTag("swap-over-balance")
                        .semantics {
                            liveRegion =
                                androidx.compose.ui.semantics.LiveRegionMode.Polite
                        },
                )
                // REMAINS053: no-price line only once an amount is entered; at rest slot stays blank (height reserved).
                from != null && from.usdPrice == null && amountValid -> Text(
                    stringResource(R.string.keypad_no_price),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                heroSecondary != null -> Text(
                    // Wave14: fiat equivalent figure full ink.
                    heroSecondary,
                    style = MaterialTheme.typography.bodyMedium.asFigures(),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Start,
                    maxLines = 1,
                )
            }
            }
        }

        // ---- Flip (G16 / W3, §3.8 guardrails) ----
        // DS-1: the icon turns a half-turn per flip, on the
        // content tier — the motion conveys the exchange of
        // sides (OJO motion-system: a state change's motion
        // must say what changed). Reduced motion snaps it.
        val flipRotation by animateFloatAsState(
            targetValue = flipTurns * 180f,
            animationSpec = tween(
                durationMillis = com.chameleonsi.wallet.ui.Motion.effectiveMs(
                    com.chameleonsi.wallet.ui.Motion.CONTENT_MS, animatorScale,
                ),
                easing = com.chameleonsi.wallet.ui.Motion.EnterEasing,
            ),
        )
        // B1: the flip disc straddles the panel seam (24dp slot,
        // 48dp disc) instead of adding a full row between panels.
        Box(
            modifier = Modifier.fillMaxWidth()
                .height(Spacing.lg)
                .zIndex(1f),
            contentAlignment = Alignment.Center,
        ) {
            SwapFlipDisc(
                enabled = fromAsset != null || toOption != null,
                rotation = flipRotation,
            ) { flip() }
        }

        // ---- YOU RECEIVE panel (G16 / W1) ----
        SwapPanel {
            val toChain = Chain.ALL.firstOrNull {
                it.chainId == (toOption?.key?.chainId ?: chain.chainId)
            } ?: chain
            SwapPanelHeader(
                labelRes = R.string.swap_to,
                chain = toChain,
                balanceText = toOption?.let { opt ->
                    opt.heldRaw?.let {
                        formatTokenAmount(it, opt.decimals, opt.symbol)
                    }
                } ?: "",
                chainTag = "swap-to-chain",
                onChainClick = { chainPickerSide = SwapSide.TO },
            )
            // UI2-6 (AUD-101): the figure renders through
            // SwapReceiveFigurePolicy — an EXPIRED quote lends
            // the panel no figure (the no-figure mark), so the
            // stale amount is never read as current up here.
            val toAmountDescription =
                stringResource(R.string.swap_to) + " · " +
                    (toOption?.symbol
                        ?: stringResource(
                            R.string.swap_select_destination_token,
                        ))
            SwapAmountRow(amount = {
                Box(
                    modifier = Modifier.fillMaxWidth().testTag("swap-to-amount-area")
                        .heightIn(min = SizeTokens.TouchTarget)
                        .semantics {
                            contentDescription =
                                toAmountDescription
                        }
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                            pickerSide = SwapSide.TO
                        },
                    contentAlignment = Alignment.CenterEnd,
                ) {
                SwapReceiveFigure(
                    // SA-06: a quote with no destination
                    // selected lends no figure, never crashes.
                    formattedFigure = quote?.let { held ->
                        toOption?.let { to ->
                            formatTokenAmount(held.toAmount, to.decimals, to.symbol)
                                .substringBeforeLast(' ')
                        }
                    },
                    freshness = freshness,
                )
                }
            }) {
                AnimatedContent(
                    targetState = SwapSelectorFace(
                        symbol = toOption?.symbol ?: "?",
                        chainId = toOption?.key?.chainId ?: chain.chainId,
                        contract = toOption?.key?.contract,
                        title = toOption?.symbol ?: stringResource(R.string.swap_select_destination_token),
                        subtitle = toOption?.let { opt ->
                            Chain.ALL.firstOrNull { it.chainId == opt.key.chainId }?.name
                        } ?: "",
                        dexImageUrl = toOption?.iconUrl,
                    ),
                    transitionSpec = { com.chameleonsi.wallet.ui.Motion.crossfade(animatorScale) },
                ) { face ->
                    SwapSelectorRow(
                        symbol = face.symbol,
                        chainId = face.chainId,
                        contract = face.contract,
                        title = face.title,
                        subtitle = face.subtitle,
                        dexImageUrl = face.dexImageUrl,
                        tag = "swap-to-selector",
                    ) { pickerSide = SwapSide.TO }
                }
            }
            // audit074 panel symmetry: the To panel reserves
            // the same sub-figure line as From (which holds
            // fiat/shortfall/no-price), so both panels stand
            // the same height at rest and quoted instead of
            // To growing ~22dp when a quote lands.
            Box(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = SizeTokens.MoneyPanelReservedLine),
                contentAlignment = Alignment.CenterStart,
            ) {
                quote?.toAmountUsd?.let { usd ->
                    Text(
                        stringResource(R.string.swap_approx_amount, usdText(usd, fiatDisplay)),
                        style = MaterialTheme.typography.bodyMedium.asFigures(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth(),
                        textAlign = TextAlign.Start,
                        maxLines = 1,
                    )
                }
            }
        }

        // ---- Shortcut row: 25 / 50 / 75 / MAX / slippage % ----
        // swaprow080 (ChameleonSI, 28 Dec): the USD denomination
        // button and the "Slippage Auto" words are removed;
        // the slippage chip shows the percent only ("0.5%"),
        // tappable beside MAX, all five cells on ONE row.
        // The spoken label keeps the full meaning.
        Spacer(Modifier.height(Spacing.sm))
        // RETEST10H VA-22: shortcuts need a spendable balance;
        // MAX is filled only when the amount IS the max.
        val shortcutBase = fromAsset?.let {
            if (it.contract == null) nativeMax else it.rawBalance
        }
        val shortcutsEnabled = fromAsset != null &&
            (shortcutBase?.signum() ?: 0) > 0
        SwapShortcuts {
            listOf(25, 50, 75).forEach { pct ->
                ShortcutCell(
                    label = stringResource(R.string.swap_percent, pct),
                    enabled = shortcutsEnabled,
                    tag = "swap-shortcut-$pct",
                    modifier = Modifier.weight(1f),
                ) { applyShortcut(pct) }
            }
            ShortcutCell(
                label = stringResource(R.string.swap_max),
                enabled = shortcutsEnabled,
                tag = "swap-shortcut-max",
                modifier = Modifier.weight(1f),
                filled = raw != null && shortcutBase != null &&
                    raw == shortcutBase && raw.signum() > 0,
            ) { applyShortcut(null) }
            ShortcutCell(
                label = SlippagePolicy.chipLabel(slippage),
                contentDescription = stringResource(R.string.swap_slippage) +
                    " " + SlippagePolicy.label(slippage),
                enabled = true,
                tag = "swap-slippage-row",
                modifier = Modifier.weight(1f),
            ) { showSlippage = true }
        }
        // Fix1224 P3 (R5): disabled shortcuts say why when
        // the held balance cannot cover fees; the unread-fee
        // line below stays distinct.
        if (!shortcutsEnabled && fromAsset != null &&
            (fromAsset?.rawBalance?.signum() ?: 0) > 0 && !nativeMaxFailed
        ) {
            Text(
                stringResource(R.string.swap_shortcut_reason),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Spacing.xs)
                    .testTag("swap-shortcut-reason"),
            )
        }
        if (fromAsset?.contract == null && fromAsset != null && nativeMaxFailed) {
            Text(
                stringResource(R.string.swap_shortcuts_off_fee_unread),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }

        // R2 (gap #4): quote-fetch failure with nothing held
        // is a state with a recovery, not a red line at the
        // top. Distinct from empty (CTA names the step) and
        // loading (skeleton below).
        if (quote == null && error != null && !busy) {
            Spacer(Modifier.height(Spacing.md))
            HouseStateBlock(
                compact = true,
                heading = stringResource(R.string.swap_no_quote),
                detail = error,
                actionLabel = if (fromAsset != null && toOption != null &&
                    amountValid && !overBalance
                ) {
                    stringResource(R.string.common_try_again)
                } else {
                    null
                },
                actionTestTag = "swap-quote-retry",
                onAction = { diffSuppressed = false; fetchQuote(isRequote = false) },
                modifier = Modifier.testTag("swap-no-quote"),
            )
        }
        // R2: scroll-end breathing room — the tolerance row
        // was clipped by the pinned CTA at rest (R1 note);
        // the end spacer gives the scroll the range to lift
        // it fully clear.
        Spacer(Modifier.height(Spacing.md))

        // V7: while a quote is being fetched and none is on
        // screen yet, the quote block's shape fills the space
        // it will occupy — the form doesn't jump when the quote
        // lands. The kit's shared decision reads the raw flags
        // exactly: busy fetching, no quote held, no error shown.
        if (SkeletonPolicy.shouldShowSkeleton(
                loading = busy,
                hasData = quote != null,
                failed = error != null,
            )
        ) {
            Spacer(Modifier.height(Spacing.md))
            SkeletonQuoteBlock()
        }

        quote?.let { q ->
            // SA-06: the quote can outlive a cleared
            // selection; render nothing rather than crash
            // on the review card.
            val from = fromAsset ?: return@let
            val to = toOption ?: return@let
            val impactPct = com.chameleonsi.wallet.swap.SwapService.priceImpactPercent(q.fromAmountUsd, q.toAmountUsd, q.extraReceivedUsd)
            val impactLevel = com.chameleonsi.wallet.swap.SwapService.impactLevel(impactPct)
            Spacer(Modifier.height(Spacing.md))
            val minReceivedText = formatTokenAmount(q.toAmountMin, to.decimals, to.symbol)
            val receiveText = stringResource(
                R.string.swap_you_receive_approx,
                formatTokenAmount(q.toAmount, to.decimals, to.symbol),
            )
            val rateText = run {
                    val fromUnits = java.math.BigDecimal(q.fromAmount)
                        .divide(java.math.BigDecimal.TEN.pow(from.decimals))
                    val toUnits = java.math.BigDecimal(q.toAmount)
                        .divide(java.math.BigDecimal.TEN.pow(to.decimals))
                    val rate = if (fromUnits.signum() == 0) java.math.BigDecimal.ZERO
                    else toUnits.divide(fromUnits, 6, java.math.RoundingMode.DOWN).stripTrailingZeros()
                    stringResource(
                        R.string.swap_rate_line, from.symbol, rate.toPlainString(), to.symbol,
                    )
            }
            // CMP-02 disclosure: the aggregator that
            // produced this quote is named in the review,
            // whichever source won the ranking.
            val sourceText = when (q.source) {
                com.chameleonsi.wallet.swap.SwapQuote.SOURCE_KYBER -> "KyberSwap"
                com.chameleonsi.wallet.swap.SwapQuote.SOURCE_RELAY -> "Relay"
                com.chameleonsi.wallet.swap.SwapQuote.SOURCE_GASZIP -> "gas.zip"
                else -> "LI.FI"
            }
            val toolText = stringResource(
                R.string.swap_route_source_target,
                q.toolDisplayName.ifEmpty { q.tool }, sourceText, q.txTo.take(12),
            )
            // Batch 3 (minor12h item 3): the route path is
            // trading hops only — LI.FI's protocol fee step
            // is a fee, never a hop (RouteDisplayPolicy).
            // Venue names sanitised like all remote strings.
            val routePolicy = com.chameleonsi.wallet.swap.RouteDisplayPolicy
            val routeText = routePolicy.sheetPath(q.routeSteps)?.let {
                com.chameleonsi.wallet.ui.TokenText.sanitize(it)
            }
            val routeViaLine = routePolicy.viaLine(q.routeSteps)?.let {
                com.chameleonsi.wallet.ui.TokenText.sanitize(it)
            }
            val routeTokenPath = routePolicy.tokenPath(q.routeSteps)?.let {
                com.chameleonsi.wallet.ui.TokenText.sanitize(it)
            } ?: (from.symbol + " → " + to.symbol)
            val routeHopCount = routePolicy.hopCountText(q.routeSteps)
            // BUGFIX B1 (WB-22): the integrator-fee line is
            // always stated — charged, none, or not stated —
            // after LI.FI's own fee lines.
            val feeIncludedLabel = stringResource(R.string.swap_fee_included_in_quote)
            val feePaidOnTopLabel = stringResource(R.string.swap_fee_paid_on_top)
            val feeLines = q.feeCosts.map { fc ->
                    val amountPart = if (fc.amount != null && fc.tokenSymbol != null && fc.tokenDecimals != null) {
                        formatTokenAmount(fc.amount, fc.tokenDecimals, fc.tokenSymbol)
                    } else {
                        null
                    }
                    val usdPart = fc.amountUsd?.let {
                        context.getString(R.string.swap_approx_amount, usdText(it, fiatDisplay))
                    }
                    val pctPart = fc.percentage?.let {
                        " (" + it.multiply(java.math.BigDecimal(100)).stripTrailingZeros().toPlainString() + "%)"
                    } ?: ""
                    val netting = if (fc.included) feeIncludedLabel else feePaidOnTopLabel
                    listOfNotNull(fc.name + pctPart, amountPart, usdPart).joinToString(" · ") + " · " + netting
            } + com.chameleonsi.wallet.swap.IntegratorFeePolicy.line(q.feeCosts) { fc ->
                if (fc.integratorFeeAmount != null && fc.tokenSymbol != null && fc.tokenDecimals != null) {
                    formatTokenAmount(fc.integratorFeeAmount, fc.tokenDecimals, fc.tokenSymbol)
                } else {
                    null
                }
            }
            val ceilingText = if (impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.FORBIDDEN &&
                    com.chameleonsi.wallet.swap.SwapService.exceedsUserCeiling(impactPct, ceilingPct) && impactPct != null
                ) {
                    stringResource(
                        R.string.swap_price_impact_above_ceiling,
                        impactPct.setScale(1, java.math.RoundingMode.HALF_UP).toPlainString(),
                        ceilingPct,
                    )
                } else {
                    null
            }
            // Net-of-gas (CMP-02): the same figure the
            // ranking used — output minus gas minus on-top
            // fees. Unknown inputs label the net unknown;
            // a partial figure is never dressed as a total.
            val netValueUsd = com.chameleonsi.wallet.swap.NetOfGasRanking.netValueUsd(q)
            val netText = when {
                    netValueUsd != null && q.gasCostUsd != null ->
                        stringResource(
                            R.string.swap_net_after_fee,
                            usdText(netValueUsd, fiatDisplay),
                            usdText(q.gasCostUsd, fiatDisplay),
                        )
                    q.toAmountUsd != null ->
                        stringResource(
                            R.string.swap_you_receive_net_unknown,
                            usdText(q.toAmountUsd, fiatDisplay),
                        )
                    else -> null
            }
            val impactText = if (impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.NONE && impactPct != null) {
                    val lost = (q.fromAmountUsd ?: java.math.BigDecimal.ZERO) - (q.toAmountUsd ?: java.math.BigDecimal.ZERO)
                    val pctText = impactPct.setScale(1, java.math.RoundingMode.HALF_UP).toPlainString()
                    if (impactLevel == com.chameleonsi.wallet.swap.ImpactLevel.FORBIDDEN) {
                        stringResource(R.string.swap_price_impact_blocked, pctText)
                    } else {
                        stringResource(
                            R.string.swap_price_impact_lose, pctText, usdText(lost, fiatDisplay),
                        )
                    }
                } else {
                    null
            }
            // SA-06: snapshot both USD figures so the null
            // checks smart-cast into percentText.
            val gasCostUsd = q.gasCostUsd
            val fromAmountUsd = q.fromAmountUsd
            val feeShareText = if (com.chameleonsi.wallet.send.FeeShare.warns(gasCostUsd, fromAmountUsd) &&
                    gasCostUsd != null && fromAmountUsd != null
                ) {
                    stringResource(
                        R.string.swap_high_network_fees,
                        com.chameleonsi.wallet.send.FeeShare.percentText(gasCostUsd, fromAmountUsd),
                    )
                } else {
                    null
            }
            val defenseText = stringResource(R.string.swap_defense_calldata_on)
            val approvalText = if (from.contract != null) {
                    val spender = q.approvalAddress
                    // B18: name the spender from the bundled policy —
                    // an unnamed spender cannot reach this card (the
                    // policy refuses it in validateQuote first).
                    val knownName = com.chameleonsi.wallet.swap.SpenderPolicy.nameFor(chain.chainId, spender)
                    val label = when {
                        spender == null -> stringResource(R.string.swap_unknown_spender)
                        knownName != null ->
                            stringResource(R.string.swap_known_spender, knownName)
                        else -> com.chameleonsi.wallet.ui.AddressFormat.preview(spender)
                    }
                    stringResource(
                        R.string.swap_approval_exact_never_unlimited,
                        label,
                        formatTokenAmount(q.fromAmount, from.decimals, from.symbol),
                    )
                } else {
                    null
            }
            // SA-33: freshnessTextState (derived, per-second)
            // is read only by the pill leaf below.
            val severeAck = ackSevere
            val onSevereAck: (Boolean) -> Unit = { ackSevere = it }
            val slippageText = SlippagePolicy.reviewText(slippage)
            // DU-6 (§5.4): the gate banners stay on the surface,
            // frozen (SwapQuoteBanners, in the card's order).
            // BF4: the surface below them is the minimum +
            // freshness; every other row is verbatim in the
            // Details expander.
            // AUD-003: LI.FI omitted the USD values → the impact
            // is UNKNOWN and the quote is not confirmable. The
            // banner joins the gate banners on the surface
            // (never folded, no override — a fresh quote is the
            // remedy), exactly like the FORBIDDEN block.
            val impactUnknownText = if (
                com.chameleonsi.wallet.swap.ImpactPolicy.isUnknown(impactPct)
            ) {
                stringResource(com.chameleonsi.wallet.swap.ImpactPolicy.UNKNOWN_BANNER_RES)
            } else {
                null
            }
            val showBanners = ceilingText != null || feeShareText != null ||
                impactUnknownText != null || q.estimateOnly ||
                (impactText != null && impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.NONE)
            if (showBanners) {
                Spacer(Modifier.height(Spacing.md))
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SwapQuoteBanners(
                        impactText = impactText,
                        impactLevel = impactLevel,
                        ceilingText = ceilingText,
                        feeShareText = feeShareText,
                        severeAck = severeAck,
                        onSevereAck = onSevereAck,
                        impactUnknownText = impactUnknownText,
                        estimateOnly = q.estimateOnly,
                        estimateAck = ackEstimate,
                        onEstimateAck = { ackEstimate = it },
                    )
                }
            }
            Spacer(Modifier.height(Spacing.md))
            // route084: horizontal route — asset, smart routing,
            // asset, timer top-right. The quote auto-updates
            // when the timer expires.
            run {
                val chosenName = q.toolDisplayName.ifEmpty { q.tool }
                val chosenVia = routeViaLine?.takeIf {
                    !it.equals(chosenName, ignoreCase = true)
                }
                SwapRouteVisual(
                    fromSymbol = from.symbol,
                    fromChainId = chain.chainId,
                    fromContract = from.contract,
                    fromIconUrl = from.iconUrl,
                    fromChainName = chain.name,
                    toSymbol = to.symbol,
                    toChainId = to.key.chainId,
                    toContract = to.key.contract,
                    toIconUrl = to.iconUrl,
                    toChainName = Chain.BUILT_INS.firstOrNull {
                        it.chainId == to.key.chainId
                    }?.name ?: chain.name,
                    routingName = chosenName,
                    timerTextState = quoteTimerTextState,
                    modifier = Modifier
                        .bringIntoViewRequester(routeBringIntoView),
                )
            }
            // Batch 3 (minor12h item 3): the route on the
            // SURFACE — path + venues/hops/splits, no tap
            // needed. Unknown venues name the aggregator
            // alone; nothing is invented.
            Spacer(Modifier.height(Spacing.sm))
            Column(
                modifier = Modifier.fillMaxWidth().testTag("swap-route-surface"),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                // Wave3 destination review: destination
                // network + minimum, recipient (always you),
                // bridge tool + ETA, single-route/refund
                // wording — on the surface, never folded.
                if (q.toChainId != q.fromChainId) {
                    val destName = Chain.BUILT_INS.firstOrNull {
                        it.chainId == q.toChainId
                    }?.name ?: q.toChainId.toString()
                    HouseInfoRow(
                        stringResource(R.string.swap_destination_label),
                        if (q.estimateOnly) {
                            stringResource(
                                R.string.swap_destination_estimate_name,
                                destName,
                            )
                        } else {
                            destName
                        },
                    )
                    HouseInfoRow(
                        stringResource(R.string.swap_recipient_label),
                        stringResource(
                            R.string.swap_recipient_you,
                            vm.address.value?.let {
                                it.take(6) + "…" + it.takeLast(4)
                            } ?: "",
                        ),
                    )
                    HouseInfoRow(
                        stringResource(R.string.swap_bridge_label),
                        q.executionDurationSec?.let { secs ->
                            stringResource(
                                R.string.swap_bridge_value,
                                q.toolDisplayName.ifEmpty { q.tool },
                                if (secs < 90) "${secs}s" else "${(secs + 59) / 60} min",
                            )
                        } ?: q.toolDisplayName.ifEmpty { q.tool },
                    )
                    Text(
                        stringResource(R.string.swap_cross_note),
                        // Wave14: delivery/refund disclosure body strength.
                        style = MaterialTheme.typography.bodyMedium,
                        // Integration2 OSV: delivery/refund
                        // disclosure is safety copy, house ink.
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("swap-cross-note"),
                    )
                }
            }
            // route084: no Fees & route row/sheet and no
            // Relay comparison display. Details below is the
            // one place for estimate fee, route, rate,
            // impact and slippage.
            crossComparisons.forEach { comparison ->
                comparison.netValueUsd()?.let { net ->
                    Spacer(Modifier.height(Spacing.sm))
                    Text(
                        stringResource(
                            R.string.swap_comparison_line,
                            comparison.source.displayName,
                            usdText(net, fiatDisplay),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag(
                            "swap-comparison-" +
                                comparison.source.name.lowercase(),
                        ),
                    )
                }
            }
            sourceFailures.forEach { failure ->
                Spacer(Modifier.height(Spacing.sm))
                Text(
                    stringResource(R.string.swap_source_unavailable, failure),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("swap-source-failure"),
                )
            }
            HouseDetailsExpander(testTag = "swap-quote-details") {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    SwapQuoteReceiveLine(receiveText)
                    // route084: estimate fee + impact live in
                    // Details only (Fees & route removed).
                    q.gasCostUsd?.let { gasUsd ->
                        Text(
                            stringResource(
                                R.string.swap_estimate_fee,
                                usdText(gasUsd, fiatDisplay),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag(
                                "swap-details-estimate-fee",
                            ),
                        )
                    }
                    impactPct?.let { pct ->
                        Text(
                            stringResource(
                                R.string.solana_price_impact_approx,
                                pct.setScale(
                                    2,
                                    java.math.RoundingMode.HALF_UP,
                                ).stripTrailingZeros().toPlainString(),
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag(
                                "swap-details-impact",
                            ),
                        )
                    }
                    SwapQuoteDetails(
                        minReceivedText = minReceivedText,
                        rateText = rateText,
                        toolText = toolText,
                        routeText = routeText,
                        feeLines = feeLines,
                        netText = netText,
                        approvalText = approvalText,
                        slippageText = slippageText,
                        defenseText = defenseText,
                        // SA-33: freshness renders only in the
                        // pill leaf; details excludes it here.
                        freshnessText = "",
                        includeMinReceived = false,
                        includeFreshness = false,
                    )
                }
            }
            // G17: a worse replacement waits for an explicit
            // decision; the held quote above stays the only
            // confirmable one, and Confirm is disabled meanwhile.
            pendingDiff?.let { pending ->
                Spacer(Modifier.height(Spacing.md))
                QuoteDiffCard(
                    diffs = pending.diffs,
                    onAccept = {
                        quote = pending.newQuote
                        if (pending.fetchedAtMillis > 0L) {
                            quoteAtMillis = pending.fetchedAtMillis
                        }
                        // B5: the accepted quote's route list
                        // comes with it (a re-quote's fresh
                        // list; a route pick's own list).
                        if (pending.routes.isNotEmpty()) routes = pending.routes
                        if (pending.fetchedAtMillis > 0L) {
                            crossComparisons = pending.comparisons
                            sourceFailures = pending.failures
                            ackEstimate = false
                        }
                        quoteInputs = pending.inputs
                        pendingDiff = null
                        diffSuppressed = false
                    },
                    onKeep = { pendingDiff = null },
                )
            }
        }
    }
    // BH-108: Confirm/swipe/retry PINNED below the scroll
    // column — never buried under Route/Via/Fees, and an
    // expired quote's Retry is in thumb reach, not a scroll
    // hunt. Enablement/action are the shipped ones, moved.
    if (gatePassed && watching == null) {
        quote?.let { q ->
            val from = fromAsset
            val to = toOption
            if (from != null && to != null) {
                val impactPct = com.chameleonsi.wallet.swap.SwapService
                    .priceImpactPercent(q.fromAmountUsd, q.toAmountUsd, q.extraReceivedUsd)
                val impactLevel = com.chameleonsi.wallet.swap.SwapService
                    .impactLevel(impactPct)
            // VU6: the tap CTA and the swipe track read ONE
            // enablement value and run ONE action — the swipe
            // is armed in exactly the states where Confirm is
            // enabled (fresh quote, no held diff, impact allowed
            // and within the user's ceiling, severe acked).
            // CV054: quote must match current inputs.
            val quoteMatchesInputs = quoteInputs?.let { qi ->
                fromAsset?.swapKey() == qi.fromKey &&
                    toOption?.key == qi.toKey && raw == qi.raw &&
                    SlippagePolicy.effectiveFraction(slippage) ==
                    qi.slippageFraction
            } == true
            val confirmEnabled = !executing && !overBalance &&
                quoteMatchesInputs &&
                freshness == com.chameleonsi.wallet.swap.QuoteFreshness.State.FRESH &&
                pendingDiff == null &&
                impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.FORBIDDEN &&
                // AUD-003: UNKNOWN impact fails closed — an
                // unmeasurable quote is never confirmable.
                !com.chameleonsi.wallet.swap.ImpactPolicy.confirmBlocked(impactPct) &&
                !com.chameleonsi.wallet.swap.SwapService.exceedsUserCeiling(impactPct, ceilingPct) &&
                (impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.SEVERE || ackSevere) &&
                (!q.estimateOnly || ackEstimate)
            val executeSwap: () -> Unit = execute@{
                if (executing) return@execute // B5 double-submit guard
                executing = true; error = null
                scope.launch {
                    try {
                        // PR-8: the step-up gate, on the
                        // quote's own from-side fiat figure
                        // (the §2.5 pairing figure the journal
                        // uses). One gate for the whole
                        // execution — the approval it may send
                        // first is part of this signing, not a
                        // second one. A throw raises the
                        // AppRoot challenge and signs nothing.
                        vm.requireStepUp(
                            "swap",
                            q.fromAmountUsd?.let {
                                com.chameleonsi.wallet.ui.StepUpValue.Priced(it)
                            } ?: com.chameleonsi.wallet.ui.StepUpValue.Unpriceable,
                        )
                        val owner = vm.address.value ?: throw IllegalStateException("Wallet locked.")
                        // Wave3: rebuild the user request from
                        // the held inputs; executor revalidates
                        // quote+calldata against it before
                        // approval and again before the swap.
                        val crossRequest = if (q.toChainId != q.fromChainId) {
                            com.chameleonsi.wallet.swap.CrossUserRequest(
                                fromChainId = chain.chainId,
                                toChainId = to.key.chainId,
                                fromToken = from.contract
                                    ?: "0x0000000000000000000000000000000000000000",
                                toToken = to.key.contract
                                    ?: "0x0000000000000000000000000000000000000000",
                                fromAmount = q.fromAmount,
                                recipient = owner,
                            )
                        } else {
                            null
                        }
                        val approval = app.swapService.approvalIntentIfNeeded(
                            chain, q, owner, crossRequest = crossRequest,
                        )
                        if (approval != null) {
                            status = context.getString(R.string.swap_approving_exact_amount)
                            val approveHash = app.swapService.executeIntent(chain, approval, vm.currentSigner())
                            app.swapService.awaitConfirmation(chain, approveHash)
                        }
                        status = context.getString(R.string.swap_swapping)
                        val intent = app.swapService.swapIntent(
                            chain, q, owner,
                            crossRequest = crossRequest,
                        )
                        val hash = app.swapService.executeIntent(chain, intent, vm.currentSigner())
                        vm.notePendingHash(chain.chainId, hash)
                        // RECHECK F3 (CORE-050/146): LI.FI status
                        // polling starts at broadcast; the result
                        // screen and Activity read the same flow.
                        // LI.FI status polling is LI.FI's
                        // alone — a KyberSwap broadcast is
                        // tracked by its receipt, never by
                        // asking LI.FI about a hash it never
                        // routed.
                        if (q.source != com.chameleonsi.wallet.swap.SwapQuote.SOURCE_KYBER) {
                            vm.noteLifiSwap(
                                chain.chainId, hash, q.tool,
                                toChainId = q.toChainId,
                                toToken = q.toToken,
                                toAmountMin = q.toAmountMin,
                                recipient = owner,
                                provider = q.source,
                                providerRef = q.providerRef ?: "",
                            )
                        }
                        // G30 journal (§7.2): the broadcast swap —
                        // both legs from the quote's one from-side
                        // fiat figure (§2.5 pairing identity).
                        vm.recordJournalSwap(from, to, q.fromAmount, q.toAmount, q.fromAmountUsd, hash)
                        haptics.perform(Haptics.Action.BROADCAST)
                        // G4: the result screen takes it
                        // from the broadcast — it polls the
                        // receipt and the reviewed-payment
                        // match itself; "Swap complete" as a
                        // status string is retired.
                        status = null
                        result = SwapResultUi(
                            hash = hash,
                            chain = chain,
                            amountText = formatTokenAmount(q.fromAmount, from.decimals, from.symbol),
                            recipientText = owner,
                            feeText = q.gasCostUsd?.let {
                                context.getString(
                                    R.string.swap_approx_amount, usdText(it, fiatDisplay),
                                )
                            },
                            expectedTo = intent.to,
                            expectedValue = intent.value,
                            expectedDataHex = Hex.bytesToHex(intent.data),
                            startedAtMillis = System.currentTimeMillis(),
                            destinationName = if (crossRequest != null) {
                                Chain.BUILT_INS.firstOrNull {
                                    it.chainId == q.toChainId
                                }?.name
                            } else {
                                null
                            },
                            destinationMinText = if (crossRequest != null) {
                                if (q.estimateOnly) {
                                    "≈ " + formatTokenAmount(
                                        q.toAmount, to.decimals, to.symbol,
                                    ) + " estimate"
                                } else {
                                    formatTokenAmount(
                                        q.toAmountMin, to.decimals, to.symbol,
                                    ) + " minimum"
                                }
                            } else {
                                null
                            },
                            provider = q.source,
                        )
                    } catch (e: Exception) {
                        if (e is SendBlockedException) {
                            haptics.perform(Haptics.Action.BLOCKED)
                        }
                        // F-03 / QA-002 family: the execute leg's
                        // classified broadcast line — raw node text
                        // to the log; wallet-authored refusals
                        // (SendBlockedException) pass through the
                        // classifier verbatim, as on Send.
                        android.util.Log.w("Swap", "swap execute failed: ${e.javaClass.simpleName}")
                        error = com.chameleonsi.wallet.send.SendErrorPresentation.broadcastLine(
                            e.message, chain.nativeSymbol,
                        ).resolve(context)
                        status = null
                    } finally {
                        executing = false
                    }
                }
            }
            // swapquote082: ONE single button in the pinned
            // slot. Before a quote it reads Get quote (below);
            // with a quote the same slot becomes Swipe to
            // swap — text and behaviour replaced, nothing
            // else. Armed only while the quote is FRESH and
            // every gate passes (same confirmEnabled value);
            // expiry auto re-quotes and re-arms it.
            SwipeToConfirm(
                label = when {
                    executing -> stringResource(R.string.swap_working)
                    quoteExpired || busy ->
                        stringResource(R.string.swap_quote_requoting_short)
                    else -> stringResource(R.string.swap_swipe_to_swap)
                },
                armed = confirmEnabled,
                onDragStart = { haptics.perform(Haptics.Action.CONFIRM_PRESS) },
                onConfirm = executeSwap,
                testTagPrefix = "swap-swipe-confirm",
            )
            }
        }
    }
    if (quote == null && gatePassed && watching == null) {
        // nochips079: slippage lives beside MAX in the
        // shortcut row; no numeric pad, no pinned slab.
        if (busy) {
            // BH-508: a quote fetch in flight says so where
            // the tap happened — never a dead-looking CTA.
            Text(
                stringResource(R.string.swap_getting_quote),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("swap-getting-quote")
                    .semantics {
                        liveRegion =
                            androidx.compose.ui.semantics.LiveRegionMode.Polite
                    },
            )
            Spacer(Modifier.height(Spacing.xs))
        }

        // REMAINS053: blocker reason is CTA stateDescription
        // only (mirrors Send; visible "Enter amount" orphan removed).
        val swapBlocker = com.chameleonsi.wallet.ui.MoneyScreensPolicy.swapBlockerReason(
            hasFrom = fromAsset != null,
            hasTo = toOption != null,
            amountValid = amountValid,
            overBalance = overBalance,
        )
        MoneyPrimaryButton(
            modifier = if (swapBlocker != null) {
                Modifier.semantics { stateDescription = swapBlocker }
            } else {
                Modifier
            },
            label = stringResource(R.string.swap_get_quote),
            blockerLabel = null,
            enabled = !busy && fromAsset != null && toOption != null && amountValid,
            working = busy,
            testTag = "swap-get-quote-cta",
            onClick = { diffSuppressed = false; fetchQuote(isRequote = false) },
        )
    }
    }


    // news087: chains-only selector for the chain pill.
    chainPickerSide?.let { side ->
        SwapChainSheet(
            selectedChainId = if (side == SwapSide.FROM) {
                chain.chainId
            } else {
                toOption?.key?.chainId ?: chain.chainId
            },
            onDismiss = { chainPickerSide = null },
            onPick = { picked ->
                chainPickerSide = null
                when (side) {
                    SwapSide.FROM -> {
                        val native = assets.firstOrNull {
                            it.chain.chainId == picked.chainId &&
                                it.contract == null
                        } ?: AssetRow(
                            chain = picked, token = null,
                            symbol = picked.nativeSymbol,
                            name = picked.name, contract = null,
                            rawBalance = java.math.BigInteger.ZERO,
                            decimals = picked.nativeDecimals,
                            usdPrice = null, usdValue = null,
                            iconUrl = null,
                        )
                        selectFrom(native)
                    }
                    SwapSide.TO -> {
                        val option = buildToOptions(picked, assets)
                            .firstOrNull {
                                it.key.contract == null &&
                                    (fromKey == null ||
                                        !it.key.sameToken(fromKey))
                            } ?: defaultToOption(
                                picked, assets, fromKey,
                            )
                        option?.let { selectTo(it) }
                    }
                }
            },
        )
    }

    // Sheets extracted (dex register limit: SwapScreen
    // VerifyError v256) — behaviour unchanged.
    SwapSheets(
        assets = assets, fromAsset = fromAsset, chain = chain,
        watching = watching, onReceiveAsset = onReceiveAsset,
        selectFrom = ::selectFrom, selectTo = ::selectTo,
        pickerSide = pickerSide, onPickerSide = { pickerSide = it },
        toOption = toOption, toOptions = toOptions,
        fromOptions = fromOptions, fromKey = fromKey,
        app = app, nonEvmEntries = nonEvmEntries,
        onUserPickedFrom = { userPickedFrom = it },
        onNonEvmSwap = {
            nonEvmSwap = it
            vm.preservedNonEvmSwapKey =
                it?.let { entry -> vm.nonEvmDraftKey(entry) }
        },
        unverifiedCandidate = unverifiedCandidate,
        onUnverifiedCandidate = { unverifiedCandidate = it },
        unverifiedSide = unverifiedSide,
        onUnverifiedSide = { unverifiedSide = it },
        addressCandidate = addressCandidate,
        onAddressCandidate = { addressCandidate = it },
        showSlippage = showSlippage,
        onShowSlippage = { showSlippage = it },
        slippage = slippage, onSlippage = { slippage = it },
        invalidateQuote = ::invalidateQuote,
        scope = scope, onBusy = { busy = it },
        onError = { error = it }, context = context,
    )
}

/**
 * Swap sheets (buy / picker / unverified / slippage),
 * extracted from SwapScreen after a dex VerifyError
 * (register v256) on device — same state, same gates.
 */
@Suppress("LongParameterList", "LongMethod")
@Composable
private fun SwapSheets(
    assets: List<AssetRow>, fromAsset: AssetRow?, chain: Chain,
    watching: Any?, onReceiveAsset: (AssetRow?) -> Unit,
    selectFrom: (AssetRow) -> Unit, selectTo: (PickerOption) -> Unit,
    pickerSide: SwapSide?, onPickerSide: (SwapSide?) -> Unit,
    toOption: PickerOption?, toOptions: List<PickerOption>,
    fromOptions: List<PickerOption>, fromKey: SwapTokenKey?,
    app: com.chameleonsi.wallet.WalletApplication,
    nonEvmEntries: List<WalletViewModel.NonEvmUi>,
    onUserPickedFrom: (Boolean) -> Unit,
    onNonEvmSwap: (WalletViewModel.NonEvmUi?) -> Unit,
    unverifiedCandidate: PickerOption?,
    onUnverifiedCandidate: (PickerOption?) -> Unit,
    unverifiedSide: SwapSide?,
    onUnverifiedSide: (SwapSide?) -> Unit,
    addressCandidate: Pair<Chain, String>?,
    onAddressCandidate: (Pair<Chain, String>?) -> Unit,
    showSlippage: Boolean, onShowSlippage: (Boolean) -> Unit,
    slippage: SlippagePolicy.Choice,
    onSlippage: (SlippagePolicy.Choice) -> Unit,
    invalidateQuote: () -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
    onBusy: (Boolean) -> Unit, onError: (String?) -> Unit,
    context: android.content.Context,
) {
    // ---- Picker sheet (G16 / W2) ----
    pickerSide?.let { side ->
        val scopeChainId = if (side == SwapSide.FROM) chain.chainId
            else (toOption?.key?.chainId ?: chain.chainId)
        val localScoped = buildToOptions(
            Chain.ALL.firstOrNull { it.chainId == scopeChainId } ?: chain, assets)
        // remains078: opposite-side canonical stays in
        // the list, rendered disabled + Selected by the
        // sheet (PEPE/UNI absent, impostors only, before).
        // news087 (ChameleonSI): chain tokens only, not
        // others — the picker list is built from this
        // chain alone (opposite-side other-chain rows
        // no longer ride in as disabled Selected).
        val options = localScoped
            .distinctBy { it.key.chainId to it.key.contract?.lowercase() }
        SwapTokenPickerSheet(
            options = options,
            addressChain = Chain.ALL.firstOrNull { it.chainId == scopeChainId } ?: chain,
            scopeChainId = scopeChainId,
            allowAddressEntry = true,
            searchMerge = { q, cid ->
                // fixall Batch B (BH-102/701, shared-file
                // surgical): search rows are registry-checked
                // (canonical PEPE/SHIB/WETH/USDC are verified
                // with registry decimals, never "Unverified"
                // with an invented 18), and unrelated
                // quote-side rows (WETH under a SHIB/PEPE
                // query) are dropped by relevance tier; an
                // exact-address query keeps only that contract.
                val exact = SwapPickerPolicy.exactAddress(q)
                runCatching { app.marketService.searchTokens(q) }.getOrDefault(emptyList())
                    .filter { it.chainId == cid }
                    .filter { c ->
                        if (exact != null) {
                            c.contract.equals(exact, ignoreCase = true)
                        } else {
                            com.chameleonsi.wallet.market.SearchQuery
                                .relevanceTier(c.symbol, c.name, q) < 4
                        }
                    }
                    .map { c ->
                        val registry = TokenRegistry.find(c.chainId, c.contract)
                        PickerOption(
                            SwapTokenKey(c.chainId, c.contract),
                            registry?.symbol ?: c.symbol,
                            registry?.name ?: c.name,
                            decimals = registry?.decimals ?: 18,
                            verified = registry != null,
                            source = "search",
                            iconUrl = com.chameleonsi.wallet.swap
                                .SwapCatalogueService.safeIconUrl(c.imageUrl),
                        )
                    }
            },
            // C1: mark + scroll to this side's current token.
            selectedKey = if (side == SwapSide.FROM) fromKey else toOption?.key,
            disabledKey = if (side == SwapSide.FROM) toOption?.key else fromKey,
            onDismiss = { onPickerSide(null) },
            onPick = { option ->
                // remains078 defence: disabled Selected row
                // can never construct a same-token pair,
                // even via catalogue/search twins.
                val oppositeKey = if (side == SwapSide.FROM) {
                    toOption?.key
                } else {
                    fromKey
                }
                if (SwapPickerPolicy.isDisabledSelected(
                        option, oppositeKey,
                    )
                ) {
                    return@SwapTokenPickerSheet
                }
                // BH-101: Solana/TON scopes route to their
                // executable swap surface.
                if (option.key.chainId in setOf(-2L, -17L)) {
                    onPickerSide(null)
                    val kind = if (option.key.chainId == -2L) "SOL" else "TON"
                    nonEvmEntries.firstOrNull { it.kind == kind }
                        ?.let { entry ->
                            onUserPickedFrom(true)
                            onNonEvmSwap(entry)
                        }
                    return@SwapTokenPickerSheet
                }
                when (side) {
                    SwapSide.FROM -> {
                        val held = assets.firstOrNull { it.swapKey().sameToken(option.key) }
                        when {
                            held != null -> {
                                onPickerSide(null)
                                selectFrom(held)
                            }
                            // BH-508: a wallet-verified token
                            // (native/registry) is never
                            // "Unverified" just because it is
                            // unheld/offline — select it as a
                            // zero-balance row directly.
                            option.verified -> {
                                onPickerSide(null)
                                val optChain = Chain.ALL.firstOrNull {
                                    it.chainId == option.key.chainId
                                } ?: chain
                                selectFrom(
                                    AssetRow(
                                        chain = optChain, token = null,
                                        symbol = option.symbol,
                                        name = option.name,
                                        contract = option.key.contract,
                                        rawBalance = java.math.BigInteger.ZERO,
                                        decimals = option.decimals,
                                        usdPrice = null, usdValue = null,
                                        iconUrl = option.iconUrl,
                                    ),
                                )
                            }
                            // BH-110: picker stays open under
                            // the interstitial; Cancel returns
                            // to it with the query intact.
                            else -> {
                                onUnverifiedSide(side)
                                onUnverifiedCandidate(option)
                            }
                        }
                    }
                    SwapSide.TO -> if (!option.verified) {
                        onUnverifiedSide(side); onUnverifiedCandidate(option)
                    } else {
                        onPickerSide(null)
                        selectTo(option)
                    }
                }
            },
            onPickAddress = { addrChain, address ->
                // BH-110: same — Cancel returns to the picker.
                onAddressCandidate(addrChain to address)
            },
        )
    }

    // ---- Unverified interstitial (G16 / W2) ----
    unverifiedCandidate?.let { option ->
        UnverifiedTokenDialog(
            symbol = option.symbol,
            name = option.name,
            address = option.key.contract ?: "",
            chainName = Chain.ALL.firstOrNull { it.chainId == option.key.chainId }?.name ?: "",
            onCancel = { onUnverifiedCandidate(null) },
            onUse = {
                onPickerSide(null)
                onUnverifiedCandidate(null)
                val side2 = unverifiedSide; onUnverifiedSide(null)
                scope.launch {
                    onBusy(true)
                    val optChain = Chain.ALL.firstOrNull { it.chainId == option.key.chainId } ?: chain
                    try {
                        val resolved = if (option.key.contract != null) {
                            val info = TokenMetadata.fetch(RpcClient(optChain), optChain, option.key.contract)
                            option.copy(symbol = info.symbol, name = info.name, decimals = info.decimals)
                        } else option
                        if (side2 == SwapSide.FROM) {
                            val held = assets.firstOrNull { it.swapKey().sameToken(resolved.key) }
                            if (held != null) selectFrom(held.copy(decimals = resolved.decimals))
                            else selectFrom(AssetRow(chain = optChain, token = null,
                                symbol = resolved.symbol, name = resolved.name,
                                contract = resolved.key.contract,
                                rawBalance = java.math.BigInteger.ZERO,
                                decimals = resolved.decimals, usdPrice = null, usdValue = null,
                                iconUrl = resolved.iconUrl))
                        } else selectTo(resolved)
                    } catch (e: Exception) {
                        onError(context.getString(R.string.swap_address_not_erc20, optChain.name))
                    } finally { onBusy(false) }
                }
            },
        )
    }
    addressCandidate?.let { (addrChain, address) ->
        UnverifiedTokenDialog(
            symbol = "?",
            name = stringResource(R.string.swap_unknown_token),
            address = address,
            chainName = addrChain.name,
            onCancel = { onAddressCandidate(null) },
            onUse = {
                onPickerSide(null)
                onAddressCandidate(null)
                scope.launch {
                    onBusy(true)
                    try {
                        val info = TokenMetadata.fetch(RpcClient(addrChain), addrChain, address)
                        selectTo(
                            PickerOption(
                                key = SwapTokenKey(addrChain.chainId, address),
                                symbol = info.symbol,
                                name = info.name,
                                decimals = info.decimals,
                                verified = false,
                                // 0.10.65: contract-keyed Dex
                                // CDN icon for address entry.
                                iconUrl = TokenIconPolicy
                                    .dexCdnUrl(addrChain.chainId, address),
                            ),
                        )
                    } catch (e: Exception) {
                        onError(context.getString(R.string.swap_address_not_erc20, addrChain.name))
                    } finally {
                        onBusy(false)
                    }
                }
            },
        )
    }

    // ---- Slippage sheet (G17 / W6) ----
    if (showSlippage) {
        SlippageSheet(
            current = slippage,
            onDismiss = { onShowSlippage(false) },
            onSelect = { choice ->
                onSlippage(choice)
                onShowSlippage(false)
                // A new tolerance changes the quote's floor:
                // the held quote was computed under the old one.
                invalidateQuote()
            },
        )
    }
}

/**
 * DS-1: a swap selector's rendering snapshot — the values
 * SwapSelectorRow draws, captured as data so the
 * panels' AnimatedContent crossfade can keep rendering the
 * outgoing token as itself while the incoming one fades in
 * (the content is a function of the face, never of the
 * already-swapped state).
 */
private data class SwapSelectorFace(
    val symbol: String,
    val chainId: Long,
    val contract: String?,
    val title: String,
    val subtitle: String,
    // The token's payload/catalogue image, so the selector
    // disc shows the same icon the picker row showed
    // instead of dropping to initials on selection.
    val dexImageUrl: String? = null,
)

/** One swap panel (G16): the surface the selector, amount and
 *  balance lines live on — the U4 picker-row language, deepened
 *  into the GPT-04 panel anatomy. */
@Composable
private fun SwapPanel(content: @Composable () -> Unit) {
    // B1: compact panel — label+balance one row, selector and
    // amount share the rhythm; no tall empty slab.
    // B1: filled panel, no outline box (F0 grammar).
    // Anatomy (reference swap): flat grey panel.
    Surface(
        shape = androidx.compose.foundation.shape.RoundedCornerShape(SizeTokens.SwapCardRadius),
        color = com.chameleonsi.wallet.ui.theme.moneyPanelColor(),
        shadowElevation = Spacing.xs * 0,
        modifier = Modifier.fillMaxWidth(),
    ) {
        // Step 4 round 2: taller panels eat the dead bottom
        // (content grows, void shrinks; no invented content).
        Column(
            // RETEST10H VA-01 + VH-705: panel vertical
            // padding md — the lg slab pushed the % chips
            // under the scroll fold (ghost chips).
            // REMAINS055: vertical sm (was md) reclaims 16dp
            // over two panels so the default-on keypad fits
            // without clipping the % chips at rest.
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs), // nochips079 smaller panels
        ) { content() }
    }
}


/**
 * Swap panel header. swapfrom081 (ChameleonSI): Buy/green
 * circle removed; From/To unified compact. Only the
 * chain selector (icon + chain name) is clickable, so
 * its ripple is bounded to that pill — never the whole
 * From/To section. Label and balance are plain text.
 */
@Composable
private fun SwapPanelHeader(
    labelRes: Int,
    chain: Chain,
    balanceText: String,
    chainTag: String,
    onChainClick: () -> Unit,
) {
    val headerDescription = stringResource(labelRes) +
        " · " + chain.name +
        (if (balanceText.isNotEmpty()) " · " + balanceText else "")
    Row(
        Modifier.fillMaxWidth()
            .heightIn(min = SizeTokens.MoneyPanelHeaderHeight)
            .padding(horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // route084: fixed label width — "From" is wider than
        // "To", so without it the chain icon and chain name
        // (Ethereum) start at different x in the two panels.
        // token085 (ChameleonSI): pill closer to From/To — the
        // slot is the measured wider label, not a 56dp slab,
        // so both pills start at the same x, tight to label.
        val labelStyle = MaterialTheme.typography.bodyMedium
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val fromLabel = stringResource(R.string.swap_from)
        val toLabel = stringResource(R.string.swap_to)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val labelWidth = with(density) {
            maxOf(
                measurer.measure(fromLabel, labelStyle).size.width,
                measurer.measure(toLabel, labelStyle).size.width,
            ).toDp()
        }
        Text(
            stringResource(labelRes),
            style = labelStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.width(labelWidth),
        )
        Spacer(Modifier.width(Spacing.xs))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .heightIn(min = SizeTokens.MoneyPanelHeaderHeight)
                .clip(MaterialTheme.shapes.extraLarge)
                .semantics { contentDescription = headerDescription }
                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                    onChainClick()
                }
                .testTag(chainTag)
                .padding(horizontal = Spacing.sm),
        ) {
            TokenIcon(
                chain.nativeSymbol, chain.chainId, null,
                iconSize = SizeTokens.ChainDiscSmall,
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                chain.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1, softWrap = false,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.weight(1f))
        Text(
            balanceText,
            style = MaterialTheme.typography.bodyMedium.asFigures(),
            color = MaterialTheme.colorScheme.onSurface, maxLines = 1,
        )
    }
}

/**
 * Batch C: flip disc extracted from SwapScreen; the
 * clickable disc itself carries "Switch tokens" (the glyph
 * inside is decorative), so the container is labelled.
 */
@Composable
private fun SwapFlipDisc(
    enabled: Boolean,
    rotation: Float,
    onClick: () -> Unit,
) {
    val flipLabel = stringResource(R.string.swap_switch_tokens)
    // Anatomy: white flip pill on the seam.
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surface,
        border = androidx.compose.foundation.BorderStroke(
            SizeTokens.Hairline,
            MaterialTheme.colorScheme.outlineVariant,
        ),
        shadowElevation = SizeTokens.RingStroke,
        modifier = Modifier
            .requiredSize(SizeTokens.SwapFlip)
            .clip(CircleShape)
            .semantics { contentDescription = flipLabel }
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
            ) { onClick() }
            .testTag("swap-flip"),
    ) {
        // B1 loop 2: centred glyph (padding clipped it blank).
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                AppIcons.SwapOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .size(SizeTokens.IconGlyph)
                    .graphicsLayer { rotationZ = rotation },
            )
        }
    }
}

/** Measure the token pill first. Keep the amount on the leading edge and
 * move the pill below when it would leave less than three em for digits. */
@Composable
private fun SwapAmountRow(amount: @Composable () -> Unit, selector: @Composable () -> Unit) {
    val digitSize = MaterialTheme.typography.titleLarge.fontSize
    Layout(
        content = { Box { amount() }; Box { selector() } },
        modifier = Modifier.fillMaxWidth(),
    ) { children, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val pill = children[1].measure(loose)
        val gap = Spacing.sm.roundToPx()
        val remaining = constraints.maxWidth - pill.width - gap
        val stacked = remaining < digitSize.roundToPx() * 3
        val value = children[0].measure(if (stacked) loose else loose.copy(maxWidth = remaining))
        val height = if (stacked) value.height + gap + pill.height else maxOf(value.height, pill.height)
        layout(constraints.maxWidth, height) {
            pill.placeRelative(0, if (stacked) 0 else (height - pill.height) / 2)
            value.placeRelative(constraints.maxWidth - value.width, if (stacked) pill.height + gap else (height - value.height) / 2)
        }
    }
}

@Composable
private fun SwapSelectorRow(
    symbol: String,
    chainId: Long,
    contract: String?,
    title: String,
    subtitle: String,
    tag: String,
    dexImageUrl: String? = null,
    onClick: () -> Unit,
) {
    // B1: selector is a compact pill beside the amount —
    // symbol over network, one tap to the picker.
    Surface(
        shape = androidx.compose.foundation.shape
            .RoundedCornerShape(SizeTokens.MoneySelectorRadius),
        color = androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier
            // REDO C2 selector left, no pill ground
            // RETEST10H VA-22: clip ripple to the selector
            // silhouette (square container corners showed
            // behind the selector).
            // Batch C: label semantics before clickable
            // (container was unlabelled).
            // nochips079: selector bracket shrunk to the
            // 48dp touch floor (was 68dp slab).
            .heightIn(min = SizeTokens.TouchTarget)
            .clip(
                androidx.compose.foundation.shape
                    .RoundedCornerShape(SizeTokens.MoneySelectorRadius),
            )
            .semantics {
                contentDescription = if (subtitle.isEmpty()) {
                    title
                } else {
                    title + " · " + subtitle
                }
            }
            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onClick() }
            .testTag(tag),
    ) {
    Row(
        modifier = Modifier
            .heightIn(min = SizeTokens.TouchTarget)
            .padding(horizontal = Spacing.md, vertical = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            TokenIcon(
                symbol, chainId, contract,
                iconSize = SizeTokens.MoneySelectorIconDisc,
                dexImageUrl = dexImageUrl,
            )
        }
        Spacer(Modifier.width(Spacing.sm))
        // audit074: titleMedium (18/24 SemiBold) — the same
        // selector title species as the Send slab, replacing
        // the hand-copied 18sp titleLarge copy.
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(Spacing.sm))
        Icon(
            AppIcons.ChevronRightOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(SizeTokens.GlyphSmall),
        )
    }
    }
}

/**
 * swaprow080: one row, five equal cells
 * (25/50/75/MAX/slippage-%). No wrap, no second row —
 * the USD button and "Slippage Auto" words that forced
 * the old 3+3 wrap are gone.
 */
@Composable
private fun SwapShortcuts(
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        content = content,
    )
}

@Composable
private fun ShortcutCell(
    label: String,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    contentDescription: String = label,
    onClick: () -> Unit,
) {
    // Makeover V: pill shortcuts; MAX is the filled one —
    // button order reads 25/50/75/MAX/% at a glance.
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = when {
            filled && enabled -> com.chameleonsi.wallet.ui.theme.moneyPrimaryColor()
            // Zero-balance chips must read disabled at a
            // glance: paler ground + hairline, not the
            // enabled tonal fill with muted text only.
            !enabled -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.secondaryContainer
        },
        border = if (!enabled) {
            androidx.compose.foundation.BorderStroke(
                Spacing.hairline,
                MaterialTheme.colorScheme.outlineVariant,
            )
        } else {
            null
        },
        modifier = modifier
            // RETEST10H VA-01/22: 48dp touch floor (was
            // 50dp ButtonHeight) and ripple clipped to the
            // pill silhouette.
            .heightIn(min = SizeTokens.TouchTarget)
            .clip(MaterialTheme.shapes.extraLarge)
            .semantics { this.contentDescription = contentDescription }
            .clickable(
                enabled = enabled,
                role = androidx.compose.ui.semantics.Role.Button,
            ) { onClick() }
            .testTag(tag),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = Spacing.sm)) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    !enabled -> MaterialTheme.colorScheme.onSurfaceVariant
                    filled -> com.chameleonsi.wallet.ui.theme.moneyOnPrimaryColor()
                    else -> MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * G17 (W4): the worse-re-quote decision card. The replacement
 * quote is NOT on screen as the quote — only its changed
 * fields, old → new. "Use new quote" is the only way it takes
 * effect; "Keep current quote" dismisses it (the held quote
 * keeps ageing on its own clock).
 */
@Composable
fun QuoteDiffCard(
    diffs: List<QuoteFieldDiff>,
    onAccept: () -> Unit,
    onKeep: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth().testTag("swap-diff-card"),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.lg),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            Text(stringResource(R.string.swap_new_quote_is_worse), style = MaterialTheme.typography.titleMedium)
            Text(
                // SIMP: the operative fact only — the dropped
                // first sentence ("The route changed while
                // the old quote was on screen") restated the
                // title above and the diff rows below.
                stringResource(R.string.swap_nothing_replaced_yet),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            diffs.forEach { diff ->
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        diff.field,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "${diff.oldText} → ${diff.newText}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.xs))
            HousePrimaryButton(
                label = stringResource(R.string.swap_use_new_quote),
                testTag = "swap-diff-accept",
                onClick = onAccept,
            )
            HouseSecondaryButton(
                label = stringResource(R.string.swap_keep_current_quote),
                modifier = Modifier.fillMaxWidth(),
                testTag = "swap-diff-keep",
                onClick = onKeep,
            )
        }
    }
}

/**
 * G17 (W6): the slippage sheet — Auto by default, one-tap
 * presets, and a custom percent entry. A selection is a
 * per-swap override (never persisted) and invalidates the
 * held quote, which the caller performs in [onSelect].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlippageSheet(
    current: SlippagePolicy.Choice,
    onDismiss: () -> Unit,
    onSelect: (SlippagePolicy.Choice) -> Unit,
) {
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf<String?>(null) }
    val context = androidx.compose.ui.platform.LocalContext.current
    // DS-2: FORM kind — the custom-percent field makes this
    // a form-bearing sheet (full detent + keyboard lift).
    HouseSheet(
        onDismissRequest = onDismiss,
        kind = SheetContainerPolicy.SheetKind.FORM,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().houseSheetPadding(),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            HouseSheetTitle(stringResource(R.string.swap_slippage_limit))
            Text(
                // SIMP: the definition + the trade-off in one
                // line. The dropped third sentence ("Changing
                // slippage fetches a new quote") stated what
                // the surface itself shows: choosing closes
                // the sheet, the held quote clears and the
                // CTA returns to "Get quote".
                stringResource(R.string.swap_slippage_explanation),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            SlippageChoiceRow(
                label = SlippagePolicy.label(SlippagePolicy.Choice.Auto),
                selected = current == SlippagePolicy.Choice.Auto,
                tag = "swap-slippage-auto",
            ) { onSelect(SlippagePolicy.Choice.Auto) }
            SlippagePolicy.PRESET_PERCENTS.forEach { pct ->
                val choice = SlippagePolicy.preset(pct)
                SlippageChoiceRow(
                    // B14-01: presets are decimal strings
                    // ("0.1"); swap_percent is %1$d for the
                    // int shortcuts and crashed the sheet
                    // (IllegalFormatConversionException).
                    label = stringResource(R.string.solana_percent, pct),
                    selected = current == choice,
                    tag = "swap-slippage-preset-$pct",
                ) { onSelect(choice) }
            }
            Row(
                // DS-3: top-aligned — the field's reserved
                // supporting slot (below) would otherwise
                // pull the Apply button off the control's
                // centre; the button's top padding re-centres
                // it on the 56 dp control exactly.
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                // DS-3 (X6): the custom-percent error moves
                // into the field's supporting slot (reserved —
                // the Apply button beside it no longer jumps
                // when the error lands).
                HouseField(
                    value = customText,
                    onValueChange = { customText = it; customError = null },
                    label = stringResource(R.string.swap_custom_percent),
                    singleLine = true,
                    error = customError,
                    reserveSupportingSlot = true,
                    modifier = Modifier.weight(1f).testTag("swap-slippage-custom-field"),
                )
                Spacer(Modifier.width(Spacing.sm))
                HousePrimaryButton(
                    label = stringResource(R.string.swap_use),
                    fillWidth = false,
                    testTag = "swap-slippage-custom-apply",
                    modifier = Modifier.padding(top = Spacing.sm),
                    onClick = {
                        val fraction = SlippagePolicy.parseCustomPercent(customText)
                        if (fraction == null) {
                            customError = context.getString(R.string.swap_enter_percent_range)
                        } else {
                            onSelect(SlippagePolicy.Choice.Custom(fraction))
                        }
                    },
                )
            }
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

/**
 * B5 (R8): one route in the multi-route list — a title-only
 * row in the slippage choice row's language: the tool's name
 * (with the Best marker on rank 1, the one piece of state
 * the list must show at a glance) and the receive figure.
 * The held route is highlighted; tapping another route is
 * the pick [SwapScreen]'s selectRoute arbitrates.
 */
@Composable
fun SwapRouteRow(
    toolName: String,
    receiveText: String,
    viaText: String? = null,
    usdText: String?,
    best: Boolean,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth()
            .semantics {
                contentDescription = toolName +
                    (viaText?.let { " · " + it } ?: "") +
                    " · " + receiveText
            }
            .selectable(
                selected = selected,
                role = androidx.compose.ui.semantics.Role.RadioButton,
            ) { onClick() }
            .testTag(tag),
    ) {
        // Autoroutes capture-found: the figure broke
        // mid-number beside Best/check and went vertical
        // at 320dp/font2.0. HouseValuePair stacks the
        // figure whole under the route identity instead.
        HouseValuePair(
            modifier = Modifier.padding(Spacing.lg),
            leading = {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            toolName,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        if (best) {
                            Spacer(Modifier.width(Spacing.sm))
                            Text(
                                stringResource(R.string.swap_best), // Best mark labelLarge
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (selected) {
                            Spacer(Modifier.width(Spacing.sm))
                            Icon(
                                AppIcons.CheckOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(
                                    SizeTokens.GlyphSmall,
                                ),
                            )
                        }
                    }
                    if (viaText != null) {
                        Text(
                            viaText,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            },
            trailing = {
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        receiveText,
                        style = MaterialTheme.typography.bodyLarge
                            .asFigures(),
                        softWrap = false, maxLines = 1,
                    )
                    if (usdText != null) {
                        Text(
                            usdText,
                            style = MaterialTheme.typography.bodyMedium
                                .asFigures(),
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = false, maxLines = 1,
                        )
                    }
                }
            },
        )
    }
}

@Composable
private fun SlippageChoiceRow(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.fillMaxWidth()
            .semantics { contentDescription = label }
            .selectable(
                selected = selected,
                role = androidx.compose.ui.semantics.Role.RadioButton,
            ) { onClick() }
            .testTag(tag),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(Spacing.lg),
        ) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            if (selected) {
                Icon(
                    AppIcons.CheckOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(SizeTokens.GlyphSmall),
                )
            }
        }
    }
}

// DL-255: this file's byte-identical private usdText copy was
// removed; the usdText calls below resolve to Send.kt's single
// internal copy in this package (same body, same result).

/**
 * Swap quote card (B15): minimum-received headline, rate, net-of-gas line,
 * price-impact banner with a severe-impact acknowledgement gate, visible
 * approval terms, and the quote freshness countdown. Extracted from
 * SwapScreen so the exact composition is capture-testable.
 *
 * G17 reorder (audit §1.4 W5): the receive headline leads and
 * the price-impact treatment sits directly under it (risk
 * attached to the amount); "Minimum received" closes the
 * card, immediately above the screen's Confirm CTA.
 */
@Composable
fun SwapQuoteContent(
    minReceivedText: String,
    receiveText: String,
    rateText: String,
    toolText: String,
    netText: String?,
    impactText: String?,
    impactLevel: com.chameleonsi.wallet.swap.ImpactLevel,
    approvalText: String?,
    freshnessText: String,
    severeAck: Boolean,
    onSevereAck: (Boolean) -> Unit,
    // B17 additions (defaulted so B15 captures/tests are unaffected).
    feeShareText: String? = null,
    defenseText: String? = null,
    // B18 additions: executed route path, LI.FI's own fee lines, and
    // the user-ceiling block (defaulted likewise).
    routeText: String? = null,
    feeLines: List<String> = emptyList(),
    ceilingText: String? = null,
    // G17 addition: the slippage tolerance the quote was
    // fetched under (defaulted likewise).
    slippageText: String? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SwapQuoteReceiveLine(receiveText)
        SwapQuoteBanners(
            impactText = impactText,
            impactLevel = impactLevel,
            ceilingText = ceilingText,
            feeShareText = feeShareText,
            severeAck = severeAck,
            onSevereAck = onSevereAck,
        )
        SwapQuoteDetails(
            minReceivedText = minReceivedText,
            rateText = rateText,
            toolText = toolText,
            routeText = routeText,
            feeLines = feeLines,
            netText = netText,
            approvalText = approvalText,
            slippageText = slippageText,
            defenseText = defenseText,
            freshnessText = freshnessText,
        )
    }
}

/** DU-6: the quote card's receive headline (its first line). */
@Composable
fun SwapQuoteReceiveLine(receiveText: String) {
    // VA-04: money is Inter tabular, never mono (mono is
    // addresses/hashes only) — the figure after the
    // "Receive ≈ " prefix carries tnum in the same
    // Inter face as the sentence around it.
    val prefix = stringResource(R.string.swap_you_receive_prefix)
    Text(
        if (receiveText.startsWith(prefix)) {
            buildAnnotatedString {
                append(prefix)
                withStyle(SpanStyle(fontFeatureSettings = "tnum")) {
                    append(receiveText.removePrefix(prefix))
                }
            }
        } else {
            AnnotatedString(receiveText)
        },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/**
 * DU-6 (§5.4): the quote card's gate banners — the price-
 * impact banner with its severe-impact acknowledgement, the
 * user-ceiling block and the fee-share warning. These are
 * B15/B17/B18 gate presentations: they stay on the swap
 * surface exactly as in the card (never folded into the
 * details expander), in the card's order. Emits as a
 * fragment into the caller's column.
 */
@Composable
fun SwapQuoteBanners(
    impactText: String?,
    impactLevel: com.chameleonsi.wallet.swap.ImpactLevel,
    ceilingText: String?,
    feeShareText: String?,
    severeAck: Boolean,
    onSevereAck: (Boolean) -> Unit,
    // AUD-003 addition (defaulted so SwapQuoteContent's hosts
    // compose exactly as before): the UNKNOWN-impact block.
    // Like FORBIDDEN it is a DANGER banner with no checkbox —
    // there is no override for an unmeasurable quote.
    impactUnknownText: String? = null,
    estimateOnly: Boolean = false,
    estimateAck: Boolean = false,
    onEstimateAck: (Boolean) -> Unit = {},
) {
        if (estimateOnly) {
            HouseBanner(
                text = stringResource(R.string.swap_estimate_banner),
                tone = com.chameleonsi.wallet.send.ScreenLevel.CAUTION
                    .toHouseBannerTone(),
            )
            HouseAckRow(
                text = stringResource(R.string.swap_estimate_ack),
                checked = estimateAck,
                onCheckedChange = onEstimateAck,
                testTag = "swap-estimate-ack",
            )
        }
        if (impactUnknownText != null) {
            HouseBanner(
                text = impactUnknownText,
                tone = com.chameleonsi.wallet.send.ScreenLevel.DANGER.toHouseBannerTone(),
            )
        }
        if (impactText != null && impactLevel != com.chameleonsi.wallet.swap.ImpactLevel.NONE) {
            HouseBanner(
                text = impactText,
                tone = (if (impactLevel == com.chameleonsi.wallet.swap.ImpactLevel.SEVERE ||
                    impactLevel == com.chameleonsi.wallet.swap.ImpactLevel.FORBIDDEN
                ) {
                    com.chameleonsi.wallet.send.ScreenLevel.DANGER
                } else {
                    com.chameleonsi.wallet.send.ScreenLevel.CAUTION
                }).toHouseBannerTone(),
            )
            // FORBIDDEN gets no checkbox: there is no override (B17).
            if (impactLevel == com.chameleonsi.wallet.swap.ImpactLevel.SEVERE) {
                HouseAckRow(
                    text = stringResource(R.string.swap_severe_impact_ack),
                    checked = severeAck,
                    onCheckedChange = onSevereAck,
                    testTag = "swap-severe-ack",
                )
            }
        }
        if (ceilingText != null) {
            HouseBanner(text = ceilingText, tone = com.chameleonsi.wallet.send.ScreenLevel.DANGER.toHouseBannerTone())
        }
        if (feeShareText != null) {
            HouseBanner(text = feeShareText, tone = com.chameleonsi.wallet.send.ScreenLevel.CAUTION.toHouseBannerTone())
        }
}

/**
 * DU-6 (§5.4): the quote card's detail rows — rate, route,
 * fees, net, approval, slippage, defense line, freshness
 * and the closing minimum-received block, in the card's
 * order and wording, verbatim. On the swap screen these
 * live inside the Details expander under the summary
 * line; [SwapQuoteContent] still composes them in place
 * for its other hosts. Emits as a fragment into the
 * caller's column.
 */
@Composable
fun SwapQuoteDetails(
    minReceivedText: String,
    rateText: String,
    toolText: String,
    routeText: String?,
    feeLines: List<String>,
    netText: String?,
    approvalText: String?,
    slippageText: String?,
    defenseText: String?,
    freshnessText: String,
    // BF4: defaulted so SwapQuoteContent's hosts compose
    // exactly as before; the swap screen renders the two
    // pieces on its surface and excludes them here.
    includeMinReceived: Boolean = true,
    includeFreshness: Boolean = true,
) {
        androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
        Text(rateText, style = MaterialTheme.typography.bodyMedium)
        Text(toolText, style = MaterialTheme.typography.bodyMedium)
        if (routeText != null) {
            Text(routeText, style = MaterialTheme.typography.bodyMedium)
        }
        if (feeLines.isNotEmpty()) {
            androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
            HouseSectionLabel(stringResource(R.string.swap_fees))
            for (line in feeLines) {
                Text(line, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (netText != null) {
            Text(
                netText,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
        if (approvalText != null) {
            androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
            HouseSectionLabel(stringResource(R.string.swap_approval))
            Text(approvalText, style = MaterialTheme.typography.bodyMedium)
        }
        if (slippageText != null) {
            Text(
                slippageText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
        if (defenseText != null) {
            Text(defenseText, style = MaterialTheme.typography.bodyMedium) // Wave14: defense disclosure
        }
        if (includeFreshness) {
            SwapQuoteFreshnessPill(freshnessText, Modifier.padding(top = Spacing.xs))
        }
        // G17 (W5): minimum received closes the card — the
        // last figure before the Confirm CTA.
        if (includeMinReceived) {
            SwapQuoteMinReceived(minReceivedText)
        }
}

/**
 * BF4: the quote's freshness status line as its own piece —
 * on the swap screen it is the quote block's ONE status line
 * (the DU-6 details composition renders it in place, via
 * [SwapQuoteDetails]' defaulted inclusion).
 */
/**
 * RETEST10H SA-33: the per-second countdown's only reader.
 * Reading [textState] here recomposes this leaf each second
 * instead of the whole Swap screen.
 */

/**
 * route084: horizontal route, house style. The idea is the
 * familiar left-to-right journey — asset, routing, asset —
 * drawn with our own money-panel, mint rail and token discs.
 * No copied badge, pill, icon treatment or warning colour:
 * the centre is a mint node on a rail with the routing name
 * beneath it, and the quote timer sits top-centre.
 * Timer leaf reads [timerTextState] per second.
 */
@Suppress("LongParameterList") // route084 route endpoints
@Composable
fun SwapRouteVisual(
    fromSymbol: String,
    fromChainId: Long,
    fromContract: String?,
    fromIconUrl: String?,
    fromChainName: String,
    toSymbol: String,
    toChainId: Long,
    toContract: String?,
    toIconUrl: String?,
    toChainName: String,
    routingName: String,
    timerTextState: androidx.compose.runtime.State<String>,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = com.chameleonsi.wallet.ui.theme.moneyPanelColor(),
        modifier = modifier.fillMaxWidth().testTag("swap-route-visual"),
    ) {
        Box(modifier = Modifier.testTag("swap-route-horizontal")) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(
                    start = Spacing.md,
                    end = Spacing.md,
                    top = Spacing.lg,
                    bottom = Spacing.md,
                ),
            ) {
                SwapRouteEndpoint(
                    symbol = fromSymbol, chainId = fromChainId,
                    contract = fromContract, iconUrl = fromIconUrl,
                    chainName = fromChainName,
                    modifier = Modifier.testTag("swap-route-from"),
                )
                SwapRouteCentre(
                    routingName = routingName,
                    modifier = Modifier.weight(1f)
                        .testTag("swap-route-centre"),
                )
                SwapRouteEndpoint(
                    symbol = toSymbol, chainId = toChainId,
                    contract = toContract, iconUrl = toIconUrl,
                    chainName = toChainName,
                    modifier = Modifier.testTag("swap-route-to"),
                )
            }
            Text(
                timerTextState.value,
                style = MaterialTheme.typography.labelLarge.asFigures(),
                color = com.chameleonsi.wallet.ui.theme.moneyInlineColor(),
                maxLines = 1,
                modifier = Modifier.align(Alignment.TopCenter)
                    .padding(top = Spacing.xs)
                    .testTag("swap-quote-timer"),
            )
        }
    }
}

@Composable
private fun SwapRouteEndpoint(
    symbol: String,
    chainId: Long,
    contract: String?,
    iconUrl: String?,
    chainName: String,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.width(SizeTokens.TouchTarget * 7 / 4),
    ) {
        TokenIconWithBadge(
            symbol, chainId, contract,
            iconSize = SizeTokens.TokenDisc,
            dexImageUrl = iconUrl,
        )
        Spacer(Modifier.height(Spacing.xs))
        Text(
            symbol,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style
                .TextOverflow.Ellipsis,
        )
        Text(
            chainName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style
                .TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SwapRouteCentre(
    routingName: String,
    modifier: Modifier = Modifier,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.padding(horizontal = Spacing.sm),
    ) {
        // House rail: two mint strokes meeting at a solid node,
        // aligned with the token discs either side.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
                .height(SizeTokens.TokenDisc),
        ) {
            Box(
                modifier = Modifier.weight(1f)
                    .height(Spacing.xs / 2)
                    .background(
                        com.chameleonsi.wallet.ui.theme
                            .moneyInlineColor(),
                    ),
            )
            Box(
                modifier = Modifier.size(Spacing.md)
                    .clip(CircleShape)
                    .background(
                        com.chameleonsi.wallet.ui.theme
                            .moneyPrimaryColor(),
                    ),
            )
            Box(
                modifier = Modifier.weight(1f)
                    .height(Spacing.xs / 2)
                    .background(
                        com.chameleonsi.wallet.ui.theme
                            .moneyInlineColor(),
                    ),
            )
        }
        Text(
            stringResource(R.string.swap_smart_routing),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
        Text(
            routingName,
            style = MaterialTheme.typography.titleMedium,
            color = com.chameleonsi.wallet.ui.theme.moneyInlineColor(),
            maxLines = 1,
            overflow = androidx.compose.ui.text.style
                .TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("swap-routing-name"),
        )
    }
}

@Composable
fun SwapFreshnessPillLive(
    textState: androidx.compose.runtime.State<String>,
    modifier: Modifier = Modifier,
) {
    SwapQuoteFreshnessPill(textState.value, modifier)
}

@Composable
fun SwapQuoteFreshnessPill(freshnessText: String, modifier: Modifier = Modifier) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier,
    ) {
        Text(
            freshnessText,
            // Wave14: quote freshness is a trust fact.
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = Spacing.md, vertical = Spacing.xs),
        )
    }
}

/**
 * UI2-6 (AUD-101): the YOU RECEIVE panel's headline figure as
 * its own piece — the exact Text the panel renders, with its
 * text resolved by SwapReceiveFigurePolicy: FRESH/BUFFER show
 * the held quote's formatted figure; EXPIRED shows the
 * no-figure mark instead of the stale amount. Style, colour
 * and testTag are the panel's own, unchanged.
 */
@Composable
fun SwapReceiveFigure(
    formattedFigure: String?,
    freshness: com.chameleonsi.wallet.swap.QuoteFreshness.State,
) {
    val figure = com.chameleonsi.wallet.swap.SwapReceiveFigurePolicy
        .panelFigure(formattedFigure, freshness)
    val readoutDescription = stringResource(R.string.swap_you_receive_figure, figure)
    val readout = Modifier.fillMaxWidth().testTag("swap-receive-figure").semantics {
        contentDescription = readoutDescription
        liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
    }
    if (figure == com.chameleonsi.wallet.swap.SwapReceiveFigurePolicy.NO_FIGURE) {
        Text(
            figure,
            // Batch-2+3 review: NO_FIGURE dash keeps the
            // display face (expired is not zero).
            style = MaterialTheme.typography.headlineMedium
                .copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal),
            // Wave17: expired dash full ink.
            color = MaterialTheme.colorScheme.onSurface,
            modifier = readout,
            // REMAINS053: align with From figure (End).
            textAlign = TextAlign.End,
        )
    } else {
        MoneyFigure(figure = figure, muted = false, modifier = readout, textAlign = TextAlign.End)
    }
}

/**
 * BF4: the minimum-received closing block as its own piece —
 * on the swap screen it sits on the surface above the
 * details expander (G17's closing figure, restored to the
 * surface); [SwapQuoteDetails] renders it in place for its
 * other hosts.
 */
@Composable
fun SwapQuoteMinReceived(
    minReceivedText: String,
    estimateOnly: Boolean = false,
) {
    androidx.compose.material3.HorizontalDivider(modifier = Modifier.padding(vertical = Spacing.xs))
    HouseSectionLabel(
        stringResource(
            if (estimateOnly) {
                R.string.swap_expected_received
            } else {
                R.string.swap_minimum_received
            },
        ),
    )
    // MK-1: the minimum figure is money data — mono role.
    val minReceivedDescription = stringResource(
        if (estimateOnly) {
            R.string.swap_expected_received_amount
        } else {
            R.string.swap_minimum_received_amount
        },
        minReceivedText,
    )
    Text(
        minReceivedText,
        style = MaterialTheme.typography.headlineMedium,
        maxLines = 2,
        // D5 a11y: the closing figure announces on requote.
        modifier = Modifier.semantics {
            contentDescription = minReceivedDescription
            liveRegion =
                androidx.compose.ui.semantics.LiveRegionMode.Polite
        },
    )
}

/** REDO C2 Buy sheet content (capture-testable): honest, no provider. */
@Composable
internal fun SwapBuySheetContent(
    symbol: String, watching: Boolean, showSwapHeld: Boolean,
    onReceive: () -> Unit, onSwapHeld: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(Spacing.lg),
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Text(stringResource(R.string.swap_buy_title, symbol),
            style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.swap_buy_unavailable),
            style = MaterialTheme.typography.bodyMedium)
        if (watching) Text(stringResource(R.string.swap_buy_watch),
            style = MaterialTheme.typography.bodyMedium)
        HousePrimaryButton(label = stringResource(R.string.swap_buy_receive, symbol),
            testTag = "swap-buy-receive") { onReceive() }
        if (showSwapHeld) {
            HouseSecondaryButton(label = stringResource(R.string.swap_buy_swap_held),
                modifier = Modifier.fillMaxWidth(), testTag = "swap-buy-swap-held") { onSwapHeld() }
        }
    }
}
