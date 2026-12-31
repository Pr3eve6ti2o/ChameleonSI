package com.chameleonsi.wallet

/**
 * MFT-02 (DEEP-LEVEL Job 5, Wave 3B): the validation policy for
 * the `shortcut_target` intent extra.
 *
 * MainActivity is exported, so ANY installed app can launch it
 * with an explicit intent carrying this extra. The extra is
 * therefore untrusted input: only the closed set of targets the
 * app's own static shortcuts (res/xml/shortcuts.xml) can carry
 * is honoured, matched exactly — no trimming, no case folding,
 * no prefix matching. Anything else validates to null, which
 * MainActivity stores as "no shortcut pending": the launch
 * proceeds exactly as a plain launcher launch, with no
 * navigation. Known values pass through unchanged, so every
 * legitimate shortcut behaves identically to before.
 *
 * The set must stay in sync with shortcuts.xml's four extras
 * and with AppRoot's consumption of `pendingShortcut`
 * (send / receive / swap tabs, scan overlay) — AppRoot's `when`
 * has no branch for any other value, and this policy is what
 * guarantees none can arrive.
 *
 * The extra is additionally honoured only on the static
 * shortcuts' own intent action ([SHORTCUT_ACTION], declared
 * in shortcuts.xml): a plain launcher (MAIN) launch — or any
 * other action — carrying the extra is ignored, so the
 * exported activity's ordinary entry points cannot be used
 * to steer post-unlock navigation. Residual, by design:
 * MainActivity must stay exported for the launcher aliases
 * and for the launcher-sent static-shortcut intents (both
 * arrive from another process), so another app can still
 * craft the shortcut action itself; the worst that buys it
 * is opening one of the four fixed screens after the user
 * unlocks — no signing, no data, no other destination.
 * Closing even that needs exported=false with per-alias
 * shortcut targets, which needs on-device launcher proof
 * before it can ship.
 */
object ShortcutTargetPolicy {

    /** The intent action res/xml/shortcuts.xml declares. */
    const val SHORTCUT_ACTION = "com.chameleonsi.wallet.action.SHORTCUT"

    const val SEND = "send"
    const val RECEIVE = "receive"
    const val SWAP = "swap"
    const val SCAN = "scan"

    /** The closed set of honoured targets — exactly the four
     *  values res/xml/shortcuts.xml declares, nothing else. */
    val KNOWN_TARGETS: Set<String> = setOf(SEND, RECEIVE, SWAP, SCAN)

    /**
     * Returns [raw] unchanged when it is a known target, and
     * null otherwise (null, blank, unknown, case/whitespace
     * variants and garbage all validate to null = ignored).
     */
    fun validated(raw: String?): String? = raw?.takeIf { it in KNOWN_TARGETS }

    /**
     * Action-gated form MainActivity uses: [raw] is
     * honoured only when [action] is the static
     * shortcuts' own action; every other launch (MAIN /
     * LAUNCHER included) validates to null.
     */
    fun validated(action: String?, raw: String?): String? =
        if (action == SHORTCUT_ACTION) validated(raw) else null
}
