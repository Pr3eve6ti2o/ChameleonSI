package com.chameleonsi.wallet.ui.screens

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.safeGetInt
import com.chameleonsi.wallet.ui.HouseSheet
import com.chameleonsi.wallet.ui.houseSheetPadding

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.chameleonsi.wallet.qr.AddressValidation
import com.chameleonsi.wallet.ui.Haptics
import com.chameleonsi.wallet.ui.HouseField
import com.chameleonsi.wallet.ui.SettingsHubPolicy
import com.chameleonsi.wallet.ui.SettingsSubScreen
import com.chameleonsi.wallet.ui.icons.AppIcons
import com.chameleonsi.wallet.ui.theme.asHeading
import com.chameleonsi.wallet.ui.WalletViewModel
import com.chameleonsi.wallet.ui.rememberHapticPerformer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.chameleonsi.wallet.ui.theme.Spacing
import com.chameleonsi.wallet.ui.theme.asMono
import com.chameleonsi.wallet.ui.theme.SizeTokens

/**
 * DU-4 (deep-UI rebuild, spec §5.9): Settings is a hub —
 * the Astryx sectioned-navigation pattern. The old single
 * scroll (~30 controls: toggles, navigation pill-buttons,
 * paragraphs and the raw custom-network form inline) is
 * re-homed, not redesigned: the hub is five rows, each
 * opening a sub-screen holding that section's controls
 * (same strings, testTags, handlers). Wallet destinations
 * live in More only (VA-31); the onAccounts/onApprovals/
 * onDiscover parameters below are retained for call-site
 * compatibility and deliberately unused — wiring them to
 * hub rows again would recreate the duplicate homes.
 * Rare/destructive actions (change
 * password, reveal phrase) sit at the bottom of the
 * Security & privacy sub-screen, never on the hub.
 *
 * G27's deep links keep their contract: a focusSection key
 * now opens the sub-screen holding that section
 * (SettingsHubPolicy.routeForFocus) instead of scrolling
 * to it — the same destination, reached directly.
 */
@Composable
fun SettingsScreen(
    vm: WalletViewModel,
    onBack: () -> Unit,
    onApprovals: () -> Unit = {},
    // G5: route to the Defense System report surface.
    onDefense: () -> Unit = {},
    // UPSTREAM-DATA Batch 1: route to the Licences screen.
    onLicences: () -> Unit = {},
    // G21: route to the Discover directory.
    onDiscover: () -> Unit = {},
    // G25: route to the price-alerts centre.
    // G28: routes to the contact pages — the list, or one
    // contact's page (by address) from a book row tap.
    onContacts: () -> Unit = {},
    onOpenContact: (String) -> Unit = {},
    // DU-4: the Accounts overlay (which also hosts the
    // watch-only section) joins the hub as its first row.
    onAccounts: () -> Unit = {},
    // G27: a global-search action can ask the screen to open
    // on one section (a key from GlobalSearchPolicy's
    // SettingsSection routes). Null — every manual arrival —
    // changes nothing.
    focusSection: String? = null,
    onFocusConsumed: () -> Unit = {},
    // UI2-11 fix round: the holder that keeps the sub-screen
    // forms' drafts alive across the section switch below.
    // AppRoot owns it (one level above every disposal
    // boundary the forms sit behind — this switch, the tab
    // switch, the Accounts overlay); the default covers
    // callers that host the screen on their own.
    saveableStateHolder: SaveableStateHolder = rememberSaveableStateHolder(),
    // QA2-007: true when AppRoot hosts this screen AS a tab
    // root — the hub then renders no "← Back" (there is no
    // screen beneath a tab root to go back to; the button
    // only ever bounced to Portfolio). Sub-screen backs are
    // unaffected: they return to the hub, a real destination.
    isTabRoot: Boolean = false,
    // BH-609: fingerprint discoverability/enable in Security.
    biometricAvailable: Boolean = false,
    onRequestBiometricReseal: (onCipher: (javax.crypto.Cipher?) -> Unit) -> Unit = { it(null) },
    // BH-210: report sub-screen state so AppRoot can hide the
    // bottom nav on sub-screens like every other overlay.
    onSubScreenOpenChange: (Boolean) -> Unit = {},
) {
    var message by remember { mutableStateOf<String?>(null) }
    var subScreen by remember {
        mutableStateOf(SettingsHubPolicy.routeForFocus(focusSection))
    }
    LaunchedEffect(focusSection) {
        if (focusSection != null) {
            SettingsHubPolicy.routeForFocus(focusSection)?.let { subScreen = it }
            onFocusConsumed()
        }
    }
    // D9: sub-screens live inside the Settings tab, so
    // AppRoot's overlay BackHandler never sees them and
    // system back exited the app from Security/Contacts/
    // etc. Back returns to the hub; the hub keeps the
    // platform default.
    androidx.activity.compose.BackHandler(enabled = subScreen != null) {
        subScreen = null
    }
    LaunchedEffect(subScreen) { onSubScreenOpenChange(subScreen != null) }

    // UI2-11 fix round: every sub-screen branch composes
    // inside the holder, keyed by its section. The first
    // build relied on bare rememberSaveable in the forms,
    // and VM verification proved what the mechanism
    // actually is: a value is written to the saved-state
    // registry when the activity saves it (recreation
    // survived), but a branch that leaves composition at
    // this switch is disposed unsaved — both drafts read
    // empty on return. The provider is the piece that
    // saves a leaving branch and restores it on re-entry;
    // the holder lives above the switch (AppRoot owns it),
    // so the drafts also survive the tab switch and the
    // Accounts overlay. Only rememberSaveable state is
    // retained by the mechanism — the credential forms in
    // these sections are plain remember and still die with
    // their screen, exactly as designed.
    when (subScreen) {
        null -> SettingsHubContent(
            vm = vm,
            message = message,
            onBack = onBack,
            onOpenSubScreen = { subScreen = it },
            isTabRoot = isTabRoot,
        )
        SettingsSubScreen.SECURITY -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.SECURITY) {
            SettingsSubScreenShell(
                title = stringResource(R.string.settings_security_privacy),
                message = message,
                onBack = { subScreen = null },
            ) {
                SecuritySettingsContent(
                    vm = vm,
                    onDefense = onDefense,
                    onMessage = { message = it },
                    biometricAvailable = biometricAvailable,
                    onRequestBiometricReseal = onRequestBiometricReseal,
                )
            }
        }
        SettingsSubScreen.CONTACTS -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.CONTACTS) {
            SettingsSubScreenShell(
                title = stringResource(R.string.common_contacts),
                message = message,
                onBack = { subScreen = null },
            ) {
                ContactsSettingsContent(
                    vm = vm,
                    onContacts = onContacts,
                    onOpenContact = onOpenContact,
                    onMessage = { message = it },
                )
            }
        }
        SettingsSubScreen.APPEARANCE -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.APPEARANCE) {
            SettingsSubScreenShell(
                title = stringResource(R.string.settings_appearance),
                message = message,
                onBack = { subScreen = null },
            ) {
                AppearanceSettingsContent(vm = vm)
            }
        }
        SettingsSubScreen.CURRENCY -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.CURRENCY) {
            SettingsSubScreenShell(
                title = stringResource(R.string.settings_currency),
                message = message,
                onBack = { subScreen = null },
            ) {
                CurrencySettingsContent(vm = vm)
            }
        }
        SettingsSubScreen.NETWORKS -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.NETWORKS) {
            SettingsSubScreenShell(
                title = stringResource(R.string.settings_networks),
                message = message,
                onBack = { subScreen = null },
            ) {
                NetworksSettingsContent(vm = vm)
            }
        }
        SettingsSubScreen.ADVANCED -> saveableStateHolder.SaveableStateProvider(SettingsSubScreen.ADVANCED) {
            SettingsSubScreenShell(
                title = stringResource(R.string.settings_advanced),
                message = message,
                onBack = { subScreen = null },
            ) {
                AdvancedSettingsContent(
                    vm = vm,
                    onLicences = onLicences,
                )
            }
        }
    }
}

/** The hub: title + the five hub rows + Lock. Designed to
 *  fit one screen on a typical phone; the column scrolls
 *  where it cannot. Summaries that name a current value
 *  (appearance, currency) read the same flows their
 *  sub-screens edit, so the hub never states a stale value.
 *  UI2-11 (DEEP-UI #4): the viewport the hub is actually
 *  given is measured, and on a short one the hub composes
 *  at the compact density (SettingsHubPolicy carries the
 *  threshold) — rows, words and order are unchanged in
 *  both densities, and the column still scrolls where
 *  even the compact density cannot fit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsHubContent(
    vm: WalletViewModel,
    message: String?,
    onBack: () -> Unit,
    onOpenSubScreen: (SettingsSubScreen) -> Unit,
    isTabRoot: Boolean = false,
) {
    val appearanceMode by vm.appearanceMode.collectAsState()
    val fiatCurrency by vm.fiatCurrency.collectAsState()
    val hubAccounts by vm.accounts.collectAsState()
    val hubAccountIndex by vm.accountIndex.collectAsState()
    // BH-607: the hub identity follows the SELECTED account —
    // a selected watch account used to leave Settings naming
    // the derived account Home was not showing.
    val hubWatching by vm.watchAccount.collectAsState()
    Column(
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = Spacing.lg),
    ) {
        HouseTopBar(
            title = stringResource(R.string.settings_settings),
            onBack = if (isTabRoot) null else onBack,
        )
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(Spacing.sm))
        }
        // VA-16: rows only — no brand footer anchoring the
        // foot (About carries name + version). The width is
        // measured for the Appearance/Currency stack rule;
        // Lock stays pinned below the scroll.
        BoxWithConstraints(modifier = Modifier.weight(1f)) {
        val hubWidth = maxWidth
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
        Column {
            val hubAccount = hubAccounts.firstOrNull { it.index == hubAccountIndex }
            val hubWatch = hubWatching
            SettingsHubIdentity(
                hubWatch = hubWatch,
                hubAccount = hubAccount,
            )
            Spacer(Modifier.height(Spacing.md))
            // Anatomy (reference settings): flat rows on the page, one
            // separator between the wallet and app groups. Only live values
            // accompany the navigation titles.
            // RETEST10H VA-31: one hub per destination — Accounts/
            // Approvals/Browser/Contacts live in More only;
            // Settings holds settings.
            HouseSectionLabel(stringResource(R.string.portfolio_security))
            Spacer(Modifier.height(Spacing.sm))
            Column {
                SettingsHubRow(AppIcons.EyeOffOutline, stringResource(R.string.settings_security_privacy), "settings-hub-security", discColor = com.chameleonsi.wallet.ui.theme.successColor(), onClick = { onOpenSubScreen(SettingsSubScreen.SECURITY) })
            }
            Spacer(Modifier.height(Spacing.sm))
            androidx.compose.material3.HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(Spacing.sm))
            HouseSectionLabel(stringResource(R.string.settings_app_group))
            Spacer(Modifier.height(Spacing.sm))
            Column {
                val appearanceTitle = stringResource(R.string.settings_appearance)
                val currencyTitle = stringResource(R.string.settings_currency)
                val appearance = com.chameleonsi.wallet.ui.Appearance.label(appearanceMode)
                val currency = "${fiatCurrency.code} (${fiatCurrency.symbol})"
                val measurer = rememberTextMeasurer()
                val type = MaterialTheme.typography
                // Batch-2+3 review: include the title/value gap
                // and the hub's page padding so stacking triggers
                // before the title wraps, not after.
                val available = hubWidth - SizeTokens.IconDisc - SizeTokens.GlyphSmall -
                    Spacing.md * 2 - Spacing.xs - Spacing.md - Spacing.lg * 2
                val availablePx = with(LocalDensity.current) { available.roundToPx() }
                val stack = listOf(appearanceTitle to appearance, currencyTitle to currency).any { (title, value) ->
                    measurer.measure(title, type.titleMedium).size.width +
                        measurer.measure(value, type.bodyMedium).size.width > availablePx
                }
                SettingsHubRow(
                    AppIcons.PaletteOutline, appearanceTitle, "settings-hub-appearance",
                    discColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[1],
                    value = appearance, stackValue = stack,
                    onClick = { onOpenSubScreen(SettingsSubScreen.APPEARANCE) },
                )
                SettingsHubRow(
                    AppIcons.CurrencyOutline, currencyTitle, "settings-hub-currency",
                    discColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[4],
                    value = currency, stackValue = stack,
                    onClick = { onOpenSubScreen(SettingsSubScreen.CURRENCY) },
                )
                SettingsHubRow(AppIcons.GlobeOutline, stringResource(R.string.settings_networks), "settings-hub-networks", discColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[2], onClick = { onOpenSubScreen(SettingsSubScreen.NETWORKS) })
                SettingsHubRow(AppIcons.SettingsOutline, stringResource(R.string.settings_advanced), "settings-hub-advanced", discColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[0], onClick = { onOpenSubScreen(SettingsSubScreen.ADVANCED) })
            }
            // VA-16: no brand footer — About carries name +
            // version; the hub is rows only, top-anchored.
            // BH-210: Lock sits directly under the last row,
            // not pinned to the screen foot — pinning left a
            // ~740px void between Advanced and Lock on tall
            // phones. Empty space below the last row is a
            // page end; a void between rows reads as broken.
            Spacer(Modifier.height(Spacing.sm))
            androidx.compose.material3.HorizontalDivider(
                thickness = Spacing.hairline,
                color = MaterialTheme.colorScheme.outlineVariant,
            )
            Spacer(Modifier.height(Spacing.sm))
            SettingsHubRow(
                AppIcons.Key,
                // Organisation: a different palette slot than
                // Advanced's disc directly above; adjacent
                // rows sharing a disc colour read as one group.
                discColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[3],
                chevron = false,
                title = stringResource(R.string.settings_lock_wallet_now),
                testTag = "settings-lock",
                onClick = { vm.lockNow() },
            )
        }
        }
        }
    }
}

/** Hub identity row, extracted from [SettingsHubContent]
 *  (detekt LongMethod): flat name/address + mascot disc.
 *  Same composition, tags and values as inline. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsHubIdentity(
    hubWatch: com.chameleonsi.wallet.ui.WatchAccountUi?,
    hubAccount: com.chameleonsi.wallet.ui.AccountUi?,
) {
    // Anatomy (reference settings): flat identity row,
    // big ink title, mascot right. No gradient card.
    Box(
        modifier = Modifier.fillMaxWidth()
            .testTag("settings-hub-identity")
            .padding(vertical = Spacing.xs),
    ) {
        // Wave39: identity/avatar align first line at large font.
        Row(verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
            // Keep identity one line when it fits. Move the address as
            // a unit, rather than squeezing it behind a long name.
            FlowRow(
                modifier = Modifier.weight(1f).padding(end = Spacing.md),
                horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Spacing.xs),
            ) {
                Text(
                    // VA-16: displayName, as Manage/Home —
                    // a stored "Account 01" reads "Account 1".
                    // BH-607: a selected watch account is
                    // the identity here, as on Home.
                    hubWatch?.let {
                        com.chameleonsi.wallet.ui.WatchAccountRules
                            .heroChipLabel(it.name, it.address)
                    } ?: hubAccount?.let {
                        com.chameleonsi.wallet.ui.ManageWalletPolicy.displayName(it)
                    } ?: stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    // Wave4: long account names wrap,
                    // never ellipsise identity.
                    // Wave20: hub identity uncapped.
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
                if (hubWatch != null || hubAccount != null) {
                    Text(
                        // Wave14: hub address identity full ink.
                        hubWatch?.address
                            ?: hubAccount?.address.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium.asMono(),
                    color = MaterialTheme.colorScheme.onSurface,
                        // Wave39: hub address identity uncapped.
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
            if (hubWatch != null) {
                WatchBadge(strong = true)
                Spacer(Modifier.width(Spacing.sm))
            }
            // BUG-008 (Makeover VI): the face-cropped owl
            // read as clipped at hub size; seat it in a
            // circular disc so the crop is intentional.
            Box(
                modifier = Modifier.size(SizeTokens.TouchTarget)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        androidx.compose.foundation.shape.CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Mascot(SizeTokens.TouchTarget * 0.82f, decorative = true)
            }
        }
    }
}

/** B6: the settings identity disc — one icon set, family
 *  hue on a tint ground. Decorative; the row title names
 *  the destination. */
