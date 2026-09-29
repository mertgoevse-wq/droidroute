package com.droidroute.store

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for API Key storage.
 * Index on providerId for fast queries of keys by provider.
 * Index on isActive for filtering active keys.
 * CASCADE delete from ProviderEntity handles provider deletion.
 */
@Entity(
    tableName = "keys",
    indices = [
        Index(value = ["providerId"], unique = false),
        Index(value = ["isActive"], unique = false),
        Index(value = ["providerId", "isActive"], unique = false),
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
data class KeyEntity(
    @PrimaryKey
    val id: String,
    val providerId: String,
    val keyHash: String,
    val isActive: Boolean = true,
    val quotaUsed: Long = 0,
    val quotaLimit: Long = Long.MAX_VALUE,
    val resetTimeMs: Long = 0,
    val consecutiveErrors: Int = 0,
    val lastUsedMs: Long = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)