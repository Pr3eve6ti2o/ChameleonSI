package com.chameleonsi.wallet.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import com.chameleonsi.wallet.R
import com.chameleonsi.wallet.ui.theme.Spacing
import com.chameleonsi.wallet.qr.QrCode
import com.chameleonsi.wallet.ui.AddressFormat
import com.chameleonsi.wallet.ui.houseSheetPadding
import com.chameleonsi.wallet.ui.Haptics
import com.chameleonsi.wallet.ui.HouseSheet
import com.chameleonsi.wallet.ui.rememberHapticPerformer
import com.chameleonsi.wallet.ui.SettleButtonContent
import com.chameleonsi.wallet.ui.icons.AppIcons

/**
 * G13 (GPT-03 §3/§5): the grouped-chunk address block — the
 * only way a full address is presented on a surface that
 * authorises value movement. Monospace, forced LTR, never
 * ellipsised, never shrunk. One tap opens the address sheet:
 * the full unspaced address, its QR, and Copy — and Copy always
 * copies the canonical address this block was given (on review:
 * the address in the signed draft), never an alias or a name.
 *
 * fix1224 item 13: [grouped] defaults true — chunk-compare
 * grammar on signing surfaces. Receive passes grouped=false:
 * one ungrouped mono string, no inserted spaces.
 *
 * FIX1226-C (crossverify050): grouped=false is ONE PIECE —
 * a single line, auto-sized to the card width
 * ([AddressFormat.onePieceSp]), never wrapped to two
 * lines. Only when even the 11sp floor cannot fit does
 * the line scroll horizontally; it never ellipsises and
 * TalkBack always reads the full address. Grouped
 * signing surfaces keep the chunk grammar unchanged.
 * Copy/QR unchanged.
 */

/**
 * The one-piece address line: single line, mono, fitted
 * to the available width. [baseStyle] supplies family /
 * weight / colour role; only the size steps down.
 */
