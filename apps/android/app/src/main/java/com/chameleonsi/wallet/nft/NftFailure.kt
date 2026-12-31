package com.chameleonsi.wallet.nft

import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Batch D (0.10.60 remains): typed NFT/OpenSea failure.
 *
 * Before this, every leg failure collapsed to an untyped
 * [IllegalStateException] (gallery race) or a bare
 * failed-leg set (marketplace): the KIND and the provider's
 * retry time were discarded, the UI could only guess from
 * message substrings, and Retry was always offered at once
 * — tapping it during a 429 / mint cooldown just burned
 * more of the same budget that caused the failure.
 *
 * [NftFailure] is the one typed surface: what kind of
 * failure, whether a retry can help at all, and the
 * earliest sensible retry instant ([retryAtMs], epoch ms)
 * when one is known. It carries no host, HTTP code, key
 * material or provider body — nothing here is user copy
 * except through the clean UI mapping, and nothing here
 * is a secret.
 */
enum class NftFailureKind {
    /** Provider said 429; retrying before [NftFailure.retryAtMs]
     *  only extends the limit. */
    RATE_LIMITED,

    /** Instant-key mint is cooling down (persisted deadline). */
    KEY_COOLDOWN,

    /** Key rejected again after the one bounded rotation. */
    KEY_REJECTED,

    /** 403: WAF / rate-limit shaped refusal. Minting cools
     *  down; the working key is never destroyed for it. */
    BLOCKED,

    /** This chain/market cannot be checked here (no route,
     *  unknown slug). Not an error; retry cannot fix it. */
    UNAVAILABLE,

    /** Slug/collection gone (404). Retry cannot fix it. */
    GONE,

    /** Provider 5xx. A later manual retry may work. */
    SERVER,

    /** No answer from the network (DNS/connect/IO). */
    NETWORK,

    /** Leg/chain budget expired with no answer. */
    TIMEOUT,

    /** Answered, but in a shape this app cannot read. */
    BAD_RESPONSE,

    /** Anything else; honest generic, manual retry allowed. */
    UNKNOWN,
}

