package com.chameleonsi.wallet.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.send.ScreenLevel
import com.chameleonsi.wallet.tokens.TokenRepository
import com.chameleonsi.wallet.ui.HouseField
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * RETEST10H: the exact wallet-authored SPL preview refusal
 * lines that may render verbatim (previewSplCustomToken).
 * Anything else takes the CleanErrors line.
 */
internal val SOLANA_PREVIEW_AUTHORED: Set<String> = setOf(
    "That isn't a valid Solana mint address.",
    "No token mint found at that address on Solana.",
    "That address isn't a Solana token mint. Check the mint address and try again.",
)

/** BH-713: local input diagnosis, before any network read.
 *  "0x123" fetched and shrugged ("That couldn't be
 *  checked") because the authored validation message was
 *  flattened by CleanErrors. Format is knowable locally:
 *  diagnose it locally, precisely, like Contacts does. */
enum class AddTokenInputError { INVALID_CONTRACT, INVALID_MINT }

internal fun addTokenInputError(
    isSolana: Boolean,
    contract: String,
): AddTokenInputError? {
    val value = contract.trim()
    if (value.isEmpty()) return null
    return if (isSolana) {
        if (com.chameleonsi.wallet.nonevm.SplTokens.isValidMint(value)) {
            null
        } else {
            AddTokenInputError.INVALID_MINT
        }
    } else {
        if (com.chameleonsi.wallet.qr.AddressValidation
                .isValidEvmAddress(value)
        ) {
            null
        } else {
            AddTokenInputError.INVALID_CONTRACT
        }
    }
}

/**
 * Remains batch C: generation guard for AddToken's async
 * legs. Fetch and save launch coroutines that outlive the
 * input they started from: editing the contract/chain (or
 * pasting) while a fetch was in flight cleared the preview,
 * then the stale fetch completed and repopulated it — the
 * old token's preview (and Add button) under the new input,
 * labelled with the newly selected chain. A stale save
 * likewise navigated away after the user had moved on, and
 * a stale finally{} cleared the busy/saving flag of the
 * newer leg. Every input change invalidates; every leg
 * captures its generation at launch and applies its result
 * (preview, error, busy/saving, navigation) only while that
 * generation is still current.
 */
internal class AddTokenGeneration {
    private var current: Int = 0

    /** Start a leg; returns its generation token. */
    fun begin(): Int = ++current

    /** The input a leg was started from no longer stands. */
    fun invalidate() {
        current++
    }

    fun isCurrent(generation: Int): Boolean = generation == current
}

/**
 * Add Token (B16 screen over the B08 repository layer). The fake-token
 * warning stands above the contract field permanently — anyone can
 * deploy a token with a famous name, so the contract address is the
 * only identity that matters. Symbol/decimals are read from the
 * contract itself and shown locked (never typed by the user), and the
 * GoPlus screen result is shown before the token can be saved.
 *
 * B4 rebuild: one header, consequence banner first, chain selector
 * and contract field (with Paste) in one form grammar, preview as
 * an identity group card (disc + name/symbol + contract), screening
 * verdict and ack unchanged, Add pinned by the same enablement.
 */
