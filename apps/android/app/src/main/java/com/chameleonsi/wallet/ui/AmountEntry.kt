package com.chameleonsi.wallet.ui

import java.math.BigDecimal
import java.math.BigInteger
import java.math.RoundingMode

/**
 * G13 (GPT-03 §2, audit §3.13): the Send amount-entry policy —
 * pure, so the honesty contract is pinned by JVM tests.
 *
 * Two denominations, one text buffer each. Exactly one mode is
 * [AmountEntryState.authoritative]: the mode the user actually
 * typed in (or MAX set). The other mode's buffer is NEVER
 * re-derived or written back by toggling — when the
 * non-authoritative mode is on screen its text is a derived
 * estimate computed at render time, and the first digit/dot
 * press in that mode clears its buffer and starts a fresh
 * entry, making that mode authoritative (a backspace there is
 * a no-op instead — F-03: it carries no character to enter,
 * so it must not claim authority over, and discard, the typed
 * entry). Toggle forth and back
 * therefore restores the exact original entry string,
 * character for character.
 *
 * Submission always reads the authoritative buffer. Token mode
 * goes through the wallet's existing exact [parseAmount]. Fiat
 * mode divides by (usdPrice × fxRate) in BigDecimal at scale
 * decimals+10, HALF_UP, and the result is converted to exact
 * base units (a final sub-unit remainder rounds HALF_UP — the
 * review screen shows the exact token figure that will be
 * sent, which is what makes the conversion honest).
 */
enum class AmountMode { TOKEN, FIAT }

data class AmountEntryState(
    val tokenText: String = "",
    val fiatText: String = "",
    /** The denomination currently on screen. */
    val mode: AmountMode = AmountMode.TOKEN,
    /** The denomination whose buffer is the real entry. */
    val authoritative: AmountMode = AmountMode.TOKEN,
) {
    fun buffer(mode: AmountMode): String = when (mode) {
        AmountMode.TOKEN -> tokenText
        AmountMode.FIAT -> fiatText
    }
}

/** Step 4: draft amount survives rotation/process death.
 *  Public draft only — never key material, never a quote. */
val AmountEntrySaver: androidx.compose.runtime.saveable.Saver<AmountEntryState, Any> =
    androidx.compose.runtime.saveable.listSaver<AmountEntryState, String>(
        save = { listOf(it.tokenText, it.fiatText, it.mode.name, it.authoritative.name) },
        restore = {
            AmountEntryState(
                tokenText = it[0], fiatText = it[1],
                mode = AmountMode.valueOf(it[2]),
                authoritative = AmountMode.valueOf(it[3]),
            )
        },
    )

object AmountEntryPolicy {

    /** Hard cap on either buffer (BH-107: was 24 — a stuck
     *  key built a 24-digit amount and a scientific-notation
     *  fiat line). 18 chars still covers every real amount
     *  (memecoin trillions + decimals) and bounds the fiat
     *  twin to a grouped plain figure. */
    const val MAX_CHARS = 18

    /** Estimate figures are display-only; 8 dp is plenty and the
     *  truncation is why the line carries "≈". */
    private const val ESTIMATE_SCALE = 8

    fun toggle(state: AmountEntryState, to: AmountMode): AmountEntryState =
        if (to == state.mode) state else state.copy(mode = to)

    /**
     * Applies one keypad press to the displayed mode. A press in
     * the non-authoritative mode first clears that mode's buffer
     * and claims authority — the stale buffer (an old entry in
     * the other denomination) is never edited in place.
     */
    private fun beginEdit(state: AmountEntryState): AmountEntryState =
        if (state.mode == state.authoritative) {
            state
        } else {
            state.copy(
                tokenText = if (state.mode == AmountMode.TOKEN) "" else state.tokenText,
                fiatText = if (state.mode == AmountMode.FIAT) "" else state.fiatText,
                authoritative = state.mode,
            )
        }

    private fun withBuffer(state: AmountEntryState, text: String): AmountEntryState =
        when (state.mode) {
            AmountMode.TOKEN -> state.copy(tokenText = text)
            AmountMode.FIAT -> state.copy(fiatText = text)
        }

    fun pressDigit(state: AmountEntryState, digit: Char): AmountEntryState {
        require(digit in '0'..'9') { "not a digit: $digit" }
        val s = beginEdit(state)
        val current = s.buffer(s.mode)
        val next = when {
            current.length >= MAX_CHARS -> current
            // No leading-zero pile-up: "0" + digit replaces the
            // zero ("0","0" stays "0"; "0","5" becomes "5").
            current == "0" -> digit.toString()
            else -> current + digit
        }
        return withBuffer(s, next)
    }

    fun pressDot(state: AmountEntryState): AmountEntryState {
        val s = beginEdit(state)
        val current = s.buffer(s.mode)
        val next = when {
            current.contains('.') -> current
            current.isEmpty() -> "0."
            current.length >= MAX_CHARS -> current
            else -> current + "."
        }
        return withBuffer(s, next)
    }

