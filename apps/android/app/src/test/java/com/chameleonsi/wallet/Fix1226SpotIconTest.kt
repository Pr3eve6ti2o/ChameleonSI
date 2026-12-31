package com.chameleonsi.wallet

import com.chameleonsi.wallet.nonevm.SpotPrices
import com.chameleonsi.wallet.ui.screens.TokenIconPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 26 Dec 2026: persisted spot cache + Dex CDN icon candidate. */
class Fix1226SpotIconTest {
    @Test
    fun spotCacheRoundTripsAndDropsCorrupt() {
        val encoded = SpotPrices.encodeSpotCache(
            mapOf("BTCUSDT" to BigDecimal("50000.5"), "ADAUSDT" to BigDecimal("0.13")),
        )
        val decoded = SpotPrices.decodeSpotCache(encoded + ";BAD=xyz;=5;NEG=-1")
        assertEquals(0, BigDecimal("50000.5").compareTo(decoded["BTCUSDT"]))
        assertEquals(0, BigDecimal("0.13").compareTo(decoded["ADAUSDT"]))
        assertEquals(2, decoded.size)
        assertTrue(SpotPrices.decodeSpotCache(null).isEmpty())
    }

    @Test
    fun spotCacheFreshnessCapsAtSevenDays() {
        val now = 1_000_000_000_000L
        assertTrue(SpotPrices.spotCacheFresh(now - 1000, now))
        assertTrue(SpotPrices.spotCacheFresh(now - SpotPrices.SPOT_CACHE_MAX_AGE_MS, now))
        assertFalse(SpotPrices.spotCacheFresh(now - SpotPrices.SPOT_CACHE_MAX_AGE_MS - 1, now))
        assertFalse(SpotPrices.spotCacheFresh(now + 1000, now))
        assertFalse(SpotPrices.spotCacheFresh(0, now))
    }

    @Test
    fun dexCdnCandidateFillsPickerGap() {
        val url = TokenIconPolicy.dexCdnUrl(
            1L, "0x6982508145454Ce325dDbE47a25d4ec3d2311933",
        )
        assertEquals(
            "https://cdn.dexscreener.com/tokens/ethereum/" +
                "0x6982508145454ce325ddbe47a25d4ec3d2311933.png",
            url,
        )
        assertNull(TokenIconPolicy.dexCdnUrl(-1L, "0xabc"))
        assertNull(TokenIconPolicy.dexCdnUrl(1L, null))
        val candidates = TokenIconPolicy.candidates(
            1L, "0x6982508145454Ce325dDbE47a25d4ec3d2311933", null,
        )
        assertTrue(candidates.last().startsWith("https://cdn.dexscreener.com/"))
    }
}