@Composable
fun AddTokenScreen(
    vm: WalletViewModel,
    onBack: () -> Unit,
    onDone: () -> Unit,
    // G27: a search hand-off can prefill the contract (and the
    // chain, when the paste/search context knew it). Prefilled
    // is all it is — the preview + screening flow below runs
    // exactly as for a hand-typed address; nothing is added
    // until the user saves it here.
    initialChainId: Long? = null,
    initialContract: String = "",
) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val app = vm.services()
    val clipboard = LocalClipboardManager.current
    // DEEPTEST: Solana rides the same selector as the last
    // entry (index == Chain.ALL.size) — add-by-mint for SPL /
    // pump.fun coins beside the EVM contract flow.
    var chainIndex by remember {
        mutableStateOf(
            when {
                initialChainId == TokenRepository.SOLANA_CHAIN_ID -> Chain.ALL.size
                initialChainId != null -> Chain.ALL
                    .indexOfFirst { it.chainId == initialChainId }
                    .takeIf { it >= 0 } ?: 0
                // BH-004: in-memory draft after a lock;
                // an explicit prefill always wins.
                else -> vm.preservedAddTokenChainIndex ?: 0
            },
        )
    }
    val isSolana = chainIndex >= Chain.ALL.size
    var contract by remember {
        mutableStateOf(initialContract.ifEmpty { vm.preservedAddTokenContract })
    }
    LaunchedEffect(contract, chainIndex) {
        vm.preservedAddTokenContract = contract
        vm.preservedAddTokenChainIndex = chainIndex
    }
    var preview by remember { mutableStateOf<TokenRepository.CustomTokenPreview?>(null) }
    var splPreview by remember {
        mutableStateOf<com.chameleonsi.wallet.nonevm.SplTokenPreview?>(null)
    }
    var addedSpl by remember {
        mutableStateOf<List<com.chameleonsi.wallet.nonevm.CustomSplToken>>(emptyList())
    }
    val fiat by vm.fiatDisplay.collectAsState()
    // BH-702: added Solana tokens (and their Remove) load
    // and show regardless of the selected chain — removal
    // was unreachable when the chain menu's last item
    // (Solana) sat below the fold and would not scroll.
    LaunchedEffect(Unit) {
        addedSpl = runCatching { vm.splCustomTokens() }.getOrDefault(emptyList())
    }
    // BATCH11 (P6 re-drive): EVM preview mirrors the SPL
    // already-added state — re-adding a saved contract said
    // "Add PEPE" again with no hint it was already in the
    // wallet. Same strings, same disabled grammar as SPL.
    // 0.10.65 B4: null = unknown (check in flight). The
    // preview suppresses Verified and disables Add while
    // unknown — no Verified/Add flash before the verdict.
    // Added = custom-saved OR held (unified definition).
    var alreadyAddedEvm by remember { mutableStateOf<Boolean?>(null) }
    val heldAssets by vm.assets.collectAsState()
    val heldNonEvm by vm.nonEvm.collectAsState()
    LaunchedEffect(preview, heldAssets) {
        // Remains batch C: runCatching swallowed the
        // CancellationException LaunchedEffect delivers when
        // the preview changes, so a slow check for token A
        // could land after token B's and label B already
        // added (or not). Cancellation rethrows; the identity
        // re-check covers a non-cancellable read.
        val target = preview
        alreadyAddedEvm = null
        if (target != null) {
            val held = heldAssets.any { row ->
                row.chain.chainId == target.info.chainId &&
                    row.contract?.equals(target.info.contract, true) == true &&
                    row.rawBalance.signum() > 0
            }
            val added = held || try {
                vm.isCustomToken(target.info.chainId, target.info.contract)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            if (preview == target) alreadyAddedEvm = added
        }
    }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // JOB5-WAVE2H (F-04): the save leg's own state — a failed
    // save is contained and stated, never an uncaught scope
    // exception with a silently dead tap.
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var ackScreenFailure by remember { mutableStateOf(false) }
    // Remains batch C: see AddTokenGeneration. Fetch and save
    // have separate generations (a fetch must not stale a
    // save that is legitimately completing for the preview
    // still on screen, and vice versa); any input change
    // invalidates both.
    val fetchGeneration = remember { AddTokenGeneration() }
    val saveGeneration = remember { AddTokenGeneration() }
    fun inputChanged() {
        fetchGeneration.invalidate()
        saveGeneration.invalidate()
        preview = null
        splPreview = null
        error = null
        saveError = null
        ackScreenFailure = false
        alreadyAddedEvm = null
        busy = false
        saving = false
    }
    // B17: the Defense screening toggle governs whether the screen runs.
    val screeningOn = app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_SCREENING, true)
    val chain = Chain.ALL[chainIndex.coerceAtMost(Chain.ALL.lastIndex)]

    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.lg)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        HouseTopBar(
            title = stringResource(R.string.common_add_token),
            onBack = onBack,
            backContentDescription = stringResource(R.string.common_portfolio),
        )
        HousePickerField(
            showChevron = false,
            strongMenuOption = true,
            label = stringResource(R.string.addtoken_chain),
            value = if (isSolana) "Solana" else chain.name,
            options = Chain.ALL.map { it.name } + "Solana",
            selectedIndex = chainIndex.coerceIn(
                0, Chain.ALL.size,
            ),
            onSelect = {
                chainIndex = it
                inputChanged()
            },
        )
        // DS-3 (X6): the contract read's failure renders in the
        // field's supporting slot (reserved). B4: Paste rides
        // the field — the contract usually arrives by clipboard.
        HouseField(
            value = contract,
            onValueChange = {
                contract = it.trim()
                // BH-713: a stale diagnosis never outlives
                // the input it diagnosed (inputChanged).
                inputChanged()
            },
            label = if (isSolana) stringResource(R.string.addtoken_mint_address) else stringResource(R.string.common_contract_address),
            error = error,
            reserveSupportingSlot = true,
            singleLine = true,
            trailingIcon = {
                HouseTextButton(
                    label = stringResource(R.string.addtoken_paste),
                    testTag = "addtoken-paste",
                    onClick = {
                        clipboard.getText()?.text?.trim()?.let {
                            contract = it
                            inputChanged()
                        }
                    },
                )
            },
            modifier = Modifier.fillMaxWidth().testTag("addtoken-contract"),
        )
        val invalidContractText =
            stringResource(R.string.addtoken_invalid_contract)
        val invalidMintText =
            stringResource(R.string.addtoken_invalid_mint)
        HousePrimaryButton(
            label = stringResource(R.string.addtoken_fetch_token_details),
            blockerLabel = if (isSolana) stringResource(R.string.addtoken_enter_mint) else stringResource(R.string.addtoken_enter_contract),
            enabled = contract.isNotBlank() && !busy && !saving,
            working = busy,
            testTag = "addtoken-fetch",
            onClick = {
                // BH-713: format first, locally — no network
                // shrug for a malformed contract/mint.
                val inputError = addTokenInputError(isSolana, contract)
                if (inputError != null) {
                    preview = null
                    splPreview = null
                    error = when (inputError) {
                        AddTokenInputError.INVALID_CONTRACT ->
                            invalidContractText
                        AddTokenInputError.INVALID_MINT ->
                            invalidMintText
                    }
                } else {
                // Remains batch C: snapshot the input this leg
                // is for and capture its generation — the
                // result applies only while both still stand.
                val generation = fetchGeneration.begin()
                val fetchSolana = isSolana
                val fetchChain = chain
                val fetchContract = contract
                busy = true
                error = null
                saveError = null
                ackScreenFailure = false
                scope.launch {
                    try {
                        if (fetchSolana) {
                            val result = vm.previewSplCustomToken(fetchContract)
                            if (fetchGeneration.isCurrent(generation)) {
                                splPreview = result
                                preview = null
                            }
                        } else {
                            val result = vm.previewCustomToken(
                                fetchChain, fetchContract, screen = screeningOn,
                            )
                            if (fetchGeneration.isCurrent(generation)) {
                                preview = result
                                splPreview = null
                            }
                        }
                    } catch (e: CancellationException) {
                        // JOB5-WAVE2H (F-05): cancellation is
                        // the lifecycle signal, not a read error.
                        throw e
                    } catch (e: Exception) {
                        if (fetchGeneration.isCurrent(generation)) {
                            preview = null
                            splPreview = null
                            // DEEPTEST: mint-validation reasons are
                            // wallet-authored and specific — show
                            // them; transport failures stay clean.
                            // RETEST10H: allowlist the exact authored
                            // lines — exception TYPE alone also
                            // admitted parser IAEs carrying raw
                            // node/JSON text.
                            error = if (fetchSolana && e.message in SOLANA_PREVIEW_AUTHORED) {
                                e.message
                            } else {
                                com.chameleonsi.wallet.ui.CleanErrors.line(e, com.chameleonsi.wallet.ui.CleanErrors.Context.FORM, context.getString(R.string.clean_subject_token)).resolve(context)
                            }
                        }
                    } finally {
                        // A stale leg must not clear the busy
                        // flag of the leg that replaced it.
                        if (fetchGeneration.isCurrent(generation)) {
                            busy = false
                        }
                    }
                }
                }
            },
        )

        HouseBanner(
            // VA-40: shorter, same fact — names can be faked,
            // only the address proves the token.
            text = if (isSolana) {
                stringResource(R.string.addtoken_names_faked_mint)
            } else {
                stringResource(R.string.addtoken_names_faked_contract)
            },
            tone = HouseBannerTone.CAUTION,
        )

        // Remains batch C: render only a preview that still
        // matches the input on screen (defense in depth behind
        // the generation guard), and name its chain from the
        // preview's own identity, never the selector's.
        preview?.takeIf { p ->
            !isSolana && p.info.chainId == chain.chainId &&
                p.info.contract.equals(contract, ignoreCase = true)
        }?.let { p ->
            val saveErrorText = stringResource(R.string.addtoken_couldnt_add, p.info.symbol)
            AddTokenPreviewContent(
                preview = p,
                chainName = Chain.ALL
                    .firstOrNull { it.chainId == p.info.chainId }?.name
                    ?: chain.name,
                ackScreenFailure = ackScreenFailure,
                onAckScreenFailure = { ackScreenFailure = it },
                saving = saving,
                saveError = saveError,
                alreadyAdded = alreadyAddedEvm,
                onSave = {
                    if (!busy && !saving) {
                        val generation = saveGeneration.begin()
                        saving = true
                        saveError = null
                        scope.launch {
                            try {
                                vm.saveCustomToken(p.info)
                                // Stale save (input changed
                                // mid-save): the token is saved,
                                // but navigating away from the
                                // user's new input is not ours
                                // to do; re-fetch shows Added.
                                if (saveGeneration.isCurrent(generation)) {
                                    onDone()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                // JOB5-WAVE2H (F-04): contained —
                                // no navigation, no silent tap; the
                                // failure is stated above the button.
                                if (saveGeneration.isCurrent(generation)) {
                                    saveError = saveErrorText
                                }
                            } finally {
                                if (saveGeneration.isCurrent(generation)) {
                                    saving = false
                                }
                            }
                        }
                    }
                },
            )
        }

        // DEEPTEST: SPL preview — identity from the mint
        // account/metadata, price attempted, unpriced stated.
        splPreview?.takeIf { p ->
            isSolana && p.token.mint == contract.trim()
        }?.let { p ->
            val saveErrorText = stringResource(R.string.addtoken_couldnt_add, p.token.symbol)
            // 0.10.65 B4: held known/custom SPL counts as
            // added, same unified definition as EVM.
            val alreadyAdded = addedSpl.any { it.mint == p.token.mint } ||
                heldNonEvm.any {
                    it.kind == "SPL" && it.mint == p.token.mint &&
                        it.balanceKnown && it.balanceRaw.signum() > 0
                }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HouseGroupCard {
                    // Wave38: token disc aligns with the first name line at large font.
            Row(verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
                        TokenIconWithBadge(
                            symbol = p.token.symbol,
                            // -3 = SPL disc (NonEvm.kt); -2 is
                            // the SOL brand mark itself.
                            chainId = -3L,
                            contract = p.token.mint,
                        )
                        Column(modifier = Modifier.weight(1f).padding(start = Spacing.md)) {
                            Row(verticalAlignment = Alignment.Top) {
                                Text(p.token.name, /* preview name identity uncapped */ color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge, maxLines = Int.MAX_VALUE, modifier = Modifier.weight(1f, fill = false))
                                if (!alreadyAdded && p.token.mint in com.chameleonsi.wallet.nonevm.SplTokens.KNOWN_MINTS) {
                                    Spacer(Modifier.width(Spacing.xs)); VerifiedTag()
                                }
                            }
                            // Wave14: symbol/network identity full ink.
                            Text(
                                stringResource(R.string.addtoken_symbol_solana, p.token.symbol),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                // Wave38: symbol/network identity uncapped.
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.md))
                    HouseInfoRow(stringResource(R.string.addtoken_name), p.token.name, /* Wave26: fitted whole */ reflow = true)
                    HouseInfoRow(stringResource(R.string.addtoken_symbol), p.token.symbol, /* Wave26: fitted whole */ reflow = true)
                    HouseInfoRow(
                        stringResource(R.string.addtoken_mint),
                        "${p.token.mint.take(10)}…${p.token.mint.takeLast(8)}",
                        valueMono = true,
                    
            /* Wave26: fitted whole */ reflow = true,
)
                    HouseInfoRow(stringResource(R.string.addtoken_decimals), p.token.decimals.toString(), /* Wave26: fitted whole */ reflow = true)
                    HouseInfoRow(
                        stringResource(R.string.addtoken_price),
                        p.usdPrice?.let { formatUsdPrice(it, fiat.currency, fiat.rate) }
                            ?: stringResource(R.string.addtoken_no_price_yet),
                    
            /* Wave26: fitted whole */ reflow = true,
)
                }
                if (!p.token.named) {
                    HouseBanner(
                        text = stringResource(R.string.addtoken_no_name_onchain),
                        tone = HouseBannerTone.CAUTION,
                    )
                }
                // SA-06: let-binding instead of force-unwrap.
                saveError?.let { saveErrorLine ->
                    HouseBanner(
                        text = saveErrorLine,
                        tone = HouseBannerTone.DANGER,
                        testTag = "addtoken-spl-save-error",
                    )
                }
                HousePrimaryButton(
                    label = if (alreadyAdded) {
                        stringResource(R.string.addtoken_added)
                    } else {
                        stringResource(R.string.addtoken_add_symbol, p.token.symbol)
                    },
                    blockerLabel = stringResource(R.string.addtoken_already_added),
                    enabled = !saving && !busy && !alreadyAdded,
                    working = saving,
                    testTag = "addtoken-spl-add",
                    onClick = {
                        if (!busy && !saving) {
                            val generation = saveGeneration.begin()
                            saving = true
                            saveError = null
                            scope.launch {
                                try {
                                    vm.saveSplCustomToken(p.token)
                                    if (saveGeneration.isCurrent(generation)) {
                                        onDone()
                                    } else {
                                        // Stale save: refresh the
                                        // added list so the saved
                                        // mint is visible/removable
                                        // instead of silently added.
                                        addedSpl = try {
                                            vm.splCustomTokens()
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            addedSpl
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    if (saveGeneration.isCurrent(generation)) {
                                        saveError = saveErrorText
                                    }
                                } finally {
                                    if (saveGeneration.isCurrent(generation)) {
                                        saving = false
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }

        // DEEPTEST: remove/re-add — added Solana tokens list
        // with a Remove per row (re-adding is the form above).
        if (addedSpl.isNotEmpty()) {
            HouseSectionLabel(stringResource(R.string.addtoken_added_solana_tokens))
            HouseGroupCard {
                addedSpl.forEachIndexed { index, token ->
                    // Wave6: row floor + hairlines like every
                    // other group list; Remove never squeezes
                    // the name column to nothing.
                    Row(
                        // Wave38: Remove aligns with the first name line.
                        verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                            .heightIn(min = SizeTokens.TouchTarget)
                            .padding(vertical = Spacing.xs),
                    ) {
                        // 0.10.65: added SPL rows carry their
                        // token icon (mint-keyed candidates).
                        TokenIconWithBadge(
                            symbol = token.symbol,
                            chainId = -3L,
                            contract = token.mint,
                        )
                        Spacer(Modifier.width(Spacing.md))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(token.name, color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.titleMedium, /* Wave38: added name identity uncapped */ maxLines = Int.MAX_VALUE)
                            Text(
                                "${token.symbol} · ${com.chameleonsi.wallet.ui.AddressFormat.preview(token.mint)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                // Wave38: added symbol/mint identity uncapped.
                                maxLines = Int.MAX_VALUE,
                            )
                        }
                        HouseTextButton(
                            label = stringResource(R.string.common_remove),
                            destructive = true,
                            testTag = "addtoken-spl-remove-${token.mint}",
                            onClick = {
                                vm.removeSplCustomToken(token.mint) {
                                    addedSpl = addedSpl.filterNot { it.mint == token.mint }
                                    if (splPreview?.token?.mint == token.mint) {
                                        splPreview = null
                                    }
                                }
                            },
                        )
                    }
                    if (index != addedSpl.lastIndex) {
                        androidx.compose.material3.HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

/** B4: the preview + screening verdict + Add, one grammar.
 *  Extracted so the capture harness can render a fabricated
 *  preview; the screen above is its only production caller. */
@Composable
fun AddTokenPreviewContent(
    preview: TokenRepository.CustomTokenPreview,
    chainName: String,
    ackScreenFailure: Boolean,
    onAckScreenFailure: (Boolean) -> Unit,
    saving: Boolean,
    saveError: String?,
    onSave: () -> Unit,
    // 0.10.65 B4: null = unknown; Verified suppressed and
    // Add disabled until the added-check resolves.
    alreadyAdded: Boolean? = false,
) {
    val p = preview
    val scr = p.screen
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        HouseGroupCard {
            // Wave38: token disc aligns with the first name line at large font.
            Row(verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
                TokenIconWithBadge(
                    symbol = p.info.symbol,
                    chainId = p.info.chainId,
                    contract = p.info.contract,
                )
                Column(modifier = Modifier.weight(1f).padding(start = Spacing.md)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text(p.info.name, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleLarge, maxLines = Int.MAX_VALUE, modifier = Modifier.weight(1f, fill = false))
                        if (alreadyAdded == false && com.chameleonsi.wallet.tokens.TokenRegistry.find(p.info.chainId, p.info.contract) != null) {
                            Spacer(Modifier.width(Spacing.xs)); VerifiedTag()
                        }
                    }
                    Text(
                        stringResource(R.string.addtoken_symbol_chain, p.info.symbol, chainName),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        // Wave38: symbol/chain identity uncapped.
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
            Spacer(Modifier.height(Spacing.md))
            HouseSectionLabel(
                stringResource(R.string.addtoken_from_the_contract_itself_cannot_be_edited),
            )
            HouseInfoRow(stringResource(R.string.addtoken_name), p.info.name, /* Wave26: fitted whole */ reflow = true)
            HouseInfoRow(stringResource(R.string.addtoken_symbol), p.info.symbol, /* Wave26: fitted whole */ reflow = true)
            HouseInfoRow(
                stringResource(R.string.addtoken_contract),
                "${p.info.contract.take(10)}…${p.info.contract.takeLast(8)}",
                valueMono = true,
            
            /* Wave26: fitted whole */ reflow = true,
)
        }
        when {
            scr != null && scr.failure == null && scr.level == ScreenLevel.SAFE -> {
                // MAKEOVER IV B4: a clean screen says so as a
                // verdict pill, not silence.
                HouseStatusPill(
                    text = stringResource(R.string.addtoken_safety_check_passed),
                    tone = ChipTone.OK,
                    // Wave21: safety verdict wraps whole.
                    wrapLabel = true,
                    modifier = Modifier.testTag("addtoken-screen-safe"),
                )
            }
            scr == null -> {
                HouseBanner(
                    text = stringResource(R.string.addtoken_token_safety_screening_is_off_defense_system_this_token_was),
                    tone = HouseBannerTone.CAUTION,
                )
            }
            scr.failure == com.chameleonsi.wallet.send.FailureKind.PERMANENT -> {
                // B17 taxonomy: a check that did not finish is a failed check.
                HouseBanner(
                    text = stringResource(R.string.addtoken_unscreened),
                    tone = HouseBannerTone.DANGER,
                )
                HouseAckRow(
                    text = stringResource(R.string.addtoken_i_understand_this_token_could_not_be_safety_checked_and_want),
                    checked = ackScreenFailure,
                    onCheckedChange = onAckScreenFailure,
                    testTag = "addtoken-screen-ack",
                )
            }
            scr.failure == com.chameleonsi.wallet.send.FailureKind.TRANSIENT -> {
                HouseBanner(
                    text = stringResource(R.string.addtoken_token_safety_check_unavailable_connection_problem_this_token),
                    tone = HouseBannerTone.CAUTION,
                )
            }
            scr.level != ScreenLevel.SAFE -> {
                HouseBanner(
                    text = stringResource(
                        R.string.addtoken_safety_screen_flags,
                        if (scr.flags.isEmpty()) scr.level.name
                        else scr.flags.joinToString(", "),
                    ),
                    tone = scr.level.toHouseBannerTone(),
                )
            }
        }
        if (saveError != null) {
            // JOB5-WAVE2H (F-04): the save failed and the
            // token was NOT added — stated plainly, with the
            // preview (and this button) still in place.
            HouseBanner(
                text = saveError,
                tone = HouseBannerTone.DANGER,
                testTag = "addtoken-save-error",
            )
        }
        HousePrimaryButton(
            label = if (alreadyAdded == true) {
                stringResource(R.string.addtoken_added)
            } else {
                stringResource(R.string.addtoken_add_symbol, p.info.symbol)
            },
            blockerLabel = if (alreadyAdded == true) {
                stringResource(R.string.addtoken_already_added)
            } else {
                stringResource(R.string.addtoken_confirm_risk)
            },
            enabled = !saving && alreadyAdded == false &&
                (scr?.failure != com.chameleonsi.wallet.send.FailureKind.PERMANENT || ackScreenFailure),
            working = saving,
            testTag = "addtoken-add",
            onClick = onSave,
        )
    }
}