    fun backspace(state: AmountEntryState): AmountEntryState {
        // DEEP-LEVEL F-03: a backspace in the NON-authoritative
        // mode is a no-op, never an edit. That mode's buffer is
        // not the entry — the screen shows a derived estimate
        // of the authoritative buffer — so there is nothing of
        // the user's to delete there. Running beginEdit here
        // would transfer authority to the (empty) derived
        // buffer and silently discard the typed entry in the
        // other denomination; submission would then read the
        // empty buffer and fail safe to null, but the entry
        // would be gone. Digit and dot presses keep the
        // documented start-fresh behaviour: they carry a new
        // character to enter, a backspace carries none. Once a
        // digit/dot press HAS claimed authority for the
        // displayed mode, backspace edits that fresh entry
        // ordinarily (mode == authoritative below).
        if (state.mode != state.authoritative) return state
        val current = state.buffer(state.mode)
        return withBuffer(state, current.dropLast(1))
    }

    /**
     * The one decimal-separator grammar for typed amounts:
     * a comma is a decimal separator, exactly like a dot
     * ("0,5" is 0.5, "1,5" is 1.5 — never 5 or 15 from a
     * stripped comma). The first separator is the decimal
     * point and later separators are dropped ("1,2,3" and
     * "1.2.3" both read 1.23), with one exception for a
     * pasted grouped figure carrying BOTH separators in
     * valid grouping shape: the last separator is then the
     * decimal point and the other groups thousands
     * ("1,234.56" and "1.234,56" both read 1234.56). The
     * result is digits with at most one dot; every other
     * character is dropped. Callers that must truncate at
     * wrong-type input instead (Batch Send) cut the raw
     * text first, then pass the kept prefix here.
     */
    fun normalizeDecimalSeparators(raw: String): String {
        val text = raw.filter { it in '0'..'9' || it == '.' || it == ',' }
        val lastDot = text.lastIndexOf('.')
        val lastComma = text.lastIndexOf(',')
        if (lastDot >= 0 && lastComma >= 0) {
            val decimalAt = maxOf(lastDot, lastComma)
            val grouping = if (text[decimalAt] == '.') ',' else '.'
            val groups = text.substring(0, decimalAt).split(grouping)
            val grouped = groups.size > 1 &&
                groups[0].length in 1..3 &&
                groups.all { group -> group.all { it in '0'..'9' } } &&
                groups.drop(1).all { it.length == 3 }
            if (grouped) {
                val intPart = groups.joinToString("")
                val fracPart = text.substring(decimalAt + 1)
                    .filter { it in '0'..'9' }
                return "$intPart.$fracPart"
            }
        }
        val firstSep = text.indexOfFirst { it == '.' || it == ',' }
        if (firstSep < 0) return text
        val intPart = text.substring(0, firstSep)
        val fracPart = text.substring(firstSep + 1)
            .filter { it in '0'..'9' }
        return "$intPart.$fracPart"
    }

    /**
     * nochips079: system-keyboard entry (Swap numeric pad
     * removed). Sanitises raw field text to the keypad
     * grammar — digits, one decimal separator (dot or
     * comma, see [normalizeDecimalSeparators]), [MAX_CHARS]
     * cap, no leading-zero pile-up — and makes the
     * displayed mode authoritative. Editing a derived
     * estimate edits that figure in its own denomination
     * (text-field behaviour), never a stale buffer from
     * the other mode.
     */
    fun setText(state: AmountEntryState, raw: String): AmountEntryState {
        val cleaned = normalizeDecimalSeparators(raw)
        var text = cleaned.take(MAX_CHARS)
        if (text.startsWith(".")) text = "0$text"
        // "007" -> "7", "0.5" stays, "0" stays.
        if (text.length > 1 && text[0] == '0' && text[1] != '.') {
            text = text.trimStart('0').ifEmpty { "0" }
            if (text.startsWith(".")) text = "0$text"
        }
        val claimed = state.copy(authoritative = state.mode)
        return withBuffer(claimed, text)
    }

    /** MAX lands in token mode as the authoritative entry —
     *  exactly the behaviour the old text field had. Editing
     *  afterwards is ordinary editing of that buffer. */
    fun setMax(state: AmountEntryState, tokenText: String): AmountEntryState =
        state.copy(
            tokenText = tokenText,
            mode = AmountMode.TOKEN,
            authoritative = AmountMode.TOKEN,
        )

    /** A scanned/imported amount: a token entry, authoritative. */
    fun fromTokenText(tokenText: String): AmountEntryState =
        AmountEntryState(tokenText = tokenText)

    fun reset(): AmountEntryState = AmountEntryState()

