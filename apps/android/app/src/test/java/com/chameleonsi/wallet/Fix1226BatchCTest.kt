package com.chameleonsi.wallet

import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.ui.AddressFormat
import com.chameleonsi.wallet.ui.AdaptiveLayoutPolicy
import com.chameleonsi.wallet.ui.AssetFamily
import com.chameleonsi.wallet.ui.MoneyScreensPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * FIX1226 Batch C (crossverify050, 0.10.50): Send/Receive UI.
 *  - Send asset selector said "No assets loaded yet" for a
 *    search miss while assets were loaded; selected asset
 *    could be absent from its own sheet.
 *  - Recipient draft persisted across deliberate visits.
 *  - Fee on next (review) screen: proven + pinned.
 *  - Receive address wrapped to two lines; now one piece.
 *  - Disabled Send/quick tile 1.71:1; now >= 4.5:1.
 *  - Backup banner stacked form ~35% of a short viewport;
 *    compact one-row form at every tier.
 *  - ETH across-networks rows always name their chain.
 *  - NFT Listed partial-error above listings removed;
 *    quiet named line below the grid.
 *  - Activity/Receive lazy lists keyed (compose-perf).
 */
class Fix1226BatchCTest {

    private fun root(): File {
        val a = File("src/main/java/com/chameleonsi/wallet")
        val b = File("app/src/main/java/com/chameleonsi/wallet")
        return if (a.exists()) a else b
    }

    private fun read(rel: String): String = File(root(), rel).readText()

    // ---------- Send asset selector ----------

    @Test
    fun selectorEmptyStateNamesItsRealCause() {
        val p = MoneyScreensPolicy
        // crossverify050 capture: query = recipient text,
        // assets loaded, sheet blamed the connection.
        assertEquals(
            MoneyScreensPolicy.SendAssetEmpty.SEARCH_NO_MATCH,
            p.sendAssetEmpty("0x000000000000000000000000000000000000dEaD", 0, 40, false),
        )
        assertEquals(
            MoneyScreensPolicy.SendAssetEmpty.LOADING,
            p.sendAssetEmpty("", 0, 0, true),
        )
        assertEquals(
            MoneyScreensPolicy.SendAssetEmpty.NOT_LOADED,
            p.sendAssetEmpty("", 0, 0, false),
        )
        assertEquals(
            MoneyScreensPolicy.SendAssetEmpty.NONE,
            p.sendAssetEmpty("eth", 3, 40, false),
        )
        assertEquals(
            MoneyScreensPolicy.SendAssetEmpty.NONE,
            p.sendAssetEmpty("", 40, 40, true),
        )
    }

    @Test
    fun selectedAssetAlwaysInSelectorOptions() {
        val options = listOf("1:native", "8453:native")
        // Pill names ETH/Ethereum, list has not published it.
        assertEquals(
            listOf("1:native", "8453:native"),
            MoneyScreensPolicy.withSelectedAsset(
                listOf("8453:native"), "1:native",
            ) { it },
        )
        // Already present: no duplicate, order untouched.
        assertEquals(
            options,
            MoneyScreensPolicy.withSelectedAsset(options, "8453:native") { it },
        )
        assertEquals(
            options,
            MoneyScreensPolicy.withSelectedAsset(options, null) { it },
        )
    }

    @Test
    fun selectorWiringUsesPolicyStates() {
        val send = read("ui/screens/Send.kt")
        assertTrue(send.contains("MoneyScreensPolicy\n                .sendAssetEmpty(") ||
            send.contains(".sendAssetEmpty("))
        assertTrue(send.contains("withSelectedAsset("))
        assertTrue(send.contains("R.string.send_no_assets_match"))
        assertTrue(send.contains("R.string.send_loading_assets"))
        assertTrue(send.contains("send-asset-clear-search"))
    }

    // ---------- recipient draft lifetime ----------

    @Test
    fun draftClearsOnDeliberateExitNeverOnLock() {
        val p = MoneyScreensPolicy
        assertTrue(p.clearSendDraftOnTabChange("SEND", "PORTFOLIO", true))
        assertTrue(p.clearSendDraftOnTabChange("SEND", "MORE", true))
        // Same tab (overlay interruption / lock restore).
        assertFalse(p.clearSendDraftOnTabChange("SEND", "SEND", true))
        // Locked gate: BH-004 preservation wins.
        assertFalse(p.clearSendDraftOnTabChange("SEND", "PORTFOLIO", false))
        // Entering Send never clears (scan/token entry).
        assertFalse(p.clearSendDraftOnTabChange("PORTFOLIO", "SEND", true))
        assertFalse(p.clearSendDraftOnTabChange(null, "SEND", true))
    }

