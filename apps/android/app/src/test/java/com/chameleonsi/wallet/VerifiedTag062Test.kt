package com.chameleonsi.wallet

import com.chameleonsi.wallet.market.MarketTokenCandidate
import com.chameleonsi.wallet.ui.GlobalSearchPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 0.10.62 verified tag: canonical/exact identity only. */
class VerifiedTag062Test {
    private fun candidate(
        contract: String,
        symbol: String = "BONK",
        name: String = "Bonk",
        canonicalRank: Int? = null,
        chainId: Long = -2L,
    ) = MarketTokenCandidate(
        chainId, contract, symbol, name,
        BigDecimal.ONE, null, BigDecimal.TEN,
        canonicalRank = canonicalRank,
    )

    @Test fun canonicalRankIsVerified() {
        assertTrue(GlobalSearchPolicy.isProvenMarketCandidate(
            candidate("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", canonicalRank = 70)))
    }

    @Test fun knownSplMintIsVerified() {
        assertTrue(GlobalSearchPolicy.isProvenMarketCandidate(
            candidate("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263")))
    }

    @Test fun impostorClaimingNameIsNotVerified() {
        assertFalse(GlobalSearchPolicy.isProvenMarketCandidate(
            candidate("11111111111111111111111111111111")))
        assertFalse(GlobalSearchPolicy.isProvenMarketCandidate(
            candidate("0x0000000000000000000000000000000000000001",
                symbol = "PEPE", name = "Pepe", chainId = 1L)))
    }
}
