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
 * Integration tests for cascade delete behavior.
 * Verifies that deleting a provider cascades to keys and quota ledgers.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CascadeDeleteTest {
    private lateinit var db: AppDatabase
    private lateinit var providerDao: ProviderDao
    private lateinit var keyDao: KeyDao
    private lateinit var quotaDao: QuotaLedgerDao
    private lateinit var usageDao: UsageRecordDao
    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.getTestInstance(context)
        providerDao = db.providerDao()
        keyDao = db.keyDao()
        quotaDao = db.quotaLedgerDao()
        usageDao = db.usageRecordDao()
    }

    @After
    fun teardown() {
        db.close()
        AppDatabase.clearInstance()
    }

    @Test
    fun deleteProviderCascadesToKeys() = runBlocking {
        // Setup provider with keys
        providerDao.insert(ProviderEntity("cascade-provider", "Cascade", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        keyDao.insert(KeyEntity("key-1", "cascade-provider", "sk-1••••abcd", true))
        keyDao.insert(KeyEntity("key-2", "cascade-provider", "sk-2••••efgh", true))
        keyDao.insert(KeyEntity("key-3", "cascade-provider", "sk-3••••ijkl", false))

        assertEquals(3, keyDao.countByProvider("cascade-provider"))
        assertEquals(2, keyDao.countActiveByProvider("cascade-provider"))

        // Delete provider - should cascade to keys
        providerDao.deleteWithDependencies("cascade-provider")

        // Provider should be gone
        assertFalse(providerDao.exists("cascade-provider"))
        assertNull(providerDao.getById("cascade-provider"))

        // Keys should be cascade deleted
        assertEquals(0, keyDao.countByProvider("cascade-provider"))
        assertNull(keyDao.getById("key-1"))
        assertNull(keyDao.getById("key-2"))
        assertNull(keyDao.getById("key-3"))
    }

    @Test
    fun deleteProviderCascadesToQuotaLedgers() = runBlocking {
        providerDao.insert(ProviderEntity("quota-cascade", "Quota Cascade", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        quotaDao.insert(QuotaLedgerEntity(providerId = "quota-cascade", windowStart = now - 3600000, windowEnd = now, requestsUsed = 10))
        quotaDao.insert(QuotaLedgerEntity(providerId = "quota-cascade", windowStart = now, windowEnd = now + 3600000, requestsUsed = 20))
        quotaDao.insert(QuotaLedgerEntity(providerId = "quota-cascade", windowStart = now + 3600000, windowEnd = now + 7200000, requestsUsed = 30))

        assertEquals(3, quotaDao.countByProvider("quota-cascade"))

        // Delete provider - should cascade to quota ledgers
        providerDao.deleteWithDependencies("quota-cascade")

        // Provider should be gone
        assertFalse(providerDao.exists("quota-cascade"))

        // Quota ledgers should be cascade deleted
        assertEquals(0, quotaDao.countByProvider("quota-cascade"))
    }

    @Test
    fun deleteProviderDoesNotCascadeToUsageRecords() = runBlocking {
        providerDao.insert(ProviderEntity("usage-cascade", "Usage Cascade", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val now = System.currentTimeMillis()
        usageDao.insert(UsageRecordEntity(requestId = "ur-1", providerId = "usage-cascade", modelId = "usage-cascade/m", strategy = "AUTO", startTimeMs = now, endTimeMs = now, status = "success", statusCode = 200))
        usageDao.insert(UsageRecordEntity(requestId = "ur-2", providerId = "usage-cascade", modelId = "usage-cascade/m", strategy = "AUTO", startTimeMs = now, endTimeMs = now, status = "error", statusCode = 500))

        assertEquals(2, usageDao.countByProvider("usage-cascade"))

        // Delete provider - usage records should NOT be cascade deleted (no FK)
        providerDao.deleteWithDependencies("usage-cascade")

        // Provider should be gone
        assertFalse(providerDao.exists("usage-cascade"))

        // Usage records should remain (no foreign key cascade)
        assertEquals(2, usageDao.countByProvider("usage-cascade"))
    }

    @Test
    fun deleteProviderDoesNotCascadeToRoutingAliases() = runBlocking {
        providerDao.insert(ProviderEntity("alias-cascade", "Alias Cascade", "https://api.test.com", "openai", "bearer", "{}", "FREE"))

        val aliasDao = db.routingAliasDao()
        aliasDao.insert(RoutingAliasEntity("alias-1", "alias-cascade", "model-1"))
        aliasDao.insert(RoutingAliasEntity("alias-2", "alias-cascade", "model-2"))

        assertEquals(2, aliasDao.getByTargetProvider("alias-cascade").size)

        // Delete provider - routing aliases should NOT be cascade deleted (no FK)
        providerDao.deleteWithDependencies("alias-cascade")

        // Provider should be gone
        assertFalse(providerDao.exists("alias-cascade"))

        // Routing aliases should remain (no foreign key cascade)
        assertEquals(2, aliasDao.getByTargetProvider("alias-cascade").size)
    }

    @Test
    fun multipleProvidersIndependent() = runBlocking {
        // Create two providers
        providerDao.insert(ProviderEntity("prov-a", "Provider A", "https://api.test.com", "openai", "bearer", "{}", "FREE"))
        providerDao.insert(ProviderEntity("prov-b", "Provider B", "https://api.test.com", "anthropic", "bearer", "{}", "PAID"))

        // Add keys to both
        keyDao.insert(KeyEntity("key-a1", "prov-a", "sk-a1••••abcd", true))
        keyDao.insert(KeyEntity("key-a2", "prov-a", "sk-a2••••efgh", true))
        keyDao.insert(KeyEntity("key-b1", "prov-b", "sk-b1••••ijkl", true))

        // Add quota to both
        val now = System.currentTimeMillis()
        quotaDao.insert(QuotaLedgerEntity(providerId = "prov-a", windowStart = now, windowEnd = now + 3600000, requestsUsed = 10))
        quotaDao.insert(QuotaLedgerEntity(providerId = "prov-b", windowStart = now, windowEnd = now + 3600000, requestsUsed = 5))

        // Delete only prov-a
        providerDao.deleteWithDependencies("prov-a")

        // prov-a should be gone
        assertFalse(providerDao.exists("prov-a"))
        assertEquals(0, keyDao.countByProvider("prov-a"))
        assertEquals(0, quotaDao.countByProvider("prov-a"))

        // prov-b should remain intact
        assertTrue(providerDao.exists("prov-b"))
        assertEquals(1, keyDao.countByProvider("prov-b"))
        assertEquals(1, quotaDao.countByProvider("prov-b"))
        assertNotNull(keyDao.getById("key-b1"))
    }
}