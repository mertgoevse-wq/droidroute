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
 * Tests for KeyDao.
 * Uses in-memory database for fast, isolated tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class KeyDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var providerDao: ProviderDao
    private lateinit var keyDao: KeyDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        providerDao = db.providerDao()
        keyDao = db.keyDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun insertAndGetKey() = runBlocking {
        // Setup provider first
        providerDao.insert(ProviderEntity(
            id = "key-provider",
            name = "Key Provider",
            baseUrl = "https://api.test.com",
            format = "openai",
            authType = "bearer",
            manifestJson = "{}",
            tier = "FREE"
        ))

        val key = KeyEntity(
            id = "test-key",
            providerId = "key-provider",
            keyHash = "sk-test••••abcd",
            isActive = true,
            quotaLimit = 1000
        )

        keyDao.insert(key)
        val retrieved = keyDao.getById("test-key")

        assertNotNull(retrieved)
        assertEquals("test-key", retrieved?.id)
        assertEquals("key-provider", retrieved?.providerId)
        assertEquals("sk-test••••abcd", retrieved?.keyHash)
        assertTrue(retrieved?.isActive ?: false)
    }

    @Test
    fun getActiveKeysByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("active-provider", "Active", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val activeKey1 = KeyEntity("active-1", "active-provider", "sk-1••••abcd", true)
        val activeKey2 = KeyEntity("active-2", "active-provider", "sk-2••••efgh", true)
        val inactiveKey = KeyEntity("inactive-1", "active-provider", "sk-3••••ijkl", false)

        keyDao.insert(activeKey1)
        keyDao.insert(activeKey2)
        keyDao.insert(inactiveKey)

        val activeKeys = keyDao.getActiveByProvider("active-provider")
        assertEquals(2, activeKeys.size)
        assertTrue(activeKeys.all { it.isActive })
    }

    @Test
    fun getAllKeysByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("all-provider", "All", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        keyDao.insert(KeyEntity("key-1", "all-provider", "sk-1••••abcd", true))
        keyDao.insert(KeyEntity("key-2", "all-provider", "sk-2••••efgh", false))
        keyDao.insert(KeyEntity("key-3", "all-provider", "sk-3••••ijkl", true))

        val allKeys = keyDao.getByProvider("all-provider")
        assertEquals(3, allKeys.size)
    }

    @Test
    fun updateKey() = runBlocking {
        providerDao.insert(ProviderEntity("update-key-provider", "Update", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val key = KeyEntity("update-key", "update-key-provider", "sk-old••••abcd", true, quotaUsed = 100)
        keyDao.insert(key)

        val updated = key.copy(quotaUsed = 200, updatedAtMs = System.currentTimeMillis())
        keyDao.update(updated)

        val retrieved = keyDao.getById("update-key")
        assertEquals(200, retrieved?.quotaUsed ?: -1)
    }

    @Test
    fun deleteKey() = runBlocking {
        providerDao.insert(ProviderEntity("delete-key-provider", "Delete", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val key = KeyEntity("delete-key", "delete-key-provider", "sk-del••••abcd", true)
        keyDao.insert(key)
        assertNotNull(keyDao.getById("delete-key"))

        keyDao.deleteById("delete-key")
        assertNull(keyDao.getById("delete-key"))
    }

    @Test
    fun deleteKeysByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("delete-by-provider", "Delete By Provider", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        keyDao.insert(KeyEntity("key-a", "delete-by-provider", "sk-a••••abcd", true))
        keyDao.insert(KeyEntity("key-b", "delete-by-provider", "sk-b••••efgh", true))

        assertEquals(2, keyDao.countByProvider("delete-by-provider"))

        keyDao.deleteByProviderId("delete-by-provider")
        assertEquals(0, keyDao.countByProvider("delete-by-provider"))
    }

    @Test
    fun incrementErrorCount() = runBlocking {
        providerDao.insert(ProviderEntity("error-provider", "Error", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val key = KeyEntity("error-key", "error-provider", "sk-err••••abcd", true, consecutiveErrors = 0)
        keyDao.insert(key)

        keyDao.incrementErrorCount("error-key")
        keyDao.incrementErrorCount("error-key")

        val retrieved = keyDao.getById("error-key")
        assertEquals(2, retrieved?.consecutiveErrors ?: -1)
    }

    @Test
    fun resetErrorCount() = runBlocking {
        providerDao.insert(ProviderEntity("reset-provider", "Reset", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val key = KeyEntity("reset-key", "reset-provider", "sk-res••••abcd", true, consecutiveErrors = 5)
        keyDao.insert(key)

        keyDao.resetErrorCount("reset-key")

        val retrieved = keyDao.getById("reset-key")
        assertEquals(0, retrieved?.consecutiveErrors ?: -1)
    }

    @Test
    fun countActiveByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("count-provider", "Count", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        keyDao.insert(KeyEntity("count-1", "count-provider", "sk-1••••abcd", true))
        keyDao.insert(KeyEntity("count-2", "count-provider", "sk-2••••efgh", true))
        keyDao.insert(KeyEntity("count-3", "count-provider", "sk-3••••ijkl", false))

        assertEquals(2, keyDao.countActiveByProvider("count-provider"))
        assertEquals(3, keyDao.countByProvider("count-provider"))
    }

    @Test
    fun getAllActiveKeys() = runBlocking {
        providerDao.insert(ProviderEntity("p1", "P1", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        providerDao.insert(ProviderEntity("p2", "P2", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        keyDao.insert(KeyEntity("a1", "p1", "sk-a1••••abcd", true))
        keyDao.insert(KeyEntity("a2", "p1", "sk-a2••••efgh", false))
        keyDao.insert(KeyEntity("b1", "p2", "sk-b1••••ijkl", true))

        val active = keyDao.getAllActive()
        assertEquals(2, active.size)
        assertTrue(active.all { it.isActive })
    }
}