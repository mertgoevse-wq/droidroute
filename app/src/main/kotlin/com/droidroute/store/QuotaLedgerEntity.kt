package com.droidroute.store

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for Quota Ledger storage.
 * Index on providerId for fast queries by provider.
 * Index on windowStart for time-window queries (router queries this).
 * Composite index on providerId + windowStart for quota lookups.
 * CASCADE delete from ProviderEntity handles provider deletion.
 */
@Entity(
    tableName = "quota_ledgers",
    indices = [
        Index(value = ["providerId"], unique = false),
        Index(value = ["windowStart"], unique = false),
        Index(value = ["providerId", "windowStart"], unique = true),
    ],
    foreignKeys = [
        ForeignKey(
            entity = ProviderEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.CASCADE
        )
    ]
)
data class QuotaLedgerEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val providerId: String,
    val windowStart: Long,
    val windowEnd: Long,
    val requestsUsed: Int = 0,
    val tokensUsed: Long = 0,
    val requestsLimit: Int = Int.MAX_VALUE,
    val tokensLimit: Long = Long.MAX_VALUE,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)