package com.chameleonsi.wallet.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.chameleonsi.wallet.discover.LearnCatalog
import com.chameleonsi.wallet.discover.LearnLive
import com.chameleonsi.wallet.discover.LiveArticle
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Learn live (15 Dec 2026, ChameleonSI: "learning direct link
 * shown from the source inside this wallet, real time
 * updating itself and has search button"). Design drafted by
 * an external model via Experiential, reviewed + rebuilt lean by
 * Muse on the house kit. Fix1224 P4a: tier-1 feed body
 * when the feed carries it, else summary + Source pill;
 * publisher pages are never fetched. Allowlisted https only —
 * the parser drops anything else before it can render.
 */

internal class LearnLiveState {
    var articles by mutableStateOf<List<LiveArticle>>(emptyList())
    // BH-113: full fetched pool for search (display cap
    // must not hide fetched articles from search).
    var searchable by mutableStateOf<List<LiveArticle>>(emptyList())
    // Batch B: cold first frame is loading, never the
    // failure banner / "No articles match" — the seed and
    // first round have not settled yet.
    var loading by mutableStateOf(true)
    var refreshing by mutableStateOf(false)
    var failed by mutableStateOf(false)
    // BH-117/509: last refresh failed while saved
    // articles are on screen — say so, never silent stale.
    var offline by mutableStateOf(false)
    var updatedAt by mutableStateOf<Long?>(null)
    var refreshAction: () -> Unit = {}
    // Batch B: non-force ensure-loaded for cold search —
    // dedupes with the entry round instead of cancelling it.
    var ensureLoadedAction: () -> Unit = {}
}

@Composable
internal fun rememberLearnLive(
    enabled: Boolean = true,
): LearnLiveState {
    // Fix1224 P4a: collect the service StateFlow —
    // progressive publishes paint as each source lands,
    // disk seed paints before the first network result.
    val serviceState by LearnLive.service.state.collectAsState()
    val state = remember { LearnLiveState() }
    val scope = rememberCoroutineScope()
    val filesDir = LocalContext.current.filesDir
    LaunchedEffect(serviceState) {
        state.articles = serviceState.articles
        state.searchable = serviceState.searchable
        state.updatedAt = serviceState.updatedAt
        state.refreshing = serviceState.refreshing
        // Batch B: empty + not failed = unsettled (seed or
        // first round still to land), even in the frames
        // before `refreshing` flips true. The old
        // `&& refreshing` derivation flashed the failure
        // banner / search no-match on cold entry and read
        // as headlines=0. A settled total failure sets
        // refreshFailed, which ends loading honestly.
        state.loading = serviceState.articles.isEmpty() &&
            learnPoolUnsettled(
                serviceState.refreshing,
                serviceState.refreshFailed,
            )
        state.failed = serviceState.refreshFailed &&
            serviceState.articles.isEmpty()
        // token085 (ChameleonSI offline Retry): ANY one
        // failed source used to pin "Offline — showing
        // saved articles" forever — Retry refetched all
        // sources, one dead feed failed again, banner
        // never cleared, Retry read as broken. Offline
        // is a TOTAL refresh failure with saved articles
        // standing; a partial round is not offline.
        state.offline = serviceState.refreshFailed &&
            serviceState.articles.isNotEmpty()
    }
    // remains078: warm Coil disk cache for saved News
    // article images (host-spread, capped, staggered)
    // so offline rows show images, not initials; Learn
    // catalogue covers warmed once in the same plan.
    val warmContext = LocalContext.current
    val warmUrls = remember(serviceState.searchable) {
        com.chameleonsi.wallet.discover.NewsImageWarmPolicy.plan(
            serviceState.searchable.map { it.imageUrl } +
                com.chameleonsi.wallet.discover.LearnCatalog
                    .articles.map { it.imageUrl },
        )
    }
    LaunchedEffect(warmUrls) {
        if (warmUrls.isEmpty()) return@LaunchedEffect
        val loader = coil.Coil.imageLoader(warmContext)
        for (url in warmUrls) {
            loader.enqueue(
                coil.request.ImageRequest.Builder(warmContext)
                    .data(url).size(168, 168)
                    .diskCachePolicy(
                        coil.request.CachePolicy.ENABLED,
                    )
                    .networkCachePolicy(
                        coil.request.CachePolicy.ENABLED,
                    )
                    .build(),
            )
            kotlinx.coroutines.delay(120)
        }
    }
    LaunchedEffect(enabled) {
        // Learn catalogue is local/evergreen: composing it
        // must not fetch News/blog feeds (toggle coherence).
        if (!enabled) return@LaunchedEffect
        LearnLive.ensureInit(filesDir)
        LearnLive.service.seedFromDisk()
        if (LearnLive.service.isStale) {
            // Non-force entry dedupes via the generation
            // claim: Browser block + Learn screen share
            // one round, second screen paints from state.
            LearnLive.service.refresh()
        }
    }
    state.refreshAction = {
        scope.launch {
            // Explicit refresh is forced: during a hung
            // round it cancels that generation (F-N3)
            // instead of returning its result.
            LearnLive.service.refresh(force = true)
        }
    }
    state.ensureLoadedAction = {
        scope.launch {
            LearnLive.ensureInit(filesDir)
            LearnLive.service.seedFromDisk()
            if (LearnLive.service.isStale) {
                LearnLive.service.refresh()
            }
        }
    }
    return state
}

@Composable
internal fun learnRelativeTime(publishedAtMillis: Long, nowMillis: Long): String {
    if (publishedAtMillis <= 0L) return ""
    val diff = nowMillis - publishedAtMillis
    return when {
        diff < 60_000L -> stringResource(R.string.learn_now)
        diff < 3_600_000L -> stringResource(R.string.learn_minutes_ago, diff / 60_000L)
        diff < 86_400_000L -> stringResource(R.string.learn_hours_ago, diff / 3_600_000L)
        diff < 604_800_000L -> stringResource(R.string.learn_days_ago, diff / 86_400_000L)
        else -> SimpleDateFormat("d MMM", Locale.US).format(Date(publishedAtMillis))
    }
}

/** RETEST10H VA-26: headlines cap at two lines — the
 *  3-line headline pushed the source/time line to the card
 *  edge where it half-cropped. Two lines + a protected
 *  source line, card height from content. (Supersedes the
 *  DEEPTEST C 3-line cap; coordinator: update
 *  DeepTestFixesCTest's expected value to 2.) */
internal const val LEARN_HEADLINE_MAX_LINES = 2

/** Source/time (live) and category/time (bundled) may wrap
 *  to two lines and are never cropped: rows size to content
 *  (heightIn min only, top-aligned), no fixed card height. */
internal const val LEARN_SOURCE_MAX_LINES = 2

@Composable
internal fun learnUpdatedLabel(updatedAt: Long?): String? =
    updatedAt?.let {
        // remains078: a stale stamp names its date —
        // yesterday 23:50 must not read as today.
        val now = System.currentTimeMillis()
        val sameDay = SimpleDateFormat("yyyyMMdd", Locale.US)
            .format(Date(it)) ==
            SimpleDateFormat("yyyyMMdd", Locale.US)
                .format(Date(now))
        val stamp = if (sameDay) {
            SimpleDateFormat("HH:mm", Locale.US).format(Date(it))
        } else {
            SimpleDateFormat("d MMM HH:mm", Locale.US)
                .format(Date(it))
        }
        val base = stringResource(R.string.learn_updated, stamp)
        // BH-113: stale headlines never present as fresh.
        if (com.chameleonsi.wallet.ui.BatchGPolicy.newsIsStale(
                it, System.currentTimeMillis(),
            )
        ) {
            "$base · May be out of date"
        } else {
            base
        }
    }

/** News and Learn are separate columns (ChameleonSI
 *  27 Dec): News = all 20 live RSS sources as before,
 *  including Ethereum Foundation, Bitcoin Core,
 *  Bankless, Kraken and Gemini blog/announcement
 *  feeds. Learn = educational catalogue only; those
 *  feeds belong to News, never Learn. recheck076:
 *  the 0.10.68 exclusion filter that hid five News
 *  sources everywhere is deleted. */
internal enum class ArticleSection { NEWS, LEARN }

internal fun List<LiveArticle>.forSection(
    section: ArticleSection,
): List<LiveArticle> = when (section) {
    ArticleSection.LEARN -> LearnCatalog.articles
    ArticleSection.NEWS -> this
}

/** Browser-tab block: section + Search, 4 headlines. */
@Suppress("LongMethod") // one block: header + states
@Composable
internal fun LearnLiveBlock(
    section: ArticleSection = ArticleSection.NEWS,
    onOpenLearn: (focusSearch: Boolean) -> Unit,
    // C2: the reader gets the shown list + tapped index so
    // scrolling continues into the next articles in order.
    onOpenArticle: (List<LiveArticle>, Int) -> Unit,
) {
    val state = rememberLearnLive(
        enabled = section == ArticleSection.NEWS,
    )
    val tagPrefix = if (section == ArticleSection.LEARN) "learn" else "news"
    // Wave19 capture: stamp broke mid-word squeezed
    // beside Search at 320dp/font2.0 — at large font
    // the stamp stacks under the header row whole.
    val stackedHeader = LocalDensity.current.fontScale > 1.15f
    // Wave33: hoisted — semantics lambda is not composable.
    val searchLabel = stringResource(R.string.learn_search_articles)
    // Wave40: header/Search align first line at large font.
    if (stackedHeader) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
        ) {
            HouseSectionLabel(
                stringResource(
                    if (section == ArticleSection.LEARN) {
                        R.string.discover_learn
                    } else {
                        R.string.discover_news
                    },
                ),
                // BH-801: header is a real 48dp door to
                // News, not inert text at the fold.
                modifier = Modifier.heightIn(min = SizeTokens.TouchTarget)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button) { onOpenLearn(false) }
                    .padding(vertical = Spacing.sm),
            )
            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .testTag("$tagPrefix-search-btn")
                    // Wave30: ripple clipped + paired primary ink.
                    .clip(MaterialTheme.shapes.large)
                    .clickable(
                        interactionSource = null,
                        indication = androidx.compose.material3.ripple(
                            color = MaterialTheme.colorScheme.primary,
                        ),
                        role = Role.Button,
                    ) { onOpenLearn(true) }
                    .heightIn(min = SizeTokens.TouchTarget)
                    // Wave33: search verb one TalkBack
                    // node (icon + word were two stops).
                    .semantics(mergeDescendants = true) {
                        contentDescription = searchLabel
                    }
                    .padding(horizontal = Spacing.sm),
                verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
            ) {
                Icon(
                    AppIcons.SearchOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(SizeTokens.GlyphSmall),
                )
                Spacer(Modifier.width(Spacing.xs))
                Text(
                    stringResource(R.string.learn_search),
                    // Wave33: search verb bodyMedium,
                    // wraps whole (labelLarge 1-line
                    // softWrap=false clipped at font2.0).
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
        (if (section == ArticleSection.NEWS) {
            learnUpdatedLabel(state.updatedAt)
        } else null)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.testTag("$tagPrefix-updated"),
            )
        }
    } else Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
    ) {
        HouseSectionLabel(
                stringResource(
                    if (section == ArticleSection.LEARN) {
                        R.string.discover_learn
                    } else {
                        R.string.discover_news
                    },
                ),
                // BH-801: header is a real 48dp door to
                // News, not inert text at the fold.
                modifier = Modifier.heightIn(min = SizeTokens.TouchTarget)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button) { onOpenLearn(false) }
                    .padding(vertical = Spacing.sm),
            )
        Spacer(Modifier.weight(1f))
        (if (section == ArticleSection.NEWS) {
            learnUpdatedLabel(state.updatedAt)
        } else null)?.let {
            // Wave14: freshness stamp full ink.
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                // Wave19: stamp takes the squeeze and
                // wraps whole; Search verb never cuts.
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.weight(1f, fill = false)
                    .testTag("$tagPrefix-updated"),
            )
            Spacer(Modifier.width(Spacing.sm))
        }
        Row(
            modifier = Modifier
                .testTag("$tagPrefix-search-btn")
                // Wave30: ripple clipped + paired primary ink.
                .clip(MaterialTheme.shapes.large)
                .clickable(
                    interactionSource = null,
                    indication = androidx.compose.material3.ripple(
                        color = MaterialTheme.colorScheme.primary,
                    ),
                    role = Role.Button,
                ) { onOpenLearn(true) }
                .heightIn(min = SizeTokens.TouchTarget)
                // Wave33: search verb one TalkBack node.
                .semantics(mergeDescendants = true) {
                    contentDescription = searchLabel
                }
                .padding(horizontal = Spacing.sm),
            verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.SearchOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(SizeTokens.GlyphSmall),
            )
            Spacer(Modifier.width(Spacing.xs))
            Text(
                stringResource(R.string.learn_search),
                // Wave33: search verb whole — bodyMedium
                // wraps, no 1-line clip.
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = Int.MAX_VALUE,
            )
        }
    }
    if (state.offline && section == ArticleSection.NEWS) {
        HouseBanner(
            text = stringResource(R.string.learn_offline_saved),
            actionLabel = stringResource(R.string.common_retry),
            actionTestTag = "news-offline-retry",
            onAction = { state.refreshAction() },
        )
    }
    val sectionArticles = state.articles.forSection(section)
    when {
        section == ArticleSection.NEWS && state.loading && sectionArticles.isEmpty() -> HouseGroupCard {
            repeat(3) { index ->
                LearnSkeletonRow(showDivider = index < 2)
            }
        }
        sectionArticles.isNotEmpty() -> {
            val top = sectionArticles.take(4)
            HouseGroupCard {
                top.forEachIndexed { index, article ->
                    LiveArticleRow(
                        tagPrefix = tagPrefix,
                        article = article,
                        showDivider = index < top.lastIndex,
                        onClick = { onOpenArticle(sectionArticles, index) },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                HouseTextButton(
                    label = stringResource(R.string.learn_all_articles),
                    testTag = "discover-$tagPrefix-all",
                    onClick = { onOpenLearn(false) },
                )
            }
        }
        else -> {
            // regression065: bundled articles removed —
            // Learn is real articles only; failure is an
            // honest banner + Retry, never filler content.
            HouseBanner(
                text = stringResource(R.string.learn_couldnt_update),
                actionLabel = stringResource(R.string.common_retry),
                actionTestTag = "$tagPrefix-retry",
                onAction = { state.refreshAction() },
            )
        }
    }
}

@Composable
// Wave40: skeleton thumb align matches loaded row Top.
private fun LearnSkeletonRow(showDivider: Boolean) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .heightIn(min = SizeTokens.ThumbRowHeight)
                .padding(vertical = Spacing.md),
            verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(SizeTokens.LearnThumb)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Spacer(Modifier.width(Spacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier.fillMaxWidth(0.85f).height(Spacing.lg)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Spacer(Modifier.height(Spacing.sm))
                Box(
                    modifier = Modifier.fillMaxWidth(0.4f).height(Spacing.md)
                        .clip(MaterialTheme.shapes.extraSmall)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
            }
        }
        if (showDivider) {
            HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
internal fun LiveArticleRow(
    tagPrefix: String = "learn",
    article: LiveArticle,
    showDivider: Boolean,
    onClick: () -> Unit,
) {
    // Wave30: failed thumb falls back to the source
    // initial (was a blank outlineVariant slab).
    var thumbFailed by remember(article.id, article.imageUrl) {
        mutableStateOf(false)
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .testTag("$tagPrefix-live-row-${article.id}")
                // Wave31: article row ripple clipped to
                // card radius + paired onSurface ink.
                .clip(MaterialTheme.shapes.medium)
                .clickable(
                    interactionSource = null,
                    indication = androidx.compose.material3.ripple(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    role = Role.Button, onClick = onClick,
                )
                // BH-S21: headline/source merge into button.
                .semantics(mergeDescendants = true) {}
                .heightIn(min = SizeTokens.ThumbRowHeight)
                .padding(vertical = Spacing.md),
            // VA-26: top-aligned, height from content — the
            // thumbnail never constrains headline + source.
            verticalAlignment = Alignment.Top,
        ) {
            // Visual1h: always reserve the thumb column so
            // imageless rows align with imaged rows.
            Box(
                modifier = Modifier.size(SizeTokens.LearnThumb)
                    .clip(MaterialTheme.shapes.extraSmall)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            ) {
                // images071: initial stays under the image
                // while loading (was blank slab = looked missing).
                if (true) {
                    Text(
                        article.source.take(1).uppercase(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                if (article.imageUrl != null && !thumbFailed) {
                    AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(article.imageUrl).size(168, 168)
                                .diskCachePolicy(
                                    coil.request.CachePolicy.ENABLED,
                                )
                                .networkCachePolicy(
                                    coil.request.CachePolicy.ENABLED,
                                )
                                .crossfade(true).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        // Wave30: error -> initial fallback above.
                        onError = { thumbFailed = true },
                        modifier = Modifier.matchParentSize(),
                    )
                }
            }
            Spacer(Modifier.width(Spacing.md))
            Column(modifier = Modifier.weight(1f).padding(end = Spacing.sm)) {
                Text(
                    article.title,
                    // Wave10: step down at large font so
                    // the 2-line cap holds whole headlines
                    // (capture ellipsis 320/font2, 360/1.3).
                    style = if (LocalDensity.current.fontScale > 1.15f) {
                        MaterialTheme.typography.titleSmall
                    } else {
                        MaterialTheme.typography.titleMedium
                    },
                    // Wave26: headline identity explicit ink.
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = LEARN_HEADLINE_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(Spacing.xs))
                val rel = learnRelativeTime(
                    article.publishedAtMillis, System.currentTimeMillis(),
                )
                Text(
                    if (rel.isEmpty()) {
                        stringResource(
                            R.string.learn_source_time,
                            article.source, article.category,
                        )
                    } else stringResource(R.string.learn_source_time, article.source, rel),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface /* Wave14: provenance/trust full ink */,
                    maxLines = LEARN_SOURCE_MAX_LINES,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                AppIcons.ChevronRightOutline,
                // SA-29: the row is the button; the chevron
                // must not duplicate its label.
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(SizeTokens.GlyphSmall),
            )
        }
        if (showDivider) {
            HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

/**
 * Batch B cold pool: with no articles yet, the pool is
 * unsettled until a round settles as a total failure —
 * the seed/first round may still land, so the screen
 * shows the skeleton (and search waits on it) instead of
 * a failure or no-match verdict. Once articles exist the
 * caller stops asking; a refresh over saved articles is
 * the offline/refreshing chrome, not loading.
 */
internal fun learnPoolUnsettled(
    refreshing: Boolean,
    refreshFailed: Boolean,
): Boolean = refreshing || !refreshFailed

/**
 * PEPE search fix (adjacent): searching while the live
 * feed FAILED with no articles loaded must show the
 * failure, not "No articles match" — a dead feed is not
 * a search miss. With cached articles loaded, a miss is
 * a genuine no-match over what is on the device.
 */
internal fun learnSearchShowsFailure(
    searching: Boolean,
    failed: Boolean,
    articleCount: Int,
    liveShownCount: Int,
): Boolean = searching && failed && articleCount == 0 && liveShownCount == 0

/** Full Learn screen: REDO C4 lazy keyed list, chrome scrolls away
 * (MF2-21: only 2 articles in viewport with pinned chrome). */
@Composable
private fun LearnColdSearchEffect(
    searching: Boolean,
    empty: Boolean,
    refreshing: Boolean,
    failed: Boolean,
    ensureLoaded: () -> Unit,
) {
    LaunchedEffect(searching, empty, refreshing, failed) {
        if (searching && empty && !refreshing && !failed) {
            ensureLoaded()
        }
    }
}

@Composable
internal // header/Search align; skeleton thumb align; search/refresh align;
// updated stamp disclosure uncapped; source chip row align;
// wrapLabel chips identity uncapped (REDO C4 lazy list).
@Suppress("LongParameterList", "LongMethod") // hoisted list state
fun LearnScreen(
    section: ArticleSection = ArticleSection.NEWS,
    focusSearch: Boolean,
    onBack: () -> Unit,
    onOpenArticle: (List<LiveArticle>, Int) -> Unit,
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    source: String? = null,
    onSourceChange: (String?) -> Unit = {},
    scrollState: androidx.compose.foundation.ScrollState =
        androidx.compose.foundation.rememberScrollState(),
    // BH-112: hoisted by Discover so reader Back restores
    // position; default keeps standalone callers working.
    listState: androidx.compose.foundation.lazy.LazyListState? = null,
) {
    val state = rememberLearnLive(
        enabled = section == ArticleSection.NEWS,
    )
    val sectionArticles = remember(state.articles, section) {
        state.articles.forSection(section)
    }
    val sectionSearchable = remember(state.searchable, section) {
        state.searchable.forSection(section)
    }
    // remains070: section-prefixed testTags — News and
    // Learn screens shared learn-* tags, so UI tests
    // could match the wrong section's node.
    val tagPrefix = if (section == ArticleSection.LEARN) "learn" else "news"
    val sources = remember(sectionArticles) { sectionArticles.map { it.source }.distinct() }
    val categories = remember(sectionArticles) { sectionArticles.map { it.category }.distinct() }
    var category by remember(section) { mutableStateOf<String?>(null) }
    val searching = query.isNotBlank()
    val liveShown = remember(sectionArticles, sectionSearchable, query, source, category) {
        // BH-113: searching covers the full fetched pool.
        val pool = if (searching && sectionSearchable.isNotEmpty()) {
            sectionSearchable
        } else {
            sectionArticles
        }
        val byCategory = if (category == null) pool else pool.filter { it.category == category }
        val bySource = if (source == null) byCategory else byCategory.filter { it.source == source }
        if (searching) LearnLive.service.search(bySource, query) else bySource
    }
    // Batch B: searching a cold, empty pool starts the load
    // itself — search must work cold, not only after the
    // entry round happens to land. Guarded to the unsettled
    // empty state: the first keystroke fires it, the
    // refreshing flag then blocks re-fires per keystroke,
    // and a settled failure keeps its Retry banner instead
    // of retry-looping. Seed and round publish into the
    // same state, so results filter in as headlines land.
    LearnColdSearchEffect(
        searching && section == ArticleSection.NEWS,
        state.articles.isEmpty(),
        state.refreshing, state.failed,
    ) { state.ensureLoadedAction() }
    // BH-402: worst combo + keyboard collapses list chrome
    // so articles keep the viewport.
    val collapseChrome = com.chameleonsi.wallet.ui.BatchGPolicy
        .collapseListChrome(
            androidx.compose.ui.platform.LocalConfiguration.current
                .screenWidthDp,
            LocalDensity.current.fontScale,
            WindowInsets.ime.getBottom(LocalDensity.current) > 0,
        )
    val fallbackListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val effectiveListState = listState ?: fallbackListState
    LazyColumn(state = effectiveListState,
        // Batch D: no imePadding here — the scaffold
        // bottom bar already consumes the IME inset
        // (AppRoot windowInsetsPadding(ime)), so padding
        // again collapsed the list viewport to the chrome
        // alone: News search showed a blank white screen
        // with results below the fold (crossverify050
        // capture 234, "bitcoin" -> no visible results).
        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.lg)
            .testTag("$tagPrefix-list"),
        // R7 (fix1224): rows uncompressed — spacedBy(md)
        // + md row padding on skeleton/live/bundled
        // together (~107dp pitch, ~5 rows/screen;
        // skeleton pitch = loaded pitch).
        verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        item(key = "news-chrome") {
            Column(modifier = Modifier.padding(bottom = Spacing.md),
                verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
                HouseTopBar(
                    title = stringResource(
                        if (section == ArticleSection.LEARN) {
                            R.string.discover_learn
                        } else {
                            R.string.discover_news
                        },
                    ),
                    onBack = onBack,
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top, // search/refresh align
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    val learnFocus = remember { androidx.compose.ui.focus.FocusRequester() }
                    LaunchedEffect(focusSearch) { if (focusSearch) runCatching { learnFocus.requestFocus() } }
                    HouseSearchField(value = query, onValueChange = onQueryChange,
                        placeholder = stringResource(R.string.learn_search_articles),
                        modifier = Modifier.weight(1f).focusRequester(learnFocus),
                        testTag = "$tagPrefix-search-field")
                    if (section == ArticleSection.NEWS) Box(Modifier.testTag("$tagPrefix-refresh").clip(MaterialTheme.shapes.large)
                        .clickable(role = Role.Button) { state.refreshAction() }
                        .size(SizeTokens.TouchTarget), contentAlignment = Alignment.Center) {
                        if (state.refreshing) {
                            androidx.compose.material3.CircularProgressIndicator(
                                modifier = Modifier.size(SizeTokens.IconGlyph).testTag("$tagPrefix-refreshing"))
                        } else Icon(AppIcons.RefreshOutline,
                            contentDescription = stringResource(R.string.learn_refresh_articles),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(SizeTokens.IconGlyph))
                    }
                }
                if (!collapseChrome && categories.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    HouseSelectChip(label = stringResource(R.string.discover_all), wrapLabel = true,
                        selected = category == null, testTag = "$tagPrefix-cat-all",
                        onClick = { category = null })
                    categories.forEach { name ->
                        HouseSelectChip(label = name, wrapLabel = true, selected = category == name,
                            testTag = "$tagPrefix-cat-$name", onClick = { category = name })
                    }
                    Spacer(Modifier.width(Spacing.lg))
                }
                if (!collapseChrome) Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    HouseSelectChip(label = stringResource(R.string.discover_all), wrapLabel = true,
                        selected = source == null, testTag = "$tagPrefix-chip-all",
                        onClick = { onSourceChange(null) })
                    sources.forEach { name ->
                        HouseSelectChip(label = name, wrapLabel = true, selected = source == name,
                            testTag = "$tagPrefix-chip-$name", onClick = { onSourceChange(name) })
                    }
                    Spacer(Modifier.width(Spacing.lg))
                }
                if (!collapseChrome) (if (section == ArticleSection.NEWS) {
            learnUpdatedLabel(state.updatedAt)
        } else null)?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("$tagPrefix-updated"))
                }
                if (section == ArticleSection.NEWS && state.offline) {
                    HouseBanner(
                        text = stringResource(R.string.learn_offline_saved),
                        actionLabel = stringResource(R.string.common_retry),
                        actionTestTag = "$tagPrefix-offline-retry",
                        onAction = { state.refreshAction() },
                    )
                }
            }
        }
        when {
            section == ArticleSection.NEWS && state.loading && sectionArticles.isEmpty() -> itemsIndexed(List(4){it}, key={_,i->"skel-$i"}) { index,_ ->
                LearnSkeletonRow(showDivider = index < 3) }
            liveShown.isNotEmpty() -> itemsIndexed(liveShown, key = { _, a -> a.id }, contentType = { _, _ -> "news-article" }) { index, article ->
                LiveArticleRow(tagPrefix = tagPrefix, article = article, showDivider = index < liveShown.lastIndex,
                    onClick = { onOpenArticle(liveShown, index) }) }
            section == ArticleSection.NEWS && learnSearchShowsFailure(searching, state.failed, state.articles.size, liveShown.size) ->
                item(key="news-fail") { HouseBanner(text = stringResource(R.string.learn_couldnt_update),
                    actionLabel = stringResource(R.string.common_retry), actionTestTag = "$tagPrefix-retry",
                    onAction = { state.refreshAction() }) }
            searching -> item(key="news-empty") { HouseStateBlock(
                heading = stringResource(R.string.learn_no_articles_match), headingTestTag = "$tagPrefix-empty",
                compact = true, actionLabel = stringResource(R.string.learn_clear_search),
                onAction = { onQueryChange(""); onSourceChange(null) }) }
            section == ArticleSection.LEARN -> item(key="learn-empty-catalogue") {
                HouseStateBlock(heading = stringResource(R.string.learn_no_articles_match),
                    headingTestTag = "$tagPrefix-empty", compact = true,
                    actionLabel = stringResource(R.string.learn_clear_search),
                    onAction = { onQueryChange(""); onSourceChange(null) }) }
            else -> item(key="news-fail2") { HouseBanner(text = stringResource(R.string.learn_couldnt_update),
                actionLabel = stringResource(R.string.common_retry), actionTestTag = "$tagPrefix-retry",
                onAction = { state.refreshAction() }) }
        }
        item(key="news-end") { Spacer(Modifier.height(Spacing.xl)) }
    }
}

/**
 * News reader (23 Dec reels, fix1224 P4a): full-screen
 * page per article, swipe up for next, no timer, no
 * count/hint row. Tier-1 body when the feed carries it,
 * else summary; floating Source pill opens the article
 * inside the wallet. Pager tracks article id across
 * progressive publishes (F-N4). Inner verticalScroll
 * stays for long body — swipe-to-next at page bottom;
 * TalkBack gets a Next action + page semantics instead
 * of the deleted count cue. Back returns to the list.
 */
@Suppress("LongMethod") // reader pager + source state
@Composable
internal fun LiveArticleReader(
    section: ArticleSection = ArticleSection.NEWS,
    articles: List<LiveArticle>,
    startIndex: Int,
    onBack: () -> Unit,
    // RETEST10H VA-27: report source-page WebView occupancy
    // so the scaffold can hide the bottom nav (see
    // DiscoverScreen for the AppRoot wiring).
    onWebViewOpenChange: (Boolean) -> Unit = {},
) {
    var readingSource by remember {
        mutableStateOf<LiveArticle?>(null)
    }
    // remains070: Source tap must never dead-end
    // silently (www/bare host mismatch used to no-op).
    var sourceBlocked by remember { mutableStateOf(false) }
    val tagPrefix = if (section == ArticleSection.LEARN) "learn" else "news"
    LaunchedEffect(readingSource) {
        onWebViewOpenChange(readingSource != null)
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { onWebViewOpenChange(false) }
    }
    readingSource?.let { article ->
        // RECHECK2: article links load inside the wallet.
        InAppBrowserScreen(
            title = article.source,
            url = article.url,
            viewOnlyNote = null,
            onBack = { readingSource = null },
        )
        return
    }
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        initialPage = startIndex.coerceIn(0, (articles.size - 1).coerceAtLeast(0)),
        pageCount = { articles.size + 1 },
    )
    // F-N4: identity is the article id, not the position.
    var currentId by remember {
        mutableStateOf(articles.getOrNull(startIndex)?.id)
    }
    val latestArticles by rememberUpdatedState(articles)
    val scope = rememberCoroutineScope()
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            latestArticles.getOrNull(page)?.let { currentId = it.id }
            sourceBlocked = false
        }
    }
    LaunchedEffect(articles) {
        val index = articles.indexOfFirst { it.id == currentId }
        if (index >= 0 && index != pagerState.currentPage) {
            pagerState.scrollToPage(index)
        }
    }
    // Hero prefetch page+2 at display size, no composition.
    val context = LocalContext.current
    val density = LocalDensity.current
    val screenWidthDp =
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
    LaunchedEffect(pagerState.settledPage, articles) {
        val target = articles.getOrNull(pagerState.settledPage + 2)
        val imageUrl = target?.imageUrl ?: return@LaunchedEffect
        val widthPx = with(density) { screenWidthDp.dp.roundToPx() }
        val heightPx = with(density) {
            SizeTokens.ArticleHeroHeight.roundToPx()
        }
        coil.Coil.imageLoader(context).enqueue(
            coil.request.ImageRequest.Builder(context)
                .data(imageUrl)
                .size(widthPx, heightPx)
                .crossfade(false)
                .build()
        )
    }
    val newsLabel = stringResource(
        if (section == ArticleSection.LEARN) {
            R.string.discover_learn
        } else {
            R.string.discover_news
        },
    )
    val nextLabel = stringResource(R.string.send_next)
    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.lg),
    ) {
        HouseTopBar(title = newsLabel, onBack = onBack)
        if (sourceBlocked) {
            Text(
                stringResource(R.string.learn_source_unavailable),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("$tagPrefix-source-blocked"),
            )
        }
        androidx.compose.foundation.pager.VerticalPager(
            state = pagerState,
            beyondViewportPageCount = 1,
            modifier = Modifier.weight(1f).fillMaxWidth()
                .testTag("$tagPrefix-reels-pager"),
        ) { page ->
            if (page < articles.size) {
                val article = articles[page]
                ArticlePage(
                    tagPrefix = tagPrefix,
                    article = article,
                    isStart = page == startIndex,
                    index = page,
                    newsLabel = newsLabel,
                    nextLabel = nextLabel,
                    onNext = {
                        scope.launch {
                            pagerState.animateScrollToPage(
                                (page + 1).coerceAtMost(articles.size)
                            )
                        }
                    },
                    onReadAtSource = {
                        // remains070: www/bare variants of
                        // the article host are the same
                        // publisher; Learn catalogue hosts
                        // are not in LearnSources, so exact
                        // host equality alone dead-ended.
                        val uri = Uri.parse(article.url)
                        val host = uri.host?.lowercase()
                        val articleHost = article.host.lowercase()
                        val samePublisher = host != null && (
                            host == articleHost ||
                                host.endsWith(".$articleHost") ||
                                articleHost.endsWith(".$host")
                            )
                        if (uri.scheme == "https" &&
                            (samePublisher ||
                                com.chameleonsi.wallet.discover
                                    .LearnSources
                                    .isAllowedArticleUrl(article.url))
                        ) {
                            sourceBlocked = false
                            readingSource = article
                        } else {
                            sourceBlocked = true
                        }
                    },
                )
            } else {
                ReaderEndCard(tagPrefix = tagPrefix, section = section, onBack = onBack)
            }
        }
    }
}

