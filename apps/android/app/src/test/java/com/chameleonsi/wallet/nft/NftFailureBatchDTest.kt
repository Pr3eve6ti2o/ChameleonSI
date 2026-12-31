package com.chameleonsi.wallet.nft

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.ui.screens.nftCoverageDetails
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Batch D (0.10.60 remains): OpenSea typed failure kind +
 * retryAt surface, clean UI facts, bounded retry.
 * No live network, no real key.
 */
class NftFailureBatchDTest {

    private val owner = "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045"
    private val now = 1_800_000_000_000L

    // ---------- classification ----------

    @Test
    fun classifyMapsEveryKindWithRetryAt() {
        val rate = NftFailures.classify(
            NftHttpException(429, 120_000, "OpenSea HTTP 429"), now,
        )
        assertEquals(NftFailureKind.RATE_LIMITED, rate.kind)
        assertEquals(now + 120_000, rate.retryAtMs)
        assertTrue(rate.retryable)
        assertFalse(rate.manualRetryAllowed(now))
        assertTrue(rate.manualRetryAllowed(now + 120_000))
        assertEquals(2, rate.retryInMinutes(now))

        // No stated delay: bounded default, never instant.
        val bare = NftFailures.classify(
            NftHttpException(429, null, "x"), now,
        )
        assertEquals(
            now + NftFailures.DEFAULT_RATE_LIMIT_WAIT_MS,
            bare.retryAtMs,
        )
        // Absurd stated delay: clamped to the 30 min bound.
        val absurd = NftFailures.classify(
            NftHttpException(429, 9_999_999_999L, "x"), now,
        )
        assertEquals(now + NftFailures.MAX_RETRY_WAIT_MS, absurd.retryAtMs)

        val blocked = NftFailures.classify(
            NftHttpException(403, null, "x"), now,
            mintCooldownUntilMs = now + 900_000,
        )
        assertEquals(NftFailureKind.BLOCKED, blocked.kind)
        assertEquals(now + 900_000, blocked.retryAtMs)

        assertEquals(
            NftFailureKind.KEY_REJECTED,
            NftFailures.classify(NftHttpException(401, null, "x"), now).kind,
        )
        assertEquals(
            NftFailureKind.SERVER,
            NftFailures.classify(NftHttpException(503, null, "x"), now).kind,
        )
        assertEquals(
            NftFailureKind.BAD_RESPONSE,
            NftFailures.classify(NftShapeException("shape"), now).kind,
        )
        assertEquals(
            NftFailureKind.NETWORK,
            NftFailures.classify(IOException("api.opensea.io"), now).kind,
        )
        assertEquals(
            NftFailureKind.TIMEOUT,
            NftFailures.classify(SocketTimeoutException(), now).kind,
        )
        val cooldown = NftFailures.classify(
            NftMintCooldownException(now + 300_000), now,
        )
        assertEquals(NftFailureKind.KEY_COOLDOWN, cooldown.kind)
        assertEquals(now + 300_000, cooldown.retryAtMs)
    }

    @Test
    fun nonRetryableKindsOfferNoRetry() {
        for (code in listOf(400, 404)) {
            val f = NftFailures.classify(
                NftHttpException(code, null, "x"), now,
            )
            assertFalse(f.retryable)
            assertFalse(f.manualRetryAllowed(now))
            assertNull(NftFailures.autoRetryDelayMs(f, now, 0))
        }
        assertEquals(
            NftFailureKind.UNAVAILABLE,
            NftFailures.classify(
                NftUnavailableException("no route"), now,
            ).kind,
        )
    }

    @Test
    fun classifyWalksCauseChainAndKeepsTyped() {
        val wrapped = IllegalStateException(
            "wrapper", NftHttpException(429, 60_000, "OpenSea HTTP 429"),
        )
        assertEquals(
            NftFailureKind.RATE_LIMITED,
            NftFailures.classify(wrapped, now).kind,
        )
        val typed = NftFailureException(
            NftFailure(NftFailureKind.BLOCKED, now + 5_000),
        )
        assertEquals(typed.failure, NftFailures.classify(typed, now))
    }

    @Test
    fun mostActionablePicksEarliestDatedWait() {
        val picked = NftFailures.mostActionable(
            listOf(
                NftFailure(NftFailureKind.SERVER),
                NftFailure(NftFailureKind.BLOCKED, now + 900_000),
                NftFailure(NftFailureKind.RATE_LIMITED, now + 60_000),
            ),
        )
        assertEquals(NftFailureKind.RATE_LIMITED, picked?.kind)
        assertEquals(now + 60_000, picked?.retryAtMs)
        assertNull(NftFailures.mostActionable(emptyList()))
    }

    @Test
    fun autoRetryIsBounded() {
        val f = NftFailure(NftFailureKind.RATE_LIMITED, now + 60_000)
        assertEquals(60_000L, NftFailures.autoRetryDelayMs(f, now, 0))
        assertEquals(
            60_000L,
            NftFailures.autoRetryDelayMs(
                f, now, NftFailures.MAX_AUTO_RETRIES - 1,
            ),
        )
        assertNull(
            NftFailures.autoRetryDelayMs(
                f, now, NftFailures.MAX_AUTO_RETRIES,
            ),
        )
        // Past / unbounded / undated: no timer.
        assertNull(NftFailures.autoRetryDelayMs(f, now + 61_000, 0))
        assertNull(
            NftFailures.autoRetryDelayMs(
                NftFailure(
                    NftFailureKind.RATE_LIMITED,
                    now + NftFailures.MAX_RETRY_WAIT_MS + 1,
                ),
                now, 0,
            ),
        )
        assertNull(
            NftFailures.autoRetryDelayMs(
                NftFailure(NftFailureKind.SERVER), now, 0,
            ),
        )
    }

