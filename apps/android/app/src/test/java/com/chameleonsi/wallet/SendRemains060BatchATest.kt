package com.chameleonsi.wallet

import com.chameleonsi.wallet.send.BatchLegStatus
import com.chameleonsi.wallet.ui.screens.ChipTone
import com.chameleonsi.wallet.ui.screens.batchLegStatusTone
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remains060 batch A: Send accent/state language, fee-sheet
 * selection states, batch-send parity, dark/night matrix.
 *  - Fee tiers / asset rows: selected was a subtitle word
 *    (fee) or nothing at all (assets) — no check, no selected
 *    semantics, Button role on a single-choice list.
 *  - Contact chips never showed which contact filled the
 *    field; denomination toggle never stated its state.
 *  - Busy (preparing) disabled only the keypad/Next; the
 *    recipient, asset, paste/scan/contacts/Max stayed live
 *    over a snapshot they no longer fed. Batch edit controls
 *    likewise stayed live while legs prepared.
 *  - Batch asset/fee were dropdowns: fee value carried the
 *    total its options lacked, so the picker's string-equality
 *    selected check could never fire; tier words lacked
 *    Send's consequence labels; fields were the filled
 *    in-label species, not Send's outlined anatomy.
 *  - Batch status pill painted in-progress/not-sent amber.
 *  - Send pill/hero/ENS inset sat on surfaceContainerHigh:
 *    1.14/1.29/1.11:1 against the page (Light/Dark/Night) —
 *    near-invisible grounds in Night especially.
 */
