package com.droidroute.store

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.junit.Test

/**
 * Tests for SettingsStore (DataStore).
 * Verifies preference storage and retrieval.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsStoreTest {
    private lateinit var context: Context
    private lateinit var settingsStore: SettingsStore

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        SettingsStore.clearInstance()
        settingsStore = SettingsStore.getInstance(context)
    }

    @After
    fun teardown() {
        SettingsStore.clearInstance()
    }

    @Test
    fun defaultServerPort() = runBlocking {
        assertEquals(8787, settingsStore.serverPort.first())
    }

    @Test
    fun setAndGetServerPort() = runBlocking {
        settingsStore.setServerPort(9090)
        assertEquals(9090, settingsStore.serverPort.first())
    }

    @Test
    fun defaultServerBindMode() = runBlocking {
        assertEquals("localhost", settingsStore.serverBindMode.first())
    }

    @Test
    fun setAndGetServerBindMode() = runBlocking {
        settingsStore.setServerBindMode("0.0.0.0")
        assertEquals("0.0.0.0", settingsStore.serverBindMode.first())
    }

    @Test
    fun serverApiKeyInitiallyNull() = runBlocking {
        assertNull(settingsStore.serverApiKey.first())
    }

    @Test
    fun setAndGetServerApiKey() = runBlocking {
        settingsStore.setServerApiKey("test-api-key")
        assertEquals("test-api-key", settingsStore.serverApiKey.first())

        settingsStore.setServerApiKey(null)
        assertNull(settingsStore.serverApiKey.first())
    }

    @Test
    fun defaultUiLanguage() = runBlocking {
        assertEquals("de", settingsStore.uiLanguage.first())
    }

    @Test
    fun setAndGetUiLanguage() = runBlocking {
        settingsStore.setUiLanguage("en")
        assertEquals("en", settingsStore.uiLanguage.first())
    }

    @Test
    fun defaultUiTheme() = runBlocking {
        assertEquals("system", settingsStore.uiTheme.first())
    }

    @Test
    fun setAndGetUiTheme() = runBlocking {
        settingsStore.setUiTheme("dark")
        assertEquals("dark", settingsStore.uiTheme.first())
    }

    @Test
    fun defaultRoutingSettings() = runBlocking {
        assertEquals("AUTO", settingsStore.defaultStrategy.first())
        assertTrue(settingsStore.enableFailover.first())
        assertEquals(2, settingsStore.maxRetries.first())
        assertEquals(30000L, settingsStore.timeoutMs.first())
        assertTrue(settingsStore.preferFree.first())
    }

    @Test
    fun setAndGetRoutingSettings() = runBlocking {
        settingsStore.setDefaultStrategy("COST")
        settingsStore.setEnableFailover(false)
        settingsStore.setMaxRetries(3)
        settingsStore.setTimeoutMs(60000)
        settingsStore.setPreferFree(false)

        assertEquals("COST", settingsStore.defaultStrategy.first())
        assertFalse(settingsStore.enableFailover.first())
        assertEquals(3, settingsStore.maxRetries.first())
        assertEquals(60000L, settingsStore.timeoutMs.first())
        assertFalse(settingsStore.preferFree.first())
    }

    @Test
    fun defaultMobileDataSettings() = runBlocking {
        assertEquals(100L, settingsStore.mobileDataLimitMb.first())
        assertEquals(50L, settingsStore.mobileDataWarningMb.first())
    }

    @Test
    fun setAndGetMobileDataSettings() = runBlocking {
        settingsStore.setMobileDataLimitMb(500)
        settingsStore.setMobileDataWarningMb(250)

        assertEquals(500L, settingsStore.mobileDataLimitMb.first())
        assertEquals(250L, settingsStore.mobileDataWarningMb.first())
    }

    @Test
    fun defaultBatteryThermalSettings() = runBlocking {
        assertEquals(20, settingsStore.batteryFloorPct.first())
        assertEquals(45, settingsStore.thermalCeiling.first())
    }

    @Test
    fun setAndGetBatteryThermalSettings() = runBlocking {
        settingsStore.setBatteryFloorPct(15)
        settingsStore.setThermalCeiling(40)

        assertEquals(15, settingsStore.batteryFloorPct.first())
        assertEquals(40, settingsStore.thermalCeiling.first())
    }

    @Test
    fun exportAndImportAll() = runBlocking {
        // Set various values
        settingsStore.setServerPort(9999)
        settingsStore.setUiLanguage("fr")
        settingsStore.setDefaultStrategy("SPEED")
        settingsStore.setMobileDataLimitMb(999)

        // Export
        val exported = settingsStore.exportAll()
        assertTrue(exported.containsKey(StorePreferences.SERVER_PORT))
        assertEquals(9999, exported[StorePreferences.SERVER_PORT])
        assertEquals("fr", exported[StorePreferences.UI_LANGUAGE])
        assertEquals("SPEED", exported[StorePreferences.DEFAULT_STRATEGY])
        assertEquals(999L, exported[StorePreferences.MOBILE_DATA_LIMIT_MB])

        // Clear and re-import
        SettingsStore.clearInstance()
        val newStore = SettingsStore.getInstance(context)
        newStore.importAll(exported)

        assertEquals(9999, newStore.serverPort.first())
        assertEquals("fr", newStore.uiLanguage.first())
        assertEquals("SPEED", newStore.defaultStrategy.first())
        assertEquals(999L, newStore.mobileDataLimitMb.first())
    }
}