package com.chameleonsi.wallet.dapp

import com.chameleonsi.wallet.chains.Hex
import com.chameleonsi.wallet.send.SendErrorKind
import com.chameleonsi.wallet.send.SendErrorPresentation
import com.chameleonsi.wallet.send.SimulationChanges
import com.chameleonsi.wallet.send.Signer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.math.BigInteger

/**
 * CONNECT3H: message-signing digests and the risk decoding
 * the approval sheets render. Signing itself always goes
 * through the wallet's existing [Signer] funnel
 * (WalletViewModel.currentSigner: watch refusal + device
 * trust + vault-unlocked seed) — this file only prepares the
 * exact 32-byte hash and normalises the signature's v.
 */
object DappSigning {

    /** EIP-191 personal_sign digest. */
    fun personalSignDigest(message: ByteArray): ByteArray {
        val prefix = "\u0019Ethereum Signed Message:\n${message.size}"
            .toByteArray(Charsets.UTF_8)
        return Eip712.keccak(prefix + message)
    }

    /**
     * Signs [hash] and returns 0x r||s||v with v in {27,28}
     * (the form personal_sign / typed-data verifiers expect;
     * WalletCore may return yParity 0/1).
     */
    fun signHashHex(signer: Signer, hash: ByteArray): String {
        require(hash.size == 32) { "hash must be 32 bytes" }
        val signature = signer.signHash(hash)
        require(signature.size == 65) { "signature must be 65 bytes" }
        val out = signature.copyOf()
        val v = out[64].toInt() and 0xff
        out[64] = when (v) {
            0, 1 -> (v + 27).toByte()
            27, 28 -> v.toByte()
            else -> throw IllegalStateException("unexpected signature v")
        }
        return Hex.bytesToHex(out)
    }

    /** Human-readable message text when it is printable
     *  UTF-8; null when the sheet must show hex + warning. */
    fun readableMessage(message: ByteArray): String? {
        val text = runCatching {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(message)).toString()
        }.getOrNull() ?: return null
        if (text.isEmpty()) return ""
        val printable = text.all { ch ->
            !ch.isISOControl() || ch == '\n' || ch == '\r' || ch == '\t'
        }
        return if (printable) text else null
    }
}

/** One named danger the sheet must surface + acknowledge. */
data class DappRisk(val title: String, val detail: String, val requiresAck: Boolean)

object DappRiskPolicy {
    private val UINT256_MAX = BigInteger.ONE.shiftLeft(256) - BigInteger.ONE
    private val UINT160_MAX = BigInteger.ONE.shiftLeft(160) - BigInteger.ONE

    // setApprovalForAll(address,bool)
    private const val SELECTOR_SET_APPROVAL_FOR_ALL = "a22cb465"
    // Permit2 approve(address token,address spender,uint160 amount,uint48 expiration)
    private const val SELECTOR_PERMIT2_APPROVE = "87517c45"

    /**
     * Transaction risks decoded from the exact calldata being
     * signed (reusing SimulationChanges' ERC-20 decode):
     * unlimited ERC-20 allowance, approval-for-all over a
     * collection, Permit2 max allowance, and the generic
     * unknown-contract-call caution.
     */
    fun txRisks(to: String, value: BigInteger, data: ByteArray): List<DappRisk> {
        val risks = mutableListOf<DappRisk>()
        when (val decoded = SimulationChanges.decode(data)) {
            is SimulationChanges.DecodedCall.Approve -> {
                if (decoded.unlimited && decoded.amount.signum() > 0) {
                    risks += DappRisk(
                        "Unlimited token approval",
                        "This lets ${short(decoded.spender)} spend ALL of this " +
                            "token from your account, now and in future, until " +
                            "you revoke it.",
                        requiresAck = true,
                    )
                } else if (decoded.amount.signum() > 0) {
                    risks += DappRisk(
                        "Token approval",
                        "This lets ${short(decoded.spender)} spend up to the " +
                            "approved amount of this token from your account.",
                        requiresAck = false,
                    )
                }
            }
            else -> Unit
        }
        if (data.size >= 68) {
            val selector = Hex.bytesToHex(data.copyOfRange(0, 4))
                .removePrefix("0x").lowercase()
            if (selector == SELECTOR_SET_APPROVAL_FOR_ALL) {
                val operator = addressWord(data, 0)
                val approved = uintWord(data, 1).signum() != 0
                if (approved) {
                    risks += DappRisk(
                        "Approval for all collectibles",
                        "This lets ${short(operator)} transfer ALL collectibles " +
                            "in this collection from your account until you revoke it.",
                        requiresAck = true,
                    )
                }
            }
            if (selector == SELECTOR_PERMIT2_APPROVE && data.size >= 132) {
                val spender = addressWord(data, 1)
                val amount = uintWord(data, 2)
                if (amount == UINT160_MAX) {
                    risks += DappRisk(
                        "Unlimited Permit2 approval",
                        "This lets ${short(spender)} spend ALL of this token " +
                            "through Permit2 until the approval expires or is revoked.",
                        requiresAck = true,
                    )
                }
            }
        }
        if (data.isNotEmpty() && SimulationChanges.decode(data) is SimulationChanges.DecodedCall.Unknown) {
            risks += DappRisk(
                "Contract call",
                "This calls a contract function the wallet cannot decode. " +
                    "Only continue if you trust ${short(to)} and this site.",
                requiresAck = true,
            )
        }
        if (value.signum() > 0 && data.isNotEmpty()) {
            risks += DappRisk(
                "Native coin attached",
                "This contract call also sends native coin from your account.",
                requiresAck = false,
            )
        }
        return risks
    }

