package com.chameleonsi.wallet.engine

import java.text.Normalizer

/**
 * BIP-39 requires the extra word (passphrase) in Unicode NFKD form.
 * Earlier Android versions passed it to the key library as typed, so a
 * composed non-ASCII word opened non-standard addresses.
 *
 * The form is chosen once, when the wallet is stored. Derivation uses
 * the stored text unchanged, so an existing wallet keeps its addresses.
 */
object PassphraseForm {
    fun standard(passphrase: String): String =
        Normalizer.normalize(passphrase, Normalizer.Form.NFKD)

    /** True when the two forms derive different wallets. */
    fun differs(passphrase: String): Boolean = standard(passphrase) != passphrase

    /** [olderAndroid] keeps the text as typed, to restore an old wallet. */
    fun forStorage(typed: String, olderAndroid: Boolean): String =
        if (olderAndroid) typed else standard(typed)
}
