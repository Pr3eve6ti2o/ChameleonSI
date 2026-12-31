package com.chameleonsi.wallet.market

import java.io.File
import java.math.BigDecimal
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong

/**
 * Batch 1 (minor12h, audit A): the persistent chart cache.
 *
 * Series/side memory used to be in-memory only, so process
 * death, a range flip after relaunch, or the next token
 * re-burned the shared keyless budget from zero — on a
 * CGNAT IP that is exactly how a chart page rate-limits
 * itself. This store keeps the last series per identity +
 * range (and the working GT side per pool) on disk under
 * the app's private files dir.
 *
 * Privacy shape: the file name is the SHA-256 of the cache
 * key (which contains a contract/mint), never the key
 * itself; the body is timestamps + prices only. No wallet
 * address, no account data. Bounded: at most [MAX_ENTRIES]
 * files, oldest pruned on write. Every operation is
 * best-effort — a cache failure is a cache miss, never a
 * chart failure.
 *
 * Remains batch C hardening: a cache file is untrusted input
 * on read (torn write, corrupt flash, a poisoned series
 * persisted by an older build). Reads are byte-bounded and
 * the whole entry is rejected — never partially served —
 * when any line is malformed, a price is non-positive, a
 * candle's OHLC does not bracket, volume is negative, or
 * timestamps do not strictly increase. Writes validate the
 * same shape before persisting and land via a uniquely
 * named temp file + rename, so concurrent writers for one
 * key cannot interleave into a torn entry (the side file
 * previously wrote in place).
 */
