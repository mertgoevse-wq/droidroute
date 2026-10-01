package com.droidroute.store

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.droidroute.server.ClientKeyUsage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * T-016 verification for the storage half: the DAO's own semantics against real
 * SQLite.
 *
 * **These tests cannot execute on the ARM64 build host.** Robolectric's SQLite
 * shadow loads `librobolectric-nativeruntime.so`, and no published
 * `nativeruntime-dist-compat` release contains a `linux/aarch64` build — see
 * the T-005 entry in `status/ERRORS.md`. They run on x86_64 CI. They are
 * reported as **not executed**, never as passing.
 *
 * The service half of this task is [com.droidroute.server.ClientKeyServiceTest],
 * which is pure JVM and does run everywhere.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ClientKeyDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: ClientKeyDao
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        dao = db.clientKeyDao()
    }

    @After
    fun tearDown() {
        db.close()
        AppDatabase.clearInstance()
    }

    private fun row(
        id: String = "id-1",
        name: String = "laptop",
        createdAtMs: Long = 1_700_000_000_000,
    ) = ClientKeyEntity(
        id = id,
        name = name,
        saltBase64 = "c2FsdA==",
        hashBase64 = "aGFzaA==",
        maskedValue = "dr_ab••••wxyz9",
        createdAtMs = createdAtMs,
    )

    @Test
    fun insertAndReadBack() = runBlocking {
        dao.insert(row())

        val found = dao.getById("id-1")
        assertNotNull(found)
        assertEquals("laptop", found!!.name)
        assertEquals(1_700_000_000_000, found.createdAtMs)
        assertNull("a key that has never been used has no stamp", found.lastUsedAtMs)
        assertNull("a fresh key is not revoked", found.revokedAtMs)
    }

    @Test
    fun getByNameFindsTheRow() = runBlocking {
        dao.insert(row(name = "desktop"))

        assertEquals("id-1", dao.getByName("desktop")?.id)
        assertNull(dao.getByName("nothing-here"))
    }

    @Test
    fun aDuplicateNameIsRefused() = runBlocking {
        dao.insert(row(id = "id-1", name = "laptop"))

        val failure = runCatching { dao.insert(row(id = "id-2", name = "laptop")) }

        assertTrue(
            "the unique index on name is what stops two keys sharing a handle",
            failure.isFailure,
        )
        // ABORT, not REPLACE: the original row must be intact, not overwritten
        // by a second key with the same name.
        assertEquals("id-1", dao.getByName("laptop")?.id)
        assertEquals(1, dao.getAll().size)
    }

    @Test
    fun getActiveExcludesRevokedKeys() = runBlocking {
        dao.insert(row(id = "id-1", name = "laptop"))
        dao.insert(row(id = "id-2", name = "desktop", createdAtMs = 1_700_000_001_000))

        assertEquals(2, dao.getActive().size)
        assertEquals(2, dao.countActive())

        dao.revoke("id-1", nowMs = 1_700_000_002_000)

        // This query is the whole of revocation's immediacy: the revoked row is
        // not filtered out in Kotlin afterwards, it is never returned.
        assertEquals(listOf("desktop"), dao.getActive().map { it.name })
        assertEquals(1, dao.countActive())
        assertEquals(2, dao.getAll().size)
        assertNotNull("the row stays so the settings list can show it", dao.getById("id-1"))
    }

    @Test
    fun revokingTwiceChangesNothingTheSecondTime() = runBlocking {
        dao.insert(row())

        assertEquals(1, dao.revoke("id-1", nowMs = 1_700_000_002_000))
        assertEquals(0, dao.revoke("id-1", nowMs = 1_700_000_009_000))
        assertEquals(
            "the first revocation stamp wins",
            1_700_000_002_000,
            dao.getById("id-1")?.revokedAtMs,
        )
    }

    @Test
    fun revokingAnUnknownIdAffectsNothing() = runBlocking {
        dao.insert(row())
        assertEquals(0, dao.revoke("no-such-id", nowMs = 1))
        assertNull(dao.getById("id-1")?.revokedAtMs)
    }

    @Test
    fun touchLastUsedIsThrottledByTheWindow() = runBlocking {
        dao.insert(row())
        val now = 1_700_000_000_000

        // Never used: the first write always lands.
        assertEquals(1, dao.touchLastUsed("id-1", now, ClientKeyUsage.staleBefore(now)))
        assertEquals(now, dao.getById("id-1")?.lastUsedAtMs)

        // Inside the window: nothing to write.
        val soon = now + 1_000
        assertEquals(0, dao.touchLastUsed("id-1", soon, ClientKeyUsage.staleBefore(soon)))
        assertEquals(now, dao.getById("id-1")?.lastUsedAtMs)

        // The boundary is inclusive on the stale side: exactly one interval
        // later is stale enough to write again.
        val due = now + ClientKeyUsage.TOUCH_INTERVAL_MS
        assertEquals(1, dao.touchLastUsed("id-1", due, ClientKeyUsage.staleBefore(due)))
        assertEquals(due, dao.getById("id-1")?.lastUsedAtMs)
    }

    @Test
    fun touchLastUsedDoesNotResurrectARevokedKey() = runBlocking {
        dao.insert(row())
        dao.revoke("id-1", nowMs = 1)

        val later = 1_700_000_600_000
        assertEquals(0, dao.touchLastUsed("id-1", later, ClientKeyUsage.staleBefore(later)))
        assertNull("a revoked key keeps no last-used stamp", dao.getById("id-1")?.lastUsedAtMs)
    }

    @Test
    fun touchLastUsedOnAnUnknownIdAffectsNothing() = runBlocking {
        assertEquals(0, dao.touchLastUsed("no-such-id", 1, 0))
    }

    @Test
    fun getAllIsNewestFirst() = runBlocking {
        dao.insert(row(id = "old", name = "old", createdAtMs = 1_000))
        dao.insert(row(id = "new", name = "new", createdAtMs = 2_000))

        assertEquals(listOf("new", "old"), dao.getAll().map { it.name })
        assertEquals(listOf("new", "old"), dao.getActive().map { it.name })
    }

    // === The migration ===

    /**
     * A version-1 database has to reach version 2 with its rows intact.
     *
     * `fallbackToDestructiveMigration()` is still wired up as a backstop for a
     * future version that forgets its migration, but for 1 → 2 it must not
     * fire: dropping the table would take the owner's provider keys and their
     * usage history with it to make room for one new, unrelated table.
     */
    @Test
    fun migrationFromVersionOneKeepsExistingRows() {
        val file = context.getDatabasePath(LEGACY_DB).also { it.parentFile?.mkdirs() }
        file.delete()

        // Build a version-1 database by hand: the schema as it was, one row in
        // it, then reopen through the normal builder so the migration runs.
        // The CREATE TABLE below is Room's own DDL for `providers` at version 1,
        // copied from the generated schema — not written from memory.
        val handBuilt = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(LEGACY_DB)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build(),
        ).writableDatabase
        handBuilt.execSQL(PROVIDERS_DDL_V1)
        handBuilt.execSQL(
            "INSERT INTO providers " +
                "(id, name, baseUrl, format, authType, manifestJson, tier, enabled, createdAtMs, updatedAtMs) " +
                "VALUES ('p1', 'OpenRouter', 'https://openrouter.ai/api/v1', 'OPENAI', 'BEARER', '{}', 'TIER1', 1, 1, 1)",
        )
        handBuilt.version = 1
        handBuilt.close()

        val migrated = Room.databaseBuilder(context, AppDatabase::class.java, LEGACY_DB)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        val providers = runBlocking { migrated.providerDao().getAll() }
        assertEquals("the row that was there before the upgrade", 1, providers.size)
        assertEquals("OpenRouter", providers.first().name)
        // The new table exists and is empty.
        assertEquals(0, runBlocking { migrated.clientKeyDao().getAll().size })

        migrated.close()
        file.delete()
    }

    private companion object {
        const val LEGACY_DB = "migration-test.db"

        const val PROVIDERS_DDL_V1 =
            "CREATE TABLE IF NOT EXISTS `providers` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, " +
                "`baseUrl` TEXT NOT NULL, `format` TEXT NOT NULL, `authType` TEXT NOT NULL, " +
                "`manifestJson` TEXT NOT NULL, `tier` TEXT NOT NULL, `enabled` INTEGER NOT NULL, " +
                "`createdAtMs` INTEGER NOT NULL, `updatedAtMs` INTEGER NOT NULL, PRIMARY KEY(`id`))"
    }
}