    @Test
    fun typedMessageIsClean() {
        for (kind in NftFailureKind.entries) {
            val msg = NftFailureException.cleanMessage(kind)
            assertFalse(msg.contains("opensea", ignoreCase = true))
            assertFalse(msg.contains("HTTP"))
            assertFalse(msg.any { it.isDigit() })
        }
    }

    // ---------- gallery race surface ----------

    @Test
    fun gallery429ExhaustionSurfacesTypedRetryAt() = runBlocking {
        var reads = 0
        val sleeps = mutableListOf<Long>()
        val service = NftService(
            openSeaKey = { "k|${System.currentTimeMillis()}" },
            openSeaGet = { _, _ ->
                reads++
                throw NftHttpException(429, 180_000, "OpenSea HTTP 429")
            },
            sleepMs = { sleeps += it },
            getJson = { throw AssertionError("unused") },
        )
        val before = System.currentTimeMillis()
        try {
            service.fetchGallery(Chain.BASE, owner)
            fail("expected typed failure")
        } catch (e: NftFailureException) {
            assertEquals(NftFailureKind.RATE_LIMITED, e.failure.kind)
            val at = e.failure.retryAtMs!!
            assertTrue(at in (before + 170_000)..(before + 200_000))
            assertFalse(e.message!!.contains("429"))
        }
        // Bounded in-read retry: 1 + MAX_429_RETRIES reads.
        assertEquals(1 + NftService.MAX_429_RETRIES, reads)
        assertEquals(NftService.MAX_429_RETRIES, sleeps.size)
    }

    @Test
    fun gallery403SurfacesBlockedWithCooldownRetryAt() = runBlocking {
        var savedCooldown = 0L
        val service = NftService(
            openSeaKey = { "k|${System.currentTimeMillis()}" },
            saveMintCooldownUntilMs = { savedCooldown = it },
            openSeaGet = { _, _ ->
                throw NftHttpException(403, null, "OpenSea HTTP 403")
            },
            sleepMs = {},
            getJson = { throw AssertionError("unused") },
        )
        try {
            service.fetchGallery(Chain.BASE, owner)
            fail("expected typed failure")
        } catch (e: NftFailureException) {
            assertEquals(NftFailureKind.BLOCKED, e.failure.kind)
            assertEquals(savedCooldown, e.failure.retryAtMs)
            assertTrue(savedCooldown > System.currentTimeMillis())
        }
    }

    @Test
    fun openSeaJson401AfterRotationIsTypedKeyRejected() = runBlocking {
        var mints = 0
        val service = NftService(
            openSeaKey = { "dead|${System.currentTimeMillis()}" },
            mintOpenSeaKey = { "fresh${++mints}" },
            openSeaGet = { _, _ ->
                throw NftHttpException(401, null, "OpenSea HTTP 401")
            },
            sleepMs = {},
            getJson = { throw AssertionError("unused") },
        )
        try {
            service.openSeaJson("/api/v2/listings/collection/x/all")
            fail("expected typed failure")
        } catch (e: NftFailureException) {
            assertEquals(NftFailureKind.KEY_REJECTED, e.failure.kind)
            assertNull(e.failure.retryAtMs)
        }
        // Exactly one bounded rotation.
        assertEquals(1, mints)
    }

    // ---------- marketplace surface ----------

    @Test
    fun marketplaceLegFailureCarriesKindAndRetryAt() = runBlocking {
        val before = System.currentTimeMillis()
        val service = NftMarketplaceService(
            openSeaJson = {
                throw NftFailureException(
                    NftFailure(
                        NftFailureKind.RATE_LIMITED, before + 240_000,
                    ),
                )
            },
            getJson = { throw IllegalStateException("down") },
        )
        val result = service.fetchListings()
        assertTrue(Marketplace.OPENSEA in result.failed)
        val failure = result.failures[Marketplace.OPENSEA]
        assertEquals(NftFailureKind.RATE_LIMITED, failure?.kind)
        assertEquals(before + 240_000, failure?.retryAtMs)
        assertFalse(failure!!.manualRetryAllowed(before))
        assertEquals(4, failure.retryInMinutes(before))
    }

    @Test
    fun marketplaceGoneSlugIsNonRetryable() = runBlocking {
        val service = NftMarketplaceService(
            openSeaJson = {
                throw NftHttpException(404, null, "OpenSea HTTP 404")
            },
            getJson = { Json.parseToJsonElement("[]") },
        )
        val result = service.fetchListings()
        val failure = result.failures[Marketplace.OPENSEA]
        assertEquals(NftFailureKind.GONE, failure?.kind)
        assertFalse(failure!!.retryable)
        assertFalse(result.partial && failure.retryable)
    }

    // ---------- clean UI facts ----------

    @Test
    fun coverageDetailsStatesRetryWait() {
        val details = nftCoverageDetails(
            listOf("Base"), emptyList(), emptyList(), emptyList(),
            retryInMinutes = 4,
        )
        assertTrue(details.any { it == "Retry in 4 min" })
        assertFalse(
            nftCoverageDetails(
                listOf("Base"), emptyList(), emptyList(), emptyList(),
            ).any { it.startsWith("Retry") },
        )
    }

    @Test
    fun retryInMinutesCeilsAndExpires() {
        val f = NftFailure(NftFailureKind.KEY_COOLDOWN, now + 61_000)
        assertEquals(2, f.retryInMinutes(now))
        assertEquals(1, f.retryInMinutes(now + 60_500))
        assertNull(f.retryInMinutes(now + 61_000))
        assertNull(NftFailure(NftFailureKind.SERVER).retryInMinutes(now))
    }
}
