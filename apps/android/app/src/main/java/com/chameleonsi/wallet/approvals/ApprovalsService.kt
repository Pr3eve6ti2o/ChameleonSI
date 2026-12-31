package com.chameleonsi.wallet.approvals

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.chains.Hex
import com.chameleonsi.wallet.chains.RpcClient
import com.chameleonsi.wallet.tokens.TokenInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.math.BigInteger

/** What kind of approval an entry is (BUGFIX B1). */
enum class ApprovalKind {
    /** ERC-20 allowance(spender) — revoke is approve(spender, 0). */
    TOKEN_ALLOWANCE,

    /** ERC-721/1155 setApprovalForAll — the spender can move
     *  EVERY collectible in the collection; revoke is
     *  setApprovalForAll(spender, false). */
    ALL_COLLECTIBLES,
}

/** One live approval held by a spender over the account's assets. */
data class ApprovalEntry(
    val chainId: Long,
    val tokenContract: String,
    val tokenName: String,
    val tokenSymbol: String,
    val tokenDecimals: Int,
    val spender: String,
    val spenderLabel: String?,
    val allowance: BigInteger,
    val unlimited: Boolean,
    val kind: ApprovalKind = ApprovalKind.TOKEN_ALLOWANCE,
    /** False when chain-wide discovery found this token and
     *  the wallet does not track it (CORE-275). */
    val tracked: Boolean = true,
    /** False when the token's own name/symbol/decimals could
     *  not be read — the amount is then raw units, never
     *  dressed up with guessed decimals. */
    val metadataKnown: Boolean = true,
)

/**
 * G12: one token's approvals scan outcome, for the token page's
 * approvals footer. Failed is a distinct outcome, not an empty
 * result: the footer must be able to say "unavailable" instead
 * of implying "no approvals" when nothing could be read.
 */
sealed interface TokenApprovalScan {
    data object Failed : TokenApprovalScan

    /**
     * [observedSpenders] counts every spender the Approval logs
     * named (the footer's "spenders checked"); [active] holds
     * only the entries whose live allowance() read came back
     * positive, unlimited first.
     */
    data class Ok(
        val observedSpenders: Int,
        val active: List<ApprovalEntry>,
    ) : TokenApprovalScan
}

/**
 * AUD-009: the approvals-manager scan outcome. [entries] are
 * the verified live approvals; [failedTokens] names (by symbol)
 * every tracked token whose scan could not be completed — its
 * log query failed, or spenders were observed but no allowance
 * read succeeded. A non-empty [failedTokens] means the scan is
 * PARTIAL: surfaces must say so rather than presenting the
 * entries (or their absence) as the whole picture.
 */
data class ApprovalsScan(
    val entries: List<ApprovalEntry>,
    val failedTokens: List<String>,
    /**
     * JOB5-WAVE1A (F-02): true when the chain's height exceeds
     * the discovery window, so Approval events older than
     * [ApprovalsService.SCAN_WINDOW_BLOCKS] were never queried
     * and a still-live allowance granted before the window is
     * invisible to this scan. The bound itself is kept; what
     * changes is that the scan can no longer certify what the
     * bound cannot see.
     */
    val windowTruncated: Boolean = false,
    /**
     * BUGFIX B1 (CORE-275/WB-18): true when the chain-wide
     * discovery (untracked tokens + ApprovalForAll) could not
     * be completed — a log chunk failed, a log was malformed,
     * or the candidate cap was hit. Entries found are still
     * verified live; completeness is not claimed.
     */
    val discoveryFailed: Boolean = false,
) {
    /**
     * Complete only when every token was read AND the window
     * reached the chain's start. Before F-02 this reflected
     * read failures only, so a window-truncated scan reported
     * itself complete and the manager's empty state asserted
     * an absolute all-clear the scan had not earned.
     */
    val complete: Boolean get() = failedTokens.isEmpty() && !windowTruncated && !discoveryFailed

    /**
     * remains066: every leg that was attempted was read
     * (window bound excluded). The window bound is
     * permanent on every established chain, so folding it
     * into the Home check made "Check incomplete" the
     * eternal state and retried every 60s forever, even
     * on a perfect network. Home's wording is already
     * scoped ("None in checked pairs"); the manager
     * keeps the window notice via [windowTruncated].
     * [complete] remains the absolute claim.
     */
    val readComplete: Boolean get() = failedTokens.isEmpty() && !discoveryFailed
}

/** Spenders worth naming in the UI — everything else shows its address. */
object KnownSpenders {
    private val LABELS = mapOf(
        "0x1231deb6f5749ef6ce6943a275a1d3e7486f4eae" to "LI.FI Diamond",
        "0x3fc91a3afd70395cd496c647d5a6cc9d4b2b7fad" to "Uniswap Universal Router",
        "0x2626664c2603336e57b271c5c0b26f421741e481" to "Uniswap SwapRouter02",
        "0x68b3465833fb72a70ecdf485e0e4c7bd8665fc45" to "Uniswap V3 SwapRouter",
        "0x1111111254eeb25477b68fb85ed929f73a960582" to "1inch Router v5",
        "0x111111125421ca6dc452d289314280a0f8842a65" to "1inch Router v6",
        "0xdef171fe48cf0115b1d80b88dc8eab59176fee57" to "ParaSwap Augustus",
    )

    fun label(address: String): String? = LABELS[address.lowercase()]
}

/**
 * Approvals manager (B23, completed BUGFIX B1). Discovery is
 * deliberately bounded to the recent window, and inside it is
 * now chain-wide: Approval logs with no contract filter find
 * allowances on tokens this wallet does not track (CORE-275),
 * and ApprovalForAll logs find ERC-721/1155 operators who can
 * move every collectible in a collection (WB-18). Tracked
 * tokens keep their per-token scan (their metadata is known).
 * Every candidate is verified live — allowance() for tokens,
 * isApprovedForAll() for collections — before it is shown.
 * The window bound and any incomplete leg are stated on
 * screen in plain words; nothing here certifies approvals
 * granted before the window.
 */
