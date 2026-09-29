package com.droidroute.store

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Test

/**
 * Tests for RoutingAliasDao.
 * Uses in-memory database for fast, isolated tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoutingAliasDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var aliasDao: RoutingAliasDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        aliasDao = db.routingAliasDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun insertAndGetAlias() = runBlocking {
        val alias = RoutingAliasEntity(
            alias = "gpt-4",
            targetProviderId = "openai",
            targetModelName = "gpt-4",
            priority = 10,
            enabled = true
        )

        aliasDao.insert(alias)
        val retrieved = aliasDao.getByAlias("gpt-4")

        assertNotNull(retrieved)
        assertEquals("gpt-4", retrieved?.alias)
        assertEquals("openai", retrieved?.targetProviderId)
        assertEquals("gpt-4", retrieved?.targetModelName)
        assertEquals(10, retrieved?.priority)
        assertTrue(retrieved?.enabled ?: false)
    }

    @Test
    fun updateAlias() = runBlocking {
        val alias = RoutingAliasEntity("update-alias", "provider-a", "model-a", 5)
        aliasDao.insert(alias)

        val updated = alias.copy(targetProviderId = "provider-b", priority = 20, updatedAtMs = System.currentTimeMillis())
        aliasDao.update(updated)

        val retrieved = aliasDao.getByAlias("update-alias")
        assertEquals("provider-b", retrieved?.targetProviderId)
        assertEquals(20, retrieved?.priority)
    }

    @Test
    fun deleteAlias() = runBlocking {
        aliasDao.insert(RoutingAliasEntity("delete-alias", "provider", "model"))
        assertNotNull(aliasDao.getByAlias("delete-alias"))

        aliasDao.deleteByAlias("delete-alias")
        assertNull(aliasDao.getByAlias("delete-alias"))
    }

    @Test
    fun getByTargetProvider() = runBlocking {
        aliasDao.insert(RoutingAliasEntity("alias-1", "target-provider", "model-1"))
        aliasDao.insert(RoutingAliasEntity("alias-2", "target-provider", "model-2"))
        aliasDao.insert(RoutingAliasEntity("alias-3", "other-provider", "model-3"))

        val byTarget = aliasDao.getByTargetProvider("target-provider")
        assertEquals(2, byTarget.size)
        assertTrue(byTarget.all { it.targetProviderId == "target-provider" })
    }

    @Test
    fun getEnabledAliases() = runBlocking {
        aliasDao.insert(RoutingAliasEntity("enabled-1", "p1", "m1", 10, true))
        aliasDao.insert(RoutingAliasEntity("enabled-2", "p1", "m2", 5, true))
        aliasDao.insert(RoutingAliasEntity("disabled-1", "p2", "m3", 10, false))

        val enabled = aliasDao.getEnabled()
        assertEquals(2, enabled.size)
        assertTrue(enabled.all { it.enabled })
        // Ordered by priority DESC
        assertEquals("enabled-1", enabled[0].alias)
        assertEquals("enabled-2", enabled[1].alias)
    }

    @Test
    fun getAllAliases() = runBlocking {
        aliasDao.insert(RoutingAliasEntity("a1", "p1", "m1", 10))
        aliasDao.insert(RoutingAliasEntity("a2", "p2", "m2", 5))

        val all = aliasDao.getAll()
        assertEquals(2, all.size)
        // Ordered by priority DESC
        assertEquals("a1", all[0].alias)
    }

    @Test
    fun uniqueConstraintOnAlias() = runBlocking {
        aliasDao.insert(RoutingAliasEntity("unique-alias", "provider-a", "model-a"))

        // Second insert with same alias should replace
        aliasDao.insert(RoutingAliasEntity("unique-alias", "provider-b", "model-b"))

        val retrieved = aliasDao.getByAlias("unique-alias")
        assertEquals("provider-b", retrieved?.targetProviderId)
    }

    @Test
    fun countAliases() = runBlocking {
        assertEquals(0, aliasDao.count())

        aliasDao.insert(RoutingAliasEntity("count-1", "p1", "m1"))
        assertEquals(1, aliasDao.count())

        aliasDao.insert(RoutingAliasEntity("count-2", "p2", "m2"))
        assertEquals(2, aliasDao.count())
    }

    @Test
    fun insertAllAliases() = runBlocking {
        val aliases = listOf(
            RoutingAliasEntity("bulk-1", "p1", "m1"),
            RoutingAliasEntity("bulk-2", "p2", "m2")
        )

        aliasDao.insertAll(aliases)
        assertEquals(2, aliasDao.count())
    }
}