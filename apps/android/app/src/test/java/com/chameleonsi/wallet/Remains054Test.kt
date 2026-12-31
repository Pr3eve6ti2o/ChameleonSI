package com.chameleonsi.wallet

import com.chameleonsi.wallet.prices.PriceService
import com.chameleonsi.wallet.ui.RecipientShapePolicy
import com.chameleonsi.wallet.ui.StaleBannerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 26 Dec 2026 remains batch (0.10.54): the four 0.10.53 FAILs. */
class Remains054Test {

    @Test
    fun extraWrappedNativeBandAppliesAtAnyCandidateCount() {
        // CELO live FAIL: home 0.0508 vs hero 0.0443 with a
        // >=3-candidate cluster — 0.10.53's band sat behind
        // the cluster shortcut and never ran.
        val settled = PriceService.corroboratedPrice(
            BigDecimal("0.0508"), 5, BigDecimal("0.0443"),
            extraWrappedNative = true,
        )
        assertEquals(0, BigDecimal("0.0443").compareTo(settled))
        // Within band at cluster size: Dex figure stands.
        val kept = PriceService.corroboratedPrice(
            BigDecimal("0.0450"), 5, BigDecimal("0.0443"),
            extraWrappedNative = true,
        )
        assertEquals(0, BigDecimal("0.0450").compareTo(kept))
        // No reference + real cluster: cluster stands.
        val noRef = PriceService.corroboratedPrice(
            BigDecimal("0.0508"), 5, null,
            extraWrappedNative = true,
        )
        assertEquals(0, BigDecimal("0.0508").compareTo(noRef))
        // Registry token cluster is untouched by the band.
        val registry = PriceService.corroboratedPrice(
            BigDecimal("0.0508"), 5, BigDecimal("0.0443"),
            extraWrappedNative = false,
        )
        assertEquals(0, BigDecimal("0.0508").compareTo(registry))
    }

    @Test
    fun heroSettlesOntoRowFigureForExtraWrappedNative() {
        // CELO chain 42220 native: hero raw pool 0.0443,
        // row settled 0.0508 is >5% away in the other
        // direction — one figure per identity.
        val settled = PriceService.heroSettledPrice(
            42220L, null, BigDecimal("0.0443"), BigDecimal("0.0508"),
        )
        assertEquals(0, BigDecimal("0.0508").compareTo(settled))
        // Within band: hero print stands.
        val kept = PriceService.heroSettledPrice(
            42220L, null, BigDecimal("0.0495"), BigDecimal("0.0508"),
        )
        assertEquals(0, BigDecimal("0.0495").compareTo(kept))
        // Registry token on another chain: untouched.
        val other = PriceService.heroSettledPrice(
            1L, "0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48",
            BigDecimal("0.90"), BigDecimal("1.00"),
        )
        assertEquals(0, BigDecimal("0.90").compareTo(other))
    }

    @Test
    fun plainRecipientDiagnosesOnceFinished() {
        // Mid-typing bare label: un-scolded (could gain .eth).
        assertEquals(
            RecipientShapePolicy.Diagnosis.NONE,
            RecipientShapePolicy.diagnosis("not-an-address", amountAboveZero = false),
        )
        // Finished entry (blur/Done/keyboard-hide latch feeds
        // amountAboveZero): named invalid before any amount.
        assertEquals(
            RecipientShapePolicy.Diagnosis.INVALID,
            RecipientShapePolicy.diagnosis("not-an-address", amountAboveZero = true),
        )
        // A real name stays valid when finished.
        assertEquals(
            RecipientShapePolicy.Diagnosis.NONE,
            RecipientShapePolicy.diagnosis("vitalik.eth", amountAboveZero = true),
        )
    }

    @Test
    fun connectivityLostLatchesNeutralForZeroHoldings() {
        // Airplane on Home, zero holdings, figures displayed:
        // neutral banner at once, no refresh needed.
        val lost = StaleBannerPolicy.onConnectivityLost(
            hasDisplayedPrices = true,
            hasUnpricedNonzero = false,
            cautionAlreadyLatched = false,
        )
        assertFalse(lost.caution)
        assertTrue(lost.neutral)
        // Nonzero unpriced: caution wins, never neutral.
        val caution = StaleBannerPolicy.onConnectivityLost(
            hasDisplayedPrices = true,
            hasUnpricedNonzero = true,
            cautionAlreadyLatched = false,
        )
        assertTrue(caution.caution)
        assertFalse(caution.neutral)
        // Nothing displayed yet: no banner claim.
        val blank = StaleBannerPolicy.onConnectivityLost(
            hasDisplayedPrices = false,
            hasUnpricedNonzero = false,
            cautionAlreadyLatched = false,
        )
        assertFalse(blank.caution)
        assertFalse(blank.neutral)
    }

    @Test
    fun priceFetchFailureNeutralEvenWhenMergedEmpty() {
        val decision = StaleBannerPolicy.onPriceFetchFailed(
            cautionStale = false,
            mergedEmpty = true,
            hasDisplayedPrices = true,
        )
        assertFalse(decision.caution)
        assertTrue(decision.neutral)
    }
}