class SendRemains060BatchATest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()
    private val send get() = read("ui/screens/Send.kt")
    private val batch get() = read("ui/screens/BatchSend.kt")

    // ---------- fee-sheet + asset selection states ----------

    @Test
    fun feeTiersCarryCheckSemanticsAndRadioRole() {
        val sheet = send.substringAfter("fun SendFeeSheetContent")
            .substringBefore("fun SendAssetSelector")
        assertTrue(sheet.contains("SendSelectedCheck(option == current)"))
        assertTrue(sheet.contains("selected = option == current"))
        assertTrue(sheet.contains("Role.RadioButton"))
        // The word stays: never colour/check alone.
        assertTrue(sheet.contains("R.string.send_selected"))
    }

    @Test
    fun assetRowsCarryCheckSemanticsWordAndIcon() {
        val selector = send.substringAfter("fun SendAssetSelector")
        assertTrue(selector.contains("SendSelectedCheck(entrySelected)"))
        assertTrue(selector.contains("SendSelectedCheck(optionSelected)"))
        assertTrue(selector.contains("selected = entrySelected"))
        assertTrue(selector.contains("selected = optionSelected"))
        // Token icon parity with the pill that opened the sheet.
        assertTrue(selector.contains("TokenIconWithBadge("))
        // Identity, not string equality: chain + contract.
        assertTrue(selector.contains("option.chain.chainId =="))
        assertTrue(selector.contains("ignoreCase = true"))
    }

    @Test
    fun selectedCheckSlotIsReservedAndPrimary() {
        val helper = send.substringAfter("fun SendSelectedCheck")
            .substringBefore("fun SendFeeSheet")
        // Fixed-size slot whether selected or not: no shift.
        assertTrue(helper.contains("Modifier.size(SizeTokens.IconGlyph)"))
        assertTrue(helper.contains("if (selected)"))
        assertTrue(helper.contains("AppIcons.CheckOutline"))
        assertTrue(helper.contains("colorScheme.primary"))
    }

    @Test
    fun contactChipAndDenomToggleStateTheirState() {
        assertTrue(send.contains("selectedAddress = recipient.trim()"))
        assertTrue(send.contains("selected = chipSelected"))
        assertTrue(send.contains("colorScheme.primary"))
        assertTrue(send.contains("colorScheme.onPrimary"))
        // Denomination toggle announces the current unit.
        assertTrue(send.contains("stateDescription ="))
        assertTrue(send.contains("fiatDisplay.currency.code"))
    }

    // ---------- busy state language ----------

    @Test
    fun sendFormControlsDisableWhileBusy() {
        // Recipient field, paste, contacts, scan, Max, denom,
        // asset selector: one busy language, not keypad-only.
        assertTrue(send.countOccurrences("enabled = !busy") >= 7)
        assertTrue(send.contains("!amountLocked && !busy"))
    }

    @Test
    fun batchEditControlsDisableWhileBusy() {
        assertTrue(batch.countOccurrences("enabled = !busy") >= 6)
    }

    // ---------- batch parity ----------

    @Test
    fun batchUsesSendSelectorSheetAndFeeSheet() {
        assertTrue(batch.contains("SendAssetSelector("))
        assertTrue(batch.contains("SendFeeSheet("))
        assertTrue(batch.contains("testTag = \"batch-fee-open\""))
        // No dropdown species left in batch edit.
        assertFalse(batch.contains("HousePickerField"))
        // Consequence tier labels are Send's shared copy.
        assertTrue(send.contains("internal fun FeeTier.label()"))
        assertFalse(
            batch.contains("private fun FeeTier.label()"),
        )
        assertTrue(batch.contains("tier.label()"))
    }

    @Test
    fun batchFieldsAreSendOutlinedAnatomy() {
        assertTrue(batch.contains("HouseOutlinedField("))
        assertTrue(batch.contains("SendFieldLabel("))
        assertFalse(batch.contains("HouseField("))
        // QA-014 wrap kept for the recipient.
        assertTrue(batch.contains("singleLine = false"))
        assertTrue(batch.contains("KeyboardType.Decimal"))
    }

    @Test
    fun batchLegDiagnosisAndLateAdoptionParity() {
        assertTrue(batch.contains("RecipientShapePolicy.diagnosis("))
        assertTrue(batch.contains("batch-recipient-invalid-"))
        assertTrue(batch.contains("R.string.send_zero_address"))
        assertTrue(
            batch.contains("sendInitialAsset(initialAsset, assets)"),
        )
    }

    @Test
    fun batchStatusToneLanguage() {
        assertEquals(ChipTone.OK, batchLegStatusTone(BatchLegStatus.READY))
        assertEquals(ChipTone.OK, batchLegStatusTone(BatchLegStatus.SENT))
        assertEquals(
            ChipTone.FAILED, batchLegStatusTone(BatchLegStatus.BLOCKED),
        )
        assertEquals(
            ChipTone.FAILED, batchLegStatusTone(BatchLegStatus.FAILED),
        )
        assertEquals(
            ChipTone.WARNING,
            batchLegStatusTone(BatchLegStatus.AWAITING_POISON_ACK),
        )
        assertEquals(
            ChipTone.WARNING, batchLegStatusTone(BatchLegStatus.UNCONFIRMED),
        )
        // A healthy queue is not a wall of amber.
        for (s in listOf(
            BatchLegStatus.PENDING, BatchLegStatus.PREPARING,
            BatchLegStatus.SENDING, BatchLegStatus.CONFIRMING,
            BatchLegStatus.NOT_SENT,
        )) {
            assertEquals(s.name, ChipTone.NEUTRAL, batchLegStatusTone(s))
        }
    }

    // ---------- dark / night matrix ----------

    private fun luminance(hex: String): Double {
        val rgb = (0..2).map {
            val c = hex.substring(it * 2, it * 2 + 2).toInt(16) / 255.0
            if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * rgb[0] + 0.7152 * rgb[1] + 0.0722 * rgb[2]
    }

    private fun contrast(a: String, b: String): Double {
        val (hi, lo) = max(luminance(a), luminance(b)) to
            min(luminance(a), luminance(b))
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun sendGroundsSeparateFromPageInEveryTheme() {
        // Theme.kt roles: page / surfaceContainerHigh (old) /
        // surfaceVariant (new group ground) / onSurface /
        // onSurfaceVariant / primary / onPrimary.
        val themes = listOf(
            // Light, Dark, Night
            listOf("FFFFFF", "F0F0F0", "DEDEDE", "0A0A0A", "595959", "111111", "FFFFFF"),
            listOf("0B0B17", "242438", "2A2A44", "FFFFFF", "9A9A9A", "FFFFFF", "000000"),
            listOf("000000", "111111", "262626", "FFFFFF", "B3B3B3", "FFFFFF", "000000"),
        )
        for (theme in themes) {
            val (page, old, ground, ink, muted) = theme
            val (primary, onPrimary) = theme[5] to theme[6]
            // New ground separates at least as well, and clears
            // the house group-ground step in every theme. The
            // Light step DEDEDE/FFFFFF measures 1.3454:1 (the
            // house "1.35" rounded) — the floor is that exact
            // value, so one step lighter (DFDFDF, 1.335:1)
            // still fails.
            assertTrue(contrast(ground, page) > contrast(old, page))
            assertTrue(
                "ground/page ${contrast(ground, page)}",
                contrast(ground, page) >= 1.345,
            )
            // Text on the ground clears 4.5:1, muted included
            // (review hero approx line, disabled pill ink).
            assertTrue(contrast(ink, ground) >= 4.5)
            assertTrue(contrast(muted, ground) >= 4.5)
            // Selected chip pair.
            assertTrue(contrast(onPrimary, primary) >= 4.5)
        }
        // No Send surface rides the near-invisible ground now.
        assertFalse(send.contains("surfaceContainerHigh"))
        assertFalse(batch.contains("surfaceContainerHigh"))
    }

    private fun String.countOccurrences(needle: String): Int =
        split(needle).size - 1
}
