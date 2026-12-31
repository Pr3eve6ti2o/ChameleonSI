package com.chameleonsi.wallet.ui.screens

import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.ui.ClipboardGuard
import com.chameleonsi.wallet.ui.StyledQrBitmap
import com.chameleonsi.wallet.ui.WatchAccountUi
import com.chameleonsi.wallet.ui.XpubAddressPolicy
import com.chameleonsi.wallet.ui.theme.MonoFamily

/**
 * WB-5: an xpub watch account's derived receive
 * addresses beyond index 0 — title-only rows (index +
 * short address), tap one to receive on it (shipped QR,
 * copy). Derivation is public-key only
 * (XpubAddressPolicy); nothing here can sign.
 *
 * Wiring hook (Accounts/Receive, owned elsewhere): for a
 * watch account with xpub != null, an "Addresses" row in
 * Accounts.kt opens XpubAddressesScreen(watch, onBack);
 * Receive may open the same screen when the watched
 * account is xpub-backed. See INTEGRATION-HOOKS.md.
 */
@Composable
fun XpubAddressesScreen(watch: WatchAccountUi, onBack: () -> Unit) {
    val xpub = watch.xpub
    Column(
        modifier = Modifier.fillMaxSize().padding(Spacing.lg)
            .verticalScroll(rememberScrollState())
            .testTag("xpub-addresses-screen"),
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        HouseTopBar(title = stringResource(R.string.xpub_addresses), onBack = onBack)
        Text(
            stringResource(R.string.xpub_watch_only),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            // Wave37: watch-only line uncapped.
            maxLines = Int.MAX_VALUE,
        )
        if (xpub == null) {
            Text(
                stringResource(R.string.xpub_no_extended_key),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                // Wave37: error line uncapped explicit.
                maxLines = Int.MAX_VALUE,
            )
            return@Column
        }
        Text(
            stringResource(R.string.accounts_watch_address_zero_only),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = Int.MAX_VALUE,
        )
        XpubAddressList(xpub = xpub)
    }
}

@Composable
fun XpubAddressList(xpub: String) {
    var count by remember(xpub) { mutableStateOf(XpubAddressPolicy.PAGE_SIZE) }
    var selected by remember(xpub) { mutableStateOf<XpubAddressPolicy.Row?>(null) }
    val context = LocalContext.current
    // SA-01 batch12: hoisted — onClick is not composable.
    val clipLabel = stringResource(R.string.xpub_clip_label)

    when (val result = remember(xpub, count) { XpubAddressPolicy.rows(xpub, count) }) {
        is XpubAddressPolicy.Rows.Fail -> Text(
            result.reason,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
            // Wave37: failure reason uncapped.
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.testTag("xpub-addresses-error"),
        )
        is XpubAddressPolicy.Rows.Ok -> {
            val row = selected
            if (row != null) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .testTag("xpub-receive-${row.index}"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.md),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        stringResource(R.string.xpub_address_index, row.index),
                        style = MaterialTheme.typography.titleLarge,
                        // Wave24: address index explicit full ink.
                        color = MaterialTheme.colorScheme.onSurface,
                        // Wave37: index identity uncapped
                        // centred over the QR plate.
                        maxLines = Int.MAX_VALUE,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    // A-AN7: derived rows are EVM addresses, so
                    // the QR centre is the Ethereum logo (the
                    // policy owns the choice; it was hardcoded
                    // to Bitcoin here).
                    val mark = remember {
                        com.chameleonsi.wallet.ui.QrCentreMarks.bitmap(
                            context,
                            XpubAddressPolicy.qrCentreMark(),
                        )
                    }
                    val bitmap = remember(row.address, mark) {
                        StyledQrBitmap.render(row.address, mark)
                    }
                    // Wave37: QR on the house white plate
                    // with explicit ink (Receive parity),
                    // width-capped to the page so plate
                    // padding never overflows 320dp.
                    androidx.compose.material3.Surface(
                        shape = MaterialTheme.shapes.large,
                        color = com.chameleonsi.wallet.ui.theme.OverlayColors.OnImage,
                        contentColor = com.chameleonsi.wallet.ui.theme.QrCardColors.Ink,
                        border = androidx.compose.foundation.BorderStroke(
                            SizeTokens.Hairline,
                            MaterialTheme.colorScheme.outlineVariant,
                        ),
                        shadowElevation = SizeTokens.RingStroke,
                    ) {
                        androidx.compose.foundation.layout.BoxWithConstraints(
                            modifier = Modifier.padding(Spacing.md),
                        ) {
                            val qrSize = minOf(
                                SizeTokens.QrDisplay,
                                maxWidth - Spacing.xl,
                            )
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = stringResource(R.string.xpub_receive_qr),
                                modifier = Modifier.size(qrSize)
                                    .testTag("xpub-receive-qr"),
                            )
                        }
                    }
                    Text(
                        row.address,
                        style = MaterialTheme.typography.bodyMedium
                            .copy(fontFamily = MonoFamily),
                        // Wave24: address identity explicit full ink.
                        color = MaterialTheme.colorScheme.onSurface,
                        // Wave6: wrapped address lines centre
                        // under the QR, not ragged-left.
                        // Wave37: address identity uncapped.
                        maxLines = Int.MAX_VALUE,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                    HousePrimaryButton(
                        label = stringResource(R.string.xpub_copy_address),
                        testTag = "xpub-copy-address",
                        onClick = {
                            ClipboardGuard.copyPublic(
                                context, clipLabel, row.address,
                            )
                        },
                    )
                    HouseTextButton(
                        label = stringResource(R.string.xpub_all_addresses),
                        onClick = { selected = null },
                    )
                }
            } else {
                // Wave6: same group-card + house-row species
                // as every other list (dividers, chevron,
                // merged semantics, value right-aligned);
                // bare SpaceBetween rows misaligned at
                // large font and read as plain text.
                HouseGroupCard(
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        horizontal = Spacing.lg, vertical = Spacing.xs,
                    ),
                ) {
                    result.rows.forEachIndexed { index, item ->
                        HouseRow(
                            title = stringResource(
                                R.string.xpub_address_index, item.index,
                            ),
                            titleMaxLines = Int.MAX_VALUE, // Wave20: address-row identity uncapped
                            // Wave10: stacked under the title —
                            // the 45%-capped value column broke
                            // the short address into ragged
                            // right-aligned fragments at 320dp.
                            // Wave12: mono species + break
                            // only after the ellipsis — the
                            // proportional subtitle wrapped
                            // mid-token at 320/font1.3.
                            subtitle = item.shortAddress
                                .replace("...", "...\u200B"),
                            subtitleMono = true,
                            chevron = true,
                            showDivider = index != result.rows.lastIndex,
                            minHeight = SizeTokens.TouchTarget,
                            verticalPadding = Spacing.sm,
                            testTag = "xpub-address-${item.index}",
                            onClick = { selected = item },
                        )
                    }
                }
                if (result.canShowMore) {
                    HouseSecondaryButton(
                        label = stringResource(R.string.xpub_show_more),
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "xpub-show-more",
                        onClick = { count = XpubAddressPolicy.nextCount(count) },
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(Spacing.sm))
}
