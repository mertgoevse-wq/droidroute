package com.droidroute.store

import android.content.Context
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/**
 * Settings store for scalar preferences.
 *
 * This is a temporary implementation using in-memory storage with MutableStateFlow.
 * Will be replaced with DataStore implementation when dependency issues are resolved.
 *
 * Preferences that belong here (NOT in Room):
 * - Server configuration (port, bind mode, API key)
 * - UI preferences (language, theme)
 * - Routing preferences (strategy, failover, retries, timeout)
 * - Mobile data limits
 * - Battery/thermal thresholds
 *
 * Preferences that belong in Room (NOT here):
 * - Provider records (structured, queryable)
 * - Key records (structured, queryable)
 * - Quota ledgers (time-series, aggregated)
 * - Usage records (time-series, analytics)
 * - Routing aliases (structured, queryable)
 */
class SettingsStore private constructor(
    private val defaults: Map<String, Any>
) {
    private val _data = MutableStateFlow(defaults.toMutableMap())

    val data: Flow<Map<String, Any>> = _data

    // Server settings
    val serverPort: Flow<Int> = data.map { (it[StorePreferences.SERVER_PORT] as? Int) ?: 8787 }
    val serverBindMode: Flow<String> = data.map { (it[StorePreferences.SERVER_BIND_MODE] as? String) ?: "localhost" }
    val serverApiKey: Flow<String?> = data.map { it[StorePreferences.SERVER_API_KEY] as? String }

    // UI settings
    val uiLanguage: Flow<String> = data.map { (it[StorePreferences.UI_LANGUAGE] as? String) ?: "de" }
    val uiTheme: Flow<String> = data.map { (it[StorePreferences.UI_THEME] as? String) ?: "system" }

    // Routing settings
    val defaultStrategy: Flow<String> = data.map { (it[StorePreferences.DEFAULT_STRATEGY] as? String) ?: "AUTO" }
    val enableFailover: Flow<Boolean> = data.map { (it[StorePreferences.ENABLE_FAILOVER] as? Boolean) ?: true }
    val maxRetries: Flow<Int> = data.map { (it[StorePreferences.MAX_RETRIES] as? Int) ?: 2 }
    val timeoutMs: Flow<Long> = data.map { (it[StorePreferences.TIMEOUT_MS] as? Long) ?: 30000 }
    val preferFree: Flow<Boolean> = data.map { (it[StorePreferences.PREFER_FREE] as? Boolean) ?: true }

    // Mobile data settings
    val mobileDataLimitMb: Flow<Long> = data.map { (it[StorePreferences.MOBILE_DATA_LIMIT_MB] as? Long) ?: 100 }
    val mobileDataWarningMb: Flow<Long> = data.map { (it[StorePreferences.MOBILE_DATA_WARNING_MB] as? Long) ?: 50 }

    // Battery/thermal settings
    val batteryFloorPct: Flow<Int> = data.map { (it[StorePreferences.BATTERY_FLOOR_PCT] as? Int) ?: 20 }
    val thermalCeiling: Flow<Int> = data.map { (it[StorePreferences.THERMAL_CEILING] as? Int) ?: 45 }

    companion object {
        @Volatile
        private var INSTANCE: SettingsStore? = null

        fun getInstance(context: Context): SettingsStore {
            return INSTANCE ?: synchronized(this) {
                val defaults = mapOf(
                    StorePreferences.SERVER_PORT to 8787,
                    StorePreferences.SERVER_BIND_MODE to "localhost",
                    StorePreferences.UI_LANGUAGE to "de",
                    StorePreferences.UI_THEME to "system",
                    StorePreferences.DEFAULT_STRATEGY to "AUTO",
                    StorePreferences.ENABLE_FAILOVER to true,
                    StorePreferences.MAX_RETRIES to 2,
                    StorePreferences.TIMEOUT_MS to 30000L,
                    StorePreferences.PREFER_FREE to true,
                    StorePreferences.MOBILE_DATA_LIMIT_MB to 100L,
                    StorePreferences.MOBILE_DATA_WARNING_MB to 50L,
                    StorePreferences.BATTERY_FLOOR_PCT to 20,
                    StorePreferences.THERMAL_CEILING to 45
                )
                val instance = SettingsStore(defaults)
                INSTANCE = instance
                instance
            }
        }

        fun clearInstance() {
            INSTANCE = null
        }
    }

    private fun update(key: String, value: Any?) {
        val newMap = _data.value.toMutableMap()
        if (value != null) {
            newMap[key] = value
        } else {
            newMap.remove(key)
        }
        _data.value = newMap
    }

    // Server settings
    suspend fun setServerPort(port: Int) {
        update(StorePreferences.SERVER_PORT, port)
    }

    suspend fun setServerBindMode(mode: String) {
        update(StorePreferences.SERVER_BIND_MODE, mode)
    }

    suspend fun setServerApiKey(apiKey: String?) {
        update(StorePreferences.SERVER_API_KEY, apiKey)
    }

    // UI settings
    suspend fun setUiLanguage(language: String) {
        update(StorePreferences.UI_LANGUAGE, language)
    }

    suspend fun setUiTheme(theme: String) {
        update(StorePreferences.UI_THEME, theme)
    }

    // Routing settings
    suspend fun setDefaultStrategy(strategy: String) {
        update(StorePreferences.DEFAULT_STRATEGY, strategy)
    }

    suspend fun setEnableFailover(enable: Boolean) {
        update(StorePreferences.ENABLE_FAILOVER, enable)
    }

    suspend fun setMaxRetries(retries: Int) {
        update(StorePreferences.MAX_RETRIES, retries)
    }

    suspend fun setTimeoutMs(timeout: Long) {
        update(StorePreferences.TIMEOUT_MS, timeout)
    }

    suspend fun setPreferFree(prefer: Boolean) {
        update(StorePreferences.PREFER_FREE, prefer)
    }

    // Mobile data settings
    suspend fun setMobileDataLimitMb(limit: Long) {
        update(StorePreferences.MOBILE_DATA_LIMIT_MB, limit)
    }

    suspend fun setMobileDataWarningMb(warning: Long) {
        update(StorePreferences.MOBILE_DATA_WARNING_MB, warning)
    }

    // Battery/thermal settings
    suspend fun setBatteryFloorPct(pct: Int) {
        update(StorePreferences.BATTERY_FLOOR_PCT, pct)
    }

    suspend fun setThermalCeiling(celsius: Int) {
        update(StorePreferences.THERMAL_CEILING, celsius)
    }

    /**
     * Export all settings as a map (for backup/debug).
     */
    suspend fun exportAll(): Map<String, Any?> {
        return _data.value.toMap()
    }

    /**
     * Import settings from a map (for restore).
     */
    suspend fun importAll(settings: Map<String, Any?>) {
        val newMap = _data.value.toMutableMap()
        settings.forEach { (key, value) ->
            if (value != null) {
                newMap[key] = value
            } else {
                newMap.remove(key)
            }
        }
        _data.value = newMap
    }
}