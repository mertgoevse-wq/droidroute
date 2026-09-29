package com.droidroute.store

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room entity for Routing Alias storage.
 * Index on alias for fast lookups by alias name.
 * Unique constraint on alias ensures no duplicates.
 */
@Entity(
    tableName = "routing_aliases",
    indices = [
        Index(value = ["alias"], unique = true),
        Index(value = ["targetProviderId"], unique = false),
    ]
)
data class RoutingAliasEntity(
    @PrimaryKey
    val alias: String,
    val targetProviderId: String,
    val targetModelName: String? = null,
    val priority: Int = 0,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)