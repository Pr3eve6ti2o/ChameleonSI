package com.chameleonsi.wallet.ui

/**
 * Fixture protocol (F5, DL-210): REAL-APP class. It assumes
 * the starting state its first wait/assert names (vault-less
 * Welcome for import/create drives, an existing vault for
 * unlock/watch drives). Run it after `pm clear` unless the
 * class KDoc records a paired-class protocol; running it
 * after a class that leaves a different vault state fails
 * at the first wait, by design — that failure is fixture
 * mismatch, not necessarily a product regression.
 */

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.google.zxing.BinaryBitmap
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.qrcode.QRCodeReader
import com.chameleonsi.wallet.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

/**
 * S3 evidence: the real app, test wallet imported — the QR on
 * Receive decodes (ZXing, the same reader the unit test uses)
 * to the bare-address EIP-681 payload. fix1224 item 9 removed
 * Set amount (24 Dec 2026); the amount-request legs this class
 * used to drive are deleted with it, payload unchanged.
 *
 * The token transfer form is covered at the pure-function level
 * (PaymentUriTest: builder + parse round-trip + selector) — the
 * real portfolio shows no token row for the test wallet (zero
 * balances are filtered), so no token-page receive path exists
 * to drive on-device here.
 */
@OptIn(ExperimentalTestApi::class)
class S3ReceiveTest {

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val mnemonic = List(23) { "abandon" }.joinToString(" ") + " art"
    private val address = "0xF278cF59F82eDcf871d630F28EcC8056f25C1cdb"

    private fun save(name: String) = saveRootCapture(rule, name)

    /** Bottom-nav label — the lowest node with this text is the nav item. */
    private fun tapNav(label: String) = tapBottomNav(rule, label)

    /** Decodes the QR code currently on screen and returns its payload text. */
    private fun decodeQr(): String {
        val bitmap = rule.onNodeWithContentDescription("Receive QR code. Tap to enlarge.")
            .captureToImage().asAndroidBitmap()
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(width, height, pixels)))
        return QRCodeReader().decode(source).text
    }

    @Test
    fun bareAddressQrDecodesAsEip681() {
        // fix1224 item 9 (24 Dec 2026): Set amount removed —
        // replaces amountRequestEncodesEip681AndClearingRestores-
        // BareAddress. The QR is the blank-amount EIP-681
        // payload, byte-identical to the old no-amount QR.
        rule.waitUntilExactlyOneExists(hasText("Create new wallet"), 30_000)
        rule.onNodeWithText("Import recovery phrase").performClick()

        rule.waitUntilExactlyOneExists(hasSetTextAction(), 10_000)
        rule.onNode(hasSetTextAction()).performTextInput(mnemonic)
        rule.onNodeWithText("Continue").performClick()

        rule.waitUntilExactlyOneExists(hasText("Create wallet"), 10_000)
        val fields = rule.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("test-password-1")
        fields[1].performTextInput("test-password-1")
        rule.onNodeWithText("Create wallet").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("ready-skip"), 10_000)
        rule.onNodeWithTag("ready-skip").performClick()

        rule.waitUntilExactlyOneExists(hasTestTag("hero-total"), 20_000)

        rule.onNodeWithTag("nav-more").performClick()
        rule.waitUntilExactlyOneExists(hasTestTag("more-receive"), 10_000)
        rule.onNodeWithTag("more-receive").performClick()
        rule.waitUntilExactlyOneExists(
            hasContentDescription("Receive QR code. Tap to enlarge."), 10_000,
        )
        assertEquals("ethereum:$address@1", decodeQr())
        save("s3-receive-bare.png")
    }

}
