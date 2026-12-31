package com.chameleonsi.wallet.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.market.ChartRange
import com.chameleonsi.wallet.ui.Haptics
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.rememberHapticPerformer
import com.chameleonsi.wallet.ui.theme.AlphaTokens
import com.chameleonsi.wallet.ui.theme.ChainColors
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing
import com.chameleonsi.wallet.ui.theme.asFigures
import com.chameleonsi.wallet.ui.theme.chainTextColor
import java.math.BigDecimal

/**
 * Fix1224 P3 (row 7): the CELO token-page anatomy, extracted
 * once and rendered by every token host (EVM detail, unified
 * family, non-EVM detail). All copy arrives as parameters
 * resolved via stringResource at the call site or from
 * resources here — no hardcoded user strings (SA-01).
 * Hosts keep their existing testTags via the tag holders:
 * renaming a tag is a test break, not a cleanup.
 */

/** Identity-row tags (tag-preservation exception, readJ 1.2). */
data class TokenIdentityTags(
    val row: String,
    val chip: String? = null,
    val chevron: String? = null,
)

/**
 * CELO identity: icon, name (titleLarge, 2 lines), symbol +
 * network tint chip + status word, chevron when tappable.
 * Modifier order preserved from the CELO extraction source.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TokenIdentityRow(
    name: String,
    symbol: String,
    chipText: String?,
    chipChainId: Long?,
    statusText: String?,
    statusColor: Color?,
    onTap: (() -> Unit)?,
    tags: TokenIdentityTags,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .heightIn(min = SizeTokens.TouchTarget)
            .then(
                if (onTap != null) {
                    Modifier.clickable(role = Role.Button) { onTap() }
                } else {
                    Modifier
                },
            )
            // Batch D: the row speaks as ONE identity
            // ("Celo CELO"), so assistive/acceptance
            // measurement reads the row's own bounds
            // (name line, y~154 live) instead of latching
            // onto the symbol text node below it (y220) —
            // the acc04 "identity y=220 vs ref 154" species.
            .semantics(mergeDescendants = true) {
                contentDescription =
                    if (name.equals(symbol, ignoreCase = true)) {
                        name
                    } else {
                        "$name $symbol"
                    }
            }
            .testTag(tags.row),
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon()
        Column(modifier = Modifier.weight(1f)) {
            Text(
                name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            FlowRow(
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                val deduped = chipText != null &&
                    (name.equals(chipText, ignoreCase = true) || symbol.equals(chipText, ignoreCase = true))
                Text(
                    if (deduped || chipText == null) symbol else "$symbol ·",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (chipText != null && !deduped) {
                    Spacer(Modifier.width(Spacing.xs))
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = (chipChainId?.let { ChainColors.forChain(it) }
                            ?: MaterialTheme.colorScheme.onSurfaceVariant)
                            .copy(alpha = AlphaTokens.Tint),
                        modifier = tags.chip?.let { Modifier.testTag(it) }
                            ?: Modifier,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(
                                horizontal = Spacing.sm, vertical = Spacing.xs,
                            ),
                        ) {
                            chipChainId?.let { chainId ->
                                ChainDot(chainId)
                                Spacer(Modifier.width(Spacing.xs))
                            }
                            Text(
                                chipText,
                                style = MaterialTheme.typography.labelMedium,
                                color = chipChainId?.let { chainTextColor(it) }
                                    ?: MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
                statusText?.let { status ->
                    Spacer(Modifier.width(Spacing.sm))
                    Text(
                        status,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusColor
                            ?: MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * CELO price hero: figure (weight 1f, never clipped), change
 * pill + range label, optional Low/High line, one freshness
 * line. [stackChange] is the large-font stacking rule.
 */
