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
 * Tests for UsageRecordDao.
 * Uses in-memory database for fast, isolated tests.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UsageRecordDaoTest {
    private lateinit var db: AppDatabase
    private lateinit var providerDao: ProviderDao
    private lateinit var usageDao: UsageRecordDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        providerDao = db.providerDao()
        usageDao = db.usageRecordDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun insertAndGetUsageRecord() = runBlocking {
        providerDao.insert(ProviderEntity("usage-provider", "Usage", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val record = UsageRecordEntity(
            requestId = "req-123",
            providerId = "usage-provider",
            modelId = "usage-provider/gpt-4",
            strategy = "AUTO",
            startTimeMs = System.currentTimeMillis() - 1000,
            endTimeMs = System.currentTimeMillis(),
            status = "success",
            statusCode = 200,
            promptTokens = 100,
            completionTokens = 50,
            latencyMs = 500
        )

        usageDao.insert(record)
        val retrieved = usageDao.getByRequestId("req-123")

        assertNotNull(retrieved)
        assertEquals("req-123", retrieved?.requestId)
        assertEquals("usage-provider", retrieved?.providerId)
        assertEquals("success", retrieved?.status)
    }

    @Test
    fun insertAndComplete() = runBlocking {
        providerDao.insert(ProviderEntity("complete-provider", "Complete", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val startTime = System.currentTimeMillis() - 1000

        val id = usageDao.insertAndComplete(
            requestId = "req-complete",
            providerId = "complete-provider",
            modelId = "complete-provider/gpt-4",
            strategy = "COST",
            startTimeMs = startTime,
            status = "success",
            statusCode = 200,
            promptTokens = 200,
            completionTokens = 100
        )

        assertTrue(id > 0)

        val retrieved = usageDao.getByRequestId("req-complete")
        assertNotNull(retrieved)
        assertNotNull(retrieved?.endTimeMs)
        assertEquals("success", retrieved?.status)
        assertTrue((retrieved?.latencyMs ?: 0) >= 1000)
    }

    @Test
    fun getByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("list-usage-provider", "List Usage", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "r1", providerId = "list-usage-provider", modelId = "p/m1", strategy = "AUTO", startTimeMs = now - 2000, endTimeMs = now - 1000, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "r2", providerId = "list-usage-provider", modelId = "p/m1", strategy = "AUTO", startTimeMs = now - 3000, endTimeMs = now - 2000, status = "error", statusCode = 500))
        usageDao.insert(UsageRecordEntity(requestId = "r3", providerId = "list-usage-provider", modelId = "p/m2", strategy = "COST", startTimeMs = now - 1000, endTimeMs = now, status = "success", statusCode = 200))

        val byProvider = usageDao.getByProvider("list-usage-provider", 10)
        assertEquals(3, byProvider.size)
        // Ordered by startTimeMs DESC (most recent first)
        assertEquals("r3", byProvider[0].requestId)
    }

    @Test
    fun getByModel() = runBlocking {
        providerDao.insert(ProviderEntity("model-provider", "Model", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "mr1", providerId = "model-provider", modelId = "model-provider/gpt-4", strategy = "AUTO", startTimeMs = now - 2000, endTimeMs = now - 1000, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "mr2", providerId = "model-provider", modelId = "model-provider/gpt-3.5", strategy = "AUTO", startTimeMs = now - 1000, endTimeMs = now, status = "success", statusCode = 200))

        val byModel = usageDao.getByModel("model-provider/gpt-4", 10)
        assertEquals(1, byModel.size)
        assertEquals("mr1", byModel[0].requestId)
    }

    @Test
    fun getByTimeRange() = runBlocking {
        providerDao.insert(ProviderEntity("time-provider", "Time", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "tr1", providerId = "time-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - 10000, endTimeMs = now - 9000, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "tr2", providerId = "time-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - 5000, endTimeMs = now - 4000, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "tr3", providerId = "time-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - 1000, endTimeMs = now, status = "success", statusCode = 200))

        val range = usageDao.getByTimeRange(now - 6000, now - 3000)
        assertEquals(1, range.size)
        assertEquals("tr2", range[0].requestId)
    }

    @Test
    fun getByProviderAndTimeRange() = runBlocking {
        providerDao.insert(ProviderEntity("p1", "P1", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        providerDao.insert(ProviderEntity("p2", "P2", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "p1r1", providerId = "p1", modelId = "p1/m", strategy = "AUTO", startTimeMs = now - 1000, endTimeMs = now, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "p2r1", providerId = "p2", modelId = "p2/m", strategy = "AUTO", startTimeMs = now - 1000, endTimeMs = now, status = "success", statusCode = 200))

        val range = usageDao.getByProviderAndTimeRange("p1", now - 2000, now)
        assertEquals(1, range.size)
        assertEquals("p1r1", range[0].requestId)
    }

    @Test
    fun getByStatus() = runBlocking {
        providerDao.insert(ProviderEntity("status-provider", "Status", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "s1", providerId = "status-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now, endTimeMs = now, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "s2", providerId = "status-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now, endTimeMs = now, status = "error", statusCode = 500))
        usageDao.insert(UsageRecordEntity(requestId = "s3", providerId = "status-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now, endTimeMs = now, status = "success", statusCode = 200))

        val success = usageDao.getByStatus("success", 10)
        assertEquals(2, success.size)
        assertTrue(success.all { it.status == "success" })
    }

    @Test
    fun deleteByProvider() = runBlocking {
        providerDao.insert(ProviderEntity("delete-usage-provider", "Delete Usage", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        usageDao.insert(UsageRecordEntity(requestId = "del1", providerId = "delete-usage-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = System.currentTimeMillis(), endTimeMs = System.currentTimeMillis(), status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "del2", providerId = "delete-usage-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = System.currentTimeMillis(), endTimeMs = System.currentTimeMillis(), status = "success", statusCode = 200))

        assertEquals(2, usageDao.countByProvider("delete-usage-provider"))

        usageDao.deleteByProviderId("delete-usage-provider")
        assertEquals(0, usageDao.countByProvider("delete-usage-provider"))
    }

    @Test
    fun countByTimeRange() = runBlocking {
        providerDao.insert(ProviderEntity("count-time-provider", "Count Time", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "ct1", providerId = "count-time-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - 10000, endTimeMs = now - 9000, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "ct2", providerId = "count-time-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - 5000, endTimeMs = now - 4000, status = "success", statusCode = 200))

        val count = usageDao.countByTimeRange(now - 6000, now - 3000)
        assertEquals(1, count)
    }

    @Test
    fun getRecent() = runBlocking {
        providerDao.insert(ProviderEntity("recent-provider", "Recent", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        for (i in 1..5) {
            usageDao.insert(UsageRecordEntity(requestId = "r$i", providerId = "recent-provider", modelId = "p/m", strategy = "AUTO", startTimeMs = now - (i * 1000), endTimeMs = now - ((i-1) * 1000), status = "success", statusCode = 200))
        }

        val recent = usageDao.getRecent(3)
        assertEquals(3, recent.size)
        assertEquals("r1", recent[0].requestId) // Most recent first
    }
}