package com.chameleonsi.wallet

import com.chameleonsi.wallet.nonevm.CustomSplToken
import com.chameleonsi.wallet.nonevm.NonEvmHttp
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.nonevm.SplHolding
import com.chameleonsi.wallet.nonevm.SplTokenAccount
import com.chameleonsi.wallet.nonevm.SplTokens
import com.chameleonsi.wallet.nonevm.TonJettons
import com.chameleonsi.wallet.swap.PickerOption
import com.chameleonsi.wallet.swap.SwapCataloguePolicy
import com.chameleonsi.wallet.swap.SwapTokenKey
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * Remains 0.10.62: Token-2022 custom persistence shape,
 * swap icon threading, TON jetton image payload, SPL send
 * preflight. Persistence/migration round-trips live in
 * SplCustomTokenRepositoryTest / CustomTokenProgramMigrationTest;
 * TRC-20 TokenIcons.url is pinned in TokenIconsUrlTest.
 */
class Remains062Test {

    private val owner = "3Cy3YNTFywCmxoxt8n7UH6hg6dLo5uACowX3CFceaSnx"
    private val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val ata = "DVzExN61F5LA4AQ8GPucUqWs3y5MMKDuagtDvAMCHpgP"

    private fun read(rel: String): String {
        val a = File("src/main")
        val root = if (a.exists()) a else File("app/src/main")
        return File(root, "java/com/chameleonsi/wallet/$rel").readText()
    }

    // ---------- 1. Token-2022 merge ----------

    @Test
    fun zeroCustomDerivesAtaUnderItsOwnProgram() {
        val classic = CustomSplToken(mint, "USDC", "USD Coin", 6, named = true)
        val token2022 = classic.copy(
            tokenProgram = SolanaPrograms.TOKEN_2022_B58,
        )
        val classicRow = SplTokens.mergeCustomHoldings(
            emptyList(), listOf(classic), owner,
        ) { null }.single()
        val row2022 = SplTokens.mergeCustomHoldings(
            emptyList(), listOf(token2022), owner,
        ) { null }.single()
        assertEquals(SolanaPrograms.TOKEN_B58, classicRow.account.tokenProgram)
        assertEquals(
            SplTokens.ataAddress(owner, mint, SolanaPrograms.TOKEN_B58),
            classicRow.account.address,
        )
        assertEquals(
            SolanaPrograms.TOKEN_2022_B58, row2022.account.tokenProgram,
        )
        assertEquals(
            SplTokens.ataAddress(owner, mint, SolanaPrograms.TOKEN_2022_B58),
            row2022.account.address,
        )
        // The whole point: the two receive addresses differ.
        assertNotEquals(classicRow.account.address, row2022.account.address)
    }

    @Test
    fun foreignStoredProgramFallsBackToClassic() {
        val corrupt = CustomSplToken(
            mint, "USDC", "USD Coin", 6, named = true,
            tokenProgram = "11111111111111111111111111111111",
        )
        val row = SplTokens.mergeCustomHoldings(
            emptyList(), listOf(corrupt), owner,
        ) { null }.single()
        assertEquals(SolanaPrograms.TOKEN_B58, row.account.tokenProgram)
        assertEquals(
            SplTokens.ataAddress(owner, mint, SolanaPrograms.TOKEN_B58),
            row.account.address,
        )
    }

    // ---------- 4. SPL preflight ----------

    private fun holding(
        raw: Long,
        frozen: Boolean = false,
        sources: List<SplTokenAccount>? = null,
    ): SplHolding {
        val account = SplTokenAccount(
            address = ata, mint = mint, owner = owner,
            rawAmount = BigInteger.valueOf(raw), decimals = 6,
            tokenProgram = SolanaPrograms.TOKEN_B58, frozen = frozen,
        )
        return SplHolding(
            account = account, symbol = "USDC", name = "USD Coin",
            named = true, usdPrice = null,
            sourceAccounts = sources ?: listOf(account),
        )
    }

    private fun source(
        address: String,
        raw: Long,
        frozen: Boolean = false,
        program: String = SolanaPrograms.TOKEN_B58,
    ) = SplTokenAccount(
        address = address, mint = mint, owner = owner,
        rawAmount = BigInteger.valueOf(raw), decimals = 6,
        tokenProgram = program, frozen = frozen,
    )

