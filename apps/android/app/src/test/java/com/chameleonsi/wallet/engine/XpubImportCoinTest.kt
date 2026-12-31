package com.chameleonsi.wallet.engine

import org.junit.Assert.assertTrue
import org.junit.Test

class XpubImportCoinTest {
    private val xpub =
        "xpub6DCVMGrdqkJkrRautCvc1Jqpv4hfbyPtSMpZ5KnYDeyggbX3sgFQTT3wjEqF1RtCMazBPhe7gaWYLgEn6qPLhCUddfndnu8Yq6Y3HygJmeu"

    private fun reason(input: String) =
        (XpubImport.parse(input) as XpubImport.Result.Fail).reason

    @Test
    fun bitcoinOnlyPrefixesAreRefused() {
        for (prefix in listOf("ypub", "zpub", "upub", "vpub")) {
            assertTrue(reason(prefix + xpub.drop(4)).contains("Bitcoin key"))
        }
    }

    @Test
    fun nonEthereumCoinTypeIsRefused() {
        for (path in listOf("84'/0'/0'", "44h/0h/0h", "44'/61'/0'")) {
            assertTrue(reason("[aabbccdd/$path]$xpub").contains("coin type 60"))
        }
    }

    @Test
    fun ethereumKeyIsStillAccepted() {
        assertTrue(XpubImport.parse(xpub) is XpubImport.Result.Ok)
        assertTrue(XpubImport.parse("[aabbccdd/44h/60h/0h]$xpub") is XpubImport.Result.Ok)
    }
}
