package com.chameleonsi.wallet.ui

import android.content.SharedPreferences
import com.chameleonsi.wallet.safeGetString
import java.math.BigDecimal
import java.security.MessageDigest

/** One persisted settled figure and when it settled. */
data class SettledTotal(val usd: BigDecimal, val atMillis: Long)

/** A settled figure plus the owner key it belongs to, so a
 *  surface can refuse another account's seed on read. */
data class OwnedSettledTotal(val ownerKey: String, val total: SettledTotal)

/**
 * FIX1224 R8 (24 Dec): the persisted settled-total hold —
 * hero and Accounts combined. The old hold was composition
 * memory only (null every process), so cold unlock showed
 * the $0.01 -> $2,618 staircase plain. This store seeds
 * the hold synchronously before the first combined
 * publish; the figure then changes settled -> settled.
 *
 * Three key species, never cross-seeded:
 * - derived per-account:
 *   `settled_total_v1_<accountIndex>_<sha256(address
 *   .lowercase()).take(16)>`
 * - watch (O13 decided): sentinel index
 *   [WATCH_ACCOUNT_INDEX] (-1) with the watch address hash
 *   — never the current derived index, never list
 *   position. Removing a watch account clears its entry,
 *   so re-adding the address cannot resurrect a stale
 *   figure.
 * - Accounts combined:
 *   `settled_total_v1_combined_<sha256(sorted visible
 *   derived addresses lowercase, joined).take(16)>` —
 *   switch/rename/watch-select keep the seed;
 *   add/remove(hide)/restore re-keys to — until that set
 *   settles.
 *
 * No raw address in any key name. Value is
 * `"<usdPlain>|<atMillis>"`. Load rejects negative /
 * absurd-magnitude / future (> now + 5min clock skew)
 * values and deletes the key: corrupt = —, never crash,
 * never partial. Record uses apply() (settle is not a
 * safety write; process death before flush loses one
 * hold update, the previous settled still seeds) and is
 * called only from a settle edge — never from the P&L
 * snapshot table, which snapshots when either leg lands.
 * The value never leaves the device and is never logged.
 */
class SettledTotalStore(private val prefs: SharedPreferences) {

    fun load(accountIndex: Int, address: String): SettledTotal? =
        loadKey(accountKey(accountIndex, address))

    fun record(accountIndex: Int, address: String, total: SettledTotal) {
        recordKey(accountKey(accountIndex, address), total)
    }

    fun clear(accountIndex: Int, address: String) {
        prefs.edit().remove(accountKey(accountIndex, address)).apply()
    }

    fun loadCombined(addresses: List<String>): SettledTotal? =
        loadKey(combinedKey(addresses))

    fun recordCombined(addresses: List<String>, total: SettledTotal) {
        recordKey(combinedKey(addresses), total)
    }

    private fun loadKey(key: String): SettledTotal? {
        val raw = prefs.safeGetString(key, null) ?: return null
        val parsed = parse(raw, System.currentTimeMillis())
        if (parsed == null) {
            // Corrupt/absurd/future: delete so the bad value
            // cannot seed again; the surface shows —.
            prefs.edit().remove(key).apply()
        }
        return parsed
    }

    private fun recordKey(key: String, total: SettledTotal) {
        if (total.usd.signum() < 0) return
        prefs.edit()
            .putString(key, "${total.usd.toPlainString()}|${total.atMillis}")
            .apply()
    }

    companion object {
        /** O13: watch accounts key with this sentinel index. */
        const val WATCH_ACCOUNT_INDEX: Int = -1

        /** Named prefix of the Accounts combined species. */
        const val COMBINED_KEY_PREFIX: String = "settled_total_v1_combined_"

        private const val FUTURE_SKEW_MILLIS: Long = 5L * 60_000L

        /** Absurd-magnitude ceiling: no wallet total is a
         *  trillion dollars; above it the entry is corrupt. */
        private val MAX_PLAUSIBLE_USD: BigDecimal =
            BigDecimal("1000000000000")

        fun accountKey(accountIndex: Int, address: String): String =
            "settled_total_v1_${accountIndex}_" +
                sha256Hex(address.lowercase()).take(16)

        fun combinedKey(addresses: List<String>): String =
            COMBINED_KEY_PREFIX + sha256Hex(
                addresses.map { it.lowercase() }.sorted()
                    .joinToString(","),
            ).take(16)

        /** Pure parse, split out for unit proof. */
        fun parse(raw: String, nowMillis: Long): SettledTotal? {
            val parts = raw.split("|")
            if (parts.size != 2) return null
            val usd = parts[0].toBigDecimalOrNull() ?: return null
            val at = parts[1].toLongOrNull() ?: return null
            if (usd.signum() < 0 || usd > MAX_PLAUSIBLE_USD) return null
            if (at <= 0L || at > nowMillis + FUTURE_SKEW_MILLIS) return null
            return SettledTotal(usd, at)
        }

        private fun sha256Hex(text: String): String =
            MessageDigest.getInstance("SHA-256")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
    }
}
