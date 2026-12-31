package com.chameleonsi.wallet.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

/**
 * Fix1224 P3 (R6): dust top holdings must not hijack the
 * action pills / Send default; real holdings still win;
 * Across-networks order (primary/sortedMembers) unchanged.
 */
class FamilyActionPolicyTest {

    private fun member(
        chainId: Long,
        chainName: String,
        amount: String,
        usd: String?,
    ) = AssetFamily.Member(
        chainId = chainId,
        chainName = chainName,
        symbol = "ETH",
        amount = BigDecimal(amount),
        usdValue = usd?.let { BigDecimal(it) },
        usdPrice = BigDecimal("3000"),
        evm = null,
        nonEvm = null,
        memberKey = "eth-$chainId",
    )

    private fun ethFamily(vararg members: AssetFamily.Member) =
        AssetFamily.Unified(
            symbol = "ETH",
            name = "Ethereum",
            members = members.toList(),
            familyId = "eth",
        )

    @Test
    fun dustAbstractTopActsOnMainnetZero() {
        val group = ethFamily(
            member(2741, "Abstract", "0.000003", "0.01"),
            member(1, "Ethereum", "0", "0"),
        )
        assertEquals(2741L, group.primary.chainId)
        assertEquals(1L, FamilyActionPolicy.actionMember(group).chainId)
    }

    @Test
    fun realAbstractHoldingStillWins() {
        val group = ethFamily(
            member(2741, "Abstract", "0.016", "50"),
            member(1, "Ethereum", "0", "0"),
        )
        assertEquals(2741L, FamilyActionPolicy.actionMember(group).chainId)
    }

    @Test
    fun allZeroActsOnMainnetAndUnpricedHeldIsNotDust() {
        val zero = ethFamily(
            member(2741, "Abstract", "0", "0"),
            member(1, "Ethereum", "0", "0"),
        )
        assertEquals(1L, FamilyActionPolicy.actionMember(zero).chainId)
        val unpriced = ethFamily(
            member(2741, "Abstract", "0.5", null),
            member(1, "Ethereum", "0", "0"),
        )
        assertEquals(2741L, FamilyActionPolicy.actionMember(unpriced).chainId)
    }

    @Test
    fun acrossNetworksOrderUnchangedByActionChoice() {
        val group = ethFamily(
            member(1, "Ethereum", "0", "0"),
            member(2741, "Abstract", "0.000003", "0.01"),
        )
        // Highest-held first in Across-networks, dust or not.
        assertEquals(2741L, group.sortedMembers.first().chainId)
        assertEquals(2741L, group.primary.chainId)
        assertEquals(1L, FamilyActionPolicy.actionMember(group).chainId)
    }
}