@Composable
fun TokenPriceHero(
    priceText: String?,
    priceSpoken: String?,
    change: BigDecimal?,
    rangeLabel: String?,
    lowHighText: String?,
    freshnessText: String?,
    testTag: String?,
    stackChange: Boolean = false,
    freshnessTag: String? = null,
) {
    Column(
        modifier = testTag?.let { Modifier.testTag(it) } ?: Modifier,
    ) {
        val changeRow: @Composable () -> Unit = {
            change?.let { value ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ChangePill(value)
                    rangeLabel?.let { label ->
                        Spacer(Modifier.width(Spacing.xs))
                        Text(
                            label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (stackChange) {
            priceText?.let { text ->
                Text(
                    text,
                    style = heroFigureStyle(text),
                    maxLines = 2,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = priceSpoken?.let { spoken ->
                        Modifier.semantics { contentDescription = spoken }
                    } ?: Modifier,
                )
            }
            changeRow()
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                priceText?.let { text ->
                    Text(
                        text,
                        style = heroFigureStyle(text),
                        maxLines = 2,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).then(
                            priceSpoken?.let { spoken ->
                                Modifier.semantics {
                                    contentDescription = spoken
                                }
                            } ?: Modifier,
                        ),
                    )
                }
                changeRow()
            }
        }
        lowHighText?.let { line ->
            Spacer(Modifier.size(Spacing.xs))
            Text(
                line,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        freshnessText?.let { line ->
            Spacer(Modifier.size(Spacing.xs))
            Text(
                line,
                // Wave14: price freshness full ink.
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = freshnessTag?.let { Modifier.testTag(it) }
                    ?: Modifier,
            )
        }
    }
}

/** Pill tags per host (explicit: prefixes cannot reproduce all). */
data class TokenPillTags(
    val send: String?,
    val swap: String?,
    val receive: String?,
    val more: String?,
    val sendReason: String? = null,
)

/**
 * Exactly four tinted wide pills in CELO order
 * Send/Swap/Receive/More, every host, every kind. Swap is
 * always present — hosts route it to a venue or an honest
 * unavailable sheet, never a missing/dead pill.
 */
@Composable
fun TokenActionPills(
    onSend: () -> Unit,
    onSwap: () -> Unit,
    onReceive: () -> Unit,
    onMore: () -> Unit,
    tags: TokenPillTags,
    sendEnabled: Boolean = true,
    sendDisabledReason: String? = null,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            HouseQuickAction(
                icon = AppIcons.SendOutline,
                label = stringResource(R.string.nav_send),
                onClick = onSend,
                enabled = sendEnabled,
                testTag = tags.send,
                modifier = Modifier.weight(1f),
                style = HouseQuickActionStyle(tinted = true, widePill = true),
                discSize = SizeTokens.ActionPillHeight,
            )
            HouseQuickAction(
                icon = AppIcons.SwapOutline,
                label = stringResource(R.string.nav_swap),
                onClick = onSwap,
                enabled = true,
                testTag = tags.swap,
                modifier = Modifier.weight(1f),
                style = HouseQuickActionStyle(tinted = true, widePill = true),
                discSize = SizeTokens.ActionPillHeight,
            )
            HouseQuickAction(
                icon = AppIcons.ReceiveOutline,
                label = stringResource(R.string.common_receive),
                onClick = onReceive,
                enabled = true,
                testTag = tags.receive,
                modifier = Modifier.weight(1f),
                style = HouseQuickActionStyle(tinted = true, widePill = true),
                discSize = SizeTokens.ActionPillHeight,
            )
            HouseQuickAction(
                icon = AppIcons.MoreVertOutline,
                label = stringResource(R.string.nav_more),
                onClick = onMore,
                enabled = true,
                testTag = tags.more,
                modifier = Modifier.weight(1f),
                style = HouseQuickActionStyle(tinted = true, widePill = true),
                discSize = SizeTokens.ActionPillHeight,
            )
        }
        // 25 Dec token orders: no "No balance to send"
        // text under the pills — the disabled Send pill
        // itself is the state. [sendDisabledReason] stays
        // in the signature for hosts/tests, unrendered.
    }
}

/** Position-panel tags per host. */
data class TokenPositionTags(
    val panel: String?,
    val amount: String? = null,
    val fiat: String? = null,
)

/**
 * CELO position panel: surfaceVariant, amount-FIRST hero,
 * fiat under it, account scope + share rows when known,
 * host notes (incomplete/bridged/cost-basis) verbatim.
 * [zeroAmountText] renders the compact one-line zero state.
 */
@Composable
fun TokenPositionPanel(
    amountText: String,
    fiatText: String?,
    accountScope: String?,
    shareText: String?,
    tags: TokenPositionTags,
    zeroAmountText: String? = null,
    notes: @Composable () -> Unit = {},
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
            .then(tags.panel?.let { Modifier.testTag(it) } ?: Modifier),
    ) {
        Column(
            modifier = Modifier.padding(
                horizontal = Spacing.lg, vertical = Spacing.md,
            ),
            verticalArrangement = Arrangement.spacedBy(Spacing.xs),
        ) {
            if (zeroAmountText != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HouseSectionLabel(
                        stringResource(R.string.portfolio_your_position),
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        zeroAmountText,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                notes()
            } else {
                HouseSectionLabel(
                    stringResource(R.string.portfolio_your_position),
                )
                accountScope?.let { scope ->
                    Text(
                        scope,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    amountText,
                    // CELO extraction: titleLarge amount figure.
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = tags.amount?.let { Modifier.testTag(it) }
                        ?: Modifier,
                )
                fiatText?.let { fiat ->
                    Text(
                        fiat,
                        style = MaterialTheme.typography.bodyMedium.asFigures(),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = tags.fiat?.let { Modifier.testTag(it) }
                            ?: Modifier,
                    )
                }
                shareText?.let { share ->
                    Text(
                        share,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                notes()
            }
        }
    }
}

/** Chart-control tags per host. */
data class TokenChartTags(
    val range: String,
    val mode: String,
)

/**
 * Range segment + Candles/Line toggle, one row (CELO).
 * Toggle renders iff candles are available (>= 2 at the
 * host); the data feeding it is fixed in the loaders (R3).
 */
@Composable
fun TokenChartControls(
    range: ChartRange,
    onRange: (ChartRange) -> Unit,
    candlesAvailable: Boolean,
    candleMode: Boolean,
    onToggleCandles: () -> Unit,
    tags: TokenChartTags,
    modeDescription: String? = null,
) {
    val haptics = rememberHapticPerformer()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
    ) {
        val range24hLabel = stringResource(R.string.portfolio_range_24h)
        val range7dLabel = stringResource(R.string.portfolio_range_7d)
        val range30dLabel = stringResource(R.string.portfolio_range_30d)
        HouseCompactSegment(
            items = listOf(range24hLabel, range7dLabel, range30dLabel),
            selected = when (range) {
                ChartRange.H24 -> range24hLabel
                ChartRange.D7 -> range7dLabel
                ChartRange.D30 -> range30dLabel
            },
            onSelect = { label ->
                haptics.perform(Haptics.Action.SEGMENT)
                onRange(
                    when (label) {
                        range7dLabel -> ChartRange.D7
                        range30dLabel -> ChartRange.D30
                        else -> ChartRange.H24
                    },
                )
            },
            modifier = Modifier.weight(1f),
            equalWeight = true,
            testTag = tags.range,
        )
        if (candlesAvailable) {
            HouseTextButton(
                label = if (candleMode) {
                    stringResource(R.string.portfolio_chart_line)
                } else {
                    stringResource(R.string.portfolio_chart_candles)
                },
                pill = true,
                testTag = tags.mode,
                modifier = modeDescription?.let { description ->
                    Modifier.semantics { contentDescription = description }
                } ?: Modifier,
                onClick = {
                    haptics.perform(Haptics.Action.SEGMENT)
                    onToggleCandles()
                },
            )
        }
    }
}
