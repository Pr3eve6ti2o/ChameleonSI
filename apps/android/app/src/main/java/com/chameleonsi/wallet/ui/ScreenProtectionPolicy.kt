package com.chameleonsi.wallet.ui

/**
 * S6-1 (programme step 6, reference backlog R11): screenshot and
 * screen-recording blocking — the single policy point that
 * decides which surfaces carry FLAG_SECURE.
 *
 * Evidence for the decision (research-scallop/SCALLOP-DEEP-
 * TEARDOWN.md §plugins): reference ships the `no_screenshot`
 * plugin — the FLAG_SECURE equivalent, deliberately chosen —
 * as an app-wide posture, not a per-screen garnish. Our own
 * history agrees: B12 set FLAG_SECURE on the single window in
 * MainActivity and it has been app-wide ever since; B17 added
 * the educational screenshot-attempt warning on top (see
 * ScreenshotDetection.kt). This policy formalises that shipped
 * behaviour into one tested decision point instead of a lone
 * setFlags call — the flag is NOT newly introduced here, and
 * no surface loses it.
 *
 * Why app-wide and not sensitive-only: the app is a single
 * activity with one window; a per-destination flag would have
 * to toggle as navigation changes, and every toggle gap is a
 * frame where a phrase, a review or a balance can be captured
 * (including by the recents thumbnail and by other apps'
 * screen recording). The closed surface set below is total —
 * a future surface is secure by construction, not by someone
 * remembering to flag it.
 *
 * The honest user consequence, stated in Security settings
 * (SETTINGS_LINE): the user cannot screenshot or record ANY
 * screen of this wallet, including the Receive QR. That is
 * the reference posture too. The mitigations that already ship:
 * Receive offers the address as copyable/shareable text, and
 * instrumented tests capture via captureToImage(), which
 * renders the composition directly and is unaffected by
 * FLAG_SECURE.
 */
enum class AppSurface {
    /** Create / import / recovery-phrase backup and reveal. */
    ONBOARDING,

    /** The unlock gate (password / biometric). */
    UNLOCK,

    /** Every signed-in wallet screen. */
    WALLET,

    /** Sheets, dialogs and takeovers over any of the above. */
    OVERLAY,
}

object ScreenProtectionPolicy {

    /**
     * ChameleonSI, 25 Dec 2026: "Allow screenshots" in Mini
     * features, OFF by default. ON clears FLAG_SECURE on the
     * ordinary wallet surfaces only. Onboarding (phrase
     * create/import/backup) and the unlock gate are secure
     * regardless of the toggle, and a revealed recovery
     * phrase inside Settings forces the flag back on while
     * visible (see [windowFlagSecure] sensitiveVisible).
     */
    fun flagSecure(surface: AppSurface, allowScreenshots: Boolean = false): Boolean =
        when (surface) {
            AppSurface.ONBOARDING,
            AppSurface.UNLOCK -> true
            AppSurface.WALLET,
            AppSurface.OVERLAY -> !allowScreenshots
        }

    /** The whole-window decision MainActivity applies live:
     *  secure unless screenshots are allowed AND no sensitive
     *  surface (onboarding/unlock gate, revealed phrase) is
     *  currently visible. Default (toggle off) is secure. */
    fun windowFlagSecure(
        allowScreenshots: Boolean = false,
        sensitiveVisible: Boolean = false,
    ): Boolean = sensitiveVisible || !allowScreenshots

    /** The statement Security settings shows for this control. */
    const val SETTINGS_LINE: String =
        "Screenshots and screen recording are blocked by default. " +
            "Allow screenshots in Additional features > Privacy to turn that off for ordinary screens. " +
            "The recovery phrase and unlock screens stay blocked either way."
}
