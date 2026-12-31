package com.chameleonsi.wallet.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chameleonsi.wallet.ui.theme.HubTint

/**
 * DU-4 (deep-UI rebuild, spec §5.9): the Settings hub's
 * structure as data — the Astryx Settings pattern (a short
 * hub list → per-section screens) with the groupings the
 * spec names. This file is the pure half: which destinations
 * the hub carries, which of them open a sub-screen (the rest
 * navigate onward to an existing overlay), and where a
 * global-search deep link (G27's SettingsSection keys) lands.
 *
 * The inventory rule the tests pin: the hub carries
 * settings only, each exactly once. Wallet destinations
 * (Accounts, Approvals, Browser, Contacts) live in More
 * only (VA-31) — they are not hub rows and must not creep
 * back into this inventory. Contacts keeps a sub-screen
 * for the global-search deep link alone; it has no hub row.
 */
enum class SettingsSubScreen {
    SECURITY,
    CONTACTS,
    APPEARANCE,
    CURRENCY,
    NETWORKS,
    ADVANCED,
}

object SettingsHubPolicy {

    /**
     * The hub's rows, in render order (Security first,
     * Advanced last). Keys are the rows' stable identities
     * (their testTags are "settings-hub-<key>"). This list
     * is the rendered hub, not the old single scroll's
     * inventory: Accounts/Approvals/Discover/Contacts were
     * removed from the hub when More became their one home,
     * and this policy lagged behind the screen claiming
     * nine rows the hub no longer renders.
     */
    val HUB_KEYS: List<String> = listOf(
        "security",
        "appearance",
        "currency",
        "networks",
        "advanced",
    )

    /**
     * Hub rows that open a sub-screen — every hub row does.
     * Contacts is deliberately absent: its sub-screen is
     * reachable only through the address-book focus key
     * below, so it cannot become a second Contacts home
     * beside More's.
     */
    val SUB_SCREENS: Map<String, SettingsSubScreen> = mapOf(
        "security" to SettingsSubScreen.SECURITY,
        "appearance" to SettingsSubScreen.APPEARANCE,
        "currency" to SettingsSubScreen.CURRENCY,
        "networks" to SettingsSubScreen.NETWORKS,
        "advanced" to SettingsSubScreen.ADVANCED,
    )

    /**
     * The G27 global-search SettingsSection keys — the exact
     * set GlobalSearchPolicy's catalogue names (pinned by
     * GlobalSearchPolicyTest). Every one must land somewhere:
     * a deep link that resolves to no sub-screen would strand
     * the user on the hub, one tap further from the section
     * the search promised than the old scroll-to behaviour.
     */
    val FOCUS_KEYS: Set<String> = setOf(
        "networks",
        "privacy",
        "appearance",
        "change-password",
        "recovery-phrase",
        "address-book",
    )

    /**
     * Where a focus key lands. The old screen scrolled to the
     * section; the hub opens the sub-screen that now holds
     * it — the same destination, reached directly. Sections
     * that share a sub-screen (privacy, password
     * and recovery all live in Security & privacy) share its
     * landing. An unknown key resolves to null: the hub,
     * never a guess.
     */
    // DEEP-FIX (DL-234): production now consults FOCUS_KEYS
    // — a key outside the catalogue resolves to null — and
    // the dead "defense" branch is gone (Defense is a direct
    // global-search ActionRoute, not a SettingsSection focus
    // key; it appears in neither FOCUS_KEYS nor
    // GlobalSearchPolicy.ACTIONS).
    fun routeForFocus(key: String?): SettingsSubScreen? {
        if (key == null || key !in FOCUS_KEYS) return null
        return when (key) {
            "networks" -> SettingsSubScreen.NETWORKS
            "privacy", "change-password", "recovery-phrase" ->
                SettingsSubScreen.SECURITY
            "appearance" -> SettingsSubScreen.APPEARANCE
            "address-book" -> SettingsSubScreen.CONTACTS
            else -> null
        }
    }

    /**
     * UI2-11 (DEEP-UI #4 / Phase-5 F2): the hub's height
     * budget. At the shipped row density the hub rows +
     * header + Lock measure ≈850 dp tall (UI-PASS-PLAN §3),
     * so on a short viewport — a small phone, split-screen —
     * Advanced and Lock sat below the fold, behind a scroll
     * the user has no reason to expect on a settings index:
     * the destinations wanted most when something is wrong
     * were the ones that could hide. Below this threshold
     * the hub composes at the compact density (HubRow's
     * compact padding, the hub's own spacers tightened) and
     * the whole index fits with no scroll; at or above it,
     * the shipped density renders exactly as before. The
     * threshold sits below the measured need and above the
     * plan's 640 dp acceptance point, and it keeps
     * mainstream tall viewports — the tour fixture
     * included — on the shipped density.
     */
    val COMPACT_BELOW_HEIGHT: Dp = 800.dp

