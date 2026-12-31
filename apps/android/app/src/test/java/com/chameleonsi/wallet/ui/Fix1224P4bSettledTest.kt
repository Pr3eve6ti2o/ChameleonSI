package com.chameleonsi.wallet.ui

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/**
 * FIX1224 R8 + R8-Accounts (24 Dec): settled total hold,
 * hero and Accounts combined. The staircase ($0.01 ->
 * $1,908 -> $2,618 plain on cold unlock) must be
 * impossible: incomplete holds the persisted seed or —,
 * recording is a settle edge, and the Accounts combined
 * figure mirrors the rule over account coverage.
 */
class Fix1224P4bSettledTest {

    private class FakePrefs : SharedPreferences {
        val strings = mutableMapOf<String, String>()
        override fun getString(key: String, defValue: String?): String? =
            strings[key] ?: defValue
        override fun edit(): SharedPreferences.Editor = Editor()
        inner class Editor : SharedPreferences.Editor {
            private val puts = mutableMapOf<String, String>()
            private val removes = mutableSetOf<String>()
            override fun putString(
                key: String,
                value: String?,
            ): SharedPreferences.Editor {
                if (value == null) removes += key else puts[key] = value
                return this
            }
            override fun remove(key: String): SharedPreferences.Editor {
                removes += key
                return this
            }
            override fun apply() {
                removes.forEach { strings.remove(it) }
                strings.putAll(puts)
            }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun clear(): SharedPreferences.Editor = this
            override fun putStringSet(
                key: String,
                values: MutableSet<String>?,
            ): SharedPreferences.Editor = this
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = this
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = this
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = this
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = this
        }
        override fun getAll(): MutableMap<String, *> =
            throw UnsupportedOperationException("not used by the store")
        override fun getStringSet(
            key: String,
            defValues: MutableSet<String>?,
        ): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = key in strings
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }

    private fun bd(value: String) = BigDecimal(value)

    // ---- hero +5 ----

    @Test
    fun incompleteWithNoSeedIsNullNeverPartialPlain() {
        assertNull(HomeTotalPolicy.displayTotal(bd("0.01"), true, null))
        assertNull(HomeTotalPolicy.displayTotal(null, true, null))
        // Complete always replaces; combined null holds seed.
        assertEquals(
            bd("2618"),
            HomeTotalPolicy.displayTotal(bd("2618"), false, bd("1908")),
        )
        assertEquals(
            bd("2618"),
            HomeTotalPolicy.displayTotal(null, false, bd("2618")),
        )
    }

    @Test
    fun incompleteHoldsSeedEvenWhenPartialHigher() {
        // The dropped partial-above-held branch recreated
        // the staircase upward; held wins at any relation.
        assertEquals(
            bd("2618"),
            HomeTotalPolicy.displayTotal(bd("2700"), true, bd("2618")),
        )
        assertEquals(
            bd("2618"),
            HomeTotalPolicy.displayTotal(bd("0.01"), true, bd("2618")),
        )
    }

