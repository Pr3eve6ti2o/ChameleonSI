// Learn live (15 Dec 2026): keyless RSS from allowlisted
// reputable sources. Fix1224 P4a: tier 1 only — a feed's own
// content:encoded body is retained as plain text; publisher
// pages are never fetched or extracted (tier 2 needs
// ChameleonSI's explicit go + licence/security vetting). Data layer
// drafted by an external model via Experiential (ChameleonSI's
// direction), reviewed line-by-line by Muse before landing:
// XXE-hardened SAX, https+allowlist link gate, per-feed
// failure isolation, 15-min TTL, in-flight dedupe.
package com.chameleonsi.wallet.discover

import java.io.StringReader
import java.net.URI
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

data class LiveArticle(
    val id: String,
    val title: String,
    val summary: String,
    val source: String,
    val host: String,
    val url: String,
    val imageUrl: String?,
    val publishedAtMillis: Long,
    val category: String,
    // Fix1224 P4a (tier 1): feed-provided full text as
    // paragraph plain text; "" for excerpt-only feeds.
    // Last parameter with a default so every existing
    // constructor/fixture keeps compiling.
    val body: String = ""
)

object LearnSources {

    data class Source(
        val name: String,
        val feedUrl: String,
        val allowedHosts: Set<String>,
        val category: String,
        val imageHosts: Set<String> = emptySet(),
        // news087 (ChameleonSI): News is a short one-page
        // ~60-second read, then scroll to the next.
        // Decrypt/CryptoSlate feeds carry excerpts only,
        // so they already display that way. BeInCrypto/
        // NewsBTC carry the complete article in
        // content:encoded and the reader prefers body,
        // so those two broke the one-page read. Only
        // flagged sources are shortened; every other
        // source keeps its current display exactly.
        val shortRead: Boolean = false
    ) {
        fun allowsHost(host: String): Boolean =
            allowedHosts.any { matchesHost(host, it) }

        fun allowsImageHost(host: String): Boolean =
            allowsHost(host) || imageHosts.any { matchesHost(host, it) }

        private fun matchesHost(host: String, domain: String): Boolean {
            val normalized = host.lowercase(Locale.ROOT)
            return normalized == domain || normalized.endsWith(".$domain")
        }
    }

    val coinDesk = Source(
        name = "CoinDesk",
        feedUrl = "https://www.coindesk.com/arc/outboundfeeds/rss/",
        allowedHosts = setOf("coindesk.com"),
        category = "Markets",
        imageHosts = setOf("cdn.sanity.io")
    )

    val cointelegraph = Source(
        name = "Cointelegraph",
        feedUrl = "https://cointelegraph.com/rss",
        allowedHosts = setOf("cointelegraph.com"),
        category = "News",
        // remains070 live probe 27 Dec: covers ride
        // s3-images.ctmedia.io; host rejection made
        // every Cointelegraph row imageless.
        imageHosts = setOf(
            "s3-images.ctmedia.io", "s3.cointelegraph.com",
        )
    )

    val decrypt = Source(
        name = "Decrypt",
        feedUrl = "https://decrypt.co/feed",
        allowedHosts = setOf("decrypt.co"),
        category = "Web3",
        imageHosts = setOf("img.decrypt.co", "cdn.decrypt.co")
    )

    val theBlock = Source(
        name = "The Block",
        feedUrl = "https://www.theblock.co/rss.xml",
        allowedHosts = setOf("theblock.co"),
        category = "Markets",
        imageHosts = setOf("tbstat.com", "www.tbstat.com")
    )

    val bitcoinMagazine = Source(
        name = "Bitcoin Magazine",
        // Batch 10 live check: /.rss/full/ 301-redirects
        // to http://bitcoinmagazine.com/feed — an https
        // downgrade the fetcher followed. /feed answers
        // 200 over https as RSS; carry the canonical URL.
        feedUrl = "https://bitcoinmagazine.com/feed",
        allowedHosts = setOf("bitcoinmagazine.com"),
        category = "Bitcoin",
        imageHosts = setOf("img.youtube.com")
    )

    val ethereumFoundation = Source(
        name = "Ethereum Foundation",
        feedUrl = "https://blog.ethereum.org/feed.xml",
        allowedHosts = setOf("ethereum.org"),
        category = "Ethereum",
        imageHosts = setOf("storage.googleapis.com", "notes.ethereum.org")
    )

    // Mega (19 Dec 2026): five more keyless sources, each
    // live-verified from the VM with the house UA (200 +
    // item count + image hosts in
    // connect3h/findings/cross-swap-learn.md). Canonical
    // feed URLs are carried where the short form redirects
    // (Blockworks .co -> .com, Bankless /feed -> /rss/feed,
    // Defiant /feed -> /api/feed) so no fetch depends on a
    // redirect staying https. The Block answered 403 from
    // the VM the same day — breadth here is resilience: one
    // dead/blocked feed never empties Learn.
    val theDefiant = Source(
        name = "The Defiant",
        feedUrl = "https://thedefiant.io/api/feed",
        allowedHosts = setOf("thedefiant.io"),
        category = "DeFi",
        imageHosts = setOf("cdn.sanity.io")
    )

    val blockworks = Source(
        name = "Blockworks",
        feedUrl = "https://blockworks.com/feed",
        allowedHosts = setOf("blockworks.com"),
        category = "Markets",
        // images071 live feed: Atom enclosure covers ride
        // blockworks-co.imgix.net; omission made every row
        // imageless despite a valid enclosure.
        imageHosts = setOf("blockworks-co.imgix.net")
    )

    val dlNews = Source(
        name = "DL News",
        feedUrl = "https://www.dlnews.com/arc/outboundfeeds/rss/",
        allowedHosts = setOf("dlnews.com"),
        category = "News",
        imageHosts = setOf(
            "dl-production-assets.s3.eu-central-1.amazonaws.com",
            "dl-migration-assets.s3.eu-central-1.amazonaws.com",
            "dl-assets-backup.s3.eu-central-1.amazonaws.com",
        )
    )

    val bankless = Source(
        name = "Bankless",
        feedUrl = "https://www.bankless.com/rss/feed",
        allowedHosts = setOf("bankless.com"),
        category = "DeFi",
        imageHosts = setOf("cdn.bankless.com")
    )

    val bitcoinCore = Source(
        name = "Bitcoin Core",
        feedUrl = "https://bitcoincore.org/en/rss.xml",
        allowedHosts = setOf("bitcoincore.org"),
        category = "Bitcoin"
    )


    // regression065 (27 Dec): exchange + media breadth,
    // each feed live-verified from the VM 27 Dec (200 +
    // items + link/image hosts). Binance/Coinbase/OKX/
    // Bybit publish no keyless RSS reachable here (202/
    // 403/404 probed) — not guessed, not scraped.
    val kraken = Source(
        name = "Kraken",
        feedUrl = "https://blog.kraken.com/rss.xml",
        allowedHosts = setOf("kraken.com"),
        category = "Exchanges",
        imageHosts = setOf("assets-cms.kraken.com")
    )
    val gemini = Source(
        name = "Gemini",
        feedUrl = "https://blog.gemini.com/feed",
        allowedHosts = setOf("gemini.com", "medium.com"),
        category = "Exchanges",
        imageHosts = setOf("cdn-images-1.medium.com", "medium.com")
    )
    val cryptoSlate = Source(
        name = "CryptoSlate",
        feedUrl = "https://cryptoslate.com/feed/",
        allowedHosts = setOf("cryptoslate.com"),
        category = "News"
    )
    val uToday = Source(
        name = "U.Today",
        feedUrl = "https://u.today/rss",
        allowedHosts = setOf("u.today"),
        category = "News"
    )
    val beInCrypto = Source(
        name = "BeInCrypto",
        feedUrl = "https://beincrypto.com/feed/",
        allowedHosts = setOf("beincrypto.com"),
        category = "Markets",
        imageHosts = setOf("assets.beincrypto.com"),
        shortRead = true
    )
    val newsBtc = Source(
        name = "NewsBTC",
        feedUrl = "https://www.newsbtc.com/feed/",
        allowedHosts = setOf("newsbtc.com"),
        category = "Markets",
        shortRead = true
    )
    val ambCrypto = Source(
        name = "AMBCrypto",
        feedUrl = "https://ambcrypto.com/feed/",
        allowedHosts = setOf("ambcrypto.com"),
        category = "News"
    )
    val bitcoinCom = Source(
        name = "Bitcoin.com",
        feedUrl = "https://news.bitcoin.com/feed/",
        allowedHosts = setOf("bitcoin.com"),
        category = "Bitcoin",
        imageHosts = setOf("static.news.bitcoin.com")
    )
    val protos = Source(
        name = "Protos",
        feedUrl = "https://protos.com/feed/",
        allowedHosts = setOf("protos.com"),
        category = "News",
        imageHosts = setOf("protos-media.s3.eu-west-2.amazonaws.com")
    )

