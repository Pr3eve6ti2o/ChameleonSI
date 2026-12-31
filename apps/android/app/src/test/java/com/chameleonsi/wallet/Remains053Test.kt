package com.chameleonsi.wallet

import com.chameleonsi.wallet.net.HttpStatusException
import com.chameleonsi.wallet.nonevm.NonEvmHttp
import com.chameleonsi.wallet.prices.PriceService
import com.chameleonsi.wallet.swap.SwapCatalogueService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** 26 Dec 2026 honest-remains batch (0.10.53). */
class Remains053Test {

    @Test
    fun extraWrappedNativeSettlesOnReferenceBeyondFivePercent() {
        // CELO live case: home thin-pool 0.051 vs canonical 0.0454.
        val settled = PriceService.corroboratedPrice(
            BigDecimal("0.051"), 1, BigDecimal("0.0454"),
            extraWrappedNative = true,
        )
        assertEquals(0, BigDecimal("0.0454").compareTo(settled))
        // Within band: Dex figure stands.
        val kept = PriceService.corroboratedPrice(
            BigDecimal("0.046"), 1, BigDecimal("0.0454"),
            extraWrappedNative = true,
        )
        assertEquals(0, BigDecimal("0.046").compareTo(kept))
        // Registry token keeps the 2x gate (chain-local discount).
        val registry = PriceService.corroboratedPrice(
            BigDecimal("0.918"), 1, BigDecimal("0.999"),
            extraWrappedNative = false,
        )
        assertEquals(0, BigDecimal("0.918").compareTo(registry))
    }

    @Test
    fun typed404Recognised() {
        assertTrue(NonEvmHttp.isHttp404(HttpStatusException(404)))
        assertFalse(NonEvmHttp.isHttp404(HttpStatusException(500)))
        assertTrue(NonEvmHttp.isHttp404(IllegalStateException("HTTP 404")))
        assertFalse(NonEvmHttp.isHttp404(IllegalStateException("boom")))
    }

    @Test
    fun catalogueTrimsSymbolAndKeepsHttpsLogo() {
        val json = """{"tokens":{"1":[{"address":"0x9215cbd8fcff139c780e8e1d3cf2b5569cc7319","symbol":" psentUSD","name":" Protected sentUSD ","decimals":18,"logoURI":"https://example.com/logo.png","verificationStatus":"verified"}]}}"""
        val rows = SwapCatalogueService.parse(1L, json)
        assertEquals(1, rows.size)
        assertEquals("psentUSD", rows[0].symbol)
        assertEquals("Protected sentUSD", rows[0].name)
        assertEquals("https://example.com/logo.png", rows[0].iconUrl)
    }

    @Test
    fun safeIconUrlRejectsNonHttpsAndUserinfo() {
        assertEquals("https://example.com/a.png", SwapCatalogueService.safeIconUrl("http://example.com/a.png"))
        assertNull(SwapCatalogueService.safeIconUrl("https://user@example.com/a.png"))
        assertNull(SwapCatalogueService.safeIconUrl(null))
        assertEquals(
            "https://example.com/a.png",
            SwapCatalogueService.safeIconUrl(" https://example.com/a.png "),
        )
    }
}
