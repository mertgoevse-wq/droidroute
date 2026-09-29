package com.droidroute.store

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * DAO for QuotaLedgerEntity.
 * Provides CRUD operations and queries for quota ledger management.
 */
@Dao
interface QuotaLedgerDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(ledger: QuotaLedgerEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(ledgers: List<QuotaLedgerEntity>): List<Long>

    @Update
    suspend fun update(ledger: QuotaLedgerEntity): Int

    @Delete
    suspend fun delete(ledger: QuotaLedgerEntity): Int

    @Query("DELETE FROM quota_ledgers WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM quota_ledgers WHERE providerId = :providerId")
    suspend fun deleteByProviderId(providerId: String): Int

    @Query("SELECT * FROM quota_ledgers WHERE id = :id")
    suspend fun getById(id: Long): QuotaLedgerEntity?

    @Query("SELECT * FROM quota_ledgers WHERE providerId = :providerId AND windowStart = :windowStart")
    suspend fun getByProviderAndWindow(providerId: String, windowStart: Long): QuotaLedgerEntity?

    @Query("SELECT * FROM quota_ledgers WHERE providerId = :providerId AND windowStart <= :now AND windowEnd > :now")
    suspend fun getCurrentWindow(providerId: String, now: Long): QuotaLedgerEntity?

    @Query("SELECT * FROM quota_ledgers WHERE providerId = :providerId ORDER BY windowStart DESC")
    suspend fun getByProvider(providerId: String): List<QuotaLedgerEntity>

    @Query("SELECT * FROM quota_ledgers WHERE windowStart >= :startMs ORDER BY windowStart ASC")
    suspend fun getSince(startMs: Long): List<QuotaLedgerEntity>

    @Query("SELECT * FROM quota_ledgers ORDER BY windowStart DESC LIMIT :limit")
    suspend fun getAll(limit: Int = 100): List<QuotaLedgerEntity>

    @Query("SELECT * FROM quota_ledgers WHERE providerId = :providerId AND windowStart = :windowStart")
    fun getByProviderAndWindowFlow(providerId: String, windowStart: Long): Flow<QuotaLedgerEntity?>

    @Transaction
    suspend fun incrementUsage(
        providerId: String,
        windowStart: Long,
        windowEnd: Long,
        requestsDelta: Int = 1,
        tokensDelta: Long = 0
    ): QuotaLedgerEntity {
        val existing = getByProviderAndWindow(providerId, windowStart)
        val now = System.currentTimeMillis()

        val updated = existing?.copy(
            requestsUsed = existing.requestsUsed + requestsDelta,
            tokensUsed = existing.tokensUsed + tokensDelta,
            updatedAtMs = now
        ) ?: QuotaLedgerEntity(
            providerId = providerId,
            windowStart = windowStart,
            windowEnd = windowEnd,
            requestsUsed = requestsDelta,
            tokensUsed = tokensDelta,
            createdAtMs = now,
            updatedAtMs = now
        )

        if (existing != null) {
            update(updated)
        } else {
            insert(updated)
        }
        return updated
    }

    @Query("SELECT COUNT(*) FROM quota_ledgers WHERE providerId = :providerId")
    suspend fun countByProvider(providerId: String): Int
}