    val all: List<Source> = listOf(
        coinDesk,
        cointelegraph,
        decrypt,
        theBlock,
        bitcoinMagazine,
        ethereumFoundation,
        theDefiant,
        blockworks,
        dlNews,
        bankless,
        bitcoinCore,
        kraken, gemini, cryptoSlate, uToday, beInCrypto,
        newsBtc, ambCrypto, bitcoinCom, protos
    )

    /**
     * Reuse this check before opening an article, including redirected URLs.
     * A valid feed entry must never grant unrestricted browser navigation.
     */
    fun isAllowedArticleUrl(url: String): Boolean {
        val uri = secureUri(url) ?: return false
        return all.any { it.allowsHost(uri.host) }
    }

    internal fun articleUri(url: String, source: Source): URI? =
        secureUri(url)?.takeIf { source.allowsHost(it.host) }

    internal fun imageUri(url: String, source: Source): URI? =
        secureUri(url)?.takeIf { source.allowsImageHost(it.host) }

    private fun secureUri(value: String): URI? {
        if (value.isBlank() || value.length > MAX_URL_LENGTH) return null

        val uri = try {
            URI(value.trim())
        } catch (_: IllegalArgumentException) {
            return null
        } catch (_: java.net.URISyntaxException) {
            return null
        }

        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        if (uri.isOpaque || uri.host.isNullOrBlank()) return null
        if (uri.rawUserInfo != null) return null
        if (uri.port != -1 && uri.port != 443) return null

        return uri
    }

    private const val MAX_URL_LENGTH = 4096
}

object RssParser {

    private const val MAX_XML_LENGTH = 6_000_000
    private const val MAX_ITEMS = 500
    private const val MAX_DEPTH = 64
    // Batch D: 24k raw chars truncated markup-heavy
    // content:encoded mid-article (image/link markup eats
    // the budget before the text arrives). 120k raw is
    // still transient (one field builder, feed fetch caps
    // at 2MB) and lets the 20k plain-text body cap be the
    // only completeness bound.
    private const val MAX_FIELD_LENGTH = 120_000
    private const val MAX_TITLE_LENGTH = 240
    // Spec 23 Dec News reels: ~60-second quick read needs a
    // bit-detailed summary (was 220 chars, one breath).
    private const val MAX_SUMMARY_LENGTH = 900
    private const val MAX_BODY_LENGTH = 20_000
    // news087/088: short-read cap for flagged sources.
    // 650 still overflowed one page (21-bic capture:
    // hero 200dp + header + source + title leaves ~13
    // body lines on CE3, and 650 chars + paragraph
    // spacing ran past the fold). Decrypt/CryptoSlate
    // excerpts that fit are ~200-300 chars; 400 chars
    // in at most 4 paragraphs is ~10 lines and ends
    // above the Source pill, then scroll = next.
    internal const val MAX_SHORT_READ_LENGTH = 400
    internal const val MAX_SHORT_READ_PARAGRAPHS = 4
    // Batch D: summary/description share the full field
    // bound — some feeds carry the complete article in
    // <description> only, and the old 4,096 cap cut it
    // before toArticle could retain it as the body.

    private val forbiddenDeclarations = Regex(
        """<!\s*(?:DOCTYPE|ENTITY)\b""",
        RegexOption.IGNORE_CASE
    )

    private val whitespace = Regex("""[\s\u00A0]+""")

    private val htmlTags = Regex("""<[^>]*>""")

    private val unsafeText = Regex(
        """[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F\u202A-\u202E\u2066-\u2069]"""
    )

    private val htmlEntities = Regex(
        """&(#(?:[xX][0-9a-fA-F]{1,8}|[0-9]{1,10})|[a-zA-Z][a-zA-Z0-9]{1,31});"""
    )

    private val namedEntities = mapOf(
        "amp" to "&",
        "AMP" to "&",
        "lt" to "<",
        "LT" to "<",
        "gt" to ">",
        "GT" to ">",
        "quot" to "\"",
        "QUOT" to "\"",
        "apos" to "'",
        "nbsp" to " ",
        "ensp" to " ",
        "emsp" to " ",
        "thinsp" to " ",
        "ndash" to "–",
        "mdash" to "—",
        "lsquo" to "‘",
        "rsquo" to "’",
        "sbquo" to "‚",
        "ldquo" to "“",
        "rdquo" to "”",
        "bdquo" to "„",
        "hellip" to "…",
        "bull" to "•",
        "middot" to "·",
        "laquo" to "«",
        "raquo" to "»",
        "copy" to "©",
        "reg" to "®",
        "trade" to "™",
        "euro" to "€",
        "pound" to "£",
        "yen" to "¥",
        "cent" to "¢",
        "times" to "×",
        "divide" to "÷",
        "plusmn" to "±",
        "rarr" to "→",
        "larr" to "←",
        "uarr" to "↑",
        "darr" to "↓",
        "eacute" to "é",
        "Eacute" to "É",
        "aacute" to "á",
        "agrave" to "à",
        "ouml" to "ö",
        "uuml" to "ü",
        "auml" to "ä",
        "ntilde" to "ñ",
        "szlig" to "ß",
        "shy" to ""
    )

    private val rfcDateFormats = listOf(
        DateTimeFormatter.RFC_1123_DATE_TIME,
        DateTimeFormatter.ofPattern(
            "EEE, d MMM uuuu HH:mm:ss z",
            Locale.US
        ),
        DateTimeFormatter.ofPattern(
            "EEE, d MMM uuuu HH:mm z",
            Locale.US
        ),
        DateTimeFormatter.ofPattern(
            "d MMM uuuu HH:mm:ss Z",
            Locale.US
        ),
        DateTimeFormatter.ofPattern(
            "d MMM uuuu HH:mm:ss z",
            Locale.US
        ),
        DateTimeFormatter.ofPattern(
            "EEE, d MMM uuuu HH:mm:ss XXX",
            Locale.US
        )
    )

    private val compactOffset = Regex("""([+-]\d{2})(\d{2})$""")

    /**
     * remains070: article topic from its own words.
     * Category used to be the SOURCE's fixed label, so
     * category chips duplicated the source chips (every
     * Cointelegraph row "News", every Kraken row
     * "Exchanges"). Keyword score over title+summary;
     * ties keep declaration order; no signal keeps the
     * source label. Pure for tests.
     */
    internal fun classifyTopic(
        title: String,
        summary: String,
        fallback: String,
    ): String {
        val text = " $title $summary ".lowercase(Locale.ROOT)
        fun hits(vararg words: String): Int = words.count {
            Regex("""\b${Regex.escape(it)}\b""").containsMatchIn(text)
        }
        val scored = listOf(
            "Security" to hits(
                "hack", "hacked", "exploit", "breach", "phishing",
                "scam", "stolen", "vulnerability", "malware",
            ),
            "Regulation" to hits(
                "sec", "regulation", "regulatory", "law", "court",
                "lawsuit", "mica", "congress", "senate", "ban",
            ),
            "Bitcoin" to hits("bitcoin", "btc", "satoshi"),
            "Ethereum" to hits("ethereum", "ether", "eth", "vitalik"),
            "DeFi" to hits(
                "defi", "dex", "lending", "yield", "liquidity",
                "staking", "validator",
            ),
            "Exchanges" to hits(
                "exchange", "binance", "coinbase", "kraken",
                "okx", "bybit", "listing",
            ),
            "Markets" to hits(
                "price", "rally", "etf", "trading", "market",
                "futures", "options", "volume",
            ),
        )
        val best = scored.maxByOrNull { it.second }
        return if (best != null && best.second > 0) {
            best.first
        } else {
            fallback
        }
    }

