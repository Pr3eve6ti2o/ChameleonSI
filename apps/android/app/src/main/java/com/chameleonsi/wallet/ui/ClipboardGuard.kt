package com.chameleonsi.wallet.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/**
 * Timed clipboard auto-clear for copied sensitive data
 * (RPC overrides, signatures, and — DEEPTEST fix A2, ChameleonSI
 * explicit override of the former no-clipboard rule — the
 * recovery phrase, only by tapping the revealed words in
 * BackupContent). Phrase copies must use [copySensitive]
 * (IS_SENSITIVE preview masking + 30 s auto-clear), never
 * [copyPublic].
 *
 * Mechanism: the clip is marked sensitive where the platform
 * supports it (API 33+ `EXTRA_IS_SENSITIVE`, which hides it
 * from the clipboard preview UI), and a clear is scheduled
 * [ClipboardClearPolicy.CLEAR_AFTER_MS] later. N-AK-5: the
 * clear wipes the clipboard when it still holds exactly
 * what we put there OR when it cannot be read at all —
 * Android blocks background clipboard reads, so an
 * unreadable clip at clear time is exactly the case where
 * the phrase would otherwise survive; the cost is that a
 * copy made in another app inside the window is cleared
 * too. A readable, different clip is never clobbered, and
 * copying a public identifier in this app cancels the
 * pending clear. An overdue clear also runs when the app
 * regains focus ([ClipboardGuard.onAppForeground]).
 *
 * Honest limits, stated plainly:
 * - Android 10+ already blocks background clipboard reads, but
 *   the foreground app the user pastes into can read the clip
 *   until the clear fires; 30 s is a window, not a vault.
 * - The scheduled clear lives in this process: if the app is
 *   killed before it fires, the clip survives until something
 *   else replaces it. (A foreground service to outlive that
 *   would be a heavier promise than this control can keep.)
 * - `clearPrimaryClip` needs API 28+; below that the clip is
 *   overwritten with an empty one, which some OEM clipboard
 *   histories may retain.
 * Public identifiers (receive addresses, payment links,
 * contract addresses, transaction hashes) go through
 * [ClipboardGuard.copyPublic] instead: they are on-chain
 * public data meant to be pasted elsewhere. Routing them
 * through the sensitive path marked the clip
 * EXTRA_IS_SENSITIVE — Android then masks the clipboard
 * preview as bullets — and auto-cleared it after 30 s, so
 * the address looked masked and a later paste got nothing
 * (ChameleonSI phone verdict, 15 Dec 2026).
 */
object ClipboardClearPolicy {
    const val CLEAR_AFTER_MS = 30_000L

    /**
     * N-AK-5: clear our own clip still standing exactly as
     * copied, and clear an unreadable clipboard (null —
     * the background-read block) rather than leave the
     * sensitive clip standing. A readable different clip
     * is the user's newer copy: never clobbered.
     */
    fun shouldClear(currentClipText: String?, copiedText: String): Boolean =
        currentClipText == null || currentClipText == copiedText

    /** An overdue clear is due once its deadline passes. */
    fun clearDue(deadlineMs: Long?, nowMs: Long): Boolean =
        deadlineMs != null && nowMs >= deadlineMs
}

object ClipboardGuard {

    /**
     * Copies a public identifier (receive address, payment
     * link, contract address) as a plain clip: no sensitive
     * flag (the system preview shows the real text) and no
     * auto-clear (paste works whenever the user pastes).
     */
    fun copyPublic(context: Context, label: String, text: String) {
        // N-AK-5: a public copy replaces the sensitive
        // clip, so its pending clear is cancelled — the
        // public identifier must not be wiped 30 s later.
        cancelPendingClear()
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                as? ClipboardManager ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        } catch (e: Throwable) {
            android.util.Log.w(
                "ClipboardGuard", "copy failed: ${e.javaClass.simpleName}",
            )
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private var pendingClear: Runnable? = null
    private var pendingClearDeadlineMs: Long? = null
    private var pendingClearText: String? = null

    private fun cancelPendingClear() {
        pendingClear?.let { handler.removeCallbacks(it) }
        pendingClear = null
        pendingClearDeadlineMs = null
        pendingClearText = null
    }

    /**
     * N-AK-5: run an overdue clear when the app regains
     * focus — the timer may have been throttled or the
     * process frozen while backgrounded.
     */
    fun onAppForeground(context: Context) {
        val text = pendingClearText ?: return
        if (!ClipboardClearPolicy.clearDue(
                pendingClearDeadlineMs, System.currentTimeMillis(),
            )
        ) {
            return
        }
        cancelPendingClear()
        try {
            wipeIfOurs(context, text)
        } catch (e: Throwable) {
            android.util.Log.w(
                "ClipboardGuard", "auto-clear failed: ${e.javaClass.simpleName}",
            )
        }
    }

    private fun wipeIfOurs(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        val current = clipboard.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)?.toString()
        if (ClipboardClearPolicy.shouldClear(current, text)) {
            if (Build.VERSION.SDK_INT >= 28) {
                clipboard.clearPrimaryClip()
            } else {
                clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            }
        }
    }

    /** Copies [text] as sensitive and schedules its auto-clear. */
    fun copySensitive(context: Context, label: String, text: String) {
        // B0-CRASH-HARDENING: an OEM clipboard-service fault
        // must never crash the copy tap (or, below, fire as a
        // mystery crash 30 s later). Failures are logged.
        try {
            copySensitiveGuarded(context, label, text)
        } catch (e: Throwable) {
            android.util.Log.w(
                "ClipboardGuard", "copy failed: ${e.javaClass.simpleName}",
            )
        }
    }

    private fun copySensitiveGuarded(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
            as? ClipboardManager ?: return
        val clip = ClipData.newPlainText(label, text)
        if (Build.VERSION.SDK_INT >= 33) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
        }
        clipboard.setPrimaryClip(clip)
        cancelPendingClear()
        val appContext = context.applicationContext
        val clear = Runnable {
            // B0-CRASH-HARDENING: guarded — see copySensitive.
            try {
                wipeIfOurs(appContext, text)
            } catch (e: Throwable) {
                android.util.Log.w(
                    "ClipboardGuard", "auto-clear failed: ${e.javaClass.simpleName}",
                )
            } finally {
                pendingClear = null
                pendingClearDeadlineMs = null
                pendingClearText = null
            }
        }
        pendingClear = clear
        pendingClearText = text
        pendingClearDeadlineMs =
            System.currentTimeMillis() + ClipboardClearPolicy.CLEAR_AFTER_MS
        handler.postDelayed(clear, ClipboardClearPolicy.CLEAR_AFTER_MS)
    }
}