    /**
     * The fiat value of one token in the display currency:
     * usdPrice × fxRate. Null when the asset is unpriced — fiat
     * entry is then unavailable, never fabricated.
     */
    fun fiatPerToken(usdPrice: BigDecimal?, fxRate: BigDecimal): BigDecimal? =
        usdPrice?.takeIf { it.signum() > 0 }?.multiply(fxRate)?.takeIf { it.signum() > 0 }

    /** The text the hero shows for the displayed mode: the real
     *  buffer when that mode is authoritative, otherwise the
     *  derived estimate of the authoritative entry. */
    fun displayText(
        state: AmountEntryState,
        decimals: Int,
        usdPrice: BigDecimal?,
        fxRate: BigDecimal,
    ): String {
        if (state.mode == state.authoritative) return state.buffer(state.mode)
        return when (state.mode) {
            AmountMode.TOKEN -> derivedTokenText(state.fiatText, decimals, usdPrice, fxRate) ?: ""
            AmountMode.FIAT -> derivedFiatText(state.tokenText, usdPrice, fxRate) ?: ""
        }
    }

    /** The authoritative entry expressed in the other
     *  denomination: for a token entry its USD value (the caller
     *  renders it through the display-currency plumbing); for a
     *  fiat entry its token figure. Null when there is nothing
     *  honest to show (no entry, no price). */
    fun secondaryEstimate(
        state: AmountEntryState,
        decimals: Int,
        usdPrice: BigDecimal?,
        fxRate: BigDecimal,
    ): BigDecimal? {
        val price = usdPrice?.takeIf { it.signum() > 0 } ?: return null
        return when (state.authoritative) {
            AmountMode.TOKEN -> {
                val token = parseDecimal(state.tokenText) ?: return null
                token.multiply(price)
            }
            AmountMode.FIAT -> {
                if (decimals !in 0..36) return null
                val perToken = fiatPerToken(usdPrice, fxRate) ?: return null
                val fiat = parseDecimal(state.fiatText) ?: return null
                fiat.divide(perToken, decimals + 10, RoundingMode.HALF_UP)
            }
        }
    }

    /** Derived fiat estimate of a token entry, as plain text. */
    fun derivedFiatText(tokenText: String, usdPrice: BigDecimal?, fxRate: BigDecimal): String? {
        val perToken = fiatPerToken(usdPrice, fxRate) ?: return null
        val token = parseDecimal(tokenText) ?: return null
        return token.multiply(perToken)
            .setScale(2, RoundingMode.HALF_UP).toPlainString()
    }

    /** Derived token estimate of a fiat entry, as plain text. */
    fun derivedTokenText(
        fiatText: String,
        decimals: Int,
        usdPrice: BigDecimal?,
        fxRate: BigDecimal,
    ): String? {
        if (decimals !in 0..36) return null
        val perToken = fiatPerToken(usdPrice, fxRate) ?: return null
        val fiat = parseDecimal(fiatText) ?: return null
        val token = fiat.divide(perToken, decimals + 10, RoundingMode.HALF_UP)
        return token.setScale(ESTIMATE_SCALE, RoundingMode.DOWN)
            .stripTrailingZeros().toPlainString()
    }

    /**
     * The exact base units this entry will send, from the
     * authoritative buffer. Null when the entry is not a valid
     * amount (the form's existing error copy handles that).
     */
    fun submissionRaw(
        state: AmountEntryState,
        decimals: Int,
        usdPrice: BigDecimal?,
        fxRate: BigDecimal,
    ): BigInteger? {
        return when (state.authoritative) {
            AmountMode.TOKEN -> parseAmount(state.tokenText, decimals)
            AmountMode.FIAT -> {
                if (decimals !in 0..36) return null
                val perToken = fiatPerToken(usdPrice, fxRate) ?: return null
                val fiat = parseDecimal(state.fiatText) ?: return null
                if (fiat.signum() < 0) return null
                val token = fiat.divide(perToken, decimals + 10, RoundingMode.HALF_UP)
                token.movePointRight(decimals)
                    .setScale(0, RoundingMode.HALF_UP)
                    .toBigInteger()
            }
        }
    }

    /** The authoritative entry as a token figure — what the
     *  review will name. Used where a caller needs the token
     *  text of a fiat entry before submission. */
    fun authoritativeTokenText(
        state: AmountEntryState,
        decimals: Int,
        usdPrice: BigDecimal?,
        fxRate: BigDecimal,
    ): String? = when (state.authoritative) {
        AmountMode.TOKEN -> state.tokenText
        AmountMode.FIAT -> derivedTokenText(state.fiatText, decimals, usdPrice, fxRate)
    }

    private fun parseDecimal(text: String): BigDecimal? =
        // RETEST10H: plain decimal only — a restored/pasted
        // buffer must not smuggle scientific notation past
        // the keypad's digit/dot grammar.
        com.chameleonsi.wallet.qr.PlainDecimal.parse(text)
}
