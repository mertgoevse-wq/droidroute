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
 * Tests for ProviderDao.
 * Uses in-memory database for fast, isolated tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProviderDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var dao: ProviderDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        dao = db.providerDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun insertAndGetProvider() = runBlocking {
        val provider = ProviderEntity(
            id = "test-provider",
            name = "Test Provider",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE"
        )

        dao.insert(provider)
        val retrieved = dao.getById("test-provider")

        assertNotNull(retrieved)
        assertEquals("test-provider", retrieved?.id)
        assertEquals("Test Provider", retrieved?.name)
        assertEquals("https://api.test.com", retrieved?.baseUrl)
    }

    @Test
    fun updateProvider() = runBlocking {
        val provider = ProviderEntity(
            id = "update-test",
            name = "Original",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE"
        )

        dao.insert(provider)

        val updated = provider.copy(name = "Updated", updatedAtMs = System.currentTimeMillis())
        dao.update(updated)

        val retrieved = dao.getById("update-test")
        assertEquals("Updated", retrieved?.name)
    }

    @Test
    fun deleteProvider() = runBlocking {
        val provider = ProviderEntity(
            id = "delete-test",
            name = "To Delete",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE"
        )

        dao.insert(provider)
        assertTrue(dao.exists("delete-test"))

        dao.deleteById("delete-test")
        assertFalse(dao.exists("delete-test"))
        assertNull(dao.getById("delete-test"))
    }

    @Test
    fun getEnabledProviders() = runBlocking {
        val enabled = ProviderEntity(
            id = "enabled-1",
            name = "Enabled Provider",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE",
            enabled = true
        )

        val disabled = ProviderEntity(
            id = "disabled-1",
            name = "Disabled Provider",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE",
            enabled = false
        )

        dao.insert(enabled)
        dao.insert(disabled)

        val enabledList = dao.getEnabled()
        assertEquals(1, enabledList.size)
        assertEquals("enabled-1", enabledList[0].id)
    }

    @Test
    fun getAllProviders() = runBlocking {
        dao.insert(ProviderEntity("p1", "Provider 1", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        dao.insert(ProviderEntity("p2", "Provider 2", "https://api.test.com", "openai", "bearer", "{}", "PAID"))

        val all = dao.getAll()
        assertEquals(2, all.size)
    }

    @Test
    fun countProviders() = runBlocking {
        assertEquals(0, dao.count())

        dao.insert(ProviderEntity("p1", "Provider 1", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        assertEquals(1, dao.count())

        dao.insert(ProviderEntity("p2", "Provider 2", "https://api.test.com", "openai", "bearer", "{}", "PAID"))
        assertEquals(2, dao.count())
    }

    @Test
    fun existsProvider() = runBlocking {
        assertFalse(dao.exists("nonexistent"))

        dao.insert(ProviderEntity("exist-test", "Exists", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        assertTrue(dao.exists("exist-test"))
    }

    @Test
    fun insertAllProviders() = runBlocking {
        val providers = listOf(
            ProviderEntity("bulk-1", "Bulk 1", "https://api.test.com", "openai", "bearer", "{}", "FREE"),
            ProviderEntity("bulk-2", "Bulk 2", "https://api.test.com", "openai", "bearer", "{}", "PAID")
        )

        dao.insertAll(providers)
        assertEquals(2, dao.count())
    }
}