package com.chameleonsi.wallet.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.theme.HubTint
import com.chameleonsi.wallet.ui.theme.HubTintColors
import com.chameleonsi.wallet.ui.theme.SizeTokens
import com.chameleonsi.wallet.ui.theme.Spacing

/**
 * More: a clean normal menu — quick actions, then three
 * groups in one grammar (section label, flat title-only
 * rows): Wallet destinations, Security (approvals + the
 * password-unlock switch), App (Settings, Additional
 * features, About). Settings holds settings only; every
 * wallet destination's one home is here. onDapps is
 * retained for call-site compatibility and deliberately
 * unused — Browser is a tab, not a More row.
 */
@Composable
fun MoreScreen(
    vm: WalletViewModel,
    onReceive: () -> Unit,
    onScan: () -> Unit,
    onActivity: () -> Unit,
    onDapps: () -> Unit,
    onNfts: () -> Unit,
    onPositions: () -> Unit,
    onAccounts: () -> Unit,
    onContacts: () -> Unit,
    onApprovals: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    // C2: Additional features > Mini features toggles.
    onAdditionalFeatures: () -> Unit = {},
) {
    val miniFeatures by vm.miniFeatures.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            // Anatomy package (VH-620): More fits above the
            // 68dp nav — top pad sm (was lg), xl gaps -> lg,
            // tile 80, toggle 64 (DefenseToggleRow). Password
            // row predicted fully above fold, >=12dp spare.
            .padding(
                start = Spacing.lg, end = Spacing.lg,
                top = Spacing.sm, bottom = Spacing.lg,
            )
            .testTag("more-screen"),
    ) {
        // RETEST10H VA-31: no gear duplicate of the Settings row.
        // Connect3h: tab roots share the big-title header
        // (Send/Swap/Receive/More); HouseTopBar is sub-screens.
        HouseBigTitleHeader(title = stringResource(R.string.nav_more))
        Spacer(Modifier.height(Spacing.sm))

        val quickActions = listOf(
            MoreLaunch(stringResource(R.string.common_receive), AppIcons.ReceiveOutline, "more-receive", onReceive),
            MoreLaunch(stringResource(R.string.portfolio_scan), AppIcons.QrCode, "more-scan", onScan),
            MoreLaunch(stringResource(R.string.common_activity), AppIcons.Clock, "more-activity", onActivity),
        )
        BoxWithConstraints(Modifier.fillMaxWidth().testTag("more-quick-actions")) {
            // VA-17: three actions, laid out as three. The
            // fit check is for the real three (was sized
            // for a phantom fourth): if translated/enlarged
            // labels cannot fit a third-width cell, fall
            // back to two per row instead of clipping.
            val measurer = rememberTextMeasurer()
            val style = MaterialTheme.typography.labelLarge
            val widest = quickActions.maxOf { measurer.measure(it.title, style).size.width }
            val cell = (maxWidth - Spacing.sm * 2) / 3
            // Wave8: 0.88 measurer safety, same as
            // HouseQuickAction — rendered Inter is wider
            // than the measurer, so an exact-fit label
            // ellipsised in the three-across row.
            val threeFit = cell >= SizeTokens.TouchTarget &&
                widest <= with(androidx.compose.ui.platform.LocalDensity.current) {
                    cell.roundToPx() * 0.88f
                }
            // BATCH8 CRASH FIX (HIGH, deterministic on
            // 0.10.13): this was a FlowRow of weighted
            // HouseQuickAction cells. HouseQuickAction's
            // root is BoxWithConstraints (a
            // SubcomposeLayout), and FlowLayout queries
            // minIntrinsicWidth of its children
            // (FlowLayout.mainAxisMin) — intrinsic
            // measurement of a SubcomposeLayout throws
            // IllegalStateException, killing the app the
            // moment More composed. A plain Row never
            // asks children for intrinsics: weighted
            // cells are measured with exact widths.
            // Same VA-17 layout: three across when the
            // labels fit, else 2 + 1 (third cell keeps
            // half width via the weighted spacer).
            if (threeFit) {
                // Wave41: quick tile row align first line at large font.
                Row(
                    verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) androidx.compose.ui.Alignment.Top else androidx.compose.ui.Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    quickActions.forEach { item ->
                        HouseQuickAction(
                            icon = item.icon,
                            label = item.title,
                            onClick = item.action,
                            enabled = true,
                            modifier = Modifier.weight(1f),
                            // Anatomy: tile 80 total (48 disc).
                            discSize = SizeTokens.QuickTileDisc,
                            testTag = item.tag,
                        )
                    }
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    // Wave41: quick tile row align first line at large font.
                    Row(
                        verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) androidx.compose.ui.Alignment.Top else androidx.compose.ui.Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        quickActions.take(2).forEach { item ->
                            HouseQuickAction(
                                icon = item.icon,
                                label = item.title,
                                onClick = item.action,
                                enabled = true,
                                modifier = Modifier.weight(1f),
                                // Anatomy: tile 80 total (48 disc).
                                discSize = SizeTokens.QuickTileDisc,
                                testTag = item.tag,
                            )
                        }
                    }
                    // Wave41: quick tile row align first line at large font.
                    Row(
                        verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) androidx.compose.ui.Alignment.Top else androidx.compose.ui.Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        val item = quickActions[2]
                        HouseQuickAction(
                            icon = item.icon,
                            label = item.title,
                            onClick = item.action,
                            enabled = true,
                            modifier = Modifier.weight(1f),
                            // Anatomy: tile 80 total (48 disc).
                            discSize = SizeTokens.QuickTileDisc,
                            testTag = item.tag,
                        )
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(Modifier.height(Spacing.lg))
        HouseSectionLabel(stringResource(R.string.more_wallet))
        Spacer(Modifier.height(Spacing.sm))
        // Keep routes flat like Settings; only the switches share a filled panel.
        // C2: NFTs/Positions rows exist only while their Mini
        // features switch is on — off is absent, not disabled.
        if (com.chameleonsi.wallet.ui.MiniFeaturesPolicy.showNfts(miniFeatures)) {
            MoreDestination(
                stringResource(R.string.nav_nfts), AppIcons.Collectibles,
                "more-nfts", onNfts,
                discColor = HubTintColors.baseFor(HubTint.VIOLET),
            )
        }
        if (com.chameleonsi.wallet.ui.MiniFeaturesPolicy.showPositions(miniFeatures)) {
            MoreDestination(
                stringResource(R.string.common_positions), AppIcons.ChartBar,
                "more-positions", onPositions,
                discColor = HubTintColors.baseFor(HubTint.INDIGO),
            )
        }
        MoreDestination(
            stringResource(R.string.common_accounts), AppIcons.WalletOutline,
            "more-accounts", onAccounts,
            discColor = HubTintColors.baseFor(HubTint.TEAL),
        )
        MoreDestination(
            stringResource(R.string.common_contacts), AppIcons.Users,
            "more-contacts", onContacts,
            discColor = HubTintColors.baseFor(HubTint.SLATE),
        )
        Spacer(Modifier.height(Spacing.md))
        HouseSectionLabel(stringResource(R.string.portfolio_security))
        Spacer(Modifier.height(Spacing.sm))
        MoreDestination(
            stringResource(R.string.common_token_approvals), AppIcons.ShieldCheck,
            "more-approvals", onApprovals,
            discColor = HubTintColors.baseFor(HubTint.INDIGO),
        )
        PasswordUnlockRow(vm)
        Spacer(Modifier.height(Spacing.md))
        HouseSectionLabel(stringResource(R.string.settings_app_group))
        Spacer(Modifier.height(Spacing.sm))
        MoreDestination(
            stringResource(R.string.nav_settings), AppIcons.SettingsOutline,
            "more-settings", onSettings,
            discColor = HubTintColors.baseFor(HubTint.SLATE),
        )
        // C2: Additional features (Mini features only),
        // before About. INDIGO, not SLATE: Settings directly
        // above is SLATE, and adjacent rows sharing a disc
        // tint read as one group (HubTint cycle rule).
        MoreDestination(
            stringResource(R.string.more_additional_features),
            AppIcons.ExploreOutline,
            "more-additional-features", onAdditionalFeatures,
            discColor = HubTintColors.baseFor(HubTint.INDIGO),
        )
        // DEEPTEST E: About — what this wallet is, in
        // icon+title+subtitle rows (About.kt). A plain
        // menu row like the rest; the Advanced fact
        // block in Settings is unchanged.
        MoreDestination(
            stringResource(R.string.settings_about), AppIcons.CheckBadge,
            "more-about", onAbout,
            discColor = HubTintColors.baseFor(HubTint.TEAL),
        )
    }
}