    /** True when a hub viewport of [availableHeight] must
     *  use the compact density for the whole index — all
     *  ten rows and Lock — to fit without scrolling. */
    fun usesCompactDensity(availableHeight: Dp): Boolean =
        availableHeight < COMPACT_BELOW_HEIGHT

    /**
     * CORE-389: the fit depends on how many rows are
     * actually visible, so density is chosen against the
     * visible row count: compact whenever the shipped
     * density cannot fit whole. The count is capped at
     * HUB_KEYS.size — a caller still passing the old
     * nine-row inventory cannot demand compact density
     * for rows the hub no longer renders. Rows stay on
     * the 48 dp floor; title-only is untouched.
     */
    fun shippedDensityNeed(visibleRows: Int): Dp =
        (116 + 72 * visibleRows.coerceIn(0, HUB_KEYS.size)).dp

    fun usesCompactDensity(availableHeight: Dp, visibleRows: Int): Boolean =
        availableHeight < shippedDensityNeed(visibleRows)

    /**
     * UI2-11 fix round: the compact constants, as data.
     * The first build under-measured its own compact hub:
     * the VM probe at verification (a true 640 dp hub
     * column, ScrollAxisRange read directly) measured the
     * compact content at 686 dp — rows 11 × 49.5 = 544.5,
     * the header block (Back 40 + title 37 + its spacer 8)
     * 85, Lock 40, the remaining spacers and column
     * padding ~16.5 — an overflow of ~46 dp, not the fit
     * the branch arithmetic promised (≈634). The missing
     * dp come out of the compact mode only, from these
     * constants: rows stand on the 48 dp touch-target
     * floor (COMPACT_ROW_MIN_HEIGHT, with the vertical
     * padding inside it) for −13 across the eleven, the
     * header folds Back and the title onto one line and
     * its spacer drops to COMPACT_HEADER_SPACER for −39
     * (the 85 block → ~46), and the pre-Lock spacer and
     * the column padding halve for −12. Total saving
     * ≈ 64: expected compact total ≈ 622 dp, inside the
     * 640 dp acceptance point with margin; a pessimistic
     * reading of the same components (divider at a full
     * dp, title at the top of its range) saves ≈ 52 and
     * lands ≈ 634, still inside. The default density
     * reads none of these values and renders exactly as
     * shipped.
     *
     * TITLE-ONLY verification (8 Dec 2026, the build machine
     * probe, UI2 calibration — the smallest viewport at
     * which every row and Lock display with no scroll):
     * the title-only hub measures 547 dp with the Widget
     * features off (ten rows) and 650 dp with Price
     * alerts and Gas tracker on (twelve rows). The 622
     * estimate above predates the summary removals; the
     * measured totals supersede it. Runs and method are
     * recorded in branches/TITLEONLY-title-only.md.
     *
     * QA2FIX verification (8 Dec 2026, the build machine probe,
     * same UI2 calibration, recorded verification edit):
     * QA2-007 removed the hub back row at the tab root,
     * and the hub now measures 526 dp with the Widget
     * features off (ten rows) and 630 dp with Price
     * alerts and Gas tracker on (twelve rows); both
     * thresholds were verified failing 2 dp lower. The
     * 526 and 630 totals supersede the 547 and 650
     * above. Recorded in branches/QA2FIX-fixes.md.
     */
    val COMPACT_ROW_MIN_HEIGHT: Dp = 48.dp
    val COMPACT_ROW_VERTICAL_PADDING: Dp = 2.dp
    val COMPACT_HEADER_SPACER: Dp = 4.dp
    val COMPACT_LOCK_SPACER: Dp = 4.dp
    val COMPACT_COLUMN_VERTICAL_PADDING: Dp = 4.dp

    /**
     * VR-5 (visual redesign spec section 3.6): the hub
     * rows' icon-disc tints. The rows stopped
     * reading as ten identical grey discs: each row's
     * disc takes a neutral tint from the small fixed
     * HubTint set, assigned by hub order as a strict cycle
     * (indigo, violet, slate, teal, repeating), so adjacent
     * rows never share a tint and the assignment is a
     * system, not ten ad-hoc choices. The tints are
     * decoration only — they carry no state and no meaning
     * a word does not already carry; copy, order, structure
     * and both density modes are untouched. An unknown key
     * resolves to the brand slot, never a guess at a
     * neighbour's tint.
     */
    private val TINT_CYCLE: List<HubTint> = listOf(
        HubTint.INDIGO,
        HubTint.VIOLET,
        HubTint.SLATE,
        HubTint.TEAL,
    )

