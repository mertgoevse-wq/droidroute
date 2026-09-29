package com.droidroute.store

import com.droidroute.protocol.Capability
import com.droidroute.protocol.ModelId
import com.droidroute.protocol.ProviderId
import com.droidroute.provider.KeyPoolEntry
import com.droidroute.provider.ProviderManifest
import com.droidroute.provider.ProviderTier
import kotlinx.serialization.Serializable

/**
 * Data classes for storage layer - Room entities will be added when Room is configured (T-005).
 * These define the data structure without Room annotations.
 */
@Serializable
data class ProviderRecord(
    val id: String,
    val name: String,
    val baseUrl: String,
    val format: String,
    val authType: String,
    val manifestJson: String, // Serialized ProviderManifest
    val tier: String,
    val enabled: Boolean = true,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class KeyRecord(
    val id: String,
    val providerId: String,
    val keyHash: String, // first5••••last5
    val isActive: Boolean = true,
    val quotaUsed: Long = 0,
    val quotaLimit: Long = Long.MAX_VALUE,
    val resetTimeMs: Long = 0,
    val consecutiveErrors: Int = 0,
    val lastUsedMs: Long = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class ModelRecord(
    val id: String, // "providerId/modelName"
    val providerId: String,
    val modelName: String,
    val displayName: String,
    val capabilitiesJson: String, // Serialized Capability
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val pricingJson: String? = null, // Serialized Pricing
    val discoveredAtMs: Long = System.currentTimeMillis(),
    val isActive: Boolean = true
)

@Serializable
data class RoutingPreferenceRecord(
    val id: String = "default",
    val defaultStrategy: String = "AUTO",
    val enableFailover: Boolean = true,
    val maxRetries: Int = 2,
    val timeoutMs: Long = 30000,
    val preferFree: Boolean = true,
    val updatedAtMs: Long = System.currentTimeMillis()
)

@Serializable
data class RequestLogRecord(
    val requestId: String,
    val providerId: String,
    val modelId: String,
    val strategy: String,
    val startTimeMs: Long,
    val endTimeMs: Long? = null,
    val status: String, // "success", "error", "timeout", "failover"
    val statusCode: Int? = null,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val cacheReadTokens: Int = 0,
    val cacheWriteTokens: Int = 0,
    val errorMessage: String? = null,
    val latencyMs: Long = 0
)

/**
 * DataStore preferences keys.
 */
object StorePreferences {
    const val SERVER_PORT = "server_port"
    const val SERVER_BIND_MODE = "server_bind_mode"
    const val SERVER_API_KEY = "server_api_key"
    const val UI_LANGUAGE = "ui_language"
    const val UI_THEME = "ui_theme"
    const val DEFAULT_STRATEGY = "default_strategy"
    const val ENABLE_FAILOVER = "enable_failover"
    const val MAX_RETRIES = "max_retries"
    const val TIMEOUT_MS = "timeout_ms"
    const val PREFER_FREE = "prefer_free"
    const val MOBILE_DATA_LIMIT_MB = "mobile_data_limit_mb"
    const val MOBILE_DATA_WARNING_MB = "mobile_data_warning_mb"
    const val BATTERY_FLOOR_PCT = "battery_floor_pct"
    const val THERMAL_CEILING = "thermal_ceiling"
}