    @Test
    fun preflightFrozenRefusesAtAnyAmount() {
        val frozen = holding(100, frozen = true)
        assertEquals(
            SplTokens.SendPreflight.FROZEN,
            SplTokens.sendPreflight(frozen, null),
        )
        assertEquals(
            SplTokens.SendPreflight.FROZEN,
            SplTokens.sendPreflight(frozen, BigInteger.ONE),
        )
    }

    @Test
    fun preflightUnsafeSourceRefuses() {
        val mixed = holding(
            100,
            sources = listOf(
                source(ata, 50),
                source(
                    "11111111111111111111111111111112", 50,
                    program = SolanaPrograms.TOKEN_2022_B58,
                ),
            ),
        )
        assertEquals(
            SplTokens.SendPreflight.UNSAFE_SOURCE,
            SplTokens.sendPreflight(mixed, BigInteger.ONE),
        )
        val frozenSource = holding(
            100,
            sources = listOf(
                source(ata, 50),
                source("11111111111111111111111111111112", 50, frozen = true),
            ),
        )
        assertEquals(
            SplTokens.SendPreflight.UNSAFE_SOURCE,
            SplTokens.sendPreflight(frozenSource, null),
        )
    }

    @Test
    fun preflightAmountGates() {
        val held = holding(100)
        // No amount yet: no refusal, no banner nag.
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(held, null),
        )
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(held, BigInteger.ZERO),
        )
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(held, BigInteger.valueOf(100)),
        )
        assertEquals(
            SplTokens.SendPreflight.INSUFFICIENT,
            SplTokens.sendPreflight(held, BigInteger.valueOf(101)),
        )
        // Zero-balance custom: any positive amount is over.
        assertEquals(
            SplTokens.SendPreflight.INSUFFICIENT,
            SplTokens.sendPreflight(holding(0), BigInteger.ONE),
        )
    }

    @Test
    fun preflightTooManySources() {
        // remains067: 19 legs chunk into 2 transactions
        // behind the ack gate; refusal only beyond 144.
        val sources = (1..19).map { i ->
            source("source$i", 1)
        }
        val spread = holding(19, sources = sources)
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(spread, BigInteger.valueOf(19)),
        )
        val many = holding(
            145,
            sources = (1..145).map { i -> source("many$i", 1) },
        )
        assertEquals(
            SplTokens.SendPreflight.TOO_MANY_SOURCES,
            SplTokens.sendPreflight(many, BigInteger.valueOf(145)),
        )
        // 18 legs fits exactly and passes.
        assertEquals(
            SplTokens.SendPreflight.OK,
            SplTokens.sendPreflight(spread, BigInteger.valueOf(18)),
        )
        // Preflight agrees with the planner it mirrors.
        assertTrue(
            runCatching {
                SplTokens.planTransfers(spread, BigInteger.valueOf(19))
            }.isFailure,
        )
    }

    @Test
    fun splSendFormDisablesAndBannersOnPreflight() {
        val form = read("ui/screens/SolanaExtras.kt")
            .substringAfter("fun SplSendForm")
            .substringBefore("// ---------- Sections")
        assertTrue(form.contains("SplTokens.sendPreflight("))
        assertTrue(form.contains("testTag = \"spl-send-preflight\""))
        assertTrue(form.contains("enabled = !busy && !resumeBlocked && !preflightBlocked"))
        assertTrue(form.contains("enabled = !fieldsBlocked"))
    }

    // ---------- 2. Swap icon threading ----------

    private fun option(
        contract: String?,
        iconUrl: String? = null,
        verified: Boolean = false,
        source: String = "catalogue",
    ) = PickerOption(
        key = SwapTokenKey(1L, contract), symbol = "PEPE", name = "Pepe",
        decimals = 18, verified = verified, source = source,
        iconUrl = iconUrl,
    )

    @Test
    fun mergeBackfillsLocalIconFromCatalogueTwin() {
        val local = option("0xABC", verified = true, source = "local")
        val catalogue = option("0xabc", iconUrl = "https://cdn.example/pepe.png")
        val merged = SwapCataloguePolicy.merge(listOf(local), listOf(catalogue))
        assertEquals(1, merged.size)
        // Local identity wins; only the missing icon fills.
        assertTrue(merged[0].verified)
        assertEquals("https://cdn.example/pepe.png", merged[0].iconUrl)
        // A local icon is never overwritten by the twin.
        val own = option(
            "0xABC", iconUrl = "https://cdn.example/own.png",
            verified = true, source = "local",
        )
        assertEquals(
            "https://cdn.example/own.png",
            SwapCataloguePolicy.merge(listOf(own), listOf(catalogue))[0].iconUrl,
        )
    }

    @Test
    fun mergeSearchBackfillsIconFromSearchTwin() {
        val hit = option("0xabc")
        val search = option(
            "0xABC", iconUrl = "https://cdn.example/pepe.png",
            source = "search",
        )
        val merged = SwapCataloguePolicy.mergeSearch(
            listOf(hit), listOf(search), "pepe",
        )
        assertEquals(1, merged.size)
        assertEquals("https://cdn.example/pepe.png", merged[0].iconUrl)
    }

    @Test
    fun swapSurfacesThreadIconUrl() {
        val swap = read("ui/screens/Swap.kt")
        // toPickerOption + buildToOptions (native/registry/held).
        assertTrue(swap.contains("iconUrl = iconUrl,"))
        assertTrue(swap.contains("iconUrl = nativeHeld?.iconUrl,"))
        assertTrue(swap.contains("iconUrl = heldRow?.iconUrl,"))
        assertTrue(swap.contains("iconUrl = row.iconUrl,"))
        // Flip + picker reconstructions keep the icon.
        assertTrue(swap.contains("iconUrl = opt.iconUrl,"))
        assertTrue(swap.contains("iconUrl = option.iconUrl,"))
        assertTrue(swap.contains("iconUrl = resolved.iconUrl"))
        // searchMerge carries the market image, https-validated.
        assertTrue(swap.contains("safeIconUrl(c.imageUrl)"))
        // Selector face/row + quote medallions draw it.
        assertTrue(swap.contains("dexImageUrl = fromAsset?.iconUrl,"))
        assertTrue(swap.contains("dexImageUrl = toOption?.iconUrl,"))
        assertEquals(
            2, swap.split("dexImageUrl = face.dexImageUrl,").size - 1,
        )
        assertTrue(
            swap.contains(
                "iconSize = SizeTokens.MoneySelectorIconDisc,",
            ),
        )
        assertTrue(swap.contains("fromIconUrl = from.iconUrl,"))
        assertTrue(swap.contains("toIconUrl = to.iconUrl,"))
    }

    // ---------- 3. TON jetton image ----------

    private fun jettonJson(image: String?): String {
        val img = image?.let { ""","image":"$it"""" } ?: ""
        return """{"balances":[{"balance":"5000000","jetton":{"address":"0:master","name":"Tether USD","symbol":"USD₮","decimals":6,"verification":"whitelist"$img}}]}"""
    }

    @Test
    fun jettonImageParsesAndValidates() {
        val ok = TonJettons.parse(
            NonEvmHttp.parse(
                jettonJson("https://cdn.example/usdt.png"),
            ).jsonObject,
        ).single()
        assertEquals("https://cdn.example/usdt.png", ok.imageUrl)
        // Absent, http, userinfo and spaced URLs drop to null.
        for (bad in listOf(
            null,
            "http://cdn.example/usdt.png",
            "https://user@cdn.example/usdt.png",
            "https://cdn.example/us dt.png",
            "",
        )) {
            val parsed = TonJettons.parse(
                NonEvmHttp.parse(jettonJson(bad)).jsonObject,
            ).single()
            assertNull("image=$bad", parsed.imageUrl)
        }
    }

    @Test
    fun jettonRowDrawsPayloadImage() {
        val history = read("ui/screens/NonEvmHistory.kt")
            .substringAfter("private fun JettonRow")
            .substringBefore("Jetton send sheet")
        assertTrue(history.contains("jetton.symbol, -17L, jetton.masterAddress"))
        assertTrue(history.contains("dexImageUrl = jetton.imageUrl"))
    }
}