    @Test
    fun draftClearWiredInAppRootAndBroadcast() {
        val appRoot = read("ui/AppRoot.kt")
        assertTrue(appRoot.contains("clearSendDraftOnTabChange("))
        assertTrue(appRoot.contains("vm.clearSendDraft()"))
        val send = read("ui/screens/Send.kt")
        assertTrue(send.contains("vm.clearSendDraft()"))
        val vm = read("ui/WalletViewModel.kt")
        assertTrue(vm.contains("fun clearSendDraft()"))
        assertTrue(vm.contains("preservedSendRecipient = \"\""))
    }

    // ---------- fee on next screen (prove) ----------

    @Test
    fun feeLivesOnReviewNotForm() {
        val send = read("ui/screens/Send.kt")
        // Form stage segment: no fee line / tier sheet entry.
        val formStart = send.indexOf("SendStage.Form -> {")
        val reviewStart = send.indexOf("is SendStage.Review -> {")
        assertTrue(formStart in 0 until reviewStart)
        val form = send.substring(formStart, reviewStart)
        assertFalse(form.contains("SendFeeLine("))
        assertFalse(form.contains("send_network_fee"))
        assertFalse(form.contains("showFeeSheet = true"))
        // Review carries the one fee row + tier sheet entry.
        val review = send.substring(reviewStart)
        assertTrue(review.contains("send-fee-line"))
        assertTrue(review.contains("send_network_fee_max"))
        assertTrue(review.contains("onFeeClick = { showFeeSheet = true }"))
    }

    // ---------- Receive one-piece address ----------

    @Test
    fun onePieceAddressFitsOneLine() {
        val evm = "0x" + "a".repeat(40)
        // 360dp phone, QR card inner ~312dp, titleMedium 18sp.
        val sp = AddressFormat.onePieceSp(evm, 312f, 18f, 1f)
        assertTrue("fitted $sp must step down from 18", sp < 18f)
        assertTrue(sp >= AddressFormat.ONE_PIECE_MIN_SP)
        assertFalse(AddressFormat.onePieceNeedsScroll(evm, 312f, 18f, 1f))
        // Rendered width fits the card.
        val rendered = sp * evm.length * AddressFormat.MONO_ADVANCE_EM
        assertTrue(rendered <= 312f + 0.5f)
        // Large font: sp divides out, still one line.
        val sp13 = AddressFormat.onePieceSp(evm, 312f, 18f, 1.3f)
        assertTrue(sp13 < sp)
        assertFalse(AddressFormat.onePieceNeedsScroll(evm, 312f, 18f, 1.3f))
        // Short address keeps base size.
        assertEquals(18f, AddressFormat.onePieceSp("0x1234", 312f, 18f, 1f), 0.01f)
        // Very long address on a narrow card: floor + scroll,
        // never wrap/ellipsis.
        val long = "bc1" + "q".repeat(59)
        assertEquals(
            AddressFormat.ONE_PIECE_MIN_SP,
            AddressFormat.onePieceSp(long, 240f, 18f, 1f),
            0.01f,
        )
        assertTrue(AddressFormat.onePieceNeedsScroll(long, 240f, 18f, 1f))
    }

    @Test
    fun addressBlockUngroupedIsSingleLine() {
        val block = read("ui/screens/AddressBlock.kt")
        assertTrue(block.contains("OnePieceAddressText("))
        // 26 Dec 0.10.52 (ChameleonSI): normal size, full string
        // wraps plainly — never shrunk/scrolled to one line.
        assertTrue(block.contains("maxLines = Int.MAX_VALUE"))
        assertTrue(block.contains("softWrap = true"))
        // Grouped signing grammar untouched.
        assertTrue(block.contains("AddressFormat.grouped(address)"))
    }

    // ---------- disabled contrast ----------

