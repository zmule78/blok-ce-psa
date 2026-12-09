package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SystemSettingsEntity::class,
        ResidentEntity::class,
        PaymentEntity::class,
        DuesEntity::class,
        AnnouncementEntity::class,
        MonthlySummaryEntity::class,
        PendingPaymentEntity::class,
        DanaLiveEventEntity::class,
        ManagedAccountEntity::class,
        FinanceEntryEntity::class,
        BudgetPlanEntity::class,
        GlobalKasSummaryEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun blokCeDao(): BlokCeDao
    abstract fun residentDao(): ResidentDao
    abstract fun duesDao(): DuesDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_residents_userId` ON `residents` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_residents_house` ON `residents` (`house`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_userId` ON `payments` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_month` ON `payments` (`month`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payments_month_status` ON `payments` (`month`, `status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pending_payments_userId` ON `pending_payments` (`userId`)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `managed_accounts` (
                        `accountId` TEXT NOT NULL,
                        `username` TEXT NOT NULL,
                        `passwordSalt` TEXT NOT NULL,
                        `passwordHash` TEXT NOT NULL,
                        `active` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `house` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `role` TEXT NOT NULL,
                        `roleLabel` TEXT NOT NULL,
                        `hidmatEnabled` INTEGER NOT NULL,
                        `registeredEmail` TEXT NOT NULL,
                        `emailActivated` INTEGER NOT NULL,
                        `boundGoogleUid` TEXT NOT NULL,
                        `createdByUid` TEXT NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`accountId`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_accounts_username` ON `managed_accounts` (`username`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_accounts_boundGoogleUid` ON `managed_accounts` (`boundGoogleUid`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_managed_accounts_registeredEmail` ON `managed_accounts` (`registeredEmail`)")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `dues` (
                        `id` TEXT NOT NULL,
                        `userId` TEXT NOT NULL,
                        `month` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `amount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `dateLabel` TEXT NOT NULL,
                        `method` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `receiptImageUrl` TEXT NOT NULL,
                        `receiptOcrText` TEXT NOT NULL,
                        `syncStatus` TEXT NOT NULL,
                        `lastSyncedAtMillis` INTEGER NOT NULL,
                        `localUpdatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dues_userId` ON `dues` (`userId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dues_month` ON `dues` (`month`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dues_month_status` ON `dues` (`month`, `status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_dues_syncStatus` ON `dues` (`syncStatus`)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `kasSystemTitle` TEXT NOT NULL DEFAULT 'Sistem Kas Blok CE PSA'"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `kasSystemNote` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `kasSystemUpdatedBy` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `kasSystemUpdatedLabel` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `deadlineReminderEnabled` INTEGER NOT NULL DEFAULT 1"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `deadlineReminderDay` INTEGER NOT NULL DEFAULT 10"
                )
                db.execSQL(
                    "ALTER TABLE `managed_accounts` ADD COLUMN `pendingProfileSync` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `finance_entries` (
                        `id` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `amount` INTEGER NOT NULL,
                        `month` TEXT NOT NULL,
                        `dateLabel` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdByUid` TEXT NOT NULL,
                        `createdByName` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_finance_entries_month` ON `finance_entries` (`month`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_finance_entries_kind` ON `finance_entries` (`kind`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `budget_plans` (
                        `id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `month` TEXT NOT NULL,
                        `plannedAmount` INTEGER NOT NULL,
                        `realizedAmount` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `createdByUid` TEXT NOT NULL,
                        `updatedByName` TEXT NOT NULL,
                        `createdAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_plans_month` ON `budget_plans` (`month`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_budget_plans_status` ON `budget_plans` (`status`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `global_kas_summary` (
                        `id` TEXT NOT NULL,
                        `allTimePaidIuran` INTEGER NOT NULL,
                        `allTimePaidHidmat` INTEGER NOT NULL,
                        `allTimePaidTotal` INTEGER NOT NULL,
                        `paidByMonthEncoded` TEXT NOT NULL,
                        `updatedByName` TEXT NOT NULL,
                        `syncedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `tariffEffectiveMonth` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `previousIuranAmount` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `system_settings` ADD COLUMN `previousHidmatAmount` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "blok_ce_psa_cache.db"
                )
                    .addMigrations(MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