    // Permit2's canonical deployment (same address on the
    // chains Permit2 serves).
    const val PERMIT2_ADDRESS: String =
        "0x000000000022D473030F116dDEE9F6B43aC78BA3"

    /** N-AT-06: sheet size limits — beyond these the
     *  request is blocked, never shown truncated. */
    const val MAX_TYPED_DATA_FIELDS: Int = 500
    const val MAX_TYPED_DATA_CHARS: Int = 60_000

    /** True when [typeName] declares [field] — only
     *  declared fields are signed, so only they may be
     *  shown or drive a risk banner (N-AT-06). */
    private fun declared(
        typed: Eip712.TypedData,
        typeName: String,
        field: String,
    ): Boolean = typed.types[typeName]?.any { it.name == field } == true

    private fun declaredText(
        typed: Eip712.TypedData,
        typeName: String,
        obj: JsonObject,
        field: String,
    ): String? = if (declared(typed, typeName, field)) {
        (obj[field] as? JsonPrimitive)?.contentOrNull
    } else {
        null
    }

    /**
     * Typed-data risks: EIP-2612 Permit, Permit2
     * PermitSingle/PermitBatch and Permit2 transfer
     * signatures (N-AT-07), especially unlimited amounts.
     * A signature here can move tokens without any further
     * transaction from you — the sheet says so. Every value
     * read here comes from a field the type declares:
     * unsigned extra keys in the message must not invent
     * (or hide) a grant (N-AT-06).
     */
    fun typedDataRisks(typed: Eip712.TypedData, connectedChainId: Long? = null): List<DappRisk> {
        val risks = mutableListOf<DappRisk>()
        val message = typed.message
        val primary = typed.primaryType
        // Replay shape: no declared domain chainId means the
        // signature may be valid on other networks too.
        val domainChain = if (declared(typed, "EIP712Domain", "chainId")) {
            Eip712.domainChainId(typed)
        } else {
            null
        }
        if (domainChain == null) {
            risks += DappRisk(
                "No network in domain",
                "This typed data does not name a network, so the signature " +
                    "may be replayable on other networks.",
                requiresAck = true,
            )
        }
        // Far-future permit deadlines (declared field only).
        val deadline = declaredText(typed, primary, message, "deadline")
            ?.let { Eip712.parseInteger(it) }
        if (deadline != null && deadline > java.math.BigInteger.valueOf(
                System.currentTimeMillis() / 1000 + 30L * 24 * 3600,
            )
        ) {
            risks += DappRisk(
                "Long-lived permit",
                "This permit stays valid for more than 30 days.",
                requiresAck = false,
            )
        }
        fun text(typeName: String, obj: JsonObject, name: String): String? =
            declaredText(typed, typeName, obj, name)
        fun amount(typeName: String, obj: JsonObject, name: String): BigInteger? =
            text(typeName, obj, name)?.let { Eip712.parseInteger(it) }

        // Permit2 transfer shapes share the permitted
        // TokenPermissions leg(s): token + raw amount.
        fun permit2TransferRisk(batch: Boolean): DappRisk {
            val spender = text(primary, message, "spender") ?: "the spender"
            val legs: List<JsonObject> = if (batch) {
                (message["permitted"] as? JsonArray)
                    ?.mapNotNull { it as? JsonObject } ?: emptyList()
            } else {
                listOfNotNull(message["permitted"] as? JsonObject)
            }
            val described = legs.map { leg ->
                val token = text("TokenPermissions", leg, "token")
                val raw = text("TokenPermissions", leg, "amount")
                when {
                    token != null && raw != null ->
                        "$raw (raw amount) of token ${short(token)}"
                    token != null -> "token ${short(token)}"
                    else -> "the listed token"
                }
            }
            val what = if (described.isEmpty()) {
                "the listed token amount(s)"
            } else {
                described.joinToString("; ")
            }
            return DappRisk(
                "Permit2 token grant",
                "Signing lets ${short(spender)} transfer $what " +
                    "from your account through Permit2, with no further " +
                    "transaction from you.",
                requiresAck = true,
            )
        }

        when (primary) {
            "Permit" -> {
                val spender = text(primary, message, "spender") ?: "the spender"
                val value = amount(primary, message, "value")
                if (value == UINT256_MAX) {
                    risks += DappRisk(
                        "Unlimited token permit",
                        "Signing lets ${short(spender)} spend ALL of this token " +
                            "from your account. No further transaction from you " +
                            "is needed.",
                        requiresAck = true,
                    )
                } else {
                    risks += DappRisk(
                        "Token permit",
                        "Signing lets ${short(spender)} spend tokens from your " +
                            "account up to the permitted amount, with no further " +
                            "transaction from you.",
                        requiresAck = true,
                    )
                }
            }
            "PermitSingle", "PermitBatch" -> {
                val spender = text(primary, message, "spender") ?: "the spender"
                val details = when (primary) {
                    "PermitSingle" -> listOfNotNull(message["details"] as? JsonObject)
                    else -> (message["details"] as? JsonArray)
                        ?.mapNotNull { it as? JsonObject } ?: emptyList()
                }
                val unlimited = details.any {
                    amount("PermitDetails", it, "amount") == UINT160_MAX
                }
                risks += DappRisk(
                    if (unlimited) "Unlimited Permit2 grant" else "Permit2 grant",
                    "Signing lets ${short(spender)} spend " +
                        (if (unlimited) "ALL of the listed token(s) " else "the listed token amount(s) ") +
                        "from your account through Permit2, with no further " +
                        "transaction from you.",
                    requiresAck = true,
                )
            }
            // N-AT-07: Permit2 transfer signatures are token
            // grants too — flagged and ticked like permits.
            "PermitTransferFrom", "PermitWitnessTransferFrom" ->
                risks += permit2TransferRisk(batch = false)
            "PermitBatchTransferFrom", "PermitBatchWitnessTransferFrom" ->
                risks += permit2TransferRisk(batch = true)
            else -> {
                // N-AT-07: an unrecognised type verified by
                // the Permit2 contract is still a Permit2
                // authorisation — it needs the tick.
                val verifying = declaredText(
                    typed, "EIP712Domain", typed.domain, "verifyingContract",
                )
                if (verifying.equals(PERMIT2_ADDRESS, ignoreCase = true)) {
                    risks += DappRisk(
                        "Permit2 token grant",
                        "This signature is verified by Permit2 and can let " +
                            "a spender move tokens from your account, with no " +
                            "further transaction from you.",
                        requiresAck = true,
                    )
                } else {
                    // Generic caution: any typed signature can
                    // be an off-chain authorisation.
                    risks += DappRisk(
                        "Off-chain signature",
                        "This signature can authorise actions off-chain. Only sign " +
                            "if you understand what this site will do with it.",
                        requiresAck = false,
                    )
                }
            }
        }
        return risks
    }

