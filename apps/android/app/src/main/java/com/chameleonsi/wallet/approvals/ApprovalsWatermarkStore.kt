package com.chameleonsi.wallet.approvals

import android.content.SharedPreferences
import com.chameleonsi.wallet.safeGetString
import java.security.MessageDigest

/**
 * remains070: delta watermark record for approvals.
 * One key, one string value — candidates and watermarks
 * can never desync. Owner is hashed in the key (no raw
 * address in prefs key names). Corrupt/absurd records
 * are deleted and treated as cold (full resync).
 */
data class ApprovalsWatermark(
    val approvalWm: Long,
    val forAllWm: Long,
    val fullFromBlock: Long,
    val fullScanAtMs: Long,
    val windowTruncated: Boolean,
    // kind:contract:spender, kind A=Approval F=ForAll
    val candidates: Set<String>,
) {
    fun encode(): String = listOf(
        "v1", approvalWm, forAllWm, fullFromBlock,
        fullScanAtMs, if (windowTruncated) 1 else 0,
        candidates.sorted().joinToString(","),
    ).joinToString("|")

    companion object {
        const val MAX_CANDIDATES = 2_000
        private val ADDRESS = Regex("^0x[0-9a-fA-F]{40}$")

        fun decode(raw: String?): ApprovalsWatermark? {
            val parts = raw?.split("|") ?: return null
            if (parts.size != 7 || parts[0] != "v1") return null
            val approvalWm = parts[1].toLongOrNull() ?: return null
            val forAllWm = parts[2].toLongOrNull() ?: return null
            val fullFrom = parts[3].toLongOrNull() ?: return null
            val fullAt = parts[4].toLongOrNull() ?: return null
            if (approvalWm < 0 || forAllWm < 0 ||
                fullFrom < 0 || fullAt <= 0 ||
                fullFrom > minOf(approvalWm, forAllWm)
            ) {
                return null
            }
            val candidates = if (parts[6].isBlank()) {
                emptySet()
            } else {
                parts[6].split(",").toSet()
            }
            if (candidates.size > MAX_CANDIDATES) return null
            val valid = candidates.all { entry ->
                val seg = entry.split(":")
                seg.size == 3 &&
                    (seg[0] == "A" || seg[0] == "F") &&
                    ADDRESS.matches(seg[1]) &&
                    ADDRESS.matches(seg[2])
            }
            if (!valid) return null
            return ApprovalsWatermark(
                approvalWm, forAllWm, fullFrom, fullAt,
                parts[5] == "1", candidates,
            )
        }

        fun candidateKey(
            forAll: Boolean, contract: String, spender: String,
        ): String =
            "${if (forAll) "F" else "A"}:" +
                "${contract.lowercase()}:${spender.lowercase()}"
    }
}

interface ApprovalsWatermarkStore {
    fun load(chainId: Long, owner: String): ApprovalsWatermark?
    fun save(
        chainId: Long, owner: String,
        record: ApprovalsWatermark,
    )
    fun clear(chainId: Long, owner: String)
}

class PrefsApprovalsWatermarkStore(
    private val prefs: SharedPreferences,
) : ApprovalsWatermarkStore {
    private fun key(chainId: Long, owner: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(owner.lowercase().toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return "approvals_wm_v1_${chainId}_$digest"
    }

    override fun load(
        chainId: Long, owner: String,
    ): ApprovalsWatermark? {
        val raw = prefs.safeGetString(key(chainId, owner), null)
            ?: return null
        val record = ApprovalsWatermark.decode(raw)
        if (record == null) clear(chainId, owner)
        return record
    }

    override fun save(
        chainId: Long, owner: String,
        record: ApprovalsWatermark,
    ) {
        // apply(): process death loses the whole
        // consistent record, never half of it.
        prefs.edit().putString(key(chainId, owner), record.encode())
            .apply()
    }

    override fun clear(chainId: Long, owner: String) {
        prefs.edit().remove(key(chainId, owner)).apply()
    }
}
