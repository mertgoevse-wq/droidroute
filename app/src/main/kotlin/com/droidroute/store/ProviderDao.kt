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
 * DAO for ProviderEntity.
 * Provides CRUD operations and queries for provider management.
 */
@Dao
interface ProviderDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(provider: ProviderEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(providers: List<ProviderEntity>): List<Long>

    @Update
    suspend fun update(provider: ProviderEntity): Int

    @Delete
    suspend fun delete(provider: ProviderEntity): Int

    @Query("DELETE FROM providers WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT * FROM providers WHERE id = :id")
    suspend fun getById(id: String): ProviderEntity?

    @Query("SELECT * FROM providers WHERE enabled = 1 ORDER BY name ASC")
    suspend fun getEnabled(): List<ProviderEntity>

    @Query("SELECT * FROM providers ORDER BY name ASC")
    suspend fun getAll(): List<ProviderEntity>

    @Query("SELECT * FROM providers WHERE id = :id")
    fun getByIdFlow(id: String): Flow<ProviderEntity?>

    @Query("SELECT * FROM providers WHERE enabled = 1 ORDER BY name ASC")
    fun getEnabledFlow(): Flow<List<ProviderEntity>>

    @Query("SELECT * FROM providers ORDER BY name ASC")
    fun getAllFlow(): Flow<List<ProviderEntity>>

    @Transaction
    suspend fun deleteWithDependencies(providerId: String): Int {
        // Cascade delete handles keys and quota ledgers via foreign keys
        return deleteById(providerId)
    }

    @Query("SELECT COUNT(*) FROM providers")
    suspend fun count(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM providers WHERE id = :id)")
    suspend fun exists(id: String): Boolean
}