package com.chameleonsi.wallet

import com.chameleonsi.wallet.nonevm.AccountMeta
import com.chameleonsi.wallet.nonevm.Base58
import com.chameleonsi.wallet.nonevm.ProgramAddress
import com.chameleonsi.wallet.nonevm.Shortvec
import com.chameleonsi.wallet.nonevm.SolanaInstruction
import com.chameleonsi.wallet.nonevm.SolanaKeys
import com.chameleonsi.wallet.nonevm.SolanaMessageCompiler
import com.chameleonsi.wallet.nonevm.SolanaPrograms
import com.chameleonsi.wallet.qr.PaymentRequest
import com.chameleonsi.wallet.swap.JupiterClient
import com.chameleonsi.wallet.swap.JupiterTxVerifier
import com.chameleonsi.wallet.ui.QrCentreMarks
import com.chameleonsi.wallet.ui.UnlockLockoutPolicy
import com.chameleonsi.wallet.ui.XpubAddressPolicy
import com.chameleonsi.wallet.ui.screens.sendScannedAmountLocked
import com.chameleonsi.wallet.vault.DeviceKeyPolicy
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.math.BigInteger

/**
 * The 26 not-fixed lane, Android six: W-05 (Wallet Core
 * alignment), A-AN7 (xpub QR logo), N-AK-11 (fingerprint
 * enrolment recovery), N-AK-9 (password guess rate limit),
 * N-AT-11 (scanned token amount lock), N-AT-12 (Jupiter
 * transaction verification against the quote).
 */
class NotFixed26AndroidTest {

    // ---------- W-05 ----------

    @Test
    fun walletCoreAlignedWithWebAndPinned() {
        val build = File("build.gradle.kts").readText()
        assertTrue(build.contains("libs/wallet-core-4.11.2.aar"))
        assertTrue(build.contains("libs/wallet-core-proto-4.11.2.jar"))
        assertFalse(build.contains("wallet-core-4.8.4"))
        val provenance = File("libs/PROVENANCE.md").readText()
        assertTrue(provenance.contains("wallet-core-4.11.2.aar"))
        assertTrue(
            provenance.contains(
                "13830ba664d5c7bf412de2979203b543f804165ac107a088e2fa11bdf7c1f7f1",
            ),
        )
        assertTrue(
            provenance.contains(
                "68757a33472d9726af70a53090a3e2515462fc02589eb2e30d837cf8028cea73",
            ),
        )
        assertTrue(File("libs/wallet-core-4.11.2.aar").exists())
        assertTrue(File("libs/wallet-core-proto-4.11.2.jar").exists())
        assertFalse(File("libs/wallet-core-4.8.4.aar").exists())
    }

    // ---------- A-AN7 ----------

    @Test
    fun xpubReceiveQrCarriesEthereumLogoNotBitcoin() {
        assertEquals(
            QrCentreMarks.resolve("ETH", 1L, null),
            XpubAddressPolicy.qrCentreMark(),
        )
        assertNotEquals(
            QrCentreMarks.resolve("BTC", -1L, null),
            XpubAddressPolicy.qrCentreMark(),
        )
        val screen = File(
            "src/main/java/com/chameleonsi/wallet/ui/screens/XpubAddresses.kt",
        ).readText()
        assertTrue(screen.contains("XpubAddressPolicy.qrCentreMark()"))
        assertFalse(screen.contains("resolve(\"BTC\""))
    }

    // ---------- N-AK-11 ----------

    @Test
    fun invalidatedFingerprintKeyClearsAndOffersReseal() {
        assertEquals(
            DeviceKeyPolicy.AfterPasswordUnlock.CLEAR_AND_OFFER_RESEAL,
            DeviceKeyPolicy.afterPasswordUnlock(
                hasDeviceWrap = true,
                keyInvalidated = true,
                allowsDeviceCredential = false,
            ),
        )
        assertEquals(
            DeviceKeyPolicy.AfterPasswordUnlock.OFFER_RESEAL,
            DeviceKeyPolicy.afterPasswordUnlock(true, false, true),
        )
        assertEquals(
            DeviceKeyPolicy.AfterPasswordUnlock.NONE,
            DeviceKeyPolicy.afterPasswordUnlock(true, false, false),
        )
        assertEquals(
            DeviceKeyPolicy.AfterPasswordUnlock.NONE,
            DeviceKeyPolicy.afterPasswordUnlock(false, true, true),
        )
        // Wiring: the offer is raised in the same unlock that
        // clears the dead wrap.
        val vm = File(
            "src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt",
        ).readText()
        val clearBranch = vm.substringAfter("CLEAR_AND_OFFER_RESEAL -> {")
            .substringBefore("    fun unlockWithDeviceCipher")
        assertTrue(clearBranch.contains("loaded.clearDeviceWrap()"))
        assertTrue(clearBranch.contains("_deviceResealPending.value = true"))
    }