    /** The tint slot for one hub row, by its HUB_KEYS key. */
    fun tintFor(key: String): HubTint {
        val index = HUB_KEYS.indexOf(key)
        return if (index < 0) HubTint.INDIGO else TINT_CYCLE[index % TINT_CYCLE.size]
    }
}


/**
 * C3 item 8: the Networks list's pure decisions — search
 * matching (name / symbol / chain id) and the recent list
 * (display only; a multichain wallet has no active chain
 * to switch, so "switching" is finding + opening fast).
 */
object NetworkListPolicy {
    fun matches(query: String, name: String, symbol: String, chainId: Long): Boolean {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        return name.lowercase().contains(q) ||
            symbol.lowercase().contains(q) ||
            chainId.toString() == q
    }

    /** Most-recent first, de-duplicated, capped at 3. */
    fun recentAfter(current: List<Long>, chainId: Long): List<Long> =
        (listOf(chainId) + current.filter { it != chainId }).take(3)

    fun parseRecent(stored: String?): List<Long> =
        stored?.split(",")?.mapNotNull { it.trim().toLongOrNull() }
            ?.distinct()?.take(3) ?: emptyList()
}

/**
 * Fingerprint unlock's state, as data. The Security
 * section used to collapse this to one boolean
 * (`hasDeviceUnlock`), which conflated three different
 * situations: enrolled and usable, enrolled but the
 * device can no longer authenticate (fingerprint removed
 * or hardware unavailable — the status line still claimed
 * "you can unlock with your fingerprint"), and never
 * enrolled. It also had no way to say that password
 * unlock being off (More) makes fingerprint unlock
 * currently moot: the app opens without asking either.
 *
 * Turn-off (integration remains): Vault.clearDeviceWrap
 * removes the device wrap (password-verified in Settings,
 * unlocked-only in the vault) and hasDeviceUnlock reads
 * the live record, so OFF lands immediately, no restart.
 */
enum class FingerprintUnlockState {
    /** Enrolled and the device can authenticate now. */
    ON,

    /** Enrolled, but the device cannot authenticate now. */
    ON_UNAVAILABLE,

    /** Not enrolled; the device can authenticate. */
    OFF,

    /** Not enrolled and the device cannot authenticate. */
    UNAVAILABLE,
}

object FingerprintUnlockPolicy {

    fun state(
        enrolled: Boolean,
        biometricAvailable: Boolean,
    ): FingerprintUnlockState = when {
        enrolled && biometricAvailable -> FingerprintUnlockState.ON
        enrolled -> FingerprintUnlockState.ON_UNAVAILABLE
        biometricAvailable -> FingerprintUnlockState.OFF
        else -> FingerprintUnlockState.UNAVAILABLE
    }

    /** The turn-on form shows only where turning on can
     *  actually finish: not enrolled, and a fingerprint
     *  prompt can run. An enrolled-but-unavailable wrap
     *  gets no form — re-sealing needs a prompt the device
     *  just said it cannot run. */
    fun canTurnOn(state: FingerprintUnlockState): Boolean =
        state == FingerprintUnlockState.OFF

    /** The turn-off form shows wherever a wrap is enrolled
     *  — including ON_UNAVAILABLE, where clearing the wrap
     *  is exactly the cleanup the user needs. It needs no
     *  fingerprint prompt (password verification instead),
     *  so device unavailability never blocks it. */
    fun canTurnOff(state: FingerprintUnlockState): Boolean =
        state == FingerprintUnlockState.ON ||
            state == FingerprintUnlockState.ON_UNAVAILABLE

    /** True when the status line may claim fingerprint
     *  unlock works. ON_UNAVAILABLE must not: the wrap
     *  exists, but no prompt can open it today. */
    fun claimsUsable(state: FingerprintUnlockState): Boolean =
        state == FingerprintUnlockState.ON

    /** Password unlock off (More) opens the app without
     *  asking for password or fingerprint, so the section
     *  must say so beside the fingerprint state instead of
     *  implying the fingerprint is guarding the open. The
     *  turn-on form stays available: enrolling now arms
     *  fingerprint for when password unlock returns. */
    fun passwordOffNoteNeeded(passwordUnlockRequired: Boolean): Boolean =
        !passwordUnlockRequired
}