    /**
     * N-AT-06: the domain rows the sheet shows — declared
     * EIP712Domain fields present in the domain, in
     * declared order, values in full (the salt included
     * when it is signed). Unsigned domain keys never show.
     */
    fun typedDataDomainLines(
        typed: Eip712.TypedData,
    ): List<Pair<String, String>> {
        val labels = mapOf(
            "name" to "Domain",
            "version" to "Domain version",
            "chainId" to "Domain network",
            "verifyingContract" to "Verifying contract",
            "salt" to "Domain salt",
        )
        return typed.types["EIP712Domain"].orEmpty().mapNotNull { field ->
            val value = (typed.domain[field.name] as? JsonPrimitive)
                ?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            (labels[field.name] ?: field.name) to value
        }
    }

    /**
     * N-AT-06: every declared signed field of the message,
     * flattened, values in full — no line cap, no depth
     * cut, no character truncation, and no unsigned extra
     * keys. Null when the request is too large to show
     * whole (more than [MAX_TYPED_DATA_FIELDS] fields or
     * [MAX_TYPED_DATA_CHARS] characters): the caller blocks
     * it instead of showing a truncated sheet.
     */
    fun typedDataLines(typed: Eip712.TypedData): List<Pair<String, String>>? {
        val lines = mutableListOf<Pair<String, String>>()
        var chars = 0
        var tooLarge = false

        fun addLine(name: String, value: String) {
            if (tooLarge) return
            chars += name.length + value.length
            if (lines.size >= MAX_TYPED_DATA_FIELDS ||
                chars > MAX_TYPED_DATA_CHARS
            ) {
                tooLarge = true
                return
            }
            lines += name to value
        }

        fun walkValue(prefix: String, type: String, value: kotlinx.serialization.json.JsonElement) {
            if (tooLarge) return
            if (type.endsWith("]")) {
                val elementType = type.substringBeforeLast('[')
                val array = value as? JsonArray
                if (array == null) {
                    addLine(prefix, "—")
                    return
                }
                if (array.isEmpty()) {
                    addLine(prefix, "(empty)")
                    return
                }
                array.forEachIndexed { index, element ->
                    walkValue("$prefix[$index]", elementType, element)
                }
                return
            }
            val fields = typed.types[type]
            if (fields != null) {
                val obj = value as? JsonObject
                if (obj == null) {
                    addLine(prefix, "—")
                    return
                }
                for (field in fields) {
                    val fieldValue = obj[field.name] ?: continue
                    walkValue(
                        if (prefix.isEmpty()) field.name else "$prefix.${field.name}",
                        field.type,
                        fieldValue,
                    )
                }
                return
            }
            val primitive = value as? JsonPrimitive
            addLine(prefix, primitive?.contentOrNull ?: "—")
        }

        walkValue("", typed.primaryType, typed.message)
        return if (tooLarge) null else lines
    }

