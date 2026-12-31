package com.chameleonsi.wallet.ui

import java.math.BigDecimal

/**
 * Fix1224 P3 (R6): which family member Send/Swap/chart act on.
 *
 * [AssetFamily.Unified.primary] is the highest-held member and
 * stays untouched (Across-networks order, price source). But a
 * dust top holding (< $1, e.g. 0.000003 ETH on Abstract = 51%
 * of a $0.01 family total) must not hijack the action pills or
 * the Send default when a canonical member exists — actions go
 * to the canonical member (Ethereum mainnet for ETH), even at
 * zero balance (the host synthesises its zero row). A real
 * holding ($50 on Abstract) still wins, and an unpriced held
 * top is never dust: unknown value never demotes real money.
 */
object FamilyActionPolicy {

    val DUST_USD: BigDecimal = BigDecimal.ONE

    fun isDust(member: AssetFamily.Member): Boolean =
        member.held && member.usdValue != null && member.usdValue < DUST_USD

    fun actionMember(group: AssetFamily.Unified): AssetFamily.Member {
        val top = group.primary
        if (!isDust(top)) return top
        val canonical = group.sortedMembers.filter {
            it.variant == AssetFamily.Variant.CANONICAL
        }
        if (canonical.isEmpty()) return top
        // Canonical ranking: Ethereum mainnet first (the ETH /
        // stablecoin / registry-token home chain), then the
        // non-EVM native member (BTC/SOL families), then a
        // known member over an unchecked one, present over
        // absent. Never invent a member: every candidate is a
        // real family member, absent ones synthesised by the
        // host as zero rows.
        val sortedIndex = group.sortedMembers.withIndex()
            .associate { (index, member) -> member.memberKey to index }
        return canonical.minWithOrNull(
            compareBy<AssetFamily.Member> { if (it.chainId == 1L) 0 else 1 }
                .thenBy {
                    val def = AssetFamily.defFor(it)
                    if (def != null && !def.isEvm && def.nonEvmKind != "SPL") 0 else 1
                }
                .thenBy { if (it.known) 0 else 1 }
                .thenBy { if (it.present) 0 else 1 }
                .thenBy { sortedIndex[it.memberKey] ?: Int.MAX_VALUE },
        ) ?: top
    }
}
