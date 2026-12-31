package com.chameleonsi.wallet.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Token-2022 persistence (Room v9 -> v10): custom_tokens
 * gains the nullable tokenProgram column. A genuine v9 file
 * (v9 DDL verbatim: the v8 set with history_entries
 * .timestampMillis nullable) carrying one SPL custom and
 * one EVM custom opens under the production builder —
 * MIGRATION_9_10 runs, Room validates the v10 schema
 * itself, both rows survive with NULL (pre-v10 SPL rows
 * read back as classic), and a Token-2022 program then
 * round-trips through the DAO.
 */
@RunWith(RobolectricTestRunner::class)
class CustomTokenProgramMigrationTest {

    private val dbName = "custom-token-program-migration-test.db"

    private val v9Ddl = listOf(
        "CREATE TABLE IF NOT EXISTS `balances` (`chainId` INTEGER NOT NULL, `account` TEXT NOT NULL, `tokenContract` TEXT NOT NULL, `symbol` TEXT NOT NULL, `decimals` INTEGER NOT NULL, `balanceRaw` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`chainId`, `account`, `tokenContract`))",
        "CREATE TABLE IF NOT EXISTS `custom_tokens` (`chainId` INTEGER NOT NULL, `contract` TEXT NOT NULL, `symbol` TEXT NOT NULL, `name` TEXT NOT NULL, `decimals` INTEGER NOT NULL, `addedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`chainId`, `contract`))",
        "CREATE TABLE IF NOT EXISTS `history_entries` (`chainId` INTEGER NOT NULL, `account` TEXT NOT NULL, `entryKey` TEXT NOT NULL, `hash` TEXT NOT NULL, `timestampMillis` INTEGER, `fromAddr` TEXT NOT NULL, `toAddr` TEXT, `valueRaw` TEXT NOT NULL, `feeWei` TEXT, `status` TEXT NOT NULL, `method` TEXT, `kind` TEXT NOT NULL, `tokenContract` TEXT, `tokenSymbol` TEXT, `tokenDecimals` INTEGER, PRIMARY KEY(`chainId`, `account`, `entryKey`))",
        "CREATE TABLE IF NOT EXISTS `prices` (`chainId` INTEGER NOT NULL, `contract` TEXT NOT NULL, `usdPrice` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`chainId`, `contract`))",
        "CREATE TABLE IF NOT EXISTS `portfolio_snapshots` (`account` TEXT NOT NULL, `accountIndex` INTEGER NOT NULL, `timestampMillis` INTEGER NOT NULL, `totalUsd` TEXT NOT NULL, PRIMARY KEY(`account`, `timestampMillis`))",
        "CREATE TABLE IF NOT EXISTS `tx_notes` (`account` TEXT NOT NULL, `chainId` INTEGER NOT NULL, `txHash` TEXT NOT NULL, `note` TEXT NOT NULL, `category` TEXT NOT NULL, `updatedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`account`, `chainId`, `txHash`))",
        "CREATE TABLE IF NOT EXISTS `contacts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `note` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `contact_addresses` (`contactId` INTEGER NOT NULL, `address` TEXT NOT NULL, `chainId` INTEGER, PRIMARY KEY(`contactId`, `address`))",
        "CREATE TABLE IF NOT EXISTS `accounting_events` (`account` TEXT NOT NULL, `family` TEXT NOT NULL, `chainId` INTEGER NOT NULL, `txHash` TEXT NOT NULL, `legIndex` INTEGER NOT NULL, `timestampMillis` INTEGER NOT NULL, `kind` TEXT NOT NULL, `assetKey` TEXT NOT NULL, `amountRaw` TEXT NOT NULL, `unitPriceUsd` TEXT, `priceTier` TEXT NOT NULL, `provenance` TEXT NOT NULL, `feeAssetKey` TEXT, `feeAmountRaw` TEXT, `feeUsd` TEXT, PRIMARY KEY(`account`, `chainId`, `txHash`, `legIndex`, `kind`))",
        "CREATE TABLE IF NOT EXISTS `cost_lots` (`account` TEXT NOT NULL, `assetKey` TEXT NOT NULL, `acquiredEventKey` TEXT NOT NULL, `acquiredAtMillis` INTEGER NOT NULL, `amountRaw` TEXT NOT NULL, `unitCostUsd` TEXT, `priceTier` TEXT NOT NULL, PRIMARY KEY(`account`, `assetKey`, `acquiredEventKey`))",
        "CREATE TABLE IF NOT EXISTS `cost_matches` (`account` TEXT NOT NULL, `assetKey` TEXT NOT NULL, `disposalEventKey` TEXT NOT NULL, `lotEventKey` TEXT NOT NULL, `amountRaw` TEXT NOT NULL, `realisedGainUsd` TEXT, PRIMARY KEY(`account`, `assetKey`, `disposalEventKey`, `lotEventKey`))",
    )

    @Test
    fun v9CustomTokensMigrateWithNullProgramAnd2022RoundTrips() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        RoomMigrationHarness.createLegacy(context, dbName, 9, v9Ddl) { raw ->
            raw.execSQL(
                "INSERT INTO custom_tokens VALUES " +
                    "(-2, '62SB6LkPZ4F5rvKvxvJURcRiQZ4BVwnfQKDK8qBpump', " +
                    "'PUMP', 'Pump Community', 6, 1700000000000)",
            )
            raw.execSQL(
                "INSERT INTO custom_tokens VALUES " +
                    "(1, '0xa0b86991c6218b36c1d19d4a2e9eb0ce3606eb48', " +
                    "'USDC', 'USD Coin', 6, 1700000000000)",
            )
        }

        val db = RoomMigrationHarness.openProduction(context, dbName)
        runBlocking {
            val rows = db.customTokenDao().all()
            assertEquals(2, rows.size)
            // Pre-v10 rows: NULL program, identity untouched.
            assertNull(rows.first { it.chainId == -2L }.tokenProgram)
            assertNull(rows.first { it.chainId == 1L }.tokenProgram)
            assertEquals(
                "62SB6LkPZ4F5rvKvxvJURcRiQZ4BVwnfQKDK8qBpump",
                rows.first { it.chainId == -2L }.contract,
            )

            // The v10 column round-trips Token-2022.
            db.customTokenDao().upsert(
                CustomTokenEntity(
                    chainId = -2L,
                    contract = "62SB6LkPZ4F5rvKvxvJURcRiQZ4BVwnfQKDK8qBpump",
                    symbol = "PUMP",
                    name = "Pump Community",
                    decimals = 6,
                    addedAtMillis = 1700000000001L,
                    tokenProgram =
                        com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_2022_B58,
                ),
            )
            assertEquals(
                com.chameleonsi.wallet.nonevm.SolanaPrograms.TOKEN_2022_B58,
                db.customTokenDao().all()
                    .first { it.chainId == -2L }.tokenProgram,
            )
        }
        db.close()
        context.deleteDatabase(dbName)
    }
}
