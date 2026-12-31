package com.chameleonsi.wallet.ui

/**
 * BATCH14 all-phones adaptive layout (17 Dec 2026): the one
 * place the window-size-class breakpoints live, mirroring
 * the Android adaptive guidance (compact <600dp, medium
 * 600–839dp, expanded ≥840dp window width — the WINDOW, not
 * the device, so split-screen and unfolded foldables classify
 * by the space actually given). Layout decisions read this
 * policy instead of re-typing breakpoints per screen.
 *
 * The wallet's adaptive posture: one centred content column
 * capped at [CONTENT_MAX_WIDTH_DP] (the SizeTokens
 * ContentMaxWidth token, same value) on medium/expanded
 * windows, bottom navigation capped to the same column so
 * its five slots never drift a thumb-span apart on a tablet,
 * and system-bar/cutout insets consumed at the root scaffold
 * and the gate (onboarding/unlock) wrapper — content never
 * sits under a notch, punch-hole or the navigation bar in
 * any orientation.
 */
object AdaptiveLayoutPolicy {

    /** Width class of the app window (Material breakpoints). */
    enum class WidthClass { COMPACT, MEDIUM, EXPANDED }

    /** Medium starts here: unfolded foldable / small tablet. */
    const val MEDIUM_MIN_WIDTH_DP = 600

    /** Expanded starts here: tablet landscape / desktop. */
    const val EXPANDED_MIN_WIDTH_DP = 840

    /**
     * The centred column cap on wide windows. Mirrors
     * SizeTokens.ContentMaxWidth (640.dp); a unit test pins
     * the two together so they cannot drift.
     */
    const val CONTENT_MAX_WIDTH_DP = 640

    /** Classify a window width in dp. Negative reads compact. */
    fun widthClass(widthDp: Int): WidthClass = when {
        widthDp >= EXPANDED_MIN_WIDTH_DP -> WidthClass.EXPANDED
        widthDp >= MEDIUM_MIN_WIDTH_DP -> WidthClass.MEDIUM
        else -> WidthClass.COMPACT
    }

    /** True when the window is wider than the content column. */
    fun capsContent(widthDp: Int): Boolean =
        widthDp > CONTENT_MAX_WIDTH_DP

    /** The content column's width for a given window width. */
    fun contentWidthDp(widthDp: Int): Int =
        minOf(widthDp.coerceAtLeast(0), CONTENT_MAX_WIDTH_DP)

    /**
     * Bottom-nav row width: full window on phones, capped to
     * the content column on medium/expanded so the five
     * destinations stay in one thumb span (the bar's ground
     * still spans the window).
     */
    fun navBarWidthDp(widthDp: Int): Int = contentWidthDp(widthDp)

    // ---- ANATOMYFIX Batch C: matrix layouts (W5b/RT2) ----

    /**
     * Short-height windows: landscape phones (~411dp tall)
     * and split-screen. VH-521: landscape Home showed 0
     * full rows because the portrait header stack consumed
     * the height; surfaces read this to compact their
     * header/hero instead of squeezing the list viewport
     * below one row.
     */
    const val SHORT_HEIGHT_MAX_DP = 480

    fun isShortHeight(heightDp: Int): Boolean =
        heightDp in 1..SHORT_HEIGHT_MAX_DP

    /**
     * Identity column floor for token rows. VH-520/703:
     * at 320dp the amount column was reserved first and
     * the NEAR title box collapsed to 1.9dp. Identity is
     * floored; the amount column takes the squeeze and
     * wraps/shrinks first (W7a §3.2: subtitle truncates
     * first, title never).
     */
    const val IDENTITY_MIN_DP = 96

    /** Amount column floor: below this figures wrap. */
    const val AMOUNT_MIN_DP = 72

    data class RowColumns(val identityDp: Int, val amountDp: Int)

    /**
     * Split a token row's text width between identity
     * (title/subtitle) and amount (value/quantity/change).
     * [rowWidthDp] is the full row width; [discDp] and
     * [gapDp] are the leading disc and the gaps around the
     * text columns. The amount column is capped at 45% of
     * the row so a long quantity can never starve identity;
     * identity never drops below [IDENTITY_MIN_DP] while
     * the row can hold disc + gaps + both floors, and the
     * amount column never drops below [AMOUNT_MIN_DP]
     * either — past that the row itself is too narrow and
     * both share what remains proportionally to the floors.
     * Caller wiring (Portfolio AssetRowContent, Batch A):
     * identity Column widthIn(min = identityDp), amount
     * Column widthIn(max = amountDp), title maxLines = 1
     * with ellipsis, subtitle ellipsis before title.
     */
    fun rowColumns(rowWidthDp: Int, discDp: Int, gapDp: Int): RowColumns {
        val textWidth = (rowWidthDp - discDp - gapDp * 2).coerceAtLeast(0)
        if (textWidth < IDENTITY_MIN_DP + AMOUNT_MIN_DP) {
            val identity = textWidth * IDENTITY_MIN_DP /
                (IDENTITY_MIN_DP + AMOUNT_MIN_DP)
            return RowColumns(identity, textWidth - identity)
        }
        val amountCap = (rowWidthDp * 45 / 100).coerceAtLeast(AMOUNT_MIN_DP)
        val amount = minOf(amountCap, textWidth - IDENTITY_MIN_DP)
        return RowColumns(identityDp = textWidth - amount, amountDp = amount)
    }

