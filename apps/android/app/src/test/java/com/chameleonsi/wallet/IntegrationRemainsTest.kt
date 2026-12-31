package com.chameleonsi.wallet

import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.nonevm.SplHolding
import com.chameleonsi.wallet.nonevm.SplTokenAccount
import com.chameleonsi.wallet.nonevm.SplTokens
import com.chameleonsi.wallet.send.SendErrorKind
import com.chameleonsi.wallet.send.SendErrorPresentation
import com.chameleonsi.wallet.ui.FingerprintUnlockPolicy
import com.chameleonsi.wallet.ui.FingerprintUnlockState
import com.chameleonsi.wallet.vault.Vault
import com.chameleonsi.wallet.vault.VaultCrypto
import java.io.File
import java.math.BigInteger
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Integration remains after batches A–D:
 * 1. publishNftFailure maps typed kind/retryAt to NftUiState.
 * 2. Fingerprint turn-off (vault clear + live hasDeviceUnlock
 *    + Settings OFF path; password remains).
 * 3. SPL aggregated send across sourceAccounts.
 * 4. NonEVM send selected/busy parity + HousePickerField
 *    selected identity for callers.
 */
class IntegrationRemainsTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    // ---------- 1: NFT typed failure surface ----------

    @Test
    fun publishNftFailureMapsKindAndRetryAt() {
        val vm = read("ui/WalletViewModel.kt")
        val publish = vm.substringAfter("private fun publishNftFailure")
            .substringBefore("private fun loadNftChain")
        assertTrue(publish.contains("NftFailures.classify"))
        assertTrue(publish.contains("failureKind = failure.kind"))
        assertTrue(publish.contains("retryAtMs = failure.retryAtMs"))
        // Non-retryable typed kinds are unavailable, no Retry.
        assertTrue(publish.contains("!failure.retryable"))
        assertTrue(vm.contains("val failureKind:"))
        val collectibles = read("ui/screens/Collectibles.kt")
        // Manual Retry gated inside a dated wait; bounded
        // auto-retry covers failed chains too.
        assertTrue(collectibles.contains("manualRetryAllowed"))
        assertTrue(collectibles.contains("retryableFailed"))
        assertTrue(collectibles.contains("retryableUnavailable + failed"))
    }

    // ---------- 2: fingerprint turn-off ----------

    @Test
    fun clearDeviceWrapKeepsPasswordUnlock() {
        val dir = Files.createTempDirectory("vault-clear-test").toFile()
        val file = File(dir, "vault.json")
        val payload = "test-seed-material-not-a-real-seed".toByteArray()
        val deviceKey = VaultCrypto.randomBytes(32)
        val created = Vault.create(
            file, "pw123456".toCharArray(), payload, deviceKey,
        )
        assertTrue(created.deviceWrapIv() != null)
        // Unlocked clear works and is idempotent.
        assertTrue(created.clearDeviceWrap())
        assertEquals(null, created.deviceWrapIv())
        assertTrue(created.clearDeviceWrap())
        created.lock()
        // Locked clear refuses (no locked-state mutation).
        assertFalse(created.clearDeviceWrap())

        val loaded = Vault.load(file)
        assertEquals(null, loaded.deviceWrapIv())
        // Device path is gone; password path untouched.
        assertFalse(loaded.unlockWithDeviceKey(deviceKey))
        assertTrue(loaded.unlockWithPassword("pw123456".toCharArray()))
        loaded.withPayload { assertArrayEquals(payload, it) }
        // Wrong password still rejected after turn-off.
        loaded.lock()
        assertFalse(loaded.unlockWithPassword("wrong".toCharArray()))
    }

    @Test
    fun fingerprintTurnOffPolicyAndWiring() {
        assertTrue(
            FingerprintUnlockPolicy.canTurnOff(FingerprintUnlockState.ON),
        )
        assertTrue(
            FingerprintUnlockPolicy.canTurnOff(
                FingerprintUnlockState.ON_UNAVAILABLE,
            ),
        )
        assertFalse(
            FingerprintUnlockPolicy.canTurnOff(FingerprintUnlockState.OFF),
        )
        assertFalse(
            FingerprintUnlockPolicy.canTurnOff(
                FingerprintUnlockState.UNAVAILABLE,
            ),
        )
        val vm = read("ui/WalletViewModel.kt")
        // No stale process-lifetime snapshot.
        assertFalse(vm.contains("deviceUnlockAtStart"))
        assertTrue(vm.contains("fun disableDeviceUnlock()"))
        assertTrue(vm.contains("clearDeviceWrap()"))
        val settings = read("ui/screens/Settings.kt")
        assertTrue(settings.contains("fingerprint-turn-off"))
        assertTrue(settings.contains("vm.disableDeviceUnlock()"))
        // Password verified before the clear (same gate as on).
        val offBranch = settings.substringAfter("fingerprintCanTurnOff) {")
        assertTrue(offBranch.contains("disableDeviceUnlock"))
        assertTrue(
            settings.indexOf("vm.verifyPassword") <
                settings.indexOf("vm.disableDeviceUnlock()"),
        )
    }

    // ---------- 3: SPL multi-source send ----------

    private val mint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val owner = "11111111111111111111111111111111"

    private fun account(
        address: String,
        raw: Long,
        frozen: Boolean = false,
        program: String = SolanaPrograms.TOKEN_B58,
        accountMint: String = mint,
        accountOwner: String = owner,
    ) = SplTokenAccount(
        address = address, mint = accountMint, owner = accountOwner,
        rawAmount = BigInteger.valueOf(raw), decimals = 6,
        tokenProgram = program, frozen = frozen,
    )

    private fun holdingOf(sources: List<SplTokenAccount>): SplHolding {
        val primary = sources.maxByOrNull { it.rawAmount }!!
        val total = sources.fold(BigInteger.ZERO) { a, s -> a + s.rawAmount }
        return SplHolding(
            account = primary.copy(rawAmount = total),
            symbol = "USDC", name = "USD Coin", named = true,
            usdPrice = null, sourceAccounts = sources,
        )
    }

    @Test
    fun splPlanSplitsAcrossSourcesLargestFirst() {
        val holding = holdingOf(
            listOf(
                account("acctB", 500),
                account("acctA", 1_500),
                account("acctC", 250),
            ),
        )
        val legs = SplTokens.planTransfers(
            holding, BigInteger.valueOf(1_800),
        )
        assertEquals(2, legs.size)
        assertEquals("acctA", legs[0].source.address)
        assertEquals(BigInteger.valueOf(1_500), legs[0].rawAmount)
        assertEquals("acctB", legs[1].source.address)
        assertEquals(BigInteger.valueOf(300), legs[1].rawAmount)
        assertEquals(
            BigInteger.valueOf(1_800),
            legs.fold(BigInteger.ZERO) { a, l -> a + l.rawAmount },
        )
        // Within the primary alone: one leg, as before.
        assertEquals(
            1,
            SplTokens.planTransfers(holding, BigInteger.valueOf(10)).size,
        )
        // Full aggregated balance is sendable.
        assertEquals(
            3,
            SplTokens.planTransfers(holding, BigInteger.valueOf(2_250)).size,
        )
    }

    @Test
    fun splPlanRefusesUnsafeOrOversized() {
        val holding = holdingOf(
            listOf(account("acctA", 100), account("acctB", 50)),
        )
        // Over total.
        assertThrows(IllegalStateException::class.java) {
            SplTokens.planTransfers(holding, BigInteger.valueOf(151))
        }
        // Zero amount.
        assertThrows(IllegalArgumentException::class.java) {
            SplTokens.planTransfers(holding, BigInteger.ZERO)
        }
        // Frozen source never spent from.
        val frozen = holdingOf(
            listOf(account("acctA", 100), account("acctB", 50, frozen = true)),
        )
        assertThrows(IllegalArgumentException::class.java) {
            SplTokens.planTransfers(frozen, BigInteger.valueOf(120))
        }
        // Mismatched program / owner / mint refused.
        for (bad in listOf(
            account("acctB", 50, program = SolanaPrograms.TOKEN_2022_B58),
            account("acctB", 50, accountOwner = "22222222222222222222222222222222"),
            account("acctB", 50, accountMint = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                SplTokens.planTransfers(
                    holdingOf(listOf(account("acctA", 100), bad)),
                    BigInteger.valueOf(120),
                )
            }
        }
        // Duplicate account entries count once.
        val dup = holdingOf(
            listOf(account("acctA", 100), account("acctA", 100)),
        )
        assertThrows(IllegalStateException::class.java) {
            SplTokens.planTransfers(dup, BigInteger.valueOf(150))
        }
        // Leg cap: clean refusal, authored line passes through.
        val many = holdingOf(
            (1..SplTokens.MAX_SEND_SOURCE_ACCOUNTS + 1).map {
                account("acct$it", 10)
            },
        )
        val e = assertThrows(IllegalStateException::class.java) {
            SplTokens.planTransfers(
                many,
                BigInteger.valueOf(
                    10L * (SplTokens.MAX_SEND_SOURCE_ACCOUNTS + 1),
                ),
            )
        }
        assertTrue(e.message!!.startsWith("This balance is spread across"))
        assertEquals(
            SendErrorKind.REFUSED,
            SendErrorPresentation.kindOf(e.message),
        )
        // VM builds legs per source, chunked (remains067).
        val vm = read("ui/WalletViewModel.kt")
        val splSend = vm.substringAfter("fun splSend(")
            .substringBefore("SOL staking")
        assertTrue(splSend.contains("planChunkedTransfers(holding, rawAmount)"))
        assertTrue(splSend.contains("leg.source.address"))
        assertTrue(splSend.contains("holding.account.owner != owner"))
    }

    // ---------- 4: NonEVM parity + picker identity ----------

    @Test
    fun nonEvmSendBusyDisablesEditControls() {
        val nonEvm = read("ui/screens/NonEvm.kt")
        // 13 forms × recipient+amount fields.
        assertTrue(
            nonEvm.split("enabled = !busy,").size - 1 >= 26,
        )
        // Shared fields disable Paste/Max with the field.
        val recipient = nonEvm.substringAfter("fun SendRecipientField")
            .substringBefore("fun SendAmountField")
        assertTrue(recipient.contains("enabled = enabled"))
        val amount = nonEvm.substringAfter("fun SendAmountField")
            .substringBefore("fun NonEvmAmountHero")
        assertTrue(amount.contains("enabled = enabled"))
        // Tag/memo extras + manual/change actions gated.
        assertTrue(nonEvm.contains("destinationTag"))
        assertEquals(
            13,
            nonEvm.split("testTag = \"nonevm-start-manual\", enabled = !busy")
                .size - 1,
        )
        val solana = read("ui/screens/SolanaExtras.kt")
        // SPL form fields + selected semantics (mint identity,
        // validator radio identity).
        assertTrue(solana.split("enabled = !busy,").size - 1 >= 4)
        assertTrue(
            solana.contains(
                "selected = splFocus?.account?.mint == holding.account.mint",
            ),
        )
        assertTrue(
            solana.contains("selected = selectedVote == validator.votePubkey"),
        )
        assertTrue(solana.contains("Role.RadioButton"))
    }

    @Test
    fun housePickerSelectedIdentityForCallers() {
        val kit = read("ui/screens/HouseKit.kt")
        val picker = kit.substringAfter("fun HousePickerField")
            .substringBefore("fun HouseSearchField")
        assertTrue(picker.contains("selectedIndex: Int? = null"))
        assertTrue(picker.contains("index == selectedIndex"))
        // Label equality alone no longer marks selection.
        assertFalse(picker.contains("val isCurrent = option == value"))
        // Every production caller passes identity.
        for (rel in listOf(
            "ui/screens/AddToken.kt",
            "ui/screens/Contacts.kt",
            "ui/screens/Receive.kt",
            "ui/screens/Settings.kt",
            "ui/screens/Activity.kt",
        )) {
            assertTrue(rel, read(rel).contains("selectedIndex ="))
        }
        // Settings identity is scale-insensitive amount compare.
        assertTrue(
            read("ui/screens/Settings.kt")
                .contains("compareTo(stepUpSettings.thresholdUsd)"),
        )
        // Receive identity is chainId, not chain name.
        assertTrue(
            read("ui/screens/Receive.kt")
                .contains("it.chainId == chain.chainId"),
        )
    }
}
