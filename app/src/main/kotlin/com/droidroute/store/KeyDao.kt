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
 * DAO for KeyEntity.
 * Provides CRUD operations and queries for key management.
 */
@Dao
interface KeyDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(key: KeyEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(keys: List<KeyEntity>): List<Long>

    @Update
    suspend fun update(key: KeyEntity): Int

    @Delete
    suspend fun delete(key: KeyEntity): Int

    @Query("DELETE FROM keys WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("DELETE FROM keys WHERE providerId = :providerId")
    suspend fun deleteByProviderId(providerId: String): Int

    @Query("SELECT * FROM keys WHERE id = :id")
    suspend fun getById(id: String): KeyEntity?

    @Query("SELECT * FROM keys WHERE providerId = :providerId AND isActive = 1 ORDER BY lastUsedMs ASC")
    suspend fun getActiveByProvider(providerId: String): List<KeyEntity>

    @Query("SELECT * FROM keys WHERE providerId = :providerId ORDER BY createdAtMs DESC")
    suspend fun getByProvider(providerId: String): List<KeyEntity>

    @Query("SELECT * FROM keys WHERE isActive = 1 ORDER BY lastUsedMs ASC")
    suspend fun getAllActive(): List<KeyEntity>

    @Query("SELECT * FROM keys ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<KeyEntity>

    @Query("SELECT * FROM keys WHERE id = :id")
    fun getByIdFlow(id: String): Flow<KeyEntity?>

    @Query("SELECT * FROM keys WHERE providerId = :providerId AND isActive = 1 ORDER BY lastUsedMs ASC")
    fun getActiveByProviderFlow(providerId: String): Flow<List<KeyEntity>>

    @Transaction
    suspend fun insertAndUpdateUsage(key: KeyEntity, tokensUsed: Long): KeyEntity {
        val updated = key.copy(
            quotaUsed = key.quotaUsed + tokensUsed,
            lastUsedMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis()
        )
        update(updated)
        return updated
    }

    @Transaction
    suspend fun incrementErrorCount(keyId: String): Int {
        val key = getById(keyId) ?: return 0
        val updated = key.copy(
            consecutiveErrors = key.consecutiveErrors + 1,
            updatedAtMs = System.currentTimeMillis()
        )
        return update(updated)
    }

    @Transaction
    suspend fun resetErrorCount(keyId: String): Int {
        val key = getById(keyId) ?: return 0
        val updated = key.copy(
            consecutiveErrors = 0,
            updatedAtMs = System.currentTimeMillis()
        )
        return update(updated)
    }

    @Query("SELECT COUNT(*) FROM keys WHERE providerId = :providerId AND isActive = 1")
    suspend fun countActiveByProvider(providerId: String): Int

    @Query("SELECT COUNT(*) FROM keys WHERE providerId = :providerId")
    suspend fun countByProvider(providerId: String): Int
}