package com.chameleonsi.wallet.swap

import com.chameleonsi.wallet.net.HttpStatusException
import org.junit.Assume
import java.io.IOException

/**
 * REMAINS055: live external-service tests must not fail the
 * verify gate on a provider outage (STON.fi HTTP 503,
 * 26 Dec 2026) — and must not silently pass either. After
 * the client's own bounded retry, a retryable HTTP/IO
 * failure becomes a JUnit Assume skip naming the service
 * and code (counted as skipped in the tally). Any other
 * failure (refused quote, bad shape, assertion) still fails.
 */
object LiveExternalGuard {
    suspend fun <T> orSkip(service: String, block: suspend () -> T): T =
        try {
            block()
        } catch (e: HttpStatusException) {
            if (!e.isRetryable) throw e
            println("LIVE-SKIP $service HTTP ${e.code} after retries")
            Assume.assumeTrue(
                "$service unavailable (HTTP ${e.code}) — live test skipped, not passed",
                false,
            )
            throw e // unreachable: Assume throws
        } catch (e: IOException) {
            println("LIVE-SKIP $service IO ${e.javaClass.simpleName}")
            Assume.assumeTrue(
                "$service unreachable (${e.javaClass.simpleName}) — live test skipped, not passed",
                false,
            )
            throw e
        }
}