data class NftFailure(
    val kind: NftFailureKind,
    /** Earliest sensible retry instant (epoch ms), when a
     *  provider/cooldown stated one. Null = no stated time;
     *  a manual retry is allowed whenever [retryable]. */
    val retryAtMs: Long? = null,
) {
    /** Whether any retry can help. UNAVAILABLE/GONE never
     *  clear by retrying, so no Retry is offered for them. */
    val retryable: Boolean
        get() = kind != NftFailureKind.UNAVAILABLE &&
            kind != NftFailureKind.GONE

    /** Kinds where retrying before [retryAtMs] is actively
     *  harmful (burns the limited budget), not just useless. */
    val waitsForRetryAt: Boolean
        get() = kind == NftFailureKind.RATE_LIMITED ||
            kind == NftFailureKind.KEY_COOLDOWN ||
            kind == NftFailureKind.BLOCKED

    /** Whole minutes until retry is sensible, ceil, min 1
     *  while still waiting; null when not waiting. */
    fun retryInMinutes(nowMs: Long): Int? {
        val at = retryAtMs ?: return null
        val wait = at - nowMs
        if (wait <= 0) return null
        return ((wait + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    }

    /** Manual Retry may fire now: never for non-retryable
     *  kinds, never inside a stated rate/cooldown window. */
    fun manualRetryAllowed(nowMs: Long): Boolean {
        if (!retryable) return false
        val at = retryAtMs ?: return true
        return !waitsForRetryAt || nowMs >= at
    }
}

/**
 * Typed failure as an exception, for paths that throw
 * (gallery race, OpenSea JSON read). The message is clean
 * authored copy — no host/code/provider text — and the
 * original failure stays as [cause] for diagnostics and
 * for the existing clean-error classification.
 */
class NftFailureException(
    val failure: NftFailure,
    cause: Throwable? = null,
) : IllegalStateException(cleanMessage(failure.kind), cause) {
    companion object {
        fun cleanMessage(kind: NftFailureKind): String = when (kind) {
            NftFailureKind.RATE_LIMITED,
            NftFailureKind.KEY_COOLDOWN,
            NftFailureKind.BLOCKED,
            -> "Rate limited — retry shortly"
            NftFailureKind.NETWORK, NftFailureKind.TIMEOUT ->
                "Collectibles unreachable — retry."
            NftFailureKind.UNAVAILABLE, NftFailureKind.GONE ->
                "Collectibles aren't available here yet."
            else -> "Collectibles not shown right now. Try again."
        }
    }
}

object NftFailures {
    /** A stated retry delay is honoured but bounded: a
     *  provider asking for hours must not park the gallery
     *  (or the auto-retry) for hours. Same 30 min ceiling
     *  the mint cooldown already used. */
    const val MAX_RETRY_WAIT_MS: Long = 30L * 60 * 1000

    /** Floor for a stated delay, so retryAt is never "now"
     *  for a failure that just happened. */
    const val MIN_RETRY_WAIT_MS: Long = 1_000L

    /** Default wait when 429 states no delay: one minute,
     *  not an instant re-hammer. */
    const val DEFAULT_RATE_LIMIT_WAIT_MS: Long = 60_000L

    /** Bounded auto-retry: at most this many automatic
     *  retries per screen visit, however often a fresh
     *  cooldown replaces the old one. Manual Retry (once
     *  due) is always the user's call. */
    const val MAX_AUTO_RETRIES: Int = 2

    /** retryAt for a stated delay, clamped to the bound. */
    fun retryAtFor(nowMs: Long, statedDelayMs: Long?): Long =
        nowMs + (statedDelayMs ?: DEFAULT_RATE_LIMIT_WAIT_MS)
            .coerceIn(MIN_RETRY_WAIT_MS, MAX_RETRY_WAIT_MS)

    /**
     * Classify any leg failure into the typed surface.
     * Walks the cause chain (legs wrap), reads facts from
     * typed exceptions first and the legacy "HTTP <code>"
     * message shape only as a fallback. [mintCooldownUntilMs]
     * is the service's persisted cooldown, used to date a
     * 403 (which sets that cooldown before throwing).
     */
    fun classify(
        e: Throwable,
        nowMs: Long,
        mintCooldownUntilMs: Long = 0L,
    ): NftFailure {
        var current: Throwable? = e
        var depth = 0
        val seen = java.util.Collections.newSetFromMap(
            java.util.IdentityHashMap<Throwable, Boolean>(),
        )
        while (current != null && depth < 8 && seen.add(current)) {
            when (current) {
                is NftFailureException -> return current.failure
                is NftMintCooldownException -> return NftFailure(
                    NftFailureKind.KEY_COOLDOWN,
                    retryAtMs = current.untilMs
                        .takeIf { it > nowMs }
                        ?.coerceAtMost(nowMs + MAX_RETRY_WAIT_MS),
                )
                is NftShapeException -> return NftFailure(
                    NftFailureKind.BAD_RESPONSE,
                )
                is SocketTimeoutException -> return NftFailure(
                    NftFailureKind.TIMEOUT,
                )
                is IOException -> return NftFailure(
                    NftFailureKind.NETWORK,
                )
            }
            val code = NftService.httpCode(current)
            if (code != null) return fromHttpCode(
                code, (current as? NftHttpException)?.retryAfterMs,
                nowMs, mintCooldownUntilMs,
            )
            if (current is NftUnavailableException) {
                return NftFailure(NftFailureKind.UNAVAILABLE)
            }
            val msg = current.message.orEmpty().lowercase()
            if ("timed out" in msg || "timeout" in msg) {
                return NftFailure(NftFailureKind.TIMEOUT)
            }
            current = current.cause
            depth++
        }
        return NftFailure(NftFailureKind.UNKNOWN)
    }

    fun fromHttpCode(
        code: Int,
        retryAfterMs: Long?,
        nowMs: Long,
        mintCooldownUntilMs: Long = 0L,
    ): NftFailure = when (code) {
        429 -> NftFailure(
            NftFailureKind.RATE_LIMITED,
            retryAtMs = retryAtFor(nowMs, retryAfterMs),
        )
        403 -> NftFailure(
            NftFailureKind.BLOCKED,
            retryAtMs = mintCooldownUntilMs
                .takeIf { it > nowMs }
                ?.coerceAtMost(nowMs + MAX_RETRY_WAIT_MS)
                ?: retryAtFor(nowMs, retryAfterMs),
        )
        401 -> NftFailure(NftFailureKind.KEY_REJECTED)
        400 -> NftFailure(NftFailureKind.UNAVAILABLE)
        404 -> NftFailure(NftFailureKind.GONE)
        in 500..599 -> NftFailure(NftFailureKind.SERVER)
        else -> NftFailure(NftFailureKind.UNKNOWN)
    }

    /**
     * The one failure to surface when several legs failed:
     * a dated wait (rate/cooldown/blocked) wins, earliest
     * retry first — that is when a retry can first help.
     * Otherwise the most specific kind, never whichever
     * leg happened to settle first.
     */
    fun mostActionable(failures: List<NftFailure>): NftFailure? {
        if (failures.isEmpty()) return null
        val dated = failures.filter {
            it.waitsForRetryAt && it.retryAtMs != null
        }
        if (dated.isNotEmpty()) {
            return dated.minByOrNull { it.retryAtMs!! }
        }
        val priority = listOf(
            NftFailureKind.KEY_COOLDOWN,
            NftFailureKind.RATE_LIMITED,
            NftFailureKind.BLOCKED,
            NftFailureKind.KEY_REJECTED,
            NftFailureKind.SERVER,
            NftFailureKind.TIMEOUT,
            NftFailureKind.NETWORK,
            NftFailureKind.BAD_RESPONSE,
            NftFailureKind.UNKNOWN,
            NftFailureKind.GONE,
            NftFailureKind.UNAVAILABLE,
        )
        return failures.minByOrNull { priority.indexOf(it.kind) }
    }

    /**
     * Bounded auto-retry delay: fire once when a stated
     * retryAt arrives, only within the wait bound and only
     * while the per-visit auto-retry budget lasts. Null =
     * no automatic retry (manual Retry stays available
     * once due). A retryAt already past needs no timer —
     * the manual affordance is already live.
     */
    fun autoRetryDelayMs(
        failure: NftFailure,
        nowMs: Long,
        autoRetriesUsed: Int,
    ): Long? {
        if (!failure.retryable) return null
        if (autoRetriesUsed >= MAX_AUTO_RETRIES) return null
        val at = failure.retryAtMs ?: return null
        val wait = at - nowMs
        if (wait <= 0 || wait > MAX_RETRY_WAIT_MS) return null
        return wait
    }
}