@Composable
fun SettingsIconDisc(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: androidx.compose.ui.graphics.Color,
    size: androidx.compose.ui.unit.Dp = SizeTokens.DiscSmall,
) {
    // Connect3h visual B1: the menu-disc species lives in
    // HouseKit (HouseMenuDisc); this name stays for the
    // Settings/More call sites.
    HouseMenuDisc(icon = icon, discColor = color, size = size)
}

/** Navigation rows carry a chevron. Only a live value may take a second line. */
@Composable
private fun SettingsHubRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    testTag: String,
    // Batch-2+3 review: per-row family hue (AllocationColors
    // palette; success-green Security), not neutral primary.
    discColor: androidx.compose.ui.graphics.Color,
    value: String? = null,
    stackValue: Boolean = false,
    subtitle: String? = null,
    chevron: Boolean = true,
    onClick: () -> Unit,
) {
    HouseRow(
        title = title,
        titleMaxLines = Int.MAX_VALUE,
        value = if (stackValue) null else value,
        // Stacked value at bodyMedium/onSurface (subtitleStrong),
        // never demoted exactly when space is tight.
        subtitle = if (stackValue) value else subtitle,
        // Wave17: safety/trust subtitle body strength
          // full ink, not only stacked value.
          subtitleStrong = true,
        chevron = chevron,
        // One row species with More: RowMinHeight 56dp.
        // VA-01: menu rows 64 -> RowMinHeight 56dp.
        minHeight = SizeTokens.RowMinHeight,
        verticalPadding = Spacing.sm,
        testTag = testTag,
        onClick = onClick,
        leading = { SettingsIconDisc(icon, discColor, SizeTokens.IconDisc) },
    )
}

/** One sub-screen's frame: back to the hub, the DS-8
 *  breadcrumb prefix line, its title, the shared message
 *  line, then the section's own content. */
@Composable
private fun SettingsSubScreenShell(
    title: String,
    message: String?,
    onBack: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize()
            .padding(horizontal = Spacing.lg)
            .verticalScroll(rememberScrollState()),
    ) {
        HouseTopBar(title = title, onBack = onBack, wrapTitle = true)
        message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(Spacing.sm))
        }
        content()
        // DEEPTEST C: last card fully clear of the bottom nav.
        Spacer(Modifier.height(Spacing.xxl))
    }
}

/**
 * Security & privacy: the Defense System controls (B17/B18
 * toggles + the report route), the privacy
 * toggles (S1 hide-balances), and — at the bottom, per
 * spec §5.9 — change password and the recovery-phrase
 * reveal (B16's flow, byte-identical: scam gate, 4-point
 * warning, non-destructive password verify, word grid).
 */