@Composable
private fun OnePieceAddressText(
    address: String,
    baseStyle: androidx.compose.ui.text.TextStyle,
    color: androidx.compose.ui.graphics.Color,
    textAlign: androidx.compose.ui.text.style.TextAlign,
    modifier: Modifier = Modifier,
) {
    // 26 Dec 2026 (ChameleonSI): address at NORMAL size,
    // never shrunk to fit one line. Full string wraps
    // plainly (no inserted spaces/grouping); TalkBack
    // reads the whole address.
    Text(
        address,
        style = baseStyle,
        textAlign = textAlign,
        color = color,
        maxLines = Int.MAX_VALUE,
        softWrap = true,
        modifier = modifier.fillMaxWidth()
            .clearAndSetSemantics { contentDescription = address },
    )
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddressBlock(
    address: String,
    modifier: Modifier = Modifier,
    testTag: String = "address-block",
    // B1: inside the white QR card the ink is fixed dark in both
    // themes; elsewhere theme ink on a hairline ground (no grey slab).
    onLightCard: Boolean = false,
    grouped: Boolean = true,
) {
    var sheetOpen by remember { mutableStateOf(false) }
    Surface(
        // D6 polish: concentric radii. Inside the QR card
        // (large 24, padding md 12) the inner box takes
        // small (12 = 24 - 12); standalone it stays the
        // card radius (medium 18).
        shape = if (onLightCard) {
            MaterialTheme.shapes.small
        } else {
            MaterialTheme.shapes.medium
        },
        // Anatomy loop 6: flat grey panel, no outline box
        // (reference anatomy; fill separates).
        color = if (onLightCard) {
            // Makeover V: address sits plain on the QR card —
            // no grey slab inside the white card.
            androidx.compose.ui.graphics.Color.Transparent
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        // Wave29: address surface content ink explicit.
        contentColor = if (onLightCard) {
            com.chameleonsi.wallet.ui.theme.QrCardColors.Ink
        } else {
            MaterialTheme.colorScheme.onSurface
        },
        modifier = modifier.fillMaxWidth()
            // Wave13: 48dp touch floor — padding sm + one
            // body line stood under TouchTarget at font 1.0.
            .heightIn(min = com.chameleonsi.wallet.ui.theme.SizeTokens.TouchTarget)
            // Wave31: address panel ripple clipped to
            // its silhouette + paired panel ink.
            .clip(
                if (onLightCard) {
                    MaterialTheme.shapes.small
                } else {
                    MaterialTheme.shapes.medium
                },
            )
            // D5 a11y: says what the tap does.
            .clickable(
                interactionSource = null,
                indication = androidx.compose.material3.ripple(
                    color = if (onLightCard) {
                        com.chameleonsi.wallet.ui.theme.QrCardColors.Ink
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                ),
                role = androidx.compose.ui.semantics.Role.Button,
                onClickLabel = stringResource(R.string.address_show_qr_copy_options),
            ) { sheetOpen = true }
            .testTag(testTag),
    ) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            val addressStyle = (if (onLightCard) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyMedium
            }).copy(fontFamily = com.chameleonsi.wallet.ui.theme.MonoFamily)
            val addressColor = if (onLightCard) {
                com.chameleonsi.wallet.ui.theme.QrCardColors.Ink
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            val addressAlign = if (onLightCard) {
                androidx.compose.ui.text.style.TextAlign.Center
            } else {
                androidx.compose.ui.text.style.TextAlign.Start
            }
            if (grouped) {
                Text(
                    AddressFormat.grouped(address),
                    style = addressStyle,
                    textAlign = addressAlign,
                    color = addressColor,
                    // BH-215/026: grouped lines are visual only;
                    // assistive/hierarchy text is the plain
                    // address, never a literal newline join.
                    modifier = Modifier.fillMaxWidth()
                        .padding(com.chameleonsi.wallet.ui.theme.Spacing.sm)
                        .clearAndSetSemantics {
                            contentDescription = address
                        },
                    // Wave44: address identity uncapped.
                    maxLines = Int.MAX_VALUE,
                )
            } else {
                // FIX1226-C: one piece, one line, auto-sized.
                OnePieceAddressText(
                    address = address,
                    baseStyle = addressStyle,
                    color = addressColor,
                    textAlign = addressAlign,
                    modifier = Modifier.fillMaxWidth()
                        .padding(com.chameleonsi.wallet.ui.theme.Spacing.sm),
                )
            }
        }
    }
    if (sheetOpen) {
        // DS-2: house sheet container (full detent — an
        // address shown beside a review never rests folded).
        HouseSheet(onDismissRequest = { sheetOpen = false }) {
            AddressSheetContent(address = address, onClose = { sheetOpen = false }, grouped = grouped)
        }
    }
}

/** The address sheet's content (GPT-03 §3): full unspaced
 *  address, QR of the bare address, Copy with the 2-second
 *  Copied flip. Extracted so it is capture-testable without
 *  driving a sheet. */
@Composable
fun AddressSheetContent(address: String, onClose: () -> Unit, grouped: Boolean = true) {
    val copyContext = androidx.compose.ui.platform.LocalContext.current
    val haptics = rememberHapticPerformer()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(com.chameleonsi.wallet.ui.theme.MotionTokens.SettleMs)
            copied = false
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().houseSheetPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        // C1: top-right Close too — after Copy, the system
        // clipboard preview overlays the sheet's bottom
        // Close and eats its tap (Phase B PB-04: ready-sheet
        // Close dead). This one is always reachable.
        HouseSheetTitle(
            stringResource(R.string.address_title),
            trailing = {
                HouseIconButton(
                    icon = AppIcons.CloseOutline,
                    contentDescription = stringResource(
                        R.string.address_close,
                    ),
                    testTag = "address-sheet-close-top",
                    onClick = onClose,
                )
            },
        )
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            if (grouped) {
                Text(
                    // Wave10: grouped house grammar like the
                    // block above. Copy still copies the
                    // canonical address.
                    AddressFormat.grouped(address),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = com.chameleonsi.wallet.ui.theme.MonoFamily),
                    // Wave24: sheet address explicit full ink.
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.testTag("address-sheet-full"),
                    // Wave44: sheet address identity uncapped.
                    maxLines = Int.MAX_VALUE,
                )
            } else {
                // FIX1226-C: Receive's tap sheet follows the
                // block — one piece, one line, auto-sized.
                OnePieceAddressText(
                    address = address,
                    baseStyle = MaterialTheme.typography.bodyMedium
                        .copy(fontFamily = com.chameleonsi.wallet.ui.theme.MonoFamily),
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .testTag("address-sheet-full"),
                )
            }
        }
        val bitmap = remember(address) { addressQrBitmap(QrCode.encode(address)) }
        Surface(
            shape = MaterialTheme.shapes.large,
            color = com.chameleonsi.wallet.ui.theme.OverlayColors.OnImage,
            // Wave29: QR card surface content ink explicit.
            contentColor = com.chameleonsi.wallet.ui.theme.QrCardColors.Ink,
        ) {
            // Wave6: QrDisplay species like Receive/Xpub
            // (was a hardcoded 160dp, smallest QR in the
            // app), capped to the sheet width at 320dp.
            androidx.compose.foundation.layout.BoxWithConstraints {
                val qrSize = minOf(
                    com.chameleonsi.wallet.ui.theme.SizeTokens.QrDisplay,
                    maxWidth - Spacing.md * 2,
                )
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.address_qr_code),
                    modifier = Modifier.padding(Spacing.md).size(qrSize),
                )
            }
        }
        HousePrimaryButton(
            label = stringResource(R.string.common_copy_address),
            testTag = "address-sheet-copy",
            content = {
                // DS-4 (X4): the copy settle — both labels stay
                // mounted and crossfade, so the flip moves nothing.
                SettleButtonContent(
                    settled = copied,
                    idle = { Text(stringResource(R.string.common_copy_address), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary) }, // Wave26: settle verb explicit ink // Wave25: settle verb titleMedium
                    done = { Text(stringResource(R.string.common_copied), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary) }, // Wave26: settle verb explicit ink // Wave25: settle verb titleMedium
                )
            },
            onClick = {
                com.chameleonsi.wallet.ui.ClipboardGuard.copyPublic(copyContext, copyContext.getString(R.string.address_clip_label), address)
                copied = true
                haptics.perform(Haptics.Action.COPY)
            },
        )
        HouseSecondaryButton(
            label = stringResource(R.string.address_close),
            modifier = Modifier.fillMaxWidth(),
            testTag = "address-sheet-close",
            onClick = onClose,
        )
        Spacer(Modifier.height(Spacing.sm))
    }
}

