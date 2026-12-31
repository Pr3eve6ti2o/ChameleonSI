package com.chameleonsi.wallet.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * fix1224 item 9: Share sends the QR itself, not only text.
 *
 * The card is the exact on-screen QR ([houseQrBitmap] with the
 * hoisted centre mark the card renders) on white, with
 * "SYMBOL · Network" and the full ungrouped address under it —
 * some receiving apps drop EXTRA_TEXT beside an image, so the
 * image alone still names the network and a readable address.
 * EXTRA_TEXT (network/asset/address) is retained beside it.
 *
 * Render + PNG write run on IO (never the click path); each
 * share writes a unique cache file (a receiving app may read
 * the URI lazily — a second share must not overwrite the
 * first) and prunes siblings older than an hour. The filename
 * carries no address. Public address only, in image, text and
 * cache. Any failure falls back to the text-only share —
 * never a dead tap.
 */
object ReceiveQrShare {
    const val DIRECTORY_NAME = "receive_qr"

    private const val QR_PX = 1024
    private const val PAD_PX = 64
    private const val TITLE_PX = 48f
    private const val ADDRESS_PX = 40f
    private const val PRUNE_AFTER_MS = 60L * 60L * 1000L

    /**
     * White card: QR [QR_PX] wide, below it the
     * "SYMBOL · Network" line (bold) and the full ungrouped
     * address (mono, wrapped). Height = QR + text block.
     */
    fun buildCardBitmap(
        qr: Bitmap,
        symbol: String,
        network: String,
        address: String,
    ): Bitmap {
        val width = QR_PX
        val textWidth = width - PAD_PX * 2
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = TITLE_PX
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val addressPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = ADDRESS_PX
            typeface = Typeface.MONOSPACE
        }
        val titleLayout = StaticLayout.Builder
            .obtain("$symbol · $network", 0, symbol.length + 3 + network.length, titlePaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val addressLayout = StaticLayout.Builder
            .obtain(address, 0, address.length, addressPaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .build()
        val textHeight = PAD_PX + titleLayout.height + PAD_PX / 2 +
            addressLayout.height + PAD_PX
        val card = Bitmap.createBitmap(width, QR_PX + textHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(card)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(
            Bitmap.createScaledBitmap(qr, QR_PX, QR_PX, true),
            0f,
            0f,
            null,
        )
        canvas.save()
        canvas.translate(PAD_PX.toFloat(), (QR_PX + PAD_PX).toFloat())
        titleLayout.draw(canvas)
        canvas.translate(0f, (titleLayout.height + PAD_PX / 2).toFloat())
        addressLayout.draw(canvas)
        canvas.restore()
        return card
    }

    /**
     * Shares the QR card PNG + [shareText].
     * [onExternalLaunch] fires exactly once per share
     * attempt, when the chooser (or its text fallback) is
     * handed to the system — the caller uses it to know
     * the app is about to be backgrounded by an external
     * surface (Fix1224PixelTest pins the once-only count
     * on both the image and fallback paths).
     */
    suspend fun share(
        context: Context,
        payload: String,
        mark: Bitmap,
        symbol: String,
        network: String,
        address: String,
        shareText: String,
        title: String,
        onExternalLaunch: () -> Unit = {},
    ) {
        val uri = try {
            withContext(Dispatchers.IO) {
                val card = buildCardBitmap(houseQrBitmap(payload, mark), symbol, network, address)
                val dir = File(context.cacheDir, DIRECTORY_NAME).apply { mkdirs() }
                pruneOldShares(dir)
                val file = File(
                    dir,
                    "receive-qr-${System.currentTimeMillis()}-${UUID.randomUUID()}.png",
                )
                FileOutputStream(file).use { out ->
                    check(card.compress(Bitmap.CompressFormat.PNG, 100, out))
                }
                FileProvider.getUriForFile(
                    context,
                    context.packageName + ".fileprovider",
                    file,
                )
            }
        } catch (e: Exception) {
            // Log the exception class only — never the address,
            // payload or file path.
            android.util.Log.w("ReceiveQrShare", "image share failed: ${e.javaClass.simpleName}")
            null
        }
        withContext(Dispatchers.Main) {
            // Once per attempt, before whichever chooser
            // (image or text fallback) leaves the app.
            onExternalLaunch()
            if (uri != null) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_TEXT, shareText)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    clipData = ClipData.newRawUri(title, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(send, title).apply {
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(chooser) }
                    .onFailure { startTextShare(context, shareText, title) }
            } else {
                startTextShare(context, shareText, title)
            }
        }
    }

    /** Today's text-only share, the never-a-dead-tap fallback. */
    private fun startTextShare(context: Context, shareText: String, title: String) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareText)
            putExtra(Intent.EXTRA_SUBJECT, title)
        }
        val chooser = Intent.createChooser(send, title).apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
            .onFailure {
                android.util.Log.w(
                    "ReceiveQrShare",
                    "text share failed: ${it.javaClass.simpleName}",
                )
            }
    }

    private fun pruneOldShares(dir: File) {
        val cutoff = System.currentTimeMillis() - PRUNE_AFTER_MS
        dir.listFiles()?.forEach { sibling ->
            if (sibling.isFile && sibling.lastModified() < cutoff) {
                runCatching { sibling.delete() }
            }
        }
    }
}
