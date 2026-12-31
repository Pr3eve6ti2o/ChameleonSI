package com.chameleonsi.wallet.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.theme.HubTint
import com.chameleonsi.wallet.ui.theme.HubTintColors
import com.chameleonsi.wallet.ui.theme.Spacing

/**
 * C2 (ChameleonSI, 20 Dec 2026): Additional features holds ONLY
 * the Mini features sub-section — Send to many, News,
 * Positions and NFTs, each on/off, all on by default. The
 * other extras removed on 15 Dec stay removed; nothing else
 * belongs on this screen. Title-only rows; the switch is the
 * state and announces on/off.
 */
@Composable
fun AdditionalFeaturesScreen(
    vm: WalletViewModel,
    onBack: () -> Unit,
) {
    val features by vm.miniFeatures.collectAsState()
    var confirmScreenshots by remember { mutableStateOf(false) }
    if (confirmScreenshots) {
        HouseDialog(
            onDismissRequest = { confirmScreenshots = false },
            title = stringResource(R.string.mini_allow_screenshots_title),
            text = { Text(stringResource(R.string.mini_allow_screenshots_body)) },
            confirmButton = { HouseTextButton(label = stringResource(R.string.common_allow), onClick = { confirmScreenshots = false; vm.setMiniAllowScreenshots(true) }) },
            dismissButton = { HouseTextButton(label = stringResource(R.string.common_cancel), onClick = { confirmScreenshots = false }) },
        )
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = Spacing.lg, vertical = Spacing.lg)
            .testTag("additional-features-screen"),
    ) {
        HouseTopBar(
            title = stringResource(R.string.more_additional_features),
            onBack = onBack,
        )
        Spacer(Modifier.height(Spacing.md))
        HouseSectionLabel(stringResource(R.string.mini_features))
        Spacer(Modifier.height(Spacing.sm))
        HouseGroupCard {
            DefenseToggleRow(
                title = stringResource(R.string.send_to_many),
                checked = features.sendToMany,
                tag = "mini-send-to-many",
                icon = AppIcons.SendOutline,
                iconColor = HubTintColors.baseFor(HubTint.INDIGO),
            ) { vm.setMiniSendToMany(it) }
            DefenseToggleRow(
                title = stringResource(R.string.discover_news),
                checked = features.news,
                tag = "mini-news",
                icon = AppIcons.ExploreOutline,
                iconColor = HubTintColors.baseFor(HubTint.TEAL),
            ) { vm.setMiniNews(it) }
            DefenseToggleRow(
                title = stringResource(R.string.common_positions),
                checked = features.positions,
                tag = "mini-positions",
                icon = AppIcons.ChartBar,
                iconColor = HubTintColors.baseFor(HubTint.INDIGO),
            ) { vm.setMiniPositions(it) }
            DefenseToggleRow(
                title = stringResource(R.string.nav_nfts),
                checked = features.nfts,
                tag = "mini-nfts",
                divider = false,
                icon = AppIcons.Collectibles,
                iconColor = HubTintColors.baseFor(HubTint.VIOLET),
            ) { vm.setMiniNfts(it) }
        }
        Spacer(Modifier.height(Spacing.xl))
        HouseSectionLabel(stringResource(R.string.settings_privacy))
        Spacer(Modifier.height(Spacing.sm))
        HouseGroupCard {
            // ChameleonSI 25 Dec 2026: secure-screen screenshot
            // toggle, OFF by default. Recovery phrase and
            // unlock stay blocked even when ON.
            DefenseToggleRow(
                title = stringResource(R.string.mini_allow_screenshots),
                checked = features.allowScreenshots,
                tag = "mini-allow-screenshots",
                divider = false,
                icon = AppIcons.Eye,
                iconColor = HubTintColors.baseFor(HubTint.TEAL),
            ) { if (it) confirmScreenshots = true else vm.setMiniAllowScreenshots(false) }
        }
        Spacer(Modifier.height(Spacing.xl))
    }
}