/** Renders the QR module matrix (with a quiet zone) into a
 *  Bitmap — the Receive screen's renderer, kept local to this
 *  file (that one is file-private there). */
private fun addressQrBitmap(matrix: Array<BooleanArray>): android.graphics.Bitmap {
    val modules = matrix.size
    val quiet = 2
    // AUD-031: QrCode.encode returns the writer's 512×512 grid,
    // not a module-sized matrix — the old scale of 12 rasterised
    // a ~6,192 px, ~150 MB bitmap on every sheet open (the same
    // defect MK-1 fixed in StyledQr). Scale 2 keeps the bitmap
    // ~1,032 px / ~4 MB with identical geometry.
    val scale = 2
    val size = (modules + quiet * 2) * scale
    val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(bitmap)
    canvas.drawColor(android.graphics.Color.WHITE)
    val paint = android.graphics.Paint().apply { color = android.graphics.Color.BLACK }
    for (y in matrix.indices) {
        for (x in matrix[y].indices) {
            if (matrix[y][x]) {
                canvas.drawRect(
                    ((x + quiet) * scale).toFloat(), ((y + quiet) * scale).toFloat(),
                    ((x + quiet + 1) * scale).toFloat(), ((y + quiet + 1) * scale).toFloat(),
                    paint,
                )
            }
        }
    }
    return bitmap
}
