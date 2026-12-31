package com.chameleonsi.wallet.discover

import java.net.URI

/**
 * remains078: saved News articles persisted only image
 * URLs; bytes entered Coil's cache only for rows actually
 * composed, so unseen saved articles showed initials
 * offline. Warm the disk cache for saved articles with a
 * bounded, host-spread plan — never a per-host burst
 * (the enrichment 403/429 shape).
 */
object NewsImageWarmPolicy {
    const val MAX_WARM = 60

    /** Distinct https URLs, round-robin across hosts so
     *  consecutive enqueues hit different publishers,
     *  capped. Order within a host is input order. */
    fun plan(urls: List<String?>, cap: Int = MAX_WARM): List<String> {
        val distinct = urls.filterNotNull()
            .map { it.trim() }
            .filter { it.startsWith("https://") }
            .distinct()
        if (distinct.size <= 1) return distinct.take(cap)
        val byHost = LinkedHashMap<String, ArrayDeque<String>>()
        for (url in distinct) {
            val host = runCatching { URI(url).host }
                .getOrNull()?.lowercase() ?: url
            byHost.getOrPut(host) { ArrayDeque() }.add(url)
        }
        val out = ArrayList<String>(minOf(cap, distinct.size))
        while (out.size < cap) {
            var progressed = false
            for (queue in byHost.values) {
                if (out.size >= cap) break
                val next = queue.removeFirstOrNull() ?: continue
                out += next
                progressed = true
            }
            if (!progressed) break
        }
        return out
    }
}
