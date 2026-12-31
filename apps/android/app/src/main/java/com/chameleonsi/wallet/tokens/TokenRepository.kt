package com.chameleonsi.wallet.tokens

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.chains.RpcClient
import com.chameleonsi.wallet.data.AppDatabase
import com.chameleonsi.wallet.data.CustomTokenEntity
import com.chameleonsi.wallet.data.TokenRef
import com.chameleonsi.wallet.qr.AddressValidation
import com.chameleonsi.wallet.send.ScreenResult
import com.chameleonsi.wallet.send.TokenScreen

/**
 * Bundled registry + user-added custom tokens.
 *
 * Add Token flow: [previewCustomToken] reads metadata from the contract
 * itself and runs the GoPlus screen; nothing is saved until the user has
 * seen both and confirmed, at which point the UI calls [saveCustomToken].
 */
class TokenRepository(
    private val db: AppDatabase,
    private val rpcFor: (Chain) -> RpcClient = { RpcClient(it) },
) {
    data class CustomTokenPreview(
        val info: TokenInfo,
        /** Null when the Defense System screening check is toggled off
         *  and the screen was deliberately not run (B17). */
        val screen: ScreenResult?,
    )

    suspend fun previewCustomToken(chain: Chain, contract: String, screen: Boolean = true): CustomTokenPreview {
        require(AddressValidation.isValidEvmAddress(contract)) {
            "Contract address is invalid or has a corrupted checksum."
        }
        val info = TokenMetadata.fetch(rpcFor(chain), chain, contract)
        val result = if (screen) TokenScreen.screen(chain.chainId, contract) else null
        return CustomTokenPreview(info, result)
    }

    /** Remains batch C: the persistence-boundary identity
     *  gate, shared by both save paths. Preview sanitises,
     *  but a caller bypassing preview (or a future caller)
     *  must not persist a control/bidi/whitespace symbol or
     *  an unbounded name that then renders in rows and on
     *  signing reviews. Mirrors TokenMetadata.fetch. */
    private fun requireCleanIdentity(symbol: String, name: String) {
        require(
            symbol.isNotEmpty() && symbol.length <= 20 &&
                symbol == symbol.trim() &&
                symbol.none {
                    it.isWhitespace() || it.isISOControl() ||
                        it.code in 0x202A..0x202E ||
                        it.code in 0x2066..0x2069 ||
                        it.code == 0x200B || it.code == 0xFEFF
                },
        ) { "Implausible token symbol." }
        require(
            name.isNotBlank() &&
                name.none {
                    it.isISOControl() || it.code in 0x202A..0x202E ||
                        it.code in 0x2066..0x2069 ||
                        it.code == 0x200B || it.code == 0xFEFF
                },
        ) { "Implausible token name." }
    }

    private fun isCleanIdentity(symbol: String, name: String): Boolean =
        name.length <= 64 &&
            runCatching { requireCleanIdentity(symbol, name) }.isSuccess

    /** Display-name cap at persistence (surrogate-safe): a
     *  long honest name truncates, it does not fail the add. */
    private fun cappedName(name: String): String =
        if (name.length <= 64) {
            name
        } else {
            name.take(64).trimEnd { it.isHighSurrogate() }
        }

    suspend fun saveCustomToken(info: TokenInfo) {
        // DEEPTEST: EVM only — this path lowercases the
        // contract, which would corrupt a case-sensitive
        // base58 mint. SPL customs go through saveSplCustomToken.
        require(info.chainId > 0) { "Not an EVM chain: ${info.chainId}" }
        // RETEST10H: the save boundary re-checks what the
        // fetch boundary proved (decimals range, real
        // contract) — a caller bypassing preview must not
        // persist a token that mis-scales every amount.
        require(info.decimals in 0..36) { "Implausible token decimals." }
        require(AddressValidation.isValidEvmAddress(info.contract)) {
            "Contract address is invalid or has a corrupted checksum."
        }
        requireCleanIdentity(info.symbol, info.name)
        db.customTokenDao().upsert(
            CustomTokenEntity(
                chainId = info.chainId,
                contract = info.contract.lowercase(),
                symbol = info.symbol,
                name = cappedName(info.name),
                decimals = info.decimals,
                addedAtMillis = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun removeCustomToken(chainId: Long, contract: String) {
        // Remains batch C: the Solana sentinel must never ride
        // this EVM path — lowercasing a case-sensitive base58
        // mint would miss the stored row and delete balance/
        // price rows under a corrupted key. SPL removal is
        // removeSplCustomToken, exact-case.
        require(chainId > 0) { "Not an EVM chain: $chainId" }
        db.customTokenDao().remove(chainId, contract.lowercase())
        // AUD-023: the balance rows go with the token — leaving
        // them behind kept the removed token's balance in every
        // unfiltered sum over the balances table.
        db.balanceDao().deleteForTokenAllAccounts(chainId, contract.lowercase())
        // DL-117: the cached price row goes too.
        db.priceDao().deleteFor(chainId, contract.lowercase())
    }

    suspend fun customTokens(): List<TokenInfo> = db.customTokenDao().all()
        // DEEPTEST: Solana customs share the table under the
        // sentinel chainId; they must never enter the EVM
        // tracked/balance/price paths that read this list.
        .filter { it.chainId > 0 }
        // RETEST10H: a corrupt/legacy row with out-of-range
        // decimals never reaches amount math. Remains batch
        // C: same for a row whose contract is not a valid
        // EVM address or whose identity carries spoof
        // characters — reads re-check what saves now prove,
        // so rows persisted before the gate cannot render.
        .filter { it.decimals in 0..36 }
        .filter { AddressValidation.isValidEvmAddress(it.contract) }
        .filter { isCleanIdentity(it.symbol, it.name) }
        .map { TokenInfo(it.chainId, it.contract, it.symbol, it.name, it.decimals) }

    // ---------- DEEPTEST: SPL add-by-mint persistence ----------

    /** Persist (or re-add/refresh) a user-added Solana mint.
     *  The mint is stored EXACTLY — base58 is case-sensitive,
     *  unlike the lowercased EVM contract column convention. */
    suspend fun saveSplCustomToken(token: com.chameleonsi.wallet.nonevm.CustomSplToken) {
        require(com.chameleonsi.wallet.nonevm.SplTokens.isValidMint(token.mint)) {
            "Not a valid Solana mint address."
        }
        require(token.decimals in 0..18) { "Implausible token decimals." }
        // Only the two token programs may persist — a foreign
        // program id would later derive the receive ATA and
        // build transfers under a program that does not own
        // the mint.
        require(
            token.tokenProgram ==
                com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_B58 ||
                token.tokenProgram ==
                com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_2022_B58,
        ) { "Unknown Solana token program." }
        requireCleanIdentity(token.symbol, token.name)
        db.customTokenDao().upsert(
            CustomTokenEntity(
                chainId = SOLANA_CHAIN_ID,
                contract = token.mint,
                symbol = token.symbol,
                name = cappedName(token.name),
                decimals = token.decimals,
                addedAtMillis = System.currentTimeMillis(),
                tokenProgram = token.tokenProgram,
            ),
        )
    }

    suspend fun splCustomTokens(): List<com.chameleonsi.wallet.nonevm.CustomSplToken> =
        db.customTokenDao().all()
            .filter { it.chainId == SOLANA_CHAIN_ID }
            .filter { it.decimals in 0..18 }
            .filter {
                com.chameleonsi.wallet.nonevm.SplTokens.isValidMint(it.contract)
            }
            .filter { isCleanIdentity(it.symbol, it.name) }
            .map {
                com.chameleonsi.wallet.nonevm.CustomSplToken(
                    mint = it.contract,
                    symbol = it.symbol,
                    name = it.name,
                    decimals = it.decimals,
                    named = it.name !=
                        com.chameleonsi.wallet.nonevm.SplTokens.unnamedLabel(it.contract),
                    // Pre-v10 rows carry NULL (classic is what
                    // they were shown under); a stored foreign
                    // program is corrupt and also reads classic
                    // rather than deriving under it.
                    tokenProgram = it.tokenProgram?.takeIf { program ->
                        program ==
                            com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_B58 ||
                            program ==
                            com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_2022_B58
                    } ?: com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_B58,
                )
            }

    suspend fun isSplCustomToken(mint: String): Boolean =
        splCustomTokens().any { it.mint == mint }

    /** Remove a user-added mint (exact case). A discovered
     *  holding of the same mint is untouched — it simply
     *  stops being flagged custom and, at zero balance,
     *  stops being listed. Re-adding is saveSplCustomToken. */
    suspend fun removeSplCustomToken(mint: String) {
        db.customTokenDao().remove(SOLANA_CHAIN_ID, mint)
    }

    /** DL-020: is this contract one of the user's own added
     *  tokens on this chain? The token page's remove action
     *  keys on exactly this — bundled tokens never count. */
    suspend fun isCustomToken(chainId: Long, contract: String): Boolean =
        customTokens().any {
            it.chainId == chainId && it.contract.equals(contract, ignoreCase = true)
        }

    /** Bundled + custom, deduplicated — the set balances are tracked for. */
    suspend fun trackedTokens(): List<TokenInfo> {
        val custom = customTokens()
        val customKeys = custom.map { it.chainId to it.contract.lowercase() }.toSet()
        return TokenRegistry.BUNDLED.filter { (it.chainId to it.contract.lowercase()) !in customKeys } + custom
    }

    suspend fun trackedRefs(): List<TokenRef> = trackedTokens().map { it.toRef() }

    /**
     * Combined lookup: the user's custom tokens FIRST, then
     * the bundled registry — the trackedTokens precedence
     * (DL-107): a token the user added for a contract is their
     * override of the bundled entry for it, so the two lookups
     * can no longer disagree about which entry a contract
     * resolves to. DL-106: the old doc claimed this backs the
     * QR scan-to-pay resolution — it does not; the scan flow
     * resolves through TokenRegistry directly, so a custom
     * token is not resolvable on that path, and this
     * repository lookup currently has no production caller
     * (it is exercised by AddTokenRepositoryLiveTest).
     */
    suspend fun find(chainId: Long, contract: String): TokenInfo? =
        customTokens().firstOrNull {
            it.chainId == chainId && it.contract.equals(contract, ignoreCase = true)
        } ?: TokenRegistry.find(chainId, contract)

    companion object {
        /** Solana sentinel, matching AssetKeys.SOL_CHAIN_ID /
         *  the Widgets non-EVM row sentinel (-2). Never a real
         *  EVM chainId, so customs can share the table safely. */
        const val SOLANA_CHAIN_ID: Long = -2L
    }
}
