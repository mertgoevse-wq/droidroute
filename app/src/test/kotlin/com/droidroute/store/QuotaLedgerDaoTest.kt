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
 * Tests for QuotaLedgerDao.
 * Uses in-memory database for fast, isolated tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class QuotaLedgerDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var providerDao: ProviderDao
    private lateinit var quotaDao: QuotaLedgerDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        providerDao = db.providerDao()
        quotaDao = db.quotaLedgerDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun insertAndGetQuotaLedger() = runBlocking {
        providerDao.insert(ProviderEntity("quota-provider", "Quota", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val windowStart = System.currentTimeMillis()
        val windowEnd = windowStart + 3600000 // 1 hour

        val ledger = QuotaLedgerEntity(
            providerId = "quota-provider",
            windowStart = windowStart,
            windowEnd = windowEnd,
            requestsUsed = 10,
            tokensUsed = 500,
            requestsLimit = 100,
            tokensLimit = 10000
        )

        quotaDao.insert(ledger)
        val retrieved = quotaDao.getByProviderAndWindow("quota-provider", windowStart)

        assertNotNull(retrieved)
        assertEquals("quota-provider", retrieved?.providerId)
        assertEquals(windowStart, retrieved?.windowStart)
        assertEquals(10, retrieved?.requestsUsed)
        assertEquals(500, retrieved?.tokensUsed)
    }

    @Test
    fun getCurrentWindow() = runBlocking {
        providerDao.insert(ProviderEntity("current-provider", "Current", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        val windowStart = now - 1000 // 1 second ago
        val windowEnd = now + 3600000 // 1 hour from now

        val ledger = QuotaLedgerEntity(
            providerId = "current-provider",
            windowStart = windowStart,
            windowEnd = windowEnd,
            requestsUsed = 5
        )

        quotaDao.insert(ledger)

        val current = quotaDao.getCurrentWindow("current-provider", now)
        assertNotNull(current)
        assertEquals(5, current?.requestsUsed)
    }

    @Test
    fun getByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("list-provider", "List", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        quotaDao.insert(QuotaLedgerEntity(providerId = "list-provider", windowStart = now - 7200000, windowEnd = now - 3600000, requestsUsed = 10))
        quotaDao.insert(QuotaLedgerEntity(providerId = "list-provider", windowStart = now - 3600000, windowEnd = now, requestsUsed = 20))
        quotaDao.insert(QuotaLedgerEntity(providerId = "list-provider", windowStart = now, windowEnd = now + 3600000, requestsUsed = 30))

        val list = quotaDao.getByProvider("list-provider")
        assertEquals(3, list.size)
        // Should be ordered by windowStart DESC (most recent first)
        assertEquals(now, list[0].windowStart)
    }

    @Test
    fun incrementUsageCreatesNew() = runBlocking {
        providerDao.insert(ProviderEntity("inc-new-provider", "Inc New", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val windowStart = System.currentTimeMillis()
        val windowEnd = windowStart + 3600000

        val updated = quotaDao.incrementUsage("inc-new-provider", windowStart, windowEnd, 1, 100)

        assertEquals(1, updated.requestsUsed)
        assertEquals(100, updated.tokensUsed)
        assertEquals("inc-new-provider", updated.providerId)
    }

    @Test
    fun incrementUsageUpdatesExisting() = runBlocking {
        providerDao.insert(ProviderEntity("inc-existing-provider", "Inc Existing", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val windowStart = System.currentTimeMillis()
        val windowEnd = windowStart + 3600000

        // Insert initial
        quotaDao.insert(QuotaLedgerEntity(providerId = "inc-existing-provider", windowStart = windowStart, windowEnd = windowEnd, requestsUsed = 5, tokensUsed = 500))

        // Increment
        val updated = quotaDao.incrementUsage("inc-existing-provider", windowStart, windowEnd, 3, 200)

        assertEquals(8, updated.requestsUsed)
        assertEquals(700, updated.tokensUsed)
    }

    @Test
    fun deleteByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("delete-q-provider", "Delete Q", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        quotaDao.insert(QuotaLedgerEntity(providerId = "delete-q-provider", windowStart = now - 3600000, windowEnd = now, requestsUsed = 10))
        quotaDao.insert(QuotaLedgerEntity(providerId = "delete-q-provider", windowStart = now, windowEnd = now + 3600000, requestsUsed = 20))

        assertEquals(2, quotaDao.countByProvider("delete-q-provider"))

        quotaDao.deleteByProviderId("delete-q-provider")
        assertEquals(0, quotaDao.countByProvider("delete-q-provider"))
    }

    @Test
    fun uniqueConstraintProviderWindow() = runBlocking {
        providerDao.insert(ProviderEntity("unique-provider", "Unique", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val windowStart = System.currentTimeMillis()
        val windowEnd = windowStart + 3600000

        quotaDao.insert(QuotaLedgerEntity(providerId = "unique-provider", windowStart = windowStart, windowEnd = windowEnd, requestsUsed = 1))

        // Second insert with same provider+window should replace (OnConflictStrategy.REPLACE)
        quotaDao.insert(QuotaLedgerEntity(providerId = "unique-provider", windowStart = windowStart, windowEnd = windowEnd, requestsUsed = 99))

        val retrieved = quotaDao.getByProviderAndWindow("unique-provider", windowStart)
        assertEquals(99, retrieved?.requestsUsed)
    }

    @Test
    fun getSince() = runBlocking {
        providerDao.insert(ProviderEntity("since-provider", "Since", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        quotaDao.insert(QuotaLedgerEntity(providerId = "since-provider", windowStart = now - 7200000, windowEnd = now - 3600000, requestsUsed = 10))
        quotaDao.insert(QuotaLedgerEntity(providerId = "since-provider", windowStart = now - 3600000, windowEnd = now, requestsUsed = 20))
        quotaDao.insert(QuotaLedgerEntity(providerId = "since-provider", windowStart = now, windowEnd = now + 3600000, requestsUsed = 30))

        val since = quotaDao.getSince(now - 5400000) // Last 1.5 hours
        assertEquals(2, since.size)
    }
}