    private fun addressWord(data: ByteArray, index: Int): String {
        val start = 4 + index * 32 + 12
        return Hex.bytesToHex(data.copyOfRange(start, start + 20))
    }

    private fun uintWord(data: ByteArray, index: Int): BigInteger {
        val start = 4 + index * 32
        return BigInteger(1, data.copyOfRange(start, start + 32))
    }

    fun short(address: String): String =
        if (address.length > 18) "${address.take(10)}…${address.takeLast(8)}" else address
}

/**
 * EIP-4361 Sign-In with Ethereum validation (audit C20): a
 * SIWE-shaped message must name THIS origin's host, THIS
 * account and THIS chain, and must not be expired. A
 * mismatch is blocked, never merely warned — a login
 * signature for another site is the phishing payload itself.
 */
object SiwePolicy {
    data class Parsed(
        val domain: String,
        val address: String,
        val chainId: Long?,
        val expirationTime: String?,
    )

    private val HEADER = Regex(
        "^([^\\s]+) wants you to sign in with your Ethereum account:\\s*$",
    )

    /** Null when the text is not SIWE-shaped at all. */
    fun parse(text: String): Parsed? {
        val lines = text.lines()
        if (lines.size < 2) return null
        val match = HEADER.matchEntire(lines[0].trim()) ?: return null
        val domain = match.groupValues[1]
        val address = lines[1].trim()
        var chainId: Long? = null
        var expiration: String? = null
        for (line in lines.drop(2)) {
            val trimmed = line.trim()
            when {
                trimmed.startsWith("Chain ID:") ->
                    chainId = trimmed.removePrefix("Chain ID:").trim().toLongOrNull()
                trimmed.startsWith("Expiration Time:") ->
                    expiration = trimmed.removePrefix("Expiration Time:").trim()
            }
        }
        return Parsed(domain, address, chainId, expiration)
    }