@Composable
private fun MoreDestination(
    title: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
    // VA-17: hub-tint family hue per row (indigo/violet/
    // teal/slate), not the allocation chart palette —
    // chart rank hues as menu discs were rainbow noise
    // with no meaning. Colour stays; noise goes.
    discColor: androidx.compose.ui.graphics.Color,
) {
    HouseRow(
        title = title,
        titleMaxLines = Int.MAX_VALUE, // Wave20: row identity title uncapped, row grows
        leading = { SettingsIconDisc(icon, discColor, SizeTokens.IconDisc) },
        chevron = true,
        // VA-01: menu rows 64 -> RowMinHeight 56dp.
        minHeight = SizeTokens.RowMinHeight,
        verticalPadding = Spacing.sm,
        testTag = tag,
        onClick = onClick,
    )
}

private data class MoreLaunch(
    val title: String,
    val icon: ImageVector,
    val tag: String,
    val action: () -> Unit,
)

/**
 * RC2 password on/off. The switch means "ask for my password
 * when opening the app". Off requires the current password and
 * a plain warning; the vault stays encrypted at rest and the
 * password still exists for sensitive checks.
 */
@androidx.compose.runtime.Composable
private fun PasswordUnlockRow(vm: WalletViewModel) {
    val required by vm.passwordUnlockRequired.collectAsState()
    var pending by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<Boolean?>(null)
    }
    var password by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf("")
    }
    var error by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf<String?>(null)
    }
    // VA-14 title-only: the switch itself is the state
    // (and its semantics announce on/off); the subtitle
    // merely restated it in words.
    DefenseToggleRow(
        title = stringResource(R.string.more_password_unlock),
        checked = required,
        tag = "more-password-unlock",
        // Last row of the Security group: no divider — the
        // App label below is the group separation, matching
        // every other More group (destination rows carry no
        // dividers at all).
        divider = false,
        icon = AppIcons.Key,
        iconColor = HubTintColors.baseFor(HubTint.VIOLET),
    ) { on ->
        error = null
        password = ""
        pending = on
    }
    val wrongPasswordText = stringResource(R.string.more_wrong_password_try_again)
    // One close path: dismissing outside the dialog used to
    // keep the typed password and the stale error in state;
    // only Cancel/toggle cleared them.
    fun closeDialog() {
        pending = null
        password = ""
        error = null
    }
    pending?.let { turningOn ->
        HouseDialog(
            onDismissRequest = { closeDialog() },
            title = if (turningOn) stringResource(R.string.more_turn_password_on) else stringResource(R.string.more_turn_password_off),
            text = {
                Column {
                    Text(
                        if (turningOn) {
                            stringResource(R.string.more_password_on_body)
                        } else {
                            stringResource(R.string.more_password_off_body)
                        },
// Wave25: explicit full ink.
                        color = MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(Spacing.md))
                    com.chameleonsi.wallet.ui.HouseField(
                        value = password,
                        onValueChange = { password = it; error = null },
                        label = stringResource(R.string.more_current_password),
                        passwordField = true,
                        visualTransformation =
                            androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("more-password-field"),
                    )
                    error?.let {
                        Spacer(Modifier.height(Spacing.sm))
                        Text(
                            it,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            // Wave8: a wrong-password line
                            // announces itself (banner/field
                            // live-region species).
                            modifier = Modifier.testTag("more-password-error")
                                .semantics {
                                    liveRegion =
                                        androidx.compose.ui.semantics.LiveRegionMode.Assertive
                                },
                        )
                    }
                }
            },
            confirmButton = {
                HousePrimaryButton(
                    label = if (turningOn) stringResource(R.string.more_turn_on) else stringResource(R.string.more_turn_off),
                    // Empty confirm used to submit and answer
                    // "wrong password"; disabled-while-empty is
                    // the fingerprint/contacts grammar.
                    enabled = password.isNotEmpty(),
                    fillWidth = false,
                    testTag = "more-password-confirm",
                    onClick = {
                        if (vm.setPasswordUnlockRequired(
                                turningOn, password.toCharArray(),
                            )
                        ) {
                            closeDialog()
                        } else {
                            error = wrongPasswordText
                        }
                    },
                )
            },
            dismissButton = {
                HouseTextButton(
                    label = stringResource(R.string.common_cancel),
                    testTag = "more-password-cancel",
                    onClick = { closeDialog() },
                )
            },
        )
    }
}
