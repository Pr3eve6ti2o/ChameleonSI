package com.chameleonsi.wallet.discover

import java.io.File
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * News disk cache (fix1224 P4a): filesDir/learn-cache/
 * articles.json, atomic tmp+rename, corrupt/version/bound
 * violation = miss + file deleted, never crash. Articles
 * only by construction — no account/address data can enter
 * this file. Bounded: 20/source, every cached article
 * keeps its body up to the parser's 20,000-char cap
 * (Batch D: merged-only + 8,000 silently reverted
 * search-found and long articles to excerpt after a
 * restart), 6MB hard cap dropping bodies longest-first.
 */
class LearnDiskCache(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis
) {

    data class Cached(
        val bySource: Map<String, List<LiveArticle>>,
        val sourceUpdatedAt: Map<String, Long>,
        val updatedAt: Long?
    )

    /** Last write failure, class name only (SwapCatalogue
     *  pattern): diagnosable, never a path or message. */
    @Volatile
    var lastCacheWriteError: String? = null
        private set

    private val file: File get() = File(dir, FILE_NAME)

    fun read(): Cached? {
        val target = file
        if (!target.exists()) return null
        return try {
            if (target.length() > MAX_FILE_BYTES) {
                target.delete()
                return null
            }
            val dto = json.decodeFromString<CacheDto>(target.readText())
            val cached = dto.toCached()
            if (cached == null) {
                target.delete()
                null
            } else {
                cached
            }
        } catch (_: SerializationException) {
            runCatching { target.delete() }
            null
        } catch (_: IOException) {
            // Corrupt cache is a miss, never a crash.
            runCatching { target.delete() }
            null
        }
    }

    fun write(
        bySource: Map<String, List<LiveArticle>>,
        sourceUpdatedAt: Map<String, Long>,
        updatedAt: Long?
    ): Boolean {
        return try {
            var dto = CacheDto(
                version = VERSION,
                updatedAt = updatedAt,
                sourceUpdatedAt = sourceUpdatedAt,
                bySource = bySource.mapValues { (_, articles) ->
                    articles
                        .sortedByDescending { it.publishedAtMillis }
                        .take(MAX_PER_SOURCE)
                        .map { article ->
                            ArticleDto.from(
                                article,
                                body = truncateBody(article.body)
                            )
                        }
                }
            )
            // Batch D: with full bodies retained, pre-drop
            // to a body-char budget so the encode-and-check
            // loop below stays a rare safety net, not O(n)
            // re-encodes of megabytes. token085: OLDEST
            // bodies drop first — longest-first stripped
            // exactly the complete articles (BeInCrypto)
            // back to excerpts after a restart.
            var bodyChars = dto.bySource.values.flatten()
                .sumOf { it.body.length }
            if (bodyChars > MAX_BODY_CHARS) {
                val dropIds = HashSet<String>()
                for (article in dto.bySource.values.flatten()
                    .filter { it.body.isNotEmpty() }
                    .sortedBy { it.publishedAtMillis }) {
                    if (bodyChars <= MAX_BODY_CHARS) break
                    dropIds += article.id
                    bodyChars -= article.body.length
                }
                dto = dto.copy(
                    bySource = dto.bySource.mapValues { (_, articles) ->
                        articles.map {
                            if (it.id in dropIds) it.copy(body = "") else it
                        }
                    }
                )
            }
            var text = json.encodeToString(CacheDto.serializer(), dto)
            // 6MB hard cap: drop oldest bodies first until
            // under; still over, skip the write entirely.
            while (text.toByteArray(Charsets.UTF_8).size > MAX_FILE_BYTES) {
                val longest = dto.bySource.values.flatten()
                    .filter { it.body.isNotEmpty() }
                    .minByOrNull { it.publishedAtMillis }
                    ?: return false.also {
                        lastCacheWriteError = "Oversize"
                    }
                dto = dto.copy(
                    bySource = dto.bySource.mapValues { (_, articles) ->
                        articles.map {
                            if (it.id == longest.id) it.copy(body = "") else it
                        }
                    }
                )
                text = json.encodeToString(CacheDto.serializer(), dto)
            }
            dir.mkdirs()
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    lastCacheWriteError = "RenameFailed"
                    return false
                }
            }
            true
        } catch (e: IOException) {
            lastCacheWriteError = e.javaClass.simpleName
            false
        } catch (e: SerializationException) {
            lastCacheWriteError = e.javaClass.simpleName
            false
        }
    }

    private fun CacheDto.toCached(): Cached? {
        if (version != VERSION) return null
        if (bySource.size > LearnSources.all.size) return null
        val now = clock()
        val sourcesByName = LearnSources.all.associateBy { it.name }
        if (sourceUpdatedAt.keys.any { it !in sourcesByName }) return null
        // Batch B: an out-of-range stamp drops only itself
        // (that source simply reads stale and refetches);
        // it must not delete an otherwise valid seed.
        val validStamps = sourceUpdatedAt.filterValues {
            validStamp(it, now)
        }
        val validUpdatedAt = updatedAt?.takeIf { validStamp(it, now) }
        val mapped = LinkedHashMap<String, List<LiveArticle>>()
        for ((name, articles) in bySource) {
            val source = sourcesByName[name] ?: return null
            if (articles.size > MAX_PER_SOURCE) return null
            val list = ArrayList<LiveArticle>(articles.size)
            for (dto in articles) {
                // Batch B: skip the one invalid article, keep
                // the rest of the seed. The old all-or-nothing
                // check deleted the whole cache when a single
                // cached article failed re-validation (e.g.
                // one future-dated headline), so every cold
                // start had headlines=0 until the network
                // landed and cold search had nothing to search.
                // Structural violations above (version,
                // unknown source, oversize) still reject the
                // file whole; per-article bounds/allowlist
                // failures drop only that article.
                dto.toArticle(source, now)?.let { list += it }
            }
            if (list.isNotEmpty()) mapped[name] = list
        }
        if (mapped.isEmpty()) return null
        return Cached(mapped, validStamps, validUpdatedAt)
    }

    private fun validStamp(at: Long, now: Long): Boolean =
        at in 0L..(now + FUTURE_TOLERANCE_MILLIS)

    @Serializable
    private data class CacheDto(
        val version: Int,
        val updatedAt: Long? = null,
        val sourceUpdatedAt: Map<String, Long> = emptyMap(),
        val bySource: Map<String, List<ArticleDto>> = emptyMap()
    )

    @Serializable
    private data class ArticleDto(
        val id: String,
        val title: String,
        val summary: String,
        val source: String,
        val host: String,
        val url: String,
        val imageUrl: String? = null,
        val publishedAtMillis: Long,
        val category: String,
        val body: String = ""
    ) {
        fun toArticle(
            source: LearnSources.Source,
            now: Long
        ): LiveArticle? {
            // Bounds + allowlist re-checked on read: a
            // tampered cache cannot inject an arbitrary
            // URL, host, image or oversized text.
            if (this.source != source.name) return null
            if (id != url || url.length > 4096) return null
            if (title.isBlank() || title.length > 240) return null
            if (summary.length > 901) return null
            if (body.length > MAX_CACHED_BODY_LENGTH) return null
            if (publishedAtMillis !in 0L..(now + FUTURE_TOLERANCE_MILLIS)) {
                return null
            }
            val uri = LearnSources.articleUri(url, source) ?: return null
            if (!host.equals(uri.host, ignoreCase = true)) return null
            if (imageUrl != null &&
                LearnSources.imageUri(imageUrl, source) == null
            ) {
                return null
            }
            return LiveArticle(
                id = id,
                title = title,
                // news088: cached long summary is the
                // reader fallback; cap it like the body.
                summary = if (source.shortRead) {
                    RssParser.shortReadText(summary)
                } else {
                    summary
                },
                source = source.name,
                host = host.lowercase(),
                url = url,
                imageUrl = imageUrl,
                publishedAtMillis = publishedAtMillis,
                category = source.category,
                // news087: a pre-087 cache holds complete
                // BeInCrypto/NewsBTC articles; shorten on
                // read so the one-page read holds from
                // the first open, no version bump needed
                // and other sources' cache is untouched.
                body = if (source.shortRead) {
                    RssParser.shortReadText(body)
                } else {
                    body
                }
            )
        }

        companion object {
            fun from(article: LiveArticle, body: String): ArticleDto =
                ArticleDto(
                    id = article.id,
                    title = article.title,
                    summary = article.summary,
                    source = article.source,
                    host = article.host,
                    url = article.url,
                    imageUrl = article.imageUrl,
                    publishedAtMillis = article.publishedAtMillis,
                    category = article.category,
                    body = body
                )
        }
    }

    companion object {
        private const val FILE_NAME = "articles.json"
        // v4 bic086 (ChameleonSI: BeInCrypto still incomplete
        // after 0.10.85): pre-085 cache files hold articles
        // whose complete bodies were dropped longest-first,
        // leaving excerpt-only rows that seed the reader and
        // stand until a successful refetch. Bumping the
        // version invalidates that cache on upgrade so the
        // first News open refetches and repopulates full
        // bodies instead of showing the old excerpt.
        private const val VERSION = 4
        private const val MAX_PER_SOURCE = 20
        // Matches RssParser's body cap: cache never
        // shortens a body the parser retained whole.
        private const val MAX_CACHED_BODY_LENGTH = 20_000
        private const val MAX_FILE_BYTES = 6_000_000L
        private const val MAX_BODY_CHARS = 4_500_000
        private const val FUTURE_TOLERANCE_MILLIS = 5L * 60L * 1000L
        private val json = Json { ignoreUnknownKeys = true }

        private fun truncateBody(body: String): String {
            if (body.length <= MAX_CACHED_BODY_LENGTH) return body
            var end = MAX_CACHED_BODY_LENGTH
            if (Character.isHighSurrogate(body[end - 1])) end--
            return body.substring(0, end).trimEnd()
        }
    }
}
