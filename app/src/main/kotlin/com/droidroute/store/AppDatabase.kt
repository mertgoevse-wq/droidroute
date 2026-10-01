package com.droidroute.store

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Room database for DroidRoute.
 *
 * Schema version 2: adds `client_keys` (T-016).
 * Every schema change MUST have a corresponding migration added.
 *
 * Entities:
 * - ProviderEntity: Provider configurations
 * - KeyEntity: API keys with usage tracking
 * - QuotaLedgerEntity: Time-windowed quota tracking
 * - UsageRecordEntity: Request/response logging
 * - RoutingAliasEntity: Model routing aliases
 * - ClientKeyEntity: credentials DroidRoute issues to clients
 *
 * DAOs:
 * - ProviderDao
 * - KeyDao
 * - QuotaLedgerDao
 * - UsageRecordDao
 * - RoutingAliasDao
 * - ClientKeyDao
 */
@Database(
    entities = [
        ProviderEntity::class,
        KeyEntity::class,
        QuotaLedgerEntity::class,
        UsageRecordEntity::class,
        RoutingAliasEntity::class,
        ClientKeyEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun keyDao(): KeyDao
    abstract fun quotaLedgerDao(): QuotaLedgerDao
    abstract fun usageRecordDao(): UsageRecordDao
    abstract fun routingAliasDao(): RoutingAliasDao
    abstract fun clientKeyDao(): ClientKeyDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /**
         * 1 → 2 adds `client_keys` and touches nothing else.
         *
         * The builder below keeps `fallbackToDestructiveMigration()` as a
         * backstop for a future version that forgets one, but this migration is
         * here so that path is never taken for 2: dropping the table would
         * delete the owner's provider keys and their usage history along with
         * the new column-less table that was actually being added.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `client_keys` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `saltBase64` TEXT NOT NULL,
                        `hashBase64` TEXT NOT NULL,
                        `maskedValue` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `lastUsedAtMs` INTEGER,
                        `revokedAtMs` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_client_keys_name` ON `client_keys` (`name`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_client_keys_revokedAtMs` ON `client_keys` (`revokedAtMs`)",
                )
            }
        }

        /**
         * Get the database instance.
         * Uses allowMainThreadQueries for testing; production should use coroutines.
         */
        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "droidroute.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .fallbackToDestructiveMigration()
                    .build()
                INSTANCE = instance
                instance
            }
        }

        /**
         * Get in-memory database instance for testing.
         */
        fun getTestInstance(context: Context): AppDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                AppDatabase::class.java
            )
                .allowMainThreadQueries()
                .build()
        }

        /**
         * Clear the singleton instance (for testing).
         */
        fun clearInstance() {
            INSTANCE?.close()
            INSTANCE = null
        }
    }
}