package com.smartinvest.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.smartinvest.data.local.AppDatabase
import com.smartinvest.data.local.dao.BankDao
import com.smartinvest.data.local.dao.BrokerMovementDao
import com.smartinvest.data.local.dao.FxRateDao
import com.smartinvest.data.local.dao.InstrumentQuoteDao
import com.smartinvest.data.local.dao.ManualPositionDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "smartinvest.db")
            .addMigrations(
                MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5,
                MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9,
                MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13,
                MIGRATION_13_14, MIGRATION_14_15,
            )
            .fallbackToDestructiveMigrationOnDowngrade()
            .build()

    @Provides fun brokerMovementDao(db: AppDatabase): BrokerMovementDao = db.brokerMovementDao()
    @Provides fun fxRateDao(db: AppDatabase): FxRateDao = db.fxRateDao()
    @Provides fun instrumentQuoteDao(db: AppDatabase): InstrumentQuoteDao = db.instrumentQuoteDao()
    @Provides fun manualPositionDao(db: AppDatabase): ManualPositionDao = db.manualPositionDao()
    @Provides fun bankDao(db: AppDatabase): BankDao = db.bankDao()

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE `holdings` ADD COLUMN `marketKey` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `holdings` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'MANUAL'")
            db.execSQL("ALTER TABLE `holdings` ADD COLUMN `quantity` REAL NOT NULL DEFAULT 0.0")
            db.execSQL("ALTER TABLE `holdings` ADD COLUMN `quoteUnit` TEXT NOT NULL DEFAULT 'PER_UNIT'")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `instrument_quotes` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `marketKey` TEXT NOT NULL,
                    `symbol` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `price` REAL NOT NULL,
                    `currency` TEXT NOT NULL,
                    `quoteUnit` TEXT NOT NULL,
                    `dateEpochDay` INTEGER NOT NULL,
                    `fetchedAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_instrument_quotes_marketKey_dateEpochDay` " +
                    "ON `instrument_quotes` (`marketKey`, `dateEpochDay`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_instrument_quotes_marketKey` " +
                    "ON `instrument_quotes` (`marketKey`)",
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) = Unit
    }

    val MIGRATION_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            val dropTables = listOf(
                "wallets",
                "holdings",
                "holding_movements",
                "portfolio_snapshots",
                "rate_history",
                "salary_plans",
                "alerts",
                "members",
                "categories",
                "credit_cards",
                "expenses",
                "installments",
                "fund_movements",
                "settlements",
            )
            dropTables.forEach { table ->
                db.execSQL("DROP TABLE IF EXISTS `$table`")
            }

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `broker_movements` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `fingerprint` TEXT NOT NULL,
                    `symbol` TEXT NOT NULL,
                    `speciesName` TEXT NOT NULL,
                    `dateEpochDay` INTEGER NOT NULL,
                    `operationCode` TEXT NOT NULL,
                    `signedAmountCents` INTEGER NOT NULL,
                    `quantity` REAL,
                    `price` REAL,
                    `currency` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `fileName` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_broker_movements_fingerprint` " +
                    "ON `broker_movements` (`fingerprint`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_broker_movements_symbol` " +
                    "ON `broker_movements` (`symbol`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_broker_movements_dateEpochDay` " +
                    "ON `broker_movements` (`dateEpochDay`)",
            )
        }
    }

    val MIGRATION_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `manual_positions` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `symbol` TEXT NOT NULL,
                    `name` TEXT NOT NULL,
                    `assetType` TEXT NOT NULL,
                    `currency` TEXT NOT NULL,
                    `quoteUnit` TEXT NOT NULL,
                    `marketKey` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `investedAmountCents` INTEGER NOT NULL,
                    `investedCurrency` TEXT NOT NULL,
                    `entryPrice` REAL NOT NULL,
                    `entryDateEpochDay` INTEGER NOT NULL,
                    `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_manual_positions_symbol` " +
                    "ON `manual_positions` (`symbol`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_manual_positions_marketKey` " +
                    "ON `manual_positions` (`marketKey`)",
            )
        }
    }

    val MIGRATION_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `bank_movements` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `fingerprint` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `accountLabel` TEXT NOT NULL,
                    `dateEpochDay` INTEGER NOT NULL,
                    `description` TEXT NOT NULL,
                    `detail` TEXT NOT NULL,
                    `amountCents` INTEGER NOT NULL,
                    `currency` TEXT NOT NULL,
                    `category` TEXT NOT NULL,
                    `fileName` TEXT NOT NULL,
                    `createdAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_bank_movements_fingerprint` " +
                    "ON `bank_movements` (`fingerprint`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_bank_movements_dateEpochDay` " +
                    "ON `bank_movements` (`dateEpochDay`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_bank_movements_category` " +
                    "ON `bank_movements` (`category`)",
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `bank_statements` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `fingerprint` TEXT NOT NULL,
                    `source` TEXT NOT NULL,
                    `accountLabel` TEXT NOT NULL,
                    `periodStartEpochDay` INTEGER NOT NULL,
                    `periodEndEpochDay` INTEGER NOT NULL,
                    `fileName` TEXT NOT NULL,
                    `movementCount` INTEGER NOT NULL,
                    `importedAt` INTEGER NOT NULL
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_bank_statements_fingerprint` " +
                    "ON `bank_statements` (`fingerprint`)",
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_bank_statements_periodStartEpochDay` " +
                    "ON `bank_statements` (`periodStartEpochDay`)",
            )
        }
    }
}
