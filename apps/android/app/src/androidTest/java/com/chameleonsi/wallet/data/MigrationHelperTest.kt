package com.chameleonsi.wallet.data

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * PRACTICES #34 (RECHECK F5): MigrationTestHelper wired.
 * Only 9.json was exported before v10 (exportSchema was off
 * for v1..v8, so no historical schema files exist for the
 * helper to arbitrate those steps — RoomMigrationHarness in
 * the unit tree is that arbitration). From v9 on, every
 * version exports its schema and this helper is the gate:
 * creating the current version and validating migrations
 * into it must pass against the checked-in schema.
 */
@RunWith(AndroidJUnit4::class)
class MigrationHelperTest {

    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        AppDatabase::class.java,
        emptyList(),
        FrameworkSQLiteOpenHelperFactory(),
    )

    @Test
    fun createCurrentVersionFromExportedSchema() {
        val db = helper.createDatabase(TEST_DB, 10)
        val cursor = db.query(
            "SELECT name FROM sqlite_master WHERE type='table'",
        )
        val tables = mutableSetOf<String>()
        cursor.use {
            while (it.moveToNext()) tables += it.getString(0)
        }
        assertTrue("balances missing: $tables", "balances" in tables)
        assertTrue("history_entries missing: $tables", "history_entries" in tables)
        assertTrue("contacts missing: $tables", "contacts" in tables)
        db.close()
    }

    @Test
    fun migrateCurrentToCurrentValidates() {
        helper.createDatabase(TEST_DB, 10).close()
        val db = helper.runMigrationsAndValidate(
            TEST_DB, 10, true, *ALL_MIGRATIONS,
        )
        db.close()
    }

    @Test
    fun migrate9To10Validates() {
        // A genuine v9 database (9.json) with an SPL custom
        // row: MIGRATION_9_10 adds tokenProgram, Room
        // validates the v10 schema, the row survives with
        // NULL (pre-v10 = classic on read).
        val created = helper.createDatabase(TEST_DB, 9)
        created.execSQL(
            "INSERT INTO custom_tokens VALUES (-2, 'Mint111', 'ABC', 'Abc', 6, 1)",
        )
        created.close()
        val db = helper.runMigrationsAndValidate(
            TEST_DB, 10, true, *ALL_MIGRATIONS,
        )
        val cursor = db.query(
            "SELECT tokenProgram FROM custom_tokens WHERE chainId = -2",
        )
        cursor.use {
            assertTrue(it.moveToFirst())
            assertTrue(it.isNull(0))
        }
        db.close()
    }

    private companion object {
        const val TEST_DB = "migration-helper-test.db"
    }
}
