package com.chameleonsi.wallet.ui

import java.math.BigDecimal

/**
 * FIX-ALL Batch A (BH-307/610/707/805, BH-009/023/313,
 * BH-608): the ONE completeness decision behind the Home
 * hero total, so every load path labels the figure the
 * same way.
 *
 * Root causes this replaces (bughunt6h W5e): the hero was
 * a live sum of two independently-landing legs with no
 * "leg not loaded yet" state, so every partial publish
 * ($0.01 on unlock, the $1,908 -> $2,582 staircase) was
 * presented as the total; unknown non-EVM balances were
 * invisible to the unpriced count, so ~$2,440 could be
 * absent under a "1 unpriced" caption; and the ≥ /
 * "Priced subtotal" honesty appeared or vanished by load
 * path (BH-610).
 *
 * Rules:
 * - A derived account whose non-EVM leg has not landed
 *   yet (no entries) is INCOMPLETE — the EVM subtotal is
 *   a floor, never the total. A watch account has no
 *   non-EVM leg by design, so empty is complete there.
 * - An entry whose balance could not be read
 *   (balanceKnown = false) is incomplete, counted as
 *   unknown — never as "unpriced" (Batch D: offline
 *   zero vault read "25 unpriced" for 25 unread legs).
 * - Incomplete => the caption says "Priced subtotal"
 *   (no ≥ on figures, spec 23 Dec), on every path.
 * - FIX1224 R8: while incomplete, the last SETTLED total
 *   for the SAME account (persisted, SettledTotalStore)
 *   is held at any relation to the partial sum, with an
 *   as-of caption; with no seed the hero is —, never a
 *   partial sum plain.
 * - Freshness older than [STALE_MILLIS] is stale and
 *   must say so; it never presents as live (BH-707/805).
 */
object HomeTotalPolicy {

    /** Older than this, "Updated HH:mm" alone is a lie by omission. */
    const val STALE_MILLIS: Long = 5L * 60_000L

    /** A refresh is due on entering Home past this age. */
    const val REFRESH_DUE_MILLIS: Long = 2L * 60_000L

    data class Completeness(
        /** True when some leg/holding is missing from the sum. */
        val incomplete: Boolean,
        /**
         * Nonzero holdings with no price — the caption's
         * "N unpriced" count, and nothing else. Batch D
         * (25 Dec 2026): unknown-balance entries used to
         * count here too, so an offline zero vault read
         * "Priced subtotal · 25 unpriced" — 25 unread
         * non-EVM legs dressed as 25 unpriced holdings.
         * Unread is not unpriced; it is [unknownCount].
         */
        val missingCount: Int,
        /** The non-EVM leg has not landed for a derived account. */
        val nonEvmPending: Boolean,
        /** Entries whose balance could not be read at all.
         *  They make the total incomplete (held/as-of)
         *  without inflating the unpriced count. */
        val unknownCount: Int = 0,
    )

    fun completeness(
        watching: Boolean,
        nonEvm: List<WalletViewModel.NonEvmUi>,
        evmUnpricedNonzero: Int,
    ): Completeness {
        val pending = !watching && nonEvm.isEmpty()
        val unknown = nonEvm.count { entry -> !entry.balanceKnown }
        val unpricedNonEvm = nonEvm.count { entry ->
            entry.balanceKnown &&
                entry.balanceRaw.signum() > 0 && entry.usdValue == null
        }
        val missing = evmUnpricedNonzero + unpricedNonEvm
        return Completeness(
            incomplete = pending || missing > 0 || unknown > 0,
            missingCount = missing,
            nonEvmPending = pending,
            unknownCount = unknown,
        )
    }

    /**
     * FIX1224 R8 (24 Dec): the figure to display. Complete
     * replaces the hold; incomplete holds the last settled
     * figure at ANY relation to the partial sum — the old
     * partial-above-held branch recreated the staircase
     * upward ($0.01 -> $1,908 -> $2,618 plain, reproduced
     * live Wave 0). Incomplete with no settled seed is
     * null: the hero renders —/skeleton, never a partial
     * sum plain. Combined null holds the seed likewise.
     */
    fun displayTotal(
        combined: BigDecimal?,
        incomplete: Boolean,
        lastComplete: BigDecimal?,
    ): BigDecimal? = when {
        combined == null -> lastComplete
        !incomplete -> combined
        else -> lastComplete
    }

