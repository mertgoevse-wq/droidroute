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
 * DAO for UsageRecordEntity.
 * Provides CRUD operations and queries for usage record management.
 */
@Dao
interface UsageRecordDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(record: UsageRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(records: List<UsageRecordEntity>): List<Long>

    @Update
    suspend fun update(record: UsageRecordEntity): Int

    @Delete
    suspend fun delete(record: UsageRecordEntity): Int

    @Query("DELETE FROM usage_records WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM usage_records WHERE providerId = :providerId")
    suspend fun deleteByProviderId(providerId: String): Int

    @Query("SELECT * FROM usage_records WHERE id = :id")
    suspend fun getById(id: Long): UsageRecordEntity?

    @Query("SELECT * FROM usage_records WHERE requestId = :requestId")
    suspend fun getByRequestId(requestId: String): UsageRecordEntity?

    @Query("SELECT * FROM usage_records WHERE providerId = :providerId ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getByProvider(providerId: String, limit: Int = 100): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records WHERE modelId = :modelId ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getByModel(modelId: String, limit: Int = 100): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records WHERE startTimeMs >= :startMs AND startTimeMs <= :endMs ORDER BY startTimeMs DESC")
    suspend fun getByTimeRange(startMs: Long, endMs: Long): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records WHERE providerId = :providerId AND startTimeMs >= :startMs AND startTimeMs <= :endMs ORDER BY startTimeMs DESC")
    suspend fun getByProviderAndTimeRange(providerId: String, startMs: Long, endMs: Long): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records WHERE status = :status ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getByStatus(status: String, limit: Int = 100): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records ORDER BY startTimeMs DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 100): List<UsageRecordEntity>

    @Query("SELECT * FROM usage_records WHERE requestId = :requestId")
    fun getByRequestIdFlow(requestId: String): Flow<UsageRecordEntity?>

    @Transaction
    suspend fun insertAndComplete(
        requestId: String,
        providerId: String,
        modelId: String,
        strategy: String,
        startTimeMs: Long,
        status: String,
        statusCode: Int? = null,
        promptTokens: Int = 0,
        completionTokens: Int = 0,
        cacheReadTokens: Int = 0,
        cacheWriteTokens: Int = 0,
        errorMessage: String? = null
    ): Long {
        val endTimeMs = System.currentTimeMillis()
        val latencyMs = endTimeMs - startTimeMs

        val record = UsageRecordEntity(
            requestId = requestId,
            providerId = providerId,
            modelId = modelId,
            strategy = strategy,
            startTimeMs = startTimeMs,
            endTimeMs = endTimeMs,
            status = status,
            statusCode = statusCode,
            promptTokens = promptTokens,
            completionTokens = completionTokens,
            cacheReadTokens = cacheReadTokens,
            cacheWriteTokens = cacheWriteTokens,
            errorMessage = errorMessage,
            latencyMs = latencyMs
        )
        return insert(record)
    }

    @Query("SELECT COUNT(*) FROM usage_records WHERE providerId = :providerId")
    suspend fun countByProvider(providerId: String): Int

    @Query("SELECT COUNT(*) FROM usage_records WHERE startTimeMs >= :startMs AND startTimeMs <= :endMs")
    suspend fun countByTimeRange(startMs: Long, endMs: Long): Int

    @Query("SELECT SUM(promptTokens + completionTokens) FROM usage_records WHERE providerId = :providerId AND startTimeMs >= :startMs AND startTimeMs <= :endMs")
    suspend fun sumTokensByProviderAndTimeRange(providerId: String, startMs: Long, endMs: Long): Long?

    @Query("SELECT SUM(latencyMs) / COUNT(*) FROM usage_records WHERE providerId = :providerId AND status = 'success' AND startTimeMs >= :startMs AND startTimeMs <= :endMs")
    suspend fun avgLatencyByProviderAndTimeRange(providerId: String, startMs: Long, endMs: Long): Double?
}