    /**
     * Returns a plain block reason, or null when the SIWE
     * message matches origin/account/chain and is unexpired.
     * [nowEpochSeconds] is injected for tests. The domain
     * is an authority (host[:port]): the port is compared
     * too, with the https default (443) normalised, so
     * `example.com`, `example.com:443` match an https
     * origin on 443 and nothing else does. [originPort]
     * defaults to that https default for callers that
     * only know the host.
     */
    fun blockReason(
        parsed: Parsed,
        originHost: String,
        account: String,
        chainId: Long,
        nowEpochSeconds: Long,
        originPort: Int = 443,
    ): String? {
        val authority = parseAuthority(parsed.domain)
        val originDisplay =
            if (originPort == 443) originHost else "$originHost:$originPort"
        if (authority == null ||
            authority.first != originHost.lowercase().trimEnd('.') ||
            authority.second != originPort
        ) {
            return "This sign-in message names ${parsed.domain}, not $originDisplay. " +
                "It was blocked."
        }
        if (!parsed.address.equals(account, ignoreCase = true)) {
            return "This sign-in message names a different account. It was blocked."
        }
        if (parsed.chainId != null && parsed.chainId != chainId) {
            return "This sign-in message names a different network. It was blocked."
        }
        val expiry = parsed.expirationTime?.let { parseIsoEpoch(it) }
        if (parsed.expirationTime != null && expiry == null) {
            return "This sign-in message has an unreadable expiry. It was blocked."
        }
        if (expiry != null && expiry < nowEpochSeconds) {
            return "This sign-in message has expired. It was blocked."
        }
        return null
    }

    /** `host[:port]` / `[ipv6][:port]` → (host, port),
     *  port defaulting to 443; null on anything else
     *  (userinfo, path, bad/out-of-range port). */
    private fun parseAuthority(domain: String): Pair<String, Int>? {
        val text = domain.trim().lowercase()
        if (text.isEmpty() || '@' in text || '/' in text) return null
        val host: String
        val portText: String?
        if (text.startsWith("[")) {
            val close = text.indexOf(']')
            if (close < 0) return null
            host = text.substring(1, close)
            val rest = text.substring(close + 1)
            portText = when {
                rest.isEmpty() -> null
                rest.startsWith(":") -> rest.substring(1)
                else -> return null
            }
        } else {
            val colon = text.lastIndexOf(':')
            if (colon < 0) {
                host = text
                portText = null
            } else {
                // An unbracketed second colon is not a
                // host:port authority.
                if (text.indexOf(':') != colon) return null
                host = text.substring(0, colon)
                portText = text.substring(colon + 1)
            }
        }
        val cleanHost = host.trimEnd('.')
        if (cleanHost.isEmpty()) return null
        val port = if (portText == null) {
            443
        } else {
            portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        }
        return cleanHost to port
    }

    private fun parseIsoEpoch(text: String): Long? = runCatching {
        java.time.Instant.parse(text).epochSecond
    }.getOrNull() ?: runCatching {
        java.time.OffsetDateTime.parse(text).toEpochSecond()
    }.getOrNull()
}


/**
 * N-AT-09: the line for a failed dApp send, classified
 * exactly as a native Send broadcast failure
 * ([SendErrorPresentation.kindOf]): insufficient funds,
 * a node-reported revert and the wallet's own refusals
 * keep their specific wording; a timeout, "already
 * known" or anything unclassified says it may have been
 * sent — never that nothing was signed for broadcast.
 * Plain text because both the user notice and the site's
 * error carry it.
 */
object DappBroadcastLine {
    fun line(raw: String?, nativeSymbol: String): String =
        when (SendErrorPresentation.kindOf(raw)) {
            SendErrorKind.INSUFFICIENT_FUNDS ->
                "Not enough $nativeSymbol to cover the amount " +
                    "plus the network fee."
            SendErrorKind.REVERTED ->
                "The network refused this transaction — it would revert."
            SendErrorKind.REFUSED -> raw?.trim().orEmpty()
            SendErrorKind.UNREACHABLE, SendErrorKind.UNKNOWN ->
                "It may have been sent — check Activity before retrying."
        }
}

/**
 * N-AT-10: the dApp sheet's "Network fee (up to)" total —
 * gas ceiling plus the known OP-stack L1 fee. An unknown
 * L1 fee (null) is labelled, never silently zero.
 */
object DappFeeLine {
    fun total(
        gasLimit: BigInteger,
        maxFeePerGas: BigInteger,
        l1Fee: BigInteger?,
    ): BigInteger = gasLimit * maxFeePerGas + (l1Fee ?: BigInteger.ZERO)

    fun suffix(l1Fee: BigInteger?): String =
        if (l1Fee == null) " + L1 fee (unknown)" else ""
}