    /**
     * Parses RSS 2.0 and Atom without Android or third-party XML dependencies.
     * Malformed documents throw; invalid individual articles are skipped.
     */
    fun parse(
        xml: String,
        source: LearnSources.Source
    ): List<LiveArticle> {
        require(xml.length <= MAX_XML_LENGTH) { "Feed too large" }
        require(!forbiddenDeclarations.containsMatchIn(xml)) {
            "XML declarations are not allowed"
        }

        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }

        // Android and desktop JVMs support different SAX feature subsets.
        // The declaration guard above and rejecting resolver remain mandatory.
        val features = mapOf(
            "http://apache.org/xml/features/disallow-doctype-decl" to true,
            "http://xml.org/sax/features/external-general-entities" to false,
            "http://xml.org/sax/features/external-parameter-entities" to false,
            "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false
        )

        for ((feature, enabled) in features) {
            try {
                factory.setFeature(feature, enabled)
            } catch (_: Exception) {
                // Unsupported SAX feature on this runtime.
            }
        }

        val handler = FeedHandler(source)
        val reader = factory.newSAXParser().xmlReader

        reader.contentHandler = handler
        reader.errorHandler = handler
        reader.setEntityResolver { _, _ ->
            throw SAXException("External entities are disabled")
        }

        StringReader(xml.removePrefix("\uFEFF")).use { input ->
            reader.parse(InputSource(input))
        }

