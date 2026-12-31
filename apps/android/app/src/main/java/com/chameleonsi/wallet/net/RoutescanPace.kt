package com.chameleonsi.wallet.net

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * remains070: shared Routescan quota gate.
 *
 * Approvals, History and NFT share one keyless per-IP
 * quota. The old pace was a FIFO mutex held during its
 * sleep: a 429 seen by one consumer slowed nobody else,
 * queued background calls inverted ahead of a foreground
 * manager scan, and a rate limit amplified into ~40x
 * more Routescan windows. This gate adds:
 *  - priority: FOREGROUND overtakes queued BACKGROUND
 *  - shared cooldown: any consumer's 429 delays all,
 *    floor escalating 15s/30s/60s, reset on success
 *  - circuit breaker: 3 consecutive 429s (or one with
 *    Retry-After >= 30s) opens for 60s doubling to 5min;
 *    open throws typed [RoutescanCircuitOpen] with no
 *    queueing and no network; half-open admits one
 *    FOREGROUND probe (BACKGROUND only after +30s grace)
 * Clock/sleep are seams so JVM tests drive it exactly.
 */
class RoutescanCircuitOpen(val retryAfterMs: Long) :
    IllegalStateException("routescan circuit open")

class RoutescanGate(
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    enum class Priority { FOREGROUND, BACKGROUND }

    private val mutex = Mutex()
    private var lastStartMs = -MIN_INTERVAL_MS
    private var cooldownUntilMs = 0L
    private var consecutive429 = 0
    private var openUntilMs = 0L
    private var openDurationMs = BASE_OPEN_MS
    private var probeInFlight = false
    private var foregroundWaiting = 0

    suspend fun pace(priority: Priority = Priority.BACKGROUND) {
        if (priority == Priority.FOREGROUND) {
            mutex.withLock { foregroundWaiting++ }
        }
        try {
            while (true) {
                val wait = mutex.withLock {
                    val now = nowMs()
                    if (now < openUntilMs) {
                        throw RoutescanCircuitOpen(
                            openUntilMs - now,
                        )
                    }
                    val halfOpen = openUntilMs > 0L
                    if (halfOpen && probeInFlight) {
                        // One probe only; others fail fast
                        // rather than queue behind it.
                        throw RoutescanCircuitOpen(
                            PROBE_RETRY_MS,
                        )
                    }
                    if (halfOpen &&
                        priority == Priority.BACKGROUND &&
                        now < openUntilMs + BACKGROUND_GRACE_MS
                    ) {
                        throw RoutescanCircuitOpen(
                            openUntilMs + BACKGROUND_GRACE_MS - now,
                        )
                    }
                    if (priority == Priority.BACKGROUND &&
                        foregroundWaiting > 0
                    ) {
                        return@withLock POLL_MS
                    }
                    val earliest = maxOf(
                        lastStartMs + MIN_INTERVAL_MS,
                        cooldownUntilMs,
                    )
                    val w = earliest - now
                    if (w <= 0L) {
                        lastStartMs = now
                        if (halfOpen) probeInFlight = true
                        return
                    }
                    w
                }
                sleep(
                    if (priority == Priority.BACKGROUND) {
                        minOf(wait, POLL_MS)
                    } else {
                        wait
                    },
                )
            }
        } finally {
            if (priority == Priority.FOREGROUND) {
                mutex.withLock { foregroundWaiting-- }
            }
        }
    }

    /** A Routescan call succeeded: quota is answering. */
    suspend fun noteSuccess() {
        mutex.withLock {
            consecutive429 = 0
            cooldownUntilMs = 0L
            if (openUntilMs > 0L) {
                // Half-open probe landed: close fully.
                openUntilMs = 0L
                openDurationMs = BASE_OPEN_MS
                probeInFlight = false
            }
        }
    }

    /** A Routescan call drew 429. Shared by all callers. */
    suspend fun noteRateLimited(retryAfterMs: Long? = null) {
        mutex.withLock {
            consecutive429++
            val now = nowMs()
            val floor = when {
                consecutive429 >= 3 -> 60_000L
                consecutive429 == 2 -> 30_000L
                else -> 15_000L
            }
            cooldownUntilMs = maxOf(
                cooldownUntilMs,
                now + maxOf(retryAfterMs ?: 0L, floor),
            )
            val probeFailed = openUntilMs > 0L && probeInFlight
            if (probeFailed) {
                openDurationMs = minOf(
                    openDurationMs * 2, MAX_OPEN_MS,
                )
                openUntilMs = now + openDurationMs
                probeInFlight = false
            } else if (consecutive429 >= 3 ||
                (retryAfterMs ?: 0L) >= 30_000L
            ) {
                openUntilMs = now + openDurationMs
            }
        }
    }

    /** Test/diagnostic snapshot. */
    suspend fun stateForTest(): Triple<Int, Long, Long> =
        mutex.withLock {
            Triple(consecutive429, cooldownUntilMs, openUntilMs)
        }

    companion object {
        const val MIN_INTERVAL_MS = 2_100L
        const val BASE_OPEN_MS = 60_000L
        const val MAX_OPEN_MS = 300_000L
        const val BACKGROUND_GRACE_MS = 30_000L
        private const val POLL_MS = 250L
        private const val PROBE_RETRY_MS = 5_000L
    }
}

object RoutescanPace {
    const val MIN_INTERVAL_MS = RoutescanGate.MIN_INTERVAL_MS
    private val gate = RoutescanGate()

    suspend fun pace(
        priority: RoutescanGate.Priority =
            RoutescanGate.Priority.BACKGROUND,
    ) = gate.pace(priority)

    suspend fun noteSuccess() = gate.noteSuccess()

    suspend fun noteRateLimited(retryAfterMs: Long? = null) =
        gate.noteRateLimited(retryAfterMs)
}
