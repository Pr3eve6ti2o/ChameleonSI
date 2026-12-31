package com.chameleonsi.wallet

import com.chameleonsi.wallet.ui.MoneyScreensPolicy
import com.chameleonsi.wallet.ui.RecipientShapePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** DEEPENING D4: recipient shape feedback before Review. */
class DeepenD4Test {
    @Test fun validAddressAndNamePass() {
        assertFalse(
            RecipientShapePolicy.isClearlyInvalid(
                "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb", true,
            ),
        )
        assertFalse(RecipientShapePolicy.isClearlyInvalid("vitalik.eth", true))
    }

    @Test fun inProgressNotScolded() {
        assertFalse(RecipientShapePolicy.isClearlyInvalid("", true))
        // BH-002: a partial 0x address IS flagged once an
        // amount is entered (was the defect this pin held).
        assertTrue(RecipientShapePolicy.isClearlyInvalid("0xF278", true))
        assertFalse(RecipientShapePolicy.isClearlyInvalid("0xF278", false))
        assertFalse(RecipientShapePolicy.isClearlyInvalid("vitalik", false))
        assertFalse(RecipientShapePolicy.isClearlyInvalid("vitalik.", false))
    }

    @Test fun bareLabelFlaggedOnceAmountEntered() {
        assertTrue(
            RecipientShapePolicy.isClearlyInvalid("not-an-address", true),
        )
        assertFalse(
            RecipientShapePolicy.isClearlyInvalid("not-an-address", false),
        )
    }

    @Test fun garbageFlaggedImmediately() {
        assertTrue(RecipientShapePolicy.isClearlyInvalid("hello world!", false))
        assertTrue(
            RecipientShapePolicy.isClearlyInvalid(
                "0xZZZZcF59F82eDcf871d630F28EcC8056f25C1cdb", false,
            ),
        )
    }

    @Test fun ctaNamesRecipientBlocker() {
        // Fix1224 P3 reversal 24 Dec 2026: CTA always Next/Get quote; blocker is a reason line (null = ready).
        assertEquals(
            "Check recipient",
            MoneyScreensPolicy.sendBlockerReason(
                true, true, true, recipientInvalid = true,
            ),
        )
        assertFalse(
            MoneyScreensPolicy.sendCtaEnabled(
                true, true, true, busy = false, recipientInvalid = true,
            ),
        )
        assertNull(MoneyScreensPolicy.sendBlockerReason(true, true, true))
    }
}
