package com.droidroute.store

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for Usage Record storage.
 * Index on providerId for queries by provider.
 * Index on modelId for queries by model.
 * Index on startTimeMs for time-range queries.
 * Composite index on providerId + startTimeMs for dashboard queries.
 */
@Entity(
    tableName = "usage_records",
    indices = [
        Index(value = ["providerId"], unique = false),
        Index(value = ["modelId"], unique = false),
        Index(value = ["startTimeMs"], unique = false),
        Index(value = ["providerId", "startTimeMs"], unique = false),
        Index(value = ["status"], unique = false),
    ]
)
data class UsageRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val requestId: String,
    val providerId: String,
    val modelId: String,
    val strategy: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val status: String,
    val statusCode: Int? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cacheReadTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
    val errorMessage: String? = null,
    val latencyMs: Long = 0
)