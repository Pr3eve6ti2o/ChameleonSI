package com.chameleonsi.wallet.dapp

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.chains.Hex
import com.chameleonsi.wallet.chains.RpcClient
import com.chameleonsi.wallet.send.AddressScreen
import com.chameleonsi.wallet.send.FailureKind
import com.chameleonsi.wallet.send.PhishingDomains
import com.chameleonsi.wallet.send.ScreenLevel
import com.chameleonsi.wallet.send.ScreenResult
import com.chameleonsi.wallet.send.SendBlockedException
import com.chameleonsi.wallet.send.SendService
import com.chameleonsi.wallet.send.SimulationChanges
import com.chameleonsi.wallet.send.Signer
import com.chameleonsi.wallet.send.TxIntent
import com.chameleonsi.wallet.ui.StepUpRequiredException
import com.chameleonsi.wallet.ui.StepUpValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.math.BigInteger

/**
 * CONNECT3H: one browser visit's EIP-1193 session.
 *
 * Binding discipline (auditor C C1/C10): every request is
 * bound to (origin, navigation generation, account, chain)
 * when it arrives and revalidated at approval and again at
 * signing. Navigation, lock, account/chain change or
 * browser close invalidates pending approvals — they reject
 * and sign nothing, and no response is delivered to a new
 * document.
 *
 * Execution discipline (C15/C16): signing and transactions
 * always get a fresh approval sheet for the exact payload,
 * then run the wallet's existing funnel — requireStepUp
 * (distinct dapp-* actions, Unpriceable where value can
 * move), currentSigner() (watch refusal + device trust),
 * SendService prepare/execute (simulation, balance, zero
 * address, post-sign verify, RpcClient broadcast with
 * DEEP-F01 chain verification). Nothing here reads secrets.
 */
