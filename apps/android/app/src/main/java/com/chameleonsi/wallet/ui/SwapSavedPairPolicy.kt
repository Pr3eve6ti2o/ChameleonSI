package com.chameleonsi.wallet.ui

/**
 * Fix1224 P3 (row 11): the saved Swap pair lives in prefs
 * and is written ONLY by an explicit pick or flip — never
 * by an auto-default, a preselection visit, or a restore.
 * Restore is verbatim (a saved Abstract pair comes back as
 * Abstract; the venue honesty path states availability);
 * VH-704's usable-chain rule governs only the auto-default
 * when no saved pair exists. Pure so the write/restore
 * decisions are JVM-pinned without composition.
 */
object SwapSavedPairPolicy {
    const val KEY_FROM = "swap_saved_from"
    const val KEY_TO = "swap_saved_to"

    /** "chainId|contract" (contract empty = native). */
    fun encode(chainId: Long, contract: String?): String =
        "$chainId|${contract ?: ""}"

    fun decodeChainId(encoded: String?): Long? =
        encoded?.split("|", limit = 2)?.getOrNull(0)?.toLongOrNull()

    fun decodeContract(encoded: String?): String? =
        encoded?.split("|", limit = 2)?.getOrNull(1)
            ?.takeIf { it.isNotEmpty() }

    enum class Origin { PICK, FLIP, AUTO_DEFAULT, PRESELECTION, RESTORE }

    /** Only a user pick/flip may write the saved pair. */
    fun shouldWrite(origin: Origin): Boolean =
        origin == Origin.PICK || origin == Origin.FLIP

    /**
     * A saved side may be (re)adopted while the user has not
     * picked that side this visit and no token-page
     * preselection owns the visit. This is what lets a
     * late-resolving saved To replace an early auto-default
     * without ever overriding a pick.
     */
    fun mayRestore(userPicked: Boolean, hasPreselection: Boolean): Boolean =
        !userPicked && !hasPreselection
}
