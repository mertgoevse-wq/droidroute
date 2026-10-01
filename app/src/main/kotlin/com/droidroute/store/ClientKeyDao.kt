package com.droidroute.store

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Storage for [ClientKeyEntity].
 *
 * Two of these queries carry security weight and are shaped by it:
 *
 * - [getActive] is the entire candidate set for verification. Revocation is a
 *   filter here rather than a flag checked afterwards, so a revoked key is
 *   rejected because it is *absent* — no comparison against it ever runs, and
 *   nothing downstream has to remember to check.
 * - [touchLastUsed] writes at most once per [com.droidroute.server.ClientKeyUsage.TOUCH_INTERVAL_MS]
 *   **in the same statement**, not in Kotlin around it. A read-then-write in
 *   the service would be two round trips and a race between two concurrent
 *   requests; the guard belongs in the `WHERE` clause, where the database
 *   applies it atomically.
 */
@Dao
interface ClientKeyDao {

    /**
     * ABORT, not REPLACE: a duplicate name is a mistake the owner needs to see,
     * and the unique index on `name` is the thing that guarantees it. REPLACE
     * would silently overwrite one key's verifier with another's and quietly
     * invalidate a credential that is still in someone's config file.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(key: ClientKeyEntity)

    @Query("SELECT * FROM client_keys WHERE name = :name LIMIT 1")
    suspend fun getByName(name: String): ClientKeyEntity?

    @Query("SELECT * FROM client_keys WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ClientKeyEntity?

    /** Live keys only — the candidate set for verification. */
    @Query("SELECT * FROM client_keys WHERE revokedAtMs IS NULL ORDER BY createdAtMs DESC")
    suspend fun getActive(): List<ClientKeyEntity>

    @Query("SELECT * FROM client_keys ORDER BY createdAtMs DESC")
    suspend fun getAll(): List<ClientKeyEntity>

    /**
     * Stamps last-used, but only when the previous stamp is at or before
     * [staleBeforeMs]; otherwise it changes nothing and returns 0.
     *
     * `revokedAtMs IS NULL` keeps a revocation from being undone by a request
     * that was already in flight when the owner pressed the button.
     *
     * @return 1 if the row was written, 0 if it was throttled or already revoked.
     */
    @Query(
        """
        UPDATE client_keys SET lastUsedAtMs = :nowMs
        WHERE id = :id
          AND revokedAtMs IS NULL
          AND (lastUsedAtMs IS NULL OR lastUsedAtMs <= :staleBeforeMs)
        """,
    )
    suspend fun touchLastUsed(id: String, nowMs: Long, staleBeforeMs: Long): Int

    /** @return 1 if the key was live and is now revoked, 0 if it was already revoked or unknown. */
    @Query("UPDATE client_keys SET revokedAtMs = :nowMs WHERE id = :id AND revokedAtMs IS NULL")
    suspend fun revoke(id: String, nowMs: Long): Int

    @Query("SELECT COUNT(*) FROM client_keys WHERE revokedAtMs IS NULL")
    suspend fun countActive(): Int
}