// REMAINS054: native Connect entry took the class to the
// detekt function threshold; the session is one cohesive
// approval state machine, splitting it would scatter gates.
@Suppress("TooManyFunctions")
class DappSession(
    private val host: Host,
    private val store: Store,
    private val scope: CoroutineScope,
    private val sendService: SendService = SendService(),
    private val rpcFor: (Chain) -> RpcClient = { RpcClient(it) },
    // Wave3 NFT buy seeding/binding (null for Discover).
    private val seedChainId: Long? = null,
    private val expectedListing: Seaport.ExpectedListing? = null,
) {
    data class Account(val index: Int, val name: String, val address: String)

    interface Host {
        fun accounts(): List<Account>
        fun currentAccount(): Account?
        fun isWatch(): Boolean
        fun isUnlocked(): Boolean
        fun selectAccount(index: Int)
        /** The existing signing funnel (watch + device trust). */
        fun signer(): Signer
        /** The existing step-up funnel; throws when a challenge is raised. */
        fun requireStepUp(action: String, value: StepUpValue)
        fun screeningOn(): Boolean
        fun allowlistOn(): Boolean
    }

    interface Store {
        fun loadPermissions(): Map<String, DappPermission>
        fun savePermissions(permissions: Map<String, DappPermission>)
        fun firstUseAcked(): Boolean
        fun markFirstUseAcked()
    }

    data class State(
        val origin: DappOrigin? = null,
        val chainId: Long = Chain.ETHEREUM.chainId,
        val connectedAddress: String? = null,
        val pending: Pending? = null,
        val queuedCount: Int = 0,
        val notice: String? = null,
    ) {
        val chain: Chain
            get() = Chain.BUILT_INS.firstOrNull { it.chainId == chainId }
                ?: Chain.ETHEREUM
        val connected: Boolean get() = connectedAddress != null
    }

    sealed interface Pending {
        val origin: DappOrigin
        val generation: Long
        val method: String
    }

    class ConnectPending(
        override val origin: DappOrigin,
        override val generation: Long,
        val accounts: List<Account>,
        val chain: Chain,
        val firstUse: Boolean,
        val phishingLine: String,
    ) : Pending {
        override val method = "eth_requestAccounts"
        val result = CompletableDeferred<String>()
    }

    class SwitchChainPending(
        override val origin: DappOrigin,
        override val generation: Long,
        val from: Chain,
        val to: Chain,
    ) : Pending {
        override val method = "wallet_switchEthereumChain"
        val result = CompletableDeferred<Unit>()
    }

    class PersonalSignPending(
        override val origin: DappOrigin,
        override val generation: Long,
        val account: String,
        val chain: Chain,
        val message: ByteArray,
        val readable: String?,
        val risks: List<DappRisk>,
    ) : Pending {
        override val method = "personal_sign"
        val result = CompletableDeferred<String>()
    }

    class TypedSignPending(
        override val origin: DappOrigin,
        override val generation: Long,
        val account: String,
        val chain: Chain,
        val typed: Eip712.TypedData,
        val risks: List<DappRisk>,
        val lines: List<Pair<String, String>>,
    ) : Pending {
        override val method = "eth_signTypedData_v4"
        val result = CompletableDeferred<String>()
    }

    sealed interface TxPrep {
        data object Preparing : TxPrep
        data class Ready(
            val intent: TxIntent,
            val changes: List<String>,
            val screen: ScreenResult?,
            val screenOff: Boolean,
        ) : TxPrep
        data class Failed(val message: String) : TxPrep
    }

    class SendTxPending(
        override val origin: DappOrigin,
        override val generation: Long,
        val account: String,
        val chain: Chain,
        val request: DappTxRequest,
        val risks: List<DappRisk>,
        /** Wave3 listing↔tx binding verdict, when this
         *  browser visit came from a marketplace listing. */
        val listingBinding: Seaport.Binding? = null,
    ) : Pending {
        override val method = "eth_sendTransaction"
        val result = CompletableDeferred<String>()
        val prep = MutableStateFlow<TxPrep>(TxPrep.Preparing)
        var prepJob: Job? = null
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var permissions: MutableMap<String, DappPermission> =
        store.loadPermissions().toMutableMap()
    private val queue = DappApprovalQueue<Pending>(maxQueued = 4)
    private var generation: Long = 0
    private val rejectCooldownUntil = mutableMapOf<String, Long>()
    // Batch D: the in-flight connect approval, coalesced.
    // A site that fires eth_requestAccounts twice (auto-
    // connect on load + its Connect button, or
    // wallet_requestPermissions alongside) used to queue a
    // second sheet: after approval it re-prompted for an
    // already-connected origin, and after rejection it
    // re-prompted at once, defeating the reject cooldown
    // (checked only at entry, before queueing).
    private var inFlightConnect: ConnectPending? = null
    // Batch D adjacent variant: same coalescing for a
    // duplicate switch to the same chain (a site retrying
    // wallet_switchEthereumChain while the sheet is open
    // queued a second, already-satisfied switch sheet).
    private var inFlightSwitch: SwitchChainPending? = null
    private val readTimestamps = ArrayDeque<Long>()
    private val readSemaphore = Semaphore(8)

    /** Delivers an event JSON string into the current page. */
    var eventSink: ((String) -> Unit)? = null

    // ---------- lifecycle / binding ----------

    /**
     * The main frame committed a new document (or the same
     * origin reloaded). Pending approvals from the old
     * document reject; the session rebinds to the new origin
     * and its persisted permission (if any).
     */
    @Synchronized
    fun onNavigation(origin: DappOrigin?, newGeneration: Long) {
        generation = newGeneration
        invalidatePending(DappError.userRejected())
        val permission = origin?.let { permissions[it.key] }
        val account = host.currentAccount()
        val connected = if (
            permission != null && account != null &&
            permission.address.equals(account.address, ignoreCase = true) &&
            host.isUnlocked() && !host.isWatch()
        ) {
            permission.address
        } else {
            null
        }
        _state.value = State(
            origin = origin,
            // Wave3: a listing-seeded chain wins over the
            // stored permission chain for this visit; the
            // connect sheet names it and approval binds it
            // (approveConnect persists it). Signing still
            // needs its own sheet + step-up on that chain.
            chainId = seedChainId?.takeIf { seed ->
                Chain.BUILT_INS.any { it.chainId == seed }
            } ?: permission?.chainId ?: Chain.ETHEREUM.chainId,
            connectedAddress = connected,
            notice = _state.value.notice,
        )
    }

    /** Lock / browser close: everything pending rejects. */
    @Synchronized
    fun onDisconnectAll() {
        invalidatePending(DappError.disconnected())
        _state.value = _state.value.copy(
            connectedAddress = null,
            pending = null,
            queuedCount = 0,
        )
    }

    /** The wallet's selected account changed under the page. */
    @Synchronized
    fun onAccountChanged() {
        val current = _state.value
        val origin = current.origin ?: return
        val account = host.currentAccount()
        if (host.isWatch() || !host.isUnlocked() || account == null) {
            if (current.connectedAddress != null) {
                _state.value = current.copy(connectedAddress = null)
                emit("accountsChanged", buildJsonArray { })
                emit("disconnect", buildJsonObject {
                    put("code", 4900)
                    put("message", "Disconnected.")
                })
            }
            return
        }
        if (current.connectedAddress != null &&
            !current.connectedAddress.equals(account.address, ignoreCase = true)
        ) {
            // The user's own account switch: permission follows
            // the account they chose, page is told explicitly.
            permissions[origin.key] = DappPermission(
                origin.key, account.address, current.chainId,
                System.currentTimeMillis(),
            )
            store.savePermissions(permissions)
            _state.value = current.copy(connectedAddress = account.address)
            emit("accountsChanged", buildJsonArray { add(JsonPrimitive(account.address)) })
        }
    }

    fun clearNotice() {
        _state.value = _state.value.copy(notice = null)
    }

    private fun notice(message: String) {
        _state.value = _state.value.copy(notice = message)
    }

    private fun emit(event: String, data: JsonElement) {
        val sink = eventSink ?: return
        val json = buildJsonObject {
            put("event", event)
            put("data", data)
        }.toString()
        runCatching { sink(json) }
    }

    private fun invalidatePending(error: DappError) {
        for (pending in queue.drainAll()) {
            completeWithError(pending, error)
        }
        publishQueue()
    }

    private fun completeWithError(pending: Pending, error: DappError) {
        when (pending) {
            is ConnectPending -> pending.result.completeExceptionally(error)
            is SwitchChainPending -> pending.result.completeExceptionally(error)
            is PersonalSignPending -> pending.result.completeExceptionally(error)
            is TypedSignPending -> pending.result.completeExceptionally(error)
            is SendTxPending -> {
                pending.prepJob?.cancel()
                pending.result.completeExceptionally(error)
            }
        }
    }

    private fun publishQueue() {
        _state.value = _state.value.copy(
            pending = queue.active,
            queuedCount = (queue.size() - if (queue.active != null) 1 else 0)
                .coerceAtLeast(0),
        )
        // A queued tx prepares only once it is the active
        // sheet, so its nonce/fees are fresh at review time.
        val active = queue.active
        if (active is SendTxPending && active.prep.value is TxPrep.Preparing &&
            active.prepJob == null
        ) {
            active.prepJob = scope.launch { prepareTx(active) }
        }
    }

    private suspend fun <T> awaitApproval(
        pending: Pending,
        deferred: CompletableDeferred<T>,
    ): T {
        val becameActive = queue.offer(pending)
        publishQueue()
        if (!becameActive) {
            // Queued behind the open sheet (visible count).
        }
        try {
            return withTimeoutOrNull(APPROVAL_TIMEOUT_MS) { deferred.await() }
                ?: run {
                    rejectCooldownUntil[cooldownKey(pending)] =
                        System.currentTimeMillis() + REJECT_COOLDOWN_MS
                    // Batch D: complete the deferred too —
                    // a coalesced waiter (connect) awaits the
                    // same result and must not hang past the
                    // owner's timeout; a late approve then
                    // completes an already-settled deferred.
                    completeWithError(pending, DappError.timedOut())
                    throw DappError.timedOut()
                }
        } finally {
            queue.complete(pending)
            publishQueue()
        }
    }

    private fun cooldownKey(pending: Pending): String =
        "${pending.origin.key}|${pending.method}"

    private fun checkCooldown(origin: DappOrigin, method: String) {
        val until = rejectCooldownUntil["${origin.key}|$method"] ?: return
        if (System.currentTimeMillis() < until) {
            throw DappError.userRejected()
        }
    }

    /** Batch D: a settled request (rejected, timed out,
     *  invalidated by navigation) can no longer be
     *  approved — a tap racing the timeout must not grant
     *  a permission the page was already refused. */
    private fun checkNotSettled(pending: Pending) {
        val settled = when (pending) {
            is ConnectPending -> pending.result.isCompleted
            is SwitchChainPending -> pending.result.isCompleted
            is PersonalSignPending -> pending.result.isCompleted
            is TypedSignPending -> pending.result.isCompleted
            is SendTxPending -> pending.result.isCompleted
        }
        if (settled) throw DappError.userRejected()
    }

    private fun revalidate(pending: Pending) {
        val current = _state.value
        if (pending.generation != generation || current.origin != pending.origin) {
            throw DappError.userRejected()
        }
        if (!host.isUnlocked()) throw DappError.disconnected()
        if (PhishingDomains.warningLine(PhishingDomains.check(pending.origin.key)) != null) {
            throw DappError.unauthorized("This site is blocked by the wallet's scam-site list.")
        }
    }

    // ---------- request entry ----------

    suspend fun handle(
        method: String,
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        if (requestGeneration != generation || _state.value.origin != origin) {
            throw DappError.disconnected()
        }
        if (PhishingDomains.warningLine(PhishingDomains.check(origin.key)) != null) {
            throw DappError.unauthorized("This site is blocked by the wallet's scam-site list.")
        }
        return when (DappMethodPolicy.kindOf(method)) {
            DappMethodKind.REFUSED -> throw DappError.unsupported(method)
            DappMethodKind.LOCAL -> handleLocal(method, origin)
            DappMethodKind.READ_PASSTHROUGH -> handleRead(method, params, origin)
            DappMethodKind.APPROVAL -> handleApproval(method, params, origin, requestGeneration)
        }
    }

    private fun handleLocal(method: String, origin: DappOrigin): JsonElement {
        val current = _state.value
        return when (method) {
            "eth_chainId" -> JsonPrimitive(Hex.toQuantity(BigInteger.valueOf(current.chainId)))
            "net_version" -> JsonPrimitive(current.chainId.toString())
            // Keep in sync with versionName in
            // apps/android/version.properties.
            "web3_clientVersion" -> JsonPrimitive("ChameleonSI/0.10.88")
            "eth_accounts", "eth_coinbase" -> {
                val address = connectedAddressOrNull(origin)
                if (method == "eth_coinbase") {
                    address?.let { JsonPrimitive(it) } ?: JsonNull
                } else {
                    buildJsonArray { address?.let { add(JsonPrimitive(it)) } }
                }
            }
            "wallet_getPermissions" -> permissionsJson(origin)
            else -> throw DappError.unsupported(method)
        }
    }

    private fun connectedAddressOrNull(origin: DappOrigin): String? {
        val current = _state.value
        if (current.origin != origin) return null
        if (!host.isUnlocked() || host.isWatch()) return null
        val connected = current.connectedAddress ?: return null
        val account = host.currentAccount() ?: return null
        if (!connected.equals(account.address, ignoreCase = true)) return null
        val permission = permissions[origin.key] ?: return null
        if (!permission.address.equals(connected, ignoreCase = true)) return null
        return connected
    }

    private fun permissionsJson(origin: DappOrigin): JsonElement {
        val address = connectedAddressOrNull(origin) ?: return buildJsonArray { }
        return buildJsonArray {
            add(buildJsonObject {
                put("parentCapability", "eth_accounts")
                put("caveats", buildJsonArray {
                    add(buildJsonObject {
                        put("type", "restrictReturnedAccounts")
                        put("value", buildJsonArray { add(JsonPrimitive(address)) })
                    })
                })
            })
        }
    }

    private suspend fun handleRead(
        method: String,
        params: JsonElement?,
        origin: DappOrigin,
    ): JsonElement {
        // Audit C25: passthrough only for a connected origin,
        // only on the connected chain, allowlist only.
        connectedAddressOrNull(origin)
            ?: throw DappError.unauthorized(
                "Connect this site before reading chain data through the wallet.",
            )
        val array = params as? JsonArray ?: buildJsonArray { }
        if (array.toString().length > DappMethodPolicy.MAX_PARAMS_BYTES) {
            throw DappError.invalidParams("Params are too large.")
        }
        if (method == "eth_getLogs") validateGetLogs(array)
        rateLimit()
        val chain = _state.value.chain
        val result = try {
            readSemaphore.withPermit {
                withTimeoutOrNull(READ_TIMEOUT_MS) {
                    rpcFor(chain).call(method, array)
                } ?: throw DappError.internal("The network did not answer in time.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: DappError) {
            throw e
        } catch (e: Exception) {
            // Clean mapping only: revert is named, everything
            // else is a generic internal error. No RPC text,
            // host or exception string reaches the page.
            val text = e.message.orEmpty().lowercase()
            if ("revert" in text) {
                throw DappError(3, "execution reverted")
            }
            throw DappError.internal("The network request failed.")
        }
        if (result.toString().length > MAX_RESPONSE_BYTES) {
            throw DappError.internal("The network response was too large.")
        }
        return result
    }

    private fun validateGetLogs(params: JsonArray) {
        val obj = params.getOrNull(0) as? JsonObject
            ?: throw DappError.invalidParams("eth_getLogs needs a filter object.")
        fun block(name: String): BigInteger? {
            val raw = (obj[name] as? JsonPrimitive)?.contentOrNull ?: return null
            if (raw == "latest" || raw == "pending" || raw == "earliest") return null
            return runCatching { Hex.parseQuantity(raw) }.getOrNull()
                ?: throw DappError.invalidParams("Invalid $name.")
        }
        val from = block("fromBlock")
        val to = block("toBlock")
        if (from != null && to != null && to - from > BigInteger.valueOf(50_000)) {
            throw DappError.invalidParams("eth_getLogs block range is too large.")
        }
        val topics = obj["topics"] as? JsonArray
        if (topics != null && topics.size > 4) {
            throw DappError.invalidParams("eth_getLogs topics are malformed.")
        }
    }

    private fun rateLimit() {
        val now = System.currentTimeMillis()
        synchronized(readTimestamps) {
            while (readTimestamps.isNotEmpty() &&
                now - readTimestamps.first() > RATE_WINDOW_MS
            ) {
                readTimestamps.removeFirst()
            }
            if (readTimestamps.size >= RATE_MAX) {
                throw DappError(-32005, "Too many requests. Slow down.")
            }
            readTimestamps.addLast(now)
        }
    }

    private suspend fun handleApproval(
        method: String,
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement = when (method) {
        "eth_requestAccounts" -> connect(origin, requestGeneration)
        "wallet_requestPermissions" -> {
            connect(origin, requestGeneration)
            permissionsJson(origin)
        }
        "wallet_revokePermissions" -> {
            if (DappParams.revokeRequested(params)) disconnect(origin, emitEvent = true)
            JsonNull
        }
        "wallet_switchEthereumChain", "wallet_addEthereumChain" ->
            switchChain(params, origin, requestGeneration)
        "personal_sign" -> personalSign(params, origin, requestGeneration)
        "eth_signTypedData_v4" -> typedSign(params, origin, requestGeneration)
        "eth_sendTransaction" -> sendTransaction(params, origin, requestGeneration)
        else -> throw DappError.unsupported(method)
    }

    // ---------- connect / disconnect ----------

    /**
     * REMAINS054: native Connect entry from the browser
     * chrome. A site's own connect modal can render below
     * the fold (Uniswap live: dialog sliver at the WebView
     * bottom, wallet row unreachable), which deadlocked
     * the user before our sheet — and its Reject — could
     * ever appear. This runs the exact same connect()
     * path as eth_requestAccounts: same sheet, first-use
     * ack, reject cooldown, coalescing. Approval emits
     * the usual connect/accountsChanged events, so the
     * page learns of the connection either way.
     */
    fun requestConnect() {
        val origin = _state.value.origin ?: return
        if (_state.value.connectedAddress != null) return
        scope.launch {
            runCatching { connect(origin, generation) }
                .onFailure {
                    if (it is CancellationException) throw it
                    // Rejection/cooldown/locked: the sheet and
                    // notice surfaces already named it; a
                    // native tap must not crash the browser.
                    android.util.Log.i(
                        "DappSession",
                        "native connect settled: ${it.javaClass.simpleName}",
                    )
                }
        }
    }

    private suspend fun connect(
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        if (host.isWatch()) {
            notice(
                "Watch-only account can't connect. Switch to one of your own " +
                    "accounts to connect this site.",
            )
            throw DappError.unauthorized(
                "A watch-only account cannot connect as a signer.",
            )
        }
        if (!host.isUnlocked()) throw DappError.unauthorized("Wallet is locked.")
        connectedAddressOrNull(origin)?.let { address ->
            return buildJsonArray { add(JsonPrimitive(address)) }
        }
        checkCooldown(origin, "eth_requestAccounts")
        val accounts = host.accounts()
        if (accounts.isEmpty()) throw DappError.unauthorized("No account available.")
        // Batch D: join the open connect sheet for this
        // origin/generation instead of queueing a second
        // one. The joiner shares the user's one decision:
        // approval connects it, rejection rejects it with
        // 4001 and the cooldown then applies to fresh asks.
        val (pending, owner) = synchronized(this) {
            val existing = inFlightConnect
            if (existing != null && existing.origin == origin &&
                existing.generation == requestGeneration &&
                !existing.result.isCompleted
            ) {
                existing to false
            } else {
                // Re-check under the lock: a reject that
                // landed between entry and here set the
                // cooldown and settled the old sheet; a
                // fresh sheet must not slip past it.
                checkCooldown(origin, "eth_requestAccounts")
                val created = ConnectPending(
                    origin = origin,
                    generation = requestGeneration,
                    accounts = accounts,
                    chain = _state.value.chain,
                    firstUse = !store.firstUseAcked(),
                    phishingLine = PhishingDomains.NOT_LISTED_LINE,
                )
                inFlightConnect = created
                created to true
            }
        }
        val address = if (owner) {
            try {
                awaitApproval(pending, pending.result)
            } finally {
                synchronized(this) {
                    if (inFlightConnect === pending) {
                        inFlightConnect = null
                    }
                }
            }
        } else {
            // Owner's awaitApproval bounds this by the same
            // approval timeout (which now settles the
            // deferred); navigation/lock reject it too.
            withTimeoutOrNull(APPROVAL_TIMEOUT_MS + 5_000) {
                pending.result.await()
            } ?: throw DappError.timedOut()
        }
        return buildJsonArray { add(JsonPrimitive(address)) }
    }

    /** UI: user tapped Connect with [account] selected. */
    fun approveConnect(pending: ConnectPending, account: Account) {
        try {
            checkNotSettled(pending)
            revalidate(pending)
            if (host.isWatch() || !host.isUnlocked()) {
                throw DappError.unauthorized("Wallet is locked or watch-only.")
            }
            // Batch D: only an account the sheet actually
            // offered can be granted — never an arbitrary
            // index/address handed to approveConnect.
            if (pending.accounts.none {
                    it.index == account.index &&
                        it.address.equals(account.address, ignoreCase = true)
                }
            ) {
                throw DappError.unauthorized(
                    "That account was not offered for this connection.",
                )
            }
            if (host.currentAccount()?.index != account.index) {
                host.selectAccount(account.index)
            }
            val chainId = _state.value.chainId
            permissions[pending.origin.key] = DappPermission(
                pending.origin.key, account.address, chainId,
                System.currentTimeMillis(),
            )
            store.savePermissions(permissions)
            store.markFirstUseAcked()
            _state.value = _state.value.copy(connectedAddress = account.address)
            emit("connect", buildJsonObject {
                put("chainId", Hex.toQuantity(BigInteger.valueOf(chainId)))
            })
            emit("accountsChanged", buildJsonArray { add(JsonPrimitive(account.address)) })
            pending.result.complete(account.address)
        } catch (e: DappError) {
            pending.result.completeExceptionally(e)
        }
    }

    /** UI disconnect / revoke for the current origin. */
    @Synchronized
    fun disconnect(origin: DappOrigin, emitEvent: Boolean) {
        permissions.remove(origin.key)
        store.savePermissions(permissions)
        if (_state.value.origin == origin) {
            _state.value = _state.value.copy(connectedAddress = null)
        }
        if (emitEvent) {
            emit("accountsChanged", buildJsonArray { })
            emit("disconnect", buildJsonObject {
                put("code", 4900)
                put("message", "Disconnected.")
            })
        }
    }

    fun disconnectCurrent() {
        _state.value.origin?.let { disconnect(it, emitEvent = true) }
    }

    // ---------- chain switch ----------

    private suspend fun switchChain(
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        val targetId = DappParams.chainIdParam(params)
        val target = Chain.BUILT_INS.firstOrNull { it.chainId == targetId }
            ?: throw DappError.unrecognizedChain(targetId)
        if (targetId == _state.value.chainId) return JsonNull
        checkCooldown(origin, "wallet_switchEthereumChain")
        val (pending, owner) = synchronized(this) {
            val existing = inFlightSwitch
            if (existing != null && existing.origin == origin &&
                existing.generation == requestGeneration &&
                existing.to.chainId == targetId &&
                !existing.result.isCompleted
            ) {
                existing to false
            } else {
                checkCooldown(origin, "wallet_switchEthereumChain")
                val created = SwitchChainPending(
                    origin, requestGeneration, _state.value.chain, target,
                )
                inFlightSwitch = created
                created to true
            }
        }
        if (owner) {
            try {
                awaitApproval(pending, pending.result)
            } finally {
                synchronized(this) {
                    if (inFlightSwitch === pending) inFlightSwitch = null
                }
            }
        } else {
            withTimeoutOrNull(APPROVAL_TIMEOUT_MS + 5_000) {
                pending.result.await()
            } ?: throw DappError.timedOut()
        }
        return JsonNull
    }

    fun approveSwitchChain(pending: SwitchChainPending) {
        try {
            checkNotSettled(pending)
            revalidate(pending)
            _state.value = _state.value.copy(chainId = pending.to.chainId)
            val connected = _state.value.connectedAddress
            if (connected != null) {
                permissions[pending.origin.key] = DappPermission(
                    pending.origin.key, connected, pending.to.chainId,
                    permissions[pending.origin.key]?.grantedAtMs
                        ?: System.currentTimeMillis(),
                )
                store.savePermissions(permissions)
            }
            emit(
                "chainChanged",
                JsonPrimitive(Hex.toQuantity(BigInteger.valueOf(pending.to.chainId))),
            )
            pending.result.complete(Unit)
        } catch (e: DappError) {
            pending.result.completeExceptionally(e)
        }
    }

    // ---------- signing ----------

    private fun requireConnectedAccount(origin: DappOrigin, claimed: String): String {
        val connected = connectedAddressOrNull(origin)
            ?: throw DappError.unauthorized("Connect this site first.")
        if (!claimed.equals(connected, ignoreCase = true)) {
            throw DappError.unauthorized(
                "The requested account is not the connected account.",
            )
        }
        return connected
    }

    private suspend fun personalSign(
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        val (message, claimed) = DappParams.personalSign(params)
        val account = requireConnectedAccount(origin, claimed)
        val readable = DappSigning.readableMessage(message)
        // SIWE mismatch blocks before any sheet (C20).
        if (readable != null) {
            SiwePolicy.parse(readable)?.let { siwe ->
                val reason = SiwePolicy.blockReason(
                    siwe, origin.host, account, _state.value.chainId,
                    System.currentTimeMillis() / 1000,
                    originPort = origin.port,
                )
                if (reason != null) {
                    notice(reason)
                    throw DappError.invalidParams(reason)
                }
            }
        }
        checkCooldown(origin, "personal_sign")
        val risks = mutableListOf<DappRisk>()
        if (readable == null) {
            risks += DappRisk(
                "Unreadable message",
                "This message is not readable text. Signing it could " +
                    "authorise something off-chain that you cannot see.",
                requiresAck = true,
            )
        } else if (message.size == 32) {
            risks += DappRisk(
                "Hash-looking message",
                "This 32-byte message could authorise something off-chain.",
                requiresAck = false,
            )
        }
        val pending = PersonalSignPending(
            origin, requestGeneration, account, _state.value.chain,
            message, readable, risks,
        )
        return JsonPrimitive(awaitApproval(pending, pending.result))
    }

    /**
     * UI approve. Throws [StepUpRequiredException] when the
     * step-up challenge was raised — the sheet stays open and
     * the user confirms again after completing it (the same
     * contract as Send).
     */
    fun approvePersonalSign(pending: PersonalSignPending) {
        // A tap racing the approval timeout (or a reject /
        // navigation settle) must not sign for a request
        // the page was already refused.
        checkNotSettled(pending)
        revalidate(pending)
        requireConnectedAccount(pending.origin, pending.account)
        val plainLogin = pending.readable != null &&
            SiwePolicy.parse(pending.readable) == null
        host.requireStepUp(
            "dapp-sign",
            if (plainLogin) StepUpValue.NotApplicable else StepUpValue.Unpriceable,
        )
        checkNotSettled(pending)
        val signer = host.signer()
        try {
            val signature = DappSigning.signHashHex(
                signer, DappSigning.personalSignDigest(pending.message),
            )
            pending.result.complete(signature)
        } catch (e: Exception) {
            pending.result.completeExceptionally(
                DappError.internal("Signing failed."),
            )
        } finally {
            (signer as? AutoCloseable)?.close()
        }
    }

    private suspend fun typedSign(
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        val (claimed, obj) = DappParams.typedData(params)
        val account = requireConnectedAccount(origin, claimed)
        val typed = Eip712.parse(obj)
        val domainChain = Eip712.domainChainId(typed)
        if (domainChain != null && domainChain != _state.value.chainId) {
            val reason = "This typed data is for a different network " +
                "(chain $domainChain) than the connected one. It was blocked."
            notice(reason)
            throw DappError(4901, reason)
        }
        // Prove the digest is computable before showing a
        // sheet — undecodable typed data is refused, never
        // signed blind (C19).
        Eip712.digest(typed)
        checkCooldown(origin, "eth_signTypedData_v4")
        // N-AT-06: a request too large to show whole is
        // blocked — the sheet never truncates signed fields.
        val lines = DappRiskPolicy.typedDataLines(typed)
            ?: throw DappError.invalidParams(
                "This typed data is too large to show in full, " +
                    "so it was blocked.",
            )
        val pending = TypedSignPending(
            origin, requestGeneration, account, _state.value.chain, typed,
            DappRiskPolicy.typedDataRisks(typed, _state.value.chainId),
            lines,
        )
        return JsonPrimitive(awaitApproval(pending, pending.result))
    }

    fun approveTypedSign(pending: TypedSignPending) {
        checkNotSettled(pending)
        revalidate(pending)
        requireConnectedAccount(pending.origin, pending.account)
        host.requireStepUp("dapp-typed", StepUpValue.Unpriceable)
        checkNotSettled(pending)
        val signer = host.signer()
        try {
            val signature = DappSigning.signHashHex(
                signer, Eip712.digest(pending.typed),
            )
            pending.result.complete(signature)
        } catch (e: DappError) {
            pending.result.completeExceptionally(e)
        } catch (e: Exception) {
            pending.result.completeExceptionally(DappError.internal("Signing failed."))
        } finally {
            (signer as? AutoCloseable)?.close()
        }
    }

    // ---------- transactions ----------

    private suspend fun sendTransaction(
        params: JsonElement?,
        origin: DappOrigin,
        requestGeneration: Long,
    ): JsonElement {
        val request = DappParams.sendTransaction(params)
        val account = requireConnectedAccount(origin, request.from)
        if (request.chainId != null && request.chainId != _state.value.chainId) {
            throw DappError.chainDisconnected()
        }
        checkCooldown(origin, "eth_sendTransaction")
        val risks = DappRiskPolicy.txRisks(request.to, request.value, request.data)
            .toMutableList()
        if (host.allowlistOn() &&
            !request.to.equals(account, ignoreCase = true)
        ) {
            risks += DappRisk(
                "Trusted-address mode is on",
                "The recipient ${DappRiskPolicy.short(request.to)} is not " +
                    "confirmed as trusted for this request.",
                requiresAck = true,
            )
        }
        val listingBinding = expectedListing?.let { expected ->
            Seaport.binding(
                expected = expected,
                chainId = _state.value.chainId,
                to = request.to,
                value = request.value,
                data = request.data,
                buyer = account,
            )
        }
        if (listingBinding != null &&
            listingBinding.verdict != Seaport.Verdict.MATCH
        ) {
            risks += DappRisk(
                "Listing check did not match",
                listingBinding.line,
                requiresAck = true,
            )
        }
        val pending = SendTxPending(
            origin, requestGeneration, account, _state.value.chain, request, risks,
            listingBinding = listingBinding,
        )
        return JsonPrimitive(awaitApproval(pending, pending.result))
    }

    private suspend fun prepareTx(pending: SendTxPending) {
        try {
            val intent = sendService.prepare(
                chain = pending.chain,
                from = pending.account,
                to = pending.request.to,
                value = pending.request.value,
                data = pending.request.data,
                gasLimitOverride = pending.request.gasLimit,
            )
            val screenOff = !host.screeningOn()
            val screen = if (screenOff) {
                null
            } else {
                runCatching {
                    AddressScreen.screen(pending.chain.chainId, pending.request.to)
                }.getOrNull()
            }
            pending.prep.value = TxPrep.Ready(
                intent = intent,
                changes = SimulationChanges.changes(
                    pending.chain, pending.account, pending.request.to,
                    pending.request.value, pending.request.data,
                ),
                screen = screen,
                screenOff = screenOff,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: SendBlockedException) {
            pending.prep.value = TxPrep.Failed(cleanPrepareMessage(e))
        } catch (e: Exception) {
            pending.prep.value = TxPrep.Failed(
                "This transaction could not be prepared. It may revert or " +
                    "the network may be unavailable.",
            )
        }
    }

    private fun cleanPrepareMessage(e: SendBlockedException): String {
        val text = e.message.orEmpty()
        return when {
            "Insufficient balance" in text ->
                "Insufficient balance for this transaction plus network fees."
            "zero address" in text ->
                "The zero address can't receive funds — anything sent there is lost."
            "revert" in text.lowercase() ->
                "This transaction would fail on-chain, so it was not offered for signing."
            else -> "This transaction could not be prepared safely."
        }
    }

    /** Extra ack demanded by the screening verdict (C18). */
    fun screenRequiresAck(prep: TxPrep.Ready): Boolean {
        if (prep.screenOff) return false
        val screen = prep.screen ?: return true
        return screen.level == ScreenLevel.DANGER ||
            screen.level == ScreenLevel.CAUTION ||
            (screen.level == ScreenLevel.UNAVAILABLE &&
                screen.failure == FailureKind.PERMANENT)
    }

    /**
     * UI approve (swipe or tap, one enablement). Step-up
     * challenge propagates as [StepUpRequiredException] with
     * the sheet kept open; every other failure rejects the
     * page request cleanly and closes the sheet.
     */
    fun approveSendTx(pending: SendTxPending) {
        checkNotSettled(pending)
        val prep = pending.prep.value as? TxPrep.Ready
            ?: throw DappError.internal("Transaction is not prepared yet.")
        revalidate(pending)
        requireConnectedAccount(pending.origin, pending.account)
        if (_state.value.chainId != pending.chain.chainId) {
            throw DappError.chainDisconnected()
        }
        host.requireStepUp("dapp-tx", StepUpValue.Unpriceable)
        checkNotSettled(pending)
        val signer = host.signer()
        scope.launch {
            // Re-check inside the launched coroutine: the
            // timeout may settle the request between the
            // tap and this block running, and a settled
            // request must never broadcast.
            if (pending.result.isCompleted) return@launch
            try {
                val hash = sendService.execute(pending.chain, prep.intent, signer)
                pending.result.complete(hash)
            } catch (e: CancellationException) {
                pending.result.completeExceptionally(DappError.internal())
                throw e
            } catch (e: Exception) {
                // N-AT-09: classify like a native Send
                // broadcast failure — after a timeout or an
                // unclassified error it may already have
                // been broadcast, and the user and the site
                // are told exactly that.
                val line = DappBroadcastLine.line(
                    e.message, pending.chain.nativeSymbol,
                )
                notice(line)
                pending.result.completeExceptionally(
                    DappError.internal(line),
                )
            }
        }
    }

    /** UI reject (button, dismiss, back — all the same). */
    fun reject(pending: Pending) {
        // Batch D: dismiss racing a completed approval
        // must not poison the cooldown for a connection
        // the user just granted.
        val settled = when (pending) {
            is ConnectPending -> pending.result.isCompleted
            is SwitchChainPending -> pending.result.isCompleted
            is PersonalSignPending -> pending.result.isCompleted
            is TypedSignPending -> pending.result.isCompleted
            is SendTxPending -> pending.result.isCompleted
        }
        if (settled) return
        rejectCooldownUntil[cooldownKey(pending)] =
            System.currentTimeMillis() + REJECT_COOLDOWN_MS
        if (pending is SendTxPending) pending.prepJob?.cancel()
        completeWithError(pending, DappError.userRejected())
    }

    companion object {
        const val APPROVAL_TIMEOUT_MS = 180_000L
        const val READ_TIMEOUT_MS = 30_000L
        const val REJECT_COOLDOWN_MS = 5_000L
        const val RATE_WINDOW_MS = 10_000L
        const val RATE_MAX = 120
        const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
    }
}