    // ---------- N-AK-9 ----------

    @Test
    fun passwordGuessesShareOneBudgetEverywhere() {
        assertTrue(UnlockLockoutPolicy.mayAttempt(0L))
        assertFalse(UnlockLockoutPolicy.mayAttempt(1L))
        assertFalse(
            UnlockLockoutPolicy.mayAttempt(UnlockLockoutPolicy.DURATION_MILLIS),
        )
        // Wiring: verifyPassword (Settings / step-up / reveal)
        // refuses during the pause and counts wrong guesses.
        val vm = File(
            "src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt",
        ).readText()
        val verify = vm.substringAfter("fun verifyPassword(password: CharArray)")
            .substringBefore("// ---------- RC2")
        assertTrue(verify.contains("UnlockLockoutPolicy.mayAttempt"))
        assertTrue(verify.contains("recordFailedUnlock()"))
        assertTrue(verify.contains("clearUnlockFailures()"))
    }

    // ---------- N-AT-11 ----------

    @Test
    fun scannedAmountLocksOnlyOnTheScannedAsset() {
        val tokenRequest = PaymentRequest(
            chainId = 1,
            recipient = "0x0000000000000000000000000000000000000001",
            amountBaseUnits = BigInteger("1500000"),
            tokenContract = "0x0000000000000000000000000000000000000002",
            tokenDecimals = 6,
            recipientLocked = true,
            amountLocked = true,
        )
        // Token not held / not yet matched: no lock on another asset.
        assertFalse(sendScannedAmountLocked(tokenRequest, matched = false))
        // The scanned asset itself: the lock stands.
        assertTrue(sendScannedAmountLocked(tokenRequest, matched = true))
        // An unlocked request never locks.
        assertFalse(
            sendScannedAmountLocked(
                tokenRequest.copy(amountLocked = false),
                matched = true,
            ),
        )
    }

    // ---------- N-AT-12 ----------

    private val sol = JupiterTxVerifier.WSOL_MINT
    private val usdc = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val ownerSeed = ByteArray(32) { 11 }
    private val ownerBytes = SolanaKeys.publicKey(ownerSeed)
    private val owner = Base58.encode(ownerBytes)

    private fun quote(
        inputMint: String = sol,
        inAmount: String = "100000000",
        outAmount: String = "6972192",
        slippageBps: Int = 50,
    ): JupiterClient.Quote = JupiterClient.parseQuote(
        Json.parseToJsonElement(
            """{"inputMint":"$inputMint","inAmount":"$inAmount","outputMint":"$usdc",""" +
                """"outAmount":"$outAmount","otherAmountThreshold":"6937332",""" +
                """"slippageBps":$slippageBps,"priceImpactPct":"0","routePlan":[]}""",
        ).jsonObject,
    )

    private fun le64(value: BigInteger): ByteArray =
        ByteArray(8) { i -> value.shiftRight(8 * i).toByte() }

    private fun routeData(
        inAmount: BigInteger,
        outAmount: BigInteger,
        slippageBps: Int,
    ): ByteArray {
        val discriminator = byteArrayOf(
            229.toByte(), 23, 203.toByte(), 151.toByte(),
            122, 227.toByte(), 173.toByte(), 42,
        )
        // One route-plan step of filler, then the checked tail:
        // inAmount ‖ quotedOutAmount ‖ slippageBps ‖ platformFeeBps.
        return discriminator + byteArrayOf(1, 0, 100, 0) +
            le64(inAmount) + le64(outAmount) +
            byteArrayOf(
                (slippageBps and 0xff).toByte(),
                ((slippageBps shr 8) and 0xff).toByte(),
                0,
            )
    }

    private fun wsolAta(): ByteArray = ProgramAddress.findProgramAddress(
        listOf(ownerBytes, SolanaPrograms.TOKEN, Base58.decode(sol)),
        SolanaPrograms.ASSOCIATED_TOKEN,
    ).first

    private fun meta(key: ByteArray, signer: Boolean = false, writable: Boolean = true) =
        AccountMeta(key, signer, writable)