@Composable
private fun ArticlePage(
    tagPrefix: String,
    article: LiveArticle,
    isStart: Boolean,
    index: Int,
    newsLabel: String,
    nextLabel: String,
    onNext: () -> Unit,
    onReadAtSource: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(
                    remember(article.id) { ScrollState(0) }
                )
                .padding(
                    top = Spacing.md,
                    // Last line clears the pill.
                    bottom = SizeTokens.TouchTarget + Spacing.md,
                )
                .semantics {
                    contentDescription = "$newsLabel, ${article.source}"
                    customActions = listOf(
                        CustomAccessibilityAction(nextLabel) {
                            onNext()
                            true
                        }
                    )
                },
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            LiveArticleCard(
                tagPrefix = tagPrefix,
                article = article,
                isStart = isStart,
                index = index,
            )
        }
        SourcePill(
            tagPrefix = tagPrefix,
            article = article,
            isStart = isStart,
            index = index,
            onClick = onReadAtSource,
            modifier = Modifier.align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(bottom = Spacing.sm),
        )
    }
}

@Composable
private fun ReaderEndCard(tagPrefix: String, section: ArticleSection, onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize()
            .padding(
                top = Spacing.lg,
                bottom = SizeTokens.TouchTarget + Spacing.md,
            )
            .testTag("$tagPrefix-reader-end"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Text(
            stringResource(R.string.news_up_to_date),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        HouseSecondaryButton(
            label = stringResource(
                if (section == ArticleSection.LEARN) {
                    R.string.discover_learn
                } else {
                    R.string.discover_news
                },
            ),
            modifier = Modifier.fillMaxWidth(),
            testTag = "$tagPrefix-reader-back",
            onClick = onBack,
        )
    }
}

/** Floating Source pill (fix1224 item 12, Batch B):
 *  still the small, light floating button ChameleonSI asked
 *  for — a short tonal pill, not a full-width bar — but
 *  the visual itself is now the full 48dp touch target
 *  (was a 42dp visual whose only full-height node was an
 *  invisible hit area; the visible/text node measured
 *  17.9dp and read as too small to tap). Light tonal pair
 *  (primaryContainer/onPrimaryContainer, contrast
 *  >=4.5:1 in Light/Dark/Night; dark is the tonal
 *  equivalent, not a white slab). The merged semantics
 *  node is the OUTER node, so the pill's accessibility
 *  bounds are the pill bounds, not the text bounds.
 *  No fade/shrink on scroll; pressed feedback without
 *  layout shift. */
@Composable
private fun SourcePill(
    tagPrefix: String,
    article: LiveArticle,
    isStart: Boolean,
    index: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val talkBack = stringResource(
        R.string.learn_read_at_source, article.source,
    )
    Box(
        modifier = modifier
            .heightIn(min = SizeTokens.TouchTarget)
            .widthIn(min = SizeTokens.TouchTarget)
            .testTag(
                if (isStart) "$tagPrefix-read-source"
                else "$tagPrefix-read-source-$index"
            )
            // Batch B: merge on the outer node so the
            // reported bounds are the 48dp pill, and the
            // click/role inside merge into that same node.
            .semantics(mergeDescendants = true) {
                contentDescription = talkBack
            }
            .clip(androidx.compose.foundation.shape.CircleShape)
            .clickable(
                interactionSource = null,
                indication = androidx.compose.material3.ripple(
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = SizeTokens.TouchTarget)
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                AppIcons.LinkOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(SizeTokens.IconGlyph),
            )
            Spacer(Modifier.width(Spacing.sm))
            Text(
                stringResource(R.string.learn_source_pill),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun LiveArticleCard(
    tagPrefix: String,
    article: LiveArticle,
    isStart: Boolean,
    index: Int,
) {
    // VH-323/709: a failed hero keeps its reserved slot
    // (source initial inside) — collapsing it mid-scroll
    // jumped every article below by the hero height and
    // read as broken scrolling. No image at all = no slot
    // (known at first composition, nothing to jump).
    var heroFailed by remember(article.id, article.imageUrl) {
        mutableStateOf(false)
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        if (article.imageUrl != null) {
        Box(Modifier.fillMaxWidth().height(SizeTokens.ArticleHeroHeight)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center) {
            if (heroFailed) {
                Text(
                    article.source.take(1).uppercase(),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            } else {
            val density = LocalDensity.current
            val screenWidthDp = androidx.compose.ui.platform
                .LocalConfiguration.current.screenWidthDp
            AsyncImage(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(article.imageUrl)
                    .size(
                        with(density) { screenWidthDp.dp.roundToPx() },
                        with(density) {
                            SizeTokens.ArticleHeroHeight.roundToPx()
                        },
                    )
                    // Fade reads as lag on pager pages.
                    .crossfade(false)
                    .build(),
                // Decorative: the headline below is the label.
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { heroFailed = true },
                modifier = Modifier.fillMaxWidth()
                    .height(SizeTokens.ArticleHeroHeight)
                    .clip(MaterialTheme.shapes.medium)
                    .matchParentSize(),
            )
            }
        }
        }
        val rel = learnRelativeTime(
            article.publishedAtMillis, System.currentTimeMillis(),
        )
        // Attribution line stays always (tier-1 boundary).
        Text(
            if (rel.isEmpty()) {
                stringResource(R.string.learn_source_time, article.source, article.host)
            } else {
                stringResource(
                    R.string.learn_reader_source_time_host,
                    article.source, rel, article.host,
                )
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag(
                if (isStart) "$tagPrefix-reader-source" else "$tagPrefix-reader-source-$index",
            ),
        )
        Text(
            article.title,
            // VH-709: headlineSmall (22/28) — headlineMedium
            // (30/36) made a 144.8dp box for 4 lines.
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
                .testTag(
                    if (isStart) "$tagPrefix-reader-title" else "$tagPrefix-reader-title-$index",
                ),
        )
        // Complete text when the feed carries it (tier 1);
        // excerpt-only feeds show the summary honestly and
        // the Source pill carries the rest. Key points are
        // dropped: they duplicated summary sentences.
        if (article.body.isNotBlank()) {
            article.body.split("\n\n").forEach { paragraph ->
                Text(
                    paragraph,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        } else if (article.summary.isNotBlank()) {
            Text(
                article.summary,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