@Composable
private fun SecuritySettingsContent(
    vm: WalletViewModel,
    onDefense: () -> Unit,
    onMessage: (String) -> Unit,
    biometricAvailable: Boolean = false,
    // The reseal cipher: enabling fingerprint seals the data
    // key through the same StrongBox-aware path as the
    // legacy-blob re-seal (vm.resealDeviceWrap).
    onRequestBiometricReseal: (onCipher: (javax.crypto.Cipher?) -> Unit) -> Unit = { it(null) },
) {
    val app = vm.services()
    // SA-01: callback copy resolves through resources.
    val context = androidx.compose.ui.platform.LocalContext.current

    // B17: Defense System toggles + the reveal surface's scam gate.
    var defenseScreening by remember { mutableStateOf(app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_SCREENING, true)) }
    var defenseRelationship by remember { mutableStateOf(app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_RELATIONSHIP, true)) }
    // W2C2: the allowlist mode — opt-in, default OFF.
    var defenseAllowlist by remember { mutableStateOf(app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_ALLOWLIST, false)) }
    var revealGatePassed by remember { mutableStateOf(app.prefs.getBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_GATE_REVEAL, false)) }
    var impactCeiling by remember {
        mutableStateOf(
            app.prefs.getInt(
                com.chameleonsi.wallet.send.DefenseSettings.KEY_IMPACT_CEILING,
                com.chameleonsi.wallet.send.DefenseSettings.DEFAULT_IMPACT_CEILING,
            ),
        )
    }

    var currentPassword by remember { mutableStateOf("") }
    var newPassword by remember { mutableStateOf("") }
    var confirmNewPassword by remember { mutableStateOf("") }
    var revealStage by remember { mutableStateOf(0) } // 0 idle, 1 warning, 2 password, 3 revealed
    var revealPassword by remember { mutableStateOf("") }
    var revealError by remember { mutableStateOf<String?>(null) }
    // Q1 (ChameleonSI, 7 Dec 2026): the postponed-backup
    // completion flow's stages, in the Backup section below
    // — 0 idle, 1 password, 2 words, 3 quiz. Plain remember
    // like the reveal's: leaving the section abandons the
    // flow and its password with it (UI2-11 credential
    // discipline).
    var backupStage by remember { mutableStateOf(0) }
    var backupPassword by remember { mutableStateOf("") }
    var backupError by remember { mutableStateOf<String?>(null) }
    // UI2-12 (G7 amendment, ChameleonSI 7 Dec 2026): the
    // performer for the reveal's REVEAL click, fired at the
    // stage-3 transition below — the moment the phrase
    // becomes visible — never on hide or re-cover.
    val revealHaptics = rememberHapticPerformer()

    // AUD-085: the revealed phrase re-covers on the same
    // discipline RP1F gave the onboarding latch — after
    // RevealLatchPolicy.RELOCK_MS (60 s), and immediately when
    // the app leaves the foreground (ON_STOP). The gate →
    // warning → password funnel in front of the reveal is
    // unchanged; this only bounds how long stage 3 can sit
    // rendered on an unattended screen.
    LaunchedEffect(revealStage) {
        if (revealStage == 3) {
            kotlinx.coroutines.delay(
                com.chameleonsi.wallet.ui.RevealLatchPolicy.RELOCK_MS,
            )
            revealStage = 0
        }
    }
    // Allow-screenshots toggle never unblocks a revealed
    // phrase: stage 3 reveal / backup words force FLAG_SECURE.
    val sensitiveVisible = revealStage == 3 || backupStage == 2 || backupStage == 3
    androidx.compose.runtime.DisposableEffect(sensitiveVisible) {
        if (sensitiveVisible) vm.setSensitiveSurfaceVisible(true)
        onDispose { if (sensitiveVisible) vm.setSensitiveSurfaceVisible(false) }
    }
    val revealLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(revealLifecycleOwner, revealStage) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && revealStage == 3) {
                revealStage = 0
            }
        }
        revealLifecycleOwner.lifecycle.addObserver(observer)
        onDispose { revealLifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // PR-8 (pipeline plan 7.8): backup status as a posture
    // line, derived only from the vault's own origin record
    // (PR-1's WalletSecrets.origin, restored into
    // vm.walletOrigin at unlock) via BackupStatusPolicy —
    // a state that can't be read renders as unknown, never
    // as reassurance. It sits beside, not inside, the B16
    // recovery-phrase flow below, which is unchanged.
    // Q1 (ChameleonSI, 7 Dec 2026): the line now also reads
    // the vault's backup record (WalletSecrets.backupState,
    // restored into vm.backupState on the same parse) — a
    // postponed backup renders the POSTPONED line — and a
    // deferred vault gains the completion flow under the
    // line: the reveal funnel's own password check, then
    // the shipped BackupContent and QuizContent, verbatim.
    // Passing the quiz rewrites the record (vm.
    // markBackupVerified); nothing else about the section
    // changes, and a non-deferred vault renders exactly the
    // PR-8 block.
    Spacer(Modifier.height(Spacing.xl))

    HouseSectionLabel(stringResource(R.string.settings_safety_checks))
    Spacer(Modifier.height(Spacing.sm))
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    // G5: the report surface — what was checked, and what
    // it found. The toggles below stay the control surface.
    HouseRow(
        title = stringResource(R.string.settings_safety_report),
        chevron = false,
        showDivider = true,
        // VA-01: menu rows 64 -> RowMinHeight 56dp.
        minHeight = SizeTokens.RowMinHeight,
        verticalPadding = Spacing.sm,
        onClick = onDefense,
        leading = {
            SettingsIconDisc(
                AppIcons.CheckBadge,
                com.chameleonsi.wallet.ui.theme.successColor(),
            )
        },
    )
    DefenseToggleRow(
        // VA-33: plain name, one-line subtitle (no chain jargon).
        title = stringResource(R.string.settings_address_token_checks),
        subtitle = stringResource(R.string.settings_warns_about_risky_addresses_and_tokens),
        checked = defenseScreening,
        tag = "defense-screening",
    ) { on ->
        defenseScreening = on
        app.prefs.edit().putBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_SCREENING, on).apply()
    }
    DefenseToggleRow(
        title = stringResource(R.string.settings_swap_instruction_check),
        subtitle = stringResource(R.string.settings_checks_swap_calldata_pays_you_and_hides_no_approval),
        // A-T1: always on; the swap check can't be switched off.
        checked = true,
        tag = "defense-calldata",
        enabled = false,
    ) {}
    DefenseToggleRow(
        title = stringResource(R.string.settings_sent_before),
        subtitle = stringResource(R.string.settings_shows_if_you_have_sent_before),
        checked = defenseRelationship,
        tag = "defense-relationship",
    ) { on ->
        defenseRelationship = on
        app.prefs.edit().putBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_RELATIONSHIP, on).apply()
    }
    DefenseToggleRow(
        title = stringResource(R.string.settings_only_known_addresses),
        subtitle = stringResource(R.string.settings_asks_before_sending_to_unsaved),
        checked = defenseAllowlist,
        tag = "defense-allowlist",
    ) { on ->
        defenseAllowlist = on
        app.prefs.edit().putBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_ALLOWLIST, on).apply()
    }
    ImpactCeilingRow(
        selected = impactCeiling,
        onSelect = { pct ->
            impactCeiling = pct
            app.prefs.edit().putInt(com.chameleonsi.wallet.send.DefenseSettings.KEY_IMPACT_CEILING, pct).apply()
        },
    )
    }
    Spacer(Modifier.height(Spacing.xl))

    // BH-609: fingerprint unlock is discoverable here whether
    // or not it is set up — on, off (with a way to turn it
    // on), or unavailable on this device (with the reason).
    // FingerprintUnlockPolicy owns the state: enrolled-but-
    // unavailable no longer claims fingerprint unlock works,
    // and password-unlock-off (More) is named beside it —
    // the two unlock switches live in different hubs, so
    // each must state the other's effect. Turn-off
    // (integration remains) is password-verified like
    // turn-on: removing the fingerprint leg must never
    // strand a user who no longer knows the password,
    // which remains the unlock either way.
    HouseSectionLabel(stringResource(R.string.settings_fingerprint_unlock))
    Spacer(Modifier.height(Spacing.sm))
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
        var fingerprintEnrolled by remember { mutableStateOf(vm.hasDeviceUnlock) }
        var fingerprintPassword by remember { mutableStateOf("") }
        var fingerprintMessage by remember { mutableStateOf<String?>(null) }
        // One prompt at a time: without this, typing again
        // while the system prompt was open re-enabled Turn
        // on and stacked a second prompt/reseal race.
        var fingerprintBusy by remember { mutableStateOf(false) }
        val fingerprintState = com.chameleonsi.wallet.ui.FingerprintUnlockPolicy.state(
            enrolled = fingerprintEnrolled,
            biometricAvailable = biometricAvailable,
        )
        val passwordUnlockRequired by vm.passwordUnlockRequired.collectAsState()
        Text(
            stringResource(
                when (fingerprintState) {
                    com.chameleonsi.wallet.ui.FingerprintUnlockState.ON ->
                        R.string.settings_fingerprint_on
                    com.chameleonsi.wallet.ui.FingerprintUnlockState.OFF ->
                        R.string.settings_fingerprint_off
                    // ON_UNAVAILABLE and UNAVAILABLE share the
                    // actionable line: no prompt can run today,
                    // whatever wrap is stored.
                    else -> R.string.settings_fingerprint_unavailable
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("fingerprint-status"),
        )
        if (com.chameleonsi.wallet.ui.FingerprintUnlockPolicy
                .passwordOffNoteNeeded(passwordUnlockRequired)
        ) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                stringResource(R.string.more_password_off_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("fingerprint-password-off-note"),
            )
        }
        val fingerprintCanTurnOn =
            com.chameleonsi.wallet.ui.FingerprintUnlockPolicy.canTurnOn(fingerprintState)
        val fingerprintCanTurnOff =
            com.chameleonsi.wallet.ui.FingerprintUnlockPolicy.canTurnOff(fingerprintState)
        if (fingerprintCanTurnOn || fingerprintCanTurnOff) {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                stringResource(
                    if (fingerprintCanTurnOff) {
                        R.string.settings_fingerprint_enter_password_off
                    } else {
                        R.string.settings_fingerprint_enter_password
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(Spacing.sm))
            HouseField(
                value = fingerprintPassword,
                onValueChange = { fingerprintPassword = it; fingerprintMessage = null },
                label = stringResource(R.string.settings_wallet_password),
                visualTransformation = PasswordVisualTransformation(),
                passwordField = true,
                enabled = !fingerprintBusy,
                modifier = Modifier.fillMaxWidth().testTag("fingerprint-password"),
            )
            Spacer(Modifier.height(Spacing.sm))
            HousePrimaryButton(
                label = stringResource(
                    if (fingerprintCanTurnOff) {
                        R.string.settings_fingerprint_turn_off
                    } else {
                        R.string.settings_fingerprint_turn_on
                    },
                ),
                enabled = fingerprintPassword.isNotEmpty() && !fingerprintBusy,
                working = fingerprintBusy,
                testTag = if (fingerprintCanTurnOff) {
                    "fingerprint-turn-off"
                } else {
                    "fingerprint-turn-on"
                },
                onClick = {
                    val pw = fingerprintPassword
                    fingerprintPassword = ""
                    fingerprintBusy = true
                    if (!vm.verifyPassword(pw.toCharArray())) {
                        fingerprintBusy = false
                        // Was the phrase-reveal line ("the phrase
                        // stays hidden") — no phrase is involved
                        // here; the plain wrong-password line is
                        // the one More's password dialog uses.
                        fingerprintMessage =
                            context.getString(R.string.more_wrong_password_try_again)
                    } else if (fingerprintCanTurnOff) {
                        // Password proven; clear the wrap. No
                        // fingerprint prompt — turning off must
                        // work even when biometrics are gone.
                        fingerprintBusy = false
                        if (vm.disableDeviceUnlock()) {
                            fingerprintEnrolled = false
                            fingerprintMessage = context.getString(
                                R.string.settings_fingerprint_disabled,
                            )
                        } else {
                            fingerprintMessage = context.getString(
                                R.string.settings_fingerprint_disable_failed,
                            )
                        }
                    } else {
                        onRequestBiometricReseal { cipher ->
                            fingerprintBusy = false
                            if (cipher != null && vm.resealDeviceWrap(cipher)) {
                                fingerprintEnrolled = true
                                fingerprintMessage =
                                    context.getString(R.string.settings_fingerprint_enabled)
                            } else {
                                fingerprintMessage =
                                    context.getString(R.string.settings_fingerprint_failed)
                            }
                        }
                    }
                },
            )
        }
        fingerprintMessage?.let {
            Spacer(Modifier.height(Spacing.sm))
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("fingerprint-message")
                    .semantics {
                        this.liveRegion =
                            androidx.compose.ui.semantics.LiveRegionMode.Assertive
                    },
            )
        }
    }
    Spacer(Modifier.height(Spacing.xl))

    // S1: hide-balances — one source of truth, the ViewModel
    // flow, so the portfolio updates the moment the switch flips.
    HouseSectionLabel(stringResource(R.string.settings_privacy))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    val hideBalances by vm.hideBalances.collectAsState()
    DefenseToggleRow(
        title = stringResource(R.string.settings_hide_balances),
        subtitle = stringResource(R.string.settings_shows_instead_of_amounts_not_a_security_control),
        checked = hideBalances,
        tag = "privacy-hide-balances",
        icon = AppIcons.EyeOffOutline,
        iconColor = com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[1],
    ) { on -> vm.setHideBalances(on) }
    // RECHECK F2 (WB-24): the data-recipients note — who
    // can see what when the wallet talks to the network,
    // stated in the Privacy section (title on the surface,
    // the factual list one tap away, the QA-015 pattern).
    HouseDetailsExpander(title = stringResource(R.string.settings_who_sees_your_data), testTag = "privacy-data-recipients") {
        Text(
            com.chameleonsi.wallet.ui.DataRecipientsPolicy.INTRO,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
        com.chameleonsi.wallet.ui.DataRecipientsPolicy.RECIPIENTS.forEach { recipient ->
            Spacer(Modifier.height(Spacing.md))
            Text(recipient.title, color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.titleMedium)
            Text(recipient.detail, color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.bodyMedium)
        }
    }
    }
    Spacer(Modifier.height(Spacing.xl))

    // S6 (programme step 6, reference backlog): the platform
    // layer, stated where the user can see it — screenshot
    // blocking (S6-1; 25 Dec toggle in Mini features, OFF
    // by default — this title follows that state) and the device-trust verdict with its findings
    // (S6-2). Both are posture, not controls; nothing here
    // can weaken either.
    HouseSectionLabel(stringResource(R.string.settings_device))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    val miniFeatures by vm.miniFeatures.collectAsState()
    Text(
        stringResource(
            if (miniFeatures.allowScreenshots) {
                R.string.settings_screenshots_allowed
            } else {
                R.string.settings_screenshots_blocked
            },
        ),
// Wave25: explicit full ink.
        color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(Spacing.xs))
    // ADJ / QA-015 (ChameleonSI's adjudication, 8 Dec 2026):
    // the S6 statement is static explanation, not state —
    // under the title-only rule it leaves the surface and
    // lives behind Details, verbatim and one tap away
    // (ScreenProtectionPolicy.SETTINGS_LINE is untouched;
    // only its presentation moved). The title stays: the
    // posture is still named on the surface, and there is
    // still no toggle — the statement was never a control.
    HouseDetailsExpander(title = stringResource(R.string.settings_how_screenshots_are_blocked), testTag = "security-screenshot-details") {
        Text(
            com.chameleonsi.wallet.ui.ScreenProtectionPolicy.SETTINGS_LINE,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(Modifier.height(Spacing.md))
    val deviceTrust by vm.deviceTrust.collectAsState()
    Text(stringResource(R.string.settings_this_device),
// Wave25: explicit full ink.
        color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(Spacing.xs))
    Text(
        com.chameleonsi.wallet.ui.DeviceTrustPolicy.settingsHeadline(deviceTrust),
// Wave25: explicit full ink.
        color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("device-trust-headline"),
    )
    // DEEPTEST C: findings/info lines breathe as a list
    // instead of stacking flush under the headline.
    for (finding in deviceTrust.findings) {
        Spacer(Modifier.height(Spacing.xs))
        Text(
            finding,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    for (infoLine in deviceTrust.info) {
        Spacer(Modifier.height(Spacing.xs))
        Text(
            infoLine,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(Modifier.height(Spacing.sm))
    // ADJ / QA-015: the how-line is this block's one static
    // sentence — behind Details, verbatim. The headline,
    // the findings and the info lines above carry the live
    // verdict (state), so they stay on the surface; a
    // BLOCK_SIGNING verdict and its findings are never
    // folded (warning states are exempt from the rule).
    HouseDetailsExpander(title = stringResource(R.string.settings_how_device_checks_work), testTag = "security-device-details") {
        Text(
            com.chameleonsi.wallet.ui.DeviceTrustPolicy.SETTINGS_HOW_LINE,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    }
    Spacer(Modifier.height(Spacing.xl))

    // PR-8 (pipeline plan 7.11): the signing step-up — an
    // extra proof above a fiat threshold, enforced at the
    // signing funnel (WalletViewModel.requireStepUp, beside
    // S6-2's device trust above). Default ON since Q2
    // (ChameleonSI, 7 Dec 2026; a stored toggle wins either
    // way): with it off, no signing path changes at all.
    // The controls live here, alongside the funnel's other
    // posture; the Defense set is untouched.
    HouseSectionLabel(stringResource(R.string.settings_extra_check))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    // ADJ / QA-015: the intro is static explanation —
    // behind Details, verbatim (StepUpPolicy.SETTINGS_INTRO
    // untouched). The toggle below keeps its subtitle: it
    // states the armed control's terms (what happens above
    // the threshold), which is the keep-criterion's state
    // class, the same class as the allowlist's subtitle.
    HouseDetailsExpander(title = stringResource(R.string.settings_how_the_extra_check_works), testTag = "security-stepup-details") {
        Text(
            com.chameleonsi.wallet.ui.StepUpPolicy.SETTINGS_INTRO,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(Modifier.height(Spacing.sm))
    var stepUpSettings by remember {
        mutableStateOf(com.chameleonsi.wallet.ui.StepUpPolicy.load(app.prefs))
    }
    // N-AK-2: loosening saves only after the step-up
    // challenge (the ViewModel holds it unsaved meanwhile);
    // when the challenge settles, re-read the saved posture
    // so the controls show what is actually in force.
    val stepUpChallenge by vm.stepUpChallenge.collectAsState()
    LaunchedEffect(stepUpChallenge) {
        if (stepUpChallenge == null) {
            stepUpSettings =
                com.chameleonsi.wallet.ui.StepUpPolicy.load(app.prefs)
        }
    }
    val applyStepUp: (com.chameleonsi.wallet.ui.StepUpSettings) -> Unit = { updated ->
        if (vm.requestStepUpSettingsChange(updated)) {
            stepUpSettings = updated
        }
    }
    DefenseToggleRow(
        title = com.chameleonsi.wallet.ui.StepUpPolicy.SETTINGS_TOGGLE_TITLE,
        subtitle = com.chameleonsi.wallet.ui.StepUpPolicy.SETTINGS_TOGGLE_SUBTITLE,
        checked = stepUpSettings.enabled,
        tag = "stepup-enabled",
    ) { on ->
        applyStepUp(stepUpSettings.copy(enabled = on))
    }
    // BUGFIX B2 (CORE-038): opt-in, default off.
    DefenseToggleRow(
        title = com.chameleonsi.wallet.ui.StepUpPolicy.EVERY_SEND_TITLE,
        subtitle = com.chameleonsi.wallet.ui.StepUpPolicy.EVERY_SEND_SUBTITLE,
        checked = stepUpSettings.everySend,
        tag = "stepup-every-send",
    ) { on ->
        applyStepUp(stepUpSettings.copy(everySend = on))
    }
    if (stepUpSettings.enabled) {
        Spacer(Modifier.height(Spacing.sm))
        HousePickerField(
            strongMenuOption = true,
            label = com.chameleonsi.wallet.ui.StepUpPolicy.SETTINGS_THRESHOLD_LABEL,
            value = "$" + stepUpSettings.thresholdUsd.toPlainString(),
            options = com.chameleonsi.wallet.ui.StepUpPolicy.THRESHOLD_OPTIONS_USD
                .map { "$" + it.toPlainString() },
            selectedIndex = com.chameleonsi.wallet.ui.StepUpPolicy
                .THRESHOLD_OPTIONS_USD.indexOfFirst {
                    it.compareTo(stepUpSettings.thresholdUsd) == 0
                }.takeIf { it >= 0 },
            onSelect = { index ->
                applyStepUp(
                    stepUpSettings.copy(
                        thresholdUsd =
                            com.chameleonsi.wallet.ui.StepUpPolicy.THRESHOLD_OPTIONS_USD[index],
                    ),
                )
            },
        )
    }
    // BUGFIX B4b (WB-30): opt-in daily cap + step-up override.
    DefenseToggleRow(
        title = com.chameleonsi.wallet.ui.StepUpPolicy.DAILY_CAP_TITLE,
        subtitle = com.chameleonsi.wallet.ui.StepUpPolicy.DAILY_CAP_SUBTITLE,
        checked = stepUpSettings.dailyCapEnabled,
        tag = "stepup-daily-cap",
    ) { on ->
        applyStepUp(stepUpSettings.copy(dailyCapEnabled = on))
    }
    if (stepUpSettings.dailyCapEnabled) {
        Spacer(Modifier.height(Spacing.sm))
        HousePickerField(
            strongMenuOption = true,
            label = com.chameleonsi.wallet.ui.StepUpPolicy.DAILY_CAP_LABEL,
            value = "$" + stepUpSettings.dailyCapUsd.toPlainString(),
            options = com.chameleonsi.wallet.ui.StepUpPolicy.DAILY_CAP_OPTIONS_USD
                .map { "$" + it.toPlainString() },
            selectedIndex = com.chameleonsi.wallet.ui.StepUpPolicy
                .DAILY_CAP_OPTIONS_USD.indexOfFirst {
                    it.compareTo(stepUpSettings.dailyCapUsd) == 0
                }.takeIf { it >= 0 },
            onSelect = { index ->
                applyStepUp(
                    stepUpSettings.copy(
                        dailyCapUsd =
                            com.chameleonsi.wallet.ui.StepUpPolicy.DAILY_CAP_OPTIONS_USD[index],
                    ),
                )
            },
        )
        val spentToday = com.chameleonsi.wallet.ui.StepUpPolicy.spentToday(
            app.prefs, java.time.LocalDate.now().toString(),
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            stringResource(
                R.string.settings_counted_today,
                spentToday.toPlainString(),
                stepUpSettings.dailyCapUsd.toPlainString(),
            ),
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("stepup-daily-spent"),
        )
    }
    }
    Spacer(Modifier.height(Spacing.xl))

    HouseSectionLabel(stringResource(R.string.settings_backup))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    Text(stringResource(R.string.settings_backup_status),
// Wave25: explicit full ink.
        color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
    )
    Spacer(Modifier.height(Spacing.xs))
    val walletOrigin by vm.walletOrigin.collectAsState()
    val backupState by vm.backupState.collectAsState()
    Text(
        com.chameleonsi.wallet.ui.BackupStatusPolicy.line(walletOrigin, backupState),
// Wave25: explicit full ink.
        color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.testTag("backup-status-line"),
    )
    Spacer(Modifier.height(Spacing.sm))
    // BUGFIX B4b (RSRCH-052): opt-in 90-day backup drill. The
    // toggle is the only surface while off; when due, the same
    // password -> words -> quiz flow runs as the drill and
    // passing re-stamps the vault record.
    var drillEnabled by remember {
        mutableStateOf(
            com.chameleonsi.wallet.ui.BackupReminderPolicy.drillEnabled(app.prefs),
        )
    }
    val backupVerifiedAtMs by vm.backupVerifiedAtMs.collectAsState()
    val drillDue = com.chameleonsi.wallet.ui.BackupReminderPolicy.drillDue(
        drillEnabled, backupState, backupVerifiedAtMs,
        System.currentTimeMillis(),
    )
    DefenseToggleRow(
        title = com.chameleonsi.wallet.ui.BackupReminderPolicy.DRILL_TITLE,
        subtitle = com.chameleonsi.wallet.ui.BackupReminderPolicy.DRILL_SUBTITLE,
        checked = drillEnabled,
        tag = "backup-drill-enabled",
    ) { on ->
        drillEnabled = on
        com.chameleonsi.wallet.ui.BackupReminderPolicy
            .setDrillEnabled(app.prefs, on)
    }
    if (drillDue) {
        Text(
            com.chameleonsi.wallet.ui.BackupReminderPolicy.DRILL_DUE_LINE,
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.testTag("backup-drill-due"),
        )
    }
    if (backupState == com.chameleonsi.wallet.vault.WalletBackupState.DEFERRED ||
        drillDue || backupStage > 0
    ) {
        Spacer(Modifier.height(Spacing.md))
        when (backupStage) {
            0 -> {
                HousePrimaryButton(
                label = if (backupState ==
                            com.chameleonsi.wallet.vault.WalletBackupState.DEFERRED
                        ) {
                            com.chameleonsi.wallet.ui.BackupReminderPolicy.ACTION_LABEL
                        } else {
                            com.chameleonsi.wallet.ui.BackupReminderPolicy
                                .DRILL_ACTION_LABEL
                        },
                testTag = "backup-complete-start",
                onClick = { backupStage = 1 },
                )
            }
            1 -> {
                // The reveal funnel's own discipline: the
                // non-destructive password verify stands in
                // front of the phrase here too, and a wrong
                // password shows nothing.
                Text(stringResource(R.string.settings_enter_your_wallet_password_to_reveal_the_phrase), color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.bodyMedium)
                backupError?.let {Text(
     it,
     // Wave25: bare error bodyMedium.
     style = MaterialTheme.typography.bodyMedium,
     color = MaterialTheme.colorScheme.error,
 ) }
                HouseField(
                    value = backupPassword, onValueChange = { backupPassword = it },
                    label = stringResource(R.string.settings_wallet_password),
                    visualTransformation = PasswordVisualTransformation(), passwordField = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                HousePrimaryButton(
                label = stringResource(R.string.settings_continue),
                enabled = backupPassword.isNotEmpty(),
                testTag = "backup-complete-verify",
                onClick = {
                        val pw = backupPassword
                        backupPassword = ""
                        if (vm.verifyPassword(pw.toCharArray())) {
                            backupError = null
                            backupStage = 2
                        } else {
                            backupError = context.getString(R.string.settings_wrong_password_phrase_hidden)
                        }
                    },
                )
                HouseTextButton(
                label = stringResource(R.string.common_cancel),
                onClick = { backupStage = 0; backupPassword = "" },
                )
            }
            2 -> {
                // The shipped backup step, verbatim: the
                // conceal/reveal latch, the screenshot
                // warning, the seen-once rule — the same
                // component the onboarding corridor walks.
                BackupContent(
                    words = vm.recoveryPhrase().split(" "),
                    onContinue = { backupStage = 3 },
                    onBack = { backupStage = 0 },
                )
            }
            3 -> {
                // The shipped quiz, verbatim: same session
                // mechanics, same correctness rule. Passing
                // is the only exit that verifies — Back to
                // words and abandoning the flow leave the
                // record DEFERRED.
                val words = vm.recoveryPhrase().split(" ")
                val session = remember(words) {
                    com.chameleonsi.wallet.ui.QuizSession.create(words)
                }
                QuizContent(
                    words = words,
                    session = session,
                    onPassed = {
                        vm.markBackupVerified()
                        backupStage = 0
                        onMessage(context.getString(R.string.settings_backup_verified))
                    },
                    onBack = { backupStage = 2 },
                )
            }
        }
    }
    Spacer(Modifier.height(Spacing.lg))
    // RECHECK F3 (RSRCH-053): encrypted backup file export /
    // import. Export stands behind the wallet-password verify
    // (the reveal funnel's discipline) plus the file's own
    // password; the file is ciphertext only. Import decrypts
    // to a preview (first address) and replaces only after
    // the wallet password verifies again — then locks.
    EncryptedBackupSection(vm = vm, onMessage = onMessage)
    }
    Spacer(Modifier.height(Spacing.xl))

    // BUGFIX B4b (DL-013): quarantined alert data restore /
    // export. Renders only when a quarantined payload exists.

    HouseSectionLabel(stringResource(R.string.settings_change_password))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    // AUD-102: changing the password used to require only
    // the NEW password — anyone holding the unlocked phone
    // could replace it and lock the owner out of their own
    // wallet. The current password is verified first (the
    // non-destructive Vault.verifyPassword, the reveal
    // flow's own check); a wrong one changes nothing.
    // DS-3 (X6): house chrome only — this form's outcomes
    // ride the Settings screen's shared message line
    // (onMessage, the AUD-102 flow's presentation), so no
    // error moves into a field slot here.
    HouseField(
        value = currentPassword, onValueChange = { currentPassword = it },
        label = stringResource(R.string.settings_current_password),
        visualTransformation = PasswordVisualTransformation(), passwordField = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(Spacing.sm))
    HouseField(
        value = newPassword, onValueChange = { newPassword = it },
        label = stringResource(R.string.settings_new_password_8_plus),
        visualTransformation = PasswordVisualTransformation(), passwordField = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(Spacing.sm))
    HouseField(
        value = confirmNewPassword, onValueChange = { confirmNewPassword = it },
        label = stringResource(R.string.settings_confirm_new_password),
        visualTransformation = PasswordVisualTransformation(), passwordField = true,
        modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(Spacing.md))
    HousePrimaryButton(
    label = stringResource(R.string.settings_change_password),
    enabled = currentPassword.isNotEmpty() &&
        newPassword.isNotEmpty() && confirmNewPassword.isNotEmpty(),
    onClick = {
            if (newPassword != confirmNewPassword) {
                onMessage(context.getString(R.string.settings_passwords_do_not_match))
            } else if (newPassword.length >= 8) {
                if (!vm.verifyPassword(currentPassword.toCharArray())) {
                    onMessage(context.getString(R.string.settings_current_password_wrong))
                } else {
                    vm.changePassword(newPassword.toCharArray())
                    currentPassword = ""
                    newPassword = ""
                    confirmNewPassword = ""
                    onMessage(context.getString(R.string.settings_password_changed))
                }
            } else {
                onMessage(context.getString(R.string.settings_password_too_short))
            }
        },
    )
    }
    Spacer(Modifier.height(Spacing.xl))

    HouseSectionLabel(stringResource(R.string.settings_recovery_phrase))
    Spacer(Modifier.height(Spacing.sm))
    // B6 (§32): one filled group per job — controls and
    // posture no longer float loose on the page.
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.sm,
        ),
    ) {
    when (revealStage) {
        0 -> {
            Text(
                // SIMP: one line — the dropped sentence
                // narrated the next two steps of the flow
                // itself (the warning, then the password),
                // which the user meets on the next two
                // screens, one tap away each.
                stringResource(R.string.settings_show_words_control_wallet),
// Wave25: explicit full ink.
                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(Spacing.md))
            HouseSecondaryButton(
            label = stringResource(R.string.settings_show_recovery_phrase),
            modifier = Modifier.fillMaxWidth(),
            onClick = { revealStage = if (revealGatePassed) 1 else -1 },
            )
        }
        -1 -> ScamGateContent(
            surface = "reveal",
            onConfirm = {
                app.prefs.edit().putBoolean(com.chameleonsi.wallet.send.DefenseSettings.KEY_GATE_REVEAL, true).apply()
                revealGatePassed = true
                revealStage = 1
            },
        )
        1 -> PhraseWarningContent(
            onContinue = { revealStage = 2 },
            onCancel = { revealStage = 0 },
        )
        2 -> {
            Text(stringResource(R.string.settings_enter_your_wallet_password_to_reveal_the_phrase), color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.bodyMedium)
            revealError?.let {Text(
     it,
     // Wave25: bare error bodyMedium.
     style = MaterialTheme.typography.bodyMedium,
     color = MaterialTheme.colorScheme.error,
 ) }
            // DEEP-FIX (DL-256): HouseField, like the
            // backup-completion password field above.
            HouseField(
                value = revealPassword, onValueChange = { revealPassword = it },
                label = stringResource(R.string.settings_wallet_password),
                visualTransformation = PasswordVisualTransformation(), passwordField = true,
                modifier = Modifier.fillMaxWidth(),
            )
            HousePrimaryButton(
            label = stringResource(R.string.settings_reveal_phrase),
            enabled = revealPassword.isNotEmpty(),
            onClick = {
                    val pw = revealPassword
                    revealPassword = ""
                    if (vm.verifyPassword(pw.toCharArray())) {
                        revealError = null
                        revealStage = 3
                        revealHaptics.perform(Haptics.Action.REVEAL)
                    } else {
                        revealError = context.getString(R.string.settings_wrong_password_phrase_hidden)
                    }
                },
            )
            HouseTextButton(
            label = stringResource(R.string.common_cancel),
            onClick = { revealStage = 0; revealPassword = "" },
            )
        }
        3 -> {
            com.chameleonsi.wallet.ui.ScreenshotWarningEffect(stringResource(R.string.settings_recovery_phrase_lower))
            WordGrid(cells = vm.recoveryPhrase().split(" "))
            // DEEPTEST fix A2: say the auto-relock out loud, as
            // onboarding does — stage 3 re-covers after
            // RevealLatchPolicy.RELOCK_MS (60 s, AUD-085 effect
            // above) or when the app leaves the foreground.
            Text(
                stringResource(R.string.settings_words_hide_after_minute),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag("settings-reveal-relock-note"),
            )
            // BUGFIX B2: the words alone are not the whole
            // wallet when an extra word is set — say so
            // beside the phrase, every reveal.
            if (vm.hasExtraWord()) {
                Text(
                    com.chameleonsi.wallet.ui.PassphrasePolicy.REVEAL_LINE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (vm.usesOlderExtraWordForm()) {
                Text(
                    com.chameleonsi.wallet.ui.PassphrasePolicy.OLDER_FORM_REVEAL_LINE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("older-extra-word-note"),
                )
            }
            HousePrimaryButton(
            label = stringResource(R.string.settings_hide_phrase),
            onClick = { revealStage = 0 },
            )
        }
    }
    }
}

/** Contacts: the address book (G28's derived view of the
 *  contacts store) — rows, the add form, and the route to
 *  the full contact pages. All verbatim from the old
 *  screen's Address book section. */
@Composable
private fun ContactsSettingsContent(
    vm: WalletViewModel,
    onContacts: () -> Unit,
    onOpenContact: (String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val addressBook by vm.addressBook.collectAsState()
    // UI2-11 (DEEP-UI #5 residual): rememberSaveable, not
    // remember — the AUD-032 reasoning, one sub-screen
    // over. This content leaves composition when the
    // sub-screen changes, and plain remember silently
    // discarded a typed name and address on one accidental
    // Back tap. Fix round correction: rememberSaveable
    // alone did NOT survive the switch — VM verification
    // proved a leaving branch is disposed unsaved, and
    // both fields read empty on return; what survives the
    // switch is the pair of mechanisms together, this
    // saveable state and the SaveableStateHolder
    // SettingsScreen wraps around every sub-screen branch
    // (owned by AppRoot, above the tab switch as well).
    // Recreation survived on the registry alone, and
    // still does. Both fields are public data — a name
    // and an address; the credential forms in this file
    // (passwords, API key) stay remember by design.
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var bookName by rememberSaveable { mutableStateOf("") }
    var bookAddress by rememberSaveable { mutableStateOf("") }
    // BH-221/BH-704: the form's message lives beside the form
    // and clears on any edit — it used to render at the top
    // of the scrolled shell and stay after the input was fixed.
    var bookMessage by remember { mutableStateOf<String?>(null) }

    // Organisation: no "All contacts" door here. The list
    // below is the address book, and More > Contacts is the
    // one full-list home; a door to that list above this
    // same list was a duplicate destination. onContacts is
    // retained for call-site compatibility.
    HouseSectionLabel(stringResource(R.string.settings_address_book))
    if (addressBook.isEmpty()) {
        // MAKEOVER IV B4: empty line in the same filled
        // group grammar as the populated rows.
        HouseGroupCard {
            Text(
                stringResource(R.string.settings_no_contacts_yet),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
    if (addressBook.isNotEmpty()) {
    HouseGroupCard {
    addressBook.forEachIndexed { index, entry ->
        // G28: a row tap opens that contact's page.
        HouseRow(
            title = entry.name,
            titleMaxLines = Int.MAX_VALUE, // Wave20: contact identity uncapped
            subtitle = entry.address,
            chevron = false,
            showDivider = index < addressBook.lastIndex,
            testTag = "address-book-row-${entry.address}",
            // Wave17: address identity subtitle body strength.
            subtitleStrong = true,
            onClick = { onOpenContact(entry.address) },
            leading = { ContactIdenticon(entry.address, SizeTokens.IconDisc) },
        )
        HouseTextButton(
            label = stringResource(R.string.common_remove),
            edgeAligned = true,
            onClick = { vm.deleteAddressBookEntry(entry.address) },
        )
    }
    }
    }
    Spacer(Modifier.height(Spacing.md))
    HouseField(
        value = bookName, onValueChange = { bookName = it; bookMessage = null },
        label = stringResource(R.string.settings_name), modifier = Modifier.fillMaxWidth(),
    )
    Spacer(Modifier.height(Spacing.md))
    HouseField(
        value = bookAddress, onValueChange = { bookAddress = it; bookMessage = null },
        label = stringResource(R.string.settings_address), singleLine = true,
        trailingIcon = {
            HouseTextButton(
                label = stringResource(R.string.settings_paste),
                onClick = {
                    clipboard.getText()?.text?.let {
                        bookAddress = it.trim(); bookMessage = null
                    }
                },
            )
        },
        modifier = Modifier.fillMaxWidth(),
    )
    bookMessage?.let {
        Spacer(Modifier.height(Spacing.md))
        HouseBanner(it, testTag = "address-book-message")
    }
    Spacer(Modifier.height(Spacing.md))
    // D9: blocker grammar — the filled primary invited a
    // tap with empty fields and answered with an error
    // message at the top of the screen. Disabled now names
    // the missing step, same as Send/Swap/Add token.
    HousePrimaryButton(
        label = stringResource(R.string.settings_add_to_address_book),
        blockerLabel = if (bookName.isBlank()) {
            stringResource(R.string.settings_enter_a_name)
        } else {
            stringResource(R.string.settings_enter_valid_address)
        },
        enabled = bookName.isNotBlank() &&
            AddressValidation.isValidEvmAddress(bookAddress.trim()),
        onClick = {
            if (bookName.isNotBlank() && AddressValidation.isValidEvmAddress(bookAddress.trim())) {
                vm.saveAddressBookEntry(bookName.trim(), bookAddress.trim())
                bookName = ""; bookAddress = ""
                bookMessage = context.getString(R.string.settings_saved_to_address_book)
            } else {
                bookMessage = context.getString(R.string.settings_enter_name_and_valid_address)
            }
        },
    )
}

/** Appearance: the VU4 mode picker and the G31c launcher-
 *  icon picker, verbatim. */
@Composable
private fun AppearanceSettingsContent(vm: WalletViewModel) {
    val app = vm.services()
    val context = androidx.compose.ui.platform.LocalContext.current
    val appearanceMode by vm.appearanceMode.collectAsState()
    // DS-8 (S23): the picker keeps its full behaviour; the
    // Theme Toggler morph glyph sits beside it and reports
    // the *effective* scheme (the mode resolved against
    // the system setting) — so on System the glyph follows
    // the phone, on Light/Dark it follows the choice.
    // VA-39: no stray sun/moon glyph beside the caption —
    // the preview cards already show the chosen ground.
    // B6 (§33): theme choices are visual previews — the
    // actual porcelain / ink grounds with hero + group
    // bars — not words in a segment. Same setter, same
    // labels; the morph glyph still reports the effective
    // scheme beside the caption.
    HouseGroupCard {
        // Wave42: appearance tile row align top at large font.
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            modifier = Modifier.fillMaxWidth()
                .testTag("appearance-choice-pill"),
            verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
        ) {
            com.chameleonsi.wallet.ui.AppearanceMode.entries.forEach { mode ->
                val selected = mode == appearanceMode
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                        // Wave30: ripple clipped + primary ink.
                        .clip(MaterialTheme.shapes.large)
                        .clickable(
                            interactionSource = null,
                            indication = androidx.compose.material3.ripple(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                            role = androidx.compose.ui.semantics.Role.RadioButton,
                        ) { vm.setAppearanceMode(mode) }
                        .semantics(mergeDescendants = true) {
                            this.selected = selected
                        }
                        .testTag(
                            "appearance-mode-" +
                                com.chameleonsi.wallet.ui.Appearance
                                    .storedValue(mode),
                        )
                        .padding(vertical = Spacing.xs),
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth()
                            .height(SizeTokens.EmptyArtSmall)
                            .background(
                                when (mode) {
                                    com.chameleonsi.wallet.ui.AppearanceMode.LIGHT ->
                                        androidx.compose.ui.graphics.SolidColor(
                                            com.chameleonsi.wallet.ui.theme.DepthColors.PageLight,
                                        )
                                    com.chameleonsi.wallet.ui.AppearanceMode.DARK ->
                                        androidx.compose.ui.graphics.SolidColor(
                                            com.chameleonsi.wallet.ui.theme.DepthColors.PageDark,
                                        )
                                    com.chameleonsi.wallet.ui.AppearanceMode.NIGHT ->
                                        androidx.compose.ui.graphics.SolidColor(
                                            com.chameleonsi.wallet.ui.theme.DepthColors.PageNight,
                                        )
                                    com.chameleonsi.wallet.ui.AppearanceMode.SYSTEM ->
                                        androidx.compose.ui.graphics.Brush
                                            .horizontalGradient(
                                                listOf(
                                                    com.chameleonsi.wallet.ui.theme.DepthColors.PageLight,
                                                    com.chameleonsi.wallet.ui.theme.DepthColors.PageDark,
                                                ),
                                            )
                                },
                                MaterialTheme.shapes.medium,
                            )
                            .then(
                                if (selected) {
                                    // Connect3h: same selection
                                    // strength as the app-icon
                                    // picker (double ring + check
                                    // badge below), not a lone
                                    // 2dp ring.
                                    Modifier.border(
                                        SizeTokens.RingStroke * 2,
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.shapes.medium,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .padding(Spacing.sm),
                    ) {
                        if (selected) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .size(SizeTokens.BadgeDisc)
                                    .background(
                                        MaterialTheme.colorScheme.primary,
                                        androidx.compose.foundation.shape.CircleShape,
                                    ),
                            ) {
                                Icon(
                                    AppIcons.CheckOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(SizeTokens.BadgeDisc * 0.7f),
                                )
                            }
                        }
                        Column(
                            verticalArrangement =
                                Arrangement.spacedBy(Spacing.sm),
                        ) {
                            Box(
                                modifier = Modifier.fillMaxWidth()
                                    .height(Spacing.lg)
                                    .background(
                                        androidx.compose.ui.graphics.Brush
                                            .linearGradient(
                                                listOf(
                                                    com.chameleonsi.wallet.ui.theme.BrandColors.HeroMid,
                                                    com.chameleonsi.wallet.ui.theme.BrandColors.HeroEnd,
                                                ),
                                            ),
                                        MaterialTheme.shapes.small,
                                    ),
                            )
                            Box(
                                modifier = Modifier.fillMaxWidth()
                                    .height(Spacing.lg)
                                    .background(
                                        if (mode ==
                                            com.chameleonsi.wallet.ui.AppearanceMode.LIGHT ||
                                            mode ==
                                            com.chameleonsi.wallet.ui.AppearanceMode.SYSTEM
                                        ) {
                                            com.chameleonsi.wallet.ui.theme.DepthColors.RaisedLight
                                        } else {
                                            com.chameleonsi.wallet.ui.theme.DepthColors.RaisedDark
                                        },
                                        MaterialTheme.shapes.small,
                                    ),
                            )
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    // Wave23: choice identity bodyMedium,
                    // fitted whole (capture: System/
                    // Midnight broke mid-word 320/font2.0).
                    HouseFittedToken(
                        text = com.chameleonsi.wallet.ui.Appearance.label(mode),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            // C3 PB-05: the helper names the chosen mode —
            // it read "System follows your phone" in every
            // mode before.
            stringResource(
                when (appearanceMode) {
                    com.chameleonsi.wallet.ui.AppearanceMode.SYSTEM ->
                        R.string.settings_appearance_system
                    com.chameleonsi.wallet.ui.AppearanceMode.LIGHT ->
                        R.string.settings_appearance_light
                    com.chameleonsi.wallet.ui.AppearanceMode.DARK ->
                        R.string.settings_appearance_dark
                    com.chameleonsi.wallet.ui.AppearanceMode.NIGHT ->
                        R.string.settings_appearance_night
                },
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            // Wave42: appearance disclosure uncapped.
            maxLines = Int.MAX_VALUE,
        )
    }
    Spacer(Modifier.height(Spacing.md))
    // 25 Dec token orders: chart-style switch — Smooth
    // line (unified) or Candles; token pages open in it.
    val chartStyle by vm.chartStyle.collectAsState()
    HouseGroupCard {
        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            Text(
                stringResource(R.string.settings_chart_style),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                modifier = Modifier.fillMaxWidth()
                    .testTag("appearance-chart-style"),
            ) {
                com.chameleonsi.wallet.ui.ChartStyle.entries.forEach { style ->
                    val selected = style == chartStyle
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f)
                            .heightIn(min = SizeTokens.TouchTarget)
                            .clip(MaterialTheme.shapes.medium)
                            .background(
                                if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                            )
                            .clickable(
                                role = androidx.compose.ui.semantics.Role.RadioButton,
                            ) { vm.setChartStyle(style) }
                            .semantics(mergeDescendants = true) {
                                this.selected = selected
                            }
                            .testTag(
                                "chart-style-" +
                                    com.chameleonsi.wallet.ui.ChartStylePolicy
                                        .storedValue(style),
                            )
                            .padding(vertical = Spacing.md),
                    ) {
                        Text(
                            stringResource(
                                if (style ==
                                    com.chameleonsi.wallet.ui.ChartStyle.SMOOTH
                                ) {
                                    R.string.settings_chart_smooth
                                } else {
                                    R.string.portfolio_chart_candles
                                },
                            ),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
    Spacer(Modifier.height(Spacing.md))
    // G31c (U20): the launcher-icon choice lives in the
    // same section. The component switch itself is
    // LauncherIcons.apply's (chosen alias enabled first);
    // this state only mirrors the recorded pick for the row.
    var launcherIcon by remember {
        mutableStateOf(
            com.chameleonsi.wallet.ui.LauncherIcons.fromStored(
                app.prefs.getString(com.chameleonsi.wallet.ui.LauncherIcons.PREF_KEY, null),
            ),
        )
    }
    // BH-208: switching the launcher icon restarts the app
    // and locks the wallet (component-alias switch) — warn
    // and confirm first instead of ejecting without notice.
    var pendingIcon by remember {
        mutableStateOf<com.chameleonsi.wallet.ui.LauncherIcon?>(null)
    }
    AppIconPicker(
        selected = launcherIcon,
        onSelect = { icon -> pendingIcon = icon },
    )
    pendingIcon?.let { icon ->
        HouseDialog(
            onDismissRequest = { pendingIcon = null },
            title = stringResource(R.string.settings_app_icon_restart_title),
            modifier = Modifier.testTag("app-icon-confirm"),
            text = {
                Text(
                    stringResource(R.string.settings_app_icon_restart_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            },
            confirmButton = {
                HousePrimaryButton(
                    label = stringResource(R.string.settings_app_icon_change),
                    fillWidth = false,
                    testTag = "app-icon-confirm-change",
                    onClick = {
                        pendingIcon = null
                        launcherIcon = icon
                        com.chameleonsi.wallet.ui.LauncherIcons.apply(context, icon)
                    },
                )
            },
            dismissButton = {
                HouseTextButton(
                    label = stringResource(R.string.common_cancel),
                    onClick = { pendingIcon = null },
                )
            },
        )
    }

}

/** Currency: the S2 display-currency picker; the exchange-
 *  rate note stays with it as the sub-screen's footnote
 *  (spec §5.9: the fact survives, inside the Currency
 *  screen — it leaves the hub, not the app). */
@Composable
private fun CurrencySettingsContent(vm: WalletViewModel) {
    val fiatCurrency by vm.fiatCurrency.collectAsState()
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.xs,
        ),
        modifier = Modifier.testTag("currency-choice-pill"),
    ) {
        com.chameleonsi.wallet.ui.FiatCurrency.entries.forEachIndexed { index, currency ->
            HouseRow(
                title = currency.code,
                // B6 (§33): symbol disc; the selected
                // currency's disc is solid primary.
                leading = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(SizeTokens.IconDisc)
                            .background(
                                if (currency == fiatCurrency) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.primary.copy(
                                        alpha = com.chameleonsi.wallet.ui.theme.AlphaTokens.Tint,
                                    )
                                },
                                androidx.compose.foundation.shape.CircleShape,
                            ),
                    ) {
                        Text(
                            currency.symbol,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (currency == fiatCurrency) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                },
                // VA-39: symbol lives in the disc only;
                // selection is a check mark, not "Selected".
                value = if (currency == fiatCurrency) "✓" else null,
                showDivider = index !=
                    com.chameleonsi.wallet.ui.FiatCurrency.entries.lastIndex,
                minHeight = SizeTokens.MenuNetworkRowHeight,
                verticalPadding = Spacing.sm,
                // Wave32: currency choice spoken selected.
                selected = currency == fiatCurrency,
                role = androidx.compose.ui.semantics.Role.RadioButton,
                testTag = "currency-${currency.code}",
                onClick = { vm.setFiatCurrency(currency) },
            )
        }
    }
    Spacer(Modifier.height(Spacing.md))
    Text(
        // Wave14: conversion disclosure full ink.
        stringResource(R.string.settings_currency_conversion_note),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

/** Networks: B25's custom networks — the built-in list, the
 *  saved customs with Remove, the trust paragraph, the G31g
 *  chain directory and the add form, verbatim. The form
 *  lives here now, not inline on a hub (spec §5.9). */
@Composable
private fun NetworksSettingsContent(vm: WalletViewModel) {
    val customChains by vm.customChains.collectAsState()
    val customNetMessage by vm.customNetMessage.collectAsState()
    // AUD-032: rememberSaveable, not remember — this content
    // leaves composition when the Settings sub-screen changes,
    // and plain remember silently discarded a nearly complete
    // form (five fields, long RPC URLs, an edited directory
    // prefill) on one accidental Back tap.
    // UI2-11 fix round correction (register AUD-032 carries
    // the same entry): the survival claim AUD-032 recorded
    // was half the mechanism. Bare rememberSaveable did not
    // survive the switch — VM verification of the identical
    // Contacts and watch forms proved a leaving branch is
    // disposed unsaved and reads empty on return; only
    // recreation survived, on the saved-state registry.
    // The draft now survives sub-screen switches because
    // SettingsScreen composes every branch inside the
    // SaveableStateHolder AppRoot owns — the provider
    // saves this branch on disposal and restores it on
    // re-entry. The fields stay rememberSaveable: both
    // halves are load-bearing.
    var netName by rememberSaveable { mutableStateOf("") }
    var netChainId by rememberSaveable { mutableStateOf("") }
    var netRpc by rememberSaveable { mutableStateOf("") }
    var netExplorer by rememberSaveable { mutableStateOf("") }
    var netSymbol by rememberSaveable { mutableStateOf("") }
    // C3 item 8: search first, one visible list, tap a row
    // for its detail sheet. No single-active-chain is
    // invented — every network stays live at once.
    var netQuery by rememberSaveable { mutableStateOf("") }
    var detailChainId by rememberSaveable { mutableStateOf<Long?>(null) }
    val recentIds by vm.recentNetworkIds.collectAsState()
    val overrides by vm.rpcOverrides.collectAsState()
    fun matches(chain: com.chameleonsi.wallet.chains.Chain): Boolean =
        com.chameleonsi.wallet.ui.NetworkListPolicy.matches(
            netQuery, chain.name, chain.nativeSymbol, chain.chainId,
        )
    val shownCustoms = customChains.filter { matches(it) }
    val shownBuiltIns = com.chameleonsi.wallet.chains.Chain.BUILT_INS
        .filter { matches(it) }
    val recentChains = if (netQuery.isBlank()) {
        recentIds.mapNotNull { id ->
            (customChains + com.chameleonsi.wallet.chains.Chain.BUILT_INS)
                .firstOrNull { it.chainId == id }
        }
    } else {
        emptyList()
    }

    HouseSearchField(
        value = netQuery,
        onValueChange = { netQuery = it },
        placeholder = stringResource(R.string.settings_search_networks),
        testTag = "networks-search",
    )
    if (recentChains.isNotEmpty()) {
        Spacer(Modifier.height(Spacing.md))
        HouseSectionLabel(stringResource(R.string.settings_recent_networks))
        Spacer(Modifier.height(Spacing.sm))
        HouseGroupCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = Spacing.lg, vertical = Spacing.xs,
            ),
        ) {
            recentChains.forEachIndexed { index, chain ->
                HouseRow(
                    title = chain.name,
                    titleMaxLines = Int.MAX_VALUE,
                    value = chain.nativeSymbol,
                    chevron = false,
                    showDivider = index != recentChains.lastIndex,
                    minHeight = SizeTokens.MenuNetworkRowHeight,
                    verticalPadding = Spacing.sm,
                    testTag = "net-recent-${chain.chainId}",
                    leading = {
                        TokenIcon(
                            symbol = chain.name,
                            chainId = chain.chainId,
                            contract = null,
                            iconSize = SizeTokens.IconDisc,
                        )
                    },
                    onClick = {
                        detailChainId = chain.chainId
                        vm.noteRecentNetwork(chain.chainId)
                    },
                )
            }
        }
    }
    if (shownCustoms.isNotEmpty()) {
        Spacer(Modifier.height(Spacing.md))
        HouseSectionLabel(stringResource(R.string.settings_your_networks))
        Spacer(Modifier.height(Spacing.sm))
        // B6 (§34): customs in one filled group, chain
        // colour disc identity; Remove is alert-coloured
        // and two-step (destructive grammar) — same
        // handler, recorded mechanical safety change.
        var confirmingRemove by rememberSaveable {
            mutableStateOf<Long?>(null)
        }
        HouseGroupCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = Spacing.lg, vertical = Spacing.xs,
            ),
        ) {
            shownCustoms.forEachIndexed { index, chain ->
                // Wave39: chain row/Remove align first line at large font.
                Row(verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        HouseRow(
                            title = chain.name,
                titleMaxLines = Int.MAX_VALUE, // Wave20: chain identity uncapped
                            value = chain.nativeSymbol,
                            chevron = false,
                            testTag = "net-custom-${chain.chainId}",
                            onClick = {
                                detailChainId = chain.chainId
                                vm.noteRecentNetwork(chain.chainId)
                            },
                            showDivider = false,
                            minHeight = SizeTokens.MenuNetworkRowHeight,
                            verticalPadding = Spacing.sm,
                            leading = {
                                TokenIcon(
                                    symbol = chain.name,
                                    chainId = chain.chainId,
                                    contract = null,
                                    iconSize = SizeTokens.IconDisc,
                                )
                            },
                        )
                    }
                    HouseTextButton(
                        label = if (confirmingRemove == chain.chainId) {
                            stringResource(R.string.settings_remove_question)
                        } else {
                            stringResource(R.string.common_remove)
                        },
                        destructive = true,
                        testTag = "net-remove-${chain.chainId}",
                        onClick = {
                            if (confirmingRemove == chain.chainId) {
                                confirmingRemove = null
                                vm.removeCustomNetwork(chain.chainId)
                            } else {
                                confirmingRemove = chain.chainId
                            }
                        },
                    )
                }
                if (index != shownCustoms.lastIndex) {
                    androidx.compose.material3.HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
            }
        }
    }
    Spacer(Modifier.height(Spacing.md))
    HouseSectionLabel(
        stringResource(
            R.string.settings_built_in_networks,
            // BH-206: while searching the count is what is
            // shown, not the whole catalogue.
            if (netQuery.isBlank()) {
                com.chameleonsi.wallet.chains.Chain.BUILT_INS.size
            } else {
                shownBuiltIns.size
            },
        ),
    )
    Spacer(Modifier.height(Spacing.sm))
    if (shownBuiltIns.isEmpty() && shownCustoms.isEmpty()) {
        Text(
            stringResource(R.string.settings_no_networks_match),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.testTag("networks-no-match"),
        )
        Spacer(Modifier.height(Spacing.sm))
    } else if (shownBuiltIns.isNotEmpty()) {
        HouseGroupCard(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                horizontal = Spacing.lg, vertical = Spacing.xs,
            ),
        ) {
            shownBuiltIns.forEachIndexed { index, chain ->
                HouseRow(
                    title = chain.name,
                    titleMaxLines = Int.MAX_VALUE,
                    // State at a glance: a custom connection
                    // is named; bundled rows stay title-only.
                    subtitle = overrides[chain.chainId]?.let {
                        stringResource(
                            R.string.settings_custom_connection,
                            runCatching { java.net.URI(it).host }
                                .getOrNull() ?: "Custom endpoint",
                        )
                    },
                    subtitleStrong = true,
                    value = chain.nativeSymbol,
                    chevron = false,
                    showDivider = index != shownBuiltIns.lastIndex,
                    minHeight = SizeTokens.MenuNetworkRowHeight,
                    verticalPadding = Spacing.sm,
                    testTag = "net-builtin-${chain.chainId}",
                    leading = {
                        TokenIcon(
                            symbol = chain.name,
                            chainId = chain.chainId,
                            contract = null,
                            iconSize = SizeTokens.IconDisc,
                        )
                    },
                    onClick = {
                        detailChainId = chain.chainId
                        vm.noteRecentNetwork(chain.chainId)
                    },
                )
            }
        }
    }
    // BH-206: trust note is not a second catalogue;
    // searching hides everything but the filtered lists.
    if (netQuery.isBlank()) {
    Spacer(Modifier.height(Spacing.sm))
    // Organisation: one connection disclosure, not two
    // expanders with the same title and different bodies
    // (this one and RpcOverridesSection's). Both notes are
    // preserved verbatim inside the single expander.
    HouseDetailsExpander(
        title = stringResource(R.string.settings_how_your_connection_is_used),
        testTag = "networks-intro-details",
    ) {
        Text(
            stringResource(R.string.settings_network_trust_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.md))
        Text(
            stringResource(R.string.settings_rpc_connection_note),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
    }
    // C3: network detail sheet — figures first, connection
    // editor inside (one chain list, not two).
    detailChainId?.let { id ->
        val chain = (customChains +
            com.chameleonsi.wallet.chains.Chain.BUILT_INS)
            .firstOrNull { it.chainId == id }
        if (chain != null) {
            val isCustom = customChains.any { it.chainId == id }
            HouseSheet(onDismissRequest = { detailChainId = null }) {
                Column(
                    modifier = Modifier.fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .houseSheetPadding()
                        // BH-207: Save stays above the keyboard.
                        .imePadding()
                        .testTag("network-detail-sheet"),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    HouseSheetTitle(chain.name)
                    HouseInfoRow(
                        stringResource(R.string.settings_chain_id),
                        chain.chainId.toString(),
                        valueMono = true, reflow = true,
                    )
                    if (chain.explorerBase.isNotBlank()) {
                        HouseInfoRow(
                            stringResource(R.string.settings_explorer_host),
                            runCatching {
                                java.net.URI(chain.explorerBase).host
                            }.getOrNull() ?: chain.explorerBase,
                            reflow = true,
                        )
                    }
                    if (!isCustom) {
                        HouseInfoRow(
                            stringResource(R.string.settings_connection),
                            overrides[chain.chainId]?.let {
                                stringResource(
                                    R.string.settings_custom_connection,
                                    runCatching { java.net.URI(it).host }
                                        .getOrNull() ?: "Custom endpoint",
                                )
                            } ?: stringResource(
                                R.string.settings_bundled_connection,
                            ),
                            reflow = true,
                        )
                        RpcOverrideEditor(vm, chain, overrides[chain.chainId])
                    }
                }
            }
        }
    }
    // BH-206: search filters the WHOLE page — directory,
    // add form and overrides stand down while searching.
    if (netQuery.isNotBlank()) return
    Spacer(Modifier.height(Spacing.md))
    // RETEST10H VA-37: picker self-labels directory.
    // G31 / W4-14: the chain directory — a tap prefills the
    // manual form below; Add still validates + live-checks.
    ChainDirectoryPicker(
        onPick = { entry ->
            val data = com.chameleonsi.wallet.chains.ChainDirectory.prefill(entry)
            netName = data.name
            netChainId = data.chainId.toString()
            netRpc = data.rpcUrl
            netExplorer = data.explorerBase
            netSymbol = data.nativeSymbol
            vm.clearCustomNetMessage()
        },
    )
    Spacer(Modifier.height(Spacing.md))
    HouseSectionLabel(stringResource(R.string.settings_add_network))
    // DS-3 (X6): house chrome only — the form's result
    // line is the ViewModel's customNetMessage below (a
    // form outcome, not a field error), unchanged.
    HouseGroupCard {
    HouseField(netName, { netName = it; vm.clearCustomNetMessage() }, label = stringResource(R.string.settings_network_name), modifier = Modifier.fillMaxWidth().testTag("net-name"))
    Spacer(Modifier.height(Spacing.sm))
    HouseField(netChainId, { netChainId = it; vm.clearCustomNetMessage() }, label = stringResource(R.string.settings_chain_id), modifier = Modifier.fillMaxWidth().testTag("net-chain-id"))
    Spacer(Modifier.height(Spacing.sm))
    HouseField(netRpc, { netRpc = it; vm.clearCustomNetMessage() }, label = stringResource(R.string.settings_rpc_url_https), modifier = Modifier.fillMaxWidth().testTag("net-rpc"))
    Spacer(Modifier.height(Spacing.sm))
    HouseField(netSymbol, { netSymbol = it; vm.clearCustomNetMessage() }, label = stringResource(R.string.settings_currency_symbol_example), modifier = Modifier.fillMaxWidth().testTag("net-symbol"))
    Spacer(Modifier.height(Spacing.sm))
    HouseField(netExplorer, { netExplorer = it; vm.clearCustomNetMessage() }, label = stringResource(R.string.settings_explorer_url_optional), modifier = Modifier.fillMaxWidth().testTag("net-explorer"))
    Spacer(Modifier.height(Spacing.md))
    customNetMessage?.let {
        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) // Wave14: result message
    }
    HousePrimaryButton(
    label = stringResource(R.string.settings_add_network),
    testTag = "net-add",
    onClick = { vm.addCustomNetwork(netName, netChainId, netRpc, netExplorer, netSymbol) },
    )
    }
    // IMPORTEDB8 (A5): per-chain RPC overrides for the built-in
    // networks — title-only rows, one editor open at a time.
    Spacer(Modifier.height(Spacing.lg))
    RpcOverridesSection(vm)
}

/**
 * IMPORTEDB8 (A5): "Your RPC endpoints" — one title-only row per
 * built-in network; a row carries a subtitle only when an
 * override is set (state the user needs at a glance).
 * Tapping a row opens its editor. The disclosure line
 * states the failover behaviour plainly: the user's
 * endpoint first, bundled endpoints as backup.
 */
@Composable
fun RpcOverridesSection(vm: WalletViewModel) {
    // Dead state removed with the duplicate catalogue:
    // the override/expanded/query state was collected and
    // never read once the editor moved into each network's
    // detail sheet. The connection disclosure lives in the
    // single expander above the directory picker.
    val message by vm.rpcOverrideMessage.collectAsState()
    HouseSectionLabel(stringResource(R.string.settings_your_own_connection))
    message?.let {
        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) // Wave14
    }
    // RECHECK F3 (RSRCH-021): export/import the whole set.
    // Export copies the document; import pastes one and every
    // endpoint is chain-id-verified before it is stored.
    // RETEST10H SA-18: RPC URLs embed provider API keys, so
    // the pasted export CAN contain credentials — plain
    // remember only, never saved instance state.
    var importText by remember { mutableStateOf("") }
    var showImport by rememberSaveable { mutableStateOf(false) }
    val exportContext = androidx.compose.ui.platform.LocalContext.current
    // Wave42: rpc export row align top at large font.
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
        HouseSecondaryButton(
        label = stringResource(R.string.settings_copy_export),
        modifier = Modifier.weight(1f),
        testTag = "rpc-overrides-export",
        onClick = {
                com.chameleonsi.wallet.ui.ClipboardGuard.copySensitive(
                    exportContext,
                    exportContext.getString(R.string.settings_rpc_overrides_label),
                    vm.exportRpcOverrides(),
                )
            },
        )
        HouseSecondaryButton(
        label = stringResource(R.string.settings_import),
        modifier = Modifier.weight(1f),
        testTag = "rpc-overrides-import-toggle",
        onClick = { showImport = !showImport },
        )
    }
    if (showImport) {
        HouseField(
            value = importText, onValueChange = { importText = it; vm.clearRpcOverrideMessage() },
            label = stringResource(R.string.settings_paste_export),
            modifier = Modifier.fillMaxWidth().testTag("rpc-overrides-import-text"),
        )
        HousePrimaryButton(
        label = stringResource(R.string.settings_verify_and_import),
        enabled = importText.isNotBlank(),
        testTag = "rpc-overrides-import-run",
        onClick = {
                vm.importRpcOverrides(importText)
                importText = ""
                showImport = false
            },
        )
    }
    Spacer(Modifier.height(Spacing.sm))
    // BH-206: no second catalogue of override rows — the
    // editor lives in each network's detail sheet above
    // (one chain list, not two). Export/import stay here.
    Text(
        "Tap a network above to set its endpoint.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.testTag("rpc-overrides-hint"),
    )
}

/**
 * IMPORTEDB8 (A5 + WB #16): the one override editor, shared by
 * Settings → Networks and the onboarding Advanced step —
 * both write through the ViewModel's verified save path.
 */
@Composable
fun RpcOverrideEditor(
    vm: WalletViewModel,
    chain: com.chameleonsi.wallet.chains.Chain,
    currentOverride: String?,
) {
    var url by rememberSaveable(chain.chainId, currentOverride) {
        mutableStateOf(currentOverride ?: "")
    }
    // BH-207: diagnosis where the field is. The save
    // outcome used to render only in the overrides section
    // far below, so an invalid endpoint in the detail
    // sheet failed silently. Shape errors show inline as
    // typed; the verified-save outcome shows here too.
    val saveMessage by vm.rpcOverrideMessage.collectAsState()
    var messageForUrl by rememberSaveable(chain.chainId) {
        mutableStateOf<String?>(null)
    }
    val shapeError = if (url.isBlank()) {
        null
    } else {
        com.chameleonsi.wallet.chains.RpcOverrides.validate(
            url.trim(), allowCleartextLocal = false,
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        HouseField(
            // BH-704: editing clears the stale endpoint result.
            url, { url = it; messageForUrl = null; vm.clearRpcOverrideMessage() },
            label = stringResource(R.string.settings_chain_rpc_url, chain.name),
            modifier = Modifier.fillMaxWidth()
                .testTag("rpc-override-url-${chain.chainId}"),
        )
        shapeError?.let { error ->
            Text(
                error,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.testTag("rpc-override-error-${chain.chainId}"),
            )
        }
        if (shapeError == null && messageForUrl == url.trim()) {
            saveMessage?.let { message ->
                Text(
                    message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("rpc-override-message-${chain.chainId}"),
                )
            }
        }
        // Wave42: rpc save row align top at large font.
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
            HousePrimaryButton(
            label = stringResource(R.string.settings_save_endpoint),
            enabled = url.isNotBlank() && shapeError == null,
            modifier = Modifier.weight(1f),
            testTag = "rpc-override-save-${chain.chainId}",
            fillWidth = false,
            onClick = {
                messageForUrl = url.trim()
                vm.setRpcOverride(chain, url)
            },
            )
            if (currentOverride != null) {
                HouseSecondaryButton(
                label = stringResource(R.string.settings_use_bundled),
                modifier = Modifier.weight(1f),
                testTag = "rpc-override-clear-${chain.chainId}",
                onClick = { vm.clearRpcOverride(chain) },
                )
            }
        }
    }
}

/** Advanced: About (and Licences off it). BUGFIX B1
 *  (CORE-054/059/159): the generic "Your own API keys" form
 *  that used to head this screen is removed — nothing in the
 *  app consumed those keys (nothing reads apiKeys now),
 *  so storing them was needless secret custody.
 *  Keys already in a vault are migrated out on load
 *  (WalletSecrets.consumedOnly). */
@Composable
private fun AdvancedSettingsContent(
    vm: WalletViewModel,
    // UPSTREAM-DATA Batch 1: the Licences screen is reached
    // from the About block below — About stays a fact
    // sheet, not a hub row, and Licences hangs off it.
    onLicences: () -> Unit = {},
) {
    // DEEPTEST C: same top breathing room the Security
    // sub-screen opens with; the card no longer sits flush
    // under the top bar.
    Spacer(Modifier.height(Spacing.md))
    // Keep the no-keys disclosure together with its explanation.
    HouseGroupCard {
        // Wave39: disc aligns first line at large font.
        Row(verticalAlignment = if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically) {
            SettingsIconDisc(
                AppIcons.CheckBadge,
                com.chameleonsi.wallet.ui.theme.successColor(),
                SizeTokens.IconDisc,
            )
            Spacer(Modifier.width(Spacing.md))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.settings_no_account_needed), // VA-32 plain label
// Wave25: explicit full ink.
                    color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleLarge,
                    // Wave39: no-account title identity uncapped.
                    maxLines = Int.MAX_VALUE,
                )
                Spacer(Modifier.height(Spacing.xs))
                Text(
                    stringResource(R.string.settings_prices_history_swaps_work),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    // Wave39: no-account disclosure uncapped.
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
    // ADJ / QA-017 (ChameleonSI's adjudication, 8 Dec 2026):
    // the About block, at the foot of Advanced — the QA
    // register's own placement. It is deliberately NOT a
    // hub row: SettingsHubPolicy's inventory is pinned
    // (every destination exactly once, tint cycle and the
    // compact-fit arithmetic keyed to it), and About is a
    // fact sheet, not a destination. The facts are read
    // from the installed package, never hardcoded
    // (AboutPolicy carries the formatting + the honesty
    // rule); a lookup that fails renders "Unknown".
    Spacer(Modifier.height(Spacing.xl))
    HouseSectionLabel(stringResource(R.string.settings_developer_details))
    Spacer(Modifier.height(Spacing.sm))
    val aboutContext = androidx.compose.ui.platform.LocalContext.current
    val aboutFacts = remember {
        val info = runCatching {
            aboutContext.packageManager.getPackageInfo(aboutContext.packageName, 0)
        }.getOrNull()
        com.chameleonsi.wallet.ui.AboutPolicy.Facts(
            versionName = info?.versionName,
            versionCode = info?.let {
                androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(it)
            },
            packageName = aboutContext.packageName,
            debuggable = (aboutContext.applicationInfo.flags and
                android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0,
        )
    }
    HouseGroupCard(modifier = Modifier.testTag("about-section")) {
        // VA-32: developer detail only — App/Version live on
        // the About screen (More), not duplicated here; plain
        // labels, no SHA pin in the engine value.
        // SA-01: row labels are resources; the when keys stay
        // AboutPolicy's English row names (match keys, not copy).
        val appPackageLabel = stringResource(R.string.settings_app_package)
        val buildTypeLabel = stringResource(R.string.settings_build_type)
        val walletEngineLabel = stringResource(R.string.settings_wallet_engine)
        val aboutRows = com.chameleonsi.wallet.ui.AboutPolicy.rows(aboutFacts)
            .filter { it.label !in setOf("App", "Version") }
            .map { row ->
                when (row.label) {
                    "Package" -> row.copy(label = appPackageLabel)
                    "Build" -> row.copy(label = buildTypeLabel)
                    "Wallet engine" -> row.copy(
                        label = walletEngineLabel,
                        value = row.value.substringBefore(" ("),
                    )
                    else -> row
                }
            }
        aboutRows.forEachIndexed { index, row ->
            HouseInfoRow(
                label = row.label,
                value = row.value,
                modifier = Modifier,
            
            /* Wave26: fitted whole */ reflow = true,
)
            // DEEPTEST C: md between fact rows, none trailing
            // (was sm after every row incl. the last, which
            // read compressed on top and lopsided below).
            if (index < aboutRows.lastIndex) {
                Spacer(Modifier.height(Spacing.md))
            }
        }
        // Organisation: Licences is part of this group, not
        // a second card directly beneath it — one filled
        // group per job, as in Security.
        Spacer(Modifier.height(Spacing.md))
        HouseRow(
            title = stringResource(R.string.licences_title),
            value = com.chameleonsi.wallet.ui.LicencesPolicy.ENTRIES.size.toString(),
            chevron = false,
            // VA-01: menu rows 64 -> RowMinHeight 56dp.
        minHeight = SizeTokens.RowMinHeight,
            verticalPadding = Spacing.sm,
            testTag = "about-licences",
            leading = {
                SettingsIconDisc(
                    // VA-32: document icon for Licences.
                    AppIcons.CopyOutline,
                    com.chameleonsi.wallet.ui.theme.AllocationColors.Palette[3],
                    SizeTokens.IconDisc,
                )
            },
            onClick = onLicences,
        )
    }
    // VA-39: Feedback lives in Advanced, not Appearance
    // (R4 gap #8 toggles, moved verbatim; tags unchanged).
    // Title-only toggle rows (the house grammar); the sound
    // default is ON (shipped behaviour, FeedbackPolicy), the
    // device silent policy still wins over the toggle.
    Spacer(Modifier.height(Spacing.lg))
    HouseSectionLabel(stringResource(R.string.settings_feedback))
    Spacer(Modifier.height(Spacing.sm))
    HouseGroupCard(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            horizontal = Spacing.lg, vertical = Spacing.xs,
        ),
    ) {
    val reduceMotion by vm.reduceMotion.collectAsState()
    DefenseToggleRow(
        title = stringResource(R.string.settings_reduce_motion),
        checked = reduceMotion,
        tag = "feedback-reduce-motion",
    ) { on -> vm.setReduceMotion(on) }
    val successSound by vm.successSound.collectAsState()
    DefenseToggleRow(
        title = stringResource(R.string.settings_success_sound),
        checked = successSound,
        tag = "feedback-success-sound",
        divider = false,
    ) { on -> vm.setSuccessSound(on) }
    }
}

/**
 * The 4-point warning shown before a recovery-phrase reveal (B16,
 * Rainbow/MetaMask pattern): the user must pass this sheet and then
 * re-enter their password before any word is displayed.
 */
@Composable
fun PhraseWarningContent(onContinue: () -> Unit, onCancel: () -> Unit) {
    Column {
        // Wave21: phrase-warning heading titleMedium.
        Text(stringResource(R.string.settings_before_you_reveal_it), color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            stringResource(R.string.settings_1_never_share_your_phrase_anyone_who_has_it_can_take_everyth),
            // Wave25: phrase safety bodyMedium full ink.
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            stringResource(R.string.settings_2_your_phrase_is_your_wallet_there_is_no_password_reset_and),
            // Wave25: phrase safety bodyMedium full ink.
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            stringResource(R.string.settings_3_hide_your_screen_make_sure_nobody_can_see_it_and_no_camera),
            // Wave25: phrase safety bodyMedium full ink.
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.sm))
        Text(
            stringResource(R.string.settings_4_support_will_never_ask_for_it_anyone_who_asks_a_website_an),
            // Wave25: phrase safety bodyMedium full ink.
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.md))
        HousePrimaryButton(
        label = stringResource(R.string.settings_i_understand_continue),
        onClick = onContinue,
        )
        HouseTextButton(
        label = stringResource(R.string.common_cancel),
        onClick = onCancel,
        )
    }
}

/** One Defense System check: named, described, individually toggleable (B17). */
@Composable
fun DefenseToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    tag: String,
    divider: Boolean = true,
    // B6 (§32): optional identity disc (privacy
    // rows); safety-check rows stay disc-free sober.
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    iconColor: androidx.compose.ui.graphics.Color? = null,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    val haptics = rememberHapticPerformer()
    Column {
    Row(
        modifier = Modifier.fillMaxWidth()
            // Anatomy package (VH-402/620): one menu species.
            // Title-only toggle = menu row 64 (RowMinHeight,
            // vpad sm, disc 44) — the old ThumbRowHeight/md
            // floor made it 68-76dp beside 64dp destinations
            // and pushed More's Password row under the nav.
            // Subtitled toggle = the single Security species
            // 74 (title 24 + xs + body 22 + md padding);
            // longer safety copy still wraps and grows.
            .heightIn(
                min = if (subtitle == null) {
                    SizeTokens.RowMinHeight
                } else {
                    SizeTokens.MenuSubtitledRowHeight
                },
            )
            // Wave31: safety toggle ripple clipped to
            // card radius + paired onSurface ink.
            .clip(MaterialTheme.shapes.medium)
            .toggleable(
                value = checked,
                enabled = enabled,
                interactionSource = null,
                indication = androidx.compose.material3.ripple(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                role = androidx.compose.ui.semantics.Role.Switch,
            ) { on -> haptics.perform(Haptics.Action.TOGGLE); onChange(on) }
            // BH-S20/218: title/subtitle + switch state merge
            // into one labelled TalkBack node.
            .semantics(mergeDescendants = true) {}
            .testTag(tag)
            .padding(
                vertical = if (subtitle == null) Spacing.sm else Spacing.md,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        // Wave34: safety switch aligns with the first
        // line when title/subtitle wrap tall at large
        // font; normal font unchanged.
        verticalAlignment = if (
            androidx.compose.ui.platform.LocalDensity
                .current.fontScale > 1.15f
        ) {
            androidx.compose.ui.Alignment.Top
        } else {
            androidx.compose.ui.Alignment.CenterVertically
        },
    ) {
        if (icon != null && iconColor != null) {
            // DEEPTEST C: 48dp disc, same as More destinations
            // and the Settings hub (was the 32dp DiscSmall,
            // which read shrunken beside them).
            SettingsIconDisc(icon, iconColor, SizeTokens.IconDisc)
            Spacer(Modifier.width(Spacing.md))
        }
        Column(modifier = Modifier.weight(1f).padding(end = Spacing.md)) {
            // ADJ / QA-022: the row's title is a heading
            // (a name, never a figure) — the heading role
            // drops the title scale's tnum so compound
            // titles keep the font's own hyphen instead of
            // the tabular substitute (see Theme.asHeading).
            Text(title, style = MaterialTheme.typography.titleMedium.asHeading(), color = MaterialTheme.colorScheme.onSurface)
            if (subtitle != null) {
                Spacer(Modifier.height(Spacing.xs))
                // VA-02: the subtitle is the only explanation
                // of a safety check — it wraps in full (never
                // ellipsised), one step down so two lines cost
                // about one old line.
                // Wave14: safety-check explanation is
                // not small print (VA-02 wraps in full).
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        // G7: a committed settings change earns a click
        // (row toggleable above; switch is display only).
        // Wave27: safety toggle switch explicit
        // house colours, not library defaults.
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = MaterialTheme.colorScheme.primary,
                // BH-S25: unchecked state must clear 3:1 —
                // outline on surfaceVariant was ~1.2:1;
                // onSurfaceVariant clears it in all themes.
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledCheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledCheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                disabledUncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledUncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                // Wave34: switch disabled border/icon
                // explicit, not library defaults.
                disabledCheckedBorderColor = MaterialTheme.colorScheme.outline,
                disabledUncheckedBorderColor = MaterialTheme.colorScheme.outline,
                checkedIconColor = MaterialTheme.colorScheme.primary,
                uncheckedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledCheckedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                disabledUncheckedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
    }
    if (divider) {
        androidx.compose.material3.HorizontalDivider(
                // Wave34: divider thickness house hairline.
                thickness = Spacing.hairline,
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
    }
}

/**
 * B18: the user's own price-impact ceiling (Tonkeeper's stops shape).
 * A swap whose price impact is above the chosen stop is blocked, with
 * the ceiling named on the quote card. Layered under B17's absolute
 * 50% forbidden ceiling, which no setting can raise.
 */
@Composable
fun ImpactCeilingRow(selected: Int, onSelect: (Int) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = Spacing.md)) {
        Text(
            // VA-33: plain name (was "Price-impact ceiling").
            stringResource(R.string.settings_price_impact_ceiling),
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleMedium.asHeading(),
        )
        Spacer(Modifier.height(Spacing.xs))
        // VA-02: safety fact wraps in full, never
        // ellipsised: the chosen limit blocks, and 50%+
        // is always blocked.
        Text(
            stringResource(R.string.settings_block_any_swap_whose_price_impact_is_above_this_swaps_at_50),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(Spacing.md))
        // VA-33: one segmented track like the chart-range
        // control — every option is pill-drawn, never bare
        // text beside a lone selected pill. VA-15 (batch
        // 6): converged on the house segment anatomy —
        // SegmentColors white pill + black label on the
        // grey track, 36dp visual pill centred in the 48dp
        // touch item (was a fourth species: primary /
        // secondaryContainer 48dp pills). Selection, tags
        // and the block itself are unchanged.
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            // Wave29: impact track surface content ink explicit.
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            // Wave42: impact pill row align top at large font.
            Row(
                horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                modifier = Modifier.padding(Spacing.xs),
                verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
            ) {
                for (pct in com.chameleonsi.wallet.send.DefenseSettings.IMPACT_CEILING_STOPS) {
                    val isSelected = pct == selected
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.weight(1f)
                            .heightIn(min = SizeTokens.TouchTarget)
                            // Wave30: ripple clipped to pill +
                            // paired ink (active/inactive).
                            .clip(MaterialTheme.shapes.extraLarge)
                            .clickable(
                                interactionSource = null,
                                indication = androidx.compose.material3.ripple(
                                    color = if (isSelected) {
                                        com.chameleonsi.wallet.ui.theme
                                            .SegmentColors.OnActivePill
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                ),
                                role = androidx.compose.ui.semantics.Role.Tab,
                            ) { if (!isSelected) onSelect(pct) }
                            .semantics(mergeDescendants = true) {
                                this.selected = isSelected
                            }
                            .testTag("impact-ceiling-$pct"),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.fillMaxWidth()
                                // Wave19: impact pill grows at
                                // large font, never clips %.
                                .heightIn(min = SizeTokens.SegmentPillHeight)
                                .background(
                                    if (isSelected) {
                                        com.chameleonsi.wallet.ui.theme
                                            .SegmentColors.ActivePill
                                    } else {
                                        androidx.compose.ui.graphics
                                            .Color.Transparent
                                    },
                                    MaterialTheme.shapes.extraLarge,
                                )
                                .padding(vertical = Spacing.xs),
                        ) {
                            Text(
                                stringResource(R.string.swap_percent, pct),
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) {
                                    com.chameleonsi.wallet.ui.theme
                                        .SegmentColors.OnActivePill
                                } else {
                                    com.chameleonsi.wallet.ui.theme
                                        .segmentInactiveColor()
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * G31c (U20): the launcher-icon picker — three variants of the
 * shipped wallet mark (Default / Violet / Midnight), the
 * selected one filled, in the ImpactCeilingRow's shape.
 * Selecting a variant switches the home-screen icon via the
 * activity-aliases; the mark itself never changes, only its
 * background.
 */
@Composable
fun AppIconPicker(
    selected: com.chameleonsi.wallet.ui.LauncherIcon,
    onSelect: (com.chameleonsi.wallet.ui.LauncherIcon) -> Unit,
) {
    // B6 (§33): the picker shows the actual icon — mascot
    // face on each variant's ground — not a word chip.
    // The face art never changes; only the ground does.
    HouseGroupCard {
        Text(stringResource(R.string.settings_app_icon), color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Spacing.md))
        // Wave42: app icon tile row align top at large font.
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = if (LocalDensity.current.fontScale > 1.15f) Alignment.Top else Alignment.CenterVertically,
        ) {
            for (icon in com.chameleonsi.wallet.ui.LauncherIcon.entries) {
                val isSelected = icon == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                        // Wave30: ripple clipped + primary ink.
                        .clip(MaterialTheme.shapes.large)
                        .clickable(
                            interactionSource = null,
                            indication = androidx.compose.material3.ripple(
                                color = MaterialTheme.colorScheme.primary,
                            ),
                            role = androidx.compose.ui.semantics.Role.RadioButton,
                        ) { if (!isSelected) onSelect(icon) }
                        .semantics(mergeDescendants = true) {
                            this.selected = isSelected
                            // BH-208: each variant names itself —
                            // all three used to announce the same
                            // generic wallet-logo description.
                            contentDescription =
                                com.chameleonsi.wallet.ui.LauncherIcons.label(icon) +
                                    " app icon"
                        }
                        .testTag("app-icon-${com.chameleonsi.wallet.ui.LauncherIcons.storedValue(icon)}")
                        .padding(vertical = Spacing.xs),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(SizeTokens.EmptyArtSmall)
                            .background(
                                when (icon) {
                                    // Preview = real icon: grounds mirror
                                    // res/drawable/ic_launcher_background*.xml
                                    // (default #4F46E5 -> #7C3AED).
                                    com.chameleonsi.wallet.ui.LauncherIcon.DEFAULT ->
                                        androidx.compose.ui.graphics.Brush.linearGradient(
                                            listOf(
                                                com.chameleonsi.wallet.ui.theme.BrandColors.MintGround,
                                                com.chameleonsi.wallet.ui.theme.BrandColors.MintDeep,
                                            ),
                                        )
                                    com.chameleonsi.wallet.ui.LauncherIcon.VIOLET ->
                                        androidx.compose.ui.graphics.Brush.linearGradient(
                                            listOf(
                                                com.chameleonsi.wallet.ui.theme.BrandColors.HeroEnd,
                                                com.chameleonsi.wallet.ui.theme.BrandColors.HeroMid,
                                            ),
                                        )
                                    com.chameleonsi.wallet.ui.LauncherIcon.MIDNIGHT ->
                                        androidx.compose.ui.graphics.SolidColor(
                                            com.chameleonsi.wallet.ui.theme.BrandColors.MidnightGround,
                                        )
                                },
                                MaterialTheme.shapes.large,
                            )
                            .then(
                                if (isSelected) {
                                    // VA-39: clear selection ring —
                                    // double-weight primary border.
                                    Modifier.border(
                                        SizeTokens.RingStroke * 2,
                                        MaterialTheme.colorScheme.primary,
                                        MaterialTheme.shapes.large,
                                    )
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        // Adaptive scale: 60.5dp art inside the 72dp
                        // visible window of the 108dp canvas.
                        Mascot(SizeTokens.EmptyArtSmall * 0.84f, decorative = true)
                        if (isSelected) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .padding(Spacing.xs)
                                    .size(SizeTokens.BadgeDisc)
                                    .background(
                                        MaterialTheme.colorScheme.primary,
                                        androidx.compose.foundation.shape.CircleShape,
                                    ),
                            ) {
                                Icon(
                                    AppIcons.CheckOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    // Visual1h: glyph inside disc.
                                    modifier = Modifier.size(SizeTokens.BadgeDisc * 0.7f),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(Spacing.sm))
                    // Wave23: choice identity bodyMedium,
                    // fitted whole (capture: System/
                    // Midnight broke mid-word 320/font2.0).
                    HouseFittedToken(
                        text = com.chameleonsi.wallet.ui.LauncherIcons.label(icon),
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            }
        }
    }
}

/**
 * RECHECK F3 (RSRCH-053): encrypted backup file section —
 * see EncryptedBackup for the format. Title-only rows; the
 * forms open in place. Passwords live in plain remember and
 * are cleared on every exit path (UI2-11 discipline).
 */
@Composable
private fun EncryptedBackupSection(vm: WalletViewModel, onMessage: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var mode by remember { mutableStateOf(0) } // 0 idle, 1 export, 2 import
    var walletPassword by remember { mutableStateOf("") }
    var backupPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var pendingExport by remember { mutableStateOf<String?>(null) }
    var importText by remember { mutableStateOf<String?>(null) }
    var preview by remember {
        mutableStateOf<Pair<com.chameleonsi.wallet.vault.WalletSecrets, String>?>(null)
    }

    fun reset() {
        mode = 0
        walletPassword = ""
        backupPassword = ""
        confirmPassword = ""
        error = null
        pendingExport = null
        importText = null
        preview = null
    }

    val createDocument = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
            "application/json",
        ),
    ) { uri ->
        // fix1224 external-flow grace: returned from SAF.
        val text = pendingExport
        if (uri != null && text != null) {
            val written = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                } ?: throw IllegalStateException("no output stream")
            }.isSuccess
            if (written) {
                onMessage(context.getString(R.string.settings_backup_saved_keep_password))
                reset()
            } else {
                error = context.getString(R.string.settings_backup_write_failed)
            }
        }
        pendingExport = null
    }
    val openDocument = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            importText = runCatching {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    com.chameleonsi.wallet.vault.EncryptedBackup.readCapped(input)
                }
            }.getOrNull()
            if (importText == null) error = context.getString(R.string.settings_backup_read_failed)
        }
    }

    // Wave21: backup-file heading titleMedium.
    Text(stringResource(R.string.settings_encrypted_backup_file), color = MaterialTheme.colorScheme.onSurface, /* Wave25 explicit full ink */ style = MaterialTheme.typography.titleMedium)
    HouseDetailsExpander(testTag = "backup-file-details") {
        Text(
            // Wave14: backup disclosure body strength.
            stringResource(R.string.settings_backup_file_note),
// Wave25: explicit full ink.
            color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.bodyMedium,
        )
    }
    Spacer(Modifier.height(Spacing.sm))
    when (mode) {
        0 -> {
            HouseSecondaryButton(
            label = stringResource(R.string.settings_export_encrypted_backup),
            modifier = Modifier.fillMaxWidth(),
            testTag = "backup-export-start",
            onClick = { mode = 1; error = null },
            )
            Spacer(Modifier.height(Spacing.sm))
            HouseSecondaryButton(
            label = stringResource(R.string.settings_import_encrypted_backup),
            modifier = Modifier.fillMaxWidth(),
            testTag = "backup-import-start",
            onClick = { mode = 2; error = null },
            )
        }
        1 -> {
            error?.let {Text(
     it,
     // Wave25: bare error bodyMedium.
     style = MaterialTheme.typography.bodyMedium,
     color = MaterialTheme.colorScheme.error,
 ) }
            HouseField(
                value = walletPassword, onValueChange = { walletPassword = it },
                label = stringResource(R.string.settings_wallet_password),
                visualTransformation = PasswordVisualTransformation(), passwordField = true,
                modifier = Modifier.fillMaxWidth().testTag("backup-export-wallet-password"),
            )
            HouseField(
                value = backupPassword, onValueChange = { backupPassword = it },
                label = stringResource(R.string.settings_backup_password_8_plus),
                visualTransformation = PasswordVisualTransformation(), passwordField = true,
                modifier = Modifier.fillMaxWidth().testTag("backup-export-password"),
            )
            HouseField(
                value = confirmPassword, onValueChange = { confirmPassword = it },
                label = stringResource(R.string.settings_confirm_backup_password),
                visualTransformation = PasswordVisualTransformation(), passwordField = true,
                modifier = Modifier.fillMaxWidth().testTag("backup-export-confirm"),
            )
            HousePrimaryButton(
            label = stringResource(R.string.settings_choose_where_to_save),
            testTag = "backup-export-run",
            onClick = {
                    val walletPw = walletPassword
                    val backupPw = backupPassword
                    val confirm = confirmPassword
                    walletPassword = ""; backupPassword = ""; confirmPassword = ""
                    when {
                        backupPw.length <
                            com.chameleonsi.wallet.vault.EncryptedBackup.MIN_PASSWORD_CHARS ->
                            error = context.getString(R.string.settings_backup_password_too_short)
                        backupPw != confirm ->
                            error = context.getString(R.string.settings_backup_passwords_dont_match)
                        !vm.verifyPassword(walletPw.toCharArray()) ->
                            error = context.getString(R.string.settings_wrong_wallet_password_not_exported)
                        else -> {
                            error = null
                            scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                                val text = runCatching {
                                    vm.exportEncryptedBackup(backupPw.toCharArray())
                                }.getOrNull()
                                kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.Main,
                                ) {
                                    if (text == null) {
                                        error = context.getString(R.string.settings_export_failed)
                                    } else {
                                        pendingExport = text
                                        // fix1224: note at the launch
                                        // call, not the definition.
                                        createDocument.launch(
                                            com.chameleonsi.wallet.vault.EncryptedBackup.FILE_NAME,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
            )
            HouseTextButton(
            label = stringResource(R.string.common_cancel),
            onClick = { reset() },
            )
        }
        else -> {
            error?.let {Text(
     it,
     // Wave25: bare error bodyMedium.
     style = MaterialTheme.typography.bodyMedium,
     color = MaterialTheme.colorScheme.error,
 ) }
            // SA-06: snapshot the delegated preview so the
            // branch below smart-casts instead of unwrapping.
            val currentPreview = preview
            if (currentPreview == null) {
                HouseSecondaryButton(
                label = if (importText == null) {
                    stringResource(R.string.settings_choose_backup_file)
                } else {
                    stringResource(R.string.settings_backup_file_chosen)
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "backup-import-pick",
                onClick = { openDocument.launch(arrayOf("*/*")) },
                )
                HouseField(
                    value = backupPassword, onValueChange = { backupPassword = it },
                    label = stringResource(R.string.settings_backup_password),
                    visualTransformation = PasswordVisualTransformation(), passwordField = true,
                    modifier = Modifier.fillMaxWidth().testTag("backup-import-password"),
                )
                HousePrimaryButton(
                label = stringResource(R.string.settings_decrypt_and_preview),
                testTag = "backup-import-preview",
                onClick = {
                        val text = importText
                        val backupPw = backupPassword
                        backupPassword = ""
                        if (text == null) {
                            error = context.getString(R.string.settings_choose_backup_file_first)
                        } else {
                            scope.launch(kotlinx.coroutines.Dispatchers.Default) {
                                val result = vm.previewEncryptedBackup(
                                    text, backupPw.toCharArray(),
                                )
                                kotlinx.coroutines.withContext(
                                    kotlinx.coroutines.Dispatchers.Main,
                                ) {
                                    result.onSuccess {
                                        preview = it
                                        error = null
                                    }.onFailure {
                                        error = com.chameleonsi.wallet.ui.CleanErrors.line(it, com.chameleonsi.wallet.ui.CleanErrors.Context.IMPORT, context.getString(R.string.clean_subject_backup)).resolve(context)
                                    }
                                }
                            }
                        }
                    },
                )
            } else {
                val (secrets, firstAddress) = currentPreview
                Text(
                    // Wave14: restore-target address identity.
                    stringResource(R.string.settings_backup_preview, firstAddress),
// Wave25: explicit full ink.
                    color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.testTag("backup-import-preview-address"),
                )
                HouseField(
                    value = walletPassword, onValueChange = { walletPassword = it },
                    label = stringResource(R.string.settings_wallet_password_to_confirm),
                    visualTransformation = PasswordVisualTransformation(), passwordField = true,
                    modifier = Modifier.fillMaxWidth().testTag("backup-import-wallet-password"),
                )
                HousePrimaryButton(
                label = stringResource(R.string.settings_replace_wallet_with_this_backup),
                testTag = "backup-import-apply",
                onClick = {
                        val walletPw = walletPassword
                        walletPassword = ""
                        if (!vm.verifyPassword(walletPw.toCharArray())) {
                            error = context.getString(R.string.settings_wrong_wallet_password_not_imported)
                        } else {
                            vm.applyImportedBackup(secrets)
                            reset()
                            onMessage(context.getString(R.string.settings_backup_imported_unlock))
                        }
                    },
                )
            }
            HouseTextButton(
            label = stringResource(R.string.common_cancel),
            onClick = { reset() },
            )
        }
    }
}