class ChartCacheStore(
    private val dir: File,
    // Injectable so the future-stamp guard reads the same
    // clock the caller stamps entries with (MarketService's
    // nowMillis); production keeps the wall clock.
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {

    /** One stored series: fetch-start millis + points/candles. */
    data class Entry(
        val atMillis: Long,
        val points: List<ChartPoint>,
        val candles: List<Candle>,
    )

    private fun fileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return File(dir, "$digest.txt")
    }

    /** Bounded read: null when the file is missing or larger
     *  than [maxBytes] (a real entry is a few KB; anything
     *  huge is corruption, not a series to load into memory). */
    private fun readBounded(file: File, maxBytes: Long): String? {
        if (!file.isFile || file.length() !in 1..maxBytes) return null
        // Manual cap (readNBytes is API 33; minSdk is 26):
        // the length check above can race a growing file.
        val out = java.io.ByteArrayOutputStream()
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (out.size() + read > maxBytes) return null
                out.write(buffer, 0, read)
            }
        }
        return String(out.toByteArray(), Charsets.UTF_8)
    }

    fun get(key: String): Entry? = runCatching {
        val text = readBounded(fileFor(key), MAX_ENTRY_BYTES) ?: return null
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2 || lines.size > MAX_LINES) return null
        val at = lines[0].toLongOrNull() ?: return null
        if (at <= 0L || at > nowMillis() + FUTURE_SKEW_MILLIS) {
            return null
        }
        val points = mutableListOf<ChartPoint>()
        val candles = mutableListOf<Candle>()
        var lastTs = 0L
        for (line in lines.drop(1)) {
            val cells = line.split(',')
            // Any malformed line poisons the entry: serving
            // the surviving subset would present a partial
            // series as the complete cached one.
            if (cells.size != 2 && cells.size != 6) return null
            val ts = cells[0].toLongOrNull() ?: return null
            if (ts <= lastTs) return null
            lastTs = ts
            if (cells.size == 6) {
                val o = cells[1].toBigDecimalOrNull() ?: return null
                val h = cells[2].toBigDecimalOrNull() ?: return null
                val l = cells[3].toBigDecimalOrNull() ?: return null
                val c = cells[4].toBigDecimalOrNull() ?: return null
                val v = if (cells[5].isEmpty()) {
                    null
                } else {
                    cells[5].toBigDecimalOrNull() ?: return null
                }
                if (!validCandle(o, h, l, c, v)) return null
                candles += Candle(ts, o, h, l, c, v)
                points += ChartPoint(ts, c)
            } else {
                val close = cells[1].toBigDecimalOrNull() ?: return null
                if (close.signum() <= 0) return null
                points += ChartPoint(ts, close)
            }
        }
        if (points.isEmpty()) null else Entry(at, points, candles)
    }.getOrNull()

    fun put(key: String, atMillis: Long, points: List<ChartPoint>, candles: List<Candle>) {
        if (points.isEmpty() && candles.isEmpty()) return
        // Never persist a shape get() would refuse: a poisoned
        // write would otherwise shadow the network series
        // for the whole TTL on every relaunch.
        if (atMillis <= 0L ||
            atMillis > nowMillis() + FUTURE_SKEW_MILLIS
        ) {
            return
        }
        if (!validSeries(points, candles)) return
        runCatching {
            dir.mkdirs()
            val body = buildString {
                append(atMillis).append('\n')
                if (candles.isNotEmpty()) {
                    for (candle in candles) {
                        append(candle.epochSeconds).append(',')
                            .append(candle.open.toPlainString()).append(',')
                            .append(candle.high.toPlainString()).append(',')
                            .append(candle.low.toPlainString()).append(',')
                            .append(candle.close.toPlainString()).append(',')
                            .append(candle.volume?.toPlainString() ?: "")
                            .append('\n')
                    }
                } else {
                    for (point in points) {
                        append(point.epochSeconds).append(',')
                            .append(point.close.toPlainString()).append('\n')
                    }
                }
            }
            if (body.length > MAX_ENTRY_BYTES) return
            writeAtomically(fileFor(key), body)
            prune()
        }
    }

    /** The remembered working GT side for one pool, if any. */
    fun getSide(poolKey: String): String? = runCatching {
        val text = readBounded(fileFor("side:$poolKey"), MAX_SIDE_BYTES)
            ?: return null
        text.trim().takeIf { it == "base" || it == "quote" }
    }.getOrNull()

    fun putSide(poolKey: String, side: String) {
        if (side != "base" && side != "quote") return
        runCatching {
            dir.mkdirs()
            writeAtomically(fileFor("side:$poolKey"), side)
            prune()
        }
    }

    /** Unique temp name per write: two writers racing one key
     *  (range flip + live refresh) each rename a complete
     *  body; last rename wins, neither tears the other. */
    private fun writeAtomically(file: File, body: String) {
        val tmp = File(
            dir,
            file.name + "." + TMP_SEQUENCE.incrementAndGet() + ".tmp",
        )
        try {
            tmp.writeText(body, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(body, Charsets.UTF_8)
            }
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun prune() {
        val now = nowMillis()
        val all = dir.listFiles { f -> f.isFile } ?: return
        // Orphaned temp files from a process death mid-write.
        all.filter {
            it.name.endsWith(".tmp") && now - it.lastModified() > TMP_MAX_AGE_MILLIS
        }.forEach { runCatching { it.delete() } }
        val files = all.filter { it.name.endsWith(".txt") }
        if (files.size <= MAX_ENTRIES) return
        files.sortedBy { it.lastModified() }
            .take(files.size - MAX_ENTRIES)
            .forEach { runCatching { it.delete() } }
    }

    companion object {
        const val MAX_ENTRIES: Int = 96

        /** ~5k lines of plain decimals is far above any real
         *  series (GT limit ≤ 1000, CG ≤ ~1000 points). */
        const val MAX_ENTRY_BYTES: Long = 1_048_576L
        const val MAX_LINES: Int = 5_001
        const val MAX_SIDE_BYTES: Long = 16L
        const val FUTURE_SKEW_MILLIS: Long = 5L * 60_000L
        const val TMP_MAX_AGE_MILLIS: Long = 60L * 60_000L

        private val TMP_SEQUENCE = AtomicLong(0L)

        /**
         * The side-cache key for one pool AS SEEN BY ONE
         * TOKEN. "base"/"quote" is relative to the viewed
         * token: the same pool viewed from its other token
         * needs the opposite GT side, so a pool-only key let
         * whichever token was visited first poison the other
         * (only the price-sanity gate caught it, and only
         * when a reference price existed and the two sides
         * differed by more than the sanity band — a
         * stable/stable pool passed with the wrong series).
         * The candidate's [sideHint] identifies which token
         * of the pair is being viewed, so it is part of the
         * key; an absent/invalid hint gets its own bucket
         * rather than sharing either token's.
         */
        fun sideKey(network: String, pairAddress: String, sideHint: String?): String {
            val hint = sideHint?.takeIf { it == "base" || it == "quote" }
                ?: "unknown"
            return "$network:$pairAddress:$hint"
        }

        /**
         * Bound an in-memory timestamped cache: entries were
         * only ever added (one per pool/range/url ever viewed),
         * so a long session grew them without limit. Called on
         * put; cheap no-op until [maxEntries], then stale
         * entries go first and oldest next. Future stamps are
         * stale (the ChangeCache rule), never fresh-forever.
         */
        fun <V> pruneStale(
            cache: MutableMap<String, Pair<Long, V>>,
            nowMillis: Long,
            ttlMillis: Long,
            maxEntries: Int = 256,
        ) {
            if (cache.size <= maxEntries) return
            cache.entries.removeIf { (_, stamped) ->
                val at = stamped.first
                at <= 0L || nowMillis < at || nowMillis - at >= ttlMillis
            }
            if (cache.size <= maxEntries) return
            cache.entries.sortedBy { it.value.first }
                .take(cache.size - maxEntries)
                .forEach { cache.remove(it.key) }
        }

        internal fun validCandle(
            open: BigDecimal,
            high: BigDecimal,
            low: BigDecimal,
            close: BigDecimal,
            volume: BigDecimal?,
        ): Boolean =
            open.signum() > 0 && high.signum() > 0 &&
                low.signum() > 0 && close.signum() > 0 &&
                high >= open && high >= close &&
                low <= open && low <= close && low <= high &&
                (volume == null || volume.signum() >= 0)

        internal fun validSeries(
            points: List<ChartPoint>,
            candles: List<Candle>,
        ): Boolean {
            if (points.size > MAX_LINES || candles.size > MAX_LINES) return false
            var lastTs = 0L
            for (point in points) {
                if (point.epochSeconds <= lastTs || point.close.signum() <= 0) {
                    return false
                }
                lastTs = point.epochSeconds
            }
            lastTs = 0L
            for (candle in candles) {
                if (candle.epochSeconds <= lastTs ||
                    !validCandle(
                        candle.open, candle.high, candle.low,
                        candle.close, candle.volume,
                    )
                ) {
                    return false
                }
                lastTs = candle.epochSeconds
            }
            return true
        }
    }
}

private fun String.toBigDecimalOrNull(): BigDecimal? =
    runCatching { BigDecimal(this) }.getOrNull()
