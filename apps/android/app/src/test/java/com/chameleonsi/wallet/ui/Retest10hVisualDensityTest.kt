package com.chameleonsi.wallet.ui

import com.chameleonsi.wallet.ui.theme.SizeTokens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * RETEST10H visual-density phase (16 Dec 2026): VA-01/03/07/
 * 11/14/15/17/19/20/21/22 + loop2 eye verdict (stray dot,
 * oversized pills/rows, HyperEVM ellipsis, unexplained
 * chevrons, oversized position panel). Source pins in the
 * Retest10hFixesTest style; device re-drive is the
 * coordinator's.
 */
class Retest10hVisualDensityTest {

    private fun mainRoot(): File {
        val a = File("src/main")
        val b = File("app/src/main")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String =
        File(mainRoot(), "java/com/chameleonsi/wallet/$rel").readText()

    @Test
    fun densityTokensAreMainstream() {
        // Visual pill inside a 48dp touch row; strip legible;
        // landscape content capped.
        assertEquals(40f, SizeTokens.SegmentPillHeight.value)
        assertEquals(6f, SizeTokens.AllocationStripHeight.value)
        assertEquals(640f, SizeTokens.ContentMaxWidth.value)
        assertEquals(48f, SizeTokens.TouchTarget.value)
        assertEquals(64f, SizeTokens.RowMinHeight.value)
    }

    @Test
    fun homeStrayDotSpinnerGone() {
        val p = read("ui/screens/Portfolio.kt")
        assertFalse(p.contains("CircularProgressIndicator"))
        assertFalse(p.contains("heroSpinnerVisible(refreshing"))
        // Freshness wording still states updating.
        assertFalse(p.contains("home-balance-label"))
    }

    @Test
    fun quickActionIsDiscNotWidePill() {
        val k = read("ui/screens/HouseKit.kt")
        val qa = k.substringAfter("fun HouseQuickAction")
            .substringBefore("fun HouseCompactSegment")
        assertTrue(qa.contains(".size(discSize)"))
        assertTrue(qa.contains(".clip(CircleShape)"))
        assertFalse(qa.contains(".fillMaxWidth()\n                .height(discSize)"))
    }

    @Test
    fun compactSegmentKeepsTouchFloor() {
        val k = read("ui/screens/HouseKit.kt")
        val seg = k.substringAfter("fun HouseCompactSegment")
            .substringBefore("StripRow")
        assertTrue(seg.contains("heightIn(min = SizeTokens.TouchTarget)"))
        // Wave19: pill grows at large font (heightIn min).
        assertTrue(seg.contains("heightIn(min = SizeTokens.SegmentPillHeight)"))
        assertTrue(seg.contains("Role.Tab"))
        val p = read("ui/screens/Portfolio.kt")
        assertTrue(p.contains("range = \"chart-range-segment\""))
        assertTrue(p.contains("mode = \"chart-mode-segment\""))
        // VA-17 intent, batch2 VA-07 form: the merged
        // range+toggle row renders while loading (no
        // separate toggle row to reserve), and the segment
        // itself holds the 48dp touch floor asserted above.
        // Fix1226 B supersedes the gate: pills render
        // unconditionally — gating on points trapped the
        // user on an empty range (CELO 30D).
        assertFalse(p.contains("if (points.size >= 2 || loading)"))
    }

    @Test
    fun tokenRowsUseMainstreamDensity() {
        val p = read("ui/screens/Portfolio.kt")
        // COMPLETE-TEST: ChameleonSI phone verdict restored
        // 0.10.5 home anatomy — 64dp floor rows, values at
        // the right edge, price before chain.
        assertTrue(p.contains("heightIn(min = SizeTokens.ThumbRowHeight)"))
        assertFalse(p.contains("Modifier.weight(1f, fill = false).align(Alignment.Top)"))
        assertTrue(p.contains("listOfNotNull(priceText, asset.chain.name, disambiguator)")) // fix1224 R1 price-first 24 Dec
    }

    @Test
    fun landscapeCapsContentAndCompactsHero() {
        val p = read("ui/screens/Portfolio.kt")
        // VA-21 (batch 4): the cap moved to the root
        // scaffold for every screen; Home no longer
        // centres itself by margin.
        assertTrue(read("ui/AppRoot.kt").contains("SizeTokens.ContentMaxWidth"))
        assertFalse(p.contains("val pageMargin"))
        // fix1224 item 6 (24 Dec): PnL/allocation off hero
        // surface (components stay for Data details/sheet).
        val hero = p.substringAfter("home-balance-label")
            .substringBefore("home-actions")
        assertFalse(hero.contains("PortfolioPnlLine("))
        assertFalse(hero.contains("AllocationStrip("))
        assertFalse(hero.contains("stripVisible"))
    }

    @Test
    fun chevronsLabelledAndPositionCompact() {
        val p = read("ui/screens/Portfolio.kt")
        // Batch 3 (minor12h item 4): the visible Explore
        // stepper below the chart is removed — screen, code
        // and strings. TalkBack custom actions survive.
        assertFalse(p.contains("R.string.portfolio_price_points"))
        assertFalse(p.contains("explore-previous"))
        assertFalse(p.contains("explore-next"))
        assertTrue(p.contains("CustomAccessibilityAction(previousPointLabel)"))
        assertTrue(p.contains("CustomAccessibilityAction(nextPointLabel)"))
        // Position panel: medium radius + md vertical padding.
        // fix1224: position panel anatomy extracted.
        val pos = read("ui/screens/TokenPageAnatomy.kt")
            .substringAfter("fun TokenPositionPanel(")
        assertTrue(pos.contains("shape = MaterialTheme.shapes.medium"))
        assertTrue(pos.contains("vertical = Spacing.md"))
    }

    @Test
    fun sendReceiveSelectorHierarchyAndFieldClip() {
        val send = read("ui/screens/Send.kt")
        assertTrue(send.contains("HouseOutlinedField(")) // spec 23 Dec outlined send field
        // Fix1224 P3 reversal 24 Dec 2026: send_asset is
        // the asset pill's accessibility label, not a title.
        assertTrue(send.contains("stringResource(R.string.send_asset)"))
        assertFalse(send.contains("title = stringResource(R.string.send_asset)"))
        assertTrue(send.contains("\${it.symbol} · \${it.chain.name}"))
        val receive = read("ui/screens/Receive.kt")
        assertTrue(receive.contains("value = \"\$symbol · \${chain.name}\""))
        assertTrue(receive.contains("value = \"\${item.symbol} · \$networkName\""))
        // fix1224 item 9 (24 Dec): Receive warning removed.
        assertFalse(receive.contains("R.string.receive_network_warning"))
        assertFalse(receive.contains("receive-network-warning"))
    }

    @Test
    fun receivePickerIsBottomSheet() {
        val receive = read("ui/screens/Receive.kt")
        assertTrue(receive.contains("fun ReceiveSelectorSheet("))
        assertTrue(receive.contains("HouseSheet(onDismissRequest = onDismiss)"))
        assertTrue(receive.contains("testTag(\"receive-selector-sheet\")"))
        // No inline expansion panel remains.
        assertFalse(receive.contains("asset switcher expands inline"))
    }

    @Test
    fun swapSelectorAndShortcutsClipped() {
        val swap = read("ui/screens/Swap.kt")
        val selector = swap.substringAfter("fun SwapSelectorRow")
            .substringBefore("fun SwapShortcuts")
        // audit074: selector clips to MoneySelectorRadius.
        assertTrue(selector.contains("SizeTokens.MoneySelectorRadius"))
        val cell = swap.substringAfter("fun ShortcutCell")
            .substringBefore("fun QuoteDiffCard")
        assertTrue(cell.contains("heightIn(min = SizeTokens.TouchTarget)"))
        assertTrue(cell.contains(".clip(MaterialTheme.shapes.extraLarge)"))
    }

    @Test
    fun plainTextActionsGetPillGround() {
        val k = read("ui/screens/HouseKit.kt")
        assertTrue(k.contains("pill: Boolean = false"))
        val p = read("ui/screens/Portfolio.kt")
        assertTrue(p.contains("portfolio_export_csv"))
        assertTrue(p.contains("pill = true"))
        val receive = read("ui/screens/Receive.kt")
        // fix1224 item 9: Copy/Share row replaces pill doors.
        assertEquals(0, receive.split("pill = true").size - 1)
        assertTrue(receive.contains("\"receive-copy\""))
        assertTrue(receive.contains("\"receive-share\""))
    }
}