    @Test
    fun settleEdgeRefusalsAndIncompleteSettledRecords() {
        val settled = HomeTotalPolicy.SettleEdge(
            armed = true, jobsDrained = true, ownerCurrent = true,
            refreshFailed = false, evmLanded = true,
            nonEvmLandedOrWatching = true, nonEvmPending = false,
            combined = bd("2618"),
        )
        // Incomplete-but-settled (permanent unpriced, legs
        // landed) records the floor.
        assertEquals(bd("2618"), HomeTotalPolicy.settleRecord(settled))
        // Four refusal legs: initial-false (never armed),
        // mid-refresh (jobs running), failed, leg-pending.
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(armed = false)),
        )
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(jobsDrained = false)),
        )
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(refreshFailed = true)),
        )
        assertNull(
            HomeTotalPolicy.settleRecord(
                settled.copy(
                    nonEvmLandedOrWatching = false, nonEvmPending = true,
                ),
            ),
        )
        // Owner switched mid-refresh / no combined: refuse.
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(ownerCurrent = false)),
        )
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(combined = null)),
        )
        assertNull(
            HomeTotalPolicy.settleRecord(settled.copy(evmLanded = false)),
        )
    }

    @Test
    fun persistenceRoundTripSwitchIsolationAndCorruptIsNull() {
        val prefs = FakePrefs()
        val store = SettledTotalStore(prefs)
        val now = System.currentTimeMillis()
        val addrA = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"
        val addrB = "0x8Ba1f109551bD432803012645Ac136ddd64DBA72"
        store.record(0, addrA, SettledTotal(bd("2618.00"), now - 60_000))
        assertEquals(bd("2618.00"), store.load(0, addrA)?.usd)
        // Switch isolation: other index/address has no seed,
        // and no raw address sits in any key name.
        assertNull(store.load(1, addrB))
        assertNull(store.load(1, addrA))
        assertTrue(prefs.strings.keys.none { it.contains("F278", true) })
        // Watch species (O13 sentinel -1): two watch
        // accounts isolated; clearing one (removal) leaves
        // the other; watch never cross-seeds derived.
        val watch = SettledTotalStore.WATCH_ACCOUNT_INDEX
        assertEquals(-1, watch)
        store.record(watch, addrA, SettledTotal(bd("10"), now - 60_000))
        store.record(watch, addrB, SettledTotal(bd("20"), now - 60_000))
        store.clear(watch, addrB)
        assertEquals(bd("10"), store.load(watch, addrA)?.usd)
        assertNull(store.load(watch, addrB))
        assertEquals(bd("2618.00"), store.load(0, addrA)?.usd)
        // Corrupt / negative / future = null + key deleted.
        val key = SettledTotalStore.accountKey(0, addrA)
        prefs.strings[key] = "not-a-figure|soon"
        assertNull(store.load(0, addrA))
        assertFalse(key in prefs.strings)
        prefs.strings[key] = "-5|$now"
        assertNull(store.load(0, addrA))
        prefs.strings[key] = "2618|${now + 60 * 60_000}"
        assertNull(store.load(0, addrA))
    }

    @Test
    fun firstUnlockSimulationAndMaskedLeaksNothing() {
        val seed = bd("2618")
        // Partial publishes staircase; displayed is the
        // seed throughout, then settled once.
        for (partial in listOf("0.01", "1908")) {
            assertEquals(
                seed,
                HomeTotalPolicy.displayTotal(bd(partial), true, seed),
            )
            // No seed: — throughout, never the partial.
            assertNull(HomeTotalPolicy.displayTotal(bd(partial), true, null))
        }
        assertEquals(
            seed, HomeTotalPolicy.displayTotal(seed, false, seed),
        )
        // Held caption: count + as-of both present.
        val at = System.currentTimeMillis() - 60_000
        val caption = HomeTotalPolicy.heldCaption(
            "Total · 2 unpriced", at, hideBalances = false,
        )
        assertTrue(caption.contains("2 unpriced"))
        assertTrue(caption.contains("as of "))
        // Masked: no as-of, and the Accounts figure is MASK
        // even with a held seed behind it.
        assertEquals(
            "Total",
            HomeTotalPolicy.heldCaption(
                "Total", at, hideBalances = true,
            ),
        )
        val heldState = ManageWalletPolicy.totalState(
            combined(included = 1, total = 2, covered = 1),
            accountCount = 2,
            settled = SettledTotal(seed, at),
        )
        assertEquals(
            BalancePrivacy.MASK,
            ManageWalletPolicy.formatTotal(
                heldState, FiatDisplay.USD_ONLY, hideBalances = true,
            ),
        )
        assertNull(ManageWalletPolicy.heldAsOfLine(heldState, true))
    }

    // ---- R8-Accounts +3 ----

    private fun combined(
        included: Int,
        total: Int,
        covered: Int,
        combinedUsd: String = "1.11",
        unpriced: Int = 0,
    ) = NetWorthPolicy.Combined(
        rows = emptyList(),
        combinedUsd = bd(combinedUsd),
        includedAccounts = included,
        totalAccounts = total,
        unpricedHoldings = unpriced,
        includesCurrentNonEvm = covered > 0,
        nonEvmAccountsCovered = covered,
    )

    @Test
    fun accountsLegPendingHoldsOrDashInclSingleAccount() {
        val at = System.currentTimeMillis() - 60_000
        val seed = SettledTotal(bd("2618"), at)
        // Single-account blind spot: EVM landed, non-EVM
        // leg not covered — leg-pending, held not plain,
        // even though the partial is above the seed.
        val single = combined(1, 1, covered = 0, combinedUsd = "2700")
        assertTrue(single.legPending)
        val held = ManageWalletPolicy.totalState(single, 1, seed)
        assertEquals(bd("2618"), held.figureUsd)
        assertTrue(held.held)
        assertTrue(
            ManageWalletPolicy.heldAsOfLine(held, false)
                ?.startsWith("As of ") == true,
        )
        assertTrue(
            ManageWalletPolicy.singleAccountLegLine(held) != null,
        )
        // No seed: —, never the partial plain.
        val dash = ManageWalletPolicy.totalState(single, 1, null)
        assertNull(dash.figureUsd)
        assertEquals(
            "—",
            ManageWalletPolicy.formatTotal(
                dash, FiatDisplay.USD_ONLY, hideBalances = false,
            ),
        )
        // Unpriced alone is not leg-pending: live floor
        // figure shows, honesty carries the exclusion.
        val floor = combined(2, 2, covered = 2, unpriced = 1)
        assertFalse(floor.legPending)
        val floorState = ManageWalletPolicy.totalState(floor, 2, seed)
        assertEquals(bd("1.11"), floorState.figureUsd)
        assertFalse(floorState.held)
        assertTrue(floorState.partial)
        // Details = same displayed figure's explanation:
        // held as-of line present, masked suppresses it.
        assertTrue(
            ManageWalletPolicy.totalExplanation(held, 0)
                .any { it.startsWith("As of ") },
        )
        assertFalse(
            ManageWalletPolicy.totalExplanation(held, 0, hideBalances = true)
                .any { it.startsWith("As of ") },
        )
    }

    @Test
    fun combinedKeyIsolationSwitchRenameWatchVsSetChange() {
        val prefs = FakePrefs()
        val store = SettledTotalStore(prefs)
        val now = System.currentTimeMillis()
        val a = "0xAAA0000000000000000000000000000000000001"
        val b = "0xBBB0000000000000000000000000000000000002"
        val c = "0xCCC0000000000000000000000000000000000003"
        store.recordCombined(listOf(a, b), SettledTotal(bd("2618"), now))
        // Switch / rename / watch-select: same visible set
        // (any order/case) keeps the seed.
        assertEquals(bd("2618"), store.loadCombined(listOf(b, a))?.usd)
        assertEquals(
            bd("2618"),
            store.loadCombined(listOf(a.lowercase(), b.lowercase()))?.usd,
        )
        // Add / remove(hide) / restore: new set, no seed
        // until that set settles — never the old figure.
        assertNull(store.loadCombined(listOf(a, b, c)))
        assertNull(store.loadCombined(listOf(a)))
        // Three species never cross-seed.
        assertNull(store.load(0, a))
        assertNull(store.load(SettledTotalStore.WATCH_ACCOUNT_INDEX, a))
        // Corrupt combined entry = null.
        val key = SettledTotalStore.combinedKey(listOf(a, b))
        assertTrue(key.startsWith("settled_total_v1_combined_"))
        prefs.strings[key] = "garbage"
        assertNull(store.loadCombined(listOf(a, b)))
    }

    @Test
    fun combinedRecordRefusalsAndFloorRecords() {
        // Leg-pending refuses (incl. single-account).
        assertFalse(
            ManageWalletPolicy.combinedRecordable(
                combined(1, 2, covered = 1),
            ),
        )
        assertFalse(
            ManageWalletPolicy.combinedRecordable(
                combined(1, 1, covered = 0),
            ),
        )
        // Zero with unpriced refuses: a $0 seed would hold
        // $0 over real money.
        assertFalse(
            ManageWalletPolicy.combinedRecordable(
                combined(2, 2, covered = 2, combinedUsd = "0", unpriced = 1),
            ),
        )
        // Floor with unpriced, every leg landed: records.
        assertTrue(
            ManageWalletPolicy.combinedRecordable(
                combined(2, 2, covered = 2, combinedUsd = "1.11", unpriced = 1),
            ),
        )
        // Genuine zero, nothing unpriced: records.
        assertTrue(
            ManageWalletPolicy.combinedRecordable(
                combined(1, 1, covered = 1, combinedUsd = "0"),
            ),
        )
    }
}
