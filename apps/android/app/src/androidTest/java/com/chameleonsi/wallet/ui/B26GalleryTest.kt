package com.chameleonsi.wallet.ui

import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.graphics.asAndroidBitmap
import com.chameleonsi.wallet.chains.Chain
import com.chameleonsi.wallet.nft.NftAttribute
import com.chameleonsi.wallet.nft.NftCollection
import com.chameleonsi.wallet.nft.NftItem
import com.chameleonsi.wallet.nft.NftService
import com.chameleonsi.wallet.ui.screens.CollectiblesSegmentContent
import com.chameleonsi.wallet.ui.screens.NftDetailContent
import com.chameleonsi.wallet.ui.theme.ChameleonSIWalletTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.FileOutputStream

/**
 * B26 evidence: the gallery grid + item detail with deterministic
 * fixture items (the fixture page parsed by the production parser),
 * plus a live device-side read for a public holder address.
 *
 * U10 adaptation: the gallery is rendered by CollectiblesSegmentContent
 * (the portfolio segment body) instead of the standalone B26 screen's
 * CollectiblesContent — same fixture states, same tile/detail
 * semantics; the old screen title assertion is replaced by the
 * segment's chain-chip count. The detail and live-read tests are
 * unchanged.
 */
class B26GalleryTest {

    @get:Rule
    val rule = createComposeRule()

    private fun save(name: String) = saveRootCapture(rule, name)

    private fun fixtureItems(): List<NftItem> {
        val items = mutableListOf(
            NftItem(
                chainId = 1,
                contract = "0x0000000000696760E15f265e828DB644A0c242EB",
                tokenId = "34454361969670104802583458346517400542074712368450903800518897101070583190115",
                name = "vitalik.wei",
                imageUrl = null,
                collectionName = "Wei Name Service",
                collectionSymbol = "WEI",
                tokenType = "ERC-721",
                description = "Wei Name Service: vitalik.wei",
                attributes = listOf(NftAttribute("Expires", "1801481255")),
            ),
            NftItem(
                chainId = 1,
                contract = "0x1111111111111111111111111111111111111111",
                tokenId = "7",
                name = "Harbour Seal #7",
                imageUrl = null,
                collectionName = "Harbour Seals",
                collectionSymbol = "SEAL",
                tokenType = "ERC-721",
                description = null,
                attributes = listOf(
                    NftAttribute("Background", "Harbour"),
                    NftAttribute("Mood", "Calm"),
                ),
            ),
            NftItem(
                chainId = 1,
                contract = "0x1111111111111111111111111111111111111111",
                tokenId = "8",
                name = null,
                imageUrl = null,
                collectionName = "Harbour Seals",
                collectionSymbol = "SEAL",
                tokenType = "ERC-1155",
                description = null,
                attributes = emptyList(),
            ),
        )
        return items
    }

    @Test
    fun captureGalleryAndDetail() {
        val collections = NftService.group(fixtureItems())
        var opened: NftItem? = null
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface {
                    CollectiblesSegmentContent(
                        sections = listOf(
                            Chain.ETHEREUM to WalletViewModel.NftUiState(
                                chainId = 1,
                                collections = collections,
                            ),
                        ),
                        query = "",
                        onQuery = {},
                        onOpenItem = { _, item -> opened = item },
                    )
                }
            }
        }
        // Unified gallery: one count, no chain chip/section.
        rule.onNodeWithText("3 collectibles").assertExists()
        rule.onNodeWithTag("nft-unified-grid").assertExists()
        rule.onNodeWithText("vitalik.wei").assertExists()
        save("b26-gallery.png")

        rule.onNodeWithText("vitalik.wei").performClick()
        assertTrue(opened != null)
    }

    @Test
    fun captureDetail() {
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface {
                    NftDetailContent(
                        item = fixtureItems()[0],
                        chain = Chain.ETHEREUM,
                        transferState = WalletViewModel.NftTransferState.Idle,
                        onTransfer = { _, _ -> },
                        onBack = {},
                    )
                }
            }
        }
        // SectionLabel uppercases its text in the semantics tree.
        rule.onNodeWithText("Send this collectible", ignoreCase = true).assertExists()
        save("b26-detail.png")
    }

    @Test
    fun captureUnavailableState() {
        rule.setContent {
            ChameleonSIWalletTheme {
                Surface {
                    CollectiblesSegmentContent(
                        sections = listOf(
                            Chain.AVALANCHE to WalletViewModel.NftUiState(
                                chainId = 43114,
                                unavailable = true,
                            ),
                        ),
                        query = "",
                        onQuery = {},
                        onOpenItem = { _, _ -> },
                    )
                }
            }
        }
        rule.onNodeWithText("check Avalanche yet", substring = true).assertExists()
        save("b26-unavailable.png")
    }

    /** Live read from the device for a public holder (B26 exit check). */
    @Test
    fun liveGalleryReadForPublicHolder() = runBlocking {
        val items = NftService().fetchGallery(
            Chain.ETHEREUM,
            "0xd8dA6BF26964aF9D7eEd9e03E53415D37aA96045",
        ).items
        assertTrue("expected NFTs for the public holder", items.isNotEmpty())
        assertTrue(items.any { it.collectionName == "Wei Name Service" })
    }
}