    private fun routeInstruction(q: JupiterClient.Quote) = SolanaInstruction(
        programId = Base58.decode(JupiterTxVerifier.JUPITER_PROGRAM),
        accounts = listOf(meta(ownerBytes, signer = true)),
        data = routeData(q.inAmount, q.outAmount, q.slippageBps),
    )

    private fun wrapInstruction(lamports: BigInteger) = SolanaInstruction(
        programId = SolanaPrograms.SYSTEM,
        accounts = listOf(meta(ownerBytes, signer = true), meta(wsolAta())),
        data = byteArrayOf(2, 0, 0, 0) + le64(lamports),
    )

    private fun txOf(instructions: List<SolanaInstruction>): ByteArray {
        val compiled = SolanaMessageCompiler.compile(
            feePayer = ownerBytes,
            instructions = instructions,
            recentBlockhash = ByteArray(32) { 3 },
        )
        return Shortvec.encode(compiled.signerCount) +
            ByteArray(64 * compiled.signerCount) + compiled.bytes
    }

    @Test
    fun jupiterHonestSwapVerifies() {
        val q = quote()
        val tx = txOf(
            listOf(
                SolanaInstruction(
                    programId = Base58.decode(
                        JupiterTxVerifier.COMPUTE_BUDGET_PROGRAM,
                    ),
                    accounts = emptyList(),
                    data = byteArrayOf(2) + byteArrayOf(0, 0, 3, 0),
                ),
                wrapInstruction(q.inAmount),
                SolanaInstruction(
                    programId = SolanaPrograms.TOKEN,
                    accounts = listOf(meta(wsolAta())),
                    data = byteArrayOf(17),
                ),
                routeInstruction(q),
                SolanaInstruction(
                    programId = SolanaPrograms.TOKEN,
                    accounts = listOf(
                        meta(wsolAta()),
                        meta(ownerBytes),
                        meta(ownerBytes, signer = true),
                    ),
                    data = byteArrayOf(9),
                ),
            ),
        )
        assertNull(JupiterTxVerifier.verify(tx, q, owner))
    }

    @Test
    fun jupiterSubstitutedTransactionsRefuse() {
        val q = quote()
        // Route amounts differ from the reviewed quote.
        val wrongAmounts = txOf(
            listOf(
                routeInstruction(
                    quote(inAmount = "200000000"),
                ),
            ),
        )
        assertNotNull(JupiterTxVerifier.verify(wrongAmounts, q, owner))
        // A top-level token transfer (drain) beside the route.
        val drain = txOf(
            listOf(
                routeInstruction(q),
                SolanaInstruction(
                    programId = SolanaPrograms.TOKEN,
                    accounts = listOf(
                        meta(wsolAta()),
                        meta(ByteArray(32) { 99 }),
                        meta(ownerBytes, signer = true),
                    ),
                    data = byteArrayOf(3) + le64(BigInteger("1000")),
                ),
            ),
        )
        assertNotNull(JupiterTxVerifier.verify(drain, q, owner))
        // A SOL transfer to someone else dressed as the wrap.
        val theft = txOf(
            listOf(
                SolanaInstruction(
                    programId = SolanaPrograms.SYSTEM,
                    accounts = listOf(
                        meta(ownerBytes, signer = true),
                        meta(ByteArray(32) { 99 }),
                    ),
                    data = byteArrayOf(2, 0, 0, 0) + le64(q.inAmount),
                ),
                routeInstruction(q),
            ),
        )
        assertNotNull(JupiterTxVerifier.verify(theft, q, owner))
        // An unknown program.
        val unknown = txOf(
            listOf(
                routeInstruction(q),
                SolanaInstruction(
                    programId = ByteArray(32) { 77 },
                    accounts = listOf(meta(ownerBytes, signer = true)),
                    data = byteArrayOf(1),
                ),
            ),
        )
        assertNotNull(JupiterTxVerifier.verify(unknown, q, owner))
        // No route at all.
        assertNotNull(
            JupiterTxVerifier.verify(txOf(listOf(wrapInstruction(q.inAmount))), q, owner),
        )
        // Garbage bytes.
        assertNotNull(JupiterTxVerifier.verify(byteArrayOf(1, 2, 3), q, owner))
    }

    @Test
    fun jupiterVerificationWiredAtPrepareAndSign() {
        val vm = File(
            "src/main/java/com/chameleonsi/wallet/ui/WalletViewModel.kt",
        ).readText()
        assertTrue(vm.contains("JupiterTxVerifier\n                        .verify(raw, quote, owner)"))
        assertTrue(vm.contains("reviewedQuote"))
    }
}
