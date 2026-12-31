package com.chameleonsi.wallet
import com.chameleonsi.wallet.market.MarketService
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class Research060Test {
 @Test fun gtInfoIdentityMismatchRejected() {
  val root=Json.parseToJsonElement("""{"data":{"id":"eth_0xabc","attributes":{"address":"0xabc","description":"x","twitter_handle":"bad/handle"}}}""")
  assertTrue(MarketService.parseGtTokenInfo(root,"eth","0xdef").isEmpty)
  val ok=MarketService.parseGtTokenInfo(root,"eth","0xABC")
  assertEquals("x",ok.description); assertTrue(ok.links.isEmpty())
 }
 @Test fun sourcePins() {
  fun src(p:String)=File("src/main/java/com/chameleonsi/wallet/$p").readText()
  assertTrue(src("ui/screens/Send.kt").contains("enteredAmount"))
  assertTrue(src("ui/screens/Send.kt").contains("send-name-state"))
  assertTrue(src("ui/WalletViewModel.kt").contains("unhideHomeRow(\"evm:"))
  assertTrue(src("market/MarketService.kt").contains("maxByOrNull { it.length }"))
  assertTrue(src("ui/screens/GlobalSearch.kt").contains("TokenIconWithBadge")) // 0.10.62 chain badge
  assertTrue(src("ui/screens/AddToken.kt").contains("TokenIconWithBadge"))
 }
}
