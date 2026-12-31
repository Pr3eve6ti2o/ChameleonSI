package com.chameleonsi.wallet

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.10.63 trusthome063: one picker row species.
 * Send trailing check + badged icons + balance value column,
 * Home unified plain icon, Swap metadata muted + tag on title
 * row, Search subtitle bodySmall, Receive tag parity.
 * VerifiedTag is canonical-only everywhere.
 */
class TrustHome063Test {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    @Test
    fun sendPickerTrailingCheckBadgedValueVerified() {
        val send = read("ui/screens/Send.kt")
        val list = send.substringAfter("fun SendNonEvmPickerRow")
        assertTrue(list.contains("TokenIconWithBadge("))
        assertTrue(list.contains("value = option.balanceText"))
        assertTrue(list.contains("formatTokenAmount("))
        assertFalse(list.contains("VerifiedTag()"))
        assertFalse(list.contains("VerifiedIdentity"))
        assertTrue(list.contains("trailing = {"))
        assertTrue(list.contains("SendSelectedCheck(entrySelected)"))
        assertTrue(list.contains("SendSelectedCheck(optionSelected)"))
        // Check no longer leads either row species.
        assertFalse(
            list.contains(
                "leading = {\n                    SendSelectedCheck",
            ),
        )
    }

    @Test
    fun homeUnifiedRowPlainIconNoPrimaryBadge() {
        val portfolio = read("ui/screens/Portfolio.kt")
        val unified = portfolio
            .substringAfter("fun UnifiedRowContent")
            .substringBefore("fun UnifiedChartSection")
        assertTrue(unified.contains("iconIdentityForFamily(group.familyId)"))
        assertFalse(unified.contains("TokenIconWithBadge("))
    }

    @Test
    fun swapPickerMetadataMutedTagOnTitleRow() {
        val swap = read("ui/screens/SwapPickerSheet.kt")
        val row = swap.substringAfter("fun PickerTokenRow")
            .substringBefore("fun UnverifiedChip")
        assertTrue(
            row.contains(
                "color = MaterialTheme.colorScheme.onSurfaceVariant",
            ),
        )
        assertFalse(row.contains("VerifiedTag()"))
    }

    @Test
    fun searchSubtitleBodySmallMuted() {
        val search = read("ui/screens/GlobalSearch.kt")
        val row = search.substringAfter("fun SearchAssetRow")
            .substringBefore("fun ActivitySearchRow")
        assertTrue(
            row.contains(
                "Text(subtitle, style = " +
                    "MaterialTheme.typography.bodySmall,",
            ),
        )
    }

    @Test
    fun receivePickerNoVerifiedTag() {
        val receive = read("ui/screens/Receive.kt")
        val row = receive.substringAfter("fun ReceiveAssetRow")
            .substringBefore("fun ReceiveContent")
        assertFalse(row.contains("VerifiedIdentity"))
        assertFalse(row.contains("ChevronRightOutline"))
        assertFalse(row.contains("VerifiedTag()"))
        // Badge already existed and stays.
        assertTrue(row.contains("TokenIconWithBadge("))
    }
}
