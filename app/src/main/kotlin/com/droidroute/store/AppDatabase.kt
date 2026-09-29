package com.droidroute.store

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Room database for DroidRoute.
 *
 * Schema version 1: Initial schema with no migrations.
 * Every schema change MUST have a corresponding migration added.
 *
 * Entities:
 * - ProviderEntity: Provider configurations
 * - KeyEntity: API keys with usage tracking
 * - QuotaLedgerEntity: Time-windowed quota tracking
 * - UsageRecordEntity: Request/response logging
 * - RoutingAliasEntity: Model routing aliases
 *
 * DAOs:
 * - ProviderDao
 * - KeyDao
 * - QuotaLedgerDao
 * - UsageRecordDao
 * - RoutingAliasDao
 */
@Database(
    entities = [
        ProviderEntity::class,
        KeyEntity::class,
        QuotaLedgerEntity::class,
        UsageRecordEntity::class,
        RoutingAliasEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun keyDao(): KeyDao
    abstract fun quotaLedgerDao(): QuotaLedgerDao
    abstract fun usageRecordDao(): UsageRecordDao
    abstract fun routingAliasDao(): RoutingAliasDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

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
                    .fallbackToDestructiveMigration() // Version 1: no migrations yet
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