    /**
     * FIX1224 R8 settle edge (24 Dec), replacing the old
     * level-check `recordSettled(combined, refreshing,
     * refreshFailed)`: both flags initialise false, so a
     * partial sum in the initial-false window recorded as
     * settled. Recording is now an EDGE the ViewModel arms
     * on a refreshAll claim and this predicate judges:
     * armed + jobs drained + owner still current + not
     * failed + EVM leg landed + non-EVM leg landed (or
     * watching, where there is no leg by design) + not
     * leg-pending + combined present. Initial-false,
     * mid-refresh, failed and leg-pending all refuse;
     * incomplete-but-settled (a permanent unpriced holding,
     * legs landed — VH-646) still records the floor.
     * Price-tick republishes cannot record: the caller
     * disarms on record until the next refreshAll claim.
     */
    data class SettleEdge(
        val armed: Boolean,
        val jobsDrained: Boolean,
        val ownerCurrent: Boolean,
        val refreshFailed: Boolean,
        val evmLanded: Boolean,
        val nonEvmLandedOrWatching: Boolean,
        val nonEvmPending: Boolean,
        val combined: BigDecimal?,
    )

    /** The figure worth persisting as settled, or null. */
    fun settleRecord(edge: SettleEdge): BigDecimal? =
        if (
            edge.armed && edge.jobsDrained && edge.ownerCurrent &&
            !edge.refreshFailed && edge.evmLanded &&
            edge.nonEvmLandedOrWatching && !edge.nonEvmPending &&
            edge.combined != null
        ) {
            edge.combined
        } else {
            null
        }

    /**
     * Held honesty tail for the hero caption (R2 + R8):
     * `Priced subtotal · N unpriced · as of HH:mm`. The
     * caller shortens the label (drops the `Balance · `
     * prefix) before this tail is ever dropped, so the
     * count and the as-of survive 360dp (C4). Masked
     * balances suppress count AND as-of: the caption
     * falls back to the generic form and leaks neither
     * the settled figure's existence nor its age.
     */
    fun heldCaption(
        caption: String,
        heldAtMillis: Long?,
        hideBalances: Boolean,
    ): String = if (heldAtMillis != null && !hideBalances) {
        "$caption · as of ${HeroPolicy.clockTime(heldAtMillis)}"
    } else {
        caption
    }

    /** True when [displayed] is the held last-complete figure. */
    fun isHeld(
        combined: BigDecimal?,
        displayed: BigDecimal?,
        incomplete: Boolean,
    ): Boolean = incomplete && displayed != null && displayed != combined

    /** Spec 23 Dec: no ≥ on price numbers. Incompleteness is
     *  carried by the caption + Data details one tap away. */
    fun floorPrefix(incomplete: Boolean, held: Boolean): String = ""

    fun isStale(lastSuccessAtMillis: Long?, nowMillis: Long): Boolean =
        lastSuccessAtMillis != null &&
            (nowMillis < lastSuccessAtMillis ||
                nowMillis - lastSuccessAtMillis > STALE_MILLIS)

    /** Entering Home with no success yet, or an old one, refreshes. */
    fun refreshDue(lastSuccessAtMillis: Long?, nowMillis: Long): Boolean =
        lastSuccessAtMillis == null ||
            nowMillis < lastSuccessAtMillis ||
            nowMillis - lastSuccessAtMillis > REFRESH_DUE_MILLIS

    /**
     * BH-608: a unified row's subtitle always has the same
     * anatomy — price (or the honest dash when no price
     * landed) then chain count. FIX1224 R1 (24 Dec)
     * reverts the anatomy identity-first order (VH-102)
     * to ChameleonSI's pre-anatomy price-first preference on
     * every Home row species; the one-line ellipsis may
     * now eat the chain tail — accepted trade, his call.
     */
    fun rowMetadata(priceText: String?, chainCountText: String): String =
        "${priceText ?: "—"} · $chainCountText"
}