class ApprovalsService(
    private val rpcFor: (Chain) -> RpcClient = { RpcClient(it) },
    // remains067: external indexer legs are injectable
    // so unit tests never ride live network (a parallel
    // indexer leg answering empty made discovery tests
    // network-dependent).
    private val indexerBaseFor: (Chain) -> String =
        { it.blockscoutBase },
    private val routescanOverride:
        (suspend (Chain, String) -> DiscoveryParseResult?)? = null,
    // remains070: delta watermark persistence; null =
    // full scan every time (unit tests stay offline).
    private val watermarkStore: ApprovalsWatermarkStore? = null,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    companion object {
        /** keccak256("Approval(address,address,uint256)").
         *  BUGFIX B1: the shipped constant was 62 hex chars
         *  (…e5b4ac8c…) — a truncated topic no log can ever
         *  match, so discovery silently found nothing. The
         *  true topic is pinned by test. */
        const val APPROVAL_TOPIC =
            "0x8c5be1e5ebec7d5bd14f71427d1e84f3dd0314c0f7b2291e5b200ac8c7c3b925"

        /** keccak256("ApprovalForAll(address,address,bool)") */
        const val APPROVAL_FOR_ALL_TOPIC =
            "0x17307eab39ab6107e8899845ad3d59bd9653f200f220920489ca2b5937696c31"
        const val ALLOWANCE_SELECTOR = "dd62ed3e"
        const val APPROVE_SELECTOR = "095ea7b3"
        const val IS_APPROVED_FOR_ALL_SELECTOR = "e985e9c5"
        const val SET_APPROVAL_FOR_ALL_SELECTOR = "a22cb465"
        const val SCAN_WINDOW_BLOCKS = 2_000_000L

        /** Log queries are chunked: many public endpoints cap
         *  eth_getLogs ranges/results well below 2M blocks. */
        const val LOG_CHUNK_BLOCKS = 250_000L

        /** BH-211: Blockscout getLogs page cap. A full page
         *  may be truncated, so the window splits and each
         *  half is re-read instead of failing the token. */
        const val INDEXER_PAGE_LIMIT = 1_000

        /** BH-211: smallest log window the adaptive split
         *  will try. Below this a full page / refused range
         *  is an honest failure, not an endless split. */
        const val MIN_LOG_CHUNK_BLOCKS = 1_000L

        /** BH-211: hard cap on adaptive RPC log attempts per
         *  query, so a refusing endpoint cannot turn one
         *  scan into hundreds of calls. */
        const val MAX_RPC_LOG_ATTEMPTS = 96

        /** BH-211: inclusive [from, to] windows of at most
         *  [size] blocks covering the whole range exactly
         *  once, in order. */
        fun chunkRanges(fromBlock: Long, latest: Long, size: Long): List<Pair<Long, Long>> {
            if (size <= 0) return listOf(fromBlock to latest)
            val out = mutableListOf<Pair<Long, Long>>()
            var start = fromBlock
            while (start <= latest) {
                val end = minOf(latest, start + size - 1)
                out += start to end
                start = end + 1
            }
            if (out.isEmpty()) out += fromBlock to latest
            return out
        }

        /** BH-211: split one window in half, or null when it
         *  is already at/below the minimum chunk. */
        fun splitRange(fromBlock: Long, toBlock: Long): Pair<Pair<Long, Long>, Pair<Long, Long>>? {
            if (toBlock - fromBlock + 1 <= MIN_LOG_CHUNK_BLOCKS) return null
            val mid = fromBlock + (toBlock - fromBlock) / 2
            return (fromBlock to mid) to (mid + 1 to toBlock)
        }

        /** BH-211: a full indexer page over a splittable
         *  window must be re-read as halves; a short page
         *  is complete, a full page at minimum size is a
         *  truncation failure. */
        fun indexerPageNeedsSplit(pageSize: Int, fromBlock: Long, toBlock: Long): Boolean =
            pageSize >= INDEXER_PAGE_LIMIT && splitRange(fromBlock, toBlock) != null

        /**
         * BH-211: the logs array out of a Blockscout/Etherscan
         * getLogs envelope, or null when the envelope is
         * malformed. "No logs found" is an honest empty
         * result — some instances state it as a string
         * result / status-0 message instead of an empty
         * array, and treating that as malformed failed
         * every token with no approvals.
         */
        fun parseIndexerResult(root: JsonObject): JsonArray? {
            val result = root["result"]
            val array = result?.let { runCatching { it.jsonArray }.getOrNull() }
            if (array != null) return array
            val text = listOfNotNull(
                result?.let { runCatching { it.jsonPrimitive.content }.getOrNull() },
                root["message"]?.let {
                    runCatching { it.jsonPrimitive.content }.getOrNull()
                },
            ).joinToString(" ").lowercase()
            return if ("no logs" in text || "no records" in text) {
                JsonArray(emptyList())
            } else {
                null
            }
        }

        /** Verification cap for chain-wide candidates; hitting
         *  it marks discovery incomplete rather than silently
         *  dropping the tail. */
        const val MAX_DISCOVERY_CANDIDATES = 200
        val UINT256_MAX: BigInteger = BigInteger.ONE.shiftLeft(256) - BigInteger.ONE

        /**
         * JOB5-WAVE1A (F-03): the near-unlimited floor. Any
         * allowance at or above 2^160 − 1 is UNLIMITED-class:
         * 2^160 − 1 is the Permit2-family maximum (its amounts
         * are uint160, so nothing in that family can express
         * more), and no real token supply approaches 2^160 raw
         * units, so an allowance of that size is uncapped in
         * effect for every holder whatever the exact sentinel
         * a spender requested. The exact 2^256 − 1 test is
         * kept (it is inside this bound); [isUnlimited] adds
         * the supply-relative tier where a supply is known.
         */
        val UNLIMITED_THRESHOLD: BigInteger = BigInteger.ONE.shiftLeft(160) - BigInteger.ONE

        /** JOB5-WAVE1A (F-02): the window truncates the scan
         *  exactly when the chain is taller than it — at
         *  `latest == SCAN_WINDOW_BLOCKS` the scan still starts
         *  at block 0 and sees the chain's whole history. */
        fun isWindowTruncated(latest: Long): Boolean = latest > SCAN_WINDOW_BLOCKS

        /**
         * JOB5-WAVE1A (F-03): is [allowance] effectively
         * uncapped? Exact-max and the 2^160 − 1 floor need no
         * supply; where the token's [totalSupply] is known, an
         * allowance that reaches it is also uncapped in effect
         * — the spender can move every token that exists, so
         * no holder's balance can ever exhaust it.
         */
        fun isUnlimited(allowance: BigInteger, totalSupply: BigInteger? = null): Boolean =
            allowance >= UNLIMITED_THRESHOLD ||
                (totalSupply != null && totalSupply.signum() > 0 && allowance >= totalSupply)

        /**
         * JOB5-WAVE1A (F-06): the guarded AUD-041 path
         * ([Hex.addressWord]) instead of this module's old
         * unvalidated re-implementation, which lowercased and
         * stripped "0x" but never checked length or hex-ness —
         * a short/long/non-hex spender or owner silently
         * produced malformed allowance/revoke calldata. Valid
         * addresses encode byte-identically to before; invalid
         * ones now fail here, at construction.
         */
        private fun paddedAddress(address: String): String = Hex.addressWord(address)

        private fun paddedTopicAddress(address: String): String =
            "0x" + paddedAddress(address)

        fun allowanceCalldata(owner: String, spender: String): String =
            "0x" + ALLOWANCE_SELECTOR + paddedAddress(owner) + paddedAddress(spender)

        /** approve(spender, 0) — the revoke transaction's calldata. */
        fun revokeCalldata(spender: String): String =
            "0x" + APPROVE_SELECTOR + paddedAddress(spender) +
                "0".padStart(64, '0')

        fun isApprovedForAllCalldata(owner: String, operator: String): String =
            "0x" + IS_APPROVED_FOR_ALL_SELECTOR + paddedAddress(owner) +
                paddedAddress(operator)

        /** setApprovalForAll(operator, false) — the collectibles revoke. */
        fun revokeAllCalldata(operator: String): String =
            "0x" + SET_APPROVAL_FOR_ALL_SELECTOR + paddedAddress(operator) +
                "0".padStart(64, '0')

        /** The revoke calldata for an entry, by kind. */
        fun revokeCalldata(entry: ApprovalEntry): String = when (entry.kind) {
            ApprovalKind.TOKEN_ALLOWANCE -> revokeCalldata(entry.spender)
            ApprovalKind.ALL_COLLECTIBLES -> revokeAllCalldata(entry.spender)
        }

        /**
         * JOB5-WAVE1A (F-04): the outcome of parsing one token's
         * Approval logs — the spenders that parsed, plus how
         * many elements were malformed and skipped. A non-zero
         * [skippedMalformed] means the spender set may be
         * incomplete, so callers mark the token's scan failed
         * (AUD-009 semantics: the scan could not be completed)
         * instead of certifying a partial set — and instead of
         * the pre-fix behaviour, where one malformed element
         * threw out of the parser and crashed the whole scan.
         */
        data class SpenderParseResult(
            val spenders: Set<String>,
            val skippedMalformed: Int,
        )

        /** Distinct spender addresses (topic 2) from Approval logs, checksummed. */
        fun parseSpenders(logs: JsonArray): Set<String> =
            parseSpendersWithReport(logs).spenders

        /**
         * JOB5-WAVE1A (F-04): per-element guarded parsing (the
         * AUD-048 discipline AlertPriceFetcher already had).
         * An element that is not a JSON object, whose topics
         * are not an array, or whose spender topic is not valid
         * hex is skipped and counted in
         * [SpenderParseResult.skippedMalformed]; well-formed
         * elements around it still parse. Elements that simply
         * carry too few topics or a short topic are not
         * Approval-spender shapes at all and keep the old plain
         * skip (uncounted).
         */
        fun parseSpendersWithReport(logs: JsonArray): SpenderParseResult {
            val spenders = linkedSetOf<String>()
            var skippedMalformed = 0
            for (el in logs) {
                val parsed = runCatching {
                    val topics = el.jsonObject["topics"]?.jsonArray ?: return@runCatching null
                    if (topics.size < 3) return@runCatching null
                    val raw = topics[2].jsonPrimitive.content
                    if (raw.length < 66) return@runCatching null
                    com.chameleonsi.wallet.engine.XpubDerivation.toChecksumAddress(
                        Hex.hexToBytes("0x" + raw.substring(raw.length - 40))
                    )
                }
                parsed.fold(
                    onSuccess = { spender -> if (spender != null) spenders += spender },
                    onFailure = { skippedMalformed++ },
                )
            }
            return SpenderParseResult(spenders, skippedMalformed)
        }

        fun buildEntry(
            token: TokenInfo,
            spender: String,
            allowance: BigInteger,
            totalSupply: BigInteger? = null,
        ): ApprovalEntry = ApprovalEntry(
            chainId = token.chainId,
            tokenContract = token.contract,
            tokenName = token.name,
            tokenSymbol = token.symbol,
            tokenDecimals = token.decimals,
            spender = spender,
            spenderLabel = KnownSpenders.label(spender),
            allowance = allowance,
            // JOB5-WAVE1A (F-03): UNLIMITED-class is the
            // isUnlimited tiers, not the exact sentinel alone.
            unlimited = isUnlimited(allowance, totalSupply),
        )

        /**
         * G12: shape a [TokenApprovalScan] from the observed
         * spenders and their allowance reads (null = the read
         * failed). Pure, so the outcome rules are JVM-pinned:
         * a failed read never counts as an active approval; if
         * spenders were observed but EVERY read failed, nothing
         * was verified and the outcome is Failed, not an empty
         * Ok. With no spenders observed there is nothing to
         * verify and the outcome is an honest Ok(0, []).
         */
        fun shapeTokenScan(
            token: TokenInfo,
            spenders: Set<String>,
            allowances: Map<String, BigInteger?>,
        ): TokenApprovalScan {
            if (spenders.isNotEmpty() && spenders.all { allowances[it] == null }) {
                return TokenApprovalScan.Failed
            }
            val active = spenders.mapNotNull { spender ->
                val allowance = allowances[spender] ?: return@mapNotNull null
                if (allowance > BigInteger.ZERO) buildEntry(token, spender, allowance) else null
            }.sortedWith(
                compareByDescending<ApprovalEntry> { it.unlimited }.thenBy { it.spender },
            )
            return TokenApprovalScan.Ok(observedSpenders = spenders.size, active = active)
        }

        /** One chain-wide discovery candidate: a contract +
         *  spender/operator pair named by a log. */
        data class DiscoveryCandidate(val contract: String, val spender: String)

        data class DiscoveryParseResult(
            val candidates: Set<DiscoveryCandidate>,
            val skippedMalformed: Int,
        )

        /**
         * BUGFIX B1: parse chain-wide logs (no contract
         * filter) into candidates. The contract is the log's
         * own address; the spender/operator is topic 2.
         * For Approval logs only the 3-topic shape is an
         * ERC-20 allowance — the 4-topic shape is an ERC-721
         * per-token approval (tokenId indexed), which is not
         * an allowance and must not be verified as one.
         * Malformed elements are counted, as in
         * [parseSpendersWithReport].
         */
        fun parseDiscoveryLogs(logs: JsonArray, approvalForAll: Boolean): DiscoveryParseResult {
            val candidates = linkedSetOf<DiscoveryCandidate>()
            var skippedMalformed = 0
            for (el in logs) {
                val parsed = runCatching {
                    val obj = el.jsonObject
                    val topics = obj["topics"]?.jsonArray ?: return@runCatching null
                    if (topics.size != 3) return@runCatching null
                    val contractRaw = obj["address"]?.jsonPrimitive?.content
                        ?: return@runCatching null
                    val spenderRaw = topics[2].jsonPrimitive.content
                    if (spenderRaw.length < 66) return@runCatching null
                    val contract = com.chameleonsi.wallet.engine.XpubDerivation
                        .toChecksumAddress(Hex.hexToBytes(contractRaw))
                    val spender = com.chameleonsi.wallet.engine.XpubDerivation
                        .toChecksumAddress(
                            Hex.hexToBytes("0x" + spenderRaw.substring(spenderRaw.length - 40)),
                        )
                    DiscoveryCandidate(contract, spender)
                }
                parsed.fold(
                    onSuccess = { if (it != null) candidates += it },
                    onFailure = { skippedMalformed++ },
                )
            }
            return DiscoveryParseResult(candidates, skippedMalformed)
        }

        /**
         * DEEPENING L3: Blockscout getLogs pads topics to 4
         * with trailing nulls; strip them so the 3-topic
         * ERC-20 shape parses (a real 4th topic — ERC-721
         * tokenId — is kept and still skipped downstream).
         */
        fun normalizeIndexerLogs(logs: JsonArray): JsonArray =
            buildJsonArray {
                for (el in logs) {
                    val obj = runCatching { el.jsonObject }.getOrNull()
                    if (obj == null) {
                        add(el)
                        continue
                    }
                    val topics = obj["topics"]?.let {
                        runCatching { it.jsonArray }.getOrNull()
                    }
                    if (topics == null) {
                        add(el)
                        continue
                    }
                    val trimmed = topics.dropLastWhile {
                        it is kotlinx.serialization.json.JsonNull
                    }
                    add(
                        buildJsonObject {
                            for ((k, v) in obj) {
                                if (k == "topics") {
                                    putJsonArray("topics") {
                                        trimmed.forEach { add(it) }
                                    }
                                } else {
                                    put(k, v)
                                }
                            }
                        },
                    )
                }
            }

        /** Blockscout getLogs URL for one approval query. */
        fun indexerLogsUrl(
            base: String,
            contract: String?,
            topic: String,
            owner: String,
            fromBlock: Long,
            latest: Long,
        ): String {
            val sb = StringBuilder(base.trimEnd('/'))
            sb.append("/api?module=logs&action=getLogs")
            sb.append("&fromBlock=").append(fromBlock)
            sb.append("&toBlock=").append(latest)
            if (contract != null) sb.append("&address=").append(contract)
            sb.append("&topic0=").append(topic)
            sb.append("&topic0_1_opr=and&topic1=")
                .append(paddedTopicAddress(owner))
            return sb.toString()
        }

        /**
         * remains067: chains whose Routescan keyless
         * erc20-approvals endpoint answers (probed live
         * from the VM 27 Dec 2026: 1/43114/5000 HTTP 200,
         * 8453 NO_BLOCKCHAINS_FOR_PARAMS). Same set
         * History already trusts for Routescan. This is
         * the network leg that was failing: eth.blockscout
         * getLogs answers 403 Cloudflare from the VM
         * egress (both UAs) and publicnode refuses
         * chain-wide eth_getLogs (archive/address
         * restriction), so the superset query could never
         * land on Ethereum. Routescan candidates are
         * still verified live via allowance() downstream;
         * the provider only names candidates.
         */
        val ROUTESCAN_APPROVAL_CHAINS: Set<Long> =
            setOf(1L, 43114L, 5000L)

        fun routescanApprovalsUrl(
            chainId: Long,
            owner: String,
            nextToken: String? = null,
        ): String {
            val sb = StringBuilder(
                "https://api.routescan.io/v2/network/mainnet/evm/" +
                    "$chainId/address/$owner/erc20-approvals" +
                    "?status=all&limit=100",
            )
            if (!nextToken.isNullOrBlank()) {
                sb.append("&next=").append(
                    java.net.URLEncoder.encode(
                        nextToken, Charsets.UTF_8.name(),
                    ),
                )
            }
            return sb.toString()
        }

        /**
         * Parse one Routescan erc20-approvals page into
         * candidates + the next-page token. Malformed
         * items are counted (incomplete), never dropped
         * silently. A page without an items array is
         * malformed as a whole (null).
         */
        fun parseRoutescanApprovals(
            root: JsonObject,
        ): Pair<DiscoveryParseResult, String?>? {
            val items = root["items"]?.let {
                runCatching { it.jsonArray }.getOrNull()
            } ?: return null
            val candidates = linkedSetOf<DiscoveryCandidate>()
            var skippedMalformed = 0
            for (el in items) {
                val parsed = runCatching {
                    val obj = el.jsonObject
                    val contract = obj["tokenAddress"]
                        ?.jsonPrimitive?.content
                        ?: return@runCatching null
                    val spender = obj["spender"]?.jsonObject
                        ?.get("id")?.jsonPrimitive?.content
                        ?: return@runCatching null
                    require(
                        contract.matches(Regex("0x[0-9a-fA-F]{40}")) &&
                            spender.matches(Regex("0x[0-9a-fA-F]{40}")),
                    )
                    DiscoveryCandidate(
                        com.chameleonsi.wallet.engine.XpubDerivation
                            .toChecksumAddress(Hex.hexToBytes(contract)),
                        com.chameleonsi.wallet.engine.XpubDerivation
                            .toChecksumAddress(Hex.hexToBytes(spender)),
                    )
                }
                parsed.fold(
                    onSuccess = { if (it != null) candidates += it },
                    onFailure = { skippedMalformed++ },
                )
            }
            val next = runCatching {
                root["link"]?.jsonObject
                    ?.get("nextToken")?.jsonPrimitive?.content
            }.getOrNull()?.takeIf { it.isNotBlank() }
            return DiscoveryParseResult(
                candidates, skippedMalformed,
            ) to next
        }

        /** Build an untracked-token entry from discovered metadata. */
        fun buildDiscoveredEntry(
            chainId: Long,
            contract: String,
            spender: String,
            allowance: BigInteger,
            metadata: TokenInfo?,
        ): ApprovalEntry = ApprovalEntry(
            chainId = chainId,
            tokenContract = contract,
            tokenName = metadata?.name ?: "Token not tracked in this wallet",
            tokenSymbol = metadata?.symbol ?: "Unknown token",
            tokenDecimals = metadata?.decimals ?: 0,
            spender = spender,
            spenderLabel = KnownSpenders.label(spender),
            allowance = allowance,
            unlimited = isUnlimited(allowance),
            kind = ApprovalKind.TOKEN_ALLOWANCE,
            tracked = false,
            metadataKnown = metadata != null,
        )

        /** Build an ApprovalForAll entry (verified live). */
        fun buildCollectiblesEntry(
            chainId: Long,
            contract: String,
            operator: String,
            collectionName: String?,
        ): ApprovalEntry = ApprovalEntry(
            chainId = chainId,
            tokenContract = contract,
            tokenName = collectionName ?: "Collectibles collection",
            tokenSymbol = collectionName ?: "Collectibles",
            tokenDecimals = 0,
            spender = operator,
            spenderLabel = KnownSpenders.label(operator),
            allowance = UINT256_MAX,
            unlimited = true,
            kind = ApprovalKind.ALL_COLLECTIBLES,
            tracked = false,
            metadataKnown = collectionName != null,
        )

        /**
         * AUD-009: aggregate per-token outcomes into the
         * manager scan. A null scan (the token's log query
         * failed) and a [TokenApprovalScan.Failed] both mark
         * the token failed; Ok tokens contribute their active
         * entries. Pure, so the aggregation is JVM-pinned.
         */
        fun shapeManagerScan(
            perToken: List<Pair<TokenInfo, TokenApprovalScan?>>,
            // JOB5-WAVE1A (F-02): whether the discovery window
            // truncated this scan (see ApprovalsScan).
            windowTruncated: Boolean = false,
            // BUGFIX B1: chain-wide discovered entries (untracked
            // tokens + ApprovalForAll), already live-verified,
            // and whether that discovery leg completed.
            discovered: List<ApprovalEntry> = emptyList(),
            discoveryFailed: Boolean = false,
        ): ApprovalsScan {
            val entries = mutableListOf<ApprovalEntry>()
            val failed = mutableListOf<String>()
            for ((token, scan) in perToken) {
                when (scan) {
                    is TokenApprovalScan.Ok -> entries += scan.active
                    else -> failed += token.symbol
                }
            }
            // De-dupe discovered against tracked entries (same
            // contract+spender+kind): the tracked row, with its
            // known metadata, wins.
            val seen = entries.map {
                Triple(it.tokenContract.lowercase(), it.spender.lowercase(), it.kind)
            }.toMutableSet()
            for (entry in discovered) {
                val key = Triple(
                    entry.tokenContract.lowercase(), entry.spender.lowercase(), entry.kind,
                )
                if (seen.add(key)) entries += entry
            }
            return ApprovalsScan(
                entries = entries.sortedWith(
                    compareByDescending<ApprovalEntry> { it.unlimited }
                        .thenByDescending { it.kind == ApprovalKind.ALL_COLLECTIBLES }
                        .thenBy { it.tokenSymbol },
                ),
                failedTokens = failed,
                windowTruncated = windowTruncated,
                discoveryFailed = discoveryFailed,
            )
        }
    }

    /**
     * One eth_getLogs over [fromBlock, toBlock]. [contract]
     * null = chain-wide (every contract). Throws on RPC failure.
     */
    private suspend fun logsChunk(
        rpc: RpcClient,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        toBlock: Long,
    ): JsonArray {
        val filter = buildJsonObject {
            if (contract != null) put("address", contract)
            put("fromBlock", "0x${fromBlock.toString(16)}")
            put("toBlock", "0x${toBlock.toString(16)}")
            putJsonArray("topics") {
                add(topic)
                add(paddedTopicAddress(owner))
            }
        }
        return rpc.call("eth_getLogs", buildJsonArray { add(filter) }).jsonArray
    }

    /**
     * BH-211: at most two log queries in flight service-wide.
     * The old shape ran 8 tokens x 8 chunks = up to 64
     * simultaneous eth_getLogs / indexer calls, which is how
     * a rate limit turned into every token unchecked.
     */
    private val logGate = Semaphore(2)

    private class IndexerHttpException(
        val code: Int,
        val retryAfterMs: Long? = null,
    ) : IllegalStateException("indexer logs HTTP $code")

    /**
     * The log query both scans share.
     *
     * BH-211 root cause: the RPC leg chunked at 250,000
     * blocks while the bundled public endpoints cap
     * eth_getLogs at ~10k (publicnode) to 100 (drpc free)
     * blocks, so it could never succeed on Ethereum/Base;
     * everything rode on ONE unchunked, unretried Blockscout
     * call for the whole 2M window, and any refusal, rate
     * limit or full 1000-log page failed the token.
     *
     * Now: the indexer is primary where one exists, read in
     * sequential 250k windows with a retry on 429/5xx and
     * split-in-half re-reads of full pages. If the indexer
     * leg fails outright, RPC is the fallback with adaptive
     * splitting — a refused window halves until the
     * endpoint's cap is found (bounded attempts), instead of
     * one fixed chunk size replaying the same refusal.
     * Chains with no indexer go straight to adaptive RPC.
     * Any leg that still cannot complete throws: the caller
     * marks it incomplete, never a partial window as whole.
     */
    private suspend fun approvalLogs(
        rpc: RpcClient,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
        allowRoutescanLogs: Boolean = true,
    ): JsonArray = logGate.withPermit {
        val base = indexerBaseFor(rpc.chain)
        if (base.isNotBlank()) {
            try {
                return@withPermit indexerLogsChunked(
                    base, contract, topic, owner, fromBlock, latest,
                    priority = priority,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (indexerFailure: Exception) {
                // remains067 P0: name the failing leg
                // (host only, never owner/URL).
                android.util.Log.w(
                    "Approvals",
                    "indexer leg failed chain=${rpc.chain.chainId} " +
                        "host=${runCatching { java.net.URI(base).host }.getOrNull()} " +
                        "kind=${indexerFailure.javaClass.simpleName} " +
                        "code=${(indexerFailure as? IndexerHttpException)?.code}",
                )
                if (allowRoutescanLogs) {
                    routescanLogsOrNull(
                        rpc, contract, topic, owner, fromBlock, latest,
                        priority,
                    )?.let { return@withPermit it }
                }
                // Indexer down/refusing: adaptive RPC still
                // gets its chance before the leg is failed.
                try {
                    return@withPermit rpcLogsAdaptive(
                        rpc, contract, topic, owner, fromBlock, latest,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (rpcFailure: Exception) {
                    android.util.Log.w(
                        "Approvals",
                        "rpc leg failed chain=${rpc.chain.chainId} " +
                            "kind=${rpcFailure.javaClass.simpleName}",
                    )
                    throw indexerFailure
                }
            }
        }
        if (allowRoutescanLogs) {
            routescanLogsOrNull(
                rpc, contract, topic, owner, fromBlock, latest,
                priority,
            )?.let { return@withPermit it }
        }
        rpcLogsAdaptive(rpc, contract, topic, owner, fromBlock, latest)
    }


    /**
     * remains067: Routescan etherscan-compat getLogs
     * leg. Range cap probed live 27 Dec 2026: 100,000
     * blocks ("Block range exceeds 100000 blocks" above,
     * status 1 result [] inside). This is the leg that
     * can land ApprovalForAll discovery on Ethereum —
     * erc20-approvals has no NFT sibling endpoint and
     * eth.blockscout answers 403. 2M window = 20 windows
     * parallel bounded 4, full pages split.
     */
    private suspend fun routescanLogs(
        chainId: Long,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): JsonArray = indexerLogsChunked(
        "https://api.routescan.io/v2/network/mainnet/evm/" +
            "$chainId/etherscan",
        contract, topic, owner, fromBlock, latest,
        chunkBlocks = 100_000L,
        // Live 27 Dec: 20 windows x topics at parallel 4
        // drew Routescan 429. Pace at 2; page retry
        // already backs off once on 429.
        parallel = 2,
        priority = priority,
    )

    private suspend fun routescanLogsOrNull(
        rpc: RpcClient,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): JsonArray? {
        if (routescanOverride != null || contract != null ||
            rpc.chain.chainId !in ROUTESCAN_APPROVAL_CHAINS
        ) {
            return null
        }
        return try {
            routescanLogs(
                rpc.chain.chainId, contract, topic, owner,
                fromBlock, latest, priority,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (failure: Exception) {
            android.util.Log.w(
                "Approvals",
                "routescan logs leg failed " +
                    "chain=${rpc.chain.chainId} " +
                    "kind=${failure.javaClass.simpleName} " +
                    "code=${(failure as? IndexerHttpException)?.code}",
            )
            null
        }
    }

    /** Adaptive RPC: refused windows split in half. */
    private suspend fun rpcLogsAdaptive(
        rpc: RpcClient,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
    ): JsonArray {
        val pending = ArrayDeque(chunkRanges(fromBlock, latest, LOG_CHUNK_BLOCKS))
        val parts = mutableListOf<JsonArray>()
        var attempts = 0
        while (pending.isNotEmpty()) {
            val (from, to) = pending.removeFirst()
            attempts++
            try {
                parts += logsChunk(rpc, contract, topic, owner, from, to)
            } catch (e: CancellationException) {
                throw e
            } catch (failure: Exception) {
                val halves = splitRange(from, to)
                if (halves == null || attempts >= MAX_RPC_LOG_ATTEMPTS) {
                    throw failure
                }
                // Keep window order: halves go to the front.
                pending.addFirst(halves.second)
                pending.addFirst(halves.first)
            }
        }
        return buildJsonArray {
            parts.forEach { part -> part.forEach { add(it) } }
        }
    }

    /**
     * Indexer windows in parallel (bounded 4; remains067
     * P2 — sequential chunks inside the 2-permit gate
     * made Home arithmetic impossible); full pages
     * split recursively. Order preserved.
     */
    private suspend fun indexerLogsChunked(
        base: String,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        chunkBlocks: Long = LOG_CHUNK_BLOCKS,
        parallel: Int = 4,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): JsonArray {
        val gate = Semaphore(parallel)
        suspend fun readRange(from: Long, to: Long): List<JsonArray> {
            val page = gate.withPermit {
                indexerLogsPage(base, contract, topic, owner, from, to, priority)
            }
            return when {
                indexerPageNeedsSplit(page.size, from, to) -> {
                    val halves = splitRange(from, to)!!
                    coroutineScope {
                        val a = async { readRange(halves.first.first, halves.first.second) }
                        val b = async { readRange(halves.second.first, halves.second.second) }
                        a.await() + b.await()
                    }
                }
                page.size >= INDEXER_PAGE_LIMIT ->
                    throw IllegalStateException("indexer logs truncated")
                else -> listOf(page)
            }
        }
        val parts = coroutineScope {
            chunkRanges(fromBlock, latest, chunkBlocks)
                .map { (from, to) -> async { readRange(from, to) } }
                .map { it.await() }
                .flatten()
        }
        return buildJsonArray {
            parts.forEach { part -> part.forEach { add(it) } }
        }
    }

    /** One indexer window, retried once on 429/5xx/IO. */
    private suspend fun indexerLogsPage(
        base: String,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): JsonArray {
        var last: Exception? = null
        for (attempt in 0..2) {
            try {
                val page = indexerLogsOnce(base, contract, topic, owner, fromBlock, latest, priority)
                if (base.contains("api.routescan.io")) {
                    com.chameleonsi.wallet.net.RoutescanPace
                        .noteSuccess()
                }
                return page
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                last = e
                if (base.contains("api.routescan.io") &&
                    e is IndexerHttpException && e.code == 429
                ) {
                    com.chameleonsi.wallet.net.RoutescanPace
                        .noteRateLimited(e.retryAfterMs)
                }
                val retryable = when (e) {
                    is IndexerHttpException -> e.code == 429 || e.code >= 500
                    is java.io.IOException -> true
                    else -> false
                }
                if (!retryable || attempt == 2) throw e
                delay(retryDelayMs(e, attempt))
            }
        }
        throw last ?: IllegalStateException("indexer logs failed")
    }

    // remains067: Routescan keyless rate-limits bursts
    // (429 live at parallel 2 across chains/topics).
    // Serialize its calls with a minimum interval.
    private suspend fun paceRoutescan(
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ) {
        com.chameleonsi.wallet.net.RoutescanPace.pace(priority)
    }

    /** news068: 429/5xx retry delay — Retry-After honoured
     *  (capped 60s, hostile values cannot park a scan),
     *  else exponential 1.5s/4s. Pure for tests. */
    internal fun retryDelayMs(e: Exception, attempt: Int): Long {
        val base = if (attempt == 0) 1_500L else 4_000L
        val hinted = (e as? IndexerHttpException)?.retryAfterMs
        return maxOf(base, minOf(hinted ?: 0L, 60_000L))
    }

    internal fun parseRetryAfterMs(header: String?): Long? {
        val seconds = header?.trim()?.toLongOrNull() ?: return null
        if (seconds < 0) return null
        return minOf(seconds, 60L) * 1_000L
    }

    private suspend fun indexerLogsOnce(
        base: String,
        contract: String?,
        topic: String,
        owner: String,
        fromBlock: Long,
        latest: Long,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): JsonArray {
        val isRoutescan = base.contains("api.routescan.io")
        if (isRoutescan) {
            paceRoutescan(priority)
        }
        return kotlinx.coroutines.withContext(
            kotlinx.coroutines.Dispatchers.IO,
        ) {
        val url = indexerLogsUrl(base, contract, topic, owner, fromBlock, latest)
        val request = okhttp3.Request.Builder().url(url).build()
        com.chameleonsi.wallet.net.HouseHttp.client(10, 30)
            .newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IndexerHttpException(
                        response.code,
                        parseRetryAfterMs(response.header("Retry-After")),
                    )
                }
                val text = com.chameleonsi.wallet.net.HouseHttp.cappedBodyText(
                    response.body,
                    com.chameleonsi.wallet.net.HouseHttp.LARGE_BODY_BYTES,
                )
                    ?: throw IllegalStateException("indexer logs empty")
                val root = kotlinx.serialization.json.Json
                    .parseToJsonElement(text).jsonObject
                val result = parseIndexerResult(root)
                    ?: throw IllegalStateException("indexer logs malformed")
                normalizeIndexerLogs(result)
            }
        }
    }

    private suspend fun readAllowance(
        rpc: RpcClient,
        contract: String,
        owner: String,
        spender: String,
    ): BigInteger? = runCatching {
        val result = rpc.ethCall(contract, allowanceCalldata(owner, spender))
        val bytes = Hex.hexToBytes(result)
        if (bytes.isEmpty()) BigInteger.ZERO else BigInteger(1, bytes)
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    private suspend fun readApprovedForAll(
        rpc: RpcClient,
        contract: String,
        owner: String,
        operator: String,
    ): Boolean? = runCatching {
        val result = rpc.ethCall(contract, isApprovedForAllCalldata(owner, operator))
        val bytes = Hex.hexToBytes(result)
        if (bytes.isEmpty()) false else bytes.any { it != 0.toByte() }
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    /** Best-effort collection name (ERC-721/1155 name()); null if unreadable. */
    private suspend fun readCollectionName(rpc: RpcClient, contract: String): String? =
        runCatching {
            com.chameleonsi.wallet.tokens.TokenMetadata.decodeString(
                Hex.hexToBytes(rpc.ethCall(contract, "0x06fdde03")),
            ).trim().takeIf { it.isNotBlank() }
        }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    /**
     * remains067: Routescan candidate leg. Paginates
     * status=all (historical candidates; live allowance
     * reads decide what is active) up to 10 pages of
     * 100. A further page beyond the cap, a malformed
     * page, or any transport failure returns a result
     * the caller must treat as incomplete (malformed
     * count > 0) or null — never a certified partial.
     */
    private suspend fun routescanCandidates(
        chain: Chain,
        owner: String,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): DiscoveryParseResult? {
        routescanOverride?.let { return it(chain, owner) }
        if (chain.chainId !in ROUTESCAN_APPROVAL_CHAINS) return null
        val candidates = linkedSetOf<DiscoveryCandidate>()
        var skippedMalformed = 0
        var next: String? = null
        for (page in 0 until 10) {
            // news068: candidates retry 429/5xx/IO like log
            // pages — one 429 used to discard this leg and
            // amplify into the 20-window log scan.
            var root: JsonObject? = null
            for (attempt in 0..2) {
            paceRoutescan(priority)
            val fetched = runCatching {
                kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.IO,
                ) {
                    val request = okhttp3.Request.Builder()
                        .url(routescanApprovalsUrl(chain.chainId, owner, next))
                        .build()
                    com.chameleonsi.wallet.net.HouseHttp.client(10, 30)
                        .newCall(request).execute().use { response ->
                            if (!response.isSuccessful) {
                                throw IndexerHttpException(
                                    response.code,
                                    parseRetryAfterMs(
                                        response.header("Retry-After"),
                                    ),
                                )
                            }
                            val text = com.chameleonsi.wallet.net.HouseHttp
                                .cappedBodyText(
                                    response.body,
                                    com.chameleonsi.wallet.net.HouseHttp
                                        .LARGE_BODY_BYTES,
                                )
                                ?: throw IllegalStateException(
                                    "routescan approvals empty",
                                )
                            kotlinx.serialization.json.Json
                                .parseToJsonElement(text).jsonObject
                        }
                }
            }
            val failure = fetched.exceptionOrNull()
            if (failure is CancellationException) throw failure
            root = fetched.getOrNull()
            if (root != null) {
                com.chameleonsi.wallet.net.RoutescanPace
                    .noteSuccess()
                break
            }
            if (failure is IndexerHttpException &&
                failure.code == 429
            ) {
                com.chameleonsi.wallet.net.RoutescanPace
                    .noteRateLimited(failure.retryAfterMs)
                // remains070 anti-amplification: a 429
                // candidate leg must not fall into the
                // 20-window Routescan log superset.
                throw failure
            }
            val retryable = when (failure) {
                is IndexerHttpException ->
                    failure.code == 429 || failure.code >= 500
                is java.io.IOException -> true
                else -> false
            }
            if (!retryable || attempt == 2) return null
            delay(retryDelayMs(failure as Exception, attempt))
            }
            val pageRoot = root ?: return null
            val (parsed, nextToken) = parseRoutescanApprovals(pageRoot)
                ?: return null
            candidates += parsed.candidates
            skippedMalformed += parsed.skippedMalformed
            next = nextToken
            if (next == null) {
                return DiscoveryParseResult(candidates, skippedMalformed)
            }
        }
        // More pages exist beyond the cap: incomplete.
        return DiscoveryParseResult(candidates, skippedMalformed + 1)
    }

    /**
     * BUGFIX B1 (CORE-275/WB-18): the chain-wide discovery leg.
     * Returns verified entries + whether the leg completed.
     * A failed log chunk, a malformed log, an unverifiable
     * candidate set over the cap, or a candidate whose live
     * read failed while others succeeded all mark the leg
     * incomplete — found entries are still returned (each is
     * verified live), completeness is simply not claimed.
     */
    @Suppress("LongParameterList") // remains070 delta seams
    private suspend fun discoverChainWide(
        chain: Chain,
        rpc: RpcClient,
        owner: String,
        fromBlock: Long,
        latest: Long,
        trackedContracts: Set<String>,
        // remains066: chain-wide Approval candidates already
        // fetched by scan() (the superset query); null =
        // fetch here (fallback path).
        preFetchedTokenCandidates: Set<DiscoveryCandidate>? = null,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
        allowRoutescanLogs: Boolean = true,
        preFetchedCollectibleCandidates: Set<DiscoveryCandidate>? = null,
    ): Pair<List<ApprovalEntry>, Boolean> {
        val complete = java.util.concurrent.atomic.AtomicBoolean(true)
        suspend fun candidates(topic: String, forAll: Boolean): Set<DiscoveryCandidate> {
            val logs = runCatching {
                approvalLogs(
                    rpc, null, topic, owner, fromBlock, latest,
                    priority, allowRoutescanLogs,
                )
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (logs == null) {
                complete.set(false)
                return emptySet()
            }
            val parsed = parseDiscoveryLogs(logs, approvalForAll = forAll)
            if (parsed.skippedMalformed > 0) complete.set(false)
            return parsed.candidates
        }
        val tokenCandidates = (preFetchedTokenCandidates
            ?: candidates(APPROVAL_TOPIC, forAll = false))
            .filter { it.contract.lowercase() !in trackedContracts }
        val collectibleCandidates = preFetchedCollectibleCandidates
            ?: candidates(APPROVAL_FOR_ALL_TOPIC, forAll = true)
        val total = tokenCandidates.size + collectibleCandidates.size
        val cappedTokens = tokenCandidates
            .sortedWith(compareBy({ it.contract.lowercase() }, { it.spender.lowercase() }))
            .take(MAX_DISCOVERY_CANDIDATES)
        val cappedCollectibles = collectibleCandidates
            .sortedWith(compareBy({ it.contract.lowercase() }, { it.spender.lowercase() }))
            .take(MAX_DISCOVERY_CANDIDATES - cappedTokens.size)
        if (total > cappedTokens.size + cappedCollectibles.size) complete.set(false)

        val tokenEntries = coroutineScope {
            cappedTokens.map { candidate ->
                async {
                    val allowance = readAllowance(
                        rpc, candidate.contract, owner, candidate.spender,
                    )
                    when {
                        allowance == null -> {
                            complete.set(false)
                            null
                        }
                        allowance.signum() <= 0 -> null
                        else -> {
                            val metadata = runCatching {
                                com.chameleonsi.wallet.tokens.TokenMetadata.fetch(
                                    rpc, chain, candidate.contract,
                                )
                            }.onFailure {
                                if (it is CancellationException) throw it
                            }.getOrNull()
                            buildDiscoveredEntry(
                                chain.chainId, candidate.contract,
                                candidate.spender, allowance, metadata,
                            )
                        }
                    }
                }
            }.map { it.await() }.filterNotNull()
        }
        val collectibleEntries = coroutineScope {
            cappedCollectibles.map { candidate ->
                async {
                    val approved = readApprovedForAll(
                        rpc, candidate.contract, owner, candidate.spender,
                    )
                    when (approved) {
                        null -> {
                            complete.set(false)
                            null
                        }
                        false -> null
                        true -> buildCollectiblesEntry(
                            chain.chainId, candidate.contract, candidate.spender,
                            readCollectionName(rpc, candidate.contract),
                        )
                    }
                }
            }.map { it.await() }.filterNotNull()
        }
        return (tokenEntries + collectibleEntries) to complete.get()
    }


    /**
     * Scans [tokens] on [chain] for [owner]'s live allowances.
     * AUD-009: the manager scan carries the G12 discipline the
     * token page already had — a token whose log query fails, or
     * whose observed spenders' allowance reads all fail, is
     * reported in [ApprovalsScan.failedTokens], never silently
     * skipped or coerced to a zero allowance. What is returned
     * in [ApprovalsScan.entries] is always verified live
     * on-chain; [ApprovalsScan.complete] is false whenever any
     * token could not be fully read, so no surface may present
     * the result as a complete scan when it is not.
     */
    // news068: single-flight + 90s cache. Home strip and
    // manager used to duplicate the same chain+owner scan
    // (63+21 paced Routescan calls), drawing 429s and
    // discarding progress at Home's 30s deadline. Joiners
    // share one flight in a service scope; a joiner
    // cancelling never kills shared work. Cache carries
    // completeness verbatim — never upgrades incomplete.
    // Explicit retry passes force; revoke invalidates.
    private val flightScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Default,
    )
    private val flightLock = kotlinx.coroutines.sync.Mutex()
    private class Flight(
        val deferred: Deferred<ApprovalsScan>,
        val generation: Long,
    )
    private val flights = mutableMapOf<String, Flight>()
    private val scanCache =
        mutableMapOf<String, Pair<Long, ApprovalsScan>>()
    private val generations = mutableMapOf<String, Long>()

    private fun scanKey(
        chain: Chain, owner: String, tokens: List<TokenInfo>,
    ): String = "${chain.chainId}:${owner.lowercase()}:" +
        tokens.map { it.contract.lowercase() }.distinct()
            .sorted().joinToString(",")

    /** Drop cached scans for [chainId]+[owner] (revoke). */
    suspend fun invalidate(chainId: Long, owner: String) {
        flightLock.withLock {
            val prefix = "$chainId:${owner.lowercase()}:"
            scanCache.keys.removeAll { it.startsWith(prefix) }
            generations.keys.filter { it.startsWith(prefix) }
                .forEach { generations[it] = (generations[it] ?: 0L) + 1 }
            // Flights not yet keyed in generations still
            // need a bump so they cannot repopulate cache.
            flights.keys.filter { it.startsWith(prefix) }
                .forEach {
                    generations[it] = (generations[it] ?: 0L) + 1
                }
        }
    }

    suspend fun scan(
        chain: Chain,
        owner: String,
        tokens: List<TokenInfo>,
        force: Boolean = false,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): ApprovalsScan {
        val key = scanKey(chain, owner, tokens)
        while (true) {
            val flight = flightLock.withLock {
                val now = System.currentTimeMillis()
                if (!force) {
                    scanCache[key]?.let { (at, cached) ->
                        if (now - at < 90_000L) return cached
                    }
                }
                val gen = generations[key] ?: 0L
                val existing = flights[key]
                if (existing != null &&
                    existing.generation == gen
                ) {
                    existing
                } else if (existing != null) {
                    // Stale-generation flight (revoke landed
                    // mid-scan): wait it out, then re-loop.
                    existing
                } else {
                    val created = Flight(
                        flightScope.async {
                            scanUncached(chain, owner, tokens, priority)
                        },
                        gen,
                    )
                    flights[key] = created
                    created
                }
            }
            val result = flight.deferred.await()
            val currentGen = flightLock.withLock {
                if (flights[key] === flight) flights.remove(key)
                val gen = generations[key] ?: 0L
                if (gen == flight.generation) {
                    scanCache[key] =
                        System.currentTimeMillis() to result
                }
                gen
            }
            if (currentGen == flight.generation) return result
            // Generation moved (revoke): discard, rescan.
        }
    }

    @Suppress("LongMethod") // remains070 delta+full state machine
    private suspend fun scanUncached(
        chain: Chain, owner: String, tokens: List<TokenInfo>,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.BACKGROUND,
    ): ApprovalsScan {
        // DEEP-FIX (DL-075): duplicate inputs are scanned once
        // — the same (chain, contract) listed twice used to run
        // its log query and allowance reads twice and could
        // name the token twice in failedTokens. First
        // occurrence wins.
        val uniqueTokens = tokens.distinctBy { it.chainId to it.contract.lowercase() }
        val rpc = rpcFor(chain)
        // JOB5-WAVE4A: cancellation propagates out of the scan
        // wrappers below (house pattern) — a cancelled scan must
        // not be shaped into a failed-token result.
        val latest = runCatching { rpc.blockNumber() }.getOrElse {
            if (it is CancellationException) throw it
            return ApprovalsScan(
                entries = emptyList(),
                failedTokens = uniqueTokens.map { it.symbol },
                discoveryFailed = true,
            )
        }
        val fromBlock = maxOf(0L, latest - SCAN_WINDOW_BLOCKS)
        // remains070 delta watermark: a fresh persisted
        // record turns the 20+20 window scan into two
        // small delta queries; every candidate is still
        // verified live, so revokes/changes are caught.
        val record = watermarkStore?.load(chain.chainId, owner)
        val freshRecord = record?.takeIf {
            latest - it.approvalWm in 0..SCAN_WINDOW_BLOCKS &&
                latest - it.forAllWm in 0..SCAN_WINDOW_BLOCKS &&
                nowMs() - it.fullScanAtMs < 7L * 24 * 3600 * 1000
        }
        if (freshRecord != null) {
            suspend fun deltaCandidates(
                topic: String, wm: Long, forAll: Boolean,
            ): Pair<Set<DiscoveryCandidate>, Boolean> {
                val from = maxOf(
                    freshRecord.fullFromBlock, wm - 255L,
                )
                val logs = runCatching {
                    approvalLogs(
                        rpc, null, topic, owner, from, latest,
                        priority,
                    )
                }.onFailure {
                    if (it is CancellationException) throw it
                }.getOrNull() ?: return emptySet<DiscoveryCandidate>() to false
                val parsed = parseDiscoveryLogs(logs, forAll)
                return parsed.candidates to
                    (parsed.skippedMalformed == 0)
            }
            fun persisted(forAll: Boolean): Set<DiscoveryCandidate> =
                freshRecord.candidates.mapNotNull { entry ->
                    val seg = entry.split(":")
                    if (seg.size != 3) {
                        null
                    } else if ((seg[0] == "F") == forAll) {
                        DiscoveryCandidate(seg[1], seg[2])
                    } else {
                        null
                    }
                }.toSet()
            val (approvalDelta, approvalOk) = deltaCandidates(
                APPROVAL_TOPIC, freshRecord.approvalWm, false,
            )
            val (forAllDelta, forAllOk) = deltaCandidates(
                APPROVAL_FOR_ALL_TOPIC, freshRecord.forAllWm, true,
            )
            val mergedApproval = persisted(false) + approvalDelta
            val mergedForAll = persisted(true) + forAllDelta
            val byContract = mergedApproval
                .groupBy { it.contract.lowercase() }
            val verifyGate = Semaphore(8)
            val deltaPerToken = coroutineScope {
                uniqueTokens.map { token ->
                    async {
                        val spenders = byContract[
                            token.contract.lowercase()
                        ]?.map { it.spender }?.toSet() ?: emptySet()
                        val allowances = coroutineScope {
                            spenders.map { spender ->
                                async {
                                    spender to verifyGate.withPermit {
                                        readAllowance(
                                            rpc, token.contract,
                                            owner, spender,
                                        )
                                    }
                                }
                            }.map { it.await() }.toMap()
                        }
                        token to shapeTokenScan(
                            token, spenders, allowances,
                        )
                    }
                }.map { it.await() }
            }
            val deltaDiscovered = discoverChainWide(
                chain, rpc, owner, fromBlock, latest,
                trackedContracts = uniqueTokens
                    .map { it.contract.lowercase() }.toSet(),
                preFetchedTokenCandidates = mergedApproval,
                priority = priority,
                preFetchedCollectibleCandidates = mergedForAll,
            )
            val deltaComplete = approvalOk && forAllOk &&
                deltaDiscovered.second &&
                deltaPerToken.all { it.second != null }
            val positiveKeys = (
                deltaPerToken.flatMap { (_, scan) ->
                    (scan as? TokenApprovalScan.Ok)?.active
                        ?: emptyList()
                } + deltaDiscovered.first
                ).map { entry ->
                    ApprovalsWatermark.candidateKey(
                        entry.kind == ApprovalKind.ALL_COLLECTIBLES,
                        entry.tokenContract, entry.spender,
                    )
                }.toSet()
            watermarkStore?.save(
                chain.chainId, owner,
                freshRecord.copy(
                    approvalWm = if (approvalOk) {
                        latest
                    } else {
                        freshRecord.approvalWm
                    },
                    forAllWm = if (forAllOk) {
                        latest
                    } else {
                        freshRecord.forAllWm
                    },
                    candidates = if (deltaComplete) {
                        positiveKeys
                    } else {
                        // Incomplete: keep every merged
                        // candidate; nothing is pruned on
                        // unverified evidence.
                        (mergedApproval.map {
                            ApprovalsWatermark.candidateKey(
                                false, it.contract, it.spender,
                            )
                        } + mergedForAll.map {
                            ApprovalsWatermark.candidateKey(
                                true, it.contract, it.spender,
                            )
                        }).toSet()
                    },
                ),
            )
            return shapeManagerScan(
                deltaPerToken,
                windowTruncated = freshRecord.windowTruncated,
                discovered = deltaDiscovered.first,
                discoveryFailed = !deltaComplete,
            )
        }
        // remains066: ONE chain-wide Approval query is a
        // superset of every per-token query (same topic,
        // same owner, no contract filter). The old shape
        // ran N tracked queries + 2 discovery queries per
        // chain (172 log queries across Home's 28 chains,
        // each chunked, behind a 2-permit gate, inside a
        // 30s Home deadline) — incomplete by arithmetic,
        // not by network. Tracked spenders now derive
        // from the superset; untracked discovery reuses
        // the same candidates. Fallback: if the superset
        // query fails or carries a malformed element
        // (unattributable to a token), the old per-token
        // path runs so tracked attribution stays exact,
        // and discovery is marked incomplete.
        // remains067: on Routescan chains its
        // erc20-approvals candidate list is primary —
        // one paced call instead of 20 paced log
        // windows (keyless rate limit probed live:
        // ~5 burst then 429; 2.1s spacing holds).
        // Live allowance reads still verify entries.
        var routescanRateLimited = false
        val routescanFirst = if (
            chain.chainId in ROUTESCAN_APPROVAL_CHAINS
        ) {
            try {
                routescanCandidates(chain, owner, priority)
                    ?.takeIf { it.skippedMalformed == 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 429 / circuit-open: never amplify into
                // Routescan log windows below.
                if (e is IndexerHttpException && e.code == 429 ||
                    e is com.chameleonsi.wallet.net
                        .RoutescanCircuitOpen
                ) {
                    routescanRateLimited = true
                }
                null
            }
        } else {
            null
        }
        val chainWide = routescanFirst ?: run {
            val chainWideLogs = runCatching {
                approvalLogs(
                    rpc, null, APPROVAL_TOPIC, owner,
                    fromBlock, latest, priority,
                    allowRoutescanLogs = !routescanRateLimited,
                )
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrNull()
            chainWideLogs?.let {
                parseDiscoveryLogs(it, approvalForAll = false)
            }?.takeIf { it.skippedMalformed == 0 }
        }
        val perToken: List<Pair<TokenInfo, TokenApprovalScan?>>
        val discovered: List<ApprovalEntry>
        val discoveryComplete: Boolean
        if (chainWide != null) {
            val byContract = chainWide.candidates
                .groupBy { it.contract.lowercase() }
            perToken = coroutineScope {
                uniqueTokens.map { token ->
                    async {
                        val spenders = byContract[token.contract.lowercase()]
                            ?.map { it.spender }?.toSet() ?: emptySet()
                        val allowances = coroutineScope {
                            spenders.map { spender ->
                                async {
                                    spender to readAllowance(
                                        rpc, token.contract, owner, spender,
                                    )
                                }
                            }.map { it.await() }.toMap()
                        }
                        token to shapeTokenScan(token, spenders, allowances)
                    }
                }.map { it.await() }
            }
            val result = discoverChainWide(
                chain, rpc, owner, fromBlock, latest,
                trackedContracts = uniqueTokens
                    .map { it.contract.lowercase() }.toSet(),
                preFetchedTokenCandidates = chainWide.candidates,
                priority = priority,
                allowRoutescanLogs = !routescanRateLimited,
            )
            discovered = result.first
            discoveryComplete = result.second
        } else {
            // QA-005: the per-token log queries and the per-spender
            // allowance reads are independent — the scan ran them
            // strictly one after another, so its first-load time
            // grew with every tracked token and spender. They now
            // run concurrently; shaping and failure semantics are
            // unchanged (a failed query is still a null scan, a
            // failed read still a null allowance).
            perToken = coroutineScope {
                uniqueTokens.map { token ->
                    async {
                        val logs = runCatching {
                            approvalLogs(
                rpc, token.contract, APPROVAL_TOPIC, owner,
                fromBlock, latest, priority,
            )
                        }.onFailure { if (it is CancellationException) throw it }.getOrNull()
                        token to logs?.let {
                            // JOB5-WAVE1A (F-04): a malformed log
                            // element marks this token's scan failed
                            // (a null scan — AUD-009 names it in
                            // failedTokens) instead of throwing out
                            // of the scan or silently certifying a
                            // partial spender set.
                            val parsed = parseSpendersWithReport(it)
                            if (parsed.skippedMalformed > 0) return@let null
                            val spenders = parsed.spenders
                            val allowances = coroutineScope {
                                spenders.map { spender ->
                                    async {
                                        spender to readAllowance(rpc, token.contract, owner, spender)
                                    }
                                }.map { it.await() }.toMap()
                            }
                            shapeTokenScan(token, spenders, allowances)
                        }
                    }
                }.map { it.await() }
            }
            val result = discoverChainWide(
                chain, rpc, owner, fromBlock, latest,
                trackedContracts = uniqueTokens
                    .map { it.contract.lowercase() }.toSet(),
                // Superset already failed: do not re-run it.
                preFetchedTokenCandidates = emptySet(),
                priority = priority,
                allowRoutescanLogs = !routescanRateLimited,
            )
            discovered = result.first
            // Superset failed/malformed: untracked-token
            // discovery cannot be certified even if the
            // ApprovalForAll leg answered.
            discoveryComplete = false
        }
        // remains070: persist watermark only on a fully
        // read full scan; positives only (verified-zero
        // pruned, re-approval emits a future delta event).
        if (watermarkStore != null && discoveryComplete &&
            perToken.all { it.second != null }
        ) {
            val positives = (
                perToken.flatMap { (_, scan) ->
                    (scan as? TokenApprovalScan.Ok)?.active
                        ?: emptyList()
                } + discovered
                ).map { entry ->
                    ApprovalsWatermark.candidateKey(
                        entry.kind == ApprovalKind.ALL_COLLECTIBLES,
                        entry.tokenContract, entry.spender,
                    )
                }.toSet()
            watermarkStore.save(
                chain.chainId, owner,
                ApprovalsWatermark(
                    approvalWm = latest,
                    forAllWm = latest,
                    fullFromBlock = fromBlock,
                    fullScanAtMs = nowMs(),
                    windowTruncated = isWindowTruncated(latest),
                    candidates = positives,
                ),
            )
        }
        // JOB5-WAVE1A (F-02): the window bound is kept, and the
        // truncation is now carried in the result — `complete`
        // is false whenever the chain outgrew the window.
        return shapeManagerScan(
            perToken,
            windowTruncated = isWindowTruncated(latest),
            discovered = discovered,
            discoveryFailed = !discoveryComplete,
        )
    }

    /**
     * G12: the single-token scan behind the token page's
     * approvals footer. Same discovery window and live
     * verification as [scan], but failure is an outcome, not an
     * empty list — the footer distinguishes "unavailable" from
     * "no approvals".
     */
    suspend fun scanToken(
        chain: Chain, owner: String, token: TokenInfo,
        priority: com.chameleonsi.wallet.net.RoutescanGate.Priority = com.chameleonsi.wallet.net.RoutescanGate.Priority.FOREGROUND,
    ): TokenApprovalScan {
        val rpc = rpcFor(chain)
        val latest = runCatching { rpc.blockNumber() }.getOrElse {
            if (it is CancellationException) throw it
            return TokenApprovalScan.Failed
        }
        val fromBlock = maxOf(0L, latest - SCAN_WINDOW_BLOCKS)
        val logs = runCatching {
            approvalLogs(
                rpc, token.contract, APPROVAL_TOPIC, owner,
                fromBlock, latest, priority,
            )
        }.onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        // JOB5-WAVE1A (F-04): as in the manager scan — a
        // malformed element makes this token's outcome Failed,
        // never a crash and never a certified partial set.
        // remains067: when the log leg cannot land, the
        // Routescan candidate leg (filtered to this
        // contract) names the spenders instead.
        val spenders: Set<String> = if (logs != null) {
            val parsed = parseSpendersWithReport(logs)
            if (parsed.skippedMalformed > 0) {
                return TokenApprovalScan.Failed
            }
            parsed.spenders
        } else {
            val routescan = runCatching {
                routescanCandidates(chain, owner, priority)
            }.getOrNull()
            if (routescan == null || routescan.skippedMalformed > 0) {
                return TokenApprovalScan.Failed
            }
            routescan.candidates
                .filter {
                    it.contract.equals(token.contract, ignoreCase = true)
                }
                .map { it.spender }
                .toSet()
        }
        // QA-005: the allowance reads are independent — run
        // them concurrently, as in the manager scan above.
        val allowances = coroutineScope {
            spenders.map { spender ->
                async {
                    spender to readAllowance(rpc, token.contract, owner, spender)
                }
            }.map { it.await() }.toMap()
        }
        return shapeTokenScan(token, spenders, allowances)
    }
}