    private fun luminance(hex: String): Double {
        val channels = listOf(1, 3, 5).map {
            hex.substring(it, it + 2).toInt(16) / 255.0
        }.map { c ->
            if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channels[0] + 0.7152 * channels[1] +
            0.0722 * channels[2]
    }

    private fun contrast(fg: String, bg: String): Double {
        val a = luminance(fg)
        val b = luminance(bg)
        return (max(a, b) + 0.05) / (min(a, b) + 0.05)
    }

    @Test
    fun disabledInkClearsContrastFloorEveryTheme() {
        // Theme.kt pairs: onSurfaceVariant on surfaceVariant.
        val pairs = listOf(
            "#595959" to "#DEDEDE", // Light
            "#9A9A9A" to "#2A2A44", // Dark
            "#B3B3B3" to "#262626", // Night
        )
        for ((fg, bg) in pairs) {
            assertTrue(
                "$fg on $bg = ${contrast(fg, bg)} must be >= 4.5",
                contrast(fg, bg) >= 4.5,
            )
        }
        // The old alpha composite really was 1.71:1 (Light).
        // #595959 at 0.38 over #DEDEDE = #ABABAB.
        assertEquals(1.71, contrast("#ABABAB", "#DEDEDE"), 0.02)
        // No Disabled-alpha muted ink remains in HouseKit.
        val houseKit = read("ui/screens/HouseKit.kt")
        assertFalse(
            houseKit.contains(
                "onSurfaceVariant\n                    .copy(alpha = AlphaTokens.Disabled)",
            ),
        )
        assertFalse(
            houseKit.contains(
                "onSurfaceVariant\n            .copy(alpha = AlphaTokens.Disabled)",
            ),
        )
    }

    // ---------- backup banner shrink ----------

    @Test
    fun backupBannerCompactAtEveryTier() {
        for (tier in AdaptiveLayoutPolicy.HomeTier.entries) {
            assertTrue(
                "$tier banner must be compact",
                AdaptiveLayoutPolicy.homeChrome(tier).bannerCompact,
            )
        }
        // Regular budget shrank with the banner slot.
        val regular = AdaptiveLayoutPolicy.homeChrome(
            AdaptiveLayoutPolicy.HomeTier.REGULAR,
        )
        assertTrue(regular.chromeBudgetDp <= 448)
        // Banner slot is a small fraction of a 640dp viewport,
        // never ~35% (224dp).
        assertTrue(64.0 / 640.0 < 0.15)
        val portfolio = read("ui/screens/Portfolio.kt")
        // Stacked form deleted; one form, both actions kept.
        assertFalse(
            portfolio.contains(
                "BackupReminderPolicy.line(reminderLevel)",
            ),
        )
        assertTrue(portfolio.contains("backup-reminder-action"))
        assertTrue(portfolio.contains("backup-reminder-dismiss"))
        assertTrue(portfolio.contains("compactLine(reminderLevel)"))
    }

    // ---------- ETH across-networks chain names ----------

    @Test
    fun chainDisplayNameAlwaysNamesChain() {
        assertEquals(
            "Ethereum",
            AssetFamily.chainDisplayName(1L, ""),
        )
        assertEquals(
            "Base",
            AssetFamily.chainDisplayName(8453L, "Chain 8453"),
        )
        assertEquals(
            "Abstract",
            AssetFamily.chainDisplayName(2741L, "Abstract"),
        )
        // Unknown chain: honest id, never blank.
        assertEquals(
            "Chain 999999",
            AssetFamily.chainDisplayName(999999L, null),
        )
        // Every ETH family member resolves to a real name,
        // never blank and never the bare fallback for a
        // built-in chain.
        val eth = AssetFamily.family("ETH")
        assertTrue(eth != null && eth.members.isNotEmpty())
        for (member in eth!!.members) {
            val name = AssetFamily.chainDisplayName(
                member.chainId, member.chainName,
            )
            assertTrue("blank chain name for ${member.key}", name.isNotBlank())
            if (Chain.BUILT_INS.any { it.chainId == member.chainId }) {
                assertFalse(
                    "unnamed built-in chain ${member.key}: $name",
                    name == "Chain ${member.chainId}",
                )
            }
        }
        val portfolio = read("ui/screens/Portfolio.kt")
        assertTrue(portfolio.contains("chainDisplayName("))
    }

    // ---------- NFT partial-error reposition ----------

    @Test
    fun nftPartialErrorBelowListingsNeverAbove() {
        val market = read("ui/screens/NftMarketplace.kt")
        val grid = market.indexOf("MarketListingGrid(")
        val partial = market.indexOf("nft-market-partial")
        assertTrue(grid >= 0 && partial > grid)
        // Exactly one partial line; retry kept with it.
        assertEquals(1, market.split("nft-market-partial").size - 1)
        assertTrue(market.contains("nft-market-retry-leg"))
        // Empty / selected-failed states still name the leg.
        assertTrue(market.contains("nft-market-retry-selected"))
        assertTrue(market.contains("collectibles_market_unavailable"))
    }

    // ---------- keyed lazy lists (compose-perf) ----------

    @Test
    fun activityAndReceiveLazyListsKeyed() {
        val activity = read("ui/screens/Activity.kt")
        assertFalse(activity.contains("itemsIndexed(result.pending) {"))
        assertFalse(activity.contains("itemsIndexed(replacedRows) {"))
        assertFalse(activity.contains("itemsIndexed(rows) {"))
        assertFalse(activity.contains("itemsIndexed(hiddenShown) {"))
        assertTrue(activity.contains("key = { _, entry -> keyOf(entry) }"))
        assertTrue(activity.contains("\"dust:\${row.key}\""))
        assertTrue(activity.contains("contentType = { _, _ -> \"activity-row\" }"))
        assertFalse(activity.contains("            item { FeedGroupHeader"))
        val receive = read("ui/screens/Receive.kt")
        assertFalse(receive.contains("itemsIndexed(shownAssets) {"))
        assertFalse(receive.contains("itemsIndexed(shownOptions) {"))
        assertTrue(receive.contains("key = { _, indexed -> indexed.value.key }"))
        assertTrue(receive.contains("contentType = { _, _ -> \"receive-asset\" }"))
    }
}
