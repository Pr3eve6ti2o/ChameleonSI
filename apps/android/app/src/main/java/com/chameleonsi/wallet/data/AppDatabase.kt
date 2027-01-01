package com.chameleonsi.wallet.data

import androidx.room.Database
import androidx.room.RoomDatabase

// DEEP-FIX (DL-116): split out of BalanceStore.kt — contents identical, same package.
@Database(
    entities = [BalanceEntity::class, CustomTokenEntity::class, HistoryEntity::class, PriceEntity::class, PortfolioSnapshotEntity::class, TxNoteEntity::class, ContactEntity::class, ContactAddressEntity::class, AccountingEventEntity::class, CostLotEntity::class, CostMatchEntity::class, SplSendJournalEntity::class],
    version = 11,
    // JOB5-PRACTICES #34: schemas are exported to app/schemas (the
    // room.schemaLocation KSP arg in app/build.gradle.kts) so
    // migrations 1->10 can be test-verified against real old-version
    // databases. The JSON is generated at build time, never edited
    // by hand.
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun balanceDao(): BalanceDao
    abstract fun customTokenDao(): CustomTokenDao
    abstract fun historyDao(): HistoryDao
    abstract fun priceDao(): PriceDao
    abstract fun portfolioSnapshotDao(): PortfolioSnapshotDao
    abstract fun txNoteDao(): TxNoteDao
    abstract fun contactDao(): ContactDao
    abstract fun accountingDao(): AccountingDao
    abstract fun splSendJournalDao(): SplSendJournalDao

    companion object {
        const val NAME = "chameleonsi-wallet.db"

        // Pre-rebrand database filename. The package rename
        // makes this a new install (no data carries over), but
        // if app data ever arrives with the legacy file —
        // same-package restore, manual copy — it is moved to
        // the current name instead of being orphaned beside a
        // fresh empty database.
        const val LEGACY_NAME = "chameleonkit-wallet.db"

        /**
         * Moves a legacy-named database (with its -wal/-shm/
         * -journal sidecars) to [NAME] when the current file
         * does not exist yet. No-op otherwise; never deletes
         * or overwrites an existing current database.
         */
        fun migrateLegacyDatabaseFile(context: android.content.Context) {
            val current = context.getDatabasePath(NAME)
            if (current.exists()) return
            val legacy = context.getDatabasePath(LEGACY_NAME)
            if (!legacy.exists()) return
            current.parentFile?.mkdirs()
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                val from = java.io.File(legacy.path + suffix)
                if (from.exists()) {
                    runCatching { from.renameTo(java.io.File(current.path + suffix)) }
                }
            }
        }
    }
}
