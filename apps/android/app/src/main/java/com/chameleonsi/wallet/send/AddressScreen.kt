package com.chameleonsi.wallet.send

import com.chameleonsi.wallet.qr.AddressValidation
import kotlinx.serialization.json.jsonPrimitive

/**
 * Recipient address screen via the GoPlus address_security API
 * (keyless tier) — the native-send counterpart of [TokenScreen]
 * (G5 addendum, 3 Dec 2026). A native send has no token contract
 * to screen, so the Defense System's screening check screens the
 * *recipient* instead; the result feeds the same review slot
 * family and the same Defense last-screen recording, with
 * identical semantics (a screen runs → its result is recorded;
 * a failed screen records its failure, never a pass).
 *
 * Any network, envelope or parse failure degrades to
 * UNAVAILABLE — the UI shows "not screened", never a false SAFE.
 *
 * X-1: the endpoint is
 * `/address_security/{address}?chain_id=` and its result
 * is FLAT (the fields sit directly under `result`, not
 * keyed by address). The old shape — chain id in the
 * path, addresses as a query, result keyed by address —
 * could never return a verdict, so screening always
 * degraded to UNAVAILABLE. A usable envelope must carry
 * code 1 and the sanctioned + stealing_attack fields;
 * anything else is unusable, never a false SAFE.
 */
object AddressScreen {
    suspend fun screen(chainId: Long, address: String): ScreenResult {
        // DEEP-FIX (DL-180): the address goes into the request
        // URL — validate it locally first instead of
        // interpolating whatever arrived.
        if (!AddressValidation.isValidEvmAddress(address)) {
            return ScreenResult(
                ScreenLevel.UNAVAILABLE, listOf("invalid address"),
                FailureTaxonomy.classifyUnusableResult(),
            )
        }
        val url = "https://api.gopluslabs.io/api/v1/address_security/" +
            "${address.lowercase()}?chain_id=$chainId"
        return when (
            val fetch = GoPlusScreen.fetchFlatEntry(
                url, "address not indexed by screen",
            ) { root -> parseEnvelope(root) }
        ) {
            is GoPlusScreen.Fetch.Entry -> evaluate(fetch.entry)
            is GoPlusScreen.Fetch.Unavailable -> fetch.result
        }
    }

    /**
     * Pure verdict mapping over GoPlus's published
     * address-security fields ("1" = flagged). DANGER is the
     * unambiguous crime/sanction set; CAUTION is the
     * association/risk set. Absent fields are unflagged — the
     * API omits nothing it knows, and a field we don't
     * recognise never invents a verdict either way.
     */
    /**
     * X-1: the flat entry from a usable envelope — code 1
     * (number or string) and a result object carrying the
     * sanctioned and stealing_attack fields. Null for
     * anything else.
     */
    internal fun parseEnvelope(
        root: kotlinx.serialization.json.JsonObject,
    ): kotlinx.serialization.json.JsonObject? {
        val code = root["code"]?.jsonPrimitive?.content
        if (code != "1") return null
        val result = root["result"] as? kotlinx.serialization.json.JsonObject
            ?: return null
        if (result["sanctioned"] == null ||
            result["stealing_attack"] == null
        ) {
            return null
        }
        return result
    }

    internal fun evaluate(entry: kotlinx.serialization.json.JsonObject): ScreenResult {
        fun flag(name: String): String? = entry[name]?.jsonPrimitive?.content
        fun on(name: String) = flag(name) == "1"
        val flags = mutableListOf<String>()
        var level = ScreenLevel.SAFE
        fun danger(name: String, label: String) {
            if (on(name)) {
                flags.add(label)
                level = ScreenLevel.DANGER
            }
        }
        fun caution(name: String, label: String) {
            if (on(name)) {
                flags.add(label)
                level = maxScreenLevel(level, ScreenLevel.CAUTION)
            }
        }
        danger("sanctioned", "sanctioned address")
        danger("phishing_activities", "phishing activity")
        danger("stealing_attack", "stealing attack")
        danger("blackmail_activities", "blackmail activity")
        danger("cybercrime", "cybercrime")
        danger("financial_crime", "financial crime")
        danger("honeypot_related_address", "honeypot-related address")
        caution("money_laundering", "money laundering")
        caution("darkweb_transactions", "dark-web transactions")
        caution("mixer", "mixer user")
        caution("fake_kyc", "fake KYC")
        caution("blacklist_doubt", "blacklist doubt")
        caution("gas_abuse", "gas abuse")
        caution("malicious_mining_activities", "malicious mining")
        caution("reinit", "reinit attack")
        caution("fake_standard_interface", "fake standard interface")
        val maliciousContracts = flag("number_of_malicious_contracts_created")?.toIntOrNull() ?: 0
        if (maliciousContracts > 0) {
            flags.add("created malicious contracts")
            level = maxScreenLevel(level, ScreenLevel.CAUTION)
        }
        return ScreenResult(level, flags)
    }

}