        return handler.articles.values.toList()
    }

    private class FeedHandler(
        private val source: LearnSources.Source
    ) : DefaultHandler() {

        val articles = LinkedHashMap<String, LiveArticle>()

        private var depth = 0
        private var itemDepth = -1
        private var itemCount = 0
        private var item: FeedItem? = null

        private var field: String? = null
        private var fieldDepth = -1
        private val text = StringBuilder()

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String?,
            attributes: Attributes
        ) {
            depth++

            if (depth > MAX_DEPTH) {
                throw SAXException("Feed nesting limit exceeded")
            }

            val name = qName.orEmpty()
                .ifBlank { localName.orEmpty() }
                .lowercase(Locale.ROOT)

            val tag = name.substringAfter(':')

            if (item == null) {
                if ((tag == "item" || tag == "entry") && itemCount < MAX_ITEMS) {
                    item = FeedItem()
                    itemDepth = depth
                    itemCount++
                }
                return
            }

            val current = item ?: return

            // Media RSS can nest thumbnails inside media:group.
            when (name) {
                "media:thumbnail", "itunes:image", "image" -> {
                    current.addImage(
                        attributes.getValue("url"),
                        priority = 3
                    )
                }

                "media:content" -> {
                    val medium = attributes.getValue("medium")
                    val type = attributes.getValue("type")

                    if (
                        medium.equals("image", ignoreCase = true) ||
                        type?.startsWith("image/", ignoreCase = true) == true ||
                        (medium.isNullOrBlank() && type.isNullOrBlank())
                    ) {
                        current.addImage(
                            attributes.getValue("url"),
                            priority = 2
                        )
                    }
                }
            }

            if (depth != itemDepth + 1) {
                // Preserve word boundaries in embedded XHTML summaries.
                if (field != null && tag in blockTags) appendSpace()
                return
            }

            when {
                name == "media:content" ||
                    name == "media:thumbnail" -> return

                tag == "enclosure" -> {
                    val type = attributes.getValue("type")
                    if (type?.startsWith("image/", ignoreCase = true) == true) {
                        current.addImage(
                            attributes.getValue("url"),
                            priority = 1
                        )
                    }
                    return
                }

                tag == "link" -> {
                    val href = attributes.getValue("href")
                    val rel = attributes.getValue("rel")
                        ?.lowercase(Locale.ROOT)
                    val type = attributes.getValue("type")

                    if (!href.isNullOrBlank()) {
                        when {
                            (rel == "enclosure" || rel == "image_src" ||
                                rel == "preview") &&
                                (type?.startsWith(
                                    "image/",
                                    ignoreCase = true
                                ) == true || rel != "enclosure") -> {
                                current.addImage(href, priority = 1)
                            }

                            rel.isNullOrBlank() || rel == "alternate" -> {
                                if (
                                    type.isNullOrBlank() ||
                                    type.startsWith("text/html", true) ||
                                    type.startsWith("application/xhtml+xml", true)
                                ) {
                                    current.addLink(href)
                                }
                            }
                        }
                        return
                    }

                    beginField("link")
                }

                name == "content:encoded" -> beginField("content")
                name == "dc:date" -> beginField("date")

                tag in textFields -> beginField(tag)
            }
        }

        override fun characters(
            ch: CharArray,
            start: Int,
            length: Int
        ) {
            if (field == null) return

            val remaining = MAX_FIELD_LENGTH - text.length
            if (remaining > 0) {
                text.append(ch, start, minOf(length, remaining))
            }
        }

        override fun endElement(
            uri: String?,
            localName: String?,
            qName: String?
        ) {
            val tag = qName.orEmpty()
                .ifBlank { localName.orEmpty() }
                .substringAfter(':')
                .lowercase(Locale.ROOT)

            val current = item

            if (current != null) {
                if (depth == fieldDepth) {
                    val value = text.toString().trim()

                    if (value.isNotEmpty()) {
                        when (field) {
                            "title" -> current.title = value
                            "link" -> current.addLink(value)
                            "description" -> current.description = value
                            "summary" -> current.summary = value
                            "content" -> current.content = value
                            "pubdate", "published" -> current.published = value
                            "updated", "date" -> current.updated = value
                        }
                    }

                    field = null
                    fieldDepth = -1
                    text.setLength(0)
                } else if (field != null && tag in blockTags) {
                    appendSpace()
                }

                if (depth == itemDepth) {
                    val article = current.toArticle(source)

                    if (article != null) {
                        val existing = articles[article.url]

                        if (
                            existing == null ||
                            article.publishedAtMillis > existing.publishedAtMillis
                        ) {
                            articles[article.url] = article
                        }
                    }

                    item = null
                    itemDepth = -1
                }
            }

            depth--
        }

        private fun beginField(name: String) {
            field = name
            fieldDepth = depth
            text.setLength(0)
        }

        private fun appendSpace() {
            if (text.length < MAX_FIELD_LENGTH) text.append(' ')
        }

        private companion object {
            val textFields = setOf(
                "title",
                "description",
                "summary",
                "content",
                "pubdate",
                "published",
                "updated",
                "date"
            )

            val blockTags = setOf(
                "p",
                "br",
                "div",
                "li",
                "section",
                "blockquote",
                "h1",
                "h2",
                "h3"
            )
        }
    }

    private class FeedItem {

        companion object {
            val IMG_SRC = Regex(
                """<img[^>]+(?:src|data-src|data-lazy-src|data-original)\s*=\s*["']([^"']+)["']""",
                RegexOption.IGNORE_CASE,
            )
            val IMG_SRCSET = Regex(
                """<img[^>]+srcset\s*=\s*["']([^"']+)["']""",
                RegexOption.IGNORE_CASE,
            )
        }

        var title = ""
        var description = ""
        var summary = ""
        var content = ""
        var published = ""
        var updated = ""

        private val links = ArrayList<String>(2)
        private val images = ArrayList<Pair<Int, String>>(3)

        fun addLink(value: String) {
            if (links.size < 8 && value.length <= 4096) {
                links.add(value.trim())
            }
        }

        fun addImage(value: String?, priority: Int) {
            if (
                !value.isNullOrBlank() &&
                value.length <= 4096 &&
                images.size < 12
            ) {
                images.add(priority to value.trim())
            }
        }

        fun toArticle(source: LearnSources.Source): LiveArticle? {
            val cleanTitle = plainText(title, MAX_TITLE_LENGTH)
            if (cleanTitle.isBlank()) return null

            val uri = links.asSequence()
                .mapNotNull { LearnSources.articleUri(it, source) }
                .firstOrNull()
                ?: return null

            val url = canonicalUrl(uri)

            // remains070: WordPress-style feeds (AMBCrypto)
            // carry the cover only as <img> inside
            // content:encoded/description — no media:*
            // or enclosure. Extract as lowest priority;
            // host allowlist still decides.
            for (field in listOf(content, description, summary)) {
                IMG_SRC.findAll(field).take(3).forEach { match ->
                    addImage(
                        match.groupValues[1]
                            .replace("&amp;", "&"),
                        priority = 0,
                    )
                }
                IMG_SRCSET.findAll(field).take(3).forEach { match ->
                    // Largest declared candidate is last in
                    // WordPress srcsets; host gate still applies.
                    val candidate = match.groupValues[1]
                        .split(',').lastOrNull()
                        ?.trim()?.substringBefore(' ')
                    addImage(candidate?.replace("&amp;", "&"), priority = 0)
                }
            }
            val imageUrl = images
                .sortedByDescending { it.first }
                .asSequence()
                .mapNotNull { (_, value) ->
                    LearnSources.imageUri(value, source)
                }
                .map { canonicalUrl(it) }
                .firstOrNull()

            // Tier 1 only (fix1224 P4a): retain the feed's
            // own content:encoded as paragraph plain text
            // when it is materially longer than the summary.
            // Publisher HTML/JS never renders; publisher
            // pages are never fetched (no tier 2).
            val rawSummary = sequenceOf(summary, description, content)
                .filter { it.isNotBlank() }
                .map { plainText(it, MAX_SUMMARY_LENGTH) }
                .firstOrNull {
                    it.isNotBlank() && !it.equals(cleanTitle, ignoreCase = true)
                }
                .orEmpty()
            // news088: summary is the reader fallback when
            // body is blank; a 900-char summary would
            // overflow the one page just like a full body.
            val cleanSummary = if (source.shortRead) {
                shortReadText(rawSummary)
            } else {
                rawSummary
            }

            // Batch D: the complete text is not always in
            // content:encoded — excerpt-only handling used
            // to discard a full-length <description> (or
            // Atom <summary>/<content>) down to the 900-char
            // summary. Retain the longest feed-provided
            // field as the body candidate; the materially-
            // longer gate below still keeps excerpts honest.
            val longestField = sequenceOf(content, description, summary)
                .maxByOrNull { it.length }.orEmpty()
            val candidateBody = if (longestField.isBlank()) {
                ""
            } else {
                plainTextParagraphs(longestField, MAX_BODY_LENGTH)
            }
            val cleanBody = if (source.shortRead) {
                // news087: one-page short read like the
                // excerpt feeds (Decrypt/CryptoSlate) —
                // opening paragraphs only, Source pill
                // carries the complete article.
                shortReadText(candidateBody)
            } else {
                candidateBody.takeIf {
                    it.length > maxOf(280, cleanSummary.length * 3 / 2)
                }.orEmpty()
            }

            val publishedAt = parseDate(published)
                .takeIf { it > 0L }
                ?: parseDate(updated)

            return LiveArticle(
                id = url,
                title = cleanTitle,
                summary = cleanSummary,
                source = source.name,
                host = uri.host.lowercase(Locale.ROOT),
                url = url,
                imageUrl = imageUrl,
                publishedAtMillis = publishedAt,
                category = classifyTopic(
                    cleanTitle, cleanSummary, source.category,
                ),
                body = cleanBody
            )
        }
    }

    // Mega: tracking parameters are not article identity.
    // The same story syndicated with utm_* (CoinDesk's feed
    // carries them on every link) must dedupe with its
    // clean twin, and the reader must not hand the
    // publisher a campaign tag the user never chose.
    // Content parameters (id, page, lang) are preserved.
    private val trackingParams = setOf(
        "fbclid", "gclid", "dclid", "msclkid", "mc_cid",
        "mc_eid", "igshid", "ref_src", "ref_url", "_ga",
    )

    private fun canonicalUrl(uri: URI): String {
        // Preserve paths and content query parameters;
        // remove fragments, default ports and trackers.
        val host = uri.host.lowercase(Locale.ROOT)
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        val kept = uri.rawQuery.orEmpty()
            .split('&')
            .filter { part ->
                val key = part.substringBefore('=')
                    .lowercase(Locale.ROOT)
                key.isNotEmpty() &&
                    !key.startsWith("utm_") &&
                    key !in trackingParams
            }
        val query = if (kept.isEmpty()) "" else "?" + kept.joinToString("&")

        return "https://$host$path$query"
    }

    private fun plainText(value: String, limit: Int): String {
        val decoded = decodeEntities(value)
        val stripped = htmlTags.replace(decoded, " ")
        val cleaned = unsafeText.replace(stripped, "")

        val result = whitespace.replace(cleaned, " ").trim()
        if (result.length <= limit) return result

        // Avoid splitting UTF-16 surrogate pairs or unnecessarily cutting words.
        var end = limit - 1

        if (end > 0 && Character.isHighSurrogate(result[end - 1])) {
            end--
        }

        val space = result.lastIndexOf(' ', end)

        if (space >= end - 32 && space > 0) {
            end = space
        }

        return result.substring(0, end).trimEnd() + "…"
    }

    private val scriptOrStyle = Regex(
        """(?is)<(script|style)\b[^>]*>.*?</\1\s*>""")
    private val blockBreak = Regex(
        """(?i)</(?:p|div|li|ul|ol|section|article|blockquote|h[1-6]|tr)\s*>|<br\s*/?>""")

    /** Paragraph-preserving plain text for tier-1 bodies:
     *  block tags become paragraph breaks before stripping,
     *  script/style content is dropped whole, intra-paragraph
     *  whitespace collapses, empty paragraphs are trimmed. */
    private fun plainTextParagraphs(value: String, limit: Int): String {
        val decoded = decodeEntities(value)
        val withoutScripts = scriptOrStyle.replace(decoded, " ")
        val broken = blockBreak.replace(withoutScripts, "\n\n")
        val stripped = htmlTags.replace(broken, " ")
        val cleaned = unsafeText.replace(stripped, "")
        val result = cleaned.split("\n\n")
            .map { whitespace.replace(it, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        if (result.length <= limit) return result
        var end = limit - 1
        if (end > 0 && Character.isHighSurrogate(result[end - 1])) {
            end--
        }
        val space = result.lastIndexOf(' ', end)
        if (space >= end - 32 && space > 0) {
            end = space
        }
        return result.substring(0, end).trimEnd() + "…"
    }

    /** news087: opening paragraphs up to the short-read
     *  cap, cut at a sentence end where possible; no
     *  ellipsis (the Source pill is the continuation).
     *  Also applied to cached bodies of flagged sources
     *  so a pre-087 full-article cache cannot stand. */
    internal fun shortReadText(body: String): String {
        // news088: paragraph spacing eats page height
        // too — many short paragraphs under the char cap
        // still overflow, so both bounds must hold.
        if (body.length <= MAX_SHORT_READ_LENGTH &&
            body.split("\n\n").size <=
            MAX_SHORT_READ_PARAGRAPHS
        ) {
            return body
        }
        val kept = StringBuilder()
        var keptParagraphs = 0
        for (paragraph in body.split("\n\n")) {
            if (keptParagraphs >= MAX_SHORT_READ_PARAGRAPHS) {
                break
            }
            val extra = if (kept.isEmpty()) {
                paragraph.length
            } else {
                paragraph.length + 2
            }
            if (kept.length + extra <= MAX_SHORT_READ_LENGTH) {
                if (kept.isNotEmpty()) kept.append("\n\n")
                kept.append(paragraph)
                keptParagraphs++
            } else {
                break
            }
        }
        if (kept.length >= MAX_SHORT_READ_LENGTH / 2 ||
            keptParagraphs >= MAX_SHORT_READ_PARAGRAPHS
        ) {
            return kept.toString()
        }
        // First paragraph alone overflows: cut it at the
        // last sentence end inside the cap, else last word.
        val head = body.substring(0, MAX_SHORT_READ_LENGTH)
        val sentence = maxOf(
            head.lastIndexOf(". "),
            head.lastIndexOf("! "),
            head.lastIndexOf("? "),
        )
        if (sentence >= MAX_SHORT_READ_LENGTH / 2) {
            return head.substring(0, sentence + 1)
        }
        val space = head.lastIndexOf(' ')
        return if (space > 0) head.substring(0, space) else head
    }

    private fun decodeEntities(value: String): String =
        htmlEntities.replace(value) { match ->
            val entity = match.groupValues[1]

            val codePoint = when {
                entity.startsWith("#x", ignoreCase = true) ->
                    entity.substring(2).toIntOrNull(16)

                entity.startsWith("#") ->
                    entity.substring(1).toIntOrNull()

                else -> null
            }

            when {
                codePoint != null &&
                    Character.isValidCodePoint(codePoint) &&
                    codePoint !in 0xD800..0xDFFF &&
                    codePoint != 0 -> String(Character.toChars(codePoint))

                else -> namedEntities[entity] ?: match.value
            }
        }

    /**
     * Unknown publication dates sort last, never as freshly published.
     * Android API < 26 requires core library desugaring for java.time.
     */
    private fun parseDate(value: String): Long {
        if (value.isBlank() || value.length > 128) return 0L

        val raw = whitespace.replace(value.trim(), " ")

        try {
            return Instant.parse(raw).toEpochMilli()
        } catch (_: java.time.DateTimeException) {
            // Try ISO offsets and RSS date formats below.
        } catch (_: ArithmeticException) {
            return 0L
        }

        if ('T' in raw) {
            val normalized = compactOffset.replace(raw) { match ->
                "${match.groupValues[1]}:${match.groupValues[2]}"
            }

            try {
                return OffsetDateTime.parse(
                    normalized,
                    DateTimeFormatter.ISO_OFFSET_DATE_TIME
                ).toInstant().toEpochMilli()
            } catch (_: java.time.DateTimeException) {
                // Continue with RFC 822.
            } catch (_: ArithmeticException) {
                return 0L
            }
        }

        for (formatter in rfcDateFormats) {
            try {
                return ZonedDateTime.parse(raw, formatter)
                    .toInstant()
                    .toEpochMilli()
            } catch (_: java.time.DateTimeException) {
                // Try the next supported format.
            } catch (_: ArithmeticException) {
                return 0L
            }
        }

        return 0L
    }
}

/** Observable News state (fix1224 P4a): progressive
 *  publishes land here as each source returns, so first
 *  success paints instead of the slowest feed gating. */
data class LearnState(
    val articles: List<LiveArticle> = emptyList(),
    val searchable: List<LiveArticle> = emptyList(),
    val updatedAt: Long? = null,
    val error: String? = null,
    val refreshing: Boolean = false,
    val failedSources: Set<String> = emptySet(),
    val refreshFailed: Boolean = false
)

class LearnFeedService(
    private val fetcher: suspend (String) -> String,
    // images071: bounded og:image enrichment for feeds
    // with no per-item image (U.Today/AMBCrypto/Bitcoin
    // Core). Metadata only, allowlisted article URL,
    // capped fetch; never article body extraction.
    private val imageFetcher: (suspend (String) -> String)? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sources: List<LearnSources.Source> = LearnSources.all,
    private val softDeadlineMillis: Long = SOFT_DEADLINE_MILLIS,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    companion object {
        const val TTL_MILLIS = 15L * 60L * 1000L
        const val MAX_ARTICLES = 240 // 20 sources x 12: no source starved out
        /** Per-source soft deadline: a hung feed is
         *  failed-this-round, never a gate on paint. */
        const val SOFT_DEADLINE_MILLIS = 7_000L
        /** Pre-merge retention per source (merge keeps
         *  MAX_PER_SOURCE; search pool stays >=40/source). */
        const val MAX_FETCHED_PER_SOURCE = 40

        /** Mega: one prolific feed (Ethereum Foundation
         *  ships its whole 653-item archive, Defiant/
         *  Bankless 100 each) must not flood the merged
         *  list and push every other source out of the
         *  cap. 20/source × 11 sources still fills 120
         *  with headroom for dead feeds. */
        const val MAX_PER_SOURCE = 12

        /**
         * Mega dedupe/quality merge, pure for tests:
         * newest first (future-dated items clamped to
         * [nowMillis] so a broken/spam date cannot pin
         * itself to the top forever), deduped by URL and
         * by normalised-title fingerprint (the same wire
         * headline from two publishers is one story —
         * the newest copy wins), capped per source, then
         * capped overall. Undated items (0) sort last.
         */
        fun mergeArticles(
            articles: List<LiveArticle>,
            nowMillis: Long,
            maxArticles: Int = MAX_ARTICLES,
            maxPerSource: Int = MAX_PER_SOURCE,
        ): List<LiveArticle> {
            val sorted = articles.sortedByDescending {
                minOf(it.publishedAtMillis, nowMillis)
            }
            val seenUrls = HashSet<String>()
            val seenTitles = HashMap<String, Long>()
            val seenTokenSets = mutableListOf<Set<String>>()
            val perSource = HashMap<String, Int>()
            val out = ArrayList<LiveArticle>(maxArticles)
            for (article in sorted) {
                if (out.size >= maxArticles) break
                if (article.url in seenUrls) continue
                // Cap before identity registration: a
                // capped-out copy must not block another
                // publisher's copy of the same story.
                val count = perSource[article.source] ?: 0
                if (count >= maxPerSource) continue
                val fingerprint = titleFingerprint(article.title)
                val words = article.title.trim()
                    .split(Regex("\\s+")).count { it.isNotBlank() }
                var duplicateOf = -1
                if (fingerprint.length >= 12 && words >= 2) {
                    val seenAt = seenTitles[fingerprint]
                    if (seenAt != null) {
                        // Short recurring titles dedupe
                        // only within 72h; long exact
                        // headlines are one story always.
                        val within72h = seenAt == 0L ||
                            article.publishedAtMillis == 0L ||
                            kotlin.math.abs(
                                seenAt - article.publishedAtMillis,
                            ) <= 72L * 60 * 60 * 1000
                        if (fingerprint.length >= 24 || within72h) {
                            duplicateOf = out.indexOfFirst {
                                titleFingerprint(it.title) == fingerprint
                            }
                        }
                    }
                }
                val tokens = titleTokens(article.title)
                if (duplicateOf < 0 && tokens.size >= 4) {
                    duplicateOf = out.indexOfFirst {
                        sameStory(titleTokens(it.title), tokens)
                    }
                }
                if (duplicateOf >= 0) {
                    // token085 (ChameleonSI): BeInCrypto full
                    // body lost to a newer excerpt copy of
                    // the same story — incomplete article.
                    // The fuller body wins the slot; the
                    // excerpt never replaces a complete one.
                    val existing = out[duplicateOf]
                    if (article.body.length > existing.body.length) {
                        perSource[existing.source] =
                            (perSource[existing.source] ?: 1) - 1
                        perSource[article.source] =
                            (perSource[article.source] ?: 0) + 1
                        seenUrls += article.url
                        out[duplicateOf] = article
                    }
                    continue
                }
                seenUrls += article.url
                if (fingerprint.length >= 12 && words >= 2) {
                    seenTitles[fingerprint] =
                        article.publishedAtMillis
                }
                if (tokens.size >= 4) seenTokenSets += tokens
                perSource[article.source] = count + 1
                out += article
            }
            return out
        }

        /** Lowercase alphanumerics only: punctuation,
         *  spacing and case differences between
         *  publishers do not make two stories. */
        fun titleFingerprint(title: String): String =
            title.lowercase(Locale.ROOT)
                .filter { it.isLetterOrDigit() }

        private val TITLE_STOPWORDS = setOf(
            "the", "a", "an", "to", "of", "in", "on", "for",
            "and", "with", "as", "at", "by", "is", "are",
            "after", "over", "says", "say",
        )

        /** Significant title words for same-story matching. */
        fun titleTokens(title: String): Set<String> =
            title.lowercase(Locale.ROOT)
                .split(Regex("[^a-z0-9]+"))
                .filter {
                    (it.length >= 3 || it.all { c -> c.isDigit() }) &&
                        it !in TITLE_STOPWORDS
                }
                .toSet()

        /** Jaccard overlap >= 0.6 over significant words. */
        fun sameStory(a: Set<String>, b: Set<String>): Boolean {
            if (a.isEmpty() || b.isEmpty()) return false
            // Headlines differing in their numbers are
            // different stories ("...number 3..." vs 4, a
            // $90k vs $100k print), however alike the words.
            val numsA = a.filter { t -> t.all { it.isDigit() } }.toSet()
            val numsB = b.filter { t -> t.all { it.isDigit() } }.toSet()
            if (numsA.isNotEmpty() && numsB.isNotEmpty() &&
                numsA != numsB
            ) {
                return false
            }
            val shared = a.intersect(b).size
            val union = a.union(b).size
            return shared * 5 >= union * 3
        }
    }


    private data class Snapshot(
        val articles: List<LiveArticle> = emptyList(),
        val bySource: Map<String, List<LiveArticle>> = emptyMap(),
        // Memoised on publish (F-N6): searchable pool and
        // its lowercase corpus are built once per publish,
        // never per access or per keystroke.
        val searchable: List<LiveArticle> = emptyList(),
        val searchCorpus: Map<String, String> = emptyMap(),
        val sourceUpdatedAt: Map<String, Long> = emptyMap(),
        val failedSources: Set<String> = emptySet(),
        val updatedAt: Long? = null,
        val error: String? = null,
        val refreshing: Boolean = false,
        val refreshFailed: Boolean = false
    ) {
        fun toState(): LearnState = LearnState(
            articles = articles,
            searchable = searchable,
            updatedAt = updatedAt,
            error = error,
            refreshing = refreshing,
            failedSources = failedSources,
            refreshFailed = refreshFailed
        )
    }

    private data class FeedResult(
        val source: LearnSources.Source,
        val articles: List<LiveArticle>?,
        val timedOut: Boolean = false
    )

    private class InFlight(
        val generation: Long,
        val deferred: Deferred<Result<List<LiveArticle>>>
    )

    // Mutex guards only the generation claim and publishes;
    // fetching happens outside it (F-N3: a forced refresh
    // during a hung round cancels that generation instead
    // of queueing behind it and returning its result).
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    @Volatile
    private var snapshot = Snapshot()

    @Volatile
    private var claimedGeneration = 0L
    private var inFlight: InFlight? = null
    private var diskCache: LearnDiskCache? = null
    // remains078: per-source og:image enrichment
    // cooldown after 403/429 — never re-hammer a
    // publisher bot wall every refresh round.
    private val enrichCooldownUntil =
        java.util.concurrent.ConcurrentHashMap<String, Long>()
    private var seeded = false
    // Batch B: the seed runs as a service-owned job (see
    // seedFromDisk); guarded by mutex like inFlight.
    private var seedInFlight: Deferred<Boolean>? = null

    private val _state = MutableStateFlow(LearnState())
    val state: StateFlow<LearnState> = _state.asStateFlow()

    /** Diagnostics only: sources that missed the soft
     *  deadline in the last round. Never shown on screen. */
    @Volatile
    var lastTimedOutSources: Set<String> = emptySet()
        private set

    /**
     * Display stamp: min sourceUpdatedAt of the sources
     * contributing to the merged list, so a partial round
     * never advances it alone (F-N1). Null until at least
     * one source has successfully returned valid articles.
     */
    val lastUpdatedAt: Long?
        get() = snapshot.updatedAt

    /**
     * Non-null for partial or complete refresh failures.
     * Consumer (F-N2): the offline banner path — UI shows
     * it via failedSources + saved articles, never raw.
     */
    val lastError: String?
        get() = snapshot.error

    val cachedArticles: List<LiveArticle>
        get() = snapshot.articles

    /** BH-113: full fetched pool, memoised in Snapshot. */
    val searchableArticles: List<LiveArticle>
        get() = snapshot.searchable

    val isStale: Boolean
        get() = !isFresh(snapshot)

    fun attachDiskCache(cache: LearnDiskCache) {
        if (diskCache == null) diskCache = cache
    }

    /** Seed from disk before the first network result:
     *  stale seed paints instantly, refresh proceeds by
     *  the TTL rules. Idempotent; a seed that lands after
     *  articles already published is dropped.
     *
     *  Batch B (cold headlines=0): the seed is a
     *  service-owned job, never the caller's. The old code
     *  set `seeded = true` before reading, in the caller's
     *  coroutine: opening Browser composed the Learn block
     *  and started the seed, tapping News disposed it
     *  mid-read, the cancellation ate the publish — and
     *  `seeded` stayed true, so the News screen's own seed
     *  call returned at once and cold search had an empty
     *  pool until the network round landed. Now caller
     *  cancellation only stops the waiting, concurrent
     *  callers share the one job, and `seeded` is set only
     *  when the job settles (published, superseded by
     *  network articles, or a definitive cache miss). */
    suspend fun seedFromDisk(): Boolean {
        val cache = diskCache ?: return false
        val deferred = mutex.withLock {
            when {
                seeded -> null
                seedInFlight != null -> seedInFlight
                else -> {
                    lateinit var job: Deferred<Boolean>
                    job = scope.async(
                        start = kotlinx.coroutines.CoroutineStart.LAZY,
                    ) {
                        try {
                            seedOnce(cache)
                        } finally {
                            mutex.withLock {
                                if (seedInFlight === job) {
                                    seedInFlight = null
                                }
                            }
                        }
                    }
                    seedInFlight = job
                    job
                }
            }
        } ?: return false
        deferred.start()
        return deferred.await()
    }

    /** One seed attempt on the service scope. Returns true
     *  only when the disk snapshot was published. */
    private suspend fun seedOnce(cache: LearnDiskCache): Boolean {
        if (snapshot.articles.isNotEmpty()) {
            mutex.withLock { seeded = true }
            return false
        }
        val cached = try {
            withContext(ioDispatcher) { cache.read() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Unexpected read failure: not a definitive miss,
            // `seeded` stays false so the next entry retries
            // instead of cold search staying empty all process.
            return false
        }
        return mutex.withLock {
            // Published, superseded, or no cache on disk:
            // all three settle the seed for this process.
            seeded = true
            if (cached == null || snapshot.articles.isNotEmpty()) {
                false
            } else {
                publishLocked(
                    buildSnapshot(
                        bySource = cached.bySource,
                        sourceUpdatedAt = cached.sourceUpdatedAt,
                        failedSources = emptySet(),
                        updatedAt = cached.updatedAt,
                        error = null,
                        refreshing = snapshot.refreshing,
                        refreshFailed = false
                    )
                )
                true
            }
        }
    }

    /**
     * The fetcher owns HTTP headers, timeouts, response-size limits and
     * redirect policy. It must throw for non-success HTTP responses.
     *
     * Progressive (fix1224 P4a): each source publishes into
     * [state] as it lands; first success paints. A source
     * past the soft deadline is failed-this-round.
     * Success: fresh articles, or the current unexpired cache.
     * Partial success: fresh merged with cached failed
     * sources; the round stays stale and the next refresh
     * refetches only stale/failed sources (F-N1).
     * Total failure: Result.failure; cachedArticles remains.
     */
    suspend fun refresh(
        force: Boolean = false
    ): Result<List<LiveArticle>> {
        val deferred = mutex.withLock {
            val current = snapshot
            val running = inFlight
            when {
                !force && isFresh(current) -> null
                running != null && !force -> running.deferred
                else -> {
                    // Force during in-flight cancels the old
                    // generation (F-N3): claiming generation+1
                    // makes every late publish from it a no-op,
                    // and this caller never waits on it.
                    val generation = ++claimedGeneration
                    val toFetch = if (force) {
                        sources
                    } else {
                        staleSources(current)
                    }
                    val started = scope.async {
                        runRound(generation, toFetch)
                    }
                    inFlight = InFlight(generation, started)
                    started
                }
            }
        } ?: return Result.success(snapshot.articles)
        return deferred.await()
    }

    private suspend fun runRound(
        generation: Long,
        toFetch: List<LearnSources.Source>
    ): Result<List<LiveArticle>> {
        var writes = 0
        val accounted = mutableSetOf<String>()
        var successes = 0
        var failures = 0
        val timedOut = mutableSetOf<String>()
        try {
            mutex.withLock {
                if (generation == claimedGeneration) {
                    publishLocked(snapshot.copy(refreshing = true))
                }
            }
            val results = Channel<FeedResult>(toFetch.size.coerceAtLeast(1))
            toFetch.forEach { source ->
                scope.launch {
                    results.trySend(fetchSource(source))
                }
            }
            var remaining = toFetch.size
            val deadlineAt = System.nanoTime() +
                softDeadlineMillis * 1_000_000L
            while (remaining > 0) {
                val waitMillis = (deadlineAt - System.nanoTime()) / 1_000_000L
                val result = if (waitMillis <= 0L) {
                    null
                } else {
                    withTimeoutOrNull(waitMillis) { results.receive() }
                }
                if (result == null) {
                    // Soft deadline (bic086, ChameleonSI:
                    // BeInCrypto still incomplete/absent):
                    // the deadline gates paint, it must not
                    // discard a source. Twenty feeds fetch +
                    // parse in parallel; a source landing
                    // past 7s under that contention was
                    // cancelled and marked failed every
                    // round, so its articles never appeared
                    // (and a cached excerpt stood forever).
                    // Missing sources keep running and
                    // publish late below; only a newer
                    // generation supersedes them.
                    val missing = toFetch.map { it.name }
                        .filter { it !in accounted }
                    timedOut += missing
                    if (missing.isNotEmpty()) {
                        collectLate(generation, missing.size, results)
                    }
                    break
                }
                remaining--
                accounted += result.source.name
                if (result.articles != null) {
                    successes++
                    if (publishSuccess(generation, result)) {
                        writes = maybePersist(generation, writes, roundEnd = false)
                    }
                } else {
                    failures++
                    if (publishFailure(generation, result.source.name)) {
                        writes = maybePersist(generation, writes, roundEnd = false)
                    }
                }
            }
            // bic086: never cancel fetch jobs here — late
            // sources publish through the collector above.
            if (generation == claimedGeneration) {
                lastTimedOutSources = timedOut
            }
            val final = mutex.withLock {
                if (generation != claimedGeneration) {
                    null
                } else {
                    // fix1224: retrying only stale/failed
                    // sources and failing again is partial
                    // success while cached articles stand;
                    // total failure is every source fetched
                    // and failed (or nothing cached at all).
                    val failed = successes == 0 && failures > 0 &&
                        (snapshot.articles.isEmpty() ||
                            toFetch.size >= sources.size)
                    val next = snapshot.copy(
                        refreshing = false,
                        refreshFailed = failed,
                        error = errorText(snapshot.failedSources.size)
                    )
                    publishLocked(next)
                    if (inFlight?.generation == generation) {
                        inFlight = null
                    }
                    next
                }
            }
            maybePersist(generation, writes, roundEnd = true)
            return when {
                final == null -> Result.success(snapshot.articles)
                final.refreshFailed -> Result.failure(
                    LearnFeedException(
                        final.error ?: "Couldn't update articles"
                    )
                )
                else -> Result.success(final.articles)
            }
        } catch (cancelled: CancellationException) {
            mutex.withLock {
                if (inFlight?.generation == generation) {
                    inFlight = null
                }
            }
            throw cancelled
        }
    }

    /** bic086: sources still running at the soft
     *  deadline publish here when they land, unless a
     *  newer generation has superseded this round. */
    private fun collectLate(
        generation: Long,
        missingCount: Int,
        results: Channel<FeedResult>,
    ) {
        scope.launch {
            repeat(missingCount) {
                val late = results.receive()
                if (late.articles != null) {
                    publishSuccess(generation, late)
                } else {
                    publishFailure(generation, late.source.name)
                }
            }
            // All late sources settled with nothing
            // published: the total failure the offline
            // banner keys on, just late.
            mutex.withLock {
                if (generation == claimedGeneration &&
                    snapshot.articles.isEmpty() &&
                    snapshot.failedSources.isNotEmpty()
                ) {
                    publishLocked(
                        snapshot.copy(
                            refreshing = false,
                            refreshFailed = true,
                            error = errorText(
                                snapshot.failedSources.size,
                            ),
                        ),
                    )
                }
            }
            maybePersist(generation, writes = 0, roundEnd = true)
        }
    }

    private suspend fun publishSuccess(
        generation: Long,
        result: FeedResult
    ): Boolean = mutex.withLock {
        if (generation != claimedGeneration) return@withLock false
        val current = snapshot
        val bySource = current.bySource.toMutableMap()
        bySource[result.source.name] = result.articles.orEmpty()
        val stamps = current.sourceUpdatedAt.toMutableMap()
        stamps[result.source.name] = clock()
        publishLocked(
            buildSnapshot(
                bySource = bySource,
                sourceUpdatedAt = stamps,
                failedSources = current.failedSources - result.source.name,
                updatedAt = null,
                error = errorText(
                    (current.failedSources - result.source.name).size
                ),
                refreshing = true,
                refreshFailed = false
            )
        )
        true
    }

    private suspend fun publishFailure(
        generation: Long,
        sourceName: String
    ): Boolean = mutex.withLock {
        if (generation != claimedGeneration) return@withLock false
        val current = snapshot
        // Articles never regress: cached articles from the
        // failed source stay in the merged list.
        val failed = current.failedSources + sourceName
        publishLocked(
            current.copy(
                failedSources = failed,
                error = errorText(failed.size),
                refreshing = true
            )
        )
        true
    }

    private fun buildSnapshot(
        bySource: Map<String, List<LiveArticle>>,
        sourceUpdatedAt: Map<String, Long>,
        failedSources: Set<String>,
        updatedAt: Long?,
        error: String?,
        refreshing: Boolean,
        refreshFailed: Boolean
    ): Snapshot {
        val merged = mergeArticles(bySource.values.flatten(), clock())
        // remains070: search pool runs the SAME dedupe
        // merge (URL + title fingerprint + same-story)
        // with wider caps — it used to distinctBy URL
        // only, so duplicate wire headlines the list
        // hid reappeared in search results.
        val searchable = mergeArticles(
            bySource.values.flatten(), clock(),
            maxArticles = 600, maxPerSource = 60,
        )
        val corpus = searchable.associate { article ->
            article.id to buildString {
                append(article.title)
                append(' ')
                append(article.summary)
                append(' ')
                append(article.source)
                append(' ')
                append(article.category)
                append(' ')
                append(article.host)
            }.lowercase(Locale.ROOT)
        }
        // Display stamp (F-N1): min stamp of contributing
        // sources; a contributing source with no stamp
        // keeps the previous stamp rather than advancing.
        val contributing = merged.map { it.source }.toSet()
        val stamps = contributing.mapNotNull { sourceUpdatedAt[it] }
        val stamp = when {
            updatedAt != null -> updatedAt
            contributing.isEmpty() -> snapshot.updatedAt
            stamps.size < contributing.size -> snapshot.updatedAt
            else -> stamps.minOrNull()
        }
        return Snapshot(
            articles = merged,
            bySource = bySource.toMap(),
            searchable = searchable,
            searchCorpus = corpus,
            sourceUpdatedAt = sourceUpdatedAt.toMap(),
            failedSources = failedSources,
            updatedAt = stamp,
            error = error,
            refreshing = refreshing,
            refreshFailed = refreshFailed
        )
    }

    private fun publishLocked(next: Snapshot) {
        snapshot = next
        _state.value = next.toState()
    }

    /** At most two disk writes per round: first publish
     *  that changes the merged list, plus round end. */
    private fun maybePersist(
        generation: Long,
        writes: Int,
        roundEnd: Boolean
    ): Int {
        if (generation != claimedGeneration) return writes
        val cache = diskCache ?: return writes
        if (writes >= 2) return writes
        if (!roundEnd && writes >= 1) return writes
        val current = snapshot
        if (current.articles.isEmpty()) return writes
        scope.launch {
            cache.write(
                bySource = current.bySource,
                sourceUpdatedAt = current.sourceUpdatedAt,
                updatedAt = current.updatedAt
            )
        }
        return writes + 1
    }

    private fun staleSources(
        current: Snapshot
    ): List<LearnSources.Source> {
        val now = clock()
        val stale = sources.filter { source ->
            val at = current.sourceUpdatedAt[source.name]
            source.name in current.failedSources ||
                at == null ||
                (now - at) !in 0L until TTL_MILLIS
        }
        return stale.ifEmpty { sources }
    }

    private fun errorText(failedCount: Int): String? = when (failedCount) {
        0 -> null
        1 -> "1 source unavailable"
        else -> "$failedCount sources unavailable"
    }

    /**
     * Pass live and bundled articles together to search both collections.
     * All query tokens must match; tokens can match different fields.
     * Original ordering is preserved.
     */
    fun search(
        articles: List<LiveArticle>,
        query: String
    ): List<LiveArticle> {
        val tokens = query.trim()
            .lowercase(Locale.ROOT)
            .split(SEARCH_WHITESPACE)
            .filter { it.isNotBlank() }
            .distinct()

        if (tokens.isEmpty()) return articles

        // Mega ranking kept; corpus memoised in Snapshot
        // (F-N6) so keystrokes never rebuild lowercase text
        // for the fetched pool.
        val corpus = snapshot.searchCorpus
        return articles.withIndex().mapNotNull { (index, article) ->
            val searchable = corpus[article.id] ?: buildString {
                append(article.title)
                append(' ')
                append(article.summary)
                append(' ')
                append(article.source)
                append(' ')
                append(article.category)
                append(' ')
                append(article.host)
            }.lowercase(Locale.ROOT)
            // Batch D: a term that occurs only in the
            // article body must still find the article.
            // Scanned on demand (ignoreCase, no lowercase
            // copy) so the memoised corpus stays small.
            if (!tokens.all {
                    searchable.contains(it) ||
                        article.body.contains(it, ignoreCase = true)
                }) {
                null
            } else {
                Triple(
                    tokens.count {
                        article.title.lowercase(Locale.ROOT).contains(it)
                    },
                    index,
                    article,
                )
            }
        }.sortedWith(
            compareByDescending<Triple<Int, Int, LiveArticle>> { it.first }
                .thenBy { it.second },
        ).map { it.third }
    }

    private suspend fun fetchSource(
        source: LearnSources.Source
    ): FeedResult {
        return try {
            val xml = fetcher(source.feedUrl)
            val parsed = RssParser.parse(xml, source)
                .sortedByDescending { it.publishedAtMillis }
                .take(MAX_FETCHED_PER_SOURCE)
            val articles = enrichImages(parsed, source)

            // An empty or incompatible feed must not erase a useful cache.
            FeedResult(
                source = source,
                articles = articles.takeIf { it.isNotEmpty() }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            FeedResult(source, null)
        }
    }

    private suspend fun enrichImages(
        articles: List<LiveArticle>,
        source: LearnSources.Source,
    ): List<LiveArticle> {
        val fetch = imageFetcher ?: return articles
        // remains078: reuse a known image by article id
        // from snapshot/disk seed — zero og fetches for
        // articles already enriched in an earlier round.
        val known = snapshot.searchable
            .mapNotNull { a -> a.imageUrl?.let { a.id to it } }
            .toMap()
        val reused = articles.map { article ->
            if (article.imageUrl == null) {
                known[article.id]?.let {
                    article.copy(imageUrl = it)
                } ?: article
            } else {
                article
            }
        }
        val cooling = (enrichCooldownUntil[source.name] ?: 0L) >
            System.currentTimeMillis()
        // Cap 6/source, sequential: the old 12-parallel
        // burst manufactured publisher 403/429s.
        val targets = if (cooling) {
            emptyList()
        } else {
            reused.take(MAX_PER_SOURCE)
                .filter { it.imageUrl == null }
                .take(6)
        }
        val found = mutableMapOf<String, String?>()
        for (article in targets) {
            try {
                found[article.id] =
                    kotlinx.coroutines.withTimeout(4_000) {
                        val html = fetch(article.url)
                        ogImageUrl(html)?.let { raw ->
                            val abs = try {
                                URI(article.url).resolve(raw)
                                    .toString()
                            } catch (_: Exception) {
                                raw
                            }
                            LearnSources.imageUri(abs, source)
                                ?.toString()
                        }
                    }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
                found[article.id] = null
                val status = e as?
                    com.chameleonsi.wallet.net.HttpStatusException
                if (status != null &&
                    (status.code == 403 || status.code == 429)
                ) {
                    val pause = maxOf(
                        status.retryAfterMillis ?: 0L,
                        3_600_000L,
                    )
                    enrichCooldownUntil[source.name] =
                        System.currentTimeMillis() + pause
                    break
                }
            }
        }
        return reused.map { article ->
            if (article.imageUrl != null) article else {
                val og = found[article.id]
                // Publisher blocks metadata fetch (U.Today
                // 403): source favicon beats an initial.
                val fallback = "https://${article.host}/apple-touch-icon.png" // .ico undecodable by Coil/BitmapFactory
                article.copy(imageUrl = og ?: fallback)
            }
        }
    }


    private fun isFresh(value: Snapshot): Boolean {
        if (value.articles.isEmpty()) return false
        if (value.failedSources.isNotEmpty()) return false
        val now = clock()
        // Every source succeeded within TTL (F-N1: partial
        // rounds stay stale). Clock corrections must not
        // keep the cache fresh indefinitely.
        return sources.all { source ->
            val at = value.sourceUpdatedAt[source.name]
            at != null && (now - at) in 0L until TTL_MILLIS
        }
    }
}


private val OG_IMAGE_TAG = Regex(
    """<meta[^>]+(?:property|name)\s*=\s*["'](?:og:image|twitter:image)["'][^>]*>""",
    RegexOption.IGNORE_CASE,
)
private val META_CONTENT_ATTR = Regex(
    """content\s*=\s*["']([^"']+)["']""",
    RegexOption.IGNORE_CASE,
)

/** images071: og:image/twitter:image from article head. */
internal fun ogImageUrl(html: String): String? {
    for (tag in OG_IMAGE_TAG.findAll(html.take(600_000))) {
        val v = META_CONTENT_ATTR.find(tag.value)
            ?.groupValues?.get(1)
            ?.replace("&amp;", "&")?.trim()
        if (!v.isNullOrBlank()) return v
    }
    return null
}

class LearnFeedException(message: String) : Exception(message)

private val SEARCH_WHITESPACE = Regex("""[\s\u00A0]+""")

/** App-wide live Learn service: one cache, one in-flight
 *  refresh, shared by the Browser block and Learn screen. */
object LearnLive {
    // Batch 10: publicHostsOnly — every redirect hop of a
    // feed fetch must stay https on a public host (the
    // batch-9 guard), so no feed can downgrade to http or
    // bounce to a LAN address. All eleven sources are https
    // public hosts; a source that stops being one fails
    // honestly and the others still publish.
    private val http = com.chameleonsi.wallet.net.HouseHttp
        .client(10, 20, publicHostsOnly = true)

    /** Idempotent disk-cache wiring (fix1224 P4a): called
     *  from rememberLearnLive with filesDir; seeding itself
     *  is service.seedFromDisk() before the first refresh. */
    fun ensureInit(filesDir: File) {
        service.attachDiskCache(
            LearnDiskCache(File(filesDir, "learn-cache"))
        )
    }

    private suspend fun fetchText(
        url: String, accept: String, cap: Int,
    ): String = kotlinx.coroutines.withContext(
        kotlinx.coroutines.Dispatchers.IO,
    ) {
        val request = okhttp3.Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", com.chameleonsi.wallet.net.MarketHttp.USER_AGENT)
            .get()
            .build()
        http.newCall(request).execute().use { response ->
            com.chameleonsi.wallet.net.MarketHttp.ensureSuccess(
                response.code, response.header("Retry-After"), url,
                System.currentTimeMillis(),
            )
            val body = response.body
                ?: throw IllegalStateException("empty response")
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16_384)
            body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > cap) {
                        throw IllegalStateException("response too large")
                    }
                }
            }
            String(out.toByteArray(), Charsets.UTF_8)
        }
    }

    val service = LearnFeedService(
        fetcher = { url ->
            fetchText(
                url,
                "application/rss+xml, application/atom+xml, application/xml, text/xml",
                2_000_000,
            )
        },
        // images071: og:image metadata only, 512 KB cap,
        // same public-host redirect guard as feeds.
        imageFetcher = { url ->
            fetchText(url, "text/html", 512_000)
        },
    )
}