    // ---- ADAPTIVE 25 Dec: central height/font tiers ----
    //
    // material3-window-size-class is NOT in the app and is
    // deliberately not added for this: it would be a new
    // runtime dependency (lockfile + licence surface) to
    // classify a window the policy already classifies from
    // the measured BoxWithConstraints size, which is also
    // the more honest input — usable height after scaffold
    // insets/nav, not the raw window. Breakpoints mirror
    // Material's height classes (compact <480, medium
    // 480-899, expanded >=900 window dp); the Home tiers
    // below are usable-height tiers, a different axis.

    /** Material height class of the app window. */
    enum class HeightClass { COMPACT, MEDIUM, EXPANDED }

    const val HEIGHT_MEDIUM_MIN_DP = 480
    const val HEIGHT_EXPANDED_MIN_DP = 900

    fun heightClass(heightDp: Int): HeightClass = when {
        heightDp >= HEIGHT_EXPANDED_MIN_DP -> HeightClass.EXPANDED
        heightDp >= HEIGHT_MEDIUM_MIN_DP -> HeightClass.MEDIUM
        else -> HeightClass.COMPACT
    }

    /** Narrow phone width (320dp class): identity floors rule. */
    const val NARROW_MAX_WIDTH_DP = 340

    fun isNarrowWidth(widthDp: Int): Boolean =
        widthDp in 1..NARROW_MAX_WIDTH_DP

    /**
     * Home chrome tier from USABLE height (content height
     * after status/nav/gesture insets, measured by the
     * caller's BoxWithConstraints) and font scale.
     *
     * REGULAR is the proven anatomy (Nord CE3 411x914,
     * usable ~800dp, font 1.0: balance card 112, quick
     * tile 80, full banner) and must not move. COMPACT
     * (usable <=720, or <=820 at font >=1.3 — Nord at
     * font 1.3) compresses card/gaps/banner one step.
     * TIGHT (usable <=580 — 360x640 usable ~532, split
     * screen, landscape) compresses until at least two
     * token rows fit under the chrome even with the
     * backup banner showing (F4, 25 Dec: zero rows).
     * Touch targets never go below 48dp in any tier;
     * compression comes from card height, gaps and the
     * banner's stacked action row, never from targets
     * or from dropping the banner's words/actions.
     */
    enum class HomeTier { REGULAR, COMPACT, TIGHT }

    const val HOME_TIGHT_MAX_USABLE_DP = 580
    const val HOME_COMPACT_MAX_USABLE_DP = 720
    const val HOME_COMPACT_FONT_MAX_USABLE_DP = 820
    const val LARGE_FONT_SCALE = 1.3f

    fun homeTier(usableHeightDp: Int, fontScale: Float): HomeTier {
        val font = if (fontScale.isNaN() || fontScale <= 0f) 1f else fontScale
        return when {
            usableHeightDp <= 0 -> HomeTier.REGULAR
            usableHeightDp <= HOME_TIGHT_MAX_USABLE_DP -> HomeTier.TIGHT
            usableHeightDp <= HOME_COMPACT_MAX_USABLE_DP -> HomeTier.COMPACT
            font >= LARGE_FONT_SCALE &&
                usableHeightDp <= HOME_COMPACT_FONT_MAX_USABLE_DP ->
                HomeTier.COMPACT
            else -> HomeTier.REGULAR
        }
    }

    /**
     * The Home chrome measurements for a tier, in dp.
     * [chromeBudgetDp] is the modelled pinned height above
     * the token list (page padding, account row, card,
     * quick actions, banner slot, tabs) at font 1.0; the
     * unit suite pins TIGHT budget + two row pitches
     * inside a 360x640 usable height.
     */
    data class HomeChrome(
        val balanceCardMinDp: Int,
        val balanceCardVerticalPadDp: Int,
        val quickTileCompact: Boolean,
        val heroGapDp: Int,
        val sectionGapDp: Int,
        val bannerCompact: Boolean,
        val chromeBudgetDp: Int,
    )

