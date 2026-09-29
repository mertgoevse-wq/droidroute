package com.droidroute.store

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for Provider storage.
 * Index on id for fast lookups by provider ID.
 * CASCADE delete removes keys and quota ledgers when provider is deleted (defined on child entities).
 */
@Entity(
    tableName = "providers",
    indices = [
        Index(value = ["id"], unique = true),
    ]
)
data class ProviderEntity(
    @PrimaryKey
    val id: String,
    val name: String,
    val baseUrl: String,
    val format: String,
    val authType: String,
    val manifestJson: String,
    val tier: String,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)