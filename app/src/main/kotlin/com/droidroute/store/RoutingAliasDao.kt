package com.droidroute.store

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * DAO for RoutingAliasEntity.
 * Provides CRUD operations and queries for routing alias management.
 */
@Dao
interface RoutingAliasDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(alias: RoutingAliasEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(aliases: List<RoutingAliasEntity>): List<Long>

    @Update
    suspend fun update(alias: RoutingAliasEntity): Int

    @Delete
    suspend fun delete(alias: RoutingAliasEntity): Int

    @Query("DELETE FROM routing_aliases WHERE alias = :alias")
    suspend fun deleteByAlias(alias: String): Int

    @Query("SELECT * FROM routing_aliases WHERE alias = :alias")
    suspend fun getByAlias(alias: String): RoutingAliasEntity?

    @Query("SELECT * FROM routing_aliases WHERE targetProviderId = :providerId")
    suspend fun getByTargetProvider(providerId: String): List<RoutingAliasEntity>

    @Query("SELECT * FROM routing_aliases WHERE enabled = 1 ORDER BY priority DESC, alias ASC")
    suspend fun getEnabled(): List<RoutingAliasEntity>

    @Query("SELECT * FROM routing_aliases ORDER BY priority DESC, alias ASC")
    suspend fun getAll(): List<RoutingAliasEntity>

    @Query("SELECT * FROM routing_aliases WHERE alias = :alias")
    fun getByAliasFlow(alias: String): Flow<RoutingAliasEntity?>

    @Query("SELECT * FROM routing_aliases WHERE enabled = 1 ORDER BY priority DESC, alias ASC")
    fun getEnabledFlow(): Flow<List<RoutingAliasEntity>>

    @Query("SELECT COUNT(*) FROM routing_aliases")
    suspend fun count(): Int
}