    fun homeChrome(tier: HomeTier): HomeChrome = when (tier) {
        // Proven anatomy sizes, except FIX1226-C: the
        // backup banner is the compact one-row form at
        // EVERY tier (was regular-only stacked 122+12,
        // ~35% of a short viewport at large font).
        // pad 4+16, account 48, gap 12, card 112, gap 16,
        // quick 80, gap 12, banner 64+8, gaps 12+12,
        // tabs 48, gap 4 = 448.
        HomeTier.REGULAR -> HomeChrome(
            balanceCardMinDp = 112,
            balanceCardVerticalPadDp = 24,
            quickTileCompact = false,
            heroGapDp = 12,
            sectionGapDp = 12,
            bannerCompact = true,
            chromeBudgetDp = 448,
        )
        // pad 4+12, account 48, gap 8, card 80, gap 8,
        // quick 68, gap 8, banner 80+8, tabs 48,
        // gap 4 = 376.
        HomeTier.COMPACT -> HomeChrome(
            balanceCardMinDp = 80,
            balanceCardVerticalPadDp = 12,
            quickTileCompact = true,
            heroGapDp = 8,
            sectionGapDp = 8,
            bannerCompact = true,
            chromeBudgetDp = 376,
        )
        // pad 4+8, account 48, gap 4, card 56, gap 4,
        // quick 48 (label inside the 48dp pill), gap 4,
        // banner 80+4, tabs 48, gap 4 = 316. 532 usable
        // - 316 = 216 list viewport >= 2 rows (2x69
        // pitch + 16 pad = 154) with headroom for
        // font 1.3 text growth in banner/tabs.
        HomeTier.TIGHT -> HomeChrome(
            balanceCardMinDp = 56,
            balanceCardVerticalPadDp = 8,
            quickTileCompact = true,
            heroGapDp = 4,
            sectionGapDp = 4,
            bannerCompact = true,
            chromeBudgetDp = 316,
        )
    }

    /** Token-row pitch the budget model assumes (69.1 anatomy). */
    const val HOME_ROW_PITCH_DP = 69

    /** Full token rows visible under the chrome, font 1.0 model. */
    fun homeRowsVisible(
        usableHeightDp: Int,
        fontScale: Float,
        bannerShowing: Boolean = true,
    ): Int {
        val tier = homeTier(usableHeightDp, fontScale)
        val chrome = homeChrome(tier)
        // Without the banner the slot (banner + its gap)
        // returns to the list: FIX1226-C compact banner
        // everywhere — 72 regular (64+8), 88 compact/tight
        // (80+8 modelled with font growth headroom).
        val bannerSlot = if (bannerShowing) {
            0
        } else if (tier == HomeTier.REGULAR) {
            72
        } else {
            88
        }
        val viewport = usableHeightDp - chrome.chromeBudgetDp + bannerSlot
        // List content padding sm top+bottom rides inside.
        return ((viewport - 16) / HOME_ROW_PITCH_DP).coerceAtLeast(0)
    }

    /**
     * Tokens/NFTs tabs stack above the tools row only when
     * they genuinely cannot share it. The old gate reserved
     * ThumbRowHeight x2 x fontScale for the tabs (177dp at
     * font 1.3), stacking at 360dp and pushing tabs below
     * the fold on a 640dp height. Two tab labels
     * ("Tokens"/"NFTs", titleMedium) need ~116dp at font
     * 1.0; tools are three 48dp targets + gaps (152dp).
     * Stacking remains for 320dp at large font, where the
     * labels would ellipsise.
     */
    fun homeTabsStacked(contentWidthDp: Int, fontScale: Float): Boolean {
        val font = if (fontScale.isNaN() || fontScale <= 0f) 1f else fontScale
        val tabsDp = 116f * font
        val toolsDp = 152f
        return contentWidthDp < tabsDp + toolsDp + 16f
    }

    // ---- Welcome (0.10.48 cap, policy-owned) ----

    /** Choices block cap: hero always keeps >=38% share. */
    const val WELCOME_CHOICES_MAX_FRACTION = 0.62f

    /** Roomy Welcome: choices need not scroll. */
    const val WELCOME_ROOMY_MIN_HEIGHT_DP = 620

    fun welcomeRoomy(usableHeightDp: Int, hasError: Boolean, fontScale: Float = 1.0f): Boolean =
        usableHeightDp >= WELCOME_ROOMY_MIN_HEIGHT_DP && !hasError && fontScale <= 1.3f

    /**
     * Modelled Welcome geometry: choices height at font
     * 1.0 (~296dp measured) capped at 62% of usable; the
     * hero takes the rest, so Create's top edge sits at
     * (usable - choices) / usable — bottom-anchored at
     * every height, overflow scrolling inside the cap.
     */
    fun welcomeChoicesDp(usableHeightDp: Int, choicesNaturalDp: Int): Int =
        minOf(
            choicesNaturalDp,
            (usableHeightDp * WELCOME_CHOICES_MAX_FRACTION).toInt(),
        ).coerceAtLeast